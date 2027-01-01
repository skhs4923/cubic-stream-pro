package com.example.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.cubicmusic.innertube.InnertubeClientType
import com.cubicmusic.innertube.InnertubeTrack
import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.data.db.CubicMusicDatabase
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.DownloadStatus
import com.example.data.db.entities.PlaybackCacheEntity
import com.example.data.db.entities.PlaylistEntity
import com.example.data.db.entities.SongEntity
import com.example.data.repository.InnertubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class ActiveDownloadState(
    val mediaId: String,
    val title: String,
    val progressPercent: Int,
    val isQueued: Boolean = false,
    val isPaused: Boolean = false,
) {
    val isDownloading: Boolean
        get() = !isQueued && !isPaused
}

data class DownloadBatchSummary(
    val totalCount: Int = 0,
    val completedCount: Int = 0,
)

/**
 * Coordinates Media3 SimpleCache (LRU bounded playback cache) and verified offline song/playlist downloads.
 *
 * - Runs up to 3 concurrent downloads via a Foreground Service (`CubicDownloadForegroundService`)
 * - Resolves audio streams via the persisted last-working Innertube client & exact matching User-Agent
 * - Automatically retries transient network drops and advances the fallback chain on HTTP 403
 * - Saves audio files under `filesDir/downloads/<mediaId>.<ext>` and caches cover art locally
 * - Validates every finished download with [CorruptFileValidator] (HTTP 200/206, non-zero size, container probe)
 *   so corrupt files are isolated strictly under `Library -> Corrupt`
 */
