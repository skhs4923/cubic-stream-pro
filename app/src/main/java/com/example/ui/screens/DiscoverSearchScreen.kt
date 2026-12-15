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
import androidx.compose.material3.OutlinedButton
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
import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.SearchHistoryEntity
import com.example.playback.ActiveDownloadState
import com.example.ui.DiscoverPaneMode
import com.example.ui.DiscoverUiState
import com.example.ui.OnlineCollectionUiState
import com.example.ui.components.BulkLikeProgress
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
    onDeleteHistoryItem: (String) -> Unit,
    onClearAllHistory: () -> Unit,
    onIdentifySong: () -> Unit = {},
    followedArtistIds: Set<String> = emptySet(),
    onToggleFollowArtist: (String, String?) -> Unit = { _, _ -> },
    favoriteMediaIds: Set<String> = emptySet(),
    bulkLikeProgress: BulkLikeProgress? = null,
    onBulkLikeTracks: (List<AudioTrack>) -> Unit = {},
    excludedTasteMediaIds: Set<String> = emptySet(),
    onOpenTrackOptions: ((AudioTrack) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // Online Artist / Album / Playlist Detail Screen
    val collection = uiState.browsingCollection
    if (collection != null) {
        OnlineCollectionDetailView(
            collection = collection,
            activeMediaId = activeMediaId,
            resolvingMediaId = uiState.resolvingMediaId,
            relatedTracks = uiState.homeFeed.quickPicks.filter { it.mediaId !in excludedTasteMediaIds },
            activeDownloads = activeDownloads,
            downloadEntries = downloadEntries,
            isDownloadsPaused = isDownloadsPaused,
            followedArtistIds = followedArtistIds,
            onToggleFollowArtist = onToggleFollowArtist,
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
            favoriteMediaIds = favoriteMediaIds,
            bulkLikeProgress = bulkLikeProgress,
            onBulkLikeTracks = onBulkLikeTracks,
            onOpenTrackOptions = onOpenTrackOptions,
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
            followedArtistIds = followedArtistIds,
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
            onOpenTrackOptions = onOpenTrackOptions,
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
                            .padding(horizontal = 24.dp, vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "No tracks found for ${uiState.selectedMoodTitle}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                        Text(
                            text = "Try another genre or check your connection.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = onClearMood,
                            shape = CircleShape,
                            modifier = Modifier.testTag("mood_empty_back_button"),
                        ) {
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
                        onOpenTrackOptions = onOpenTrackOptions?.let { opener ->
                            { opener(track.toAudioTrackPreview(TrackSource.QUICK_PICKS)) }
                        },
                    )
                }
            }
        }
    } else {
        // BROWSE LANDING (Spotify Web parity: 48dp #242424 pill search bar, segmented Discover/History toggle, category pills, 140dp rotated-art Mood tiles)
        val moods = uiState.homeFeed.moods
        val quickPickThumbs = remember(uiState.homeFeed.quickPicks) {
            uiState.homeFeed.quickPicks.mapNotNull { it.thumbnailUrl }.distinct()
        }
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .background(com.example.ui.theme.SpotifyTopCanvasBrush)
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onRefreshQuickPicks,
                            modifier = Modifier.testTag("discover_refresh_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.action_refresh_quick_picks),
                                tint = com.example.ui.theme.SpotifyTextSecondary,
                            )
                        }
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
            }

            // Full-width pill search bar (48dp, #242424, CircleShape)
            item(key = "pill_search_bar") {
                Surface(
                    color = com.example.ui.theme.SpotifySurfaceElevated,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(CircleShape)
                        .clickable { searchModeActive = true }
                        .testTag("online_search_bar_trigger"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = com.example.ui.theme.SpotifyTextSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = stringResource(R.string.search_what_to_listen),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = com.example.ui.theme.SpotifyTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Segmented "Discover" vs "Search History" Pill Toggle
            item(key = "discover_history_toggle") {
                val isDiscover = uiState.paneMode == DiscoverPaneMode.DISCOVER
                Surface(
                    color = com.example.ui.theme.SpotifySurfaceCard,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("discover_pane_toggle_row"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Surface(
                            color = if (isDiscover) com.example.ui.theme.SpotifySurfaceHover else Color.Transparent,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .clickable { onPaneModeChange(DiscoverPaneMode.DISCOVER) }
                                .testTag("discover_mode_pill"),
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.discover_toggle_discover),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (isDiscover) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (isDiscover) Color.White else com.example.ui.theme.SpotifyTextSecondary,
                                )
                            }
                        }
                        Surface(
                            color = if (!isDiscover) com.example.ui.theme.SpotifySurfaceHover else Color.Transparent,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .clickable { onPaneModeChange(DiscoverPaneMode.HISTORY) }
                                .testTag("search_history_mode_pill"),
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = if (!isDiscover) Color.White else com.example.ui.theme.SpotifyTextSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (searchHistory.isNotEmpty()) {
                                        "${stringResource(R.string.discover_toggle_history)} (${searchHistory.size})"
                                    } else {
                                        stringResource(R.string.discover_toggle_history)
                                    },
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (!isDiscover) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (!isDiscover) Color.White else com.example.ui.theme.SpotifyTextSecondary,
                                )
                            }
                        }
                    }
                }
            }

            // Category Pills (All, Songs, Artists, Albums, Playlists — active white pill with black text)
            item(key = "browse_category_pills") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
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
                            color = if (selected) Color.White else com.example.ui.theme.SpotifySurfaceElevated,
                            shape = CircleShape,
                            border = if (selected) null else BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onFilterChange(filter) }
                                .testTag("browse_filter_${filter.name.lowercase()}"),
                        ) {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (selected) Color.Black else Color.White,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            if (uiState.paneMode == DiscoverPaneMode.HISTORY) {
                item(key = "history_pane_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.section_search_history),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        if (searchHistory.isNotEmpty()) {
                            TextButton(
                                onClick = onClearAllHistory,
                                modifier = Modifier.testTag("discover_clear_all_history_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Clear All")
                            }
                        }
                    }
                }

                if (searchHistory.isEmpty()) {
                    item(key = "history_pane_empty") {
                        Surface(
                            color = com.example.ui.theme.SpotifySurfaceCard,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = com.example.ui.theme.SpotifyTextSecondary,
                                    modifier = Modifier.size(34.dp),
                                )
                                Text(
                                    text = stringResource(R.string.empty_search_history),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = com.example.ui.theme.SpotifyTextSecondary,
                                )
                            }
                        }
                    }
                } else {
                    items(searchHistory, key = { "hist_pane_${it.query}" }) { entry ->
                        Surface(
                            color = com.example.ui.theme.SpotifySurfaceCard,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    searchModeActive = true
                                    onQueryChange(entry.query)
                                    onSubmitSearch(entry.query)
                                }
                                .testTag("history_pane_item_${entry.query}"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = com.example.ui.theme.SpotifyTextSecondary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = entry.query,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { onDeleteHistoryItem(entry.query) },
                                    modifier = Modifier.testTag("history_pane_delete_${entry.query}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Delete search query",
                                        tint = com.example.ui.theme.SpotifyTextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val quickPicks = if (excludedTasteMediaIds.isEmpty()) {
                    uiState.homeFeed.quickPicks
                } else {
                    uiState.homeFeed.quickPicks.filter { it.mediaId !in excludedTasteMediaIds }
                }
                if (quickPicks.isNotEmpty()) {
                    item(key = "discover_quick_picks_section") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(R.string.section_quick_picks),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(
                                    quickPicks.take(12),
                                    key = { idx, t -> "qp_${idx}_${t.mediaId}" },
                                ) { idx, track ->
                                    Surface(
                                        color = com.example.ui.theme.SpotifySurfaceCard,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                                        modifier = Modifier
                                            .width(136.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                onPlayTrackList(quickPicks, idx, TrackSource.QUICK_PICKS)
                                            }
                                            .testTag("discover_quick_pick_$idx"),
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            TrackArtwork(
                                                artworkUri = track.thumbnailUrl,
                                                modifier = Modifier.size(116.dp),
                                                shape = RoundedCornerShape(6.dp),
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                text = track.title,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = if (track.mediaId == activeMediaId) {
                                                    com.example.ui.theme.SpotifyGreen
                                                } else {
                                                    Color.White
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = track.artists.joinToString(", "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = com.example.ui.theme.SpotifyTextSecondary,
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

                item(key = "browse_all_title") {
                    Text(
                        text = stringResource(R.string.section_browse_all),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                if (moods.isEmpty() && uiState.isLoadingFeed) {
                    item(key = "browse_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = com.example.ui.theme.SpotifyGreen)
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
                            pair.forEachIndexed { idx, mood ->
                                val globalIdx = displayMoods.indexOf(mood).coerceAtLeast(0)
                                val cardColor = BrowseCategoryPalette[globalIdx % BrowseCategoryPalette.size]
                                val tileArtwork = quickPickThumbs.getOrNull(globalIdx % quickPickThumbs.size.coerceAtLeast(1))
                                BrowseCategoryCard(
                                    title = mood.title,
                                    color = cardColor,
                                    artworkUrl = tileArtwork,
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
}

/**
 * 140dp height, 8dp radius Spotify Mood & Genre tile with bold top-left title and artwork rotated
 * 22f degrees clipped in the bottom-right corner.
 */
@Composable
private fun BrowseCategoryCard(
    title: String,
    color: Color,
    artworkUrl: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(140.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(color, color.copy(alpha = 0.80f)),
                ),
            )
            .clickable(onClick = onClick)
            .testTag("browse_category_${title.lowercase().replace(" ", "_")}"),
    ) {
        // Artwork rotated 22f degrees clipped cleanly in bottom-right corner
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 14.dp, y = 10.dp)
                .size(78.dp)
                .rotate(22f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.28f)),
        ) {
            if (!artworkUrl.isNullOrBlank()) {
                TrackArtwork(
                    artworkUri = artworkUrl,
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(8.dp),
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.ExtraBold,
            ),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 14.dp, top = 14.dp, end = 44.dp),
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
    followedArtistIds: Set<String>,
    onToggleFollowArtist: (String, String?) -> Unit,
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
    onOpenTrackOptions: ((AudioTrack) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("active_search_screen"),
    ) {
        // 48dp #242424 CircleShape pill search bar with clear (x) button and "Cancel" text on right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                color = com.example.ui.theme.SpotifySurfaceElevated,
                shape = CircleShape,
                border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = com.example.ui.theme.SpotifyTextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (uiState.query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_what_to_listen),
                                style = MaterialTheme.typography.bodyMedium,
                                color = com.example.ui.theme.SpotifyTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = uiState.query,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                            cursorBrush = SolidColor(com.example.ui.theme.SpotifyGreen),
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
                                tint = com.example.ui.theme.SpotifyTextSecondary,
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

        // Category Pills (All, Songs, Artists, Albums, Playlists — active white pill with black bold text)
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
                        color = if (selected) Color.White else com.example.ui.theme.SpotifySurfaceElevated,
                        shape = CircleShape,
                        border = if (selected) null else BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onFilterChange(filter) }
                            .testTag("search_filter_${filter.name.lowercase()}"),
                    ) {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) Color.Black else Color.White,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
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
                            val following = followedArtistIds.contains(topArtist.browseId)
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
                                    color = Color.Transparent,
                                    border = BorderStroke(
                                        1.dp,
                                        if (following) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onToggleFollowArtist(topArtist.browseId, topArtist.name) }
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
                                onOpenTrackOptions = onOpenTrackOptions?.let { opener ->
                                    { opener(topTrack.toAudioTrackPreview(TrackSource.SEARCH)) }
                                },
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
                                onOpenTrackOptions = onOpenTrackOptions?.let { opener ->
                                    { opener(track.toAudioTrackPreview(TrackSource.SEARCH)) }
                                },
                            )
                        }
                    }

                    val hasVisibleResultsForFilter = when (uiState.selectedFilter) {
                        SearchFilter.ALL -> searchResult.tracks.isNotEmpty() ||
                            searchResult.artists.isNotEmpty() ||
                            searchResult.albums.isNotEmpty() ||
                            searchResult.playlists.isNotEmpty()
                        SearchFilter.SONGS -> searchResult.tracks.isNotEmpty()
                        SearchFilter.ARTISTS -> searchResult.artists.isNotEmpty()
                        SearchFilter.ALBUMS -> searchResult.albums.isNotEmpty()
                        SearchFilter.PLAYLISTS -> searchResult.playlists.isNotEmpty()
                    }

                    if (!hasVisibleResultsForFilter) {
                        val emptyNoun = if (uiState.selectedFilter == SearchFilter.ALL) {
                            "results"
                        } else {
                            uiState.selectedFilter.label.lowercase()
                        }
                        item(key = "no_search_results") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp)
                                    .testTag("search_empty_results"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "No $emptyNoun found for \"${searchResult.query}\"",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                                Text(
                                    text = "Check the spelling, switch filter tabs, or try different keywords.",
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
