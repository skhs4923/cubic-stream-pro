package com.example.ui.components

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cubicmusic.extensions.CanvasAsset
import com.example.R
import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.data.db.entities.DownloadEntryEntity
import com.example.playback.ActiveDownloadState
import com.example.playback.PlaybackUiState
import com.example.playback.RepeatModeState
import com.example.playback.VisualizerHelper
import com.example.ui.LyricsUiState
import com.example.ui.theme.ArtworkPaletteColors
import com.example.ui.theme.PlayerSurfaceStyle
import com.example.ui.theme.ThemeSettings
import com.example.ui.theme.VisualizerStyle
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MiniPlayerBar(
    playbackState: PlaybackUiState,
    artworkPalette: ArtworkPaletteColors? = null,
    activeDownloads: Map<String, ActiveDownloadState> = emptyMap(),
    downloadEntries: Map<String, DownloadEntryEntity> = emptyMap(),
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenDsp: () -> Unit = {},
    onDownloadTrack: (AudioTrack) -> Unit = {},
    onRemoveDownload: (String) -> Unit = {},
    onCancelDownload: (String) -> Unit = {},
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = playbackState.currentTrack ?: return
    val progress = if (playbackState.durationMs > 0L) {
        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val dlState = remember(track.mediaId, activeDownloads, downloadEntries) {
        resolveTrackDownloadState(track.mediaId, activeDownloads, downloadEntries)
    }

    val tintedBackground = remember(artworkPalette) {
        val base = artworkPalette?.containerTint ?: artworkPalette?.primary
        if (base != null) lerp(Color(0xFF222222), base, 0.58f) else Color(0xFF282828)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onExpand)
            .testTag("mini_player_bar"),
        color = tintedBackground,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(10.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Visible ONLY when all automatic recovery fallbacks fail
            playbackState.error?.let { err ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = err.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (err.canRetry) {
                        TextButton(
                            onClick = onRetry,
                            modifier = Modifier.testTag("mini_player_retry_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_retry_playback))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackArtwork(
                    artworkUri = track.artworkUri,
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(6.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(),
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.74f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Download live-state icon (for online tracks) + Audio/DSP button
                if (!track.isLocal) {
                    TrackDownloadActionIcon(
                        state = dlState,
                        onDownload = { onDownloadTrack(track) },
                        onRemove = { onRemoveDownload(track.mediaId) },
                        onCancel = { onCancelDownload(track.mediaId) },
                        modifier = Modifier.testTag("mini_player_download_button"),
                    )
                }
                IconButton(
                    onClick = onOpenDsp,
                    modifier = Modifier.testTag("mini_player_device_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.nav_dsp),
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(21.dp),
                    )
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("mini_player_play_pause_button"),
                ) {
                    if (playbackState.isBuffering && !playbackState.isPlaying) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    } else {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (playbackState.isPlaying) R.string.cd_pause else R.string.cd_play,
                            ),
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }

            // 2dp slim progress bar along bottom edge
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .height(2.dp)
                    .clip(CircleShape),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.22f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NowPlayingOverlay(
    visible: Boolean,
    playbackState: PlaybackUiState,
    artworkPalette: ArtworkPaletteColors? = null,
    lyricsState: LyricsUiState = LyricsUiState(),
    isFavorite: Boolean = false,
    themeSettings: ThemeSettings = ThemeSettings(),
    activeCanvas: CanvasAsset? = null,
    activeDownloads: Map<String, ActiveDownloadState> = emptyMap(),
    downloadEntries: Map<String, DownloadEntryEntity> = emptyMap(),
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (String) -> Unit = {},
    onRetry: () -> Unit,
    onOpenDsp: () -> Unit,
    onOpenQueue: () -> Unit = {},
    onOpenSleepTimer: () -> Unit = {},
    onOpenLyrics: () -> Unit = {},
    onOpenComments: () -> Unit = {},
    onDownloadTrack: (AudioTrack) -> Unit = {},
    onRemoveDownload: (String) -> Unit = {},
    onCancelDownload: (String) -> Unit = {},
    onUpdateThemeSettings: (ThemeSettings) -> Unit = {},
    onChangeCustomArtwork: (String) -> Unit = {},
    onViewArtist: (String, String?) -> Unit = { _, _ -> },
    onViewAlbum: (String, String, String?) -> Unit = { _, _, _ -> },
) {
    AnimatedVisibility(
        visible = visible && playbackState.currentTrack != null,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
    ) {
        BackHandler(enabled = visible) { onDismiss() }

        val context = LocalContext.current
        val track = playbackState.currentTrack ?: return@AnimatedVisibility
        val surfaceStyle = themeSettings.playerSurfaceStyle

        var isScrubbing by remember { mutableStateOf(false) }
        var scrubPositionMs by remember { mutableFloatStateOf(0f) }
        var overflowExpanded by remember { mutableStateOf(false) }

        val visualizerHelper = remember { VisualizerHelper(bandCount = 24) }
        val visualizerBands by visualizerHelper.bands.collectAsStateWithLifecycle()
        val isHardwareVisualizerActive by visualizerHelper.isHardwareActive.collectAsStateWithLifecycle()

        DisposableEffect(playbackState.audioSessionId, playbackState.isPlaying, themeSettings.visualizerStyle) {
            if (playbackState.isPlaying &&
                playbackState.audioSessionId > 0 &&
                themeSettings.visualizerStyle != VisualizerStyle.OFF
            ) {
                visualizerHelper.attach(context, playbackState.audioSessionId)
            } else {
                visualizerHelper.release()
            }
            onDispose {
                visualizerHelper.release()
            }
        }

        val cycleVisualizerStyle: () -> Unit = {
            val entries = VisualizerStyle.entries
            val next = entries[(entries.indexOf(themeSettings.visualizerStyle) + 1) % entries.size]
            onUpdateThemeSettings(themeSettings.copy(visualizerStyle = next))
        }

        val durationMs = playbackState.durationMs.coerceAtLeast(1L)
        val displayPositionMs = if (isScrubbing) scrubPositionMs.toLong() else playbackState.positionMs
        val trackDownloadState = remember(track.mediaId, activeDownloads, downloadEntries) {
            resolveTrackDownloadState(track.mediaId, activeDownloads, downloadEntries)
        }

        val sourceLabel = when (track.source) {
            TrackSource.PLAYLIST -> "PLAYING FROM PLAYLIST"
            TrackSource.ALBUM -> "PLAYING FROM ALBUM"
            TrackSource.SEARCH -> "PLAYING FROM SEARCH"
            TrackSource.QUICK_PICKS -> "PLAYING FROM DISCOVER"
            TrackSource.ON_DEVICE, TrackSource.IMPORTED -> "PLAYING FROM LIBRARY"
        }
        val sourceTitle = track.album.takeIf {
            it.isNotBlank() && !it.equals("YouTube Music", ignoreCase = true) && !it.equals("Single", ignoreCase = true)
        } ?: track.artist

        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("now_playing_screen"),
        ) {
            // Dynamic artwork-tinted vertical gradient fading into #121212
            PlayerSurfaceBackdrop(
                surfaceStyle = surfaceStyle,
                canvasEnabled = themeSettings.canvasEnabled,
                canvasAsset = activeCanvas,
                artworkUri = track.artworkUri,
                isPlaying = playbackState.isPlaying,
                artworkPalette = artworkPalette,
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 1. Top Bar: Collapse chevron (left), centered uppercase source + name, overflow menu (right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("now_playing_collapse_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.cd_close_player),
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 1.sp,
                                fontSize = 10.sp,
                            ),
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = sourceTitle,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { overflowExpanded = true },
                            modifier = Modifier.testTag("now_playing_more_menu_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.cd_player_menu),
                                tint = Color.White,
                            )
                        }
                        NowPlayingOverflowMenu(
                            expanded = overflowExpanded,
                            onDismiss = { overflowExpanded = false },
                            track = track,
                            playbackState = playbackState,
                            trackDownloadState = trackDownloadState,
                            themeSettings = themeSettings,
                            onDownloadTrack = onDownloadTrack,
                            onRemoveDownload = onRemoveDownload,
                            onCancelDownload = onCancelDownload,
                            onUpdateThemeSettings = onUpdateThemeSettings,
                            onCycleVisualizerStyle = cycleVisualizerStyle,
                            onChangeCustomArtwork = onChangeCustomArtwork,
                            onOpenComments = onOpenComments,
                            onOpenSleepTimer = onOpenSleepTimer,
                            onViewArtist = { artist, art ->
                                onDismiss()
                                onViewArtist(artist, art)
                            },
                            onViewAlbum = { album, artist, art ->
                                onDismiss()
                                onViewAlbum(album, artist, art)
                            },
                            onOpenDsp = {
                                onDismiss()
                                onOpenDsp()
                            },
                        )
                    }
                }

                Spacer(Modifier.height(22.dp))

                // 2. Large Square Rounded Album Art (exact 24.dp side margins from parent column)
                when (surfaceStyle) {
                    PlayerSurfaceStyle.ALTERNATIVE -> {
                        val vinylRotation = remember(track.mediaId) { Animatable(0f) }
                        LaunchedEffect(playbackState.isPlaying, track.mediaId) {
                            if (playbackState.isPlaying) {
                                while (true) {
                                    vinylRotation.animateTo(
                                        targetValue = vinylRotation.value + 360f,
                                        animationSpec = tween(durationMillis = 16_000, easing = LinearEasing),
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .widthIn(max = 330.dp)
                                .fillMaxWidth(0.88f)
                                .aspectRatio(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            TrackArtwork(
                                artworkUri = track.artworkUri,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .rotate(vinylRotation.value % 360f)
                                    .border(
                                        width = 3.dp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                        shape = CircleShape,
                                    ),
                                shape = CircleShape,
                            )
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF121212))
                                    .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                            )
                        }
                    }

                    PlayerSurfaceStyle.LIQUID -> {
                        TrackArtwork(
                            artworkUri = track.artworkUri,
                            modifier = Modifier
                                .widthIn(max = 380.dp)
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .shadow(20.dp, RoundedCornerShape(18.dp), clip = false),
                            shape = RoundedCornerShape(18.dp),
                        )
                    }

                    PlayerSurfaceStyle.STANDARD -> {
                        TrackArtwork(
                            artworkUri = track.artworkUri,
                            modifier = Modifier
                                .widthIn(max = 380.dp)
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .shadow(18.dp, RoundedCornerShape(10.dp), clip = false),
                            shape = RoundedCornerShape(10.dp),
                        )
                    }
                }

                Spacer(Modifier.height(28.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp),
                ) {
                    // 3. Left-aligned Bold Track Title + Muted Artist Name, with Favorite + Download toggles on right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                maxLines = 1,
                                modifier = Modifier.basicMarquee(),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color(0xFFB3B3B3),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!track.isLocal) {
                                TrackDownloadActionIcon(
                                    state = trackDownloadState,
                                    onDownload = { onDownloadTrack(track) },
                                    onRemove = { onRemoveDownload(track.mediaId) },
                                    onCancel = { onCancelDownload(track.mediaId) },
                                    modifier = Modifier.testTag("now_playing_download_button"),
                                )
                            }
                            IconButton(
                                onClick = { onToggleFavorite(track.mediaId) },
                                modifier = Modifier.testTag("now_playing_favorite_button"),
                            ) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = stringResource(R.string.cd_favorite),
                                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else Color.White,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                    }

                    // Clickable sleep timer pill when active (countdown or End of track)
                    if (playbackState.isSleepTimerActive) {
                        val timerPillLabel = when {
                            playbackState.sleepTimerEndOfTrack ->
                                "${stringResource(R.string.sleep_timer_title)} • ${stringResource(R.string.sleep_timer_end_of_track)}"
                            playbackState.sleepTimerRemainingMs != null ->
                                "${stringResource(R.string.sleep_timer_title)} • ${formatSleepTimerCountdown(playbackState.sleepTimerRemainingMs)}"
                            else -> stringResource(R.string.sleep_timer_title)
                        }
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onOpenSleepTimer)
                                .testTag("now_playing_sleep_timer_pill"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bedtime,
                                    contentDescription = stringResource(R.string.cd_sleep_timer),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = timerPillLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    // Error recovery banner ONLY when all fallbacks fail
                    playbackState.error?.let { err ->
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = err.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onRetry) {
                                    Text(stringResource(R.string.action_retry_playback))
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // 4. Slim Seek Bar + 0:00 / Total Timestamps
                    Slider(
                        value = displayPositionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                        onValueChange = { value ->
                            isScrubbing = true
                            scrubPositionMs = value
                        },
                        onValueChangeFinished = {
                            onSeekTo(scrubPositionMs.toLong())
                            isScrubbing = false
                        },
                        valueRange = 0f..durationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("now_playing_seek_slider"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatDurationMs(displayPositionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB3B3B3),
                        )
                        Text(
                            text = formatDurationMs(playbackState.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB3B3B3),
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // 5. Single Clean Transport Row (Shuffle, Previous, Large Circular White Play/Pause, Next, Repeat)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onToggleShuffle,
                            modifier = Modifier.testTag("now_playing_shuffle_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = stringResource(R.string.cd_shuffle),
                                tint = if (playbackState.shuffleEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.75f)
                                },
                                modifier = Modifier.size(23.dp),
                            )
                        }

                        IconButton(
                            onClick = onSkipPrevious,
                            modifier = Modifier
                                .size(52.dp)
                                .testTag("now_playing_prev_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = stringResource(R.string.cd_skip_previous),
                                tint = Color.White,
                                modifier = Modifier.size(36.dp),
                            )
                        }

                        FilledIconButton(
                            onClick = onTogglePlayPause,
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = Color.White,
                                contentColor = Color.Black,
                            ),
                            modifier = Modifier
                                .size(66.dp)
                                .testTag("now_playing_play_pause_button"),
                        ) {
                            if (playbackState.isBuffering && !playbackState.isPlaying) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.5.dp,
                                    color = Color.Black,
                                    modifier = Modifier.size(26.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(
                                        if (playbackState.isPlaying) R.string.cd_pause else R.string.cd_play,
                                    ),
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                        }

                        IconButton(
                            onClick = onSkipNext,
                            modifier = Modifier
                                .size(52.dp)
                                .testTag("now_playing_next_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = stringResource(R.string.cd_skip_next),
                                tint = Color.White,
                                modifier = Modifier.size(36.dp),
                            )
                        }

                        IconButton(
                            onClick = onCycleRepeat,
                            modifier = Modifier.testTag("now_playing_repeat_button"),
                        ) {
                            val icon = if (playbackState.repeatMode == RepeatModeState.ONE) {
                                Icons.Rounded.RepeatOne
                            } else {
                                Icons.Rounded.Repeat
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = stringResource(R.string.cd_repeat),
                                tint = if (playbackState.repeatMode != RepeatModeState.OFF) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.75f)
                                },
                                modifier = Modifier.size(23.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // 6. Minimal Bottom Icon Row: Audio/Device on left, Sleep Timer, Share & Queue on right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {
                                onDismiss()
                                onOpenDsp()
                            },
                            modifier = Modifier.testTag("now_playing_device_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = stringResource(R.string.nav_dsp),
                                tint = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.size(22.dp),
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onOpenSleepTimer,
                                modifier = Modifier.testTag("now_playing_sleep_timer_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bedtime,
                                    contentDescription = stringResource(R.string.cd_sleep_timer),
                                    tint = if (playbackState.isSleepTimerActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White.copy(alpha = 0.8f)
                                    },
                                    modifier = Modifier.size(22.dp),
                                )
                            }

                            IconButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(
                                            Intent.EXTRA_TEXT,
                                            "Listening to ${track.title} by ${track.artist} on Cubic Music",
                                        )
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, "Share track"))
                                    }
                                },
                                modifier = Modifier.testTag("now_playing_share_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = stringResource(R.string.action_share),
                                    tint = Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier.size(21.dp),
                                )
                            }

                            IconButton(
                                onClick = onOpenQueue,
                                modifier = Modifier.testTag("now_playing_queue_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = stringResource(R.string.action_queue),
                                    tint = Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier.size(23.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // 7. Rounded Colored/Tinted Lyrics Peek Card (expands synced/karaoke lyrics on tap or swipe up)
                    LyricsPeekCard(
                        lyricsState = lyricsState,
                        positionMs = playbackState.positionMs,
                        artworkPalette = artworkPalette,
                        onExpandLyrics = onOpenLyrics,
                    )

                    if (themeSettings.visualizerStyle != VisualizerStyle.OFF) {
                        Spacer(Modifier.height(18.dp))
                        MultiModeAudioVisualizer(
                            style = themeSettings.visualizerStyle,
                            hardwareBands = visualizerBands,
                            isHardwareActive = isHardwareVisualizerActive,
                            isPlaying = playbackState.isPlaying,
                            onCycleStyle = cycleVisualizerStyle,
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun LyricsPeekCard(
    lyricsState: LyricsUiState,
    positionMs: Long,
    artworkPalette: ArtworkPaletteColors?,
    onExpandLyrics: () -> Unit,
) {
    val cardColor = remember(artworkPalette) {
        val accent = artworkPalette?.primary ?: artworkPalette?.containerTint ?: Color(0xFF2A5B47)
        val darkened = lerp(accent, Color(0xFF1A1A1A), 0.34f)
        if (darkened.luminance() > 0.55f) lerp(darkened, Color(0xFF141414), 0.38f) else darkened
    }

    val lines = lyricsState.result?.lines.orEmpty()
    val isSynced = lyricsState.result?.isSynced == true
    val previewLines = remember(lines, positionMs, isSynced) {
        if (lines.isEmpty()) {
            emptyList()
        } else if (isSynced) {
            val activeIdx = lines.indexOfLast { positionMs >= it.startMs }.coerceAtLeast(0)
            lines.drop(activeIdx).take(3).map { it.text }.filter { it.isNotBlank() }
        } else {
            lines.take(3).map { it.text }.filter { it.isNotBlank() }
        }
    }

    val currentOnExpandLyrics by rememberUpdatedState(onExpandLyrics)

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { currentOnExpandLyrics() }
            .testTag("now_playing_lyrics_button"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.lyrics_card_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = stringResource(R.string.action_open_lyrics),
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            if (lyricsState.isLoading) {
                Text(
                    text = "Loading synced lyrics…",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.8f),
                )
            } else if (previewLines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    previewLines.forEachIndexed { idx, lineText ->
                        Text(
                            text = lineText,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.SemiBold,
                            ),
                            color = if (idx == 0) Color.White else Color.White.copy(alpha = 0.72f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.lyrics_card_tap_hint),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
private fun NowPlayingOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    track: AudioTrack,
    playbackState: PlaybackUiState,
    trackDownloadState: TrackDownloadVisualState,
    themeSettings: ThemeSettings,
    onDownloadTrack: (AudioTrack) -> Unit,
    onRemoveDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onUpdateThemeSettings: (ThemeSettings) -> Unit,
    onCycleVisualizerStyle: () -> Unit,
    onChangeCustomArtwork: (String) -> Unit,
    onOpenComments: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onViewArtist: (String, String?) -> Unit,
    onViewAlbum: (String, String, String?) -> Unit,
    onOpenDsp: () -> Unit,
) {
    val sleepMenuLabel = when {
        playbackState.sleepTimerEndOfTrack ->
            "${stringResource(R.string.sleep_timer_title)} • ${stringResource(R.string.sleep_timer_end_of_track)}"
        playbackState.sleepTimerRemainingMs != null ->
            "${stringResource(R.string.sleep_timer_title)} • ${formatSleepTimerCountdown(playbackState.sleepTimerRemainingMs)}"
        else -> stringResource(R.string.sleep_timer_title)
    }

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        if (!track.isLocal) {
            DownloadDropdownMenuItem(
                state = trackDownloadState,
                onDismissMenu = onDismiss,
                onDownload = { onDownloadTrack(track) },
                onRemove = { onRemoveDownload(track.mediaId) },
                onCancel = { onCancelDownload(track.mediaId) },
                testTag = "player_menu_download",
            )
            HorizontalDivider()
        }
        DropdownMenuItem(
            text = { Text(sleepMenuLabel) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = null,
                    tint = if (playbackState.isSleepTimerActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
            onClick = {
                onDismiss()
                onOpenSleepTimer()
            },
            modifier = Modifier.testTag("player_menu_sleep_timer"),
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.nav_dsp)) },
            leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
            onClick = {
                onDismiss()
                onOpenDsp()
            },
            modifier = Modifier.testTag("player_menu_dsp"),
        )
        if (themeSettings.commentsEnabled) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_open_comments)) },
                leadingIcon = { Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onOpenComments()
                },
            )
        }
        HorizontalDivider()
        PlayerSurfaceStyle.entries.forEach { candidate ->
            DropdownMenuItem(
                text = { Text("Surface: ${candidate.label}") },
                leadingIcon = {
                    Icon(
                        imageVector = if (themeSettings.playerSurfaceStyle == candidate) Icons.Rounded.Check else Icons.Rounded.Layers,
                        contentDescription = null,
                    )
                },
                onClick = {
                    onDismiss()
                    onUpdateThemeSettings(themeSettings.copy(playerSurfaceStyle = candidate))
                },
                modifier = Modifier.testTag("player_menu_surface_${candidate.name.lowercase(Locale.US)}"),
            )
        }
        DropdownMenuItem(
            text = { Text("Visualizer: ${themeSettings.visualizerStyle.label}") },
            leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
            onClick = {
                onDismiss()
                onCycleVisualizerStyle()
            },
        )
        DropdownMenuItem(
            text = {
                Text(if (themeSettings.canvasEnabled) "Disable Canvas Backdrop" else "Enable Canvas Backdrop")
            },
            leadingIcon = { Icon(Icons.Rounded.MovieFilter, contentDescription = null) },
            onClick = {
                onDismiss()
                onUpdateThemeSettings(themeSettings.copy(canvasEnabled = !themeSettings.canvasEnabled))
            },
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_change_cover)) },
            leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
            onClick = {
                onDismiss()
                onChangeCustomArtwork(track.mediaId)
            },
            modifier = Modifier.testTag("player_menu_change_cover"),
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_view_artist)) },
            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
            onClick = {
                onDismiss()
                onViewArtist(track.artist, track.artworkUri)
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_view_album)) },
            leadingIcon = { Icon(Icons.Rounded.Album, contentDescription = null) },
            onClick = {
                onDismiss()
                onViewAlbum(track.album, track.artist, track.artworkUri)
            },
        )
    }
}

