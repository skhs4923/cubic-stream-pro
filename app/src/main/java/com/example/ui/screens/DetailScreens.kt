package com.example.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.alpha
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
import com.example.R
import com.example.data.AudioTrack
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.DownloadStatus
import com.example.data.db.entities.PlaylistEntity
import com.example.data.db.entities.SongEntity
import com.example.playback.ActiveDownloadState
import com.example.ui.components.BulkLikeProgress
import com.example.ui.components.DownloadDropdownMenuItem
import com.example.ui.components.HeartPlusActionButton
import com.example.ui.components.PlaylistCoverArtwork
import com.example.ui.components.PlaylistDetailsEditorDialog
import com.example.ui.components.SwipeableTrackRow
import com.example.ui.components.TrackArtwork
import com.example.ui.components.TrackDownloadVisualState
import com.example.ui.components.TrackOptionsRequest
import com.example.ui.components.formatDurationMs
import com.example.ui.components.formatTotalDuration
import com.example.ui.components.resolveTrackDownloadState
import com.example.ui.theme.ArtworkPaletteColors
import com.example.ui.theme.ArtworkPaletteExtractor

sealed interface DetailDestination {
    data class PlaylistDetail(
        val playlistId: Long,
        val playlistName: String,
    ) : DetailDestination

    data class AlbumDetail(
        val albumName: String,
        val artistName: String,
        val artworkUri: String?,
    ) : DetailDestination

    data class ArtistDetail(
        val artistName: String,
        val artworkUri: String?,
    ) : DetailDestination
}

private enum class LocalArtistTab(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ABOUT("About"),
}

