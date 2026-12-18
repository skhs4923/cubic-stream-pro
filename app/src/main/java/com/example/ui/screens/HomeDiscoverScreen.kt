package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cubicmusic.innertube.InnertubeAlbumSummary
import com.cubicmusic.innertube.InnertubeArtistSummary
import com.cubicmusic.innertube.InnertubePlaylistSummary
import com.cubicmusic.innertube.InnertubeTrack
import com.example.R
import com.example.data.AudioTrack
import com.example.data.DailyMix
import com.example.data.DailyMixGenerator
import com.example.data.TrackSource
import com.example.data.db.dao.PlaylistWithCount
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.SongEntity
import com.example.playback.ActiveDownloadState
import com.example.ui.DiscoverUiState
import com.example.ui.OnlineCollectionUiState
import com.example.ui.components.BulkLikeProgress
import com.example.ui.components.DownloadDropdownMenuItem
import com.example.ui.components.TrackArtwork
import com.example.ui.components.WelcomeMessageCard
import com.example.ui.components.resolveTrackDownloadState
import com.example.ui.theme.SpotifyCanvas
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.SpotifyHairlineBorder
import com.example.ui.theme.SpotifySurfaceCard
import com.example.ui.theme.SpotifySurfaceElevated
import com.example.ui.theme.SpotifySurfaceHover
import com.example.ui.theme.SpotifyTextMuted
import com.example.ui.theme.SpotifyTextPrimary
import com.example.ui.theme.SpotifyTextSecondary
import com.example.ui.theme.SpotifyTopCanvasBrush
import com.example.ui.theme.ThemeSettings
import java.util.Calendar

private enum class HomeFilterChip(val label: String) {
    ALL("All"),
    MUSIC("Music"),
    FOCUS("Focus"),
    CHILL("Chill"),
    WORKOUT("Workout"),
}

private data class QuickPickTile(
    val id: String,
    val title: String,
    val artworkUrl: String?,
    val isDownloaded: Boolean = false,
    val isPlaying: Boolean = false,
    val onClick: () -> Unit,
)

