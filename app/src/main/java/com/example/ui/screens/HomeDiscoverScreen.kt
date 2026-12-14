package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cubicmusic.innertube.InnertubeAlbumSummary
import com.cubicmusic.innertube.InnertubeArtistSummary
import com.cubicmusic.innertube.InnertubePlaylistSummary
import com.cubicmusic.innertube.InnertubeTrack
import com.example.R
import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.data.db.dao.PlaylistWithCount
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.SongEntity
import com.example.playback.ActiveDownloadState
import com.example.ui.DiscoverUiState
import com.example.ui.OnlineCollectionUiState
import com.example.ui.components.DownloadDropdownMenuItem
import com.example.ui.components.TrackArtwork
import com.example.ui.components.WelcomeMessageCard
import com.example.ui.components.resolveTrackDownloadState
import com.example.ui.theme.ThemeSettings

private enum class HomeFilterChip(val label: String) {
    ALL("All"),
    MUSIC("Music"),
    DOWNLOADED("Downloaded"),
    PLAYLISTS("Playlists"),
}

private data class QuickPickTile(
    val id: String,
    val title: String,
    val artworkUrl: String?,
    val isDownloaded: Boolean = false,
    val isPlaying: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
fun HomeDiscoverScreen(
    uiState: DiscoverUiState,
    allSongs: List<SongEntity>,
    downloadedMediaIds: Set<String>,
    playlists: List<PlaylistWithCount>,
    activeMediaId: String?,
    activeDownloads: Map<String, ActiveDownloadState> = emptyMap(),
    downloadEntries: Map<String, DownloadEntryEntity> = emptyMap(),
    isDownloadsPaused: Boolean = false,
    onOpenSettings: () -> Unit,
    onRefreshFeed: () -> Unit,
    onPlayOnlineTrack: (InnertubeTrack, TrackSource) -> Unit,
    onPlayOnlineTrackList: (List<InnertubeTrack>, Int, TrackSource) -> Unit,
    onPlayLocalTracks: (List<AudioTrack>, Int) -> Unit,
    onPlayNext: (InnertubeTrack) -> Unit,
    onStartRadio: (InnertubeTrack) -> Unit,
    onDownloadTrack: (InnertubeTrack) -> Unit,
    onRemoveDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDownloadCollection: (OnlineCollectionUiState) -> Unit,
    onPauseDownloads: () -> Unit,
    onResumeDownloads: () -> Unit,
    onCancelCollectionDownloads: (Collection<String>) -> Unit,
    onRemoveAllCollectionDownloads: (Collection<String>) -> Unit,
    onOpenOnlineArtist: (InnertubeArtistSummary) -> Unit,
    onOpenOnlineAlbum: (InnertubeAlbumSummary) -> Unit,
    onOpenOnlinePlaylist: (InnertubePlaylistSummary) -> Unit,
    onCloseCollection: () -> Unit,
    onOpenLocalPlaylist: (Long, String) -> Unit,
    onOpenSearchTab: () -> Unit,
    onOpenDownloadedLibrary: () -> Unit = {},
    dailyStreak: Int = 0,
    themeSettings: ThemeSettings = ThemeSettings(),
    hasActiveTrack: Boolean = false,
    onOpenThemeDialog: () -> Unit = {},
    onQuickResume: () -> Unit = {},
    onOpenRewind: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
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
            onPlayTrackList = { tracks, idx -> onPlayOnlineTrackList(tracks, idx, TrackSource.PLAYLIST) },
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
            onOpenAlbum = onOpenOnlineAlbum,
            modifier = modifier,
        )
        return
    }

    val context = LocalContext.current
    var selectedChip by rememberSaveable { mutableStateOf(HomeFilterChip.ALL) }
    var welcomeDismissed by rememberSaveable { mutableStateOf(false) }

    val downloadedSongs = remember(allSongs, downloadedMediaIds) {
        allSongs.filter { downloadedMediaIds.contains(it.mediaId) }
    }
    val feedQuickPicks = uiState.homeFeed.quickPicks
    val feedSections = uiState.homeFeed.sections

    // Build 2-column x 4-row (up to 8 items) compact grid tiles according to the active chip
    val gridTiles = remember(selectedChip, playlists, downloadedSongs, feedQuickPicks, feedSections, activeMediaId, allSongs) {
        buildList {
            when (selectedChip) {
                HomeFilterChip.ALL -> {
                    playlists.take(2).forEach { pl ->
                        add(
                            QuickPickTile(
                                id = "pl_${pl.playlist.playlistId}",
                                title = pl.playlist.name,
                                artworkUrl = null,
                                onClick = { onOpenLocalPlaylist(pl.playlist.playlistId, pl.playlist.name) },
                            ),
                        )
                    }
                    feedQuickPicks.forEachIndexed { idx, track ->
                        if (size < 8) {
                            add(
                                QuickPickTile(
                                    id = "qp_${track.mediaId}",
                                    title = track.title,
                                    artworkUrl = track.thumbnailUrl,
                                    isDownloaded = downloadedMediaIds.contains(track.mediaId),
                                    isPlaying = track.mediaId == activeMediaId,
                                    onClick = { onPlayOnlineTrackList(feedQuickPicks, idx, TrackSource.QUICK_PICKS) },
                                ),
                            )
                        }
                    }
                    if (size < 8) {
                        allSongs.take(8 - size).forEachIndexed { idx, song ->
                            add(
                                QuickPickTile(
                                    id = "local_${song.mediaId}",
                                    title = song.title,
                                    artworkUrl = song.toAudioTrack().artworkUri,
                                    isDownloaded = downloadedMediaIds.contains(song.mediaId),
                                    isPlaying = song.mediaId == activeMediaId,
                                    onClick = { onPlayLocalTracks(allSongs.map(SongEntity::toAudioTrack), idx) },
                                ),
                            )
                        }
                    }
                }
                HomeFilterChip.MUSIC -> {
                    feedQuickPicks.take(8).forEachIndexed { idx, track ->
                        add(
                            QuickPickTile(
                                id = "m_qp_${track.mediaId}",
                                title = track.title,
                                artworkUrl = track.thumbnailUrl,
                                isDownloaded = downloadedMediaIds.contains(track.mediaId),
                                isPlaying = track.mediaId == activeMediaId,
                                onClick = { onPlayOnlineTrackList(feedQuickPicks, idx, TrackSource.QUICK_PICKS) },
                            ),
                        )
                    }
                    if (size < 8) {
                        allSongs.take(8 - size).forEachIndexed { idx, song ->
                            add(
                                QuickPickTile(
                                    id = "m_loc_${song.mediaId}",
                                    title = song.title,
                                    artworkUrl = song.toAudioTrack().artworkUri,
                                    isPlaying = song.mediaId == activeMediaId,
                                    onClick = { onPlayLocalTracks(allSongs.map(SongEntity::toAudioTrack), idx) },
                                ),
                            )
                        }
                    }
                }
                HomeFilterChip.DOWNLOADED -> {
                    downloadedSongs.take(8).forEachIndexed { idx, song ->
                        add(
                            QuickPickTile(
                                id = "dl_${song.mediaId}",
                                title = song.title,
                                artworkUrl = song.toAudioTrack().artworkUri,
                                isDownloaded = true,
                                isPlaying = song.mediaId == activeMediaId,
                                onClick = { onPlayLocalTracks(downloadedSongs.map(SongEntity::toAudioTrack), idx) },
                            ),
                        )
                    }
                }
                HomeFilterChip.PLAYLISTS -> {
                    playlists.take(6).forEach { pl ->
                        add(
                            QuickPickTile(
                                id = "pl_only_${pl.playlist.playlistId}",
                                title = pl.playlist.name,
                                artworkUrl = null,
                                onClick = { onOpenLocalPlaylist(pl.playlist.playlistId, pl.playlist.name) },
                            ),
                        )
                    }
                    feedSections.flatMap { it.playlists }.take((8 - size).coerceAtLeast(0)).forEach { pl ->
                        add(
                            QuickPickTile(
                                id = "online_pl_${pl.browseId}",
                                title = pl.title,
                                artworkUrl = pl.thumbnailUrl,
                                onClick = { onOpenOnlinePlaylist(pl) },
                            ),
                        )
                    }
                }
            }
        }
    }

    // Featured "Picked for you" track or album
    val featuredTrack = remember(selectedChip, feedQuickPicks, feedSections) {
        feedQuickPicks.getOrNull(8)
            ?: feedSections.firstOrNull { it.tracks.isNotEmpty() }?.tracks?.firstOrNull()
            ?: feedQuickPicks.firstOrNull()
    }

    // "New releases for you" carousel items (albums + playlists + fresh tracks)
    val newReleaseTracks = remember(feedQuickPicks, feedSections) {
        val sectionTracks = feedSections.flatMap { it.tracks }
        (sectionTracks + feedQuickPicks.drop(4)).distinctBy { it.mediaId }.take(12)
    }
    val featuredAlbums = remember(feedSections) {
        feedSections.flatMap { it.albums }.distinctBy { it.browseId }.take(10)
    }
    val featuredPlaylists = remember(feedSections) {
        feedSections.flatMap { it.playlists }.distinctBy { it.browseId }.take(10)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("home_discover_screen"),
        contentPadding = PaddingValues(top = 12.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // 1. Top Bar: Circular Profile/Settings Avatar + Horizontal Pill Chips
        item(key = "home_top_bar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.primaryContainer,
                                ),
                            ),
                        )
                        .clickable(onClick = onOpenSettings)
                        .testTag("home_profile_settings_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = stringResource(R.string.cd_profile_settings),
                        tint = Color.Black,
                        modifier = Modifier.size(21.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HomeFilterChip.entries.forEach { chip ->
                        val selected = selectedChip == chip
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { selectedChip = chip }
                                .testTag("home_filter_chip_${chip.name.lowercase()}"),
                        ) {
                            Text(
                                text = chip.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onRefreshFeed,
                    modifier = Modifier.size(36.dp).testTag("home_refresh_button"),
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

        // 1b. Dismissible WelcomeMessageCard + Direct Cubic Rewind Entry
        if (!welcomeDismissed) {
            item(key = "home_welcome_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        WelcomeMessageCard(
                            dailyStreak = dailyStreak,
                            totalTracks = allSongs.size,
                            themeSettings = themeSettings,
                            hasActiveTrack = hasActiveTrack,
                            onOpenThemeDialog = onOpenThemeDialog,
                            onQuickResume = onQuickResume,
                        )
                        IconButton(
                            onClick = { welcomeDismissed = true },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(28.dp)
                                .testTag("home_welcome_dismiss_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss greeting",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenRewind)
                            .testTag("home_rewind_entry_card"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.rewind_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "View recap",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        // 2. Quick Picks 2-Column Compact Grid (2x4 = up to 8 items, 52dp flush-left thumbnail)
        item(key = "home_quick_picks_grid") {
            if (uiState.isLoadingFeed && gridTiles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(28.dp),
                    )
                }
            } else if (gridTiles.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clickable(onClick = onOpenSearchTab),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (selectedChip) {
                                    HomeFilterChip.DOWNLOADED -> "No offline downloads yet"
                                    HomeFilterChip.PLAYLISTS -> "No playlists yet"
                                    else -> "Explore music on Discover"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = when (selectedChip) {
                                    HomeFilterChip.DOWNLOADED -> "Download tracks from Search or Now Playing for offline listening."
                                    HomeFilterChip.PLAYLISTS -> "Tap Create in the bottom bar to start a new playlist."
                                    else -> "Tap to search songs, artists, and playlists."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = onRefreshFeed) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.action_refresh_quick_picks),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    gridTiles.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { tile ->
                                CompactQuickPickCard(
                                    tile = tile,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    if (selectedChip == HomeFilterChip.DOWNLOADED && downloadedSongs.size > 8) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = CircleShape,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onOpenDownloadedLibrary)
                                .testTag("home_see_all_downloaded_button"),
                        ) {
                            Text(
                                text = "See all ${downloadedSongs.size} downloaded songs",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        // 3. "Picked for you" Single Wide Featured Card
        if (featuredTrack != null && selectedChip != HomeFilterChip.DOWNLOADED) {
            item(key = "home_picked_for_you") {
                val dlState = resolveTrackDownloadState(featuredTrack.mediaId, activeDownloads, downloadEntries)
                var menuExpanded by remember(featuredTrack.mediaId) { mutableStateOf(false) }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.section_picked_for_you),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                    )

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPlayOnlineTrack(featuredTrack, TrackSource.QUICK_PICKS) }
                            .testTag("home_picked_for_you_card"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TrackArtwork(
                                artworkUri = featuredTrack.thumbnailUrl,
                                modifier = Modifier.size(116.dp),
                                shape = RoundedCornerShape(8.dp),
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = featuredTrack.album?.takeIf { it.isNotBlank() && !it.equals("YouTube Music", true) }
                                        ?: "Single • For You",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = featuredTrack.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = featuredTrack.artists.joinToString(", ").ifBlank { "Featured Artist" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box {
                                        IconButton(
                                            onClick = { menuExpanded = true },
                                            modifier = Modifier
                                                .size(36.dp)
                                                .testTag("home_featured_menu_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MoreVert,
                                                contentDescription = stringResource(R.string.cd_track_options),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = menuExpanded,
                                            onDismissRequest = { menuExpanded = false },
                                        ) {
                                            DownloadDropdownMenuItem(
                                                state = dlState,
                                                onDismissMenu = { menuExpanded = false },
                                                onDownload = { onDownloadTrack(featuredTrack) },
                                                onRemove = { onRemoveDownload(featuredTrack.mediaId) },
                                                onCancel = { onCancelDownload(featuredTrack.mediaId) },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.action_play_next)) },
                                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                                                onClick = {
                                                    menuExpanded = false
                                                    onPlayNext(featuredTrack)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.action_start_radio)) },
                                                leadingIcon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
                                                onClick = {
                                                    menuExpanded = false
                                                    onStartRadio(featuredTrack)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.action_share)) },
                                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                                onClick = {
                                                    menuExpanded = false
                                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(
                                                            Intent.EXTRA_TEXT,
                                                            "Listen to ${featuredTrack.title} by ${featuredTrack.artists.joinToString(", ")}",
                                                        )
                                                    }
                                                    runCatching {
                                                        context.startActivity(Intent.createChooser(shareIntent, "Share track"))
                                                    }
                                                },
                                            )
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color.White)
                                            .clickable { onPlayOnlineTrack(featuredTrack, TrackSource.QUICK_PICKS) }
                                            .testTag("home_featured_play_button"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = stringResource(R.string.cd_play),
                                            tint = Color.Black,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. "New releases for you" Horizontal Carousel (148.dp square artwork cards)
        if (newReleaseTracks.isNotEmpty() && selectedChip != HomeFilterChip.DOWNLOADED) {
            item(key = "home_new_releases_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.section_new_releases_for_you),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(newReleaseTracks, key = { _, t -> "nr_${t.mediaId}" }) { idx, track ->
                            SquareCarouselCard(
                                title = track.title,
                                subtitle = track.artists.joinToString(", "),
                                artworkUrl = track.thumbnailUrl,
                                isActive = track.mediaId == activeMediaId,
                                onClick = { onPlayOnlineTrackList(newReleaseTracks, idx, TrackSource.QUICK_PICKS) },
                            )
                        }
                    }
                }
            }
        }

        // 5. Albums Carousel (if available from feed)
        if (featuredAlbums.isNotEmpty() && selectedChip != HomeFilterChip.DOWNLOADED) {
            item(key = "home_albums_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Albums for you",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(featuredAlbums, key = { "hal_${it.browseId}" }) { album ->
                            SquareCarouselCard(
                                title = album.title,
                                subtitle = album.artist,
                                artworkUrl = album.thumbnailUrl,
                                onClick = { onOpenOnlineAlbum(album) },
                            )
                        }
                    }
                }
            }
        }

        // 6. Playlists Carousel (if available from feed)
        if (featuredPlaylists.isNotEmpty() && selectedChip != HomeFilterChip.DOWNLOADED) {
            item(key = "home_playlists_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Made for you",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(featuredPlaylists, key = { "hpl_${it.browseId}" }) { playlist ->
                            SquareCarouselCard(
                                title = playlist.title,
                                subtitle = playlist.author,
                                artworkUrl = playlist.thumbnailUrl,
                                onClick = { onOpenOnlinePlaylist(playlist) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactQuickPickCard(
    tile: QuickPickTile,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = tile.onClick)
            .testTag("home_quick_pick_${tile.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tile.artworkUrl != null) {
                TrackArtwork(
                    artworkUri = tile.artworkUrl,
                    modifier = Modifier.size(54.dp),
                    shape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.surfaceContainerHigh,
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            Text(
                text = tile.title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (tile.isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )

            if (tile.isDownloaded) {
                Icon(
                    imageVector = Icons.Rounded.DownloadDone,
                    contentDescription = "Downloaded",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun SquareCarouselCard(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    isActive: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TrackArtwork(
            artworkUri = artworkUrl,
            modifier = Modifier.size(148.dp),
            shape = RoundedCornerShape(8.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
