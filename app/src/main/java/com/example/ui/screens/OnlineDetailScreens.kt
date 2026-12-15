package com.example.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cubicmusic.innertube.InnertubeAlbumSummary
import com.cubicmusic.innertube.InnertubeTrack
import com.example.R
import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.DownloadStatus
import com.example.playback.ActiveDownloadState
import com.example.ui.OnlineCollectionType
import com.example.ui.OnlineCollectionUiState
import com.example.ui.components.BulkLikeProgress
import com.example.ui.components.DownloadDropdownMenuItem
import com.example.ui.components.HeartPlusActionButton
import com.example.ui.components.TrackArtwork
import com.example.ui.components.TrackDownloadVisualState
import com.example.ui.components.formatDurationMs
import com.example.ui.components.resolveTrackDownloadState
import com.example.ui.theme.ArtworkPaletteColors
import com.example.ui.theme.ArtworkPaletteExtractor

private enum class ArtistPageTab(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ABOUT("About"),
    MORE_LIKE_THIS("More like this"),
}

@Composable
fun OnlineCollectionDetailView(
    collection: OnlineCollectionUiState,
    activeMediaId: String?,
    resolvingMediaId: String?,
    relatedTracks: List<InnertubeTrack> = emptyList(),
    activeDownloads: Map<String, ActiveDownloadState> = emptyMap(),
    downloadEntries: Map<String, DownloadEntryEntity> = emptyMap(),
    isDownloadsPaused: Boolean = false,
    followedArtistIds: Set<String> = emptySet(),
    onToggleFollowArtist: (String, String?) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    onPlayTrackList: (List<InnertubeTrack>, Int) -> Unit,
    onPlayNext: (InnertubeTrack) -> Unit,
    onStartRadio: (InnertubeTrack) -> Unit,
    onDownloadTrack: (InnertubeTrack) -> Unit,
    onRemoveDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDownloadCollection: () -> Unit,
    onPauseDownloads: () -> Unit,
    onResumeDownloads: () -> Unit,
    onCancelCollectionDownloads: (Collection<String>) -> Unit,
    onRemoveAllCollectionDownloads: (Collection<String>) -> Unit,
    onOpenAlbum: (InnertubeAlbumSummary) -> Unit,
    favoriteMediaIds: Set<String> = emptySet(),
    bulkLikeProgress: BulkLikeProgress? = null,
    onBulkLikeTracks: (List<AudioTrack>) -> Unit = {},
    onOpenTrackOptions: ((AudioTrack) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    BackHandler { onBack() }

    if (collection.type == OnlineCollectionType.ARTIST) {
        OnlineArtistPageView(
            collection = collection,
            activeMediaId = activeMediaId,
            resolvingMediaId = resolvingMediaId,
            relatedTracks = relatedTracks,
            activeDownloads = activeDownloads,
            downloadEntries = downloadEntries,
            followedArtistIds = followedArtistIds,
            onToggleFollowArtist = onToggleFollowArtist,
            onBack = onBack,
            onPlayTrackList = onPlayTrackList,
            onPlayNext = onPlayNext,
            onStartRadio = onStartRadio,
            onDownloadTrack = onDownloadTrack,
            onRemoveDownload = onRemoveDownload,
            onCancelDownload = onCancelDownload,
            onOpenAlbum = onOpenAlbum,
            onOpenTrackOptions = onOpenTrackOptions,
            modifier = modifier,
        )
    } else {
        OnlineAlbumOrPlaylistDetailView(
            collection = collection,
            activeMediaId = activeMediaId,
            resolvingMediaId = resolvingMediaId,
            activeDownloads = activeDownloads,
            downloadEntries = downloadEntries,
            isDownloadsPaused = isDownloadsPaused,
            onBack = onBack,
            onPlayTrackList = onPlayTrackList,
            onPlayNext = onPlayNext,
            onStartRadio = onStartRadio,
            onDownloadTrack = onDownloadTrack,
            onRemoveDownload = onRemoveDownload,
            onCancelDownload = onCancelDownload,
            onDownloadCollection = onDownloadCollection,
            onPauseDownloads = onPauseDownloads,
            onResumeDownloads = onResumeDownloads,
            onCancelCollectionDownloads = onCancelCollectionDownloads,
            onRemoveAllCollectionDownloads = onRemoveAllCollectionDownloads,
            favoriteMediaIds = favoriteMediaIds,
            bulkLikeProgress = bulkLikeProgress,
            onBulkLikeTracks = onBulkLikeTracks,
            onOpenTrackOptions = onOpenTrackOptions,
            modifier = modifier,
        )
    }
}

@Composable
private fun OnlineAlbumOrPlaylistDetailView(
    collection: OnlineCollectionUiState,
    activeMediaId: String?,
    resolvingMediaId: String?,
    activeDownloads: Map<String, ActiveDownloadState>,
    downloadEntries: Map<String, DownloadEntryEntity>,
    isDownloadsPaused: Boolean,
    onBack: () -> Unit,
    onPlayTrackList: (List<InnertubeTrack>, Int) -> Unit,
    onPlayNext: (InnertubeTrack) -> Unit,
    onStartRadio: (InnertubeTrack) -> Unit,
    onDownloadTrack: (InnertubeTrack) -> Unit,
    onRemoveDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDownloadCollection: () -> Unit,
    onPauseDownloads: () -> Unit,
    onResumeDownloads: () -> Unit,
    onCancelCollectionDownloads: (Collection<String>) -> Unit,
    onRemoveAllCollectionDownloads: (Collection<String>) -> Unit,
    favoriteMediaIds: Set<String> = emptySet(),
    bulkLikeProgress: BulkLikeProgress? = null,
    onBulkLikeTracks: (List<AudioTrack>) -> Unit = {},
    onOpenTrackOptions: ((AudioTrack) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bgColor = MaterialTheme.colorScheme.background
    var palette by remember(collection.artworkUrl) { mutableStateOf<ArtworkPaletteColors?>(null) }
    var isSavedInLibrary by rememberSaveable(collection.browseId) { mutableStateOf(false) }
    var headerMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(collection.artworkUrl) {
        palette = ArtworkPaletteExtractor.extract(context, collection.artworkUrl)
    }

    val gradientTop = remember(palette, bgColor) {
        val base = palette?.containerTint ?: palette?.primary ?: Color(0xFF2E3B4E)
        lerp(bgColor, base, 0.72f)
    }

    val trackIds = remember(collection.tracks) { collection.tracks.map { it.mediaId } }
    val downloadedCount = trackIds.count { downloadEntries[it]?.status == DownloadStatus.COMPLETED }
    val activeForCollection = trackIds.mapNotNull { activeDownloads[it] }
    val hasActiveDownloads = activeForCollection.isNotEmpty()
    val allDownloaded = trackIds.isNotEmpty() && downloadedCount == trackIds.size

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("online_collection_detail_screen"),
        contentPadding = PaddingValues(bottom = 128.dp),
    ) {
        // Artwork-derived gradient top header + centered 200.dp cover art + info & action row
        item(key = "collection_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(gradientTop, lerp(gradientTop, bgColor, 0.55f), bgColor),
                        ),
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Back arrow
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("online_collection_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // Centered large square cover art (200.dp)
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        TrackArtwork(
                            artworkUri = collection.artworkUrl ?: collection.tracks.firstOrNull()?.thumbnailUrl,
                            modifier = Modifier
                                .size(204.dp)
                                .shadow(18.dp, RoundedCornerShape(8.dp), clip = false),
                            shape = RoundedCornerShape(8.dp),
                        )
                    }

                    Spacer(Modifier.height(22.dp))

                    // Left-aligned bold title + creator + metadata line
                    Text(
                        text = collection.title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (collection.subtitle.isNotBlank()) {
                        Text(
                            text = collection.subtitle,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(
                        text = "${collection.type.label} • ${collection.tracks.size} tracks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(14.dp))

                    // Action Row: Left (Download, Save/Favorite, More) | Right (Shuffle, Large Play)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    if (allDownloaded) {
                                        onRemoveAllCollectionDownloads(trackIds)
                                    } else if (hasActiveDownloads) {
                                        if (isDownloadsPaused) onResumeDownloads() else onPauseDownloads()
                                    } else {
                                        onDownloadCollection()
                                    }
                                },
                                enabled = collection.tracks.isNotEmpty(),
                                modifier = Modifier.testTag("download_playlist_button"),
                            ) {
                                when {
                                    allDownloaded -> Icon(
                                        imageVector = Icons.Rounded.DownloadDone,
                                        contentDescription = stringResource(R.string.action_remove_all_downloads),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp),
                                    )
                                    hasActiveDownloads -> CircularProgressIndicator(
                                        progress = {
                                            val pct = (downloadedCount.toFloat() / trackIds.size.coerceAtLeast(1))
                                                .coerceIn(0.08f, 1f)
                                            pct
                                        },
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    else -> Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = stringResource(R.string.action_download_playlist),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }

                            HeartPlusActionButton(
                                tracks = remember(collection.tracks, collection.title) {
                                    collection.tracks.map { yt ->
                                        AudioTrack(
                                            mediaId = yt.mediaId,
                                            uri = "ytm://${yt.mediaId}",
                                            title = yt.title,
                                            artist = yt.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                                            album = yt.album ?: collection.title,
                                            durationMs = yt.durationMs,
                                            artworkUri = yt.thumbnailUrl,
                                            source = TrackSource.PLAYLIST,
                                        )
                                    }
                                },
                                favoriteMediaIds = favoriteMediaIds,
                                bulkLikeProgress = bulkLikeProgress,
                                onConfirmBulkLike = onBulkLikeTracks,
                                compact = true,
                                testTag = "online_collection_heart_plus_button",
                            )

                            IconButton(
                                onClick = { isSavedInLibrary = !isSavedInLibrary },
                                modifier = Modifier.testTag("online_collection_save_button"),
                            ) {
                                Icon(
                                    imageVector = if (isSavedInLibrary) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                                    contentDescription = if (isSavedInLibrary) "Saved" else "Add to library",
                                    tint = if (isSavedInLibrary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            }

                            Box {
                                IconButton(
                                    onClick = { headerMenuExpanded = true },
                                    modifier = Modifier.testTag("online_collection_more_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = stringResource(R.string.action_more),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = headerMenuExpanded,
                                    onDismissRequest = { headerMenuExpanded = false },
                                ) {
                                    if (collection.tracks.isNotEmpty() && !allDownloaded) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_download_playlist)) },
                                            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                                            onClick = {
                                                headerMenuExpanded = false
                                                onDownloadCollection()
                                            },
                                        )
                                    }
                                    if (downloadedCount > 0) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_remove_all_downloads)) },
                                            leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null) },
                                            onClick = {
                                                headerMenuExpanded = false
                                                onRemoveAllCollectionDownloads(trackIds)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_share)) },
                                        leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                        onClick = {
                                            headerMenuExpanded = false
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(
                                                    Intent.EXTRA_TEXT,
                                                    "Check out ${collection.title} (${collection.subtitle}) on Music Stream Pro",
                                                )
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(shareIntent, "Share"))
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    if (collection.tracks.isNotEmpty()) {
                                        onPlayTrackList(collection.tracks.shuffled(), 0)
                                    }
                                },
                                enabled = collection.tracks.isNotEmpty(),
                                modifier = Modifier.testTag("online_collection_shuffle_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = stringResource(R.string.action_shuffle_all),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .clickable(enabled = collection.tracks.isNotEmpty()) {
                                        onPlayTrackList(collection.tracks, 0)
                                    }
                                    .testTag("online_collection_play_all_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.action_play_all),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                        }
                    }

                    // Compact download banner only when actively downloading or partially downloaded
                    if (hasActiveDownloads) {
                        Spacer(Modifier.height(10.dp))
                        val activeAvg = activeForCollection.sumOf { it.progressPercent } / (trackIds.size.coerceAtLeast(1) * 100f)
                        val progress = ((downloadedCount.toFloat() / trackIds.size.coerceAtLeast(1)) + activeAvg).coerceIn(0f, 1f)
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("playlist_download_progress_banner"),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (isDownloadsPaused) {
                                            "Paused • $downloadedCount / ${trackIds.size}"
                                        } else {
                                            "Downloading $downloadedCount / ${trackIds.size}"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Row {
                                        TextButton(
                                            onClick = { if (isDownloadsPaused) onResumeDownloads() else onPauseDownloads() },
                                            modifier = Modifier.testTag("playlist_download_pause_resume_button"),
                                        ) {
                                            Text(stringResource(if (isDownloadsPaused) R.string.action_resume else R.string.action_pause))
                                        }
                                        TextButton(
                                            onClick = { onCancelCollectionDownloads(trackIds) },
                                            modifier = Modifier.testTag("playlist_download_cancel_button"),
                                        ) {
                                            Text(stringResource(R.string.action_cancel))
                                        }
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (collection.isLoading) {
            item(key = "collection_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
        } else if (collection.errorMessage != null && collection.tracks.isEmpty()) {
            item(key = "collection_error") {
                Text(
                    text = collection.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                )
            }
        } else {
            itemsIndexed(collection.tracks, key = { idx, t -> "oc_${idx}_${t.mediaId}" }) { idx, track ->
                BorderlessOnlineTrackRow(
                    track = track,
                    isActive = track.mediaId == activeMediaId,
                    isResolving = resolvingMediaId == track.mediaId,
                    showArtwork = collection.type == OnlineCollectionType.PLAYLIST,
                    downloadState = resolveTrackDownloadState(track.mediaId, activeDownloads, downloadEntries),
                    onClick = { onPlayTrackList(collection.tracks, idx) },
                    onPlayNext = { onPlayNext(track) },
                    onStartRadio = { onStartRadio(track) },
                    onDownload = { onDownloadTrack(track) },
                    onRemoveDownload = { onRemoveDownload(track.mediaId) },
                    onCancelDownload = { onCancelDownload(track.mediaId) },
                    onOpenTrackOptions = onOpenTrackOptions?.let { opener ->
                        { opener(track.toAudioTrackPreview(TrackSource.PLAYLIST)) }
                    },
                )
            }
        }
    }
}

@Composable
private fun OnlineArtistPageView(
    collection: OnlineCollectionUiState,
    activeMediaId: String?,
    resolvingMediaId: String?,
    relatedTracks: List<InnertubeTrack>,
    activeDownloads: Map<String, ActiveDownloadState>,
    downloadEntries: Map<String, DownloadEntryEntity>,
    followedArtistIds: Set<String>,
    onToggleFollowArtist: (String, String?) -> Unit,
    onBack: () -> Unit,
    onPlayTrackList: (List<InnertubeTrack>, Int) -> Unit,
    onPlayNext: (InnertubeTrack) -> Unit,
    onStartRadio: (InnertubeTrack) -> Unit,
    onDownloadTrack: (InnertubeTrack) -> Unit,
    onRemoveDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onOpenAlbum: (InnertubeAlbumSummary) -> Unit,
    onOpenTrackOptions: ((AudioTrack) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bgColor = MaterialTheme.colorScheme.background
    var palette by remember(collection.artworkUrl) { mutableStateOf<ArtworkPaletteColors?>(null) }
    val isFollowing = followedArtistIds.contains(collection.browseId)
    var notificationsOn by rememberSaveable(collection.browseId) { mutableStateOf(false) }
    var selectedTab by rememberSaveable(collection.browseId) { mutableStateOf(ArtistPageTab.SONGS) }

    LaunchedEffect(collection.artworkUrl) {
        palette = ArtworkPaletteExtractor.extract(context, collection.artworkUrl)
    }

    val gradientTop = remember(palette, bgColor) {
        val base = palette?.containerTint ?: palette?.primary ?: Color(0xFF3A2D4C)
        lerp(bgColor, base, 0.72f)
    }

    val featuredAlbum = collection.albums.firstOrNull()
    val featuredTrack = collection.tracks.firstOrNull()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("online_artist_page"),
        contentPadding = PaddingValues(bottom = 128.dp),
    ) {
        // 1. Artist Top Header (Back arrow, artwork + bold title/subtitle side-by-side, stats, Follow pill, icons)
        item(key = "artist_header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(gradientTop, lerp(gradientTop, bgColor, 0.6f), bgColor),
                        ),
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("online_collection_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        TrackArtwork(
                            artworkUri = collection.artworkUrl ?: collection.tracks.firstOrNull()?.thumbnailUrl,
                            modifier = Modifier
                                .size(92.dp)
                                .shadow(12.dp, CircleShape, clip = false),
                            shape = CircleShape,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = collection.title,
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = collection.subtitle.ifBlank { "${collection.tracks.size} top tracks" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Follow pill + Notification, Share, Play button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                color = if (isFollowing) Color.Transparent else Color.White,
                                border = BorderStroke(
                                    1.dp,
                                    if (isFollowing) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
                                ),
                                shape = CircleShape,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onToggleFollowArtist(collection.browseId, collection.title) }
                                    .testTag("artist_follow_button"),
                            ) {
                                Text(
                                    text = stringResource(if (isFollowing) R.string.action_following else R.string.action_follow),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isFollowing) Color.White else Color.Black,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                                )
                            }

                            IconButton(
                                onClick = { notificationsOn = !notificationsOn },
                                modifier = Modifier.testTag("artist_notifications_button"),
                            ) {
                                Icon(
                                    imageVector = if (notificationsOn) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                                    contentDescription = "Artist notifications",
                                    tint = if (notificationsOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            IconButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "Listen to ${collection.title} on Music Stream Pro")
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, "Share artist"))
                                    }
                                },
                                modifier = Modifier.testTag("artist_share_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = stringResource(R.string.action_share),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable(enabled = collection.tracks.isNotEmpty()) {
                                    onPlayTrackList(collection.tracks, 0)
                                }
                                .testTag("artist_play_all_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.action_play_all),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
            }
        }

        // 2. Featured Release Card with inline play button
        if (featuredAlbum != null || featuredTrack != null) {
            item(key = "artist_featured_release") {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            if (featuredAlbum != null) {
                                onOpenAlbum(featuredAlbum)
                            } else if (featuredTrack != null) {
                                onPlayTrackList(collection.tracks, 0)
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackArtwork(
                            artworkUri = featuredAlbum?.thumbnailUrl ?: featuredTrack?.thumbnailUrl,
                            modifier = Modifier.size(64.dp),
                            shape = RoundedCornerShape(8.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (featuredAlbum != null) "FEATURED RELEASE" else "POPULAR TRACK",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = featuredAlbum?.title ?: featuredTrack?.title.orEmpty(),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = featuredAlbum?.year ?: featuredTrack?.album ?: collection.title,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .clickable {
                                    if (collection.tracks.isNotEmpty()) {
                                        onPlayTrackList(collection.tracks, 0)
                                    } else if (featuredAlbum != null) {
                                        onOpenAlbum(featuredAlbum)
                                    }
                                },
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

        // 3. Underlined Tab Switcher (Songs, Albums, About, More like this)
        item(key = "artist_tabs") {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    ArtistPageTab.entries.forEach { tab ->
                        val active = selectedTab == tab
                        Column(
                            modifier = Modifier
                                .clickable { selectedTab = tab }
                                .testTag("artist_tab_${tab.name.lowercase()}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .width(if (active) 28.dp else 0.dp)
                                    .height(2.5.dp)
                                    .clip(CircleShape)
                                    .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent),
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }

        // 4. Tab Content
        if (collection.isLoading) {
            item(key = "artist_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
        } else {
            when (selectedTab) {
                ArtistPageTab.SONGS -> {
                    if (collection.tracks.isEmpty()) {
                        item(key = "artist_no_songs") {
                            Text(
                                text = "No top songs available right now.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                    } else {
                        itemsIndexed(collection.tracks, key = { idx, t -> "as_${idx}_${t.mediaId}" }) { idx, track ->
                            BorderlessOnlineTrackRow(
                                track = track,
                                isActive = track.mediaId == activeMediaId,
                                isResolving = resolvingMediaId == track.mediaId,
                                showArtwork = true,
                                downloadState = resolveTrackDownloadState(track.mediaId, activeDownloads, downloadEntries),
                                onClick = { onPlayTrackList(collection.tracks, idx) },
                                onPlayNext = { onPlayNext(track) },
                                onStartRadio = { onStartRadio(track) },
                                onDownload = { onDownloadTrack(track) },
                                onRemoveDownload = { onRemoveDownload(track.mediaId) },
                                onCancelDownload = { onCancelDownload(track.mediaId) },
                                onOpenTrackOptions = onOpenTrackOptions?.let { opener ->
                                    { opener(track.toAudioTrackPreview(TrackSource.ALBUM)) }
                                },
                            )
                        }
                    }
                }
                ArtistPageTab.ALBUMS -> {
                    if (collection.albums.isEmpty()) {
                        item(key = "artist_no_albums") {
                            Text(
                                text = "No albums listed for this artist.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                    } else {
                        items(collection.albums, key = { "aa_${it.browseId}" }) { album ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenAlbum(album) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TrackArtwork(
                                    artworkUri = album.thumbnailUrl,
                                    modifier = Modifier.size(58.dp),
                                    shape = RoundedCornerShape(6.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = album.title,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = listOfNotNull("Album", album.year).joinToString(" • "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Open album",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                ArtistPageTab.ABOUT -> {
                    item(key = "artist_about") {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = collection.title,
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                                Text(
                                    text = collection.subtitle.ifBlank { "Verified Artist" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "${collection.tracks.size} featured tracks • ${collection.albums.size} releases available for instant streaming and offline download.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                ArtistPageTab.MORE_LIKE_THIS -> {
                    val suggestions = relatedTracks.filter { r ->
                        collection.tracks.none { it.mediaId == r.mediaId }
                    }.take(10)
                    if (suggestions.isEmpty()) {
                        item(key = "artist_more_empty") {
                            Text(
                                text = "Start Artist Radio from any song to discover similar artists.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                    } else {
                        itemsIndexed(suggestions, key = { idx, t -> "am_${idx}_${t.mediaId}" }) { idx, track ->
                            BorderlessOnlineTrackRow(
                                track = track,
                                isActive = track.mediaId == activeMediaId,
                                isResolving = resolvingMediaId == track.mediaId,
                                showArtwork = true,
                                downloadState = resolveTrackDownloadState(track.mediaId, activeDownloads, downloadEntries),
                                onClick = { onPlayTrackList(suggestions, idx) },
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
            }
        }
    }
}

fun InnertubeTrack.toAudioTrackPreview(source: TrackSource = TrackSource.SEARCH): AudioTrack = AudioTrack(
    mediaId = mediaId,
    uri = "https://music.youtube.com/watch?v=$mediaId",
    title = title,
    artist = artists.joinToString(", ").ifBlank { "Unknown Artist" },
    album = album ?: "YouTube Music",
    durationMs = durationMs,
    artworkUri = thumbnailUrl,
    source = source,
)

@Composable
fun BorderlessOnlineTrackRow(
    track: InnertubeTrack,
    isActive: Boolean,
    isResolving: Boolean,
    showArtwork: Boolean,
    downloadState: TrackDownloadVisualState,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onStartRadio: () -> Unit,
    onDownload: () -> Unit,
    onRemoveDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenTrackOptions: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var menuExpanded by remember(track.mediaId) { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 9.dp, bottom = 9.dp)
            .testTag("online_track_row_${track.mediaId}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showArtwork) {
            TrackArtwork(
                artworkUri = track.thumbnailUrl,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(6.dp),
            )
            Spacer(Modifier.width(12.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (isActive) MaterialTheme.colorScheme.primary else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                when (downloadState) {
                    is TrackDownloadVisualState.Downloading -> CircularProgressIndicator(
                        progress = { (downloadState.percent / 100f).coerceIn(0.08f, 1f) },
                        strokeWidth = 1.8.dp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    is TrackDownloadVisualState.Queued -> Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = "Queued for download",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    is TrackDownloadVisualState.Paused -> Icon(
                        imageVector = Icons.Rounded.PauseCircleOutline,
                        contentDescription = "Download paused",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(13.dp),
                    )
                    is TrackDownloadVisualState.Downloaded -> Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = "Downloaded",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    is TrackDownloadVisualState.Failed -> Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Download failed",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(13.dp),
                    )
                    is TrackDownloadVisualState.NotDownloaded -> Unit
                }
                Text(
                    text = track.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (isResolving) {
            CircularProgressIndicator(
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .size(18.dp),
            )
        } else if (track.durationMs > 0L) {
            Text(
                text = formatDurationMs(track.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = 2.dp),
            )
        }

        Box {
            IconButton(
                onClick = {
                    if (onOpenTrackOptions != null) {
                        onOpenTrackOptions()
                    } else {
                        menuExpanded = true
                    }
                },
                modifier = Modifier.testTag("online_track_menu_${track.mediaId}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.cd_track_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DownloadDropdownMenuItem(
                    state = downloadState,
                    onDismissMenu = { menuExpanded = false },
                    onDownload = onDownload,
                    onRemove = onRemoveDownload,
                    onCancel = onCancelDownload,
                    testTag = "online_track_download_${track.mediaId}",
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_play_next)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_start_radio)) },
                    leadingIcon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onStartRadio()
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
                                "Listen to ${track.title} by ${track.artists.joinToString(", ")}",
                            )
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(shareIntent, "Share track"))
                        }
                    },
                )
            }
        }
    }
}
