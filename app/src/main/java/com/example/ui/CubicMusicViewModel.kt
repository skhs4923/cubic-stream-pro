package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.CubicMusicApplication
import com.example.data.AudioTrack
import com.example.data.LocalSortOrder
import com.example.data.MediaStoreScanResult
import com.example.data.PlaylistFoldersState
import com.example.data.PlaylistShareAndImportManager
import com.example.data.TrackSource
import com.example.data.backup.BackupOperationResult
import com.example.data.cloud.CloudSyncState
import com.example.data.db.dao.PlaylistWithCount
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.SongEntity
import com.example.data.repository.ListeningStatsSnapshot
import com.example.playback.ActiveDownloadState
import com.example.playback.DspSettings
import com.example.playback.EngineStorageSettings
import com.example.playback.LastPlaybackStateStore
import com.example.playback.PlaybackErrorState
import com.example.playback.PlaybackServiceBridge
import com.example.playback.PlaybackUiState
import com.example.playback.SavedPlaybackSnapshot
import com.example.playback.YouTubeIFrameFallbackBridge
import com.cubicmusic.innertube.SearchFilter
import com.example.system.GitHubReleaseChecker
import com.example.system.InstallLaunchResult
import com.example.system.ReleaseCheckState
import com.example.ui.components.BulkLikeProgress
import com.example.ui.theme.ThemeSettings
import com.example.widget.CubicMusicWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class LibrarySegment(val label: String) {
    ALL_SONGS("Songs"),
    RECENTS("Recents"),
    DOWNLOADED("Downloaded"),
    CACHED("Cached"),
    CORRUPT("Corrupt"),
    ON_DEVICE("On Device"),
}

data class LocalLibraryUiState(
    val isScanning: Boolean = false,
    val isBackupBusy: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val searchQuery: String = "",
    val sortOrder: LocalSortOrder = LocalSortOrder.TITLE_ASC,
    val selectedSegment: LibrarySegment = LibrarySegment.ALL_SONGS,
    val favoritesOnly: Boolean = false,
    val statusBanner: String? = null,
)

data class StorageOverviewState(
    val totalSongCount: Int = 0,
    val favoriteCount: Int = 0,
    val downloadedCount: Int = 0,
    val cachedCount: Int = 0,
    val corruptCount: Int = 0,
    val totalCachedBytes: Long = 0L,
)

class CubicMusicViewModel(application: Application) : AndroidViewModel(application) {

    private val app: CubicMusicApplication = application as CubicMusicApplication
    private val scanner = app.localAudioScanner
    private val dspPrefs = app.dspPreferencesRepository
    private val storagePrefs = app.offlineAndCachePreferences
    private val themePrefs = app.themePreferencesRepository
    private val trackPrefs = app.trackPreferencesRepository
    private val repository = app.libraryRepository
    private val backupManager = app.backupManager
    private val downloadAndCacheManager = app.downloadAndCacheManager
    private val cloudSync = app.cloudSyncRepository

    val cloudSyncState: StateFlow<CloudSyncState> = cloudSync.state

