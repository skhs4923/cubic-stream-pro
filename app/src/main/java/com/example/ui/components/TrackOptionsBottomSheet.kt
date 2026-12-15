package com.example.ui.components

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AudioTrack
import com.example.data.db.dao.PlaylistWithCount
import com.example.data.db.entities.DownloadEntryEntity
import com.example.playback.ActiveDownloadState
import com.example.playback.PlaybackUiState

/**
 * Context for opening the unified Spotify-style `⋮` Track Options Bottom Sheet.
 */
data class TrackOptionsRequest(
    val track: AudioTrack,
    val playlistId: Long? = null,
    val canRemoveFromPlaylist: Boolean = false,
    val openedFromNowPlaying: Boolean = false,
)

private val SpotifySheetSurface = Color(0xFF1E1E1E)
private val SpotifyAccentGreen = Color(0xFF1DB954)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackOptionsBottomSheet(
    request: TrackOptionsRequest?,
    playbackState: PlaybackUiState,
    isFavorite: Boolean,
    isHiddenInPlaylist: Boolean,
    isExcludedFromTasteProfile: Boolean,
    activeDownloads: Map<String, ActiveDownloadState> = emptyMap(),
    downloadEntries: Map<String, DownloadEntryEntity> = emptyMap(),
    onDismiss: () -> Unit,
    onOpenLyrics: (AudioTrack) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onAddToPlaylist: (AudioTrack) -> Unit,
    onToggleHideInPlaylist: (Long, AudioTrack) -> Unit,
    onAddToQueue: (AudioTrack) -> Unit,
    onPlayNext: (AudioTrack) -> Unit,
    onGoToQueue: () -> Unit,
    onGoToAlbum: (AudioTrack) -> Unit,
    onGoToArtists: (AudioTrack) -> Unit,
    onToggleExcludeTasteProfile: (AudioTrack) -> Unit,
    onOpenSleepTimer: () -> Unit,
    onGoToSongRadio: (AudioTrack) -> Unit,
    onDownloadTrack: (AudioTrack) -> Unit = {},
    onRemoveDownload: (String) -> Unit = {},
    onCancelDownload: (String) -> Unit = {},
    onRemoveFromPlaylist: (Long, String) -> Unit = { _, _ -> },
    onOpenDsp: () -> Unit = {},
) {
    if (request == null) return

    val context = LocalContext.current
    val track = request.track
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val downloadState = remember(track.mediaId, activeDownloads, downloadEntries) {
        resolveTrackDownloadState(track.mediaId, activeDownloads, downloadEntries)
    }
    val isLocalFile = remember(track.uri) {
        track.uri.startsWith("content://") || track.uri.startsWith("file://") || track.uri.startsWith("/")
    }
    val subtitleText = remember(track.artist, track.album) {
        val cleanAlbum = track.album.takeIf {
            it.isNotBlank() &&
                !it.equals("YouTube Music", ignoreCase = true) &&
                !it.equals("Single", ignoreCase = true) &&
                !it.equals("Unknown Album", ignoreCase = true)
        }
        if (cleanAlbum != null) "${track.artist} • $cleanAlbum" else track.artist
    }

    val sleepTimerBadge: String? = remember(
        playbackState.sleepTimerEndOfTrack,
        playbackState.sleepTimerRemainingMs,
    ) {
        when {
            playbackState.sleepTimerEndOfTrack -> "End of track"
            playbackState.sleepTimerRemainingMs != null -> formatDurationMs(playbackState.sleepTimerRemainingMs)
            else -> null
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SpotifySheetSurface,
        contentColor = Color.White,
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.28f))
        },
        modifier = Modifier.testTag("track_options_bottom_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp),
        ) {
            // Header: Track Thumbnail + Title + Artist / Album
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackArtwork(
                    artworkUri = track.artworkUri,
                    modifier = Modifier.size(56.dp),
                    shape = RoundedCornerShape(8.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB3B3B3),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            HorizontalDivider(
                color = Color.White.copy(alpha = 0.09f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(vertical = 6.dp),
            )

            // 1. Share
            TrackOptionRow(
                icon = Icons.Rounded.Share,
                label = stringResource(R.string.action_share),
                testTag = "track_opt_share",
                onClick = {
                    onDismiss()
                    val candidateVideoId = track.mediaId.removePrefix("yt:").trim()
                    val videoUrl = if (!isLocalFile && candidateVideoId.matches(Regex("[A-Za-z0-9_-]{11}"))) {
                        "\nhttps://music.youtube.com/watch?v=$candidateVideoId"
                    } else {
                        ""
                    }
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "${track.title} — ${track.artist}$videoUrl")
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "Share"))
                    }
                },
            )

            // 2. Lyrics (with Spotify-style "On" badge)
            TrackOptionRow(
                icon = Icons.Rounded.Lyrics,
                label = stringResource(R.string.lyrics_card_title),
                testTag = "track_opt_lyrics",
                trailing = {
                    Surface(
                        color = SpotifyAccentGreen.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.track_opt_lyrics_on),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                            ),
                            color = SpotifyAccentGreen,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                },
                onClick = {
                    onDismiss()
                    onOpenLyrics(track)
                },
            )

            // 3. Add to Liked Songs / Remove from Liked Songs
            TrackOptionRow(
                icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                iconTint = if (isFavorite) SpotifyAccentGreen else Color.White.copy(alpha = 0.85f),
                label = stringResource(
                    if (isFavorite) R.string.track_opt_remove_liked else R.string.track_opt_add_liked,
                ),
                testTag = "track_opt_toggle_like",
                onClick = {
                    onToggleFavorite(track)
                    onDismiss()
                },
            )

            // 4. Add to playlist
            TrackOptionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = stringResource(R.string.track_opt_add_to_playlist),
                testTag = "track_opt_add_to_playlist",
                onClick = {
                    onDismiss()
                    onAddToPlaylist(track)
                },
            )

            // 5. Hide in this playlist / Unhide in this playlist (only inside a playlist)
            if (request.playlistId != null) {
                TrackOptionRow(
                    icon = if (isHiddenInPlaylist) Icons.Rounded.Visibility else Icons.Rounded.RemoveCircleOutline,
                    iconTint = if (isHiddenInPlaylist) SpotifyAccentGreen else Color.White.copy(alpha = 0.85f),
                    label = stringResource(
                        if (isHiddenInPlaylist) {
                            R.string.track_opt_unhide_in_playlist
                        } else {
                            R.string.track_opt_hide_in_playlist
                        },
                    ),
                    testTag = "track_opt_hide_in_playlist",
                    onClick = {
                        onToggleHideInPlaylist(request.playlistId, track)
                        onDismiss()
                    },
                )
            }

            // 6. Add to Queue
            TrackOptionRow(
                icon = Icons.Rounded.Queue,
                label = stringResource(R.string.action_add_to_queue),
                testTag = "track_opt_add_to_queue",
                onClick = {
                    onAddToQueue(track)
                    onDismiss()
                },
            )

            // 7. Go to Queue
            TrackOptionRow(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = stringResource(R.string.track_opt_go_to_queue),
                testTag = "track_opt_go_to_queue",
                onClick = {
                    onDismiss()
                    onGoToQueue()
                },
            )

            // 8. Go to album
            TrackOptionRow(
                icon = Icons.Rounded.Album,
                label = stringResource(R.string.track_opt_go_to_album),
                testTag = "track_opt_go_to_album",
                onClick = {
                    onDismiss()
                    onGoToAlbum(track)
                },
            )

            // 9. Go to artists
            TrackOptionRow(
                icon = Icons.Rounded.Person,
                label = stringResource(R.string.track_opt_go_to_artists),
                testTag = "track_opt_go_to_artists",
                onClick = {
                    onDismiss()
                    onGoToArtists(track)
                },
            )

            // 10. Exclude track from your taste profile / Include track in your taste profile
            TrackOptionRow(
                icon = if (isExcludedFromTasteProfile) Icons.Rounded.CheckCircle else Icons.Rounded.DoNotDisturbOn,
                iconTint = if (isExcludedFromTasteProfile) SpotifyAccentGreen else Color.White.copy(alpha = 0.85f),
                label = stringResource(
                    if (isExcludedFromTasteProfile) {
                        R.string.track_opt_include_taste
                    } else {
                        R.string.track_opt_exclude_taste
                    },
                ),
                testTag = "track_opt_exclude_taste",
                onClick = {
                    onToggleExcludeTasteProfile(track)
                    onDismiss()
                },
            )

            // 11. Sleep timer
            TrackOptionRow(
                icon = Icons.Rounded.Bedtime,
                iconTint = if (sleepTimerBadge != null) SpotifyAccentGreen else Color.White.copy(alpha = 0.85f),
                label = stringResource(R.string.sleep_timer_title),
                testTag = "track_opt_sleep_timer",
                trailing = if (sleepTimerBadge != null) {
                    {
                        Surface(
                            color = SpotifyAccentGreen.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = sleepTimerBadge,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = SpotifyAccentGreen,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                    }
                } else {
                    null
                },
                onClick = {
                    onDismiss()
                    onOpenSleepTimer()
                },
            )

            // 12. Go to song radio
            TrackOptionRow(
                icon = Icons.Rounded.Radio,
                label = stringResource(R.string.action_start_radio),
                testTag = "track_opt_song_radio",
                onClick = {
                    onDismiss()
                    onGoToSongRadio(track)
                },
            )

            // Contextual divider for playback/offline utilities
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(vertical = 6.dp),
            )

            TrackOptionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                label = stringResource(R.string.action_play_next),
                testTag = "track_opt_play_next",
                onClick = {
                    onPlayNext(track)
                    onDismiss()
                },
            )

            if (!isLocalFile) {
                when (downloadState) {
                    is TrackDownloadVisualState.Downloaded -> {
                        TrackOptionRow(
                            icon = Icons.Rounded.DownloadDone,
                            iconTint = SpotifyAccentGreen,
                            label = stringResource(R.string.action_remove_download),
                            testTag = "track_opt_remove_download",
                            onClick = {
                                onRemoveDownload(track.mediaId)
                                onDismiss()
                            },
                        )
                    }
                    is TrackDownloadVisualState.Downloading,
                    is TrackDownloadVisualState.Queued,
                    is TrackDownloadVisualState.Paused,
                    -> {
                        TrackOptionRow(
                            icon = Icons.Rounded.Close,
                            label = stringResource(R.string.track_opt_cancel_download),
                            testTag = "track_opt_cancel_download",
                            onClick = {
                                onCancelDownload(track.mediaId)
                                onDismiss()
                            },
                        )
                    }
                    is TrackDownloadVisualState.NotDownloaded,
                    is TrackDownloadVisualState.Failed,
                    -> {
                        TrackOptionRow(
                            icon = Icons.Rounded.Download,
                            label = stringResource(R.string.action_download),
                            testTag = "track_opt_download",
                            onClick = {
                                onDownloadTrack(track)
                                onDismiss()
                            },
                        )
                    }
                }
            }

            if (request.canRemoveFromPlaylist && request.playlistId != null) {
                TrackOptionRow(
                    icon = Icons.Rounded.DeleteOutline,
                    iconTint = MaterialTheme.colorScheme.error,
                    label = "Remove from this playlist",
                    testTag = "track_opt_remove_from_playlist",
                    onClick = {
                        onRemoveFromPlaylist(request.playlistId, track.mediaId)
                        onDismiss()
                    },
                )
            }

            if (request.openedFromNowPlaying) {
                TrackOptionRow(
                    icon = Icons.Rounded.Tune,
                    label = stringResource(R.string.track_opt_audio_engine),
                    testTag = "track_opt_open_dsp",
                    onClick = {
                        onDismiss()
                        onOpenDsp()
                    },
                )
            }
        }
    }
}

