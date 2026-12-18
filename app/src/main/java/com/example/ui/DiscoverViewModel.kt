package com.example.ui

import android.app.Application
import android.content.Context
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
    val collectionStack: List<OnlineCollectionUiState> = emptyList(),
    val browsingCollection: OnlineCollectionUiState? = null,
    val followedArtistIds: Set<String> = emptySet(),
    val preferredLanguages: List<String> = emptyList(),
    val showLanguageOnboarding: Boolean = false,
    val activeClientLabel: String = "WEB_REMIX",
    val statusMessage: String? = null,
)

class DiscoverViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as CubicMusicApplication
    private val innertubeRepo = app.innertubeRepository
    private val cloudSync = app.cloudSyncRepository
    private val discoverPrefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        DiscoverUiState(
            activeClientLabel = innertubeRepo.lastWorkingClientName,
            followedArtistIds = loadPersistedFollowedArtistIds(),
            preferredLanguages = loadPersistedPreferredLanguages(),
            showLanguageOnboarding = !discoverPrefs.getBoolean(KEY_HAS_SELECTED_LANGUAGES, false),
        ),
    )
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    val searchHistory: StateFlow<List<SearchHistoryEntity>> = innertubeRepo.searchHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    private fun loadPersistedFollowedArtistIds(): Set<String> {
        return discoverPrefs.getStringSet(KEY_FOLLOWED_ARTIST_IDS, emptySet())
            ?.toSet()
            ?: emptySet()
    }

    private fun loadPersistedPreferredLanguages(): List<String> {
        return discoverPrefs.getStringSet(KEY_PREFERRED_LANGUAGES, emptySet())
            ?.filter { it.isNotBlank() }
            ?.sorted()
            ?: emptyList()
    }

    fun savePreferredLanguages(languages: List<String>) {
        val cleaned = languages.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        discoverPrefs.edit()
            .putBoolean(KEY_HAS_SELECTED_LANGUAGES, true)
            .putStringSet(KEY_PREFERRED_LANGUAGES, cleaned.toHashSet())
            .apply()
        _uiState.update {
            it.copy(
                preferredLanguages = cleaned,
                showLanguageOnboarding = false,
                statusMessage = if (cleaned.isNotEmpty()) {
                    "Personalizing Home for ${cleaned.joinToString(", ")}"
                } else {
                    null
                },
            )
        }
        if (cleaned.isNotEmpty()) {
            loadHomeFeed(forceRefreshQuickPicks = false)
        }
    }

    fun skipLanguageOnboarding() {
        discoverPrefs.edit()
            .putBoolean(KEY_HAS_SELECTED_LANGUAGES, true)
            .apply()
        _uiState.update { it.copy(showLanguageOnboarding = false) }
    }

    fun toggleFollowArtist(artistId: String, artistName: String? = null) {
        val cleanId = artistId.trim()
        if (cleanId.isEmpty()) return
        val current = _uiState.value.followedArtistIds
        val nowFollowed = cleanId !in current
        val updated = if (nowFollowed) current + cleanId else current - cleanId
        discoverPrefs.edit().putStringSet(KEY_FOLLOWED_ARTIST_IDS, updated.toHashSet()).apply()
        val label = artistName?.takeIf { it.isNotBlank() } ?: "artist"
        _uiState.update {
            it.copy(
                followedArtistIds = updated,
                statusMessage = if (nowFollowed) "Following $label" else "Unfollowed $label",
            )
        }
        cloudSync.pushUserProfileAndSettings()
    }

    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private var browseJob: Job? = null
    private var playJob: Job? = null
    private var prefetchJob: Job? = null

    init {
        loadHomeFeed(forceRefreshQuickPicks = false)
        viewModelScope.launch {
            cloudSync.remoteFollowedArtists.collect { remoteFollowed ->
                if (remoteFollowed != null) {
                    _uiState.update { it.copy(followedArtistIds = remoteFollowed) }
                }
            }
        }
    }

    fun setPaneMode(mode: DiscoverPaneMode) {
        _uiState.update { it.copy(paneMode = mode) }
    }

    fun loadHomeFeed(forceRefreshQuickPicks: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingFeed = true) }
            val feed = innertubeRepo.getHomeFeed(forceRefreshQuickPicks = forceRefreshQuickPicks)
            val languages = _uiState.value.preferredLanguages
            val tasteTracks = fetchTasteRecommendedTracks(shuffleSeeds = forceRefreshQuickPicks)
            val langTracks = if (languages.isNotEmpty()) {
                fetchLanguageRecommendedTracks(languages)
            } else {
                emptyList()
            }

            val customSections = mutableListOf<com.cubicmusic.innertube.InnertubeHomeSection>()
            if (tasteTracks.isNotEmpty()) {
                customSections += com.cubicmusic.innertube.InnertubeHomeSection(
                    title = "Based on your taste",
                    tracks = tasteTracks,
                )
            }
            if (langTracks.isNotEmpty()) {
                customSections += com.cubicmusic.innertube.InnertubeHomeSection(
                    title = "Picked for you • ${languages.joinToString(", ")}",
                    tracks = langTracks,
                )
            }

            val mergedFeed = if (customSections.isNotEmpty()) {
                val remainingSections = feed.sections.filterNot {
                    it.title == "Based on your taste" || it.title.startsWith("Picked for you •")
                }
                val combinedPicks = (tasteTracks + langTracks + feed.quickPicks).distinctBy { it.mediaId }
                feed.copy(
                    quickPicks = combinedPicks,
                    sections = customSections + remainingSections,
                )
            } else {
                feed
            }
            _uiState.update {
                it.copy(
                    isLoadingFeed = false,
                    homeFeed = mergedFeed,
                    activeClientLabel = innertubeRepo.lastWorkingClientName,
                )
            }
            prefetchTopTracks(mergedFeed.quickPicks, TrackSource.QUICK_PICKS)
        }
    }

    private suspend fun fetchTasteRecommendedTracks(shuffleSeeds: Boolean): List<InnertubeTrack> {
        val excluded = runCatching {
            app.trackPreferencesRepository.excludedTasteProfileIdsFlow.first()
        }.getOrDefault(emptySet())
        val mostPlayed = runCatching {
            app.database.songDao().observeMostPlayedSongs(limit = 15).first()
        }.getOrDefault(emptyList())
        val favorites = runCatching {
            app.database.songDao().observeFavoriteSongs().first()
        }.getOrDefault(emptyList())
        val recent = runCatching {
            app.database.historyAndStatsDao().observeRecentHistory(limit = 25).first()
        }.getOrDefault(emptyList())

        val candidateSeedIds = buildList {
            mostPlayed.forEach { add(it.mediaId) }
            favorites.forEach { add(it.mediaId) }
            recent.forEach { add(it.mediaId) }
        }.distinct()
            .filterNot { id ->
                id in excluded || id.startsWith("local_") || id.startsWith("saf_") || id.startsWith("audius_")
            }

        val candidateArtists = buildList {
            mostPlayed.filterNot { it.mediaId in excluded }.forEach { add(it.artist) }
            favorites.filterNot { it.mediaId in excluded }.forEach { add(it.artist) }
            recent.filterNot { it.mediaId in excluded }.forEach { add(it.artistName) }
        }.map { it.substringBefore(',').substringBefore('&').trim() }
            .filter { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
            .distinct()

        if (candidateSeedIds.isEmpty() && candidateArtists.isEmpty()) return emptyList()

        val chosenSeeds = (if (shuffleSeeds) candidateSeedIds.shuffled() else candidateSeedIds).take(2)
        val chosenArtists = (if (shuffleSeeds) candidateArtists.shuffled() else candidateArtists).take(2)

        val lists = coroutineScope {
            val relatedDeferred = chosenSeeds.map { seedId ->
                kotlinx.coroutines.async {
                    runCatching { innertubeRepo.getRelatedTracks(seedId).take(10) }
                        .getOrDefault(emptyList())
                }
            }
            val artistDeferred = chosenArtists.map { artist ->
                kotlinx.coroutines.async {
                    runCatching { innertubeRepo.search("$artist songs", SearchFilter.SONGS).tracks.take(8) }
                        .getOrDefault(emptyList())
                }
            }
            (relatedDeferred + artistDeferred).map { it.await() }
        }

        val merged = mutableListOf<InnertubeTrack>()
        val seen = HashSet<String>(excluded)
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in lists) {
                val t = list.getOrNull(i) ?: continue
                if (seen.add(t.mediaId)) {
                    merged += t
                }
            }
        }
        return (if (shuffleSeeds) merged.shuffled() else merged).take(18)
    }

    private suspend fun fetchLanguageRecommendedTracks(languages: List<String>): List<InnertubeTrack> {
        val lists = languages.take(3).map { lang ->
            runCatching {
                innertubeRepo.search("Top $lang Hits", SearchFilter.SONGS).tracks.take(10)
            }.getOrDefault(emptyList())
        }
        val merged = mutableListOf<InnertubeTrack>()
        val seen = HashSet<String>()
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in lists) {
                val t = list.getOrNull(i) ?: continue
                if (seen.add(t.mediaId)) {
                    merged += t
                }
            }
        }
        return merged.take(18)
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
                    collectionStack = emptyList(),
                    browsingCollection = null,
                )
            }
            val result = innertubeRepo.search(q, filter)
            cloudSync.pushSearchQuery(q, filter.name.lowercase())
            _uiState.update {
                it.copy(
                    isSearching = false,
                    searchResult = result,
                    activeClientLabel = innertubeRepo.lastWorkingClientName,
                )
            }
            prefetchTopTracks(result.tracks, TrackSource.SEARCH)
        }
    }

    private fun prefetchTopTracks(
        tracks: List<InnertubeTrack>,
        source: TrackSource,
        limit: Int = 5,
    ) {
        if (tracks.isEmpty()) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            val storage = app.offlineAndCachePreferences.settingsFlow.first()
            if (storage.offlineModeEnabled || storage.dataSaverEnabled) return@launch
            val gate = Semaphore(2)
            coroutineScope {
                for (track in tracks.take(limit)) {
                    launch {
                        gate.withPermit {
                            val playable = runCatching {
                                innertubeRepo.resolvePlayableAudioTrack(
                                    track = track,
                                    source = source,
                                    timeoutMs = 5_000L,
                                ).getOrNull()
                            }.getOrNull() ?: return@withPermit
                            runCatching {
                                app.downloadAndCacheManager.preloadTrackPrefix(playable)
                            }
                        }
                    }
                }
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
                    collectionStack = emptyList(),
                    browsingCollection = null,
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
            prefetchTopTracks(tracks, TrackSource.QUICK_PICKS)
        }
    }

    fun clearMoodSelection() {
        _uiState.update { it.copy(selectedMoodTitle = null, moodTracks = emptyList()) }
    }

    private fun pushCollection(entry: OnlineCollectionUiState) {
        _uiState.update { state ->
            val top = state.collectionStack.lastOrNull()
            val nextStack = if (top != null && top.type == entry.type && top.browseId == entry.browseId) {
                state.collectionStack.dropLast(1) + entry
            } else {
                state.collectionStack + entry
            }
            state.copy(
                collectionStack = nextStack,
                browsingCollection = nextStack.lastOrNull(),
            )
        }
    }

    private fun updateCollectionById(
        type: OnlineCollectionType,
        browseId: String,
        transform: (OnlineCollectionUiState) -> OnlineCollectionUiState,
    ) {
        _uiState.update { state ->
            val idx = state.collectionStack.indexOfLast { it.type == type && it.browseId == browseId }
            if (idx < 0) return@update state
            val updatedItem = transform(state.collectionStack[idx])
            val updatedStack = state.collectionStack.toMutableList().apply { this[idx] = updatedItem }
            state.copy(
                collectionStack = updatedStack,
                browsingCollection = updatedStack.lastOrNull(),
            )
        }
    }

    fun openOnlineArtist(artist: InnertubeArtistSummary) {
        browseJob?.cancel()
        pushCollection(
            OnlineCollectionUiState(
                type = OnlineCollectionType.ARTIST,
                browseId = artist.browseId,
                title = artist.name,
                subtitle = artist.subscribers ?: "Artist",
                artworkUrl = artist.thumbnailUrl,
                isLoading = true,
            ),
        )
        browseJob = viewModelScope.launch {
            val page = innertubeRepo.browseArtist(artist.browseId)
            updateCollectionById(OnlineCollectionType.ARTIST, artist.browseId) { cur ->
                if (page == null) {
                    cur.copy(
                        isLoading = false,
                        errorMessage = "Could not load artist catalog.",
                    )
                } else {
                    cur.copy(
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
                    )
                }
            }
            if (page != null) {
                prefetchTopTracks(page.topSongs, TrackSource.SEARCH)
            }
        }
    }

    fun openOnlineAlbum(album: InnertubeAlbumSummary) {
        browseJob?.cancel()
        pushCollection(
            OnlineCollectionUiState(
                type = OnlineCollectionType.ALBUM,
                browseId = album.browseId,
                title = album.title,
                subtitle = listOfNotNull(album.artist, album.year).joinToString(" • "),
                artworkUrl = album.thumbnailUrl,
                isLoading = true,
            ),
        )
        browseJob = viewModelScope.launch {
            val page = innertubeRepo.browseAlbum(album.browseId)
            updateCollectionById(OnlineCollectionType.ALBUM, album.browseId) { cur ->
                if (page == null) {
                    cur.copy(
                        isLoading = false,
                        errorMessage = "Could not load album tracks.",
                    )
                } else {
                    cur.copy(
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
                    )
                }
            }
            if (page != null) {
                prefetchTopTracks(page.tracks, TrackSource.ALBUM)
            }
        }
    }

    fun openOnlinePlaylist(playlist: InnertubePlaylistSummary) {
        browseJob?.cancel()
        pushCollection(
            OnlineCollectionUiState(
                type = OnlineCollectionType.PLAYLIST,
                browseId = playlist.browseId,
                title = playlist.title,
                subtitle = listOfNotNull(playlist.author, playlist.trackCountText).joinToString(" • "),
                artworkUrl = playlist.thumbnailUrl,
                isLoading = true,
            ),
        )
        browseJob = viewModelScope.launch {
            val page = innertubeRepo.browsePlaylist(playlist.browseId)
            updateCollectionById(OnlineCollectionType.PLAYLIST, playlist.browseId) { cur ->
                if (page == null) {
                    cur.copy(
                        isLoading = false,
                        errorMessage = "Could not load playlist tracks.",
                    )
                } else {
                    cur.copy(
                        title = page.title.ifBlank { cur.title },
                        subtitle = "${page.author} • ${page.tracks.size} tracks",
                        artworkUrl = page.thumbnailUrl ?: cur.artworkUrl,
                        isLoading = false,
                        tracks = page.tracks,
                        errorMessage = null,
                    )
                }
            }
            if (page != null) {
                prefetchTopTracks(page.tracks, TrackSource.PLAYLIST)
            }
        }
    }

    fun closeOnlineCollection() {
        browseJob?.cancel()
        _uiState.update { state ->
            val popped = if (state.collectionStack.isNotEmpty()) {
                state.collectionStack.dropLast(1)
            } else {
                emptyList()
            }
            state.copy(
                collectionStack = popped,
                browsingCollection = popped.lastOrNull(),
            )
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
                    val useIFrameQueue = YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(playable.uri)
                    val queueAudioTracks = tracks.mapIndexed { idx, t ->
                        if (idx == safeIndex) {
                            playable
                        } else {
                            // Never pre-populate ytiframe:// URIs into ExoPlayer queues; let the service resolve on demand
                            val unresolvedUri = if (useIFrameQueue) {
                                t.directStreamUrl ?: "${YouTubeIFrameFallbackBridge.SCHEME_PREFIX}${t.mediaId}"
                            } else {
                                t.directStreamUrl ?: "https://music.youtube.com/watch?v=${t.mediaId}"
                            }
                            AudioTrack(
                                mediaId = t.mediaId,
                                uri = unresolvedUri,
                                title = t.title,
                                artist = t.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                                album = t.album ?: "YouTube Music",
                                durationMs = t.durationMs,
                                artworkUri = t.thumbnailUrl,
                                source = source,
                            )
                        }
                    }

                    if (useIFrameQueue) {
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
            cloudSync.deleteRemoteSearchQuery(query)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            innertubeRepo.clearAllSearchHistory()
            cloudSync.clearRemoteSearchHistory()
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

    companion object {
        private const val PREFS_NAME = "cubic_discover_prefs"
        private const val KEY_FOLLOWED_ARTIST_IDS = "followed_artist_ids"
        private const val KEY_HAS_SELECTED_LANGUAGES = "has_selected_languages"
        private const val KEY_PREFERRED_LANGUAGES = "preferred_languages"
    }
}
