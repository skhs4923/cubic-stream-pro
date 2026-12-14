package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cubicmusic.innertube.InnertubeAlbumSummary
import com.cubicmusic.innertube.InnertubeArtistSummary
import com.cubicmusic.innertube.InnertubeMoodGenre
import com.cubicmusic.innertube.InnertubePlaylistSummary
import com.cubicmusic.innertube.InnertubeTrack
import com.cubicmusic.innertube.SearchFilter
import com.example.R
import com.example.data.TrackSource
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.SearchHistoryEntity
import com.example.playback.ActiveDownloadState
import com.example.ui.DiscoverPaneMode
import com.example.ui.DiscoverUiState
import com.example.ui.OnlineCollectionUiState
import com.example.ui.components.TrackArtwork
import com.example.ui.components.resolveTrackDownloadState

private val BrowseCategoryPalette = listOf(
    Color(0xFFE13300),
    Color(0xFF1E3264),
    Color(0xFF8D67AB),
    Color(0xFF0D73EC),
    Color(0xFFE8115B),
    Color(0xFF148A08),
    Color(0xFFBC5900),
    Color(0xFF503750),
    Color(0xFF006450),
    Color(0xFFAF2896),
)

@Composable
fun DiscoverSearchScreen(
    uiState: DiscoverUiState,
    searchHistory: List<SearchHistoryEntity>,
    activeMediaId: String? = null,
    activeDownloads: Map<String, ActiveDownloadState> = emptyMap(),
    downloadEntries: Map<String, DownloadEntryEntity> = emptyMap(),
    isDownloadsPaused: Boolean = false,
    onPaneModeChange: (DiscoverPaneMode) -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String?) -> Unit,
    onFilterChange: (SearchFilter) -> Unit,
    onRefreshQuickPicks: () -> Unit,
    onSelectMood: (InnertubeMoodGenre) -> Unit,
    onClearMood: () -> Unit,
    onPlayTrack: (InnertubeTrack, TrackSource) -> Unit,
    onPlayTrackList: (List<InnertubeTrack>, Int, TrackSource) -> Unit = { list, idx, src ->
        list.getOrNull(idx)?.let { onPlayTrack(it, src) }
    },
    onPlayNext: (InnertubeTrack) -> Unit,
    onStartRadio: (InnertubeTrack) -> Unit,
    onDownloadTrack: (InnertubeTrack) -> Unit,
    onRemoveDownload: (String) -> Unit = {},
    onCancelDownload: (String) -> Unit = {},
    onDownloadCollection: (OnlineCollectionUiState) -> Unit = {},
    onPauseDownloads: () -> Unit = {},
    onResumeDownloads: () -> Unit = {},
    onCancelCollectionDownloads: (Collection<String>) -> Unit = {},
    onRemoveAllCollectionDownloads: (Collection<String>) -> Unit = {},
    onOpenArtist: (InnertubeArtistSummary) -> Unit = {},
    onOpenAlbum: (InnertubeAlbumSummary) -> Unit = {},
    onOpenPlaylist: (InnertubePlaylistSummary) -> Unit = {},
    onCloseCollection: () -> Unit = {},
    onToggleFollowArtist: (String) -> Unit = {},
    onDeleteHistoryItem: (String) -> Unit,
    onClearAllHistory: () -> Unit,
    onIdentifySong: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // Online Artist / Album / Playlist Detail Screen
    val collection = uiState.browsingCollection
    if (collection != null) {
        OnlineCollectionDetailView(
            collection = collection,
            activeMediaId = activeMediaId,
            resolvingMediaId = uiState.resolvingMediaId,
            relatedTracks = uiState.homeFeed.quickPicks,
            activeDownloads = activeDownloads,
            downloadEntries = downloadEntries,
            isDownloadsPaused = isDownloadsPaused,
            onBack = onCloseCollection,
            onPlayTrackList = { tracks, idx -> onPlayTrackList(tracks, idx, TrackSource.PLAYLIST) },
            onPlayNext = onPlayNext,
            onStartRadio = onStartRadio,
            onDownloadTrack = onDownloadTrack,
            onRemoveDownload = onRemoveDownload,
            onCancelDownload = onCancelDownload,
            onDownloadCollection = { onDownloadCollection(collection) },
            onPauseDownloads = onPauseDownloads,
            onResumeDownloads = onResumeDownloads,
            onCancelCollectionDownloads = onCancelCollectionDownloads,
            onRemoveAllCollectionDownloads = onRemoveAllCollectionDownloads,
            onOpenAlbum = onOpenAlbum,
            isFollowing = collection.browseId in uiState.followedArtistIds,
            onToggleFollow = { onToggleFollowArtist(collection.browseId) },
            modifier = modifier,
        )
        return
    }

    var searchModeActive by rememberSaveable { mutableStateOf(false) }
    val isInSearchMode = searchModeActive || uiState.query.isNotBlank() || uiState.searchResult != null
    val focusRequester = remember { FocusRequester() }

    BackHandler(enabled = isInSearchMode || uiState.selectedMoodTitle != null) {
        if (uiState.selectedMoodTitle != null) {
            onClearMood()
        } else {
            searchModeActive = false
            onQueryChange("")
            onPaneModeChange(DiscoverPaneMode.DISCOVER)
        }
    }

    LaunchedEffect(searchModeActive) {
        if (searchModeActive && uiState.searchResult == null) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    if (isInSearchMode) {
        // ACTIVE SEARCH MODE
        ActiveSearchView(
            uiState = uiState,
            searchHistory = searchHistory,
            activeMediaId = activeMediaId,
            activeDownloads = activeDownloads,
            downloadEntries = downloadEntries,
            focusRequester = focusRequester,
            followedArtists = uiState.followedArtistIds,
            onToggleFollowArtist = onToggleFollowArtist,
            onQueryChange = onQueryChange,
            onSubmitSearch = onSubmitSearch,
            onFilterChange = onFilterChange,
            onCancelSearch = {
                searchModeActive = false
                onQueryChange("")
                onPaneModeChange(DiscoverPaneMode.DISCOVER)
            },
            onPlayTrackList = onPlayTrackList,
            onPlayNext = onPlayNext,
            onStartRadio = onStartRadio,
            onDownloadTrack = onDownloadTrack,
            onRemoveDownload = onRemoveDownload,
            onCancelDownload = onCancelDownload,
            onOpenArtist = onOpenArtist,
            onOpenAlbum = onOpenAlbum,
            onOpenPlaylist = onOpenPlaylist,
            onDeleteHistoryItem = onDeleteHistoryItem,
            onClearAllHistory = onClearAllHistory,
            modifier = modifier,
        )
    } else if (uiState.selectedMoodTitle != null) {
        // MOOD / GENRE CATEGORY TRACKLIST
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .testTag("mood_tracks_screen"),
            contentPadding = PaddingValues(top = 12.dp, bottom = 128.dp),
        ) {
            item(key = "mood_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onClearMood) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White,
                            )
                        }
                        Text(
                            text = uiState.selectedMoodTitle,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                    }
                    if (uiState.moodTracks.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable { onPlayTrackList(uiState.moodTracks, 0, TrackSource.QUICK_PICKS) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.action_play_all),
                                tint = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                }
            }

            if (uiState.isSearching) {
                item(key = "mood_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
            } else if (uiState.moodTracks.isEmpty()) {
                item(key = "mood_empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "No tracks found for ${uiState.selectedMoodTitle}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                        Text(
                            text = "Check your connection or try another category.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = onClearMood) {
                            Text("Back to Browse")
                        }
                    }
                }
            } else {
                itemsIndexed(uiState.moodTracks, key = { idx, t -> "mood_${idx}_${t.mediaId}" }) { idx, track ->
                    BorderlessOnlineTrackRow(
                        track = track,
                        isActive = track.mediaId == activeMediaId,
                        isResolving = uiState.resolvingMediaId == track.mediaId,
                        showArtwork = true,
                        downloadState = resolveTrackDownloadState(track.mediaId, activeDownloads, downloadEntries),
                        onClick = { onPlayTrackList(uiState.moodTracks, idx, TrackSource.QUICK_PICKS) },
                        onPlayNext = { onPlayNext(track) },
                        onStartRadio = { onStartRadio(track) },
                        onDownload = { onDownloadTrack(track) },
                        onRemoveDownload = { onRemoveDownload(track.mediaId) },
                        onCancelDownload = { onCancelDownload(track.mediaId) },
                    )
                }
            }
        }
    } else {
        // BROWSE LANDING (High-contrast white search bar + "Browse all" 2-column colorful grid)
        val moods = uiState.homeFeed.moods
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .testTag("discover_screen_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 128.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "search_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.nav_search),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    IconButton(
                        onClick = onIdentifySong,
                        modifier = Modifier.testTag("shazam_identify_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = stringResource(R.string.action_identify_song),
                            tint = Color.White,
                        )
                    }
                }
            }

            // Full-width high-contrast white rounded search bar
            item(key = "white_search_pill") {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { searchModeActive = true }
                        .testTag("online_search_bar_trigger"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = Color(0xFF121212),
                            modifier = Modifier.size(24.dp),
                        )
                        Text(
                            text = stringResource(R.string.search_what_to_listen),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = Color(0xFF3A3A3A),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            item(key = "browse_all_title") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.section_browse_all),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    IconButton(
                        onClick = onRefreshQuickPicks,
                        modifier = Modifier.testTag("discover_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.action_refresh_quick_picks),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            if (moods.isEmpty() && uiState.isLoadingFeed) {
                item(key = "browse_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
            } else {
                val displayMoods = moods.ifEmpty {
                    listOf(
                        InnertubeMoodGenre("Pop", "mood_pop", null, 0xFFE8115B),
                        InnertubeMoodGenre("Hip-Hop", "mood_hiphop", null, 0xFFBC5900),
                        InnertubeMoodGenre("Workout", "mood_workout", null, 0xFF148A08),
                        InnertubeMoodGenre("Chill", "mood_chill", null, 0xFF0D73EC),
                        InnertubeMoodGenre("Rock", "mood_rock", null, 0xFFE13300),
                        InnertubeMoodGenre("Indie", "mood_indie", null, 0xFF8D67AB),
                        InnertubeMoodGenre("Focus", "mood_focus", null, 0xFF006450),
                        InnertubeMoodGenre("Electronic", "mood_edm", null, 0xFFAF2896),
                    )
                }

                items(displayMoods.chunked(2), key = { pair -> pair.joinToString("_") { it.title } }) { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        pair.forEach { mood ->
                            val paletteIdx = displayMoods.indexOf(mood).coerceAtLeast(0) % BrowseCategoryPalette.size
                            val cardColor = BrowseCategoryPalette[paletteIdx]
                            BrowseCategoryCard(
                                title = mood.title,
                                color = cardColor,
                                onClick = { onSelectMood(mood) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseCategoryCard(
    title: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(94.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(color, color.copy(alpha = 0.78f)),
                ),
            )
            .clickable(onClick = onClick)
            .testTag("browse_category_${title.lowercase().replace(" ", "_")}"),
    ) {
        // Subtle rotated decorative accent square in bottom-right
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 14.dp, y = 12.dp)
                .size(56.dp)
                .rotate(24f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.22f)),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp),
        )
    }
}

@Composable
private fun ActiveSearchView(
    uiState: DiscoverUiState,
    searchHistory: List<SearchHistoryEntity>,
    activeMediaId: String?,
    activeDownloads: Map<String, ActiveDownloadState>,
    downloadEntries: Map<String, DownloadEntryEntity>,
    focusRequester: FocusRequester,
    followedArtists: Set<String>,
    onToggleFollowArtist: (String) -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String?) -> Unit,
    onFilterChange: (SearchFilter) -> Unit,
    onCancelSearch: () -> Unit,
    onPlayTrackList: (List<InnertubeTrack>, Int, TrackSource) -> Unit,
    onPlayNext: (InnertubeTrack) -> Unit,
    onStartRadio: (InnertubeTrack) -> Unit,
    onDownloadTrack: (InnertubeTrack) -> Unit,
    onRemoveDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onOpenArtist: (InnertubeArtistSummary) -> Unit,
    onOpenAlbum: (InnertubeAlbumSummary) -> Unit,
    onOpenPlaylist: (InnertubePlaylistSummary) -> Unit,
    onDeleteHistoryItem: (String) -> Unit,
    onClearAllHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("active_search_screen"),
    ) {
        // Dark rounded search input (#282828) with clear (x) button and "Cancel" text on right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (uiState.query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_what_to_listen),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = uiState.query,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSubmitSearch(uiState.query) }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .testTag("online_search_input"),
                        )
                    }
                    if (uiState.query.isNotEmpty()) {
                        IconButton(
                            onClick = { onQueryChange("") },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("online_search_clear_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_clear_search),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            TextButton(
                onClick = onCancelSearch,
                modifier = Modifier.testTag("online_search_cancel_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        // Filter Chips (All, Songs, Artists, Albums, Playlists) — shown when actively searching or viewing results
        if (uiState.query.isNotBlank() || uiState.searchResult != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val orderedFilters = listOf(
                    SearchFilter.ALL,
                    SearchFilter.SONGS,
                    SearchFilter.ARTISTS,
                    SearchFilter.ALBUMS,
                    SearchFilter.PLAYLISTS,
                )
                orderedFilters.forEach { filter ->
                    val selected = uiState.selectedFilter == filter
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onFilterChange(filter) }
                            .testTag("search_filter_${filter.name.lowercase()}"),
                    ) {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }

        val searchResult = uiState.searchResult

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 128.dp),
        ) {
            when {
                uiState.isSearching -> {
                    item(key = "searching_spinner") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                // Live suggestions while typing before submitting
                searchResult == null && uiState.query.isNotBlank() -> {
                    item(key = "direct_search_row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSubmitSearch(uiState.query) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Search for \"${uiState.query}\"",
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = Color.White,
                            )
                        }
                    }
                    items(uiState.suggestions, key = { "sug_${it.text}" }) { sug ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSubmitSearch(sug.text) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = if (sug.isHistory) Icons.Rounded.History else Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = sug.text,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Recent Searches when query is empty
                searchResult == null -> {
                    if (searchHistory.isEmpty()) {
                        item(key = "empty_recent_searches") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Play what you love",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                                Text(
                                    text = "Search for artists, songs, albums, and playlists.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        item(key = "recent_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.section_search_history),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                                TextButton(onClick = onClearAllHistory) {
                                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Clear")
                                }
                            }
                        }
                        items(searchHistory, key = { "hist_${it.query}" }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSubmitSearch(item.query) }
                                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = item.query,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { onDeleteHistoryItem(item.query) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // ACTIVE SEARCH RESULTS
                else -> {
                    val topArtist = searchResult.artists.firstOrNull()
                    val topTrack = searchResult.tracks.firstOrNull()

                    // 1. Top Artist Match (circular avatar + Follow pill)
                    if (topArtist != null &&
                        (uiState.selectedFilter == SearchFilter.ALL || uiState.selectedFilter == SearchFilter.ARTISTS)
                    ) {
                        item(key = "top_artist_${topArtist.browseId}") {
                            val following = topArtist.browseId in followedArtists
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenArtist(topArtist) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("search_top_artist_${topArtist.browseId}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TrackArtwork(
                                    artworkUri = topArtist.thumbnailUrl,
                                    modifier = Modifier.size(58.dp),
                                    shape = CircleShape,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = topArtist.name,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = topArtist.subscribers?.takeIf { it.isNotBlank() }?.let { "Artist • $it" } ?: "Artist",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                Surface(
                                    color = if (following) Color.Transparent else Color.Transparent,
                                    border = BorderStroke(
                                        1.dp,
                                        if (following) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onToggleFollowArtist(topArtist.browseId) }
                                        .testTag("search_follow_artist_${topArtist.browseId}"),
                                ) {
                                    Text(
                                        text = stringResource(if (following) R.string.action_following else R.string.action_follow),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (following) MaterialTheme.colorScheme.primary else Color.White,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }

                    // 2. Additional Artists when Artists filter selected
                    if (uiState.selectedFilter == SearchFilter.ARTISTS && searchResult.artists.size > 1) {
                        items(searchResult.artists.drop(1), key = { "art_${it.browseId}" }) { artist ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenArtist(artist) }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TrackArtwork(
                                    artworkUri = artist.thumbnailUrl,
                                    modifier = Modifier.size(50.dp),
                                    shape = CircleShape,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = artist.name,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = artist.subscribers ?: "Artist",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    // 3. Top Track Highlight (in ALL view)
                    if (topTrack != null && uiState.selectedFilter == SearchFilter.ALL) {
                        item(key = "top_track_row") {
                            BorderlessOnlineTrackRow(
                                track = topTrack,
                                isActive = topTrack.mediaId == activeMediaId,
                                isResolving = uiState.resolvingMediaId == topTrack.mediaId,
                                showArtwork = true,
                                downloadState = resolveTrackDownloadState(topTrack.mediaId, activeDownloads, downloadEntries),
                                onClick = { onPlayTrackList(searchResult.tracks, 0, TrackSource.SEARCH) },
                                onPlayNext = { onPlayNext(topTrack) },
                                onStartRadio = { onStartRadio(topTrack) },
                                onDownload = { onDownloadTrack(topTrack) },
                                onRemoveDownload = { onRemoveDownload(topTrack.mediaId) },
                                onCancelDownload = { onCancelDownload(topTrack.mediaId) },
                            )
                        }
                    }

                    // 4. Horizontal Row of Related Albums & Playlists
                    val showAlbumsRow = (uiState.selectedFilter == SearchFilter.ALL || uiState.selectedFilter == SearchFilter.ALBUMS) &&
                        searchResult.albums.isNotEmpty()
                    val showPlaylistsRow = (uiState.selectedFilter == SearchFilter.ALL || uiState.selectedFilter == SearchFilter.PLAYLISTS) &&
                        searchResult.playlists.isNotEmpty()

                    if (showAlbumsRow || showPlaylistsRow) {
                        item(key = "related_collections_carousel") {
                            Column(
                                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = when (uiState.selectedFilter) {
                                        SearchFilter.ALBUMS -> "Albums"
                                        SearchFilter.PLAYLISTS -> "Playlists"
                                        else -> "Featuring & Releases"
                                    },
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (showAlbumsRow) {
                                        items(searchResult.albums, key = { "sal_${it.browseId}" }) { album ->
                                            Column(
                                                modifier = Modifier
                                                    .width(136.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { onOpenAlbum(album) },
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                TrackArtwork(
                                                    artworkUri = album.thumbnailUrl,
                                                    modifier = Modifier.size(136.dp),
                                                    shape = RoundedCornerShape(8.dp),
                                                )
                                                Text(
                                                    text = album.title,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = listOfNotNull("Album", album.artist).joinToString(" • "),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    if (showPlaylistsRow) {
                                        items(searchResult.playlists, key = { "spl_${it.browseId}" }) { playlist ->
                                            Column(
                                                modifier = Modifier
                                                    .width(136.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { onOpenPlaylist(playlist) },
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                TrackArtwork(
                                                    artworkUri = playlist.thumbnailUrl,
                                                    modifier = Modifier.size(136.dp),
                                                    shape = RoundedCornerShape(8.dp),
                                                )
                                                Text(
                                                    text = playlist.title,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = playlist.author.ifBlank { "Playlist" },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 5. Clean Vertical Borderless Song Rows
                    val remainingTracks = if (uiState.selectedFilter == SearchFilter.ALL && topTrack != null) {
                        searchResult.tracks.drop(1)
                    } else if (uiState.selectedFilter == SearchFilter.SONGS || uiState.selectedFilter == SearchFilter.ALL) {
                        searchResult.tracks
                    } else {
                        emptyList()
                    }

                    if (remainingTracks.isNotEmpty()) {
                        item(key = "songs_section_label") {
                            Text(
                                text = "Songs",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        val indexOffset = if (uiState.selectedFilter == SearchFilter.ALL && topTrack != null) 1 else 0
                        itemsIndexed(remainingTracks, key = { idx, t -> "sr_${idx}_${t.mediaId}" }) { idx, track ->
                            BorderlessOnlineTrackRow(
                                track = track,
                                isActive = track.mediaId == activeMediaId,
                                isResolving = uiState.resolvingMediaId == track.mediaId,
                                showArtwork = true,
                                downloadState = resolveTrackDownloadState(track.mediaId, activeDownloads, downloadEntries),
                                onClick = { onPlayTrackList(searchResult.tracks, idx + indexOffset, TrackSource.SEARCH) },
                                onPlayNext = { onPlayNext(track) },
                                onStartRadio = { onStartRadio(track) },
                                onDownload = { onDownloadTrack(track) },
                                onRemoveDownload = { onRemoveDownload(track.mediaId) },
                                onCancelDownload = { onCancelDownload(track.mediaId) },
                            )
                        }
                    }

                    val hasVisibleResults = when (uiState.selectedFilter) {
                        SearchFilter.ALL -> searchResult.tracks.isNotEmpty() || searchResult.artists.isNotEmpty() ||
                            searchResult.albums.isNotEmpty() || searchResult.playlists.isNotEmpty()
                        SearchFilter.SONGS -> searchResult.tracks.isNotEmpty()
                        SearchFilter.ARTISTS -> searchResult.artists.isNotEmpty()
                        SearchFilter.ALBUMS -> searchResult.albums.isNotEmpty()
                        SearchFilter.PLAYLISTS -> searchResult.playlists.isNotEmpty()
                    }
                    if (!hasVisibleResults) {
                        item(key = "no_search_results") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "No results found for \"${searchResult.query}\"",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                                Text(
                                    text = "Check the spelling or try different keywords.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
