package com.example.playback

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.cubicmusic.innertube.InnertubeClientType
import com.cubicmusic.innertube.InnertubeTrack
import com.cubicmusic.innertube.SearchFilter
import com.example.CubicMusicApplication
import com.example.MainActivity
import com.example.R
import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.data.db.entities.SongEntity
import com.example.widget.CubicMusicWidgetProvider
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Production Media3 MediaLibraryService hosting the dual-player Cubic Music audio engine.
 *
 * - Cache-backed Media3 ExoPlayers (Deck A & Deck B)
 * - Automatic stream source recovery via Audius / Innertube fallbacks
 * - ConnectivityManager callback for auto-resume after transient network drops
 * - Background playback, lock-screen controls, Bluetooth/headset keys
 * - Full Android Auto browse tree (Favorites, Playlists, Downloaded, Recently Played, All Songs, Search)
 * - Live Homescreen AppWidget synchronization
 */
@OptIn(UnstableApi::class)
class PlayerServiceModern : MediaLibraryService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var engine: DualPlayerCrossfadeController
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var noisyReceiverRegistered: Boolean = false
    private var customForegroundActive: Boolean = false

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (YouTubeIFrameFallbackBridge.state.value.isActive &&
                    YouTubeIFrameFallbackBridge.state.value.isPlaying
                ) {
                    Timber.i("Audio becoming noisy — pausing YouTube fallback playback")
                    YouTubeIFrameFallbackBridge.pause()
                }
            }
        }
    }

    private val librarySessionCallback = object : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = buildFolderItem(
                id = ROOT_ID,
                title = "Music Stream Pro",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            )
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val app = application as? CubicMusicApplication
                ?: return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))

            return serviceScope.future(Dispatchers.IO) {
                val repo = app.libraryRepository
                val items: List<MediaItem> = when {
                    parentId == ROOT_ID -> listOf(
                        buildFolderItem(NODE_FAVORITES, "Favorites", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                        buildFolderItem(NODE_PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
                        buildFolderItem(NODE_DOWNLOADED, "Downloaded Offline", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                        buildFolderItem(NODE_RECENT, "Recently Played", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                        buildFolderItem(NODE_ALL_SONGS, "All Songs", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                    )

                    parentId == NODE_FAVORITES -> {
                        repo.favoriteSongsFlow.first().map { it.toAudioTrack().toMediaItem() }
                    }

                    parentId == NODE_DOWNLOADED -> {
                        repo.downloadedSongsFlow.first().map { it.toAudioTrack().toMediaItem() }
                    }

                    parentId == NODE_RECENT -> {
                        val all = repo.allSongsFlow.first().associateBy { it.mediaId }
                        repo.recentHistoryFlow.first()
                            .mapNotNull { ev -> all[ev.mediaId]?.toAudioTrack()?.toMediaItem() }
                            .distinctBy { it.mediaId }
                            .take(40)
                    }

                    parentId == NODE_ALL_SONGS -> {
                        val songs = repo.allSongsFlow.first()
                        if (songs.isNotEmpty()) {
                            songs.map { it.toAudioTrack().toMediaItem() }
                        } else {
                            PlaybackServiceBridge.cachedLocalTracks.map { it.toMediaItem() }
                        }
                    }

                    parentId == NODE_PLAYLISTS -> {
                        repo.playlistsWithCountsFlow.first().map { pl ->
                            buildFolderItem(
                                id = "$PREFIX_PLAYLIST${pl.playlist.playlistId}",
                                title = "${pl.playlist.name} (${pl.songCount})",
                                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            )
                        }
                    }

                    parentId.startsWith(PREFIX_PLAYLIST) -> {
                        val plId = parentId.removePrefix(PREFIX_PLAYLIST).toLongOrNull()
                        if (plId != null) {
                            repo.observeSongsInPlaylist(plId).first().map { it.toAudioTrack().toMediaItem() }
                        } else {
                            emptyList()
                        }
                    }

                    else -> emptyList()
                }
                LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
            }
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val app = application as? CubicMusicApplication
                ?: return Futures.immediateFuture(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))

            return serviceScope.future(Dispatchers.IO) {
                val song = app.database.songDao().getSongById(mediaId)
                if (song != null) {
                    LibraryResult.ofItem(song.toAudioTrack().toMediaItem(), null)
                } else {
                    val cached = PlaybackServiceBridge.cachedLocalTracks.firstOrNull { it.mediaId == mediaId }
                    if (cached != null) {
                        LibraryResult.ofItem(cached.toMediaItem(), null)
                    } else {
                        LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                    }
                }
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            val app = application as? CubicMusicApplication
                ?: return Futures.immediateFuture(LibraryResult.ofVoid(params))

            return serviceScope.future(Dispatchers.IO) {
                val count = searchLibrarySongs(app, query).size
                session.notifySearchResultChanged(browser, query, count, params)
                LibraryResult.ofVoid(params)
            }
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val app = application as? CubicMusicApplication
                ?: return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))

            return serviceScope.future(Dispatchers.IO) {
                val matches = searchLibrarySongs(app, query).map { it.toAudioTrack().toMediaItem() }
                LibraryResult.ofItemList(ImmutableList.copyOf(matches), params)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val app = application as? CubicMusicApplication
                ?: return Futures.immediateFuture(mediaItems)

            return serviceScope.future(Dispatchers.IO) {
                val resolved = mediaItems.map { item ->
                    if (item.localConfiguration != null) {
                        item
                    } else {
                        val dbSong = app.database.songDao().getSongById(item.mediaId)
                        dbSong?.toAudioTrack()?.toMediaItem() ?: item
                    }
                }.toMutableList()
                resolved
            }
        }
    }

    private suspend fun searchLibrarySongs(app: CubicMusicApplication, query: String): List<SongEntity> {
        val q = query.trim().lowercase()
        val songs = app.libraryRepository.allSongsFlow.first()
        if (q.isEmpty()) return songs.take(20)
        return songs.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q)
        }.take(30)
    }

    private fun buildFolderItem(id: String, title: String, mediaType: Int): MediaItem {
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(mediaType)
                    .build(),
            )
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        Timber.i("PlayerServiceModern starting…")

        val app = application as? CubicMusicApplication
        val downloadAndCache = app?.downloadAndCacheManager
        val innertubeRepo = app?.innertubeRepository

        engine = DualPlayerCrossfadeController(
            context = applicationContext,
            dataSourceFactory = downloadAndCache?.buildPlaybackDataSourceFactory(
                offlineOnly = false,
                userAgentResolver = { uri -> innertubeRepo?.lookupUserAgentForUrl(uri) },
            ),
            offlineUriResolver = { mediaId -> downloadAndCache?.resolveVerifiedDownloadUri(mediaId) },
            cacheCheckResolver = { mediaId, uri -> downloadAndCache?.isTrackCachedOrDownloaded(mediaId, uri) == true },
            streamRecoveryResolver = { failingTrack, failedClientNames, httpStatusCode ->
                // Offline-first check: if a verified local download exists, play it directly with zero network calls
                val verifiedLocalUri = downloadAndCache?.resolveVerifiedDownloadUri(failingTrack.mediaId)
                if (verifiedLocalUri != null) {
                    failingTrack.copy(uri = verifiedLocalUri, resolvedClientName = "LOCAL_DOWNLOAD")
                } else if (innertubeRepo == null) {
                    null
                } else {
                    // Never reuse a cached googlevideo.com URL after a 403 or source error
                    innertubeRepo.evictCachedStream(failingTrack.mediaId, failingTrack.uri)
                    downloadAndCache?.evictCachedStreamUrl(failingTrack.uri)
                    if (failedClientNames.isNotEmpty() || httpStatusCode != null) {
                        downloadAndCache?.evictIncompleteCacheForMediaId(failingTrack.mediaId)
                    }

                    // Automatically skip clients that return HTTP 403 (such as IOS) on future songs
                    if (httpStatusCode == 403) {
                        failingTrack.resolvedClientName?.let { clientName ->
                            innertubeRepo.recordClientFailedWith403(clientName)
                        }
                    }

                    val excludedClients = failedClientNames.mapNotNull { name ->
                        InnertubeClientType.entries.firstOrNull { it.clientName == name }
                    }.toSet()
                    Timber.w(
                        "Recovering stream for %s after HTTP %s (excluding clients=%s)",
                        failingTrack.mediaId,
                        httpStatusCode?.toString() ?: "N/A",
                        excludedClients.joinToString { it.clientName },
                    )
                    val stub = InnertubeTrack(
                        mediaId = failingTrack.mediaId,
                        title = failingTrack.title,
                        artists = listOf(failingTrack.artist),
                        album = failingTrack.album,
                        durationMs = failingTrack.durationMs,
                        thumbnailUrl = failingTrack.artworkUri,
                    )
                    innertubeRepo.resolvePlayableAudioTrack(
                        track = stub,
                        source = failingTrack.source,
                        forceRefresh = true,
                        excludeClients = excludedClients,
                    ).getOrNull()
                }
            },
            relatedTracksResolver = { seedTrack, existingIds ->
                fetchRelatedAudioTracks(innertubeRepo, seedTrack, existingIds)
            },
            onActivePlayerSwapped = { newPlayer ->
                mediaLibrarySession?.player = wrapPlayerForSession(newPlayer)
            },
            onTrackStartedPlaying = { track ->
                app?.let { cubicApp ->
                    serviceScope.launch {
                        cubicApp.libraryRepository.recordTrackPlayed(track)
                        cubicApp.downloadAndCacheManager.recordStreamCached(track)
                    }
                }
            },
            onTrackPlaybackReady = { track ->
                val workingClient = track.resolvedClientName
                if (!workingClient.isNullOrBlank() && workingClient != "LOCAL_DOWNLOAD") {
                    innertubeRepo?.recordWorkingStreamClient(workingClient)
                    app?.let { cubicApp ->
                        serviceScope.launch(Dispatchers.IO) {
                            runCatching {
                                cubicApp.database.songDao().updateLastWorkingClient(track.mediaId, workingClient)
                            }
                        }
                    }
                }
                app?.let { cubicApp ->
                    serviceScope.launch(Dispatchers.IO) {
                        cubicApp.downloadAndCacheManager.recordStreamCached(track)
                    }
                }
            },
        )

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        YouTubeIFrameFallbackBridge.onCheckSleepTimerEndOfTrack = {
            engine.consumeSleepTimerEndOfTrack()
        }
        YouTubeIFrameFallbackBridge.onAutoplayTracksNeeded = { seedTrack, existingIds ->
            fetchRelatedAudioTracks(innertubeRepo, seedTrack, existingIds)
        }

        mediaLibrarySession = MediaLibrarySession.Builder(
            this,
            wrapPlayerForSession(engine.currentPlayer),
            librarySessionCallback,
        )
            .setId("cubic_music_modern_session")
            .setSessionActivity(sessionActivityIntent)
            .build()

        PlaybackServiceBridge.attachEngine(engine)
        registerNetworkRecoveryCallback()
        registerBecomingNoisyReceiver()

        // Host & keep YouTubeIFrameFallbackBridge alive in the service + foreground notification
        serviceScope.launch {
            YouTubeIFrameFallbackBridge.state
                .distinctUntilChangedBy {
                    listOf(it.isActive, it.videoId, it.track?.title, it.track?.artist, it.isPlaying, it.isBuffering)
                }
                .collectLatest { ytState ->
                    if (ytState.isActive && !ytState.videoId.isNullOrBlank()) {
                        YouTubeIFrameFallbackBridge.ensureBackgroundWebView(applicationContext)
                        if (ytState.isPlaying || ytState.isBuffering) {
                            YouTubeIFrameFallbackBridge.keepAliveInBackground()
                        }
                        postPlaybackForegroundNotification(ytState = ytState)
                    } else if (customForegroundActive) {
                        val exoActive = engine.currentPlayer.playWhenReady && engine.currentPlayer.mediaItemCount > 0
                        if (!exoActive) {
                            customForegroundActive = false
                            runCatching {
                                ServiceCompat.stopForeground(this@PlayerServiceModern, ServiceCompat.STOP_FOREGROUND_DETACH)
                            }
                        } else {
                            customForegroundActive = false
                        }
                    }
                }
        }

        // Keep Homescreen AppWidgets automatically synced with live ExoPlayer & YouTube IFrame playback state
        serviceScope.launch {
            PlaybackServiceBridge.playbackState
                .distinctUntilChangedBy { Triple(it.currentTrack?.mediaId, it.isPlaying, it.activeDeckLabel) }
                .collectLatest {
                    CubicMusicWidgetProvider.requestUpdate(applicationContext)
                }
        }
        serviceScope.launch {
            YouTubeIFrameFallbackBridge.state
                .distinctUntilChangedBy { Triple(it.isActive, it.track?.mediaId, it.isPlaying) }
                .collectLatest {
                    CubicMusicWidgetProvider.requestUpdate(applicationContext)
                }
        }

        // Persist last-played track, queue, and position off the main thread (immediately on transitions, every ~6s while playing)
        serviceScope.launch(Dispatchers.IO) {
            PlaybackServiceBridge.playbackState
                .distinctUntilChangedBy {
                    listOf(it.currentTrack?.mediaId, it.currentIndex, it.isPlaying, it.shuffleEnabled, it.repeatMode, it.positionMs / 6_000L)
                }
                .collectLatest {
                    if (!YouTubeIFrameFallbackBridge.state.value.isActive) {
                        persistCurrentPlaybackSnapshot()
                    }
                }
        }
        serviceScope.launch(Dispatchers.IO) {
            YouTubeIFrameFallbackBridge.state
                .distinctUntilChangedBy {
                    listOf(it.isActive, it.track?.mediaId, it.currentIndex, it.isPlaying, it.shuffleEnabled, it.repeatMode, it.positionMs / 6_000L)
                }
                .collectLatest { ytState ->
                    if (ytState.isActive) {
                        persistCurrentPlaybackSnapshot()
                    }
                }
        }

        if (app != null) {
            serviceScope.launch {
                app.dspPreferencesRepository.dspSettingsFlow.collectLatest { settings ->
                    engine.updateDspSettings(settings)
                }
            }
            serviceScope.launch {
                app.offlineAndCachePreferences.settingsFlow.collectLatest { storage ->
                    engine.updateStorageSettings(storage)
                    innertubeRepo?.setDataSaverEnabled(storage.dataSaverEnabled)
                    YouTubeIFrameFallbackBridge.setAutoplayEnabled(storage.autoplayEnabled)
                    app.downloadAndCacheManager.updateMaxCacheSizeBytes(storage.maxPlaybackCacheBytes)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_YT_PLAY_PAUSE -> {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.togglePlayPause()
                } else {
                    engine.togglePlayPause()
                }
            }
            ACTION_YT_NEXT -> {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.skipToNext()
                } else {
                    engine.skipToNext()
                }
            }
            ACTION_YT_PREV -> {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.skipToPrevious()
                } else {
                    engine.skipToPrevious()
                }
            }
        }
        val ytState = YouTubeIFrameFallbackBridge.state.value
        if (ytState.isActive) {
            YouTubeIFrameFallbackBridge.ensureBackgroundWebView(applicationContext)
            postPlaybackForegroundNotification(ytState = ytState)
        } else if (intent != null && (!engine.currentPlayer.playWhenReady || engine.currentPlayer.mediaItemCount == 0)) {
            // Satisfy startForegroundService() 5-second contract safely when promoting before stream resolves
            postPlaybackForegroundNotification(ytState = null)
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun registerBecomingNoisyReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                this,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyReceiverRegistered = true
        }.onFailure { Timber.w(it, "Unable to register ACTION_AUDIO_BECOMING_NOISY receiver") }
    }

    private fun postPlaybackForegroundNotification(ytState: YouTubeIFrameState?) {
        val activeTrack = ytState?.takeIf { it.isActive }?.track ?: engine.uiState.value.currentTrack
        val isPlaying = ytState?.takeIf { it.isActive }?.isPlaying ?: engine.uiState.value.isPlaying
        val isBuffering = ytState?.takeIf { it.isActive }?.isBuffering ?: engine.uiState.value.isBuffering

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val prevPending = PendingIntent.getService(
            this,
            101,
            Intent(this, PlayerServiceModern::class.java).setAction(ACTION_YT_PREV),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val playPausePending = PendingIntent.getService(
            this,
            102,
            Intent(this, PlayerServiceModern::class.java).setAction(ACTION_YT_PLAY_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val nextPending = PendingIntent.getService(
            this,
            103,
            Intent(this, PlayerServiceModern::class.java).setAction(ACTION_YT_NEXT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(this, CubicMusicApplication.PLAYBACK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_widget_music)
            .setContentTitle(activeTrack?.title ?: getString(R.string.app_name))
            .setContentText(
                when {
                    isBuffering && activeTrack != null -> "Buffering • ${activeTrack.artist}"
                    activeTrack != null -> activeTrack.artist
                    else -> getString(R.string.widget_default_title)
                },
            )
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(isPlaying || isBuffering)
            .setOnlyAlertOnce(true)
            .addAction(R.drawable.ic_widget_prev, getString(R.string.cd_skip_previous), prevPending)
            .addAction(
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                if (isPlaying) getString(R.string.cd_pause) else getString(R.string.cd_play),
                playPausePending,
            )
            .addAction(R.drawable.ic_widget_next, getString(R.string.cd_skip_next), nextPending)

        mediaLibrarySession?.let { session ->
            builder.setStyle(
                MediaStyleNotificationHelper.MediaStyle(session)
                    .setShowActionsInCompactView(0, 1, 2),
            )
        }

        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, PLAYBACK_FOREGROUND_NOTIFICATION_ID, builder.build(), foregroundType)
            customForegroundActive = true
        }.onFailure { err ->
            Timber.w(err, "Unable to promote PlayerServiceModern foreground notification")
        }
    }

    private suspend fun fetchRelatedAudioTracks(
        innertubeRepo: com.example.data.repository.InnertubeRepository?,
        seedTrack: AudioTrack,
        existingIds: Set<String>,
    ): List<AudioTrack> {
        if (innertubeRepo == null) return emptyList()
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            val rawRelated: List<InnertubeTrack> = runCatching {
                val direct = if (!seedTrack.isLocal && !seedTrack.mediaId.startsWith("local_") && !seedTrack.mediaId.startsWith("saf_")) {
                    innertubeRepo.getRelatedTracks(seedTrack.mediaId)
                } else {
                    emptyList()
                }
                if (direct.isNotEmpty()) {
                    direct
                } else {
                    val query = "${seedTrack.title} ${seedTrack.artist}".trim()
                    innertubeRepo.search(query, SearchFilter.SONGS).tracks
                }
            }.getOrDefault(emptyList())

            rawRelated
                .filter { it.mediaId.isNotBlank() && it.mediaId != seedTrack.mediaId && it.mediaId !in existingIds }
                .distinctBy { it.mediaId }
                .take(8)
                .map { yt ->
                    AudioTrack(
                        mediaId = yt.mediaId,
                        uri = "https://music.youtube.com/watch?v=${yt.mediaId}",
                        title = yt.title,
                        artist = yt.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                        album = yt.album ?: "Radio Mix",
                        durationMs = yt.durationMs,
                        artworkUri = yt.thumbnailUrl,
                        source = TrackSource.QUICK_PICKS,
                    )
                }
        }
    }

    private fun registerNetworkRecoveryCallback() {
        try {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    serviceScope.launch {
                        engine.onNetworkRestored()
                    }
                }
            }
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
            connectivityManager = cm
            networkCallback = callback
        } catch (t: Throwable) {
            Timber.w(t, "Unable to register ConnectivityManager network callback")
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    private fun persistCurrentPlaybackSnapshot() {
        val yt = YouTubeIFrameFallbackBridge.state.value
        if (yt.isActive && yt.track != null) {
            LastPlaybackStateStore.save(
                context = applicationContext,
                track = yt.track,
                queue = yt.queue.ifEmpty { listOf(yt.track) },
                currentIndex = yt.currentIndex.coerceAtLeast(0),
                positionMs = yt.positionMs.coerceAtLeast(0L),
                durationMs = yt.durationMs.takeIf { it > 0L } ?: yt.track.durationMs,
                shuffleEnabled = yt.shuffleEnabled,
                repeatMode = yt.repeatMode,
                wasYouTubeIframe = true,
            )
            return
        }
        val exo = engine.uiState.value
        val track = exo.currentTrack ?: return
        LastPlaybackStateStore.save(
            context = applicationContext,
            track = track,
            queue = exo.queue.ifEmpty { listOf(track) },
            currentIndex = exo.currentIndex.coerceAtLeast(0),
            positionMs = exo.positionMs.coerceAtLeast(0L),
            durationMs = exo.durationMs.takeIf { it > 0L } ?: track.durationMs,
            shuffleEnabled = exo.shuffleEnabled,
            repeatMode = exo.repeatMode,
            wasYouTubeIframe = false,
        )
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistCurrentPlaybackSnapshot()
        val player = mediaLibrarySession?.player
        val yt = YouTubeIFrameFallbackBridge.state.value
        val ytPlaying = yt.isActive && (yt.isPlaying || yt.isBuffering)
        val exoPlaying = player != null && player.playWhenReady && player.mediaItemCount > 0
        if (!ytPlaying && !exoPlaying) {
            stopSelf()
        }
    }

    private fun wrapPlayerForSession(delegate: Player): Player {
        return object : ForwardingPlayer(delegate) {
            override fun getMediaMetadata(): MediaMetadata {
                val yt = YouTubeIFrameFallbackBridge.state.value
                val track = yt.track
                return if (yt.isActive && track != null) {
                    track.toMediaItem().mediaMetadata
                } else {
                    super.getMediaMetadata()
                }
            }

            override fun getCurrentMediaItem(): MediaItem? {
                val yt = YouTubeIFrameFallbackBridge.state.value
                val track = yt.track
                return if (yt.isActive && track != null) {
                    track.toMediaItem()
                } else {
                    super.getCurrentMediaItem()
                }
            }

            override fun isPlaying(): Boolean {
                val yt = YouTubeIFrameFallbackBridge.state.value
                return if (yt.isActive) yt.isPlaying else super.isPlaying()
            }

            override fun getPlayWhenReady(): Boolean {
                val yt = YouTubeIFrameFallbackBridge.state.value
                return if (yt.isActive) (yt.isPlaying || yt.isBuffering) else super.getPlayWhenReady()
            }

            override fun getPlaybackState(): Int {
                val yt = YouTubeIFrameFallbackBridge.state.value
                return if (yt.isActive) {
                    if (yt.isBuffering) Player.STATE_BUFFERING else Player.STATE_READY
                } else {
                    super.getPlaybackState()
                }
            }

            override fun getCurrentPosition(): Long {
                val yt = YouTubeIFrameFallbackBridge.state.value
                return if (yt.isActive) yt.positionMs.coerceAtLeast(0L) else super.getCurrentPosition()
            }

            override fun getContentPosition(): Long {
                val yt = YouTubeIFrameFallbackBridge.state.value
                return if (yt.isActive) yt.positionMs.coerceAtLeast(0L) else super.getContentPosition()
            }

            override fun getDuration(): Long {
                val yt = YouTubeIFrameFallbackBridge.state.value
                return if (yt.isActive) {
                    yt.durationMs.takeIf { it > 0L } ?: C.TIME_UNSET
                } else {
                    super.getDuration()
                }
            }

            override fun play() {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.play()
                } else {
                    super.play()
                }
            }

            override fun pause() {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.pause()
                } else {
                    super.pause()
                }
            }

            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    if (playWhenReady) {
                        YouTubeIFrameFallbackBridge.play()
                    } else {
                        YouTubeIFrameFallbackBridge.pause()
                    }
                } else {
                    super.setPlayWhenReady(playWhenReady)
                }
            }

            override fun seekTo(positionMs: Long) {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.seekTo(positionMs)
                } else {
                    super.seekTo(positionMs)
                }
            }

            override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    if (mediaItemIndex == YouTubeIFrameFallbackBridge.state.value.currentIndex) {
                        YouTubeIFrameFallbackBridge.seekTo(positionMs)
                    } else {
                        YouTubeIFrameFallbackBridge.jumpToQueueIndex(mediaItemIndex)
                    }
                } else {
                    super.seekTo(mediaItemIndex, positionMs)
                }
            }

            override fun seekToNext() {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.skipToNext()
                } else {
                    super.seekToNext()
                }
            }

            override fun seekToNextMediaItem() {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.skipToNext()
                } else {
                    super.seekToNextMediaItem()
                }
            }

            override fun seekToPrevious() {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.skipToPrevious()
                } else {
                    super.seekToPrevious()
                }
            }

            override fun seekToPreviousMediaItem() {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.skipToPrevious()
                } else {
                    super.seekToPreviousMediaItem()
                }
            }
        }
    }

    override fun onDestroy() {
        Timber.i("PlayerServiceModern shutting down…")
        persistCurrentPlaybackSnapshot()
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        YouTubeIFrameFallbackBridge.onCheckSleepTimerEndOfTrack = null
        YouTubeIFrameFallbackBridge.onAutoplayTracksNeeded = null
        YouTubeIFrameFallbackBridge.detachAndDestroyWebView()
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        PlaybackServiceBridge.detachEngine(engine)
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        engine.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ROOT_ID = "cubic_root"
        private const val NODE_FAVORITES = "cubic_favorites"
        private const val NODE_PLAYLISTS = "cubic_playlists"
        private const val NODE_DOWNLOADED = "cubic_downloaded"
        private const val NODE_RECENT = "cubic_recent"
        private const val NODE_ALL_SONGS = "cubic_all_songs"
        private const val PREFIX_PLAYLIST = "cubic_playlist:"
        private const val PLAYBACK_FOREGROUND_NOTIFICATION_ID = 4102
        const val ACTION_YT_PLAY_PAUSE = "com.example.playback.ACTION_YT_PLAY_PAUSE"
        const val ACTION_YT_NEXT = "com.example.playback.ACTION_YT_NEXT"
        const val ACTION_YT_PREV = "com.example.playback.ACTION_YT_PREV"
    }
}
