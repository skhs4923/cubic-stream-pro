package com.example.data.repository

import com.cubicmusic.innertube.InnertubeAlbumPage
import com.cubicmusic.innertube.InnertubeArtistPage
import com.cubicmusic.innertube.InnertubeClientType
import com.cubicmusic.innertube.InnertubeComment
import com.cubicmusic.innertube.InnertubeHomeFeed
import com.cubicmusic.innertube.InnertubeHttpClient
import com.cubicmusic.innertube.InnertubeMoodGenre
import com.cubicmusic.innertube.InnertubePlaylistPage
import com.cubicmusic.innertube.InnertubeSearchResult
import com.cubicmusic.innertube.InnertubeSessionContext
import com.cubicmusic.innertube.InnertubeTrack
import com.cubicmusic.innertube.SearchFilter
import com.cubicmusic.innertube.SearchSuggestion
import com.cubicmusic.innertube.StreamResolutionResult
import com.cubicmusic.innertube.StreamSourceCandidate
import com.cubicmusic.innertube.YtmSessionSyncManager
import com.cubicmusic.innertube.YtmSyncResult
import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.data.db.CubicMusicDatabase
import com.example.data.db.entities.AccountSessionEntity
import com.example.data.db.entities.PlaylistEntity
import com.example.data.db.entities.SearchHistoryEntity
import com.example.data.db.entities.SongEntity
import com.example.playback.StreamClientPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates `:modules:innertube` with Room persistence:
 * - Caches Home secondary sections while allowing pull-to-refresh on Quick Picks
 * - Persists search history & last-working YouTube client that reached Player.STATE_READY
 * - Resolves audio-only stream URLs starting with the proven last-working client
 * - Evicts failed/403 URLs and never retries stale DIRECT cached URLs
 * - Builds CasualPlayed mixes prioritizing YTM/Innertube related tracks before local DB favorites
 * - Syncs optional YouTube Music account sessions without ever wiping local user data on errors
 */