@Composable
fun QueueOverlaySheet(
    visible: Boolean,
    playbackState: PlaybackUiState,
    resolvingMediaId: String? = null,
    onDismiss: () -> Unit,
    onJumpToIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    onRemoveAt: (Int) -> Unit,
    onClearQueue: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
    ) {
        BackHandler(enabled = visible) { onDismiss() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .fillMaxHeight(0.78f)
                    .clickable(enabled = false) {}
                    .testTag("queue_overlay_sheet"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.3f)),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.nav_queue),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                            )
                            Text(
                                text = "${playbackState.queue.size} songs",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (playbackState.queue.isNotEmpty()) {
                                TextButton(
                                    onClick = onClearQueue,
                                    modifier = Modifier.testTag("clear_queue_button"),
                                ) {
                                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Clear")
                                }
                            }
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close queue", tint = Color.White)
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    val queue = playbackState.queue
                    if (queue.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(40.dp),
                                )
                                Text(
                                    text = stringResource(R.string.empty_queue_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                )
                                Text(
                                    text = stringResource(R.string.empty_queue_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        val stableKeys = remember(queue) {
                            val seen = HashMap<String, Int>()
                            queue.map { item ->
                                val count = seen.getOrDefault(item.mediaId, 0)
                                seen[item.mediaId] = count + 1
                                "${item.mediaId}#$count"
                            }
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("queue_list"),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            itemsIndexed(
                                items = queue,
                                key = { idx, _ -> stableKeys[idx] },
                            ) { index, track ->
                                val isCurrent = index == playbackState.currentIndex
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToIndex(index) }
                                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                                        .testTag("queue_item_$index"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TrackArtwork(
                                        artworkUri = track.artworkUri,
                                        modifier = Modifier.size(46.dp),
                                        shape = RoundedCornerShape(6.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = track.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (track.mediaId == resolvingMediaId) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .padding(end = 4.dp)
                                                .size(16.dp),
                                        )
                                    } else if (isCurrent) {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .padding(end = 4.dp)
                                                .size(18.dp),
                                        )
                                    }
                                    if (index > 0) {
                                        IconButton(
                                            onClick = { onMoveQueueItem(index, index - 1) },
                                            modifier = Modifier.size(32.dp).testTag("queue_move_up_$index"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowUpward,
                                                contentDescription = "Move up",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    if (index < queue.lastIndex) {
                                        IconButton(
                                            onClick = { onMoveQueueItem(index, index + 1) },
                                            modifier = Modifier.size(32.dp).testTag("queue_move_down_$index"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowDownward,
                                                contentDescription = "Move down",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onRemoveAt(index) },
                                        modifier = Modifier.testTag("queue_remove_$index"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.cd_remove_from_queue),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