@Composable
private fun TrackOptionRow(
    icon: ImageVector,
    label: String,
    testTag: String,
    iconTint: Color = Color.White.copy(alpha = 0.85f),
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(23.dp),
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/**
 * Reusable dialog allowing users to add any track (local or online) to an existing playlist
 * or quickly create a new playlist and add the track immediately.
 */
@Composable
fun AddToPlaylistPickerDialog(
    track: AudioTrack?,
    playlists: List<PlaylistWithCount>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (Long, AudioTrack) -> Unit,
    onCreatePlaylistAndAdd: (String, AudioTrack) -> Unit,
) {
    if (track == null) return

    var creatingNew by remember(track.mediaId) { mutableStateOf(playlists.isEmpty()) }
    var newPlaylistName by remember(track.mediaId) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF222222),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Column {
                Text(
                    text = stringResource(R.string.track_opt_add_to_playlist),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
                Text(
                    text = "${track.title} • ${track.artist}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFB3B3B3),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (creatingNew) {
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        label = { Text("New playlist name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_to_playlist_new_name_input"),
                    )
                    if (playlists.isNotEmpty()) {
                        TextButton(
                            onClick = { creatingNew = false },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text("Choose existing playlist")
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SpotifyAccentGreen.copy(alpha = 0.14f))
                            .clickable { creatingNew = true }
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .testTag("add_to_playlist_create_new_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(SpotifyAccentGreen),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "New playlist",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(playlists, key = { it.playlist.playlistId }) { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        onSelectPlaylist(pl.playlist.playlistId, track)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 10.dp)
                                    .testTag("add_to_playlist_item_${pl.playlist.playlistId}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                    contentDescription = null,
                                    tint = Color(0xFFB3B3B3),
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.playlist.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${pl.songCount} songs",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF9E9E9E),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (creatingNew) {
                Button(
                    onClick = {
                        val trimmed = newPlaylistName.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreatePlaylistAndAdd(trimmed, track)
                            onDismiss()
                        }
                    },
                    enabled = newPlaylistName.isNotBlank(),
                    modifier = Modifier.testTag("add_to_playlist_create_confirm"),
                ) {
                    Text("Create & Add")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