class InnertubeRepository(
    val client: InnertubeHttpClient,
    private val db: CubicMusicDatabase,
    private val streamClientPreferences: StreamClientPreferences? = null,
) {
    private val syncManager = YtmSessionSyncManager(client)
    private val streamUrlCache = ConcurrentHashMap<String, StreamSourceCandidate>()
    private val streamUserAgentByUrl = ConcurrentHashMap<String, String>()
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        streamClientPreferences?.let { prefs ->
            prefs.getSkipped403Clients().takeIf { it.isNotEmpty() }?.let { skipped ->
                client.restoreSkipped403Clients(skipped)
            }
            prefs.getLastWorkingClient()?.let { saved ->
                client.setPreferredDirectClient(saved)
                Timber.i("Restored persisted last-working stream client: %s", saved.clientName)
            }
        }
        sessionScope.launch { client.warmPoTokenBundle() }
        sessionScope.launch {
            restorePersistedSession()
        }
    }

    suspend fun restorePersistedSession(): Boolean {
        return runCatching {
            val saved = db.searchAndSessionDao().getActiveSessionSnapshot() ?: return false
            if (saved.isUserLoggedOut || saved.cookieHeader.isNullOrBlank()) return false
            client.updateSessionContext(
                InnertubeSessionContext(
                    authUser = saved.authUser,
                    pageId = saved.pageId?.takeIf { it.isNotBlank() },
                    cookieHeader = saved.cookieHeader,
                    isUserLoggedOut = false,
                ),
            )
            Timber.i("Restored persisted YouTube Music session for %s", saved.accountName)
            true
        }.onFailure { t ->
            Timber.w(t, "Failed to restore persisted YouTube Music session")
        }.getOrDefault(false)
    }

    @Volatile
    private var cachedHomeFeed: InnertubeHomeFeed? = null

    val searchHistoryFlow: Flow<List<SearchHistoryEntity>> =
        db.searchAndSessionDao().observeSearchHistory(limit = 50)

    val activeSessionFlow: Flow<AccountSessionEntity?> =
        db.searchAndSessionDao().observeActiveSession()

    val lastWorkingClientName: String
        get() = client.lastSuccessfulClient.clientName

    fun setDataSaverEnabled(enabled: Boolean) {
        client.dataSaverMode = enabled
    }

    fun setStreamerMode(modeId: String) {
        client.preferredStreamerMode = modeId
    }

    suspend fun getHomeFeed(forceRefreshQuickPicks: Boolean = false): InnertubeHomeFeed {
        val existing = cachedHomeFeed
        if (existing != null && !forceRefreshQuickPicks) {
            return existing
        }
        val fresh = client.browseHome()
        val merged = if (existing != null && fresh.sections.isEmpty()) {
            existing.copy(quickPicks = fresh.quickPicks.ifEmpty { existing.quickPicks })
        } else if (existing != null) {
            // Preserve secondary sections cache while refreshing Quick Picks
            existing.copy(
                quickPicks = fresh.quickPicks.ifEmpty { existing.quickPicks },
                moods = fresh.moods.ifEmpty { existing.moods },
            )
        } else {
            fresh
        }
        if (merged.quickPicks.isNotEmpty() || merged.sections.isNotEmpty() || merged.moods.isNotEmpty()) {
            cachedHomeFeed = merged
        }
        return merged
    }

    suspend fun getMoodsAndGenres(): List<InnertubeMoodGenre> {
        val cached = cachedHomeFeed?.moods.orEmpty()
        if (cached.isNotEmpty()) return cached
        return client.browseMoodsAndGenres()
    }

    suspend fun getMoodTracks(mood: InnertubeMoodGenre): List<InnertubeTrack> =
        client.browseMoodCategory(mood.browseId, mood.params)

    suspend fun getSearchSuggestions(query: String): List<SearchSuggestion> =
        client.getSearchSuggestions(query)

    suspend fun search(query: String, filter: SearchFilter = SearchFilter.SONGS): InnertubeSearchResult {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            db.searchAndSessionDao().upsertSearchQuery(SearchHistoryEntity(query = trimmed))
        }
        return client.search(trimmed, filter)
    }

    suspend fun deleteSearchHistoryItem(query: String) {
        db.searchAndSessionDao().deleteSearchQuery(query)
    }

    suspend fun clearAllSearchHistory() {
        db.searchAndSessionDao().clearAllSearchHistory()
    }

    suspend fun browseArtist(browseId: String): InnertubeArtistPage? = client.browseArtist(browseId)

    suspend fun browseAlbum(browseId: String): InnertubeAlbumPage? = client.browseAlbum(browseId)

    suspend fun browsePlaylist(browseId: String): InnertubePlaylistPage? = client.browsePlaylist(browseId)

    suspend fun getRelatedTracks(mediaId: String): List<InnertubeTrack> = client.getRelatedTracks(mediaId)

    suspend fun getComments(mediaId: String): List<InnertubeComment> = client.getComments(mediaId)

    fun lookupUserAgentForUrl(url: String): String? = streamUserAgentByUrl[url]

    /**
     * Persists a client that genuinely succeeded (reached ExoPlayer `Player.STATE_READY` or
     * completed a verified HTTP 200/206 download) so it is tried FIRST on the next song.
     */
    fun recordWorkingStreamClient(clientName: String) {
        val type = InnertubeClientType.entries.firstOrNull { it.clientName == clientName } ?: return
        if (type in InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER) {
            client.setPreferredDirectClient(type)
            streamClientPreferences?.setLastWorkingClient(type)
            Timber.i("Persisted verified working stream client: %s", type.clientName)
        }
    }

    /**
     * Marks a client that returned HTTP 403 in ExoPlayer/Downloader (such as `IOS`) so it is
     * skipped automatically on subsequent tracks instead of repeating 403 startup delays.
     */
    fun recordClientFailedWith403(clientName: String) {
        val type = InnertubeClientType.entries.firstOrNull { it.clientName == clientName } ?: return
        if (type in InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER) {
            val tripped = client.markClientFailedWith403(type)
            if (tripped && type != InnertubeClientType.NEWPIPE_EXTRACTOR) {
                streamClientPreferences?.recordClientFailedWith403(type)
                Timber.w("Marked stream client %s as HTTP 403-skipped (cooldown)", type.clientName)
            } else {
                Timber.w("HTTP 403 recorded for %s (trippedCooldown=%s)", type.clientName, tripped)
            }
        }
    }

    fun evictCachedStream(mediaId: String, streamUrl: String? = null) {
        val removed = streamUrlCache.remove(mediaId)
        if (removed != null) {
            streamUserAgentByUrl.remove(removed.streamUrl)
            client.markStreamUrlFailed(removed.streamUrl)
        }
        if (!streamUrl.isNullOrBlank()) {
            streamUserAgentByUrl.remove(streamUrl)
            client.markStreamUrlFailed(streamUrl)
        }
        Timber.i("Evicted & blacklisted failed stream URL for mediaId=%s", mediaId)
    }

    /**
     * Resolves an [InnertubeTrack] into a playable [AudioTrack]:
     * 1. Native Audius stream (only for explicit `audius_` tracks)
     * 2. Persisted last-working STATE_READY client FIRST, then fallback order:
     *    `ANDROID_VR` -> `TVHTML5_SIMPLY_EMBEDDED_PLAYER` -> `NEWPIPE_EXTRACTOR` -> `IOS`
     *    (auto-skipping 403-failed clients and never returning previously failed/stale URLs)
     * 3. Official YouTube WebView (`ytiframe://{videoId}`) if all direct extractors are bot-gated
     */
    suspend fun resolvePlayableAudioTrack(
        track: InnertubeTrack,
        source: TrackSource = TrackSource.SEARCH,
        forceRefresh: Boolean = false,
        excludeClients: Set<InnertubeClientType> = emptySet(),
        timeoutMs: Long? = 8_000L,
        validateReachability: Boolean = false,
    ): Result<AudioTrack> {
        val now = System.currentTimeMillis()
        if (!forceRefresh && excludeClients.isEmpty()) {
            val cached = streamUrlCache[track.mediaId]
            val skipped403 = streamClientPreferences?.getSkipped403Clients().orEmpty()
            if (
                cached != null &&
                cached.expiresAtEpochMs - 60_000L > now &&
                !client.isStreamUrlFailed(cached.streamUrl) &&
                cached.clientType !in skipped403
            ) {
                streamUserAgentByUrl[cached.streamUrl] = cached.userAgent
                return Result.success(track.toAudioTrack(cached, source))
            }
        }

        val queryHint = "${track.title} ${track.artists.joinToString(" ")}".trim()

        return when (
            val resolution = client.resolveAudioStream(
                videoId = track.mediaId,
                preferredClient = client.getPreferredDirectClient(),
                fallbackQuery = queryHint,
                directStreamUrl = track.directStreamUrl,
                excludeClients = excludeClients,
                timeoutMs = timeoutMs,
                validateReachability = validateReachability,
            )
        ) {
            is StreamResolutionResult.Success -> {
                val candidate = resolution.primary
                streamUrlCache[track.mediaId] = candidate
                streamUserAgentByUrl[candidate.streamUrl] = candidate.userAgent
                val playable = track.toAudioTrack(candidate, source)
                sessionScope.launch {
                    runCatching {
                        db.songDao().upsertPreservingUserState(listOf(SongEntity.fromAudioTrack(playable)))
                    }
                }
                Result.success(playable)
            }
            is StreamResolutionResult.YouTubeIFrameFallback -> {
                val iframeTrack = AudioTrack(
                    mediaId = track.mediaId,
                    uri = "ytiframe://${resolution.videoId}",
                    title = track.title,
                    artist = track.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                    album = track.album ?: "YouTube Music",
                    durationMs = track.durationMs,
                    artworkUri = track.thumbnailUrl,
                    mimeType = "video/youtube-iframe",
                    source = source,
                    resolvedClientName = InnertubeClientType.YOUTUBE_IFRAME.clientName,
                )
                sessionScope.launch {
                    runCatching {
                        db.songDao().upsertPreservingUserState(listOf(SongEntity.fromAudioTrack(iframeTrack)))
                    }
                }
                Result.success(iframeTrack)
            }
            is StreamResolutionResult.Unavailable -> {
                Timber.e(
                    "Stream resolution failed across all sources for %s (tried=%s): %s",
                    track.mediaId,
                    resolution.triedClients.joinToString(),
                    resolution.reason,
                )
                Result.failure(IllegalStateException(resolution.reason))
            }
        }
    }

    /**
     * Builds the CasualPlayed mix prioritizing signed-in/Innertube related tracks
     * before falling back to local Room favorites and top-played songs.
     */
    suspend fun buildCasualPlayedMix(): List<InnertubeTrack> {
        val topPlayed = db.songDao().observeMostPlayedSongs(limit = 5).first()
        val seedOnlineId = topPlayed.firstOrNull { !it.mediaId.startsWith("local_") && !it.mediaId.startsWith("saf_") }?.mediaId
        if (seedOnlineId != null) {
            val related = client.getRelatedTracks(seedOnlineId)
            if (related.isNotEmpty()) return related
        }
        val homeQuick = getHomeFeed(forceRefreshQuickPicks = false).quickPicks
        if (homeQuick.isNotEmpty()) return homeQuick

        val localFavs = db.songDao().observeFavoriteSongs().first()
        val fallback = (localFavs + topPlayed).distinctBy { it.mediaId }
        return fallback.map { entity ->
            InnertubeTrack(
                mediaId = entity.mediaId,
                title = entity.title,
                artists = listOf(entity.artist),
                album = entity.album,
                durationMs = entity.durationMs,
                thumbnailUrl = entity.customArtworkPath ?: entity.artworkUri,
            )
        }
    }

    suspend fun saveAccountSession(
        accountName: String,
        authUser: String,
        pageId: String?,
        cookieHeader: String,
    ): YtmSyncResult {
        val sessionId = "ytm_${authUser}_${pageId.orEmpty()}"
        val context = InnertubeSessionContext(
            authUser = authUser,
            pageId = pageId?.takeIf { it.isNotBlank() },
            cookieHeader = cookieHeader,
            isUserLoggedOut = false,
        )
        client.updateSessionContext(context)
        db.searchAndSessionDao().deactivateOtherSessions(sessionId)
        db.searchAndSessionDao().upsertSession(
            AccountSessionEntity(
                sessionId = sessionId,
                accountName = accountName.ifBlank { "YouTube Music ($authUser)" },
                authUser = authUser,
                pageId = pageId?.takeIf { it.isNotBlank() },
                cookieHeader = cookieHeader.takeIf { it.isNotBlank() },
                isActive = true,
                isUserLoggedOut = false,
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
        return syncActiveSession(context)
    }

    suspend fun syncActiveSession(session: InnertubeSessionContext): YtmSyncResult {
        val result = syncManager.syncAccountLibrary(session)
        if (result is YtmSyncResult.Success) {
            // Merge liked songs into Room preserving existing custom artwork & play counts
            val likedEntities = result.likedSongs.map { t ->
                SongEntity(
                    mediaId = t.mediaId,
                    uri = "https://music.youtube.com/watch?v=${t.mediaId}",
                    title = t.title,
                    artist = t.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                    album = t.album ?: "YouTube Music",
                    durationMs = t.durationMs,
                    artworkUri = t.thumbnailUrl,
                    source = TrackSource.QUICK_PICKS.name,
                    isFavorite = true,
                    favoriteAtMs = System.currentTimeMillis(),
                )
            }
            db.songDao().upsertPreservingUserState(likedEntities)
            likedEntities.forEach { db.songDao().setFavorite(it.mediaId, true) }

            // Merge synced playlists and their track contents
            result.playlists.forEach { pl ->
                val plId = db.playlistDao().insertPlaylist(
                    PlaylistEntity(
                        browseId = pl.browseId,
                        name = pl.title,
                        description = pl.author,
                    ),
                )
                val plSongs = pl.tracks.map { t ->
                    SongEntity(
                        mediaId = t.mediaId,
                        uri = "https://music.youtube.com/watch?v=${t.mediaId}",
                        title = t.title,
                        artist = t.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                        album = t.album ?: pl.title,
                        durationMs = t.durationMs,
                        artworkUri = t.thumbnailUrl,
                        source = TrackSource.PLAYLIST.name,
                    )
                }
                db.songDao().upsertPreservingUserState(plSongs)
                plSongs.forEach { s ->
                    db.playlistDao().appendSongToPlaylist(plId, s.mediaId)
                }
            }
        }
        return result
    }

    private fun InnertubeTrack.toAudioTrack(
        candidate: StreamSourceCandidate,
        source: TrackSource,
    ): AudioTrack = AudioTrack(
        mediaId = mediaId,
        uri = candidate.streamUrl,
        title = title,
        artist = artists.joinToString(", ").ifBlank { "Unknown Artist" },
        album = album ?: "YouTube Music",
        durationMs = durationMs,
        artworkUri = thumbnailUrl,
        mimeType = candidate.mimeType,
        bitrateKbps = (candidate.bitrateBps / 1000).takeIf { it > 0 },
        source = source,
        streamUserAgent = candidate.userAgent,
        resolvedClientName = candidate.clientType.clientName,
    )
}