@Composable
fun CubicDetailScreen(
    destination: DetailDestination,
    tracks: List<SongEntity>,
    activeMediaId: String?,
    activeDownloads: Map<String, ActiveDownloadState> = emptyMap(),
    downloadEntries: Map<String, DownloadEntryEntity> = emptyMap(),
    isDownloadsPaused: Boolean = false,
    onBack: () -> Unit,
    onPlayTracks: (List<AudioTrack>, Int) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onRemoveFromPlaylist: (Long, String) -> Unit,
    onOpenAlbum: (String, String, String?) -> Unit,
    onDownloadTrack: (AudioTrack) -> Unit = {},
    onRemoveDownload: (String) -> Unit = {},
    onCancelDownload: (String) -> Unit = {},
    onDownloadPlaylist: (List<SongEntity>) -> Unit = {},
    onPauseDownloads: () -> Unit = {},
    onResumeDownloads: () -> Unit = {},
    onCancelPlaylistDownloads: (Collection<String>) -> Unit = {},
    onRemoveAllPlaylistDownloads: (Collection<String>) -> Unit = {},
    followedArtistIds: Set<String> = emptySet(),
    onToggleFollowArtist: (String, String?) -> Unit = { _, _ -> },
    favoriteMediaIds: Set<String> = emptySet(),
    bulkLikeProgress: BulkLikeProgress? = null,
    onBulkLikeTracks: (List<AudioTrack>) -> Unit = {},
    onStartSongRadio: (AudioTrack) -> Unit = {},
    onAddToQueue: (AudioTrack) -> Unit = {},
    onExportPlaylistM3u: (Long, String) -> Unit = { _, _ -> },
    onExportPlaylistJson: (Long, String) -> Unit = { _, _ -> },
    hiddenMediaIds: Set<String> = emptySet(),
    playlistEntity: PlaylistEntity? = null,
    onUpdatePlaylistDetails: (Long, String, String?, Uri?, Boolean) -> Unit = { _, _, _, _, _ -> },
    onPlayPlaylistTrack: ((Long, List<SongEntity>, Int) -> Unit)? = null,
    onOpenTrackOptions: ((TrackOptionsRequest) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    BackHandler { onBack() }

    if (destination is DetailDestination.ArtistDetail) {
        LocalArtistDetailPage(
            destination = destination,
            tracks = tracks,
            activeMediaId = activeMediaId,
            activeDownloads = activeDownloads,
            downloadEntries = downloadEntries,
            followedArtistIds = followedArtistIds,
            onToggleFollowArtist = onToggleFollowArtist,
            onBack = onBack,
            onPlayTracks = onPlayTracks,
            onToggleFavorite = onToggleFavorite,
            onOpenAlbum = onOpenAlbum,
            onDownloadTrack = onDownloadTrack,
            onRemoveDownload = onRemoveDownload,
            onCancelDownload = onCancelDownload,
            onStartSongRadio = onStartSongRadio,
            onOpenTrackOptions = onOpenTrackOptions,
            modifier = modifier,
        )
        return
    }

    val context = LocalContext.current
    val bgColor = MaterialTheme.colorScheme.background
    val heroTitle = when (destination) {
        is DetailDestination.PlaylistDetail -> playlistEntity?.name ?: destination.playlistName
        is DetailDestination.AlbumDetail -> destination.albumName
        is DetailDestination.ArtistDetail -> destination.artistName
    }
    val playlistDescription = if (destination is DetailDestination.PlaylistDetail) {
        playlistEntity?.description?.trim()?.takeIf { it.isNotEmpty() }
    } else null
    val creatorLine = when (destination) {
        is DetailDestination.PlaylistDetail -> "Your Playlist"
        is DetailDestination.AlbumDetail -> destination.artistName
        is DetailDestination.ArtistDetail -> destination.artistName
    }
    val metadataLine = when (destination) {
        is DetailDestination.PlaylistDetail -> "Playlist • ${tracks.size} tracks • ${formatTotalDuration(tracks.sumOf { it.durationMs })}"
        is DetailDestination.AlbumDetail -> "Album • ${tracks.size} tracks • ${formatTotalDuration(tracks.sumOf { it.durationMs })}"
        is DetailDestination.ArtistDetail -> "Artist • ${tracks.size} tracks"
    }
    val collageArtworkUris = remember(tracks) {
        tracks.mapNotNull { it.toAudioTrack().artworkUri }.filter { it.isNotBlank() }.distinct().take(4)
    }
    val heroArtwork = when (destination) {
        is DetailDestination.PlaylistDetail -> playlistEntity?.artworkPath?.takeIf { it.isNotBlank() }
            ?: collageArtworkUris.firstOrNull()
        is DetailDestination.AlbumDetail -> destination.artworkUri ?: tracks.firstOrNull()?.toAudioTrack()?.artworkUri
        is DetailDestination.ArtistDetail -> destination.artworkUri ?: tracks.firstOrNull()?.toAudioTrack()?.artworkUri
    }

    var palette by remember(heroArtwork) { mutableStateOf<ArtworkPaletteColors?>(null) }
    LaunchedEffect(heroArtwork) {
        palette = ArtworkPaletteExtractor.extract(context, heroArtwork)
    }
    val gradientTop = remember(palette, bgColor) {
        val base = palette?.containerTint ?: palette?.primary ?: Color(0xFF2B3A42)
        lerp(bgColor, base, 0.72f)
    }

    var showEditDetailsDialog by remember { mutableStateOf(false) }
    var headerMenuExpanded by remember { mutableStateOf(false) }

    val onlineTrackIds = remember(tracks) {
        tracks
            .filterNot { it.uri.startsWith("content://") || it.uri.startsWith("file://") || it.uri.startsWith("/") }
            .map { it.mediaId }
    }
    val downloadedCount = onlineTrackIds.count { downloadEntries[it]?.status == DownloadStatus.COMPLETED }
    val activeForCollection = onlineTrackIds.mapNotNull { activeDownloads[it] }
    val hasActiveDownloads = activeForCollection.isNotEmpty()
    val allDownloaded = onlineTrackIds.isNotEmpty() && downloadedCount == onlineTrackIds.size
    val allFavorites = tracks.isNotEmpty() && tracks.all { it.isFavorite }

    if (showEditDetailsDialog && destination is DetailDestination.PlaylistDetail) {
        val editablePlaylist = playlistEntity ?: PlaylistEntity(
            playlistId = destination.playlistId,
            name = heroTitle,
            description = playlistDescription,
            artworkPath = null,
        )
        PlaylistDetailsEditorDialog(
            playlist = editablePlaylist,
            collageArtworkUris = collageArtworkUris,
            onDismiss = { showEditDetailsDialog = false },
            onSave = { newName, newDesc, newCoverUri, resetToCollage ->
                onUpdatePlaylistDetails(
                    destination.playlistId,
                    newName,
                    newDesc,
                    newCoverUri,
                    resetToCollage,
                )
                onRenamePlaylist(destination.playlistId, newName)
                showEditDetailsDialog = false
            },
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("detail_screen"),
        contentPadding = PaddingValues(bottom = 128.dp),
    ) {
        // Artwork-derived gradient header + centered 200.dp cover + info & action row
        item(key = "detail_hero") {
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
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (destination is DetailDestination.PlaylistDetail) {
                            PlaylistCoverArtwork(
                                customArtworkUri = playlistEntity?.artworkPath,
                                collageArtworkUris = collageArtworkUris,
                                modifier = Modifier
                                    .size(204.dp)
                                    .shadow(18.dp, RoundedCornerShape(8.dp), clip = false)
                                    .clickable { showEditDetailsDialog = true }
                                    .testTag("detail_playlist_cover"),
                                shape = RoundedCornerShape(8.dp),
                            )
                        } else {
                            TrackArtwork(
                                artworkUri = heroArtwork,
                                modifier = Modifier
                                    .size(204.dp)
                                    .shadow(18.dp, RoundedCornerShape(8.dp), clip = false),
                                shape = RoundedCornerShape(8.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    Text(
                        text = heroTitle,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!playlistDescription.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = playlistDescription,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("detail_playlist_description"),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = creatorLine,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = metadataLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(14.dp))

                    // Action Row: Download, Favorite, More on left | Shuffle + Large Circular Play on right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (onlineTrackIds.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        if (allDownloaded) {
                                            onRemoveAllPlaylistDownloads(onlineTrackIds)
                                        } else if (hasActiveDownloads) {
                                            if (isDownloadsPaused) onResumeDownloads() else onPauseDownloads()
                                        } else {
                                            onDownloadPlaylist(tracks)
                                        }
                                    },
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
                                            progress = { (downloadedCount.toFloat() / onlineTrackIds.size).coerceIn(0.08f, 1f) },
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
                            }

                            HeartPlusActionButton(
                                tracks = tracks.map(SongEntity::toAudioTrack),
                                favoriteMediaIds = favoriteMediaIds.ifEmpty {
                                    tracks.filter { it.isFavorite }.mapTo(HashSet()) { it.mediaId }
                                },
                                bulkLikeProgress = bulkLikeProgress,
                                onConfirmBulkLike = onBulkLikeTracks,
                                compact = true,
                                testTag = "detail_heart_plus_button",
                            )

                            Box {
                                IconButton(
                                    onClick = { headerMenuExpanded = true },
                                    modifier = Modifier.testTag("detail_more_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = stringResource(R.string.action_more),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                DropdownMenu(
                                    expanded = headerMenuExpanded,
                                    onDismissRequest = { headerMenuExpanded = false },
                                ) {
                                    if (destination is DetailDestination.PlaylistDetail) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_edit_details)) },
                                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                            onClick = {
                                                headerMenuExpanded = false
                                                showEditDetailsDialog = true
                                            },
                                            modifier = Modifier.testTag("detail_edit_playlist_button"),
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_export_m3u)) },
                                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                            onClick = {
                                                headerMenuExpanded = false
                                                onExportPlaylistM3u(destination.playlistId, destination.playlistName)
                                            },
                                            modifier = Modifier.testTag("detail_export_m3u_button"),
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_export_json)) },
                                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                            onClick = {
                                                headerMenuExpanded = false
                                                onExportPlaylistJson(destination.playlistId, destination.playlistName)
                                            },
                                            modifier = Modifier.testTag("detail_export_json_button"),
                                        )
                                    }
                                    if (onlineTrackIds.isNotEmpty() && !allDownloaded) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_download_playlist)) },
                                            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                                            onClick = {
                                                headerMenuExpanded = false
                                                onDownloadPlaylist(tracks)
                                            },
                                        )
                                    }
                                    if (downloadedCount > 0) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.action_remove_all_downloads)) },
                                            leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null) },
                                            onClick = {
                                                headerMenuExpanded = false
                                                onRemoveAllPlaylistDownloads(onlineTrackIds)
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
                                                putExtra(Intent.EXTRA_TEXT, "$heroTitle ($metadataLine)")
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
                            val playableTracks = remember(tracks, hiddenMediaIds, destination) {
                                if (destination is DetailDestination.PlaylistDetail && hiddenMediaIds.isNotEmpty()) {
                                    tracks.filter { it.mediaId !in hiddenMediaIds }
                                } else {
                                    tracks
                                }
                            }
                            IconButton(
                                onClick = {
                                    if (playableTracks.isNotEmpty()) {
                                        onPlayTracks(playableTracks.map(SongEntity::toAudioTrack).shuffled(), 0)
                                    }
                                },
                                enabled = playableTracks.isNotEmpty(),
                                modifier = Modifier.testTag("detail_shuffle_button"),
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
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .clickable(enabled = playableTracks.isNotEmpty()) {
                                        onPlayTracks(playableTracks.map(SongEntity::toAudioTrack), 0)
                                    }
                                    .testTag("detail_play_all_button"),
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

                    // Batch download banner when active
                    if (hasActiveDownloads) {
                        Spacer(Modifier.height(10.dp))
                        val activeAvg = activeForCollection.sumOf { it.progressPercent } / (onlineTrackIds.size.coerceAtLeast(1) * 100f)
                        val progress = ((downloadedCount.toFloat() / onlineTrackIds.size.coerceAtLeast(1)) + activeAvg).coerceIn(0f, 1f)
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
                                            "Paused • $downloadedCount / ${onlineTrackIds.size}"
                                        } else {
                                            "Downloaded $downloadedCount / ${onlineTrackIds.size}"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                    )
                                    Row {
                                        TextButton(
                                            onClick = { if (isDownloadsPaused) onResumeDownloads() else onPauseDownloads() },
                                            modifier = Modifier.testTag("playlist_download_pause_resume_button"),
                                        ) {
                                            Text(stringResource(if (isDownloadsPaused) R.string.action_resume else R.string.action_pause))
                                        }
                                        TextButton(
                                            onClick = { onCancelPlaylistDownloads(onlineTrackIds) },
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

        if (tracks.isEmpty()) {
            item(key = "detail_empty") {
                Text(
                    text = "No tracks in this collection yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
        } else {
            itemsIndexed(tracks, key = { _, s -> s.mediaId }) { index, song ->
                val audioTrack = song.toAudioTrack()
                val isHidden = destination is DetailDestination.PlaylistDetail && hiddenMediaIds.contains(song.mediaId)
                SwipeableTrackRow(
                    isFavorite = song.isFavorite,
                    onAddToQueue = { onAddToQueue(audioTrack) },
                    onToggleFavorite = { onToggleFavorite(song.mediaId) },
                ) {
                    BorderlessLocalTrackRow(
                        song = song,
                        isActive = song.mediaId == activeMediaId,
                        isHidden = isHidden,
                        showArtwork = destination is DetailDestination.PlaylistDetail,
                        downloadState = resolveTrackDownloadState(song.mediaId, activeDownloads, downloadEntries),
                        canRemoveFromPlaylist = destination is DetailDestination.PlaylistDetail,
                        onClick = {
                            if (destination is DetailDestination.PlaylistDetail && onPlayPlaylistTrack != null) {
                                onPlayPlaylistTrack(destination.playlistId, tracks, index)
                            } else {
                                onPlayTracks(tracks.map(SongEntity::toAudioTrack), index)
                            }
                        },
                        onToggleFavorite = { onToggleFavorite(song.mediaId) },
                        onRemoveFromPlaylist = {
                            if (destination is DetailDestination.PlaylistDetail) {
                                onRemoveFromPlaylist(destination.playlistId, song.mediaId)
                            }
                        },
                        onDownloadTrack = { onDownloadTrack(audioTrack) },
                        onRemoveDownload = { onRemoveDownload(song.mediaId) },
                        onCancelDownload = { onCancelDownload(song.mediaId) },
                        onStartSongRadio = { onStartSongRadio(audioTrack) },
                        onOpenTrackOptions = onOpenTrackOptions?.let { opener ->
                            {
                                opener(
                                    TrackOptionsRequest(
                                        track = audioTrack,
                                        playlistId = (destination as? DetailDestination.PlaylistDetail)?.playlistId,
                                        canRemoveFromPlaylist = destination is DetailDestination.PlaylistDetail,
                                    ),
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalArtistDetailPage(
    destination: DetailDestination.ArtistDetail,
    tracks: List<SongEntity>,
    activeMediaId: String?,
    activeDownloads: Map<String, ActiveDownloadState>,
    downloadEntries: Map<String, DownloadEntryEntity>,
    followedArtistIds: Set<String>,
    onToggleFollowArtist: (String, String?) -> Unit,
    onBack: () -> Unit,
    onPlayTracks: (List<AudioTrack>, Int) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenAlbum: (String, String, String?) -> Unit,
    onDownloadTrack: (AudioTrack) -> Unit,
    onRemoveDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onStartSongRadio: (AudioTrack) -> Unit = {},
    onOpenTrackOptions: ((TrackOptionsRequest) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bgColor = MaterialTheme.colorScheme.background
    val heroArtwork = destination.artworkUri ?: tracks.firstOrNull()?.toAudioTrack()?.artworkUri
    var palette by remember(heroArtwork) { mutableStateOf<ArtworkPaletteColors?>(null) }
    val artistFollowKey = remember(destination.artistName) { "local:${destination.artistName.trim().lowercase()}" }
    val isFollowing = followedArtistIds.contains(artistFollowKey)
    var notificationsOn by rememberSaveable(destination.artistName) { mutableStateOf(false) }
    var selectedTab by rememberSaveable(destination.artistName) { mutableStateOf(LocalArtistTab.SONGS) }

    LaunchedEffect(heroArtwork) {
        palette = ArtworkPaletteExtractor.extract(context, heroArtwork)
    }
    val gradientTop = remember(palette, bgColor) {
        val base = palette?.containerTint ?: palette?.primary ?: Color(0xFF3A2D4C)
        lerp(bgColor, base, 0.72f)
    }
    val groupedAlbums = remember(tracks) { tracks.groupBy { it.album }.entries.toList() }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("detail_screen"),
        contentPadding = PaddingValues(bottom = 128.dp),
    ) {
        item(key = "local_artist_header") {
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
                        modifier = Modifier.testTag("detail_back_button"),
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
                            artworkUri = heroArtwork,
                            modifier = Modifier
                                .size(90.dp)
                                .shadow(12.dp, CircleShape, clip = false),
                            shape = CircleShape,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = destination.artistName,
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${tracks.size} tracks • ${groupedAlbums.size} albums in your library",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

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
                                    .clickable { onToggleFollowArtist(artistFollowKey, destination.artistName) }
                                    .testTag("local_artist_follow_button"),
                            ) {
                                Text(
                                    text = stringResource(if (isFollowing) R.string.action_following else R.string.action_follow),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isFollowing) Color.White else Color.Black,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                                )
                            }
                            IconButton(onClick = { notificationsOn = !notificationsOn }) {
                                Icon(
                                    imageVector = if (notificationsOn) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                                    contentDescription = "Notifications",
                                    tint = if (notificationsOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "Listening to ${destination.artistName}")
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share")) }
                                },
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
                                .clickable(enabled = tracks.isNotEmpty()) {
                                    onPlayTracks(tracks.map(SongEntity::toAudioTrack), 0)
                                }
                                .testTag("detail_play_all_button"),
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

        // Underlined Tabs
        item(key = "local_artist_tabs") {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    LocalArtistTab.entries.forEach { tab ->
                        val active = selectedTab == tab
                        Column(
                            modifier = Modifier.clickable { selectedTab = tab },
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

        when (selectedTab) {
            LocalArtistTab.SONGS -> {
                itemsIndexed(tracks, key = { _, s -> s.mediaId }) { idx, song ->
                    val audioTrack = song.toAudioTrack()
                    BorderlessLocalTrackRow(
                        song = song,
                        isActive = song.mediaId == activeMediaId,
                        showArtwork = true,
                        downloadState = resolveTrackDownloadState(song.mediaId, activeDownloads, downloadEntries),
                        canRemoveFromPlaylist = false,
                        onClick = { onPlayTracks(tracks.map(SongEntity::toAudioTrack), idx) },
                        onToggleFavorite = { onToggleFavorite(song.mediaId) },
                        onRemoveFromPlaylist = {},
                        onDownloadTrack = { onDownloadTrack(audioTrack) },
                        onRemoveDownload = { onRemoveDownload(song.mediaId) },
                        onCancelDownload = { onCancelDownload(song.mediaId) },
                        onStartSongRadio = { onStartSongRadio(audioTrack) },
                        onOpenTrackOptions = onOpenTrackOptions?.let { opener ->
                            { opener(TrackOptionsRequest(track = audioTrack)) }
                        },
                    )
                }
            }
            LocalArtistTab.ALBUMS -> {
                items(groupedAlbums, key = { it.key }) { (albumName, albumSongs) ->
                    val art = albumSongs.firstOrNull()?.toAudioTrack()?.artworkUri
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenAlbum(albumName, destination.artistName, art) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackArtwork(
                            artworkUri = art,
                            modifier = Modifier.size(56.dp),
                            shape = RoundedCornerShape(6.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = albumName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${albumSongs.size} tracks",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            LocalArtistTab.ABOUT -> {
                item(key = "local_artist_about") {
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
                                text = destination.artistName,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                            )
                            Text(
                                text = "${tracks.size} saved tracks across ${groupedAlbums.size} albums (${formatTotalDuration(tracks.sumOf { it.durationMs })}).",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BorderlessLocalTrackRow(
    song: SongEntity,
    isActive: Boolean,
    isHidden: Boolean = false,
    showArtwork: Boolean,
    downloadState: TrackDownloadVisualState,
    canRemoveFromPlaylist: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRemoveFromPlaylist: () -> Unit,
    onDownloadTrack: () -> Unit,
    onRemoveDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onStartSongRadio: () -> Unit = {},
    onOpenTrackOptions: (() -> Unit)? = null,
) {
    val audioTrack = song.toAudioTrack()
    var rowMenuExpanded by remember(song.mediaId) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showArtwork) {
            TrackArtwork(
                artworkUri = audioTrack.artworkUri,
                modifier = Modifier
                    .size(48.dp)
                    .alpha(if (isHidden) 0.42f else 1f),
                shape = RoundedCornerShape(6.dp),
            )
            Spacer(Modifier.width(12.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .alpha(if (isHidden) 0.45f else 1f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (isActive) MaterialTheme.colorScheme.primary else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isHidden) {
                    Surface(
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.track_opt_hidden_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (!audioTrack.isLocal) {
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
                }
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (song.durationMs > 0L) {
            Text(
                text = formatDurationMs(song.durationMs),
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
                        rowMenuExpanded = true
                    }
                },
                modifier = Modifier.testTag("detail_menu_${song.mediaId}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.cd_track_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded = rowMenuExpanded,
                onDismissRequest = { rowMenuExpanded = false },
            ) {
                if (!audioTrack.isLocal) {
                    DownloadDropdownMenuItem(
                        state = downloadState,
                        onDismissMenu = { rowMenuExpanded = false },
                        onDownload = onDownloadTrack,
                        onRemove = onRemoveDownload,
                        onCancel = onCancelDownload,
                        testTag = "detail_download_${song.mediaId}",
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (song.isFavorite) "Remove from Favorites" else "Add to Favorites") },
                    leadingIcon = {
                        Icon(
                            imageVector = if (song.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = if (song.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    onClick = {
                        rowMenuExpanded = false
                        onToggleFavorite()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_go_to_song_radio)) },
                    leadingIcon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
                    onClick = {
                        rowMenuExpanded = false
                        onStartSongRadio()
                    },
                    modifier = Modifier.testTag("detail_song_radio_${song.mediaId}"),
                )
                if (canRemoveFromPlaylist) {
                    DropdownMenuItem(
                        text = { Text("Remove from Playlist") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                        onClick = {
                            rowMenuExpanded = false
                            onRemoveFromPlaylist()
                        },
                    )
                }
            }
        }
    }
}
