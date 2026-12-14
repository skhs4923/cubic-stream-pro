package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.CubicMusicApplication
import com.example.data.AudioTrack
import com.example.data.LocalSortOrder
import com.example.data.backup.BackupOperationResult
import com.example.data.db.dao.PlaylistWithCount
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.SongEntity
import com.example.data.repository.ListeningStatsSnapshot
import com.example.playback.ActiveDownloadState
import com.example.playback.DspSettings
import com.example.playback.EngineStorageSettings
import com.example.playback.PlaybackErrorState
import com.example.playback.PlaybackServiceBridge
import com.example.playback.PlaybackUiState
import com.example.playback.YouTubeIFrameFallbackBridge
import com.example.data.TrackSource
import com.example.system.GitHubReleaseChecker
import com.example.system.ReleaseCheckState
import com.example.ui.theme.ThemeSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibrarySegment(val label: String) {
    ALL_SONGS("Songs"),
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
    private val repository = app.libraryRepository
    private val backupManager = app.backupManager
    private val downloadAndCacheManager = app.downloadAndCacheManager

    private val _libraryState = MutableStateFlow(LocalLibraryUiState())
    val libraryState: StateFlow<LocalLibraryUiState> = _libraryState.asStateFlow()

    private val _releaseCheckState = MutableStateFlow(ReleaseCheckState())
    val releaseCheckState: StateFlow<ReleaseCheckState> = _releaseCheckState.asStateFlow()

    private val _resolvingMediaId = MutableStateFlow<String?>(null)
    val resolvingMediaId: StateFlow<String?> = _resolvingMediaId.asStateFlow()

    private var playListJob: Job? = null
    private data class YtSleepTimerState(
        val remainingMs: Long? = null,
        val endOfTrack: Boolean = false,
    )
    private val _ytSleepTimerState = MutableStateFlow(YtSleepTimerState())
    private var ytSleepTimerJob: Job? = null
    private var ytSleepTimerTargetEndMs: Long = 0L
    private var ytSleepTimerTrackId: String? = null

    val playbackState: StateFlow<PlaybackUiState> = combine(
        PlaybackServiceBridge.playbackState,
        YouTubeIFrameFallbackBridge.state,
        repository.allSongsFlow,
        _ytSleepTimerState,
    ) { exoState, ytState, songs, ytSleep ->
        val baseState = if (ytState.isActive && ytState.track != null) {
            exoState.copy(
                currentTrack = ytState.track,
                queue = ytState.queue.ifEmpty { listOf(ytState.track) },
                currentIndex = ytState.currentIndex.coerceAtLeast(0),
                isPlaying = ytState.isPlaying,
                isBuffering = ytState.isBuffering,
                positionMs = ytState.positionMs,
                durationMs = ytState.durationMs,
                shuffleEnabled = ytState.shuffleEnabled,
                repeatMode = ytState.repeatMode,
                sleepTimerRemainingMs = ytSleep.remainingMs,
                sleepTimerEndOfTrack = ytSleep.endOfTrack,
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
        } else {
            exoState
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

    val playlists: StateFlow<List<PlaylistWithCount>> = repository.playlistsWithCountsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    /**
     * Playlists that contain at least one verified offline downloaded track — surfaced in `Library -> Downloaded`.
     */
    val downloadedPlaylists: StateFlow<List<PlaylistWithCount>> = combine(
        playlists,
        downloadedMediaIds,
    ) { allPlaylists, dlIds ->
        if (dlIds.isEmpty()) {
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
            repository.allSongsFlow.collect { songs ->
                PlaybackServiceBridge.cachedLocalTracks = songs.map(SongEntity::toAudioTrack)
            }
        }
        viewModelScope.launch {
            YouTubeIFrameFallbackBridge.state.collect { ytState ->
                if (!ytState.isActive) {
                    if (ytSleepTimerJob != null || _ytSleepTimerState.value != YtSleepTimerState()) {
                        ytSleepTimerJob?.cancel()
                        ytSleepTimerJob = null
                        ytSleepTimerTargetEndMs = 0L
                        ytSleepTimerTrackId = null
                        _ytSleepTimerState.value = YtSleepTimerState()
                    }
                    return@collect
                }
                val sleep = _ytSleepTimerState.value
                if (sleep.endOfTrack) {
                    val trackChanged = ytSleepTimerTrackId != null && ytState.track?.mediaId != ytSleepTimerTrackId
                    val trackEnded = ytState.durationMs > 0L &&
                        !ytState.isPlaying &&
                        !ytState.isBuffering &&
                        ytState.positionMs >= (ytState.durationMs - 1_000L).coerceAtLeast(0L)
                    if (trackChanged || trackEnded) {
                        YouTubeIFrameFallbackBridge.pause()
                        ytSleepTimerTrackId = null
                        _ytSleepTimerState.value = YtSleepTimerState()
                    }
                }
            }
        }
    }

    override fun onCleared() {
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
            val tracks = scanner.scanMediaStore(sortOrder = _libraryState.value.sortOrder)
            if (tracks.isNotEmpty()) {
                repository.syncAudioTracks(tracks)
            }
            _libraryState.update { state ->
                state.copy(
                    isScanning = false,
                    statusBanner = if (tracks.isEmpty()) {
                        "Scan complete — 0 MediaStore music tracks found"
                    } else {
                        "Synced ${tracks.size} on-device tracks to Room library"
                    },
                )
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
        repository.observeSongsInPlaylist(playlistId)

    fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.renamePlaylist(playlistId, trimmed)
            _libraryState.update { it.copy(statusBanner = "Renamed playlist to \"$trimmed\"") }
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, mediaId: String) {
        viewModelScope.launch {
            repository.removeSongFromPlaylist(playlistId, mediaId)
            _libraryState.update { it.copy(statusBanner = "Removed track from playlist") }
        }
    }

    fun clearStatusBanner() {
        _libraryState.update { it.copy(statusBanner = null) }
    }

    fun toggleFavorite(mediaId: String) {
        viewModelScope.launch {
            repository.toggleFavorite(mediaId)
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
            repository.createPlaylist(trimmed)
            _libraryState.update { it.copy(statusBanner = "Created playlist \"$trimmed\"") }
        }
    }

    fun deletePlaylist(playlistId: Long, name: String) {
        viewModelScope.launch {
            repository.deletePlaylist(playlistId)
            _libraryState.update { it.copy(statusBanner = "Deleted playlist \"$name\"") }
        }
    }

    fun addSongToPlaylist(playlistId: Long, playlistName: String, track: AudioTrack) {
        viewModelScope.launch {
            repository.addSongToPlaylist(playlistId, track)
            _libraryState.update { it.copy(statusBanner = "Added to \"$playlistName\"") }
        }
    }

    fun playPlaylist(playlistId: Long, shuffle: Boolean = false) {
        viewModelScope.launch {
            val songs = repository.observeSongsInPlaylist(playlistId).first()
            if (songs.isEmpty()) {
                _libraryState.update { it.copy(statusBanner = "Playlist has no tracks yet") }
                return@launch
            }
            val tracks = songs.map(SongEntity::toAudioTrack).let { if (shuffle) it.shuffled() else it }
            playTrackFromList(tracks, startIndex = 0)
        }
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

    fun playTrackFromList(tracks: List<AudioTrack>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val target = tracks[safeIndex]

        playListJob?.cancel()
        playListJob = viewModelScope.launch {
            _resolvingMediaId.value = target.mediaId
            try {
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
                        engine.playTracks(updated, safeIndex)
                    }
                    return@launch
                }

                // Online track stored in Library/Playlist: re-resolve fresh original audio stream cleanly
                val stub = com.cubicmusic.innertube.InnertubeTrack(
                    mediaId = target.mediaId,
                    title = target.title,
                    artists = listOf(target.artist),
                    album = target.album,
                    durationMs = target.durationMs,
                    thumbnailUrl = target.artworkUri,
                )
                val resolved = app.innertubeRepository.resolvePlayableAudioTrack(stub, target.source)
                resolved.fold(
                    onSuccess = { playable ->
                        val updatedList = tracks.mapIndexed { idx, t -> if (idx == safeIndex) playable else t }
                        if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(playable.uri)) {
                            val videoId = YouTubeIFrameFallbackBridge.extractVideoId(playable.uri)
                            PlaybackServiceBridge.dispatch(app) { engine -> engine.stopAndClearQueue() }
                            YouTubeIFrameFallbackBridge.playQueue(updatedList, safeIndex, videoId)
                        } else {
                            YouTubeIFrameFallbackBridge.stopAndDeactivate()
                            PlaybackServiceBridge.dispatch(app) { engine ->
                                engine.playTracks(updatedList, safeIndex)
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
        if (YouTubeIFrameFallbackBridge.state.value.isActive) return
        PlaybackServiceBridge.dispatch(app) { engine -> engine.moveQueueItem(fromIndex, toIndex) }
    }

    fun jumpToQueueIndex(index: Int) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            val ytQueue = YouTubeIFrameFallbackBridge.state.value.queue
            if (index in ytQueue.indices) {
                playTrackFromList(ytQueue, index)
            }
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.jumpToQueueIndex(index) }
        }
    }

    fun clearQueue() {
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        PlaybackServiceBridge.dispatch(app) { engine -> engine.stopAndClearQueue() }
    }

    fun togglePlayPause() {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.togglePlayPause()
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.togglePlayPause() }
        }
    }

    fun seekTo(positionMs: Long) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.seekTo(positionMs)
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.seekTo(positionMs) }
        }
    }

    fun skipToNext() {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.skipToNext()
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.skipToNext() }
        }
    }

    fun skipToPrevious() {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.skipToPrevious()
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.skipToPrevious() }
        }
    }

    fun toggleShuffle() {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.toggleShuffle()
        } else {
            PlaybackServiceBridge.dispatch(app) { engine -> engine.toggleShuffle() }
        }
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
        }
    }

    fun resetDspDefaults() {
        updateDspSettings(DspSettings())
    }

    fun setSleepTimer(minutes: Int) {
        ytSleepTimerJob?.cancel()
        ytSleepTimerJob = null
        ytSleepTimerTrackId = null
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            PlaybackServiceBridge.dispatch(app) { it.cancelSleepTimer() }
            if (minutes <= 0) {
                ytSleepTimerTargetEndMs = 0L
                _ytSleepTimerState.value = YtSleepTimerState()
            } else {
                ytSleepTimerTargetEndMs = System.currentTimeMillis() + minutes * 60_000L
                _ytSleepTimerState.value = YtSleepTimerState(
                    remainingMs = (ytSleepTimerTargetEndMs - System.currentTimeMillis()).coerceAtLeast(0L),
                    endOfTrack = false,
                )
                startYtSleepTimerTicker()
            }
        } else {
            ytSleepTimerTargetEndMs = 0L
            _ytSleepTimerState.value = YtSleepTimerState()
            PlaybackServiceBridge.dispatch(app) { engine ->
                if (minutes <= 0) engine.cancelSleepTimer() else engine.startSleepTimer(minutes)
            }
        }
    }

    fun setSleepTimerEndOfTrack() {
        ytSleepTimerJob?.cancel()
        ytSleepTimerJob = null
        ytSleepTimerTargetEndMs = 0L
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            PlaybackServiceBridge.dispatch(app) { it.cancelSleepTimer() }
            ytSleepTimerTrackId = YouTubeIFrameFallbackBridge.state.value.track?.mediaId
            _ytSleepTimerState.value = YtSleepTimerState(remainingMs = null, endOfTrack = true)
        } else {
            ytSleepTimerTrackId = null
            _ytSleepTimerState.value = YtSleepTimerState()
            PlaybackServiceBridge.dispatch(app) { engine ->
                engine.startSleepTimerEndOfTrack()
            }
        }
    }

    fun extendSleepTimer(addMinutes: Int = 5) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            val remaining = _ytSleepTimerState.value.remainingMs
            if (remaining == null || ytSleepTimerTargetEndMs <= System.currentTimeMillis()) {
                setSleepTimer(addMinutes)
                return
            }
            ytSleepTimerTargetEndMs += addMinutes * 60_000L
            _ytSleepTimerState.value = YtSleepTimerState(
                remainingMs = (ytSleepTimerTargetEndMs - System.currentTimeMillis()).coerceAtLeast(0L),
                endOfTrack = false,
            )
            if (ytSleepTimerJob?.isActive != true) {
                startYtSleepTimerTicker()
            }
        } else {
            PlaybackServiceBridge.dispatch(app) { engine ->
                engine.extendSleepTimer(addMinutes)
            }
        }
    }

    private fun startYtSleepTimerTicker() {
        ytSleepTimerJob?.cancel()
        ytSleepTimerJob = viewModelScope.launch {
            while (true) {
                val remaining = ytSleepTimerTargetEndMs - System.currentTimeMillis()
                if (remaining <= 0L) {
                    YouTubeIFrameFallbackBridge.pause()
                    ytSleepTimerTargetEndMs = 0L
                    _ytSleepTimerState.value = YtSleepTimerState()
                    break
                }
                _ytSleepTimerState.value = YtSleepTimerState(remainingMs = remaining, endOfTrack = false)
                delay(500L)
            }
        }
    }

    fun updateStorageSettings(settings: EngineStorageSettings) {
        viewModelScope.launch {
            storagePrefs.updateSettings(settings)
            downloadAndCacheManager.updateMaxCacheSizeBytes(settings.maxPlaybackCacheBytes)
            PlaybackServiceBridge.dispatch(app) { engine ->
                engine.updateStorageSettings(settings)
            }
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

    fun checkForAppUpdates() {
        if (_releaseCheckState.value.isChecking) return
        viewModelScope.launch {
            _releaseCheckState.update {
                it.copy(isChecking = true, statusMessage = "Checking GitHub Releases…")
            }
            val result = GitHubReleaseChecker.checkLatestRelease()
            _releaseCheckState.value = result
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