private fun timeOfDayGreeting(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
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
    dailyStreak: Int = 0,
    themeSettings: ThemeSettings = ThemeSettings(),
    showWelcomeCard: Boolean = false,
    onDismissWelcomeCard: () -> Unit = {},
    onOpenThemeDialog: () -> Unit = {},
    onQuickResume: () -> Unit = {},
    onOpenRewind: () -> Unit = {},
    onOpenSoundCapsule: () -> Unit = {},
    onOpenDownloadedLibrary: () -> Unit = {},
    followedArtistIds: Set<String> = emptySet(),
    onToggleFollowArtist: (String, String?) -> Unit = { _, _ -> },
    favoriteMediaIds: Set<String> = emptySet(),
    bulkLikeProgress: BulkLikeProgress? = null,
    onBulkLikeTracks: (List<AudioTrack>) -> Unit = {},
    recentHistory: List<ListeningEventEntity> = emptyList(),
    dataSaverEnabled: Boolean = false,
    excludedTasteMediaIds: Set<String> = emptySet(),
    onOpenTrackOptions: ((AudioTrack) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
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
            favoriteMediaIds = favoriteMediaIds,
            bulkLikeProgress = bulkLikeProgress,
            onBulkLikeTracks = onBulkLikeTracks,
            onOpenTrackOptions = onOpenTrackOptions,
            modifier = modifier,
        )
        return
    }

    val context = LocalContext.current
    var selectedChip by rememberSaveable { mutableStateOf(HomeFilterChip.ALL) }

    val feedQuickPicks = remember(uiState.homeFeed.quickPicks, excludedTasteMediaIds) {
        if (excludedTasteMediaIds.isEmpty()) uiState.homeFeed.quickPicks
        else uiState.homeFeed.quickPicks.filter { it.mediaId !in excludedTasteMediaIds }
    }
    val feedSections = uiState.homeFeed.sections

    val jumpBackInTracks = remember(allSongs, recentHistory, excludedTasteMediaIds) {
        DailyMixGenerator.buildJumpBackInTracks(
            allSongs = allSongs,
            recentHistory = recentHistory,
            limit = 12,
            excludedMediaIds = excludedTasteMediaIds,
        )
    }

    // Build 2-column Made For You (Daily Mixes) — enrich with online Quick Picks if local history is sparse
    val dailyMixes = remember(allSongs, recentHistory, excludedTasteMediaIds, feedQuickPicks) {
        val localMixes = DailyMixGenerator.buildDailyMixes(
            allSongs = allSongs,
            recentHistory = recentHistory,
            maxMixes = 4,
            excludedMediaIds = excludedTasteMediaIds,
        )
        if (localMixes.size >= 2 || feedQuickPicks.isEmpty()) {
            localMixes
        } else {
            val synthesized = mutableListOf<DailyMix>()
            synthesized.addAll(localMixes)
            val accents = listOf(0xFF1DB954L, 0xFF38BDF8L, 0xFFA78BFAL, 0xFFF97316L)
            val chunks = feedQuickPicks.chunked(4).take(4 - synthesized.size)
            chunks.forEachIndexed { i, chunk ->
                val num = synthesized.size + 1
                val audioTracks = chunk.map { it.toAudioTrackPreview(TrackSource.QUICK_PICKS) }
                val artistsSummary = chunk.flatMap { it.artists }.distinct().take(3).joinToString(", ")
                    .ifBlank { "Curated tracks for your mood" }
                synthesized.add(
                    DailyMix(
                        id = "daily_mix_online_$num",
                        number = num,
                        title = "Daily Mix $num",
                        subtitle = artistsSummary,
                        coverArtworkUri = chunk.firstOrNull()?.thumbnailUrl,
                        accentHex = accents[(num - 1) % accents.size],
                        tracks = audioTracks,
                    ),
                )
            }
            synthesized
        }
    }

    // Mood keyword matcher for Focus / Chill / Workout pills
    val moodFilterKeywords: List<String> = when (selectedChip) {
        HomeFilterChip.FOCUS -> listOf("focus", "study", "lofi", "lo-fi", "piano", "ambient", "instrumental", "classical")
        HomeFilterChip.CHILL -> listOf("chill", "acoustic", "sleep", "slow", "rain", "sunset", "night", "relax", "indie")
        HomeFilterChip.WORKOUT -> listOf("workout", "gym", "energy", "run", "hype", "hip", "rap", "edm", "bass", "rock", "party")
        else -> emptyList()
    }

    // Build Spotify-style 2-column Recently Played / Quick Picks grid (up to 6 items)
    val gridTiles = remember(selectedChip, playlists, feedQuickPicks, activeMediaId, allSongs, jumpBackInTracks, moodFilterKeywords) {
        buildList {
            if (moodFilterKeywords.isNotEmpty()) {
                val matchedLocal = allSongs.filter { s ->
                    moodFilterKeywords.any { kw ->
                        s.title.contains(kw, ignoreCase = true) ||
                            s.artist.contains(kw, ignoreCase = true) ||
                            s.album.contains(kw, ignoreCase = true)
                    }
                }
                val matchedOnline = feedQuickPicks.filter { t ->
                    moodFilterKeywords.any { kw ->
                        t.title.contains(kw, ignoreCase = true) ||
                            t.artists.any { it.contains(kw, ignoreCase = true) }
                    }
                }
                matchedLocal.take(4).forEachIndexed { idx, song ->
                    add(
                        QuickPickTile(
                            id = "mf_loc_${song.mediaId}",
                            title = song.title,
                            artworkUrl = song.toAudioTrack().artworkUri,
                            isDownloaded = downloadedMediaIds.contains(song.mediaId),
                            isPlaying = song.mediaId == activeMediaId,
                            onClick = { onPlayLocalTracks(matchedLocal.map(SongEntity::toAudioTrack), idx) },
                        ),
                    )
                }
                matchedOnline.take((6 - size).coerceAtLeast(0)).forEachIndexed { idx, track ->
                    add(
                        QuickPickTile(
                            id = "mf_qp_${track.mediaId}",
                            title = track.title,
                            artworkUrl = track.thumbnailUrl,
                            isDownloaded = downloadedMediaIds.contains(track.mediaId),
                            isPlaying = track.mediaId == activeMediaId,
                            onClick = { onPlayOnlineTrackList(matchedOnline, idx, TrackSource.QUICK_PICKS) },
                        ),
                    )
                }
                // Fill remaining slots from quick picks so mood tabs feel richly populated
                val shift = when (selectedChip) {
                    HomeFilterChip.FOCUS -> 2
                    HomeFilterChip.CHILL -> 4
                    HomeFilterChip.WORKOUT -> 6
                    else -> 0
                }
                val rotated = if (feedQuickPicks.isNotEmpty()) {
                    feedQuickPicks.drop(shift % feedQuickPicks.size) + feedQuickPicks.take(shift % feedQuickPicks.size)
                } else emptyList()
                rotated.forEachIndexed { idx, track ->
                    if (size < 6 && none { it.title.equals(track.title, ignoreCase = true) }) {
                        add(
                            QuickPickTile(
                                id = "mf_fill_${track.mediaId}",
                                title = track.title,
                                artworkUrl = track.thumbnailUrl,
                                isDownloaded = downloadedMediaIds.contains(track.mediaId),
                                isPlaying = track.mediaId == activeMediaId,
                                onClick = { onPlayOnlineTrackList(rotated, idx, TrackSource.QUICK_PICKS) },
                            ),
                        )
                    }
                }
            } else if (selectedChip == HomeFilterChip.MUSIC) {
                feedQuickPicks.take(6).forEachIndexed { idx, track ->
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
                if (size < 6) {
                    allSongs.take(6 - size).forEachIndexed { idx, song ->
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
            } else {
                // ALL: Recent playlists + Jump Back In + Quick Picks
                playlists.take(2).forEach { pl ->
                    add(
                        QuickPickTile(
                            id = "pl_${pl.playlist.playlistId}",
                            title = pl.playlist.name,
                            artworkUrl = pl.playlist.artworkPath,
                            onClick = { onOpenLocalPlaylist(pl.playlist.playlistId, pl.playlist.name) },
                        ),
                    )
                }
                jumpBackInTracks.take(4).forEachIndexed { idx, track ->
                    if (size < 6) {
                        add(
                            QuickPickTile(
                                id = "recent_${track.mediaId}",
                                title = track.title,
                                artworkUrl = track.artworkUri,
                                isDownloaded = downloadedMediaIds.contains(track.mediaId),
                                isPlaying = track.mediaId == activeMediaId,
                                onClick = { onPlayLocalTracks(jumpBackInTracks, idx) },
                            ),
                        )
                    }
                }
                feedQuickPicks.forEachIndexed { idx, track ->
                    if (size < 6 && none { it.title.equals(track.title, ignoreCase = true) }) {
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
                if (size < 6) {
                    allSongs.take(6 - size).forEachIndexed { idx, song ->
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
        }
    }

    val featuredTrack = remember(selectedChip, feedQuickPicks, feedSections) {
        feedQuickPicks.getOrNull(6)
            ?: feedSections.firstOrNull { it.tracks.isNotEmpty() }?.tracks?.firstOrNull()
            ?: feedQuickPicks.firstOrNull()
    }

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

    val jumpBackRowState = rememberLazyListState()
    val jumpBackSnapFling = rememberSnapFlingBehavior(lazyListState = jumpBackRowState)
    val greeting = remember { timeOfDayGreeting() }

    PullToRefreshBox(
        isRefreshing = uiState.isLoadingFeed,
        onRefresh = onRefreshFeed,
        modifier = modifier.fillMaxSize(),
    ) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyTopCanvasBrush)
            .testTag("home_discover_screen"),
        contentPadding = PaddingValues(top = 14.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // 1. Greeting + "Sound Capsule" #282828 pill + Refresh
        item(key = "home_greeting_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = greeting,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                    ),
                    color = SpotifyTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        color = SpotifySurfaceHover,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, SpotifyHairlineBorder),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onOpenSoundCapsule)
                            .testTag("home_sound_capsule_card"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoGraph,
                                contentDescription = null,
                                tint = SpotifyGreen,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.sound_capsule_title),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = SpotifyTextPrimary,
                                maxLines = 1,
                            )
                        }
                    }

                    IconButton(
                        onClick = onRefreshFeed,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("home_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.action_refresh_quick_picks),
                            tint = SpotifyTextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // 2. Horizontal Quick-Filter Pills (All, Music, Focus, Chill, Workout — active #1DB954 with black bold text)
        item(key = "home_filter_pills") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeFilterChip.entries.forEach { chip ->
                    val selected = selectedChip == chip
                    Surface(
                        color = if (selected) SpotifyGreen else SpotifySurfaceElevated,
                        shape = CircleShape,
                        border = if (selected) null else BorderStroke(1.dp, SpotifyHairlineBorder),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { selectedChip = chip }
                            .testTag("home_filter_chip_${chip.name.lowercase()}"),
                    ) {
                        Text(
                            text = chip.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) Color.Black else SpotifyTextPrimary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        // Optional dismissible greeting card on All tab
        if (showWelcomeCard && selectedChip == HomeFilterChip.ALL) {
            item(key = "home_welcome_card") {
                WelcomeMessageCard(
                    dailyStreak = dailyStreak,
                    totalTracks = allSongs.size,
                    themeSettings = themeSettings,
                    hasActiveTrack = activeMediaId != null,
                    onOpenThemeDialog = onOpenThemeDialog,
                    onQuickResume = onQuickResume,
                    onDismiss = onDismissWelcomeCard,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }

        // 3. 2-Column Compact Recently Played Grid (#181818, 6dp radius, flush 56dp square artwork, #1DB954 Play icon)
        item(key = "home_quick_picks_grid") {
            if (uiState.isLoadingFeed && gridTiles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = SpotifyGreen,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(28.dp),
                    )
                }
            } else if (gridTiles.isEmpty()) {
                Surface(
                    color = SpotifySurfaceCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, SpotifyHairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenSearchTab),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Explore music on Search",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = SpotifyTextPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Tap to search songs, artists, albums, and curated mixes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SpotifyTextSecondary,
                            )
                        }
                        IconButton(onClick = onRefreshFeed) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.action_refresh_quick_picks),
                                tint = SpotifyTextSecondary,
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
                }
            }
        }

        // 4. 2-Column Made For You (Daily Mixes) Cards (8dp radius, 14dp padding, square artwork + bottom-right #1DB954 Play FAB)
        if (dailyMixes.isNotEmpty()) {
            item(key = "home_daily_mixes_grid") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.section_daily_mixes),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = SpotifyTextPrimary,
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.testTag("home_daily_mixes_row"),
                    ) {
                        dailyMixes.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                pair.forEach { mix ->
                                    MadeForYouGridCard(
                                        mix = mix,
                                        isActive = mix.tracks.any { it.mediaId == activeMediaId },
                                        onClick = {
                                            if (mix.tracks.isNotEmpty()) {
                                                onPlayLocalTracks(mix.tracks, 0)
                                            }
                                        },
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

        // 5. Horizontal "Jump Back In" Snap Carousel
        val jumpBackDisplayTracks = if (jumpBackInTracks.isNotEmpty()) {
            jumpBackInTracks
        } else {
            feedQuickPicks.take(8).map { it.toAudioTrackPreview(TrackSource.QUICK_PICKS) }
        }
        if (jumpBackDisplayTracks.isNotEmpty()) {
            item(key = "home_jump_back_in_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.section_jump_back_in),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = SpotifyTextPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    LazyRow(
                        state = jumpBackRowState,
                        flingBehavior = jumpBackSnapFling,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.testTag("home_jump_back_in_row"),
                    ) {
                        itemsIndexed(jumpBackDisplayTracks, key = { idx, t -> "jbi_${idx}_${t.mediaId}" }) { idx, track ->
                            SpotifySquareMediaCard(
                                title = track.title,
                                subtitle = track.artist,
                                artworkUrl = if (dataSaverEnabled) null else track.artworkUri,
                                isActive = track.mediaId == activeMediaId,
                                onClick = {
                                    if (jumpBackInTracks.isNotEmpty()) {
                                        onPlayLocalTracks(jumpBackInTracks, idx)
                                    } else {
                                        onPlayOnlineTrackList(feedQuickPicks, idx, TrackSource.QUICK_PICKS)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        // 6. Direct Music Rewind Recap Banner on All tab
        if (selectedChip == HomeFilterChip.ALL) {
            item(key = "home_rewind_entry_card") {
                Surface(
                    color = SpotifySurfaceCard,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SpotifyHairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenRewind)
                        .testTag("home_rewind_card"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        SpotifyGreen.copy(alpha = 0.14f),
                                        SpotifySurfaceCard,
                                    ),
                                ),
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(SpotifyGreen.copy(alpha = 0.20f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = SpotifyGreen,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.rewind_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = SpotifyTextPrimary,
                            )
                            Text(
                                text = if (dailyStreak > 0) {
                                    "$dailyStreak-day streak • Tap for your listening recap & top mix"
                                } else {
                                    "See your listening recap, top artists & personal mix"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = SpotifyTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Open Music Rewind",
                            tint = SpotifyTextMuted,
                        )
                    }
                }
            }
        }

        // 7. "Picked for you" Single Wide Featured Card
        if (featuredTrack != null) {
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
                        color = SpotifyTextPrimary,
                    )

                    Surface(
                        color = SpotifySurfaceCard,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SpotifyHairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPlayOnlineTrack(featuredTrack, TrackSource.QUICK_PICKS) }
                            .testTag("home_picked_for_you_card"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TrackArtwork(
                                artworkUri = featuredTrack.thumbnailUrl,
                                modifier = Modifier.size(112.dp),
                                shape = RoundedCornerShape(8.dp),
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = featuredTrack.album?.takeIf { it.isNotBlank() && !it.equals("YouTube Music", true) }
                                        ?: "Single • Picked For You",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SpotifyTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = featuredTrack.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = SpotifyTextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = featuredTrack.artists.joinToString(", ").ifBlank { "Featured Artist" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SpotifyTextSecondary,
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
                                            onClick = {
                                                if (onOpenTrackOptions != null) {
                                                    onOpenTrackOptions(featuredTrack.toAudioTrackPreview(TrackSource.QUICK_PICKS))
                                                } else {
                                                    menuExpanded = true
                                                }
                                            },
                                            modifier = Modifier
                                                .size(36.dp)
                                                .testTag("home_featured_menu_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MoreVert,
                                                contentDescription = stringResource(R.string.cd_track_options),
                                                tint = SpotifyTextSecondary,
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
                                            .background(SpotifyGreen)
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

        // 8. "New releases for you" Horizontal Carousel
        if (newReleaseTracks.isNotEmpty()) {
            item(key = "home_new_releases_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.section_new_releases_for_you),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = SpotifyTextPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(newReleaseTracks, key = { idx, t -> "nr_${idx}_${t.mediaId}" }) { idx, track ->
                            SpotifySquareMediaCard(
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

        // 9. Albums Carousel
        if (featuredAlbums.isNotEmpty()) {
            item(key = "home_albums_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Albums for you",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = SpotifyTextPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(featuredAlbums, key = { "hal_${it.browseId}" }) { album ->
                            SpotifySquareMediaCard(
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

        // 10. Curated Playlists Carousel
        if (featuredPlaylists.isNotEmpty()) {
            item(key = "home_playlists_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Curated playlists",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = SpotifyTextPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(featuredPlaylists, key = { "hpl_${it.browseId}" }) { playlist ->
                            SpotifySquareMediaCard(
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
}

/**
 * 2-column compact Recently Played tile (#181818, 6dp radius, flush 56dp square artwork on left +
 * bold title + circular #1DB954 Play icon).
 */
@Composable
private fun CompactQuickPickCard(
    tile: QuickPickTile,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = SpotifySurfaceCard,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, SpotifyHairlineBorder),
        modifier = modifier
            .height(56.dp)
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
                    modifier = Modifier.size(56.dp),
                    shape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(Color(0xFF4F46E5), SpotifyGreen),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            Text(
                text = tile.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                ),
                color = if (tile.isPlaying) SpotifyGreen else SpotifyTextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (tile.isDownloaded) {
                Icon(
                    imageVector = Icons.Rounded.DownloadDone,
                    contentDescription = "Downloaded",
                    tint = SpotifyGreen,
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(13.dp),
                )
            }

            Box(
                modifier = Modifier
                    .padding(end = 8.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(SpotifyGreen),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.cd_play),
                    tint = Color.Black,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * 2-column Made For You (Daily Mix) card: #181818 surface, 8dp radius, 14dp inner padding,
 * square artwork with bottom-right #1DB954 circular Play FAB.
 */
@Composable
private fun MadeForYouGridCard(
    mix: DailyMix,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = Color(mix.accentHex)
    Surface(
        color = SpotifySurfaceCard,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, SpotifyHairlineBorder),
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag("home_daily_mix_${mix.number}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(accent.copy(alpha = 0.85f), SpotifyCanvas),
                        ),
                    ),
            ) {
                if (!mix.coverArtworkUri.isNullOrBlank()) {
                    TrackArtwork(
                        artworkUri = mix.coverArtworkUri,
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(6.dp),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.52f),
                                    ),
                                ),
                            ),
                    )
                }

                Surface(
                    color = accent,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                ) {
                    Text(
                        text = "0${mix.number}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = Color.Black,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                // Bottom-right #1DB954 Play FAB
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(40.dp)
                        .shadow(8.dp, CircleShape)
                        .clip(CircleShape)
                        .background(SpotifyGreen),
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

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = mix.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isActive) SpotifyGreen else SpotifyTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${mix.tracks.size} tracks • ${mix.subtitle}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SpotifyTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * High-craft Spotify square card (#181818, 8dp radius, 12dp padding, bottom-right #1DB954 Play FAB)
 * used in Jump Back In snap carousel, New Releases, Albums, and Curated Playlists.
 */
@Composable
private fun SpotifySquareMediaCard(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    isActive: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        color = SpotifySurfaceCard,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, SpotifyHairlineBorder),
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
            ) {
                TrackArtwork(
                    artworkUri = artworkUrl,
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(6.dp),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(36.dp)
                        .shadow(6.dp, CircleShape)
                        .clip(CircleShape)
                        .background(SpotifyGreen),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play),
                        tint = Color.Black,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isActive) SpotifyGreen else SpotifyTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = SpotifyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
