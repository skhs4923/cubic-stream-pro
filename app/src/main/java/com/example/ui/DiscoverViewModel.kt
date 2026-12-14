package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cubicmusic.innertube.InnertubeAlbumSummary
import com.cubicmusic.innertube.InnertubeArtistSummary
import com.cubicmusic.innertube.InnertubeHomeFeed
import com.cubicmusic.innertube.InnertubeMoodGenre
import com.cubicmusic.innertube.InnertubePlaylistSummary
import com.cubicmusic.innertube.InnertubeSearchResult
import com.cubicmusic.innertube.InnertubeTrack
import com.cubicmusic.innertube.SearchFilter
import com.cubicmusic.innertube.SearchSuggestion
import com.example.CubicMusicApplication
import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.data.db.entities.SearchHistoryEntity
import com.example.playback.PlaybackServiceBridge
import com.example.playback.YouTubeIFrameFallbackBridge
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

enum class DiscoverPaneMode {
    DISCOVER,
    HISTORY,
}

enum class OnlineCollectionType(val label: String) {
    ARTIST("Artist"),
    ALBUM("Album"),
    PLAYLIST("Playlist"),
}

data class OnlineCollectionUiState(
    val type: OnlineCollectionType,
    val browseId: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String? = null,
    val isLoading: Boolean = true,
    val tracks: List<InnertubeTrack> = emptyList(),
    val albums: List<InnertubeAlbumSummary> = emptyList(),
    val errorMessage: String? = null,
)

data class DiscoverUiState(
    val paneMode: DiscoverPaneMode = DiscoverPaneMode.DISCOVER,
    val query: String = "",
    val selectedFilter: SearchFilter = SearchFilter.ALL,
    val isLoadingFeed: Boolean = false,
    val isSearching: Boolean = false,
    val resolvingMediaId: String? = null,
    val homeFeed: InnertubeHomeFeed = InnertubeHomeFeed(),
    val selectedMoodTitle: String? = null,
    val moodTracks: List<InnertubeTrack> = emptyList(),
    val suggestions: List<SearchSuggestion> = emptyList(),
    val searchResult: InnertubeSearchResult? = null,
    val browsingCollection: OnlineCollectionUiState? = null,
    val collectionStack: List<OnlineCollectionUiState> = emptyList(),
    val followedArtistIds: Set<String> = emptySet(),
    val activeClientLabel: String = "WEB_REMIX",
    val statusMessage: String? = null,
)

class DiscoverViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as CubicMusicApplication
    private val innertubeRepo = app.innertubeRepository
    private val followPrefs = application.getSharedPreferences("cubic_followed_artists", android.content.Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        DiscoverUiState(
            followedArtistIds = followPrefs.getStringSet("followed_ids", emptySet()).orEmpty().toSet(),
            activeClientLabel = innertubeRepo.lastWorkingClientName,
        ),
    )
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    val searchHistory: StateFlow<List<SearchHistoryEntity>> = innertubeRepo.searchHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private var browseJob: Job? = null
    private var playJob: Job? = null

    init {
        loadHomeFeed(forceRefreshQuickPicks = false)
    }

    fun setPaneMode(mode: DiscoverPaneMode) {
        _uiState.update { it.copy(paneMode = mode) }
    }

    fun loadHomeFeed(forceRefreshQuickPicks: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingFeed = true) }
            val feed = innertubeRepo.getHomeFeed(forceRefreshQuickPicks = forceRefreshQuickPicks)
            _uiState.update {
                it.copy(
                    isLoadingFeed = false,
                    homeFeed = feed,
                    activeClientLabel = innertubeRepo.lastWorkingClientName,
                )
            }
        }
    }

    fun updateQuery(newQuery: String) {
        _uiState.update {
            it.copy(
                query = newQuery,
                // Clear stale search results immediately while editing so live suggestions display cleanly
                searchResult = if (newQuery != it.searchResult?.query) null else it.searchResult,
                selectedMoodTitle = null,
                moodTracks = emptyList(),
            )
        }
        suggestionJob?.cancel()
        if (newQuery.isBlank()) {
            _uiState.update { it.copy(suggestions = emptyList(), searchResult = null) }
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(220L)
            val suggestions = innertubeRepo.getSearchSuggestions(newQuery)
            if (_uiState.value.query == newQuery) {
                _uiState.update { it.copy(suggestions = suggestions) }
            }
        }
    }

    fun selectFilter(filter: SearchFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
        val q = _uiState.value.query
        if (q.isNotBlank()) {
            executeSearch(q, filter)
        }
    }

    fun executeSearch(
        queryOverride: String? = null,
        filterOverride: SearchFilter? = null,
    ) {
        val q = (queryOverride ?: _uiState.value.query).trim()
        val filter = filterOverride ?: _uiState.value.selectedFilter
        if (q.isEmpty()) return
        suggestionJob?.cancel()
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    query = q,
                    selectedFilter = filter,
                    paneMode = DiscoverPaneMode.DISCOVER,
                    isSearching = true,
                    suggestions = emptyList(),
                    selectedMoodTitle = null,
                    moodTracks = emptyList(),
                    browsingCollection = null,
                    collectionStack = emptyList(),
                )
            }
            val result = innertubeRepo.search(q, filter)
            _uiState.update {
                it.copy(
                    isSearching = false,
                    searchResult = result,
                    activeClientLabel = innertubeRepo.lastWorkingClientName,
                )
            }
        }
    }

    fun openMood(mood: InnertubeMoodGenre) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSearching = true,
                    selectedMoodTitle = mood.title,
                    searchResult = null,
                    browsingCollection = null,
                    collectionStack = emptyList(),
                )
            }
            val tracks = innertubeRepo.getMoodTracks(mood)
            _uiState.update {
                it.copy(
                    isSearching = false,
                    moodTracks = tracks,
                    statusMessage = if (tracks.isEmpty()) "No tracks returned for ${mood.title}" else null,
                )
            }
        }
    }

    fun clearMoodSelection() {
        _uiState.update { it.copy(selectedMoodTitle = null, moodTracks = emptyList()) }
    }

    fun openOnlineArtist(artist: InnertubeArtistSummary) {
        browseJob?.cancel()
        _uiState.update { state ->
            val pushedStack = state.browsingCollection
                ?.takeIf { it.browseId != artist.browseId }
                ?.let { state.collectionStack + it }
                ?: state.collectionStack
            state.copy(
                collectionStack = pushedStack,
                browsingCollection = OnlineCollectionUiState(
                    type = OnlineCollectionType.ARTIST,
                    browseId = artist.browseId,
                    title = artist.name,
                    subtitle = artist.subscribers ?: "Artist",
                    artworkUrl = artist.thumbnailUrl,
                    isLoading = true,
                ),
            )
        }
        browseJob = viewModelScope.launch {
            val page = innertubeRepo.browseArtist(artist.browseId)
            _uiState.update { state ->
                val cur = state.browsingCollection ?: return@update state
                if (page == null) {
                    state.copy(
                        browsingCollection = cur.copy(
                            isLoading = false,
                            errorMessage = "Could not load artist catalog.",
                        ),
                    )
                } else {
                    state.copy(
                        browsingCollection = cur.copy(
                            title = page.name.ifBlank { cur.title },
                            subtitle = listOfNotNull(
                                page.subscriberCountText ?: artist.subscribers,
                                "${page.topSongs.size} songs",
                            ).joinToString(" • "),
                            artworkUrl = page.thumbnailUrl ?: cur.artworkUrl,
                            isLoading = false,
                            tracks = page.topSongs,
                            albums = page.albums,
                            errorMessage = null,
                        ),
                    )
                }
            }
        }
    }

    fun openOnlineAlbum(album: InnertubeAlbumSummary) {
        browseJob?.cancel()
        _uiState.update { state ->
            val pushedStack = state.browsingCollection
                ?.takeIf { it.browseId != album.browseId }
                ?.let { state.collectionStack + it }
                ?: state.collectionStack
            state.copy(
                collectionStack = pushedStack,
                browsingCollection = OnlineCollectionUiState(
                    type = OnlineCollectionType.ALBUM,
                    browseId = album.browseId,
                    title = album.title,
                    subtitle = listOfNotNull(album.artist, album.year).joinToString(" • "),
                    artworkUrl = album.thumbnailUrl,
                    isLoading = true,
                ),
            )
        }
        browseJob = viewModelScope.launch {
            val page = innertubeRepo.browseAlbum(album.browseId)
            _uiState.update { state ->
                val cur = state.browsingCollection ?: return@update state
                if (page == null) {
                    state.copy(
                        browsingCollection = cur.copy(
                            isLoading = false,
                            errorMessage = "Could not load album tracks.",
                        ),
                    )
                } else {
                    state.copy(
                        browsingCollection = cur.copy(
                            title = page.title.ifBlank { cur.title },
                            subtitle = listOfNotNull(
                                page.artist.ifBlank { album.artist },
                                page.year ?: album.year,
                                "${page.tracks.size} tracks",
                            ).joinToString(" • "),
                            artworkUrl = page.thumbnailUrl ?: cur.artworkUrl,
                            isLoading = false,
                            tracks = page.tracks,
                            errorMessage = null,
                        ),
                    )
                }
            }
        }
    }

    fun openOnlinePlaylist(playlist: InnertubePlaylistSummary) {
        browseJob?.cancel()
        _uiState.update { state ->
            val pushedStack = state.browsingCollection
                ?.takeIf { it.browseId != playlist.browseId }
                ?.let { state.collectionStack + it }
                ?: state.collectionStack
            state.copy(
                collectionStack = pushedStack,
                browsingCollection = OnlineCollectionUiState(
                    type = OnlineCollectionType.PLAYLIST,
                    browseId = playlist.browseId,
                    title = playlist.title,
                    subtitle = listOfNotNull(playlist.author, playlist.trackCountText).joinToString(" • "),
                    artworkUrl = playlist.thumbnailUrl,
                    isLoading = true,
                ),
            )
        }
        browseJob = viewModelScope.launch {
            val page = innertubeRepo.browsePlaylist(playlist.browseId)
            _uiState.update { state ->
                val cur = state.browsingCollection ?: return@update state
                if (page == null) {
                    state.copy(
                        browsingCollection = cur.copy(
                            isLoading = false,
                            errorMessage = "Could not load playlist tracks.",
                        ),
                    )
                } else {
                    state.copy(
                        browsingCollection = cur.copy(
                            title = page.title.ifBlank { cur.title },
                            subtitle = "${page.author} • ${page.tracks.size} tracks",
                            artworkUrl = page.thumbnailUrl ?: cur.artworkUrl,
                            isLoading = false,
                            tracks = page.tracks,
                            errorMessage = null,
                        ),
                    )
                }
            }
        }
    }

    fun closeOnlineCollection() {
        browseJob?.cancel()
        _uiState.update { state ->
            if (state.collectionStack.isNotEmpty()) {
                state.copy(
                    browsingCollection = state.collectionStack.last(),
                    collectionStack = state.collectionStack.dropLast(1),
                )
            } else {
                state.copy(browsingCollection = null)
            }
        }
    }

    fun toggleFollowArtist(artistId: String) {
        if (artistId.isBlank()) return
        _uiState.update { state ->
            val next = if (artistId in state.followedArtistIds) {
                state.followedArtistIds - artistId
            } else {
                state.followedArtistIds + artistId
            }
            followPrefs.edit().putStringSet("followed_ids", next).apply()
            state.copy(followedArtistIds = next)
        }
    }

    fun playOnlineTrack(
        track: InnertubeTrack,
        source: TrackSource = TrackSource.SEARCH,
    ) {
        playOnlineTrackList(listOf(track), startIndex = 0, source = source)
    }

    /**
     * Resolves and plays [tracks] starting at [startIndex], queuing the surrounding tracks
     * so Next / Previous / Auto-Advance / Queue Screen all work seamlessly.
     */
    fun playOnlineTrackList(
        tracks: List<InnertubeTrack>,
        startIndex: Int,
        source: TrackSource = TrackSource.SEARCH,
    ) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val target = tracks[safeIndex]

        playJob?.cancel()
        playJob = viewModelScope.launch {
            _uiState.update { it.copy(resolvingMediaId = target.mediaId) }

            // Offline-first check: if verified local download exists in Room, play directly with ZERO network call!
            val localOfflineUri = app.downloadAndCacheManager.resolveVerifiedDownloadUri(target.mediaId)
            val result = if (localOfflineUri != null) {
                val dbSong = app.database.songDao().getSongById(target.mediaId)
                Result.success(
                    AudioTrack(
                        mediaId = target.mediaId,
                        uri = localOfflineUri,
                        title = target.title,
                        artist = target.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                        album = target.album ?: "YouTube Music",
                        durationMs = target.durationMs,
                        artworkUri = dbSong?.customArtworkPath ?: target.thumbnailUrl,
                        source = source,
                        resolvedClientName = "LOCAL_DOWNLOAD",
                    ),
                )
            } else {
                innertubeRepo.resolvePlayableAudioTrack(target, source)
            }

            result.fold(
                onSuccess = { playable ->
                    val isYtIFrame = YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(playable.uri)
                    val queueAudioTracks = tracks.mapIndexed { idx, t ->
                        if (idx == safeIndex) {
                            playable
                        } else {
                            val fallbackUri = if (isYtIFrame) {
                                "${YouTubeIFrameFallbackBridge.SCHEME_PREFIX}${t.mediaId}"
                            } else {
                                "https://music.youtube.com/watch?v=${t.mediaId}"
                            }
                            AudioTrack(
                                mediaId = t.mediaId,
                                uri = t.directStreamUrl ?: fallbackUri,
                                title = t.title,
                                artist = t.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                                album = t.album ?: "YouTube Music",
                                durationMs = t.durationMs,
                                artworkUri = t.thumbnailUrl,
                                source = source,
                            )
                        }
                    }

                    if (isYtIFrame) {
                        val videoId = YouTubeIFrameFallbackBridge.extractVideoId(playable.uri)
                        PlaybackServiceBridge.dispatch(app) { engine -> engine.stopAndClearQueue() }
                        YouTubeIFrameFallbackBridge.playQueue(queueAudioTracks, safeIndex, videoId)
                    } else {
                        YouTubeIFrameFallbackBridge.stopAndDeactivate()
                        PlaybackServiceBridge.dispatch(app) { engine ->
                            engine.playTracks(queueAudioTracks, safeIndex)
                        }
                    }
                    _uiState.update {
                        it.copy(
                            resolvingMediaId = null,
                            activeClientLabel = innertubeRepo.lastWorkingClientName,
                            statusMessage = null,
                        )
                    }
                },
                onFailure = { err ->
                    Timber.e(err, "Playback resolution failed for %s (%s): %s", target.mediaId, target.title, err.message)
                    _uiState.update {
                        it.copy(
                            resolvingMediaId = null,
                            statusMessage = err.message ?: "Unable to stream audio track",
                        )
                    }
                },
            )
        }
    }

    fun playOnlineNext(track: InnertubeTrack) {
        viewModelScope.launch {
            _uiState.update { it.copy(resolvingMediaId = track.mediaId) }
            val result = innertubeRepo.resolvePlayableAudioTrack(track, TrackSource.SEARCH)
            result.fold(
                onSuccess = { playable ->
                    when {
                        YouTubeIFrameFallbackBridge.state.value.isActive -> {
                            YouTubeIFrameFallbackBridge.playNext(playable)
                        }
                        PlaybackServiceBridge.playbackState.value.queue.isNotEmpty() -> {
                            PlaybackServiceBridge.dispatch(app) { engine ->
                                engine.playNext(playable)
                            }
                        }
                        YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(playable.uri) -> {
                            YouTubeIFrameFallbackBridge.playQueue(
                                tracks = listOf(playable),
                                startIndex = 0,
                                resolvedVideoId = YouTubeIFrameFallbackBridge.extractVideoId(playable.uri),
                            )
                        }
                        else -> {
                            PlaybackServiceBridge.dispatch(app) { engine ->
                                engine.playSingleTrack(playable)
                            }
                        }
                    }
                    _uiState.update {
                        it.copy(
                            resolvingMediaId = null,
                            statusMessage = "Queued next: ${playable.title}",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            resolvingMediaId = null,
                            statusMessage = err.message ?: "Stream unavailable",
                        )
                    }
                },
            )
        }
    }

    fun startSongRadio(seedTrack: InnertubeTrack) {
        playJob?.cancel()
        playJob = viewModelScope.launch {
            _uiState.update { it.copy(resolvingMediaId = seedTrack.mediaId) }
            val related = innertubeRepo.getRelatedTracks(seedTrack.mediaId).take(12)
            val radioList = listOf(seedTrack) + related
            val seedResolved = innertubeRepo.resolvePlayableAudioTrack(seedTrack, TrackSource.QUICK_PICKS).getOrNull()
            if (seedResolved == null) {
                _uiState.update {
                    it.copy(resolvingMediaId = null, statusMessage = "Could not start radio for ${seedTrack.title}")
                }
                return@launch
            }

            if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(seedResolved.uri)) {
                val radioAudio = radioList.mapIndexed { idx, t ->
                    if (idx == 0) {
                        seedResolved
                    } else {
                        AudioTrack(
                            mediaId = t.mediaId,
                            uri = "${YouTubeIFrameFallbackBridge.SCHEME_PREFIX}${t.mediaId}",
                            title = t.title,
                            artist = t.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                            album = t.album ?: "YouTube Music Radio",
                            durationMs = t.durationMs,
                            artworkUri = t.thumbnailUrl,
                            source = TrackSource.QUICK_PICKS,
                        )
                    }
                }
                PlaybackServiceBridge.dispatch(app) { engine -> engine.stopAndClearQueue() }
                YouTubeIFrameFallbackBridge.playQueue(
                    tracks = radioAudio,
                    startIndex = 0,
                    resolvedVideoId = YouTubeIFrameFallbackBridge.extractVideoId(seedResolved.uri),
                )
                _uiState.update {
                    it.copy(
                        resolvingMediaId = null,
                        statusMessage = "Radio started (+${related.size} related tracks)",
                    )
                }
            } else {
                YouTubeIFrameFallbackBridge.stopAndDeactivate()
                PlaybackServiceBridge.dispatch(app) { engine ->
                    engine.playSingleTrack(seedResolved)
                }
                var added = 0
                for (rel in related.take(6)) {
                    val resolved = innertubeRepo.resolvePlayableAudioTrack(rel, TrackSource.QUICK_PICKS).getOrNull()
                    if (resolved != null && !YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(resolved.uri)) {
                        PlaybackServiceBridge.dispatch(app) { engine -> engine.addToQueue(resolved) }
                        added++
                    }
                }
                _uiState.update {
                    it.copy(
                        resolvingMediaId = null,
                        statusMessage = "Radio started (+$added related tracks)",
                    )
                }
            }
        }
    }

    fun deleteHistoryItem(query: String) {
        viewModelScope.launch {
            innertubeRepo.deleteSearchHistoryItem(query)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            innertubeRepo.clearAllSearchHistory()
            _uiState.update { it.copy(statusMessage = "Search history cleared") }
        }
    }

    fun downloadOnlineTrack(track: InnertubeTrack) {
        app.downloadAndCacheManager.enqueueDownload(track)
        _uiState.update {
            it.copy(statusMessage = "Downloading offline: ${track.title}")
        }
    }

    fun downloadOnlineCollection(collection: OnlineCollectionUiState) {
        if (collection.tracks.isEmpty()) return
        app.downloadAndCacheManager.enqueuePlaylistDownload(
            tracks = collection.tracks,
            playlistName = collection.title,
            playlistBrowseId = collection.browseId,
            playlistArtworkUrl = collection.artworkUrl,
        )
        _uiState.update {
            it.copy(statusMessage = "Queued ${collection.tracks.size} tracks for offline download")
        }
    }

    fun removeDownload(mediaId: String) {
        viewModelScope.launch {
            app.downloadAndCacheManager.deleteDownload(mediaId)
            _uiState.update { it.copy(statusMessage = "Removed offline download") }
        }
    }

    fun cancelDownloads(mediaIds: Collection<String>) {
        app.downloadAndCacheManager.cancelDownloadsForMediaIds(mediaIds)
        _uiState.update { it.copy(statusMessage = "Cancelled download") }
    }

    fun removeAllDownloads(mediaIds: Collection<String>) {
        viewModelScope.launch {
            app.downloadAndCacheManager.removeDownloadsForMediaIds(mediaIds)
            _uiState.update { it.copy(statusMessage = "Removed playlist offline downloads") }
        }
    }

    fun pauseDownloads() {
        app.downloadAndCacheManager.pauseAllDownloads()
    }

    fun resumeDownloads() {
        app.downloadAndCacheManager.resumeAllDownloads()
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}