    fun signInWithGoogle(activityContext: Context) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            cloudSync.signInWithGoogle(activityContext)
        }
    }

    fun signInWithGoogleBrowser(activityContext: Context) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            cloudSync.signInWithGoogleBrowser(activityContext)
        }
    }

    fun checkPendingCloudAuthResult(context: Context) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            cloudSync.checkPendingAuthResult(context)
        }
    }

    fun signOutCloud(activityContext: Context) {
        cloudSync.signOut(activityContext)
    }

    fun syncCloudNow() {
        cloudSync.syncNow()
    }

    fun clearCloudError() {
        cloudSync.clearErrorMessage()
    }

    fun saveFirebaseApiKey(rawKey: String): Boolean =
        cloudSync.saveFirebaseApiKeyAndReinitialize(rawKey)

    private val _libraryState = MutableStateFlow(LocalLibraryUiState())
    val libraryState: StateFlow<LocalLibraryUiState> = _libraryState.asStateFlow()

    private val _releaseCheckState = MutableStateFlow(ReleaseCheckState())
    val releaseCheckState: StateFlow<ReleaseCheckState> = _releaseCheckState.asStateFlow()

    private val _resolvingMediaId = MutableStateFlow<String?>(null)
    val resolvingMediaId: StateFlow<String?> = _resolvingMediaId.asStateFlow()

    private val _bulkLikeProgress = MutableStateFlow<BulkLikeProgress?>(null)
    val bulkLikeProgress: StateFlow<BulkLikeProgress?> = _bulkLikeProgress.asStateFlow()
    private var bulkLikeJob: Job? = null
    private var songRadioJob: Job? = null

    // Fallback sleep timer state when YouTubeIFrameFallbackBridge is active independently of ExoPlayer engine
    private val _ytSleepTimerState = MutableStateFlow<Pair<Long?, Boolean>>(null to false)
    private var ytSleepTimerJob: Job? = null
    private var ytSleepTimerTargetEndMs: Long = 0L

    private var playListJob: Job? = null
    private var playlistPreloadJob: Job? = null
    private var lastPreloadedPlaylistId: Long? = null

    // Restored paused snapshot shown after app close / background process death until the user taps Play
    private val _restoredSnapshot = MutableStateFlow<SavedPlaybackSnapshot?>(null)

    val playbackState: StateFlow<PlaybackUiState> = combine(
        PlaybackServiceBridge.playbackState,
        YouTubeIFrameFallbackBridge.state,
        repository.allSongsFlow,
        _ytSleepTimerState,
        _restoredSnapshot,
    ) { exoState, ytState, songs, ytSleep, restored ->
        val (ytSleepRemaining, ytSleepEot) = ytSleep
        val baseState = when {
            ytState.isActive && ytState.track != null -> {
                exoState.copy(
                    currentTrack = ytState.track,
                    queue = ytState.queue.ifEmpty { listOf(ytState.track) },
                    currentIndex = ytState.currentIndex.coerceAtLeast(0),
                    isPlaying = ytState.isPlaying,
                    isBuffering = ytState.isBuffering,
                    positionMs = ytState.positionMs,
                    durationMs = ytState.durationMs,
                    shuffleEnabled = ytState.shuffleEnabled,
                    smartShuffleEnabled = ytState.smartShuffleEnabled,
                    autoplayEnabled = ytState.autoplayEnabled,
                    repeatMode = ytState.repeatMode,
                    sleepTimerRemainingMs = ytSleepRemaining ?: exoState.sleepTimerRemainingMs,
                    sleepTimerEndOfTrack = ytSleepEot || exoState.sleepTimerEndOfTrack,
                    activeDeckLabel = "YT Music",
                    error = ytState.errorMessage?.let { msg ->
                        PlaybackErrorState(
                            mediaId = ytState.track.mediaId,
                            message = msg,
                            recoveryAttempt = 0,
                            canRetry = true,
                        )
                    },
                )
            }
            exoState.currentTrack != null -> exoState
            restored != null -> exoState.copy(
                currentTrack = restored.track,
                queue = restored.queue.ifEmpty { listOf(restored.track) },
                currentIndex = restored.currentIndex.coerceIn(0, restored.queue.lastIndex.coerceAtLeast(0)),
                isPlaying = false,
                isBuffering = false,
                positionMs = restored.positionMs.coerceAtLeast(0L),
                durationMs = restored.durationMs.takeIf { it > 0L } ?: restored.track.durationMs,
                shuffleEnabled = restored.shuffleEnabled,
                repeatMode = restored.repeatMode,
                activeDeckLabel = if (restored.wasYouTubeIframe) "YT Music" else "Resume",
                error = null,
            )
            else -> exoState
        }
        val active = baseState.currentTrack
        val customArt = active?.let { t ->
            songs.firstOrNull { it.mediaId == t.mediaId }?.customArtworkPath
        }
        if (active != null && !customArt.isNullOrBlank() && active.artworkUri != customArt) {
            baseState.copy(currentTrack = active.copy(artworkUri = customArt))
        } else {
            baseState
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), PlaybackUiState())

    val themeSettings: StateFlow<ThemeSettings> = themePrefs.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), ThemeSettings())

    val storageSettings: StateFlow<EngineStorageSettings> = storagePrefs.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), EngineStorageSettings())

    val hiddenPlaylistTracks: StateFlow<Map<Long, Set<String>>> = trackPrefs.hiddenPlaylistTracksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyMap())

    val excludedTasteMediaIds: StateFlow<Set<String>> = trackPrefs.excludedTasteProfileIdsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptySet())

    val playlistFoldersState: StateFlow<PlaylistFoldersState> = trackPrefs.playlistFoldersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), PlaylistFoldersState())

    val activeDownloads: StateFlow<Map<String, ActiveDownloadState>> = downloadAndCacheManager.activeDownloads

    val isDownloadsPaused: StateFlow<Boolean> = downloadAndCacheManager.isPaused

    val downloadEntriesById: StateFlow<Map<String, DownloadEntryEntity>> =
        downloadAndCacheManager.downloadEntriesByIdFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyMap())

    val downloadedSongs: StateFlow<List<SongEntity>> = repository.downloadedSongsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val cachedSongs: StateFlow<List<SongEntity>> = repository.cachedSongsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val downloadedMediaIds: StateFlow<Set<String>> = downloadedSongs
        .map { list -> list.mapTo(HashSet()) { it.mediaId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptySet())

    val cachedMediaIds: StateFlow<Set<String>> = cachedSongs
        .map { list -> list.mapTo(HashSet()) { it.mediaId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptySet())

    val allSongs: StateFlow<List<SongEntity>> = repository.allSongsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val favoriteMediaIds: StateFlow<Set<String>> = allSongs
        .map { songs -> songs.filter { it.isFavorite }.mapTo(HashSet()) { it.mediaId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptySet())

    val playlists: StateFlow<List<PlaylistWithCount>> = repository.playlistsWithCountsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    /**
     * Playlists that contain at least one verified offline downloaded track — surfaced in `Library -> Downloaded`.
     */
    val downloadedPlaylists: StateFlow<List<PlaylistWithCount>> = combine(
        playlists,
        downloadedMediaIds,
    ) { allPlaylists, dlIds ->
        if (dlIds.isEmpty() || allPlaylists.isEmpty()) {
            emptyList()
        } else {
            coroutineScope {
                allPlaylists.map { pl ->
                    async {
                        val songsInPl = repository.observeSongsInPlaylist(pl.playlist.playlistId).first()
                        if (songsInPl.any { it.mediaId in dlIds }) pl else null
                    }
                }.awaitAll().filterNotNull()
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val listeningStats: StateFlow<ListeningStatsSnapshot> = repository.listeningStatsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), ListeningStatsSnapshot())

    val recentHistory: StateFlow<List<ListeningEventEntity>> = repository.recentHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val allHistory: StateFlow<List<ListeningEventEntity>> = repository.allHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val corruptDownloads: StateFlow<List<DownloadEntryEntity>> = repository.corruptDownloadsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val storageOverview: StateFlow<StorageOverviewState> = combine(
        repository.allSongsFlow,
        repository.downloadedSongsFlow,
        repository.cachedSongsFlow,
        repository.corruptDownloadsFlow,
        repository.totalCachedBytesFlow,
    ) { songs, downloaded, cached, corrupt, cachedBytes ->
        StorageOverviewState(
            totalSongCount = songs.size,
            favoriteCount = songs.count { it.isFavorite },
            downloadedCount = downloaded.size,
            cachedCount = cached.size,
            corruptCount = corrupt.size,
            totalCachedBytes = cachedBytes,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), StorageOverviewState())

    val visibleSongs: StateFlow<List<SongEntity>> = combine(
        allSongs,
        downloadedSongs,
        cachedSongs,
        _libraryState,
    ) { all, downloaded, cached, ui ->
        val baseList = when (ui.selectedSegment) {
            LibrarySegment.ALL_SONGS -> all
            LibrarySegment.RECENTS -> emptyList()
            LibrarySegment.DOWNLOADED -> downloaded
            LibrarySegment.CACHED -> cached
            LibrarySegment.CORRUPT -> emptyList()
            LibrarySegment.ON_DEVICE -> all.filter {
                it.source == TrackSource.ON_DEVICE.name || it.source == TrackSource.IMPORTED.name
            }
        }
        val query = ui.searchQuery.trim().lowercase()
        val filtered = baseList.filter { song ->
            val favMatch = !ui.favoritesOnly || song.isFavorite
            val queryMatch = query.isEmpty() ||
                song.title.lowercase().contains(query) ||
                song.artist.lowercase().contains(query) ||
                song.album.lowercase().contains(query) ||
                (song.folderName?.lowercase()?.contains(query) == true)
            favMatch && queryMatch
        }
        sortSongEntitiesStably(filtered, ui.sortOrder)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    init {
        PlaybackServiceBridge.ensureConnected(app)
        if (!YouTubeIFrameFallbackBridge.state.value.isActive &&
            PlaybackServiceBridge.playbackState.value.currentTrack == null
        ) {
            _restoredSnapshot.value = LastPlaybackStateStore.load(app)
        }
        restoreCachedUpdateIfPresent()
        YouTubeIFrameFallbackBridge.onExternalTrackRequested = { tracks, index ->
            playTrackFromList(tracks, index)
        }
        viewModelScope.launch {
            dspPrefs.dspSettingsFlow.collect { savedDsp ->
                PlaybackServiceBridge.dispatch(app) { engine ->
                    engine.updateDspSettings(savedDsp)
                }
            }
        }
        viewModelScope.launch {
            storagePrefs.settingsFlow.collect { savedStorage ->
                app.innertubeRepository.setDataSaverEnabled(savedStorage.dataSaverEnabled)
                app.innertubeRepository.setStreamerMode(savedStorage.streamerMode.id)
            }
        }
        viewModelScope.launch {
            repository.allSongsFlow.collect { songs ->
                PlaybackServiceBridge.cachedLocalTracks = songs.map(SongEntity::toAudioTrack)
            }
        }
    }

    override fun onCleared() {
        ytSleepTimerJob?.cancel()
        YouTubeIFrameFallbackBridge.onExternalTrackRequested = null
        super.onCleared()
    }

    fun onPermissionStatusChanged(granted: Boolean) {
        _libraryState.update { it.copy(hasAudioPermission = granted) }
        if (granted) {
            scanDeviceAudio()
        }
    }

    fun scanDeviceAudio() {
        viewModelScope.launch {
            _libraryState.update { it.copy(isScanning = true, statusBanner = null) }
            when (val result = scanner.scanMediaStoreResult(sortOrder = _libraryState.value.sortOrder)) {
                is MediaStoreScanResult.Success -> {
                    if (result.tracks.isNotEmpty()) {
                        repository.syncAudioTracks(result.tracks)
                    }
                    _libraryState.update { state ->
                        state.copy(
                            isScanning = false,
                            statusBanner = if (result.tracks.isEmpty()) {
                                "Scan complete — 0 MediaStore music tracks found"
                            } else {
                                "Synced ${result.tracks.size} on-device tracks to Room library"
                            },
                        )
                    }
                }
                is MediaStoreScanResult.PermissionDenied -> {
                    _libraryState.update { state ->
                        state.copy(
                            isScanning = false,
                            hasAudioPermission = false,
                            statusBanner = result.message,
                        )
                    }
                }
                is MediaStoreScanResult.Error -> {
                    _libraryState.update { state ->
                        state.copy(
                            isScanning = false,
                            statusBanner = "Scan failed: ${result.message}",
                        )
                    }
                }
            }
        }
    }

    fun importAudioUris(uris: List<Uri>, autoPlayFirst: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _libraryState.update { it.copy(isScanning = true, statusBanner = null) }
            val imported = scanner.importFromUris(uris)
            if (imported.isEmpty()) {
                _libraryState.update {
                    it.copy(isScanning = false, statusBanner = "Could not read selected audio files")
                }
                return@launch
            }
            repository.syncAudioTracks(imported)
            _libraryState.update { state ->
                state.copy(
                    isScanning = false,
                    statusBanner = "Imported & saved ${imported.size} audio file(s)",
                )
            }
            if (autoPlayFirst) {
                playTrackFromList(imported, startIndex = 0)
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _libraryState.update { it.copy(searchQuery = query) }
    }

    fun updateSortOrder(order: LocalSortOrder) {
        _libraryState.update { it.copy(sortOrder = order) }
    }

    fun selectLibrarySegment(segment: LibrarySegment) {
        _libraryState.update { it.copy(selectedSegment = segment) }
    }

    fun toggleFavoritesOnly() {
        _libraryState.update { it.copy(favoritesOnly = !it.favoritesOnly) }
    }

    fun updateThemeSettings(settings: ThemeSettings) {
        viewModelScope.launch {
            themePrefs.updateSettings(settings)
        }
    }

    fun observePlaylistSongs(playlistId: Long): Flow<List<SongEntity>> =
        repository.observeSongsInPlaylist(playlistId).onEach { songs ->
            if (songs.isNotEmpty() && lastPreloadedPlaylistId != playlistId) {
                lastPreloadedPlaylistId = playlistId
                preloadPlaylistSongs(songs)
            }
        }

    private fun preloadPlaylistSongs(songs: List<SongEntity>, limit: Int = 5) {
        val onlineSongs = songs.filterNot { song ->
            song.uri.startsWith("content://") ||
                song.uri.startsWith("file://") ||
                song.uri.startsWith("/")
        }.take(limit)
        if (onlineSongs.isEmpty()) return
        playlistPreloadJob?.cancel()
        playlistPreloadJob = viewModelScope.launch(Dispatchers.IO) {
            val storage = storageSettings.value
            if (storage.offlineModeEnabled || storage.dataSaverEnabled) return@launch
            val gate = Semaphore(2)
            coroutineScope {
                for (song in onlineSongs) {
                    launch {
                        gate.withPermit {
                            if (downloadAndCacheManager.resolveVerifiedDownloadUri(song.mediaId) != null) {
                                return@withPermit
                            }
                            val stub = com.cubicmusic.innertube.InnertubeTrack(
                                mediaId = song.mediaId,
                                title = song.title,
                                artists = listOf(song.artist),
                                album = song.album,
                                durationMs = song.durationMs,
                                thumbnailUrl = song.artworkUri,
                            )
                            val playable = runCatching {
                                app.innertubeRepository.resolvePlayableAudioTrack(
                                    track = stub,
                                    source = TrackSource.PLAYLIST,
                                    timeoutMs = 5_000L,
                                ).getOrNull()
                            }.getOrNull() ?: return@withPermit
                            runCatching {
                                downloadAndCacheManager.preloadTrackPrefix(playable)
                            }
                        }
                    }
                }
            }
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            _libraryState.update { it.copy(statusBanner = "Playlist name cannot be blank") }
            return
        }
        viewModelScope.launch {
            repository.renamePlaylist(playlistId, trimmed)
            cloudSync.pushPlaylistById(playlistId)
            _libraryState.update { it.copy(statusBanner = "Renamed playlist to \"$trimmed\"") }
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, mediaId: String) {
        viewModelScope.launch {
            repository.removeSongFromPlaylist(playlistId, mediaId)
            cloudSync.pushPlaylistById(playlistId)
            _libraryState.update { it.copy(statusBanner = "Removed track from playlist") }
        }
    }

    fun clearStatusBanner() {
        _libraryState.update { it.copy(statusBanner = null) }
    }

    fun toggleFavorite(mediaId: String) {
        viewModelScope.launch {
            repository.toggleFavorite(mediaId)
            cloudSync.pushLikeStateByMediaId(mediaId)
        }
    }

    fun toggleFavoriteTrack(track: AudioTrack) {
        viewModelScope.launch {
            val wasFav = favoriteMediaIds.value.contains(track.mediaId)
            repository.syncAudioTracks(listOf(track))
            repository.toggleFavorite(track.mediaId)
            cloudSync.pushLikeState(track, liked = !wasFav)
            _libraryState.update {
                it.copy(
                    statusBanner = if (wasFav) {
                        "Removed \"${track.title}\" from Liked Songs"
                    } else {
                        "Added \"${track.title}\" to Liked Songs"
                    },
                )
            }
        }
    }

    fun toggleHideTrackInPlaylist(playlistId: Long, track: AudioTrack) {
        viewModelScope.launch {
            val nowHidden = trackPrefs.toggleHideInPlaylist(playlistId, track.mediaId)
            cloudSync.pushPlaylistById(playlistId)
            cloudSync.pushUserProfileAndSettings()
            _libraryState.update {
                it.copy(
                    statusBanner = if (nowHidden) {
                        "Hidden \"${track.title}\" in this playlist"
                    } else {
                        "Unhidden \"${track.title}\" in this playlist"
                    },
                )
            }
        }
    }

    fun toggleExcludeTrackFromTasteProfile(track: AudioTrack) {
        viewModelScope.launch {
            val nowExcluded = trackPrefs.toggleExcludeFromTasteProfile(track.mediaId)
            cloudSync.pushUserProfileAndSettings()
            _libraryState.update {
                it.copy(
                    statusBanner = if (nowExcluded) {
                        "Excluded \"${track.title}\" from your taste profile"
                    } else {
                        "Included \"${track.title}\" in your taste profile"
                    },
                )
            }
        }
    }

    fun bulkLikeTracks(tracks: List<AudioTrack>) {
        val currentFavs = favoriteMediaIds.value
        val unliked = tracks.distinctBy { it.mediaId }.filter { it.mediaId !in currentFavs }
        if (unliked.isEmpty()) {
            _libraryState.update { it.copy(statusBanner = "All songs are already in Favorites") }
            return
        }
        bulkLikeJob?.cancel()
        bulkLikeJob = viewModelScope.launch {
            _bulkLikeProgress.value = BulkLikeProgress(completed = 0, total = unliked.size)
            try {
                val addedCount = repository.bulkFavoriteTracks(unliked) { completed, total ->
                    _bulkLikeProgress.value = BulkLikeProgress(completed = completed, total = total)
                }
                cloudSync.pushBulkLikedTracks(unliked)
                _libraryState.update {
                    it.copy(
                        statusBanner = if (addedCount == 1) {
                            "Added 1 song to Favorites"
                        } else {
                            "Added $addedCount songs to Favorites"
                        },
                    )
                }
                delay(350L)
            } finally {
                _bulkLikeProgress.value = null
            }
        }
    }

    fun startSongRadioForTrack(track: AudioTrack) {
        songRadioJob?.cancel()
        songRadioJob = viewModelScope.launch {
            _resolvingMediaId.value = track.mediaId
            _libraryState.update { it.copy(statusBanner = "Building Song Radio for \"${track.title}\"…") }
            try {
                val isYouTubeId = !track.isLocal &&
                    track.mediaId.length in 10..16 &&
                    !track.mediaId.startsWith("local_") &&
                    !track.mediaId.startsWith("saf_")

                val seedVideoId = if (isYouTubeId) {
                    track.mediaId
                } else {
                    val query = "${track.title} ${track.artist}".trim()
                    runCatching {
                        app.innertubeRepository.search(query, SearchFilter.SONGS)
                            .tracks
                            .firstOrNull()
                            ?.mediaId
                    }.getOrNull()
                }

                val related: List<com.cubicmusic.innertube.InnertubeTrack> = if (!seedVideoId.isNullOrBlank()) {
                    runCatching {
                        app.innertubeRepository.getRelatedTracks(seedVideoId)
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }

                val fallbackRelated: List<com.cubicmusic.innertube.InnertubeTrack> = if (related.isEmpty()) {
                    val query = listOf(track.artist, track.title)
                        .filter { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
                        .joinToString(" ")
                    if (query.isNotBlank()) {
                        runCatching {
                            app.innertubeRepository.search(query, SearchFilter.SONGS).tracks
                        }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                } else {
                    related
                }

                val relatedAudioTracks = fallbackRelated
                    .asSequence()
                    .filter { it.mediaId != track.mediaId }
                    .distinctBy { it.mediaId }
                    .take(15)
                    .map { item ->
                        AudioTrack(
                            mediaId = item.mediaId,
                            title = item.title,
                            artist = item.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                            album = item.album?.ifBlank { "Song Radio" } ?: "Song Radio",
                            durationMs = item.durationMs,
                            uri = "https://music.youtube.com/watch?v=${item.mediaId}",
                            artworkUri = item.thumbnailUrl,
                            source = TrackSource.QUICK_PICKS,
                            mimeType = "audio/mp4",
                        )
                    }
                    .toList()

                if (relatedAudioTracks.isEmpty()) {
                    _libraryState.update {
                        it.copy(statusBanner = "No related tracks found for \"${track.title}\"")
                    }
                    return@launch
                }

                val radioQueue = listOf(track) + relatedAudioTracks
                _libraryState.update {
                    it.copy(statusBanner = "Started Song Radio (${relatedAudioTracks.size} related tracks)")
                }
                playTrackFromList(radioQueue, startIndex = 0)
            } finally {
                if (_resolvingMediaId.value == track.mediaId) {
                    _resolvingMediaId.value = null
                }
            }
        }
    }

    fun toggleAutoplay() {
        val current = storageSettings.value
        val next = !current.autoplayEnabled
        updateStorageSettings(current.copy(autoplayEnabled = next))
        _libraryState.update {
            it.copy(statusBanner = if (next) "Endless Autoplay enabled" else "Endless Autoplay disabled")
        }
    }

    fun setCustomArtwork(mediaId: String, imageUri: Uri) {
        viewModelScope.launch {
            val savedPath = repository.setCustomArtwork(mediaId, imageUri)
            _libraryState.update {
                it.copy(
                    statusBanner = if (savedPath != null) {
                        "Saved custom cover art locally"
                    } else {
                        "Could not save custom cover art"
                    },
                )
            }
        }
    }

    fun createPlaylist(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val playlistId = repository.createPlaylist(trimmed)
            if (playlistId > 0L) {
                cloudSync.pushPlaylistById(playlistId)
            }
            _libraryState.update { it.copy(statusBanner = "Created playlist \"$trimmed\"") }
            CubicMusicWidgetProvider.requestUpdate(getApplication())
        }
    }

    fun deletePlaylist(playlistId: Long, name: String) {
        viewModelScope.launch {
            val existing = repository.getPlaylistById(playlistId)
            repository.deletePlaylist(playlistId)
            trackPrefs.removePlaylistFromAllFolders(playlistId)
            cloudSync.deleteRemotePlaylist(existing?.browseId)
            _libraryState.update { it.copy(statusBanner = "Deleted playlist \"$name\"") }
            CubicMusicWidgetProvider.requestUpdate(getApplication())
        }
    }

    fun updatePlaylistDetails(
        playlistId: Long,
        newName: String,
        newDescription: String?,
        newCoverImageUri: Uri? = null,
        resetCoverToCollage: Boolean = false,
    ) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val updated = repository.updatePlaylistDetails(
                playlistId = playlistId,
                newName = trimmed,
                newDescription = newDescription,
                newCoverImageUri = newCoverImageUri,
                resetCoverToCollage = resetCoverToCollage,
            )
            if (updated) {
                cloudSync.pushPlaylistById(playlistId)
                _libraryState.update { it.copy(statusBanner = "Updated playlist \"$trimmed\"") }
                CubicMusicWidgetProvider.requestUpdate(getApplication())
            }
        }
    }

    fun createPlaylistFolder(name: String, autoAssignPlaylistId: Long? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val folder = trackPrefs.createPlaylistFolder(trimmed) ?: return@launch
            cloudSync.pushFolder(folder)
            if (autoAssignPlaylistId != null) {
                trackPrefs.movePlaylistToFolder(autoAssignPlaylistId, folder.id)
                cloudSync.pushPlaylistById(autoAssignPlaylistId)
                _libraryState.update { it.copy(statusBanner = "Created folder \"${folder.name}\" and moved playlist") }
            } else {
                _libraryState.update { it.copy(statusBanner = "Created folder \"${folder.name}\"") }
            }
        }
    }

    fun renamePlaylistFolder(folderId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val updated = trackPrefs.renamePlaylistFolder(folderId, trimmed)
            if (updated) {
                val updatedFolder = trackPrefs.playlistFoldersFlow.first().folders.firstOrNull { it.id == folderId }
                if (updatedFolder != null) {
                    cloudSync.pushFolder(updatedFolder)
                }
            }
            _libraryState.update { it.copy(statusBanner = "Renamed folder to \"$trimmed\"") }
        }
    }

    fun deletePlaylistFolder(folderId: String, folderName: String) {
        viewModelScope.launch {
            val affectedPlaylistIds = playlistFoldersState.value.playlistIdsInFolder(folderId)
            trackPrefs.deletePlaylistFolder(folderId)
            cloudSync.deleteRemoteFolder(folderId)
            affectedPlaylistIds.forEach { plId -> cloudSync.pushPlaylistById(plId) }
            _libraryState.update { it.copy(statusBanner = "Deleted folder \"$folderName\" (playlists kept in Library)") }
        }
    }

    fun movePlaylistToFolder(playlistId: Long, folderId: String?, playlistName: String) {
        viewModelScope.launch {
            trackPrefs.movePlaylistToFolder(playlistId, folderId)
            cloudSync.pushPlaylistById(playlistId)
            val msg = if (folderId == null) {
                "Removed \"$playlistName\" from folder"
            } else {
                val folderName = playlistFoldersState.value.folders.firstOrNull { it.id == folderId }?.name ?: "folder"
                "Moved \"$playlistName\" to \"$folderName\""
            }
            _libraryState.update { it.copy(statusBanner = msg) }
        }
    }

    fun addSongToPlaylist(playlistId: Long, playlistName: String, track: AudioTrack) {
        viewModelScope.launch {
            repository.addSongToPlaylist(playlistId, track)
            cloudSync.pushPlaylistById(playlistId)
            _libraryState.update { it.copy(statusBanner = "Added to \"$playlistName\"") }
            CubicMusicWidgetProvider.requestUpdate(getApplication())
        }
    }

    fun createPlaylistAndAddTrack(name: String, track: AudioTrack) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val playlistId = repository.createPlaylist(trimmed)
            if (playlistId > 0L) {
                repository.addSongToPlaylist(playlistId, track)
                cloudSync.pushPlaylistById(playlistId)
            }
            _libraryState.update { it.copy(statusBanner = "Created \"$trimmed\" and added \"${track.title}\"") }
            CubicMusicWidgetProvider.requestUpdate(getApplication())
        }
    }

    fun playFavoriteSongs(shuffle: Boolean = false) {
        viewModelScope.launch {
            val favorites = repository.favoriteSongsFlow.first()
            if (favorites.isEmpty()) {
                _libraryState.update {
                    it.copy(
                        selectedSegment = LibrarySegment.ALL_SONGS,
                        favoritesOnly = true,
                        statusBanner = "No Liked Songs yet — tap the heart on any track to add favorites",
                    )
                }
                return@launch
            }
            _libraryState.update {
                it.copy(
                    selectedSegment = LibrarySegment.ALL_SONGS,
                    favoritesOnly = true,
                )
            }
            val tracks = favorites.map(SongEntity::toAudioTrack).let { if (shuffle) it.shuffled() else it }
            playTrackFromList(tracks, startIndex = 0)
        }
    }

    fun playAlbum(albumName: String, shuffle: Boolean = false) {
        val target = albumName.trim()
        if (target.isEmpty()) return
        viewModelScope.launch {
            val songs = repository.allSongsFlow.first()
                .filter { it.album.trim().equals(target, ignoreCase = true) }
            if (songs.isEmpty()) {
                _libraryState.update { it.copy(statusBanner = "No tracks found for album \"$target\"") }
                return@launch
            }
            val tracks = songs.map(SongEntity::toAudioTrack).let { if (shuffle) it.shuffled() else it }
            playTrackFromList(tracks, startIndex = 0)
        }
    }

    fun startSongRadioFromActiveOrRecent() {
        viewModelScope.launch {
            val ytState = YouTubeIFrameFallbackBridge.state.value
            val activeTrack = if (ytState.isActive && ytState.track != null) {
                ytState.track
            } else {
                playbackState.value.currentTrack
            }
            if (activeTrack != null) {
                startSongRadioForTrack(activeTrack)
                return@launch
            }
            val songs = repository.allSongsFlow.first()
            val fallbackSeed = songs
                .sortedByDescending { it.lastPlayedAtMs ?: (it.dateAddedSec * 1000L) }
                .firstOrNull()
                ?.toAudioTrack()
            if (fallbackSeed != null) {
                startSongRadioForTrack(fallbackSeed)
            } else {
                _libraryState.update {
                    it.copy(statusBanner = "Play or search any song to launch Song Radio")
                }
            }
        }
    }

    fun playPlaylist(playlistId: Long, shuffle: Boolean = false) {
        viewModelScope.launch {
            val songs = repository.observeSongsInPlaylist(playlistId).first()
            if (songs.isEmpty()) {
                _libraryState.update { it.copy(statusBanner = "Playlist has no tracks yet") }
                return@launch
            }
            val hiddenIds = hiddenPlaylistTracks.value[playlistId].orEmpty()
            val playableSongs = songs.filter { it.mediaId !in hiddenIds }
            if (playableSongs.isEmpty()) {
                _libraryState.update { it.copy(statusBanner = "All songs in this playlist are hidden") }
                return@launch
            }
            val tracks = playableSongs.map(SongEntity::toAudioTrack).let { if (shuffle) it.shuffled() else it }
            playTrackFromList(tracks, startIndex = 0)
        }
    }

    fun playPlaylistFromIndex(playlistId: Long, songs: List<SongEntity>, clickedIndex: Int) {
        val clicked = songs.getOrNull(clickedIndex) ?: return
        val hiddenIds = hiddenPlaylistTracks.value[playlistId].orEmpty()
        if (clicked.mediaId in hiddenIds) {
            _libraryState.update {
                it.copy(statusBanner = "\"${clicked.title}\" is hidden in this playlist — unhide from ⋮ menu to play")
            }
            return
        }
        val playableTracks = songs
            .filter { it.mediaId !in hiddenIds }
            .map(SongEntity::toAudioTrack)
        if (playableTracks.isEmpty()) return
        val adjustedIndex = playableTracks.indexOfFirst { it.mediaId == clicked.mediaId }.coerceAtLeast(0)
        playTrackFromList(playableTracks, startIndex = adjustedIndex)
    }

    fun exportBackup(destinationUri: Uri) {
        viewModelScope.launch {
            _libraryState.update { it.copy(isBackupBusy = true) }
            val result = backupManager.exportBackupToUri(destinationUri)
            val message = when (result) {
                is BackupOperationResult.ExportSuccess ->
                    "Backup exported (${result.songCount} songs, ${result.playlistCount} playlists, ${result.historyCount} plays)"
                is BackupOperationResult.Failure -> "Backup failed: ${result.reason}"
                else -> "Backup complete"
            }
            _libraryState.update { it.copy(isBackupBusy = false, statusBanner = message) }
        }
    }

    fun restoreBackup(sourceUri: Uri) {
        viewModelScope.launch {
            _libraryState.update { it.copy(isBackupBusy = true) }
            val result = backupManager.restoreBackupFromUri(sourceUri)
            val message = when (result) {
                is BackupOperationResult.RestoreSuccess ->
                    "Restored ${result.songCount} songs, ${result.playlistCount} playlists & ${result.historyCount} plays"
                is BackupOperationResult.Failure -> "Restore failed: ${result.reason}"
                else -> "Restore complete"
            }
            _libraryState.update { it.copy(isBackupBusy = false, statusBanner = message) }
        }
    }

    fun playSongFromVisibleLibrary(song: SongEntity) {
        val list = visibleSongs.value.map(SongEntity::toAudioTrack)
        val index = list.indexOfFirst { it.mediaId == song.mediaId }.coerceAtLeast(0)
        playTrackFromList(if (list.isEmpty()) listOf(song.toAudioTrack()) else list, index)
    }

    fun persistPlaybackSnapshot() {
        val yt = YouTubeIFrameFallbackBridge.state.value
        val exo = PlaybackServiceBridge.playbackState.value
        val restored = _restoredSnapshot.value
        viewModelScope.launch(Dispatchers.IO) {
            if (yt.isActive && yt.track != null) {
                LastPlaybackStateStore.save(
                    context = app,
                    track = yt.track,
                    queue = yt.queue.ifEmpty { listOf(yt.track) },
                    currentIndex = yt.currentIndex.coerceAtLeast(0),
                    positionMs = yt.positionMs.coerceAtLeast(0L),
                    durationMs = yt.durationMs.takeIf { it > 0L } ?: yt.track.durationMs,
                    shuffleEnabled = yt.shuffleEnabled,
                    repeatMode = yt.repeatMode,
                    wasYouTubeIframe = true,
                )
                return@launch
            }
            val exoTrack = exo.currentTrack
            if (exoTrack != null) {
                LastPlaybackStateStore.save(
                    context = app,
                    track = exoTrack,
                    queue = exo.queue.ifEmpty { listOf(exoTrack) },
                    currentIndex = exo.currentIndex.coerceAtLeast(0),
                    positionMs = exo.positionMs.coerceAtLeast(0L),
                    durationMs = exo.durationMs.takeIf { it > 0L } ?: exoTrack.durationMs,
                    shuffleEnabled = exo.shuffleEnabled,
                    repeatMode = exo.repeatMode,
                    wasYouTubeIframe = false,
                )
                return@launch
            }
            if (restored != null) {
                LastPlaybackStateStore.save(
                    context = app,
                    track = restored.track,
                    queue = restored.queue,
                    currentIndex = restored.currentIndex,
                    positionMs = restored.positionMs,
                    durationMs = restored.durationMs,
                    shuffleEnabled = restored.shuffleEnabled,
                    repeatMode = restored.repeatMode,
                    wasYouTubeIframe = restored.wasYouTubeIframe,
                )
            }
        }
    }

    fun playTrackFromList(tracks: List<AudioTrack>, startIndex: Int, startPositionMs: Long = 0L) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val safeStartMs = startPositionMs.coerceAtLeast(0L)
        val target = tracks[safeIndex]
        _restoredSnapshot.value = null

        playListJob?.cancel()
        playListJob = viewModelScope.launch {
            val offlineUri = downloadAndCacheManager.resolveVerifiedDownloadUri(target.mediaId)
            val isLocal = offlineUri != null ||
                target.uri.startsWith("content://") ||
                target.uri.startsWith("file://") ||
                target.uri.startsWith("/")

            if (isLocal) {
                val updated = if (offlineUri != null) {
                    tracks.mapIndexed { idx, t -> if (idx == safeIndex) t.copy(uri = offlineUri) else t }
                } else {
                    tracks
                }
                YouTubeIFrameFallbackBridge.stopAndDeactivate()
                PlaybackServiceBridge.dispatch(app) { engine ->
                    engine.playTracks(updated, safeIndex, safeStartMs)
                }
                return@launch
            }

            // Online track stored in Library/Playlist: re-resolve fresh original audio stream cleanly
            _resolvingMediaId.value = target.mediaId
            try {
                val stub = com.cubicmusic.innertube.InnertubeTrack(
                    mediaId = target.mediaId,
                    title = target.title,
                    artists = listOf(target.artist),
                    album = target.album,
                    durationMs = target.durationMs,
                    thumbnailUrl = target.artworkUri,
                )
                val activeStreamer = storageSettings.value.streamerMode
                val resolved = app.innertubeRepository.resolvePlayableAudioTrack(
                    track = stub,
                    source = target.source,
                    timeoutMs = if (activeStreamer == com.example.playback.StreamerEngineMode.YOUTUBE_IFRAME) 8_000L else 15_000L,
                )
                resolved.fold(
                    onSuccess = { initialPlayable ->
                        var playable = initialPlayable
                        if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(playable.uri) &&
                            activeStreamer != com.example.playback.StreamerEngineMode.YOUTUBE_IFRAME
                        ) {
                            // Mirror CubicDownloadAndCacheManager: try alternate Topic/audio releases for direct ExoPlayer stream
                            val q = "${target.title} ${target.artist}".trim()
                            val alternates = runCatching {
                                app.innertubeRepository.search(
                                    query = q,
                                    filter = com.cubicmusic.innertube.SearchFilter.SONGS,
                                ).tracks.filter { it.mediaId != target.mediaId }.take(2)
                            }.getOrDefault(emptyList())
                            for (alt in alternates) {
                                val altRes = app.innertubeRepository.resolvePlayableAudioTrack(
                                    track = alt,
                                    source = target.source,
                                    forceRefresh = true,
                                    timeoutMs = 10_000L,
                                ).getOrNull()
                                if (altRes != null && (altRes.uri.startsWith("http://") || altRes.uri.startsWith("https://"))) {
                                    playable = altRes.copy(mediaId = target.mediaId, title = target.title, artist = target.artist)
                                    break
                                }
                            }
                        }

                        val updatedList = tracks.mapIndexed { idx, t -> if (idx == safeIndex) playable else t }
                        if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(playable.uri)) {
                            val videoId = YouTubeIFrameFallbackBridge.extractVideoId(playable.uri)
                            PlaybackServiceBridge.dispatch(app) { engine -> engine.stopAndClearQueue() }
                            YouTubeIFrameFallbackBridge.playQueue(updatedList, safeIndex, videoId, safeStartMs)
                        } else {
                            YouTubeIFrameFallbackBridge.stopAndDeactivate()
                            PlaybackServiceBridge.dispatch(app) { engine ->
                                engine.playTracks(updatedList, safeIndex, safeStartMs)
                            }
                        }
                    },
                    onFailure = { err ->
                        _libraryState.update {
                            it.copy(statusBanner = err.message ?: "Unable to stream \"${target.title}\"")
                        }
                    },
                )
            } finally {
                if (_resolvingMediaId.value == target.mediaId) {
                    _resolvingMediaId.value = null
                }
            }
        }
    }

    fun playAllVisible(shuffle: Boolean) {
        val list = visibleSongs.value.map(SongEntity::toAudioTrack)
        if (list.isEmpty()) return
        val ordered = if (shuffle) list.shuffled() else list
        playTrackFromList(ordered, startIndex = 0)
    }

    fun playNext(track: AudioTrack) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.playNext(track)
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.playNext(track) }
        }
        _libraryState.update { it.copy(statusBanner = "Playing next: ${track.title}") }
    }

    fun addToQueue(track: AudioTrack) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.addToQueue(track)
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.addToQueue(track) }
        }
        _libraryState.update { it.copy(statusBanner = "Added to queue: ${track.title}") }
    }

    fun removeFromQueue(index: Int) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.removeFromQueue(index)
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.removeFromQueue(index) }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.moveQueueItem(fromIndex, toIndex)
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.moveQueueItem(fromIndex, toIndex) }
        }
    }

    fun jumpToQueueIndex(index: Int) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.jumpToQueueIndex(index)
        } else if (PlaybackServiceBridge.playbackState.value.currentTrack != null) {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.jumpToQueueIndex(index) }
        } else {
            val restored = _restoredSnapshot.value ?: return
            val q = restored.queue.ifEmpty { listOf(restored.track) }
            if (index !in q.indices) return
            playTrackFromList(q, index)
        }
    }

    fun clearQueue() {
        _restoredSnapshot.value = null
        LastPlaybackStateStore.clear(app)
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        PlaybackServiceBridge.dispatch(app) { engine -> engine.stopAndClearQueue() }
    }

    fun togglePlayPause() {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.togglePlayPause()
            persistPlaybackSnapshot()
        } else if (PlaybackServiceBridge.playbackState.value.currentTrack != null) {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.togglePlayPause() }
            persistPlaybackSnapshot()
        } else {
            val restored = _restoredSnapshot.value ?: return
            playTrackFromList(
                tracks = restored.queue.ifEmpty { listOf(restored.track) },
                startIndex = restored.currentIndex.coerceIn(0, restored.queue.lastIndex.coerceAtLeast(0)),
                startPositionMs = restored.positionMs.coerceAtLeast(0L),
            )
        }
    }

    fun seekTo(positionMs: Long) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.seekTo(positionMs)
        } else if (PlaybackServiceBridge.playbackState.value.currentTrack != null) {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.seekTo(positionMs) }
        } else {
            val clamped = positionMs.coerceAtLeast(0L)
            _restoredSnapshot.update { it?.copy(positionMs = clamped) }
            persistPlaybackSnapshot()
        }
    }

    fun seekBy(deltaMs: Long) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.seekBy(deltaMs)
        } else if (PlaybackServiceBridge.playbackState.value.currentTrack != null) {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.seekBy(deltaMs) }
        } else {
            val restored = _restoredSnapshot.value ?: return
            val maxDur = restored.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
            val target = (restored.positionMs + deltaMs).coerceIn(0L, maxDur)
            _restoredSnapshot.value = restored.copy(positionMs = target)
            persistPlaybackSnapshot()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(DspSettings.MIN_SPEED, DspSettings.MAX_SPEED)
        val current = playbackState.value.dspSettings
        updateDspSettings(current.copy(playbackSpeed = clamped))
    }

    fun skipToNext() {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.skipToNext()
        } else if (PlaybackServiceBridge.playbackState.value.currentTrack != null) {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.skipToNext() }
        } else {
            val restored = _restoredSnapshot.value ?: return
            val q = restored.queue.ifEmpty { listOf(restored.track) }
            val nextIdx = (restored.currentIndex + 1).coerceAtMost(q.lastIndex)
            playTrackFromList(q, nextIdx)
        }
    }

    fun skipToPrevious() {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.skipToPrevious()
        } else if (PlaybackServiceBridge.playbackState.value.currentTrack != null) {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.skipToPrevious() }
        } else {
            val restored = _restoredSnapshot.value ?: return
            if (restored.positionMs > 3_500L) {
                seekTo(0L)
                return
            }
            val q = restored.queue.ifEmpty { listOf(restored.track) }
            val prevIdx = (restored.currentIndex - 1).coerceAtLeast(0)
            playTrackFromList(q, prevIdx)
        }
    }

    fun toggleShuffle() {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.toggleShuffle()
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.toggleShuffle() }
        }
        cloudSync.pushUserProfileAndSettings()
    }

    fun cycleRepeatMode() {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.cycleRepeatMode()
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.cycleRepeatMode() }
        }
    }

    fun retryPlayback() {
        val yt = YouTubeIFrameFallbackBridge.state.value
        if (yt.isActive && yt.track != null && yt.videoId != null) {
            YouTubeIFrameFallbackBridge.playQueue(
                tracks = yt.queue.ifEmpty { listOf(yt.track) },
                startIndex = yt.currentIndex.coerceAtLeast(0),
                resolvedVideoId = yt.videoId,
            )
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.retryCurrentTrack() }
        }
    }

    fun updateDspSettings(settings: DspSettings) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.setPlaybackRate(settings.playbackSpeed)
        }
        PlaybackServiceBridge.dispatch(app) { engine -> engine.updateDspSettings(settings) }
        viewModelScope.launch {
            dspPrefs.updateDspSettings(settings)
            cloudSync.pushUserProfileAndSettings()
        }
    }

    fun resetDspDefaults() {
        updateDspSettings(DspSettings())
    }

    fun setSleepTimer(minutes: Int) {
        PlaybackServiceBridge.dispatch(app) { engine ->
            if (minutes <= 0) engine.cancelSleepTimer() else engine.startSleepTimer(minutes)
        }
        ytSleepTimerJob?.cancel()
        ytSleepTimerJob = null
        if (minutes <= 0) {
            ytSleepTimerTargetEndMs = 0L
            _ytSleepTimerState.value = null to false
            return
        }
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            ytSleepTimerTargetEndMs = System.currentTimeMillis() + minutes * 60_000L
            _ytSleepTimerState.value = (ytSleepTimerTargetEndMs - System.currentTimeMillis()).coerceAtLeast(0L) to false
            launchYtSleepCountdown()
        } else {
            ytSleepTimerTargetEndMs = 0L
            _ytSleepTimerState.value = null to false
        }
    }

    fun setSleepTimerEndOfTrack() {
        PlaybackServiceBridge.dispatch(app) { engine ->
            engine.startSleepTimerEndOfTrack()
        }
        ytSleepTimerJob?.cancel()
        ytSleepTimerJob = null
        ytSleepTimerTargetEndMs = 0L
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            _ytSleepTimerState.value = null to true
            val existingHook = YouTubeIFrameFallbackBridge.onCheckSleepTimerEndOfTrack
            YouTubeIFrameFallbackBridge.onCheckSleepTimerEndOfTrack = {
                val vmTriggered = _ytSleepTimerState.value.second
                if (vmTriggered) {
                    _ytSleepTimerState.value = null to false
                }
                val engineTriggered = existingHook?.invoke() == true
                vmTriggered || engineTriggered
            }
        } else {
            _ytSleepTimerState.value = null to false
        }
    }

    fun extendSleepTimer(addMinutes: Int = 5) {
        if (addMinutes <= 0) return
        PlaybackServiceBridge.dispatch(app) { engine ->
            engine.extendSleepTimer(addMinutes)
        }
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            val now = System.currentTimeMillis()
            ytSleepTimerTargetEndMs = if (ytSleepTimerTargetEndMs > now) {
                ytSleepTimerTargetEndMs + addMinutes * 60_000L
            } else {
                now + addMinutes * 60_000L
            }
            _ytSleepTimerState.value = (ytSleepTimerTargetEndMs - now).coerceAtLeast(0L) to false
            if (ytSleepTimerJob?.isActive != true) {
                launchYtSleepCountdown()
            }
        }
    }

    private fun launchYtSleepCountdown() {
        ytSleepTimerJob?.cancel()
        ytSleepTimerJob = viewModelScope.launch {
            while (isActive) {
                val remaining = ytSleepTimerTargetEndMs - System.currentTimeMillis()
                if (remaining <= 0L) {
                    val steps = 20
                    for (i in steps downTo 0) {
                        val pct = ((i.toFloat() / steps) * 100f).toInt()
                        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                            YouTubeIFrameFallbackBridge.setVolumePercent(pct)
                        }
                        delay(100L)
                    }
                    if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                        YouTubeIFrameFallbackBridge.pause()
                        YouTubeIFrameFallbackBridge.setVolumePercent(100)
                    }
                    ytSleepTimerTargetEndMs = 0L
                    _ytSleepTimerState.value = null to false
                    break
                }
                _ytSleepTimerState.value = remaining to false
                delay(1_000L)
            }
        }
    }

    fun updateStorageSettings(settings: EngineStorageSettings) {
        val previousStreamer = storageSettings.value.streamerMode
        YouTubeIFrameFallbackBridge.setAutoplayEnabled(settings.autoplayEnabled)
        app.innertubeRepository.setDataSaverEnabled(settings.dataSaverEnabled)
        app.innertubeRepository.setStreamerMode(settings.streamerMode.id)
        viewModelScope.launch {
            storagePrefs.updateSettings(settings)
            downloadAndCacheManager.updateMaxCacheSizeBytes(settings.maxPlaybackCacheBytes)
            PlaybackServiceBridge.dispatch(app) { engine ->
                engine.updateStorageSettings(settings)
            }
            if (previousStreamer != settings.streamerMode) {
                val activeState = playbackState.value
                val activeTrack = activeState.currentTrack
                if (activeTrack != null && !activeTrack.isLocal) {
                    app.innertubeRepository.evictCachedStream(activeTrack.mediaId, activeTrack.uri)
                    val q = activeState.queue.ifEmpty { listOf(activeTrack) }
                    val idx = activeState.currentIndex.coerceIn(0, q.lastIndex)
                    playTrackFromList(q, idx)
                }
            }
            cloudSync.pushUserProfileAndSettings()
        }
    }

    fun exportPlaylistAsM3u(playlistId: Long, playlistName: String, onSharePayload: (String) -> Unit) {
        viewModelScope.launch {
            val songs = repository.observeSongsInPlaylist(playlistId).first()
            val payload = PlaylistShareAndImportManager.exportToM3u(
                playlistName = playlistName,
                tracks = songs.map(SongEntity::toAudioTrack),
            )
            onSharePayload(payload)
            _libraryState.update { it.copy(statusBanner = "Exported \"$playlistName\" as M3U (${songs.size} tracks)") }
        }
    }

    fun exportPlaylistAsJson(playlistId: Long, playlistName: String, onSharePayload: (String) -> Unit) {
        viewModelScope.launch {
            val songs = repository.observeSongsInPlaylist(playlistId).first()
            val payload = PlaylistShareAndImportManager.exportToJson(
                playlistName = playlistName,
                tracks = songs.map(SongEntity::toAudioTrack),
            )
            onSharePayload(payload)
            _libraryState.update { it.copy(statusBanner = "Exported \"$playlistName\" as JSON (${songs.size} tracks)") }
        }
    }

    fun importPlaylistFromFileUri(uri: Uri) {
        viewModelScope.launch {
            val result = PlaylistShareAndImportManager.importFromUri(app, uri)
            result.fold(
                onSuccess = { imported ->
                    if (imported.tracks.isEmpty()) {
                        _libraryState.update { it.copy(statusBanner = "Playlist file contained no valid tracks") }
                        return@fold
                    }
                    repository.syncAudioTracks(imported.tracks)
                    val playlistId = repository.createPlaylist(imported.name)
                    imported.tracks.forEach { track ->
                        repository.addSongToPlaylist(playlistId, track)
                    }
                    cloudSync.pushPlaylistById(playlistId)
                    _libraryState.update {
                        it.copy(statusBanner = "Imported \"${imported.name}\" (${imported.tracks.size} tracks)")
                    }
                },
                onFailure = { err ->
                    _libraryState.update {
                        it.copy(statusBanner = "Playlist import failed: ${err.localizedMessage ?: "Unsupported file"}")
                    }
                },
            )
        }
    }

    fun clearPlaybackCache() {
        viewModelScope.launch {
            val freed = downloadAndCacheManager.clearPlaybackCache()
            val mb = freed / (1024f * 1024f)
            _libraryState.update {
                it.copy(statusBanner = "Cleared playback cache (${String.format(java.util.Locale.US, "%.1f", mb)} MB freed)")
            }
        }
    }

    fun verifyAllDownloads() {
        viewModelScope.launch {
            val (healthy, corrupt) = downloadAndCacheManager.verifyAllDownloads()
            _libraryState.update {
                it.copy(statusBanner = "Verified downloads: $healthy healthy, $corrupt corrupt isolated")
            }
        }
    }

    fun downloadTrack(track: AudioTrack) {
        if (track.isLocal) {
            _libraryState.update { it.copy(statusBanner = "\"${track.title}\" is already stored locally on device") }
            return
        }
        downloadAndCacheManager.enqueueAudioTrackDownload(track)
        _libraryState.update { it.copy(statusBanner = "Downloading offline: ${track.title}") }
    }

    fun downloadPlaylistSongs(songs: List<SongEntity>) {
        val onlineTracks = songs.filterNot {
            it.uri.startsWith("content://") || it.uri.startsWith("file://") || it.uri.startsWith("/")
        }.map { song ->
            com.cubicmusic.innertube.InnertubeTrack(
                mediaId = song.mediaId,
                title = song.title,
                artists = listOf(song.artist),
                album = song.album,
                durationMs = song.durationMs,
                thumbnailUrl = song.artworkUri,
            )
        }
        if (onlineTracks.isEmpty()) {
            _libraryState.update { it.copy(statusBanner = "All tracks in this playlist are already local") }
            return
        }
        downloadAndCacheManager.enqueuePlaylistDownload(onlineTracks)
        _libraryState.update { it.copy(statusBanner = "Queued ${onlineTracks.size} playlist track(s) for offline download") }
    }

    fun saveCachedTrack(track: AudioTrack) {
        if (track.isLocal) {
            _libraryState.update { it.copy(statusBanner = "\"${track.title}\" is already stored locally on device") }
            return
        }
        downloadAndCacheManager.enqueueAudioTrackDownload(track)
        _libraryState.update { it.copy(statusBanner = "Saving cached song offline: ${track.title}") }
    }

    fun saveAllCachedTracks(songs: List<SongEntity> = cachedSongs.value) {
        val alreadyDownloaded = downloadedMediaIds.value
        val targets = songs.filter { song ->
            val isLocal = song.uri.startsWith("content://") ||
                song.uri.startsWith("file://") ||
                song.uri.startsWith("/")
            !isLocal && song.mediaId !in alreadyDownloaded
        }
        if (targets.isEmpty()) {
            _libraryState.update { it.copy(statusBanner = "All cached songs are already saved offline") }
            return
        }
        downloadAndCacheManager.saveAllCachedTracks(targets)
        _libraryState.update {
            it.copy(statusBanner = "Saving ${targets.size} cached song(s) offline")
        }
    }

    fun pauseDownloads() {
        downloadAndCacheManager.pauseAllDownloads()
    }

    fun resumeDownloads() {
        downloadAndCacheManager.resumeAllDownloads()
    }

    fun cancelDownloads(mediaIds: Collection<String>) {
        downloadAndCacheManager.cancelDownloadsForMediaIds(mediaIds)
        _libraryState.update { it.copy(statusBanner = "Cancelled download(s)") }
    }

    fun removeDownloads(mediaIds: Collection<String>) {
        viewModelScope.launch {
            downloadAndCacheManager.removeDownloadsForMediaIds(mediaIds)
            _libraryState.update { it.copy(statusBanner = "Removed offline download(s)") }
        }
    }

    fun redownloadCorrupt(mediaId: String) {
        downloadAndCacheManager.redownloadCorrupt(mediaId)
        _libraryState.update { it.copy(statusBanner = "Queued redownload for corrupt track") }
    }

    fun cleanUpCorruptDownloads() {
        viewModelScope.launch {
            val removed = downloadAndCacheManager.cleanUpCorruptDownloads()
            _libraryState.update {
                it.copy(statusBanner = "Cleaned up $removed corrupt/failed download(s)")
            }
        }
    }

    fun deleteDownload(mediaId: String) {
        viewModelScope.launch {
            downloadAndCacheManager.deleteDownload(mediaId)
            _libraryState.update { it.copy(statusBanner = "Removed offline download") }
        }
    }

    fun restoreCachedUpdateIfPresent() {
        viewModelScope.launch(Dispatchers.IO) {
            val cached = GitHubReleaseChecker.findCachedApk(app) ?: return@launch
            val installedTag = "v${com.example.BuildConfig.VERSION_NAME}"
            if (cached.name.contains(installedTag, ignoreCase = true)) {
                runCatching { cached.delete() }
                return@launch
            }
            _releaseCheckState.update { current ->
                if (current.isDownloading || current.downloadedApkPath != null) return@update current
                current.copy(
                    apkFileName = current.apkFileName ?: cached.name,
                    downloadedApkPath = cached.absolutePath,
                    statusMessage = "Downloaded ${cached.name} — tap Install to update",
                )
            }
        }
    }

    fun checkForAppUpdates(silentOnFailure: Boolean = false) {
        if (_releaseCheckState.value.isChecking || _releaseCheckState.value.isDownloading) return
        viewModelScope.launch {
            val previous = _releaseCheckState.value
            if (!silentOnFailure) {
                _releaseCheckState.update {
                    it.copy(isChecking = true, statusMessage = "Checking GitHub Releases…")
                }
            }
            val result = GitHubReleaseChecker.checkLatestRelease()
            if (silentOnFailure && result.latestTag == null) {
                _releaseCheckState.value = previous
                return@launch
            }
            val cached = GitHubReleaseChecker.findCachedApk(
                context = app,
                expectedFileName = result.apkFileName,
                expectedTag = result.latestTag,
                expectedBytes = result.apkSizeBytes,
            )
            _releaseCheckState.value = if (cached != null) {
                result.copy(
                    apkFileName = result.apkFileName ?: cached.name,
                    downloadedApkPath = cached.absolutePath,
                    statusMessage = "${result.latestTag ?: cached.name} downloaded — tap Install to update",
                )
            } else {
                result
            }
        }
    }

    fun downloadUpdate(context: Context) {
        val current = _releaseCheckState.value
        val url = current.apkDownloadUrl ?: return
        if (current.isDownloading) return
        val fileName = current.apkFileName ?: "MusicStreamPro-${current.latestTag ?: "latest"}.apk"
        val appContext = context.applicationContext
        viewModelScope.launch {
            _releaseCheckState.update {
                it.copy(
                    isDownloading = true,
                    downloadProgress = 0,
                    downloadedApkPath = null,
                    statusMessage = "Downloading $fileName… 0%",
                )
            }
            runCatching {
                GitHubReleaseChecker.downloadApk(
                    context = appContext,
                    downloadUrl = url,
                    fileName = fileName,
                    expectedBytes = current.apkSizeBytes,
                    onProgress = { pct, doneBytes, totalBytes ->
                        val doneMb = doneBytes / (1024.0 * 1024.0)
                        val msg = if (totalBytes > 0L) {
                            val totalMb = totalBytes / (1024.0 * 1024.0)
                            String.format("Downloading… %.1f / %.1f MB (%d%%)", doneMb, totalMb, pct)
                        } else {
                            String.format("Downloading… %.1f MB", doneMb)
                        }
                        _releaseCheckState.update {
                            it.copy(
                                downloadProgress = pct,
                                statusMessage = msg,
                            )
                        }
                    },
                )
            }.onSuccess { apkFile ->
                _releaseCheckState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 100,
                        apkFileName = apkFile.name,
                        downloadedApkPath = apkFile.absolutePath,
                        statusMessage = "Downloaded ${apkFile.name} — tap Install to update",
                    )
                }
            }.onFailure { err ->
                _releaseCheckState.update {
                    it.copy(
                        isDownloading = false,
                        statusMessage = "Update download failed: ${err.localizedMessage ?: "unknown error"}",
                    )
                }
            }
        }
    }

    fun installDownloadedUpdate(context: Context) {
        val current = _releaseCheckState.value
        val file = current.downloadedApkPath
            ?.let { java.io.File(it) }
            ?.takeIf { it.isFile && it.length() > 100_000L }
            ?: GitHubReleaseChecker.findCachedApk(
                context = app,
                expectedFileName = current.apkFileName,
                expectedTag = current.latestTag,
            )
        if (file == null) {
            _releaseCheckState.update {
                it.copy(
                    downloadedApkPath = null,
                    statusMessage = "Downloaded APK not found — tap Download again",
                )
            }
            return
        }
        when (val result = GitHubReleaseChecker.installApk(context, file)) {
            InstallLaunchResult.Launched -> {
                _releaseCheckState.update {
                    it.copy(
                        downloadedApkPath = file.absolutePath,
                        statusMessage = "Installer opened for ${file.name}",
                    )
                }
            }
            InstallLaunchResult.PermissionRequired -> {
                _releaseCheckState.update {
                    it.copy(
                        downloadedApkPath = file.absolutePath,
                        statusMessage = "Allow 'Install unknown apps', then tap Install again",
                    )
                }
            }
            is InstallLaunchResult.Error -> {
                if (result.deleteFile) {
                    runCatching { file.delete() }
                }
                _releaseCheckState.update {
                    it.copy(
                        downloadedApkPath = if (result.deleteFile) null else file.absolutePath,
                        statusMessage = result.message,
                    )
                }
            }
        }
    }

    private fun sortSongEntitiesStably(
        songs: List<SongEntity>,
        sortOrder: LocalSortOrder,
    ): List<SongEntity> = when (sortOrder) {
        LocalSortOrder.TITLE_ASC -> songs.sortedWith(
            compareBy<SongEntity> { it.title.lowercase() }
                .thenBy { it.artist.lowercase() }
                .thenBy { it.mediaId },
        )
        LocalSortOrder.ARTIST_ASC -> songs.sortedWith(
            compareBy<SongEntity> { it.artist.lowercase() }
                .thenBy { it.album.lowercase() }
                .thenBy { it.title.lowercase() }
                .thenBy { it.mediaId },
        )
        LocalSortOrder.DATE_ADDED_DESC -> songs.sortedWith(
            compareByDescending<SongEntity> { it.dateAddedSec }
                .thenBy { it.title.lowercase() }
                .thenBy { it.mediaId },
        )
        LocalSortOrder.DURATION_DESC -> songs.sortedWith(
            compareByDescending<SongEntity> { it.durationMs }
                .thenBy { it.title.lowercase() }
                .thenBy { it.mediaId },
        )
    }
}