@OptIn(UnstableApi::class)
class CubicDownloadAndCacheManager(
    private val context: Context,
    private val database: CubicMusicDatabase,
    private val innertubeRepository: InnertubeRepository,
    initialMaxCacheBytes: Long = 512L * 1024L * 1024L,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadSemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pendingTracks = ConcurrentHashMap<String, InnertubeTrack>()
    private val preloadingMediaIds = ConcurrentHashMap.newKeySet<String>()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(com.cubicmusic.innertube.Ipv4FirstDns())
        .connectionPool(ConnectionPool(16, 2, TimeUnit.MINUTES))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val downloadsDir: File by lazy {
        File(context.filesDir, "downloads").apply { mkdirs() }
    }

    private val artworkDownloadsDir: File by lazy {
        File(downloadsDir, "artwork").apply { mkdirs() }
    }

    private val playbackCacheDir: File by lazy {
        File(context.filesDir, "playback_cache").apply { mkdirs() }
    }

    private val dbProvider by lazy { StandaloneDatabaseProvider(context) }

    @Volatile
    private var maxCacheBytes: Long = initialMaxCacheBytes

    @Volatile
    private var simpleCache: SimpleCache? = null

    private val _activeDownloads = MutableStateFlow<Map<String, ActiveDownloadState>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, ActiveDownloadState>> = _activeDownloads.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _sessionBatchSummary = MutableStateFlow(DownloadBatchSummary())
    val sessionBatchSummary: StateFlow<DownloadBatchSummary> = _sessionBatchSummary.asStateFlow()

    val downloadEntriesByIdFlow: Flow<Map<String, DownloadEntryEntity>> =
        database.downloadAndCacheDao().observeAllDownloads().map { entries ->
            entries.associateBy { it.mediaId }
        }

    @Synchronized
    fun getOrCreatePlaybackCache(): SimpleCache {
        simpleCache?.let { return it }
        val evictor = LeastRecentlyUsedCacheEvictor(maxCacheBytes)
        return SimpleCache(playbackCacheDir, evictor, dbProvider).also { cache ->
            simpleCache = cache
            cache.addListener("cubic_cache_observer", object : Cache.Listener {
                override fun onSpanAdded(cache: Cache, span: CacheSpan) = Unit
                override fun onSpanRemoved(cache: Cache, span: CacheSpan) = Unit
                override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) = Unit
            })
        }
    }

    /**
     * Builds a Media3 [DataSource.Factory] wrapping [DefaultHttpDataSource.Factory] inside a
     * [ResolvingDataSource.Factory] + [CacheDataSource] so every `googlevideo.com` request sends
     * the exact `User-Agent` of the Innertube client that generated that URL, with cross-protocol
     * redirects enabled.
     */
    fun buildPlaybackDataSourceFactory(
        offlineOnly: Boolean,
        userAgentResolver: (String) -> String? = { uri -> innertubeRepository.lookupUserAgentForUrl(uri) },
    ): DataSource.Factory {
        // Use IPv4-first OkHttpDataSource so mobile carrier IPv6 drops on googlevideo.com never
        // trigger ERROR_CODE_IO_NETWORK_CONNECTION_FAILED. Leave userAgent null so ResolvingDataSource
        // injects the exact per-URL Innertube client User-Agent header.
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(null)

        // Chunked Range requests (512 KB) bypass YouTube googlevideo.com single-stream throttling.
        val chunkedHttpFactory = DataSource.Factory {
            ChunkedRangeDataSource(httpFactory.createDataSource(), CHUNK_SIZE_BYTES)
        }

        val resolvingHttpFactory = ResolvingDataSource.Factory(chunkedHttpFactory) { dataSpec ->
            resolveDataSpecWithUserAgent(dataSpec, userAgentResolver)
        }
        val defaultUpstream = DefaultDataSource.Factory(context, resolvingHttpFactory)

        val playbackCache = getOrCreatePlaybackCache()
        val builder = CacheDataSource.Factory()
            .setCache(playbackCache)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        return if (offlineOnly) {
            builder.setUpstreamDataSourceFactory(DefaultDataSource.Factory(context))
                .setCacheWriteDataSinkFactory(null)
        } else {
            // Flush cached spans every 512 KB instead of waiting for the 5 MB default so played
            // songs commit readable spans immediately for zero-network cache-to-download saves.
            val cacheSinkFactory = CacheDataSink.Factory()
                .setCache(playbackCache)
                .setFragmentSize(CHUNK_SIZE_BYTES)
            builder.setUpstreamDataSourceFactory(defaultUpstream)
                .setCacheWriteDataSinkFactory(cacheSinkFactory)
        }
    }

    /**
     * Preloads the opening [maxBytes] (default 256 KB) of a resolved HTTP audio stream into
     * [SimpleCache] under key [AudioTrack.mediaId] so tapping the track starts playback from flash
     * storage with near-zero latency.
     */
    suspend fun preloadTrackPrefix(
        track: AudioTrack,
        maxBytes: Long = PRELOAD_PREFIX_BYTES,
    ) = withContext(Dispatchers.IO) {
        val url = track.uri
        if (!url.startsWith("http://") && !url.startsWith("https://")) return@withContext
        val mediaId = track.mediaId.trim()
        if (mediaId.isEmpty() || !preloadingMediaIds.add(mediaId)) return@withContext
        try {
            if (resolveVerifiedDownloadUri(mediaId) != null) return@withContext
            val cache = getOrCreatePlaybackCache()
            if (cache.isCached(mediaId, 0L, MIN_PRELOAD_HIT_BYTES)) return@withContext

            val effectiveUa = innertubeRepository.lookupUserAgentForUrl(url)
                ?.takeIf { it.isNotBlank() }
                ?: InnertubeClientType.DEFAULT_STREAM_USER_AGENT
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", effectiveUa)
                .header("Range", "bytes=0-${(maxBytes - 1L).coerceAtLeast(0L)}")
                .get()
                .build()

            okHttpClient.newCall(req).execute().use { resp ->
                if (resp.code != 200 && resp.code != 206) return@withContext
                val body = resp.body ?: return@withContext
                val contentRange = resp.header("Content-Range")
                val totalLen = contentRange?.substringAfterLast('/')?.toLongOrNull()
                    ?: if (resp.code == 200) body.contentLength().takeIf { it > 0L } else null

                val bytes = body.byteStream().use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var remaining = maxBytes.toInt()
                    while (remaining > 0) {
                        val read = input.read(buf, 0, minOf(buf.size, remaining))
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        remaining -= read
                    }
                    out.toByteArray()
                }
                if (bytes.isEmpty()) return@withContext

                val sink = androidx.media3.datasource.cache.CacheDataSink(cache, CHUNK_SIZE_BYTES)
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(url))
                    .setKey(mediaId)
                    .setPosition(0L)
                    .setLength(bytes.size.toLong())
                    .build()
                runCatching {
                    sink.open(spec)
                    try {
                        sink.write(bytes, 0, bytes.size)
                    } finally {
                        sink.close()
                    }
                    if (totalLen != null && totalLen > 0L) {
                        val mutations = ContentMetadataMutations()
                        ContentMetadataMutations.setContentLength(mutations, totalLen)
                        cache.applyContentMetadataMutations(mediaId, mutations)
                    }
                }
            }
        } catch (t: Throwable) {
            Timber.d(t, "Prefix preload skipped for %s", mediaId)
        } finally {
            preloadingMediaIds.remove(mediaId)
        }
    }

    fun evictCachedStreamUrl(uri: String) {
        if (uri.isBlank()) return
        runCatching {
            simpleCache?.removeResource(uri)
        }.onFailure {
            Timber.w(it, "Failed to evict stream URL from SimpleCache")
        }
    }

    /**
     * Removes only incomplete partial cache spans for [mediaId] when playback recovery switches
     * Innertube clients (avoiding container mismatches between e.g. M4A and WebM), while
     * preserving 100% completely cached tracks intact.
     */
    fun evictIncompleteCacheForMediaId(mediaId: String) {
        if (mediaId.isBlank()) return
        runCatching {
            val cache = simpleCache ?: return
            val contentLength = ContentMetadata.getContentLength(cache.getContentMetadata(mediaId))
            val isComplete = contentLength > 4_096L && cache.isCached(mediaId, 0L, contentLength)
            if (!isComplete) {
                cache.removeResource(mediaId)
            }
        }.onFailure {
            Timber.w(it, "Failed to evict incomplete cache for mediaId=%s", mediaId)
        }
    }

    suspend fun recordStreamCached(track: AudioTrack) = withContext(Dispatchers.IO) {
        if (track.isLocal) return@withContext
        val cache = getOrCreatePlaybackCache()
        val mediaIdBytes = if (track.mediaId.isNotBlank()) {
            cache.getCachedBytes(track.mediaId, 0L, Long.MAX_VALUE)
        } else {
            0L
        }
        val uriBytes = if (track.uri.isNotBlank()) {
            cache.getCachedBytes(track.uri, 0L, Long.MAX_VALUE)
        } else {
            0L
        }
        val actualCached = maxOf(mediaIdBytes, uriBytes)
        // Never write fabricated >= 64 KB cache rows when SimpleCache holds zero bytes on disk
        if (actualCached <= 0L) return@withContext

        val activeKey = if (mediaIdBytes >= uriBytes && track.mediaId.isNotBlank()) {
            track.mediaId
        } else {
            track.uri
        }
        val contentLength = ContentMetadata.getContentLength(cache.getContentMetadata(activeKey))
        val effectiveTotal = contentLength.takeIf { it > 0L } ?: track.sizeBytes.coerceAtLeast(actualCached)
        val isComplete = contentLength > 4_096L && cache.isCached(activeKey, 0L, contentLength)
        database.downloadAndCacheDao().upsertCacheEntry(
            PlaybackCacheEntity(
                mediaId = track.mediaId,
                cacheKey = activeKey,
                cachedBytes = actualCached,
                totalBytes = effectiveTotal,
                isComplete = isComplete,
                lastAccessedAtMs = System.currentTimeMillis(),
            ),
        )
        enforceCacheCapInDb()
    }

    suspend fun updateMaxCacheSizeBytes(newMaxBytes: Long) = withContext(Dispatchers.IO) {
        maxCacheBytes = newMaxBytes.coerceIn(64L * 1024L * 1024L, 4096L * 1024L * 1024L)
        enforceCacheCapInDb()
        trimSimpleCacheToCap()
    }

    private suspend fun trimSimpleCacheToCap() {
        val cache = simpleCache ?: return
        if (cache.cacheSpace <= maxCacheBytes) return
        // First evict oldest tracked DB entries while SimpleCache exceeds the updated cap
        val dbEntries = database.downloadAndCacheDao().getCacheEntriesOldestFirst()
        for (entry in dbEntries) {
            if (cache.cacheSpace <= maxCacheBytes) break
            runCatching { cache.removeResource(entry.cacheKey) }
            runCatching { cache.removeResource(entry.mediaId) }
            database.downloadAndCacheDao().deleteCacheEntry(entry.mediaId)
        }
        // Then evict any remaining untracked SimpleCache keys oldest-touched first
        if (cache.cacheSpace > maxCacheBytes) {
            val keysByOldestTouch = cache.keys.toList().sortedBy { key ->
                runCatching {
                    cache.getCachedSpans(key).minOfOrNull { it.lastTouchTimestamp } ?: 0L
                }.getOrDefault(0L)
            }
            for (key in keysByOldestTouch) {
                if (cache.cacheSpace <= maxCacheBytes) break
                runCatching { cache.removeResource(key) }
                database.downloadAndCacheDao().deleteCacheEntry(key)
            }
        }
    }

    private suspend fun enforceCacheCapInDb() {
        val entries = database.downloadAndCacheDao().getCacheEntriesOldestFirst()
        var runningTotal = entries.sumOf { it.cachedBytes }
        if (runningTotal <= maxCacheBytes) return
        val cache = simpleCache
        for (entry in entries) {
            if (runningTotal <= maxCacheBytes) break
            runCatching { cache?.removeResource(entry.cacheKey) }
            runCatching { cache?.removeResource(entry.mediaId) }
            database.downloadAndCacheDao().deleteCacheEntry(entry.mediaId)
            runningTotal -= entry.cachedBytes
        }
    }

    suspend fun clearPlaybackCache(): Long = withContext(Dispatchers.IO) {
        val cache = getOrCreatePlaybackCache()
        val freed = cache.cacheSpace
        for (key in cache.keys.toList()) {
            runCatching { cache.removeResource(key) }
        }
        database.downloadAndCacheDao().clearPlaybackCache()
        Timber.i("Cleared playback cache (%d bytes)", freed)
        freed
    }

    /**
     * Returns a verified local `file://` URI if [mediaId] has a healthy completed download on disk.
     */
    suspend fun resolveVerifiedDownloadUri(mediaId: String): String? = withContext(Dispatchers.IO) {
        val entry = database.downloadAndCacheDao().getDownload(mediaId) ?: return@withContext null
        if (entry.status != DownloadStatus.COMPLETED) return@withContext null
        val file = File(entry.localFilePath)
        if (file.exists() && file.length() > 4_096L) {
            Uri.fromFile(file).toString()
        } else {
            database.downloadAndCacheDao().markDownloadCorrupt(
                mediaId = mediaId,
                reason = "Offline file missing or truncated on disk",
            )
            null
        }
    }

    suspend fun isTrackCachedOrDownloaded(mediaId: String, uri: String): Boolean = withContext(Dispatchers.IO) {
        if (resolveVerifiedDownloadUri(mediaId) != null) return@withContext true
        val cache = getOrCreatePlaybackCache()
        (mediaId.isNotBlank() && cache.getCachedBytes(mediaId, 0L, Long.MAX_VALUE) > 0L) ||
            (uri.isNotBlank() && cache.getCachedBytes(uri, 0L, Long.MAX_VALUE) > 0L)
    }

    fun enqueueDownload(track: InnertubeTrack) {
        val mediaId = track.mediaId
        if (activeJobs[mediaId]?.isActive == true) return
        _isPaused.value = false
        pendingTracks[mediaId] = track
        _sessionBatchSummary.update { current ->
            if (_activeDownloads.value.isEmpty()) {
                DownloadBatchSummary(totalCount = 1, completedCount = 0)
            } else {
                current.copy(totalCount = current.totalCount + 1)
            }
        }
        _activeDownloads.update {
            it + (mediaId to ActiveDownloadState(mediaId, track.title, progressPercent = 0, isQueued = true))
        }
        CubicDownloadForegroundService.start(context)
        launchDownloadJob(track)
    }

    fun enqueueAudioTrackDownload(track: AudioTrack) {
        enqueueDownload(
            InnertubeTrack(
                mediaId = track.mediaId,
                title = track.title,
                artists = listOf(track.artist),
                album = track.album,
                durationMs = track.durationMs,
                thumbnailUrl = track.artworkUri,
            ),
        )
    }

    /**
     * Promotes all non-local cached songs to permanent offline downloads.
     * Any song already completely stored in Media3 SimpleCache is extracted directly from disk with
     * zero network re-download; partial or evicted entries seamlessly fall back to Innertube download.
     */
    fun saveAllCachedTracks(songs: List<SongEntity>) {
        val onlineTracks = songs.filterNot {
            it.uri.startsWith("content://") || it.uri.startsWith("file://") || it.uri.startsWith("/")
        }.map { song ->
            InnertubeTrack(
                mediaId = song.mediaId,
                title = song.title,
                artists = listOf(song.artist),
                album = song.album,
                durationMs = song.durationMs,
                thumbnailUrl = song.artworkUri,
            )
        }
        if (onlineTracks.isEmpty()) return
        enqueuePlaylistDownload(onlineTracks)
    }

    /**
     * Queues all non-downloaded tracks in a playlist concurrently (up to 3 at a time).
     * When [playlistName] is provided (for online playlists/albums), saves the playlist and its
     * track references into Room so it also appears under `Library -> Downloaded` offline.
     */
    fun enqueuePlaylistDownload(
        tracks: List<InnertubeTrack>,
        playlistName: String? = null,
        playlistBrowseId: String? = null,
        playlistArtworkUrl: String? = null,
    ) {
        if (tracks.isEmpty()) return
        scope.launch {
            if (!playlistName.isNullOrBlank()) {
                ensureOfflinePlaylistPersisted(
                    name = playlistName,
                    browseId = playlistBrowseId,
                    artworkUrl = playlistArtworkUrl,
                    tracks = tracks,
                )
            }

            val toQueue = mutableListOf<InnertubeTrack>()
            for (track in tracks) {
                val alreadyDownloaded = resolveVerifiedDownloadUri(track.mediaId) != null
                if (!alreadyDownloaded && activeJobs[track.mediaId]?.isActive != true) {
                    toQueue += track
                }
            }
            if (toQueue.isEmpty()) return@launch

            _isPaused.value = false
            _sessionBatchSummary.update { current ->
                if (_activeDownloads.value.isEmpty()) {
                    DownloadBatchSummary(totalCount = toQueue.size, completedCount = 0)
                } else {
                    current.copy(totalCount = current.totalCount + toQueue.size)
                }
            }

            for (track in toQueue) {
                pendingTracks[track.mediaId] = track
                _activeDownloads.update {
                    it + (track.mediaId to ActiveDownloadState(track.mediaId, track.title, 0, isQueued = true))
                }
                database.downloadAndCacheDao().upsertDownload(
                    DownloadEntryEntity(
                        mediaId = track.mediaId,
                        localFilePath = "",
                        status = DownloadStatus.QUEUED,
                        progressPercent = 0,
                    ),
                )
            }

            CubicDownloadForegroundService.start(context)
            for (track in toQueue) {
                launchDownloadJob(track)
            }
        }
    }

    private suspend fun ensureOfflinePlaylistPersisted(
        name: String,
        browseId: String?,
        artworkUrl: String?,
        tracks: List<InnertubeTrack>,
    ) {
        val songEntities = tracks.map { t ->
            SongEntity(
                mediaId = t.mediaId,
                uri = "https://music.youtube.com/watch?v=${t.mediaId}",
                title = t.title,
                artist = t.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                album = t.album ?: name,
                durationMs = t.durationMs,
                artworkUri = t.thumbnailUrl,
                source = TrackSource.PLAYLIST.name,
            )
        }
        database.songDao().upsertPreservingUserState(songEntities)

        val existingPlaylists = database.playlistDao().observePlaylistsWithCounts().first()
        val matched = existingPlaylists.firstOrNull {
            (!browseId.isNullOrBlank() && it.playlist.browseId == browseId) ||
                it.playlist.name.equals(name, ignoreCase = true)
        }
        val playlistId = matched?.playlist?.playlistId ?: database.playlistDao().insertPlaylist(
            PlaylistEntity(
                browseId = browseId,
                name = name,
                description = "Saved for offline playback",
                artworkPath = artworkUrl,
            ),
        )
        for (song in songEntities) {
            database.playlistDao().appendSongToPlaylist(playlistId, song.mediaId)
        }
    }

    private fun launchDownloadJob(track: InnertubeTrack) {
        val mediaId = track.mediaId
        val job = scope.launch {
            try {
                // Respect pause state before acquiring a concurrent slot
                while (_isPaused.value && isActive) {
                    _activeDownloads.update { map ->
                        val existing = map[mediaId] ?: return@update map
                        map + (mediaId to existing.copy(isPaused = true))
                    }
                    delay(300L)
                }
                downloadSemaphore.withPermit {
                    if (_isPaused.value) return@withPermit
                    downloadOnlineTrackInternal(track)
                }
            } catch (_: CancellationException) {
                Timber.d("Download cancelled for %s", mediaId)
            } finally {
                activeJobs.remove(mediaId)
                if (!_isPaused.value) {
                    pendingTracks.remove(mediaId)
                    _activeDownloads.update { it - mediaId }
                }
                if (_activeDownloads.value.isEmpty() && !_isPaused.value) {
                    _sessionBatchSummary.value = DownloadBatchSummary()
                }
            }
        }
        activeJobs[mediaId] = job
    }

    fun pauseAllDownloads() {
        _isPaused.value = true
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        _activeDownloads.update { map ->
            map.mapValues { (_, st) -> st.copy(isPaused = true) }
        }
    }

    fun resumeAllDownloads() {
        val toResume = pendingTracks.values.toList()
        _isPaused.value = false
        if (toResume.isEmpty()) {
            _activeDownloads.value = emptyMap()
            return
        }
        CubicDownloadForegroundService.start(context)
        toResume.forEach { track ->
            _activeDownloads.update { map ->
                val cur = map[track.mediaId] ?: ActiveDownloadState(track.mediaId, track.title, 0, isQueued = true)
                map + (track.mediaId to cur.copy(isPaused = false, isQueued = true))
            }
            launchDownloadJob(track)
        }
    }

    fun cancelDownloadsForMediaIds(mediaIds: Collection<String>) {
        val idSet = mediaIds.toSet()
        for (id in idSet) {
            activeJobs.remove(id)?.cancel()
            pendingTracks.remove(id)
        }
        _activeDownloads.update { it - idSet }
        scope.launch {
            for (id in idSet) {
                val entry = database.downloadAndCacheDao().getDownload(id)
                if (entry != null && entry.status != DownloadStatus.COMPLETED) {
                    runCatching { File("${entry.localFilePath}.part").delete() }
                    database.downloadAndCacheDao().deleteDownload(id)
                }
            }
        }
    }

    fun cancelAllDownloads() {
        _isPaused.value = false
        val allIds = (activeJobs.keys + pendingTracks.keys + _activeDownloads.value.keys).toSet()
        cancelDownloadsForMediaIds(allIds)
        _sessionBatchSummary.value = DownloadBatchSummary()
    }

    suspend fun removeDownloadsForMediaIds(mediaIds: Collection<String>) = withContext(Dispatchers.IO) {
        cancelDownloadsForMediaIds(mediaIds)
        for (id in mediaIds) {
            deleteDownload(id)
        }
    }

    fun redownloadCorrupt(mediaId: String) {
        scope.launch {
            val song = database.songDao().getSongById(mediaId) ?: return@launch
            val track = InnertubeTrack(
                mediaId = song.mediaId,
                title = song.title,
                artists = listOf(song.artist),
                album = song.album,
                durationMs = song.durationMs,
                thumbnailUrl = song.artworkUri,
            )
            enqueueDownload(track)
        }
    }

    suspend fun cleanUpCorruptDownloads(): Int = withContext(Dispatchers.IO) {
        val corruptEntries = database.downloadAndCacheDao().getAllDownloadsSnapshot()
            .filter { it.status == DownloadStatus.CORRUPT || it.status == DownloadStatus.FAILED }
        for (entry in corruptEntries) {
            deleteDownload(entry.mediaId)
        }
        corruptEntries.size
    }

    suspend fun deleteDownload(mediaId: String) = withContext(Dispatchers.IO) {
        activeJobs.remove(mediaId)?.cancel()
        pendingTracks.remove(mediaId)
        _activeDownloads.update { it - mediaId }

        val entry = database.downloadAndCacheDao().getDownload(mediaId)
        if (entry != null) {
            if (entry.localFilePath.isNotBlank()) {
                runCatching { File(entry.localFilePath).delete() }
                runCatching { File("${entry.localFilePath}.part").delete() }
            }
        }
        runCatching { File(artworkDownloadsDir, "$mediaId.jpg").delete() }
        database.downloadAndCacheDao().deleteDownload(mediaId)
    }

    /**
     * Re-verifies every completed download file on disk and isolates any corrupt files immediately.
     */
    suspend fun verifyAllDownloads(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val entries = database.downloadAndCacheDao().getAllDownloadsSnapshot()
        var healthyCount = 0
        var corruptCount = 0
        for (entry in entries) {
            if (entry.status != DownloadStatus.COMPLETED && entry.status != DownloadStatus.CORRUPT) continue
            val file = File(entry.localFilePath)
            when (val result = CorruptFileValidator.validate(file, expectedBytes = entry.expectedBytes)) {
                is FileValidationResult.Healthy -> {
                    healthyCount++
                    database.downloadAndCacheDao().upsertDownload(
                        entry.copy(
                            status = DownloadStatus.COMPLETED,
                            actualBytes = result.actualBytes,
                            checksumSha256 = result.checksumSha256,
                            verifiedAtMs = System.currentTimeMillis(),
                            errorMessage = null,
                            updatedAtMs = System.currentTimeMillis(),
                        ),
                    )
                }
                is FileValidationResult.Corrupt -> {
                    corruptCount++
                    database.downloadAndCacheDao().markDownloadCorrupt(
                        mediaId = entry.mediaId,
                        reason = result.reason,
                    )
                }
            }
        }
        healthyCount to corruptCount
    }

    private sealed interface CacheSaveOutcome {
        data object SavedComplete : CacheSaveOutcome
        data class PartialAvailable(
            val cacheKey: String,
            val cachedPrefixBytes: Long,
            val knownTotalBytes: Long,
        ) : CacheSaveOutcome
        data object NotCached : CacheSaveOutcome
    }

    private sealed interface StreamDownloadOutcome {
        data class Success(val expectedBytes: Long) : StreamDownloadOutcome
        data object Paused : StreamDownloadOutcome
        data class Http403(val message: String) : StreamDownloadOutcome
        data class RetryableError(val message: String) : StreamDownloadOutcome
        data class FatalCorrupt(val message: String) : StreamDownloadOutcome
    }

    private suspend fun downloadOnlineTrackInternal(track: InnertubeTrack) {
        val mediaId = track.mediaId
        _activeDownloads.update {
            it + (mediaId to ActiveDownloadState(mediaId, track.title, progressPercent = 1, isQueued = false, isPaused = false))
        }

        // Fast-path 1: Inspect Media3 SimpleCache directly (by mediaId + legacy cacheKey + song URI).
        // If 100% cached on disk (or complete playable audio), copy directly to downloads with ZERO network!
        // If partially cached on disk, keep the cached prefix and only fetch the remaining tail!
        val partialCache = when (val cacheOutcome = trySaveDirectlyFromPlaybackCache(track)) {
            is CacheSaveOutcome.SavedComplete -> return
            is CacheSaveOutcome.PartialAvailable -> cacheOutcome
            is CacheSaveOutcome.NotCached -> null
        }

        val excludedClients = mutableSetOf<InnertubeClientType>()

        try {
            // Try up to 4 client/network attempts (automatically advancing fallback chain on 403 and retrying transient drops)
            for (attempt in 1..MAX_DOWNLOAD_ATTEMPTS) {
                if (_isPaused.value) return
                val resolvedResult = innertubeRepository.resolvePlayableAudioTrack(
                    track = track,
                    source = TrackSource.PLAYLIST,
                    forceRefresh = attempt > 1,
                    excludeClients = excludedClients,
                    timeoutMs = null,
                    validateReachability = true,
                )
                val resolved = resolvedResult.getOrElse { err ->
                    val errMsg = err.message ?: "Stream resolution failed"
                    if (attempt < MAX_DOWNLOAD_ATTEMPTS) {
                        delay(attempt * 500L)
                        continue
                    }
                    markFailedDownload(mediaId, errMsg)
                    return
                }

                var effectiveResolved = resolved
                if (!effectiveResolved.uri.startsWith("http://") && !effectiveResolved.uri.startsWith("https://")) {
                    if (attempt == 1) {
                        delay(200L)
                        continue
                    }
                    // Try alternate audio-only / Topic releases via Innertube search when primary videoId falls back to ytiframe://
                    val searchQuery = "${track.title} ${track.artists.firstOrNull().orEmpty()}".trim()
                    val alternates = runCatching {
                        innertubeRepository.search(
                            query = searchQuery,
                            filter = com.cubicmusic.innertube.SearchFilter.SONGS,
                        ).tracks.filter { it.mediaId != track.mediaId }.take(3)
                    }.getOrDefault(emptyList())

                    for (alt in alternates) {
                        val altRes = innertubeRepository.resolvePlayableAudioTrack(
                            track = alt,
                            source = TrackSource.PLAYLIST,
                            forceRefresh = true,
                            excludeClients = excludedClients,
                            timeoutMs = null,
                            validateReachability = true,
                        ).getOrNull()
                        if (altRes != null && (altRes.uri.startsWith("http://") || altRes.uri.startsWith("https://"))) {
                            effectiveResolved = altRes.copy(mediaId = mediaId)
                            break
                        }
                    }
                }

                if (!effectiveResolved.uri.startsWith("http://") && !effectiveResolved.uri.startsWith("https://")) {
                    val reason = if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(effectiveResolved.uri)) {
                        "Track is only streamable via YouTube WebView player and cannot be downloaded offline"
                    } else {
                        "Direct offline audio stream unavailable for this track"
                    }
                    markFailedDownload(mediaId, reason)
                    return
                }

                val ext = when {
                    effectiveResolved.mimeType?.contains("mpeg", true) == true -> "mp3"
                    effectiveResolved.mimeType?.contains("webm", true) == true -> "webm"
                    effectiveResolved.mimeType?.contains("ogg", true) == true -> "ogg"
                    else -> "m4a"
                }
                val finalFile = File(downloadsDir, "$mediaId.$ext")
                val partFile = File(downloadsDir, "$mediaId.$ext.part")

                database.songDao().upsertPreservingUserState(listOf(SongEntity.fromAudioTrack(effectiveResolved)))
                database.downloadAndCacheDao().upsertDownload(
                    DownloadEntryEntity(
                        mediaId = mediaId,
                        localFilePath = finalFile.absolutePath,
                        status = DownloadStatus.DOWNLOADING,
                        progressPercent = 1,
                    ),
                )

                val downloadUa = effectiveResolved.streamUserAgent
                    ?: innertubeRepository.lookupUserAgentForUrl(effectiveResolved.uri)
                    ?: InnertubeClientType.DEFAULT_STREAM_USER_AGENT

                val outcome = downloadAudioStreamFast(
                    mediaId = mediaId,
                    title = track.title,
                    streamUrl = effectiveResolved.uri,
                    userAgent = downloadUa,
                    clientLabel = effectiveResolved.resolvedClientName ?: "DIRECT",
                    finalFile = finalFile,
                    partFile = partFile,
                    partialCache = partialCache,
                )

                when (outcome) {
                    is StreamDownloadOutcome.Paused -> {
                        // Preserve partFile on pause so partial progress is retained on disk
                        return
                    }
                    is StreamDownloadOutcome.Http403 -> {
                        Timber.w("Download HTTP 403 for %s via %s — evicting & advancing fallback", mediaId, effectiveResolved.resolvedClientName)
                        innertubeRepository.evictCachedStream(mediaId, effectiveResolved.uri)
                        effectiveResolved.resolvedClientName?.let { clientName ->
                            innertubeRepository.recordClientFailedWith403(clientName)
                            InnertubeClientType.entries.firstOrNull { it.clientName == clientName }?.let {
                                excludedClients.add(it)
                            }
                        }
                        runCatching { partFile.delete() }
                        if (attempt < MAX_DOWNLOAD_ATTEMPTS) {
                            delay(150L)
                            continue
                        }
                        // Last-chance fallback: try an alternate audio/Topic upload when the primary videoId 403s across clients
                        val altQuery = "${track.title} ${track.artists.firstOrNull().orEmpty()}".trim()
                        val altMatches = runCatching {
                            innertubeRepository.search(
                                query = altQuery,
                                filter = com.cubicmusic.innertube.SearchFilter.SONGS,
                            ).tracks.filter { it.mediaId != track.mediaId }.take(3)
                        }.getOrDefault(emptyList())
                        for (alt in altMatches) {
                            val altResolved = innertubeRepository.resolvePlayableAudioTrack(
                                track = alt,
                                source = TrackSource.PLAYLIST,
                                forceRefresh = true,
                                excludeClients = emptySet(),
                                timeoutMs = null,
                                validateReachability = true,
                            ).getOrNull()
                            if (altResolved != null && (altResolved.uri.startsWith("http://") || altResolved.uri.startsWith("https://"))) {
                                val altUa = altResolved.streamUserAgent
                                    ?: innertubeRepository.lookupUserAgentForUrl(altResolved.uri)
                                    ?: InnertubeClientType.DEFAULT_STREAM_USER_AGENT
                                val altOutcome = downloadAudioStreamFast(
                                    mediaId = mediaId,
                                    title = track.title,
                                    streamUrl = altResolved.uri,
                                    userAgent = altUa,
                                    clientLabel = "${altResolved.resolvedClientName ?: "DIRECT"}-ALT",
                                    finalFile = finalFile,
                                    partFile = partFile,
                                    partialCache = null,
                                )
                                if (altOutcome is StreamDownloadOutcome.Success) {
                                    Timber.i("Recovered 403 download for %s via alternate upload %s", mediaId, alt.mediaId)
                                    if (finalFile.exists()) finalFile.delete()
                                    if (!partFile.renameTo(finalFile)) {
                                        partFile.copyTo(finalFile, overwrite = true)
                                        runCatching { partFile.delete() }
                                    }
                                    val altValidation = CorruptFileValidator.validate(finalFile, altOutcome.expectedBytes)
                                    if (altValidation is FileValidationResult.Healthy) {
                                        database.downloadAndCacheDao().upsertDownload(
                                            DownloadEntryEntity(
                                                mediaId = mediaId,
                                                localFilePath = finalFile.absolutePath,
                                                status = DownloadStatus.COMPLETED,
                                                progressPercent = 100,
                                                expectedBytes = if (altOutcome.expectedBytes > 0L) altOutcome.expectedBytes else altValidation.actualBytes,
                                                actualBytes = altValidation.actualBytes,
                                                checksumSha256 = altValidation.checksumSha256,
                                                verifiedAtMs = System.currentTimeMillis(),
                                                errorMessage = null,
                                                updatedAtMs = System.currentTimeMillis(),
                                            ),
                                        )
                                        _sessionBatchSummary.update { it.copy(completedCount = it.completedCount + 1) }
                                        scope.launch { cacheOfflineArtwork(mediaId, alt.thumbnailUrl ?: track.thumbnailUrl) }
                                        return
                                    }
                                }
                                runCatching { partFile.delete() }
                            }
                        }
                        markFailedDownload(mediaId, outcome.message)
                        return
                    }
                    is StreamDownloadOutcome.RetryableError -> {
                        runCatching { partFile.delete() }
                        if (attempt < MAX_DOWNLOAD_ATTEMPTS) {
                            delay(attempt * 600L)
                            continue
                        }
                        markFailedDownload(mediaId, outcome.message)
                        return
                    }
                    is StreamDownloadOutcome.FatalCorrupt -> {
                        runCatching { partFile.delete() }
                        database.downloadAndCacheDao().markDownloadCorrupt(
                            mediaId = mediaId,
                            reason = outcome.message,
                        )
                        return
                    }
                    is StreamDownloadOutcome.Success -> {
                        val expectedBytes = outcome.expectedBytes
                        if (finalFile.exists()) finalFile.delete()
                        if (!partFile.renameTo(finalFile)) {
                            partFile.copyTo(finalFile, overwrite = true)
                            runCatching { partFile.delete() }
                        }

                        // Mandatory integrity verification (non-zero bytes, expected length, container header + MediaExtractor)
                        when (val validation = CorruptFileValidator.validate(finalFile, expectedBytes)) {
                            is FileValidationResult.Healthy -> {
                                resolved.resolvedClientName?.let { workingClient ->
                                    innertubeRepository.recordWorkingStreamClient(workingClient)
                                    database.songDao().updateLastWorkingClient(mediaId, workingClient)
                                }
                                database.downloadAndCacheDao().upsertDownload(
                                    DownloadEntryEntity(
                                        mediaId = mediaId,
                                        localFilePath = finalFile.absolutePath,
                                        status = DownloadStatus.COMPLETED,
                                        progressPercent = 100,
                                        expectedBytes = if (expectedBytes > 0L) expectedBytes else validation.actualBytes,
                                        actualBytes = validation.actualBytes,
                                        checksumSha256 = validation.checksumSha256,
                                        verifiedAtMs = System.currentTimeMillis(),
                                        errorMessage = null,
                                        updatedAtMs = System.currentTimeMillis(),
                                    ),
                                )
                                _sessionBatchSummary.update { it.copy(completedCount = it.completedCount + 1) }
                                // Cache cover art asynchronously so offline completion is never delayed by thumbnail latency
                                scope.launch {
                                    cacheOfflineArtwork(mediaId, track.thumbnailUrl ?: resolved.artworkUri)
                                }
                                Timber.i(
                                    "Verified fast parallel offline download for %s (%d bytes via %s)",
                                    mediaId,
                                    validation.actualBytes,
                                    resolved.resolvedClientName,
                                )
                                return
                            }
                            is FileValidationResult.Corrupt -> {
                                database.downloadAndCacheDao().upsertDownload(
                                    DownloadEntryEntity(
                                        mediaId = mediaId,
                                        localFilePath = finalFile.absolutePath,
                                        status = DownloadStatus.CORRUPT,
                                        progressPercent = 0,
                                        expectedBytes = expectedBytes,
                                        actualBytes = validation.actualBytes,
                                        verifiedAtMs = System.currentTimeMillis(),
                                        errorMessage = validation.reason,
                                        updatedAtMs = System.currentTimeMillis(),
                                    ),
                                )
                                Timber.w("Isolated corrupt download %s: %s", mediaId, validation.reason)
                                return
                            }
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Timber.e(t, "Download failed for %s", mediaId)
            markFailedDownload(mediaId, t.localizedMessage ?: "Network failure during download")
        }
    }

    /**
     * High-speed parallel chunked HTTP Range downloader (`512 KB` chunks, up to 4 concurrent range
     * connections per track) that bypasses YouTube's single-GET bandwidth throttling (~50 KB/s)
     * and seamlessly reuses any compatible prefix bytes already stored in Media3 [SimpleCache].
     */
    private suspend fun downloadAudioStreamFast(
        mediaId: String,
        title: String,
        streamUrl: String,
        userAgent: String,
        clientLabel: String,
        finalFile: File,
        partFile: File,
        partialCache: CacheSaveOutcome.PartialAvailable?,
    ): StreamDownloadOutcome {
        return try {
            // If we have a partial cache prefix with a known total size, probe the first missing chunk
            // to verify the resolved stream is byte-identical (same total length) before reusing cached bytes.
            var startOffset = 0L
            var preloadedChunkBytes: ByteArray? = null
            var totalBytes = -1L

            if (partialCache != null &&
                partialCache.knownTotalBytes > partialCache.cachedPrefixBytes &&
                partialCache.cachedPrefixBytes >= MIN_PARTIAL_REUSE_BYTES
            ) {
                val probeStart = partialCache.cachedPrefixBytes
                val probeEnd = minOf(probeStart + CHUNK_SIZE_BYTES - 1L, partialCache.knownTotalBytes - 1L)
                val probeReq = Request.Builder()
                    .url(streamUrl)
                    .header("User-Agent", userAgent)
                    .header("Range", "bytes=$probeStart-$probeEnd")
                    .get()
                    .build()

                okHttpClient.newCall(probeReq).execute().use { resp ->
                    when (resp.code) {
                        403 -> return StreamDownloadOutcome.Http403("HTTP 403 ($clientLabel)")
                        206 -> {
                            val serverTotal = parseTotalBytesFromContentRange(resp.header("Content-Range"))
                            if (serverTotal != null && serverTotal == partialCache.knownTotalBytes) {
                                preloadedChunkBytes = resp.body?.bytes()
                                totalBytes = serverTotal
                                startOffset = probeStart
                            }
                        }
                        in 500..599, 429 -> return StreamDownloadOutcome.RetryableError("HTTP ${resp.code} while probing stream")
                    }
                }
            }

            val downloadedCounter = AtomicLong(0L)
            val lastReportedPct = AtomicInteger(0)

            suspend fun reportProgress(currentBytes: Long, total: Long) {
                if (total <= 0L) return
                val pct = ((currentBytes * 100L) / total).toInt().coerceIn(1, 99)
                val prev = lastReportedPct.get()
                if (pct - prev >= 3 && lastReportedPct.compareAndSet(prev, pct)) {
                    _activeDownloads.update { map ->
                        map + (mediaId to ActiveDownloadState(mediaId, title, pct))
                    }
                    database.downloadAndCacheDao().upsertDownload(
                        DownloadEntryEntity(
                            mediaId = mediaId,
                            localFilePath = finalFile.absolutePath,
                            status = DownloadStatus.DOWNLOADING,
                            progressPercent = pct,
                            expectedBytes = total,
                            actualBytes = currentBytes,
                        ),
                    )
                }
            }

            // Case 1: Compatible partial cache hit — copy cached prefix directly from SimpleCache, then fetch only missing tail!
            val tailChunk = preloadedChunkBytes
            if (partialCache != null && startOffset > 0L && totalBytes > 0L && tailChunk != null) {
                val copiedPrefix = copyCachePrefixToFile(
                    cacheKey = partialCache.cacheKey,
                    length = startOffset,
                    destFile = partFile,
                )
                if (copiedPrefix == startOffset) {
                    RandomAccessFile(partFile, "rw").use { raf ->
                        raf.setLength(totalBytes)
                        val channel = raf.channel
                        writeAllAtPosition(channel, tailChunk, startOffset)
                        val alreadyDone = startOffset + tailChunk.size.toLong()
                        downloadedCounter.set(alreadyDone)
                        reportProgress(alreadyDone, totalBytes)

                        val remainingRanges = buildChunkRanges(alreadyDone, totalBytes, CHUNK_SIZE_BYTES)
                        if (remainingRanges.isNotEmpty()) {
                            val parallelErr = downloadChunksInParallel(
                                streamUrl = streamUrl,
                                userAgent = userAgent,
                                clientLabel = clientLabel,
                                ranges = remainingRanges,
                                channel = channel,
                                downloadedCounter = downloadedCounter,
                                totalBytes = totalBytes,
                                onProgress = { done -> reportProgress(done, totalBytes) },
                            )
                            if (parallelErr != null) return parallelErr
                        }
                    }
                    Timber.i(
                        "Reused %d cached bytes + fast-downloaded %d remaining bytes for %s",
                        startOffset,
                        totalBytes - startOffset,
                        mediaId,
                    )
                    return StreamDownloadOutcome.Success(expectedBytes = totalBytes)
                }
                // If prefix copy unexpectedly came up short, fall through to clean full download
                runCatching { partFile.delete() }
            }

            // Case 2: Standard fast parallel chunked Range download starting at byte 0
            val firstReq = Request.Builder()
                .url(streamUrl)
                .header("User-Agent", userAgent)
                .header("Range", "bytes=0-${CHUNK_SIZE_BYTES - 1L}")
                .get()
                .build()

            var firstChunkBytes: ByteArray? = null
            var rangeTotalBytes = -1L

            okHttpClient.newCall(firstReq).execute().use { resp ->
                val code = resp.code
                if (code == 403) {
                    // Some googlevideo URLs reject Range headers with 403 while permitting a plain GET
                    val plainReq = Request.Builder()
                        .url(streamUrl)
                        .header("User-Agent", userAgent)
                        .get()
                        .build()
                    okHttpClient.newCall(plainReq).execute().use { plainResp ->
                        if (plainResp.code == 403) {
                            return StreamDownloadOutcome.Http403("HTTP 403 ($clientLabel)")
                        }
                        if (plainResp.code != 200) {
                            return if (plainResp.code in 500..599 || plainResp.code == 429) {
                                StreamDownloadOutcome.RetryableError("HTTP ${plainResp.code} on plain GET ($clientLabel)")
                            } else {
                                StreamDownloadOutcome.FatalCorrupt("HTTP ${plainResp.code} on plain GET")
                            }
                        }
                        val plainBody = plainResp.body
                            ?: return StreamDownloadOutcome.RetryableError("Empty HTTP body from audio server")
                        val expected = plainBody.contentLength().coerceAtLeast(0L)
                        var written = 0L
                        FileOutputStream(partFile).use { output ->
                            plainBody.byteStream().use { input ->
                                val buffer = ByteArray(64 * 1024)
                                var read = input.read(buffer)
                                while (read != -1) {
                                    if (_isPaused.value) return StreamDownloadOutcome.Paused
                                    output.write(buffer, 0, read)
                                    written += read
                                    reportProgress(written, expected)
                                    read = input.read(buffer)
                                }
                            }
                        }
                        return StreamDownloadOutcome.Success(expectedBytes = if (expected > 0L) expected else written)
                    }
                }
                if (code != 200 && code != 206) {
                    val msg = "HTTP $code while downloading audio stream"
                    return if (code in 500..599 || code == 429) {
                        StreamDownloadOutcome.RetryableError(msg)
                    } else {
                        StreamDownloadOutcome.FatalCorrupt(msg)
                    }
                }
                val body = resp.body ?: return StreamDownloadOutcome.RetryableError("Empty HTTP body from audio server")

                if (code == 200) {
                    // Server ignored Range header and sent full response directly — stream fast with 64 KB buffer
                    val expected = body.contentLength().coerceAtLeast(0L)
                    var written = 0L
                    FileOutputStream(partFile).use { output ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            var read = input.read(buffer)
                            while (read != -1) {
                                if (_isPaused.value) return StreamDownloadOutcome.Paused
                                output.write(buffer, 0, read)
                                written += read
                                reportProgress(written, expected)
                                read = input.read(buffer)
                            }
                        }
                    }
                    return StreamDownloadOutcome.Success(expectedBytes = if (expected > 0L) expected else written)
                }

                // HTTP 206 Partial Content — read first 512 KB chunk & extract full Content-Range total size
                rangeTotalBytes = parseTotalBytesFromContentRange(resp.header("Content-Range"))
                    ?: body.contentLength().coerceAtLeast(0L)
                firstChunkBytes = body.bytes()
            }

            val chunk0 = firstChunkBytes ?: return StreamDownloadOutcome.RetryableError("Empty initial chunk")
            if (rangeTotalBytes <= chunk0.size.toLong()) {
                partFile.writeBytes(chunk0)
                return StreamDownloadOutcome.Success(expectedBytes = chunk0.size.toLong())
            }

            RandomAccessFile(partFile, "rw").use { raf ->
                raf.setLength(rangeTotalBytes)
                val channel = raf.channel
                writeAllAtPosition(channel, chunk0, 0L)
                downloadedCounter.set(chunk0.size.toLong())
                reportProgress(chunk0.size.toLong(), rangeTotalBytes)

                val remainingRanges = buildChunkRanges(chunk0.size.toLong(), rangeTotalBytes, CHUNK_SIZE_BYTES)
                val parallelErr = downloadChunksInParallel(
                    streamUrl = streamUrl,
                    userAgent = userAgent,
                    clientLabel = clientLabel,
                    ranges = remainingRanges,
                    channel = channel,
                    downloadedCounter = downloadedCounter,
                    totalBytes = rangeTotalBytes,
                    onProgress = { done -> reportProgress(done, rangeTotalBytes) },
                )
                if (parallelErr != null) return parallelErr
            }

            StreamDownloadOutcome.Success(expectedBytes = rangeTotalBytes)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ioe: IOException) {
            Timber.w(ioe, "Transient download IO error for %s", mediaId)
            StreamDownloadOutcome.RetryableError(ioe.localizedMessage ?: "Transient network interruption")
        }
    }

    private suspend fun downloadChunksInParallel(
        streamUrl: String,
        userAgent: String,
        clientLabel: String,
        ranges: List<LongRange>,
        channel: FileChannel,
        downloadedCounter: AtomicLong,
        totalBytes: Long,
        onProgress: suspend (Long) -> Unit,
    ): StreamDownloadOutcome? {
        val chunkSemaphore = Semaphore(MAX_PARALLEL_CHUNKS_PER_TRACK)
        var firstError: StreamDownloadOutcome? = null

        coroutineScope {
            val jobs = ranges.map { range ->
                async(Dispatchers.IO) {
                    chunkSemaphore.withPermit {
                        if (_isPaused.value) {
                            if (firstError == null) firstError = StreamDownloadOutcome.Paused
                            return@withPermit
                        }
                        if (firstError != null) return@withPermit

                        var chunkSuccess = false
                        var lastChunkErr: StreamDownloadOutcome = StreamDownloadOutcome.RetryableError("Chunk failed")
                        for (retry in 0..CHUNK_RETRY_COUNT) {
                            if (_isPaused.value) {
                                firstError = StreamDownloadOutcome.Paused
                                return@withPermit
                            }
                            if (firstError != null) return@withPermit
                            try {
                                val req = Request.Builder()
                                    .url(streamUrl)
                                    .header("User-Agent", userAgent)
                                    .header("Range", "bytes=${range.first}-${range.last}")
                                    .get()
                                    .build()
                                okHttpClient.newCall(req).execute().use { resp ->
                                    when (resp.code) {
                                        403 -> {
                                            lastChunkErr = StreamDownloadOutcome.Http403("HTTP 403 ($clientLabel)")
                                            return@use
                                        }
                                        206 -> {
                                            val bytes = resp.body?.bytes()
                                            val expectedLen = (range.last - range.first + 1L).toInt()
                                            if (bytes != null && bytes.size >= expectedLen) {
                                                writeAllAtPosition(channel, bytes, range.first, expectedLen)
                                                val totalDone = downloadedCounter.addAndGet(expectedLen.toLong())
                                                onProgress(totalDone.coerceAtMost(totalBytes))
                                                chunkSuccess = true
                                                return@use
                                            } else {
                                                lastChunkErr = StreamDownloadOutcome.RetryableError("Short chunk read")
                                            }
                                        }
                                        200 -> {
                                            // Never write full-body HTTP 200 bytes at a non-zero range offset (corrupts file)
                                            lastChunkErr = StreamDownloadOutcome.RetryableError(
                                                "Server returned HTTP 200 instead of 206 for range chunk",
                                            )
                                        }
                                        else -> {
                                            lastChunkErr = StreamDownloadOutcome.RetryableError("HTTP ${resp.code} on range chunk")
                                        }
                                    }
                                }
                            } catch (ioe: IOException) {
                                lastChunkErr = StreamDownloadOutcome.RetryableError(
                                    ioe.localizedMessage ?: "Chunk network drop",
                                )
                            }
                            if (chunkSuccess || lastChunkErr is StreamDownloadOutcome.Http403) break
                            delay((retry + 1) * 200L)
                        }
                        if (!chunkSuccess && firstError == null) {
                            firstError = lastChunkErr
                        }
                    }
                }
            }
            jobs.awaitAll()
        }
        return firstError
    }

    private fun writeAllAtPosition(
        channel: FileChannel,
        bytes: ByteArray,
        position: Long,
        length: Int = bytes.size,
    ) {
        val buf = ByteBuffer.wrap(bytes, 0, length)
        var pos = position
        while (buf.hasRemaining()) {
            val written = channel.write(buf, pos)
            if (written <= 0) break
            pos += written
        }
    }

    private fun buildChunkRanges(startOffset: Long, totalBytes: Long, chunkSize: Long): List<LongRange> {
        val ranges = mutableListOf<LongRange>()
        var cursor = startOffset
        while (cursor < totalBytes) {
            val end = minOf(cursor + chunkSize - 1L, totalBytes - 1L)
            ranges += cursor..end
            cursor = end + 1L
        }
        return ranges
    }

    private fun parseTotalBytesFromContentRange(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val totalPart = header.substringAfterLast('/', "").trim()
        return totalPart.toLongOrNull()?.takeIf { it > 0L }
    }

    private fun copyCachePrefixToFile(
        cacheKey: String,
        length: Long,
        destFile: File,
    ): Long {
        val cache = getOrCreatePlaybackCache()
        val cacheDataSource = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(null)
            .setCacheWriteDataSinkFactory(null)
            .createDataSource()
        val dataSpec = DataSpec.Builder()
            .setUri(Uri.parse(if (cacheKey.contains("://")) cacheKey else "cache://$cacheKey"))
            .setKey(cacheKey)
            .setPosition(0L)
            .setLength(length)
            .build()
        var copied = 0L
        return try {
            cacheDataSource.open(dataSpec)
            FileOutputStream(destFile).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (copied < length) {
                    val toRead = minOf(buffer.size.toLong(), length - copied).toInt()
                    val read = cacheDataSource.read(buffer, 0, toRead)
                    if (read == androidx.media3.common.C.RESULT_END_OF_INPUT || read <= 0) break
                    output.write(buffer, 0, read)
                    copied += read
                }
            }
            copied
        } catch (t: Throwable) {
            Timber.w(t, "Failed copying cache prefix for key=%s", cacheKey)
            0L
        } finally {
            runCatching { cacheDataSource.close() }
        }
    }

    /**
     * Inspects Media3 [SimpleCache] across all candidate keys (`mediaId`, saved `cacheKey`, song `uri`)
     * to promote cached audio directly into `filesDir/downloads/` with ZERO network re-download whenever
     * the song is completely cached on disk, or return a verified partial prefix for zero-waste resume.
     */
    private suspend fun trySaveDirectlyFromPlaybackCache(track: InnertubeTrack): CacheSaveOutcome {
        val mediaId = track.mediaId
        val cacheEntry = database.downloadAndCacheDao().getCacheEntry(mediaId)
        val existingSong = database.songDao().getSongById(mediaId)
        val cache = getOrCreatePlaybackCache()

        val candidateKeys = listOfNotNull(
            mediaId.takeIf { it.isNotBlank() },
            cacheEntry?.cacheKey?.takeIf { it.isNotBlank() },
            existingSong?.uri?.takeIf { it.startsWith("http://") || it.startsWith("https://") },
        ).distinct()

        var bestKey: String? = null
        var bestPrefix = 0L
        var bestContentLength = -1L
        var bestIsComplete = false

        for (key in candidateKeys) {
            val spans = runCatching { cache.getCachedSpans(key) }.getOrNull().orEmpty()
            if (spans.isEmpty()) continue
            var contiguousFromZero = 0L
            for (span in spans) {
                if (!span.isCached) continue
                if (span.position <= contiguousFromZero) {
                    val spanEnd = span.position + span.length
                    if (spanEnd > contiguousFromZero) {
                        contiguousFromZero = spanEnd
                    }
                } else {
                    break
                }
            }
            if (contiguousFromZero <= 4_096L) continue

            val contentLength = ContentMetadata.getContentLength(cache.getContentMetadata(key))
            val isComplete = contentLength > 4_096L && contiguousFromZero >= contentLength

            if (isComplete || (!bestIsComplete && contiguousFromZero > bestPrefix)) {
                bestKey = key
                bestPrefix = contiguousFromZero
                bestContentLength = contentLength
                bestIsComplete = isComplete
                if (isComplete) break
            }
        }

        val resolvedKey = bestKey ?: return CacheSaveOutcome.NotCached

        // If we know the exact total size and it's NOT 100% cached yet, return partial prefix immediately
        // so the parallel Range downloader reuses every cached byte and fetches only the remaining tail!
        if (bestContentLength > 4_096L && bestPrefix < bestContentLength) {
            Timber.i(
                "Partial cache hit for %s: %d / %d bytes on disk — reusing prefix & fetching remaining tail",
                mediaId,
                bestPrefix,
                bestContentLength,
            )
            return CacheSaveOutcome.PartialAvailable(
                cacheKey = resolvedKey,
                cachedPrefixBytes = bestPrefix,
                knownTotalBytes = bestContentLength,
            )
        }

        val extractLength = if (bestContentLength > 4_096L) bestContentLength else bestPrefix
        val tempFile = File(downloadsDir, "$mediaId.cache.part")
        var finalFile: File? = null

        return try {
            val cacheDataSource = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(null)
                .setCacheWriteDataSinkFactory(null)
                .createDataSource()

            val dataSpec = DataSpec.Builder()
                .setUri(Uri.parse(if (resolvedKey.contains("://")) resolvedKey else "cache://$resolvedKey"))
                .setKey(resolvedKey)
                .setPosition(0L)
                .setLength(extractLength)
                .build()

            var copiedBytes = 0L
            var lastPct = 0
            val headerProbe = ByteArray(16)
            var headerProbeLength = 0

            try {
                cacheDataSource.open(dataSpec)
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (copiedBytes < extractLength) {
                        if (_isPaused.value) {
                            runCatching { tempFile.delete() }
                            return CacheSaveOutcome.NotCached
                        }
                        val toRead = minOf(buffer.size.toLong(), extractLength - copiedBytes).toInt()
                        val read = cacheDataSource.read(buffer, 0, toRead)
                        if (read == androidx.media3.common.C.RESULT_END_OF_INPUT || read <= 0) break
                        if (headerProbeLength < headerProbe.size) {
                            val toCopy = minOf(read, headerProbe.size - headerProbeLength)
                            System.arraycopy(buffer, 0, headerProbe, headerProbeLength, toCopy)
                            headerProbeLength += toCopy
                        }
                        output.write(buffer, 0, read)
                        copiedBytes += read
                        val pct = ((copiedBytes * 100L) / extractLength).toInt().coerceIn(1, 99)
                        if (pct - lastPct >= 10) {
                            lastPct = pct
                            _activeDownloads.update { map ->
                                map + (mediaId to ActiveDownloadState(mediaId, track.title, pct))
                            }
                        }
                    }
                }
            } finally {
                runCatching { cacheDataSource.close() }
            }

            if (copiedBytes < extractLength) {
                runCatching { tempFile.delete() }
                return CacheSaveOutcome.NotCached
            }

            val ext = detectAudioExtension(existingSong?.mimeType, headerProbe, headerProbeLength)
            finalFile = File(downloadsDir, "$mediaId.$ext")
            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                runCatching { tempFile.delete() }
            }

            val expectedForValidation = if (bestContentLength > 4_096L) bestContentLength else 0L
            when (val validation = CorruptFileValidator.validate(finalFile, expectedBytes = expectedForValidation)) {
                is FileValidationResult.Healthy -> {
                    // When ContentMetadata had no contentLength, verify decoded duration covers full track
                    val expectedDurationMs = track.durationMs.takeIf { it > 0L } ?: existingSong?.durationMs ?: 0L
                    val decodedDurationMs = validation.durationUs / 1_000L
                    if (bestContentLength <= 4_096L &&
                        expectedDurationMs > 10_000L &&
                        decodedDurationMs in 1L until (expectedDurationMs * 0.90).toLong()
                    ) {
                        Timber.i(
                            "Cached audio for %s is partial (%d ms / %d ms) — falling back to fast download",
                            mediaId,
                            decodedDurationMs,
                            expectedDurationMs,
                        )
                        runCatching { finalFile.delete() }
                        return CacheSaveOutcome.NotCached
                    }

                    if (existingSong == null) {
                        database.songDao().upsertPreservingUserState(
                            listOf(
                                SongEntity(
                                    mediaId = mediaId,
                                    uri = "https://music.youtube.com/watch?v=$mediaId",
                                    title = track.title,
                                    artist = track.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                                    album = track.album ?: "Single",
                                    durationMs = track.durationMs,
                                    artworkUri = track.thumbnailUrl,
                                    source = TrackSource.PLAYLIST.name,
                                ),
                            ),
                        )
                    }
                    database.downloadAndCacheDao().upsertDownload(
                        DownloadEntryEntity(
                            mediaId = mediaId,
                            localFilePath = finalFile.absolutePath,
                            status = DownloadStatus.COMPLETED,
                            progressPercent = 100,
                            expectedBytes = validation.actualBytes,
                            actualBytes = validation.actualBytes,
                            checksumSha256 = validation.checksumSha256,
                            verifiedAtMs = System.currentTimeMillis(),
                            errorMessage = null,
                            updatedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    _sessionBatchSummary.update { it.copy(completedCount = it.completedCount + 1) }
                    scope.launch {
                        cacheOfflineArtwork(mediaId, track.thumbnailUrl ?: existingSong?.artworkUri)
                    }
                    Timber.i(
                        "Saved cached track directly offline for %s (%d bytes, zero network, key=%s)",
                        mediaId,
                        validation.actualBytes,
                        resolvedKey,
                    )
                    CacheSaveOutcome.SavedComplete
                }
                is FileValidationResult.Corrupt -> {
                    Timber.w("Cached extraction failed validation for %s (%s) — falling back to fast download", mediaId, validation.reason)
                    runCatching { finalFile.delete() }
                    CacheSaveOutcome.NotCached
                }
            }
        } catch (ce: CancellationException) {
            runCatching { tempFile.delete() }
            throw ce
        } catch (t: Throwable) {
            Timber.w(t, "Direct cache extraction skipped for %s — falling back to fast download", mediaId)
            runCatching { tempFile.delete() }
            runCatching { finalFile?.delete() }
            CacheSaveOutcome.NotCached
        }
    }

    private fun detectAudioExtension(mimeType: String?, header: ByteArray, headerLength: Int): String {
        if (!mimeType.isNullOrBlank()) {
            when {
                mimeType.contains("mpeg", true) || mimeType.contains("mp3", true) -> return "mp3"
                mimeType.contains("webm", true) -> return "webm"
                mimeType.contains("ogg", true) || mimeType.contains("opus", true) -> return "ogg"
                mimeType.contains("mp4", true) || mimeType.contains("m4a", true) || mimeType.contains("aac", true) -> return "m4a"
            }
        }
        if (headerLength >= 8) {
            // MP4 / M4A ftyp box at offset 4..7
            if (header[4] == 'f'.code.toByte() &&
                header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() &&
                header[7] == 'p'.code.toByte()
            ) {
                return "m4a"
            }
            // WebM / Matroska EBML header: 0x1A 0x45 0xDF 0xA3
            if (header[0] == 0x1A.toByte() &&
                header[1] == 0x45.toByte() &&
                header[2] == 0xDF.toByte() &&
                header[3] == 0xA3.toByte()
            ) {
                return "webm"
            }
            // Ogg container: "OggS"
            if (header[0] == 'O'.code.toByte() &&
                header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() &&
                header[3] == 'S'.code.toByte()
            ) {
                return "ogg"
            }
            // MP3 ID3 tag or MPEG sync frame
            val isId3 = header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()
            val isMpegSync = header[0] == 0xFF.toByte() && (header[1].toInt() and 0xE0) == 0xE0
            if (isId3 || isMpegSync) {
                return "mp3"
            }
        }
        return "m4a"
    }

    private suspend fun markFailedDownload(mediaId: String, reason: String) {
        val isTransientOffline = reason.contains("Unable to resolve host", true) ||
            reason.contains("UnknownHostException", true) ||
            reason.contains("Failed to connect", true)
        if (!isTransientOffline) {
            com.example.system.BugReporter.reportNonFatal(
                category = "download",
                title = "Download failed: ${reason.take(60)}",
                details = "mediaId=$mediaId\nreason=$reason",
                fingerprintSeed = "dl-${reason.take(40)}",
            )
        }
        database.downloadAndCacheDao().upsertDownload(
            DownloadEntryEntity(
                mediaId = mediaId,
                localFilePath = "",
                status = DownloadStatus.FAILED,
                progressPercent = 0,
                errorMessage = reason,
            ),
        )
    }

    private suspend fun cacheOfflineArtwork(mediaId: String, artworkUrl: String?) {
        if (artworkUrl.isNullOrBlank() || !artworkUrl.startsWith("http")) return
        runCatching {
            val existingCustomArt = database.songDao().getSongById(mediaId)?.customArtworkPath
            if (!existingCustomArt.isNullOrBlank() && File(existingCustomArt).exists()) {
                return
            }
            val targetFile = File(artworkDownloadsDir, "$mediaId.jpg")
            if (targetFile.exists() && targetFile.length() > 512L) {
                database.songDao().updateCustomArtwork(mediaId, targetFile.absolutePath)
                return
            }
            val req = Request.Builder()
                .url(artworkUrl)
                .header("User-Agent", InnertubeClientType.DEFAULT_STREAM_USER_AGENT)
                .get()
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val bytes = resp.body?.bytes()
                    if (bytes != null && bytes.size > 512) {
                        targetFile.writeBytes(bytes)
                        database.songDao().updateCustomArtwork(mediaId, targetFile.absolutePath)
                    }
                }
            }
        }.onFailure {
            Timber.d(it, "Optional offline artwork caching skipped for %s", mediaId)
        }
    }

    fun release() {
        cancelAllDownloads()
        runCatching { simpleCache?.release() }
        simpleCache = null
    }

    companion object {
        private const val MAX_CONCURRENT_DOWNLOADS = 3
        private const val MAX_DOWNLOAD_ATTEMPTS = 4
        private const val CHUNK_SIZE_BYTES = 512L * 1024L
        private const val PRELOAD_PREFIX_BYTES = 256L * 1024L
        private const val MIN_PRELOAD_HIT_BYTES = 64L * 1024L
        private const val MAX_PARALLEL_CHUNKS_PER_TRACK = 4
        private const val CHUNK_RETRY_COUNT = 2
        private const val MIN_PARTIAL_REUSE_BYTES = 64L * 1024L

        internal fun resolveDataSpecWithUserAgent(
            dataSpec: DataSpec,
            userAgentResolver: (String) -> String?,
        ): DataSpec {
            val uriStr = dataSpec.uri.toString()
            val effectiveUa = userAgentResolver(uriStr)?.takeIf { it.isNotBlank() }
                ?: InnertubeClientType.DEFAULT_STREAM_USER_AGENT
            val updatedHeaders = dataSpec.httpRequestHeaders.toMutableMap()
            updatedHeaders["User-Agent"] = effectiveUa
            return dataSpec.withRequestHeaders(updatedHeaders)
        }
    }

    /**
     * Splits unbounded `googlevideo.com` stream reads into fixed [chunkSizeBytes] HTTP Range
     * requests so ExoPlayer avoids YouTube's single-stream CDN throttling.
     */
    private class ChunkedRangeDataSource(
        private val upstream: DataSource,
        private val chunkSizeBytes: Long,
    ) : DataSource {
        private var baseSpec: DataSpec? = null
        private var chunkedActive = false
        private var currentPosition = 0L
        private var totalLength = C.LENGTH_UNSET.toLong()
        private var chunkBytesRead = 0L
        private var upstreamOpen = false

        override fun addTransferListener(transferListener: TransferListener) {
            upstream.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            baseSpec = dataSpec
            currentPosition = dataSpec.position
            totalLength = C.LENGTH_UNSET.toLong()
            chunkBytesRead = 0L
            val host = dataSpec.uri.host.orEmpty().lowercase()
            chunkedActive = host.contains("googlevideo.com") && dataSpec.length == C.LENGTH_UNSET.toLong()

            if (!chunkedActive) {
                upstreamOpen = true
                return upstream.open(dataSpec)
            }

            openChunk(currentPosition)
            return if (totalLength != C.LENGTH_UNSET.toLong() && totalLength > currentPosition) {
                totalLength - currentPosition
            } else {
                C.LENGTH_UNSET.toLong()
            }
        }

        private fun openChunk(position: Long) {
            val spec = baseSpec ?: error("Missing base DataSpec")
            val chunkLen = if (totalLength != C.LENGTH_UNSET.toLong()) {
                minOf(chunkSizeBytes, (totalLength - position).coerceAtLeast(0L))
            } else {
                chunkSizeBytes
            }
            val chunkSpec = spec.buildUpon()
                .setPosition(position)
                .setLength(chunkLen)
                .build()
            upstream.open(chunkSpec)
            upstreamOpen = true
            chunkBytesRead = 0L

            if (totalLength == C.LENGTH_UNSET.toLong()) {
                val contentRange = upstream.responseHeaders.entries
                    .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
                    ?.value
                    ?.firstOrNull()
                val parsedTotal = contentRange?.substringAfterLast('/')?.toLongOrNull()
                if (parsedTotal != null && parsedTotal > 0L) {
                    totalLength = parsedTotal
                }
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (!chunkedActive) {
                return upstream.read(buffer, offset, length)
            }
            if (totalLength != C.LENGTH_UNSET.toLong() && currentPosition >= totalLength) {
                return C.RESULT_END_OF_INPUT
            }
            val bytes = upstream.read(buffer, offset, length)
            if (bytes != C.RESULT_END_OF_INPUT) {
                currentPosition += bytes
                chunkBytesRead += bytes
                return bytes
            }
            if (chunkBytesRead <= 0L) {
                return C.RESULT_END_OF_INPUT
            }
            if (totalLength != C.LENGTH_UNSET.toLong() && currentPosition >= totalLength) {
                return C.RESULT_END_OF_INPUT
            }
            runCatching { upstream.close() }
            upstreamOpen = false
            openChunk(currentPosition)
            val nextBytes = upstream.read(buffer, offset, length)
            if (nextBytes != C.RESULT_END_OF_INPUT) {
                currentPosition += nextBytes
                chunkBytesRead += nextBytes
            }
            return nextBytes
        }

        override fun getUri(): Uri? = upstream.uri

        override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

        override fun close() {
            baseSpec = null
            chunkedActive = false
            if (upstreamOpen) {
                upstreamOpen = false
                upstream.close()
            }
        }
    }
}
