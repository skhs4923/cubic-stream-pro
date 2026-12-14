package com.example.ui.screens

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cubicmusic.innertube.InnertubeTrack
import com.example.R
import com.example.data.db.dao.PlaylistWithCount
import com.example.data.db.entities.SongEntity
import com.example.playback.PlaybackUiState
import com.example.ui.components.TrackArtwork
import com.example.ui.components.formatDurationMs

/**
 * Detects whether the current Android host is an Android TV / Leanback device.
 */
fun isAndroidTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    return isTvMode || hasLeanback
}

/**
 * Dedicated 10-foot Android TV Leanback Console with full D-pad focus rings,
 * side navigation rail, Now Playing hero banner, and focusable horizontal content shelves.
 */
@Composable
fun CubicTvConsoleScreen(
    playbackState: PlaybackUiState,
    librarySongs: List<SongEntity>,
    quickPicks: List<InnertubeTrack>,
    playlists: List<PlaylistWithCount>,
    canExitTvPreview: Boolean,
    onExitTvPreview: () -> Unit,
    onPlayLibrarySong: (SongEntity) -> Unit,
    onPlayOnlineTrack: (InnertubeTrack) -> Unit,
    onPlayPlaylist: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenRewind: () -> Unit,
) {
    if (canExitTvPreview) {
        BackHandler(onBack = onExitTvPreview)
    }

    var selectedSection by remember { mutableStateOf(0) } // 0=All, 1=Library, 2=Discover, 3=Playlists

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f),
                        MaterialTheme.colorScheme.background,
                    ),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("android_tv_console"),
    ) {
        // Focusable TV Side Navigation Rail
        Column(
            modifier = Modifier
                .width(196.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                .padding(horizontal = 14.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Cubic TV",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }

            TvNavButton(
                label = "Home Shelves",
                icon = Icons.Rounded.Explore,
                selected = selectedSection == 0,
                onClick = { selectedSection = 0 },
            )
            TvNavButton(
                label = "Library (${librarySongs.size})",
                icon = Icons.Rounded.LibraryMusic,
                selected = selectedSection == 1,
                onClick = { selectedSection = 1 },
            )
            TvNavButton(
                label = "Playlists (${playlists.size})",
                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                selected = selectedSection == 2,
                onClick = { selectedSection = 2 },
            )
            TvNavButton(
                label = "Cubic Rewind",
                icon = Icons.Rounded.AutoAwesome,
                selected = false,
                onClick = onOpenRewind,
            )

            Spacer(Modifier.weight(1f))

            if (canExitTvPreview) {
                OutlinedButton(
                    onClick = onExitTvPreview,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exit_tv_mode_button"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_exit_tv_mode), maxLines = 1)
                }
            }
        }

        // Main 10-Foot Content Canvas
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentPadding = PaddingValues(28.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // 10-Foot Now Playing Hero Stage
            item(key = "tv_now_playing_hero") {
                val track = playbackState.currentTrack
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.5.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                            RoundedCornerShape(26.dp),
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        TrackArtwork(
                            artworkUri = track?.artworkUri,
                            modifier = Modifier.size(112.dp),
                            shape = RoundedCornerShape(20.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (track != null) "NOW PLAYING • ${playbackState.activeDeckLabel.uppercase()}" else "CUBIC MUSIC TV",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = track?.title ?: "Select any track below with your D-pad",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track?.let { "${it.artist} • ${formatDurationMs(playbackState.positionMs)} / ${formatDurationMs(playbackState.durationMs)}" }
                                    ?: "Audius Hi-Fi streaming & local Room library ready",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilledTonalIconButton(onClick = onSkipPrevious) {
                                    Icon(Icons.Rounded.SkipPrevious, contentDescription = stringResource(R.string.cd_skip_previous))
                                }
                                Button(
                                    onClick = onTogglePlayPause,
                                    shape = CircleShape,
                                    modifier = Modifier.testTag("tv_play_pause_button"),
                                ) {
                                    Icon(
                                        imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(if (playbackState.isPlaying) R.string.cd_pause else R.string.cd_play),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (playbackState.isPlaying) "Pause" else "Play")
                                }
                                FilledTonalIconButton(onClick = onSkipNext) {
                                    Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.cd_skip_next))
                                }
                                if (track != null) {
                                    FilledTonalIconButton(onClick = onOpenLyrics) {
                                        Icon(Icons.Rounded.Lyrics, contentDescription = stringResource(R.string.action_open_lyrics))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Shelf 1: Online Quick Picks
            if ((selectedSection == 0) && quickPicks.isNotEmpty()) {
                item(key = "tv_quick_picks_shelf") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Trending on Audius",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(quickPicks.take(12), key = { it.mediaId }) { track ->
                                TvMediaCard(
                                    title = track.title,
                                    subtitle = track.artists.joinToString(", ").ifBlank { "Audius" },
                                    artworkUri = track.thumbnailUrl,
                                    onClick = { onPlayOnlineTrack(track) },
                                )
                            }
                        }
                    }
                }
            }

            // Shelf 2: Library Songs
            if ((selectedSection == 0 || selectedSection == 1) && librarySongs.isNotEmpty()) {
                item(key = "tv_library_shelf") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Your Library",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(librarySongs.take(18), key = { it.mediaId }) { song ->
                                TvMediaCard(
                                    title = song.title,
                                    subtitle = song.artist,
                                    artworkUri = song.customArtworkPath ?: song.artworkUri,
                                    onClick = { onPlayLibrarySong(song) },
                                )
                            }
                        }
                    }
                }
            }

            // Shelf 3: Playlists
            if ((selectedSection == 0 || selectedSection == 2) && playlists.isNotEmpty()) {
                item(key = "tv_playlists_shelf") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Your Playlists",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(playlists, key = { it.playlist.playlistId }) { item ->
                                TvMediaCard(
                                    title = item.playlist.name,
                                    subtitle = "${item.songCount} track(s)",
                                    artworkUri = null,
                                    onClick = { onPlayPlaylist(item.playlist.playlistId) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvNavButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor = when {
        focused -> MaterialTheme.colorScheme.primary
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
    }
    Surface(
        color = if (selected || focused) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .border(if (focused) 2.dp else 1.dp, borderColor, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected || focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TvMediaCard(
    title: String,
    subtitle: String,
    artworkUri: String?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = if (focused) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .width(176.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                shape = RoundedCornerShape(20.dp),
            )
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            TrackArtwork(
                artworkUri = artworkUri,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(144.dp),
                shape = RoundedCornerShape(14.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
