package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.cubicmusic.extensions.CanvasAsset
import com.cubicmusic.extensions.lyrics.LyricsTransliterator
import com.example.R
import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.data.db.entities.DownloadEntryEntity
import com.example.playback.ActiveDownloadState
import com.example.playback.DspSettings
import com.example.playback.EqualizerPreset
import com.example.playback.PlaybackUiState
import com.example.playback.RepeatModeState
import com.example.playback.VisualizerHelper
import com.example.ui.LyricsUiState
import com.example.ui.theme.ArtworkPaletteColors
import com.example.ui.theme.PlayerSurfaceStyle
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.SpotifyHairlineBorder
import com.example.ui.theme.SpotifyMiniPlayerBorder
import com.example.ui.theme.SpotifySurfaceCard
import com.example.ui.theme.SpotifySurfaceElevated
import com.example.ui.theme.SpotifySurfaceHover
import com.example.ui.theme.SpotifyTextMuted
import com.example.ui.theme.SpotifyTextPrimary
import com.example.ui.theme.SpotifyTextSecondary
import com.example.ui.theme.ThemeSettings
import com.example.ui.theme.VisualizerStyle
import com.example.ui.theme.tabularNumerals
import java.util.Locale

private enum class NowPlayingTab(
    val labelRes: Int,
    val tag: String,
) {
    OVERVIEW(R.string.now_playing_tab_overview, "now_playing_tab_overview"),
    LYRICS(R.string.now_playing_tab_lyrics, "now_playing_tab_lyrics"),
    QUEUE(R.string.now_playing_tab_queue, "now_playing_tab_queue"),
    EQ(R.string.now_playing_tab_eq, "now_playing_tab_eq"),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MiniPlayerBar(
    playbackState: PlaybackUiState,
    artworkPalette: ArtworkPaletteColors? = null,
    isFavorite: Boolean = false,
    activeDownloads: Map<String, ActiveDownloadState> = emptyMap(),
    downloadEntries: Map<String, DownloadEntryEntity> = emptyMap(),
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleFavorite: (String) -> Unit = {},
    onOpenDsp: () -> Unit = {},
    onOpenAudioOutput: () -> Unit = onOpenDsp,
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

    val containerBg = remember(artworkPalette) {
        val accent = artworkPalette?.containerTint ?: artworkPalette?.primary
        if (accent != null) lerp(SpotifySurfaceElevated, accent, 0.14f) else SpotifySurfaceElevated
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onExpand)
            .testTag("mini_player_bar"),
        color = containerBg,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, SpotifyMiniPlayerBorder),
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
                    .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackArtwork(
                    artworkUri = track.artworkUri,
                    modifier = Modifier.size(40.dp),
                    shape = RoundedCornerShape(6.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = SpotifyTextPrimary,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(),
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = SpotifyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val miniDownloadState = remember(track.mediaId, activeDownloads, downloadEntries) {
                    resolveTrackDownloadState(track.mediaId, activeDownloads, downloadEntries)
                }
                val isMiniDownloading = miniDownloadState is TrackDownloadVisualState.Downloading ||
                    miniDownloadState is TrackDownloadVisualState.Queued ||
                    miniDownloadState is TrackDownloadVisualState.Paused
                val isMiniDownloaded = miniDownloadState is TrackDownloadVisualState.Downloaded
                IconButton(
                    onClick = {
                        when {
                            isMiniDownloading -> onCancelDownload(track.mediaId)
                            isMiniDownloaded -> onRemoveDownload(track.mediaId)
                            else -> onDownloadTrack(track)
                        }
                    },
                    modifier = Modifier.testTag("mini_player_download_button"),
                ) {
                    when {
                        isMiniDownloading -> CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = SpotifyGreen,
                            modifier = Modifier.size(18.dp),
                        )
                        isMiniDownloaded -> Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = "Downloaded",
                            tint = SpotifyGreen,
                            modifier = Modifier.size(20.dp),
                        )
                        else -> Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Download",
                            tint = SpotifyTextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                IconButton(
                    onClick = { onToggleFavorite(track.mediaId) },
                    modifier = Modifier.testTag("mini_player_favorite_button"),
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = stringResource(R.string.cd_liked_songs),
                        tint = if (isFavorite) SpotifyGreen else SpotifyTextSecondary,
                        modifier = Modifier.size(21.dp),
                    )
                }

                Spacer(Modifier.width(2.dp))

                FilledIconButton(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Color.White,
                        contentColor = Color.Black,
                    ),
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("mini_player_play_pause_button"),
                ) {
                    if (playbackState.isBuffering && !playbackState.isPlaying) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = Color.Black,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (playbackState.isPlaying) R.string.cd_pause else R.string.cd_play,
                            ),
                            modifier = Modifier.size(23.dp),
                        )
                    }
                }
            }

            // 2dp Spotify-green progress bar flush along the very bottom edge
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = SpotifyGreen,
                trackColor = Color.White.copy(alpha = 0.14f),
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
    onSeekBy: (Long) -> Unit = {},
    onSetPlaybackSpeed: (Float) -> Unit = {},
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (String) -> Unit = {},
    onRetry: () -> Unit,
    onOpenDsp: () -> Unit,
    onOpenAudioOutput: () -> Unit = onOpenDsp,
    onOpenQueue: () -> Unit = {},
    onOpenSleepTimer: () -> Unit = {},
    onOpenLyrics: () -> Unit = {},
    onOpenComments: () -> Unit = {},
    onDownloadTrack: (AudioTrack) -> Unit = {},
    onRemoveDownload: (String) -> Unit = {},
    onCancelDownload: (String) -> Unit = {},
    onUpdateThemeSettings: (ThemeSettings) -> Unit = {},
    onChangeCustomArtwork: (String) -> Unit = {},
    onStartSongRadio: (AudioTrack) -> Unit = {},
    onViewArtist: (String, String?) -> Unit = { _, _ -> },
    onViewAlbum: (String, String, String?) -> Unit = { _, _, _ -> },
    onOpenTrackOptions: ((AudioTrack) -> Unit)? = null,
    isExcludedFromTasteProfile: Boolean = false,
    onToggleExcludeTasteProfile: (AudioTrack) -> Unit = {},
    followedArtistIds: Set<String> = emptySet(),
    onToggleFollowArtist: (String, String?) -> Unit = { _, _ -> },
    onToggleRomanizeLyrics: () -> Unit = {},
    onRetryLyrics: (AudioTrack) -> Unit = {},
    onJumpToQueueIndex: (Int) -> Unit = {},
    onRemoveFromQueue: (Int) -> Unit = {},
    onToggleAutoplay: () -> Unit = {},
    onUpdateDsp: ((DspSettings) -> Unit)? = null,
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

        var selectedTab by remember(track.mediaId) { mutableStateOf(NowPlayingTab.OVERVIEW) }
        var isScrubbing by remember { mutableStateOf(false) }
        var scrubPositionMs by remember { mutableFloatStateOf(0f) }
        var overflowExpanded by remember { mutableStateOf(false) }
        var showAllCreditsDialog by remember { mutableStateOf(false) }
        var skip15sMode by remember { mutableStateOf(false) }
        var showSpeedPresets by remember { mutableStateOf(false) }

        // Live connected audio output device label + icon type (updates automatically on BT/headphone change)
        var activeOutputName by remember { mutableStateOf("This Phone") }
        var activeOutputDeviceType by remember { mutableIntStateOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) }

        DisposableEffect(context, visible) {
            fun refreshOutputRoute() {
                val (label, routes) = queryAudioOutputRoutes(context)
                activeOutputName = label
                activeOutputDeviceType = routes.firstOrNull { it.isActive }?.deviceType
                    ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            }
            refreshOutputRoute()
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val deviceCallback = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    refreshOutputRoute()
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    refreshOutputRoute()
                }
            }
            runCatching {
                audioManager?.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
            }
            onDispose {
                runCatching {
                    audioManager?.unregisterAudioDeviceCallback(deviceCallback)
                }
            }
        }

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

        val sourceCategory = when (track.source) {
            TrackSource.PLAYLIST -> "Playlist"
            TrackSource.ALBUM -> "Album"
            TrackSource.SEARCH -> "Search"
            TrackSource.QUICK_PICKS -> "Discover"
            TrackSource.ON_DEVICE, TrackSource.IMPORTED -> "Your Library"
        }
        val sourceLabel = stringResource(R.string.now_playing_from_source, sourceCategory)
        val sourceTitle = track.album.takeIf {
            it.isNotBlank() && !it.equals("YouTube Music", ignoreCase = true) && !it.equals("Single", ignoreCase = true)
        } ?: track.artist
        val creditArtists = remember(track.artist) { parseCreditArtists(track.artist) }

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
                                letterSpacing = 0.4.sp,
                                fontSize = 11.sp,
                            ),
                            color = Color.White.copy(alpha = 0.78f),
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
                            onClick = {
                                if (onOpenTrackOptions != null) {
                                    onOpenTrackOptions(track)
                                } else {
                                    overflowExpanded = true
                                }
                            },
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
                            onStartSongRadio = { onStartSongRadio(track) },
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

                Spacer(Modifier.height(10.dp))

                // 1b. 4 Clean Pill Tabs: Now Playing & Credits, Lyrics, Queue, EQ & Audio
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .horizontalScroll(rememberScrollState())
                        .testTag("now_playing_tabs_row"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NowPlayingTab.entries.forEach { tab ->
                        val active = selectedTab == tab
                        Surface(
                            color = if (active) Color.White else Color.White.copy(alpha = 0.10f),
                            shape = CircleShape,
                            border = if (active) null else BorderStroke(1.dp, SpotifyHairlineBorder),
                            modifier = Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .clickable { selectedTab = tab }
                                .testTag(tab.tag),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(tab.labelRes),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                                    ),
                                    color = if (active) Color.Black else SpotifyTextPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                when (selectedTab) {
                    NowPlayingTab.LYRICS -> {
                        NowPlayingInlineLyricsTab(
                            track = track,
                            lyricsState = lyricsState,
                            positionMs = playbackState.positionMs,
                            onSeekTo = onSeekTo,
                            onToggleRomanize = onToggleRomanizeLyrics,
                            onRetryLyrics = { onRetryLyrics(track) },
                            onOpenFullLyrics = onOpenLyrics,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 520.dp),
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                    NowPlayingTab.QUEUE -> {
                        NowPlayingInlineQueueTab(
                            playbackState = playbackState,
                            onJumpToIndex = onJumpToQueueIndex,
                            onRemoveAt = onRemoveFromQueue,
                            onToggleAutoplay = onToggleAutoplay,
                            onOpenFullQueue = onOpenQueue,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 520.dp),
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                    NowPlayingTab.EQ -> {
                        NowPlayingInlineEqTab(
                            dspSettings = playbackState.dspSettings,
                            onSetPlaybackSpeed = onSetPlaybackSpeed,
                            onUpdateDsp = onUpdateDsp,
                            onOpenFullDsp = {
                                onDismiss()
                                onOpenDsp()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 520.dp),
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                    NowPlayingTab.OVERVIEW -> {

                // 2. Large 12dp-Rounded Square Album Art with horizontal swipe-to-skip Next / Previous
                val swipeScope = rememberCoroutineScope()
                val swipeThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
                val artOffsetX = remember(track.mediaId) { Animatable(0f) }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset { IntOffset(artOffsetX.value.roundToInt(), 0) }
                        .pointerInput(track.mediaId) {
                            detectHorizontalDragGestures(
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    val next = (artOffsetX.value + dragAmount).coerceIn(-swipeThresholdPx * 1.8f, swipeThresholdPx * 1.8f)
                                    swipeScope.launch { artOffsetX.snapTo(next) }
                                },
                                onDragEnd = {
                                    val finalOffset = artOffsetX.value
                                    swipeScope.launch {
                                        if (finalOffset <= -swipeThresholdPx) {
                                            onSkipNext()
                                        } else if (finalOffset >= swipeThresholdPx) {
                                            onSkipPrevious()
                                        }
                                        artOffsetX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        )
                                    }
                                },
                                onDragCancel = {
                                    swipeScope.launch {
                                        artOffsetX.animateTo(0f, spring())
                                    }
                                },
                            )
                        }
                        .testTag("now_playing_swipeable_artwork"),
                    contentAlignment = Alignment.Center,
                ) {
                    when (surfaceStyle) {
                        PlayerSurfaceStyle.ALTERNATIVE -> {
                            val discAngle = remember(track.mediaId) { Animatable(0f) }
                            LaunchedEffect(playbackState.isPlaying, track.mediaId) {
                                if (playbackState.isPlaying) {
                                    while (true) {
                                        val start = discAngle.value % 360f
                                        discAngle.snapTo(start)
                                        val remainingDegrees = (360f - start).coerceAtLeast(1f)
                                        val durationMsForRest = ((remainingDegrees / 360f) * 16_000f).toInt().coerceAtLeast(16)
                                        discAngle.animateTo(
                                            targetValue = 360f,
                                            animationSpec = tween(durationMillis = durationMsForRest, easing = LinearEasing),
                                        )
                                        discAngle.snapTo(0f)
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
                                        .rotate(discAngle.value)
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
                                    .shadow(20.dp, RoundedCornerShape(12.dp), clip = false),
                                shape = RoundedCornerShape(12.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(28.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp),
                ) {
                    // 3. Left-aligned Bold Track Title + Muted Artist Name, with Exclude-from-taste (×) + Green Liked (✓) on right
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
                                modifier = Modifier.clickable {
                                    onDismiss()
                                    onViewArtist(creditArtists.firstOrNull() ?: track.artist, track.artworkUri)
                                },
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            IconButton(
                                onClick = { onToggleExcludeTasteProfile(track) },
                                modifier = Modifier.testTag("now_playing_exclude_taste_button"),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isExcludedFromTasteProfile) {
                                                Color.White.copy(alpha = 0.22f)
                                            } else {
                                                Color.Transparent
                                            },
                                        )
                                        .border(
                                            width = 1.6.dp,
                                            color = if (isExcludedFromTasteProfile) {
                                                Color.White
                                            } else {
                                                Color.White.copy(alpha = 0.72f)
                                            },
                                            shape = CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.cd_exclude_taste_profile),
                                        tint = if (isExcludedFromTasteProfile) Color.White else Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            val isNowDownloading = trackDownloadState is TrackDownloadVisualState.Downloading ||
                                trackDownloadState is TrackDownloadVisualState.Queued ||
                                trackDownloadState is TrackDownloadVisualState.Paused
                            val isNowDownloaded = trackDownloadState is TrackDownloadVisualState.Downloaded
                            IconButton(
                                onClick = {
                                    when {
                                        isNowDownloading -> onCancelDownload(track.mediaId)
                                        isNowDownloaded -> onRemoveDownload(track.mediaId)
                                        else -> onDownloadTrack(track)
                                    }
                                },
                                modifier = Modifier.testTag("now_playing_download_button"),
                            ) {
                                when {
                                    isNowDownloading -> CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = SpotifyGreen,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    isNowDownloaded -> Icon(
                                        imageVector = Icons.Rounded.DownloadDone,
                                        contentDescription = "Downloaded",
                                        tint = SpotifyGreen,
                                        modifier = Modifier.size(26.dp),
                                    )
                                    else -> Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = "Download",
                                        tint = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onToggleFavorite(track.mediaId) },
                                modifier = Modifier.testTag("now_playing_favorite_button"),
                            ) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                                    contentDescription = stringResource(R.string.cd_liked_songs),
                                    tint = if (isFavorite) Color(0xFF1DB954) else Color.White,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }

                    // Clickable status pills (Sleep Timer + Smart Shuffle)
                    if (playbackState.isSleepTimerActive || playbackState.smartShuffleEnabled) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (playbackState.isSleepTimerActive) {
                                val timerPillLabel = when {
                                    playbackState.sleepTimerEndOfTrack ->
                                        "${stringResource(R.string.sleep_timer_title)} • ${stringResource(R.string.sleep_timer_end_of_track)}"
                                    playbackState.sleepTimerRemainingMs != null ->
                                        "${stringResource(R.string.sleep_timer_title)} • ${formatSleepTimerCountdown(playbackState.sleepTimerRemainingMs)}"
                                    else -> stringResource(R.string.sleep_timer_title)
                                }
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
                            if (playbackState.smartShuffleEnabled) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = onToggleShuffle)
                                        .testTag("now_playing_smart_shuffle_pill"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = stringResource(R.string.smart_shuffle_label),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = stringResource(R.string.smart_shuffle_label),
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = Color.White,
                                        )
                                    }
                                }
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

                    // 4. Slim #1DB954 Seek Bar + Crisp Tabular 0:00 / Total Timestamps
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
                            activeTrackColor = SpotifyGreen,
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
                            style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                            color = SpotifyTextSecondary,
                        )
                        Text(
                            text = formatDurationMs(playbackState.durationMs),
                            style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                            color = SpotifyTextSecondary,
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
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = if (playbackState.smartShuffleEnabled) {
                                        stringResource(R.string.smart_shuffle_label)
                                    } else {
                                        stringResource(R.string.cd_shuffle)
                                    },
                                    tint = if (playbackState.shuffleEnabled || playbackState.smartShuffleEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White.copy(alpha = 0.75f)
                                    },
                                    modifier = Modifier.size(23.dp),
                                )
                                if (playbackState.smartShuffleEnabled) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(11.dp),
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                if (skip15sMode) onSeekBy(-15_000L) else onSkipPrevious()
                            },
                            modifier = Modifier
                                .size(52.dp)
                                .testTag("now_playing_prev_button"),
                        ) {
                            Icon(
                                imageVector = if (skip15sMode) Icons.Rounded.FastRewind else Icons.Rounded.SkipPrevious,
                                contentDescription = stringResource(
                                    if (skip15sMode) R.string.cd_seek_back_15s else R.string.cd_skip_previous,
                                ),
                                tint = if (skip15sMode) MaterialTheme.colorScheme.primary else Color.White,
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
                                .size(56.dp)
                                .testTag("now_playing_play_pause_button"),
                        ) {
                            if (playbackState.isBuffering && !playbackState.isPlaying) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.5.dp,
                                    color = Color.Black,
                                    modifier = Modifier.size(24.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(
                                        if (playbackState.isPlaying) R.string.cd_pause else R.string.cd_play,
                                    ),
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                if (skip15sMode) onSeekBy(15_000L) else onSkipNext()
                            },
                            modifier = Modifier
                                .size(52.dp)
                                .testTag("now_playing_next_button"),
                        ) {
                            Icon(
                                imageVector = if (skip15sMode) Icons.Rounded.FastForward else Icons.Rounded.SkipNext,
                                contentDescription = stringResource(
                                    if (skip15sMode) R.string.cd_seek_forward_15s else R.string.cd_skip_next,
                                ),
                                tint = if (skip15sMode) MaterialTheme.colorScheme.primary else Color.White,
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

                    Spacer(Modifier.height(10.dp))

                    // 5b. Compact -15s / 15s Mode / Speed Presets (0.5x–3.0x) / +15s Strip
                    val activeSpeed = playbackState.dspSettings.playbackSpeed
                    val speedChipLabel = String.format(Locale.US, "%.1fx", activeSpeed)
                    val isCustomSpeed = kotlin.math.abs(activeSpeed - 1.0f) >= 0.03f

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.10f),
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onSeekBy(-15_000L) }
                                .testTag("now_playing_seek_back_15s_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FastRewind,
                                    contentDescription = stringResource(R.string.cd_seek_back_15s),
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = stringResource(R.string.action_seek_back_15s),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                color = if (skip15sMode) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                } else {
                                    Color.White.copy(alpha = 0.10f)
                                },
                                shape = CircleShape,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { skip15sMode = !skip15sMode }
                                    .testTag("now_playing_toggle_15s_mode_button"),
                            ) {
                                Text(
                                    text = stringResource(R.string.action_toggle_15s_mode),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (skip15sMode) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                )
                            }

                            Surface(
                                color = if (showSpeedPresets || isCustomSpeed) {
                                    SpotifyGreen.copy(alpha = 0.24f)
                                } else {
                                    Color.White.copy(alpha = 0.10f)
                                },
                                shape = CircleShape,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { showSpeedPresets = !showSpeedPresets }
                                    .testTag("now_playing_speed_toggle_button"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Speed,
                                        contentDescription = stringResource(R.string.dsp_speed),
                                        tint = if (showSpeedPresets || isCustomSpeed) SpotifyGreen else Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = speedChipLabel,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold).tabularNumerals(),
                                        color = if (showSpeedPresets || isCustomSpeed) SpotifyGreen else Color.White,
                                    )
                                }
                            }

                            Surface(
                                color = if (playbackState.isSleepTimerActive) {
                                    SpotifyGreen.copy(alpha = 0.24f)
                                } else {
                                    Color.White.copy(alpha = 0.10f)
                                },
                                shape = CircleShape,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClick = onOpenSleepTimer)
                                    .testTag("now_playing_sleep_timer_quick_button"),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bedtime,
                                        contentDescription = stringResource(R.string.cd_sleep_timer),
                                        tint = if (playbackState.isSleepTimerActive) SpotifyGreen else Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }

                        Surface(
                            color = Color.White.copy(alpha = 0.10f),
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onSeekBy(15_000L) }
                                .testTag("now_playing_seek_forward_15s_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.action_seek_forward_15s),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.FastForward,
                                    contentDescription = stringResource(R.string.cd_seek_forward_15s),
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = showSpeedPresets) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .horizontalScroll(rememberScrollState())
                                .testTag("now_playing_speed_presets_row"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            com.example.playback.DspSettings.SPEED_PRESETS.forEach { preset ->
                                val label = String.format(Locale.US, "%.1fx", preset)
                                val selected = kotlin.math.abs(activeSpeed - preset) < 0.03f
                                Surface(
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White.copy(alpha = 0.12f)
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onSetPlaybackSpeed(preset) }
                                        .testTag("now_playing_speed_preset_$label"),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
                                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    val tunedLabel = remember(track.mediaId, track.uri, track.resolvedClientName) {
                        when {
                            !track.resolvedClientName.isNullOrBlank() -> track.resolvedClientName
                            track.uri.startsWith("ytiframe://") -> "YOUTUBE_IFRAME"
                            track.isLocal -> "LOCAL_OFFLINE"
                            else -> "DIRECT_STREAM"
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Tuned: $tunedLabel",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.testTag("now_playing_tuned_streamer_label"),
                        )
                        TextButton(
                            onClick = onOpenDsp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = "Switch Streamer",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = SpotifyGreen,
                            )
                        }
                    }

                    // 6. Spotify Output Device Bar: Live connected device in green (#1DB954) on left; Share & Queue on right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val spotifyGreen = Color(0xFF1DB954)
                        Row(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onOpenAudioOutput)
                                .padding(horizontal = 4.dp, vertical = 8.dp)
                                .testTag("now_playing_device_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = nowPlayingOutputIcon(activeOutputDeviceType),
                                contentDescription = stringResource(R.string.cd_audio_devices),
                                tint = spotifyGreen,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = activeOutputName,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = spotifyGreen,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(
                                            Intent.EXTRA_TEXT,
                                            "Listening to ${track.title} by ${track.artist} on Music Stream Pro",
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
                                    tint = Color.White.copy(alpha = 0.85f),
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
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(23.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // 7. Live Artwork-Tinted "Lyrics preview" Card with Romanize (EN)/Original toggle & "Show lyrics" pill
                    LyricsPeekCard(
                        lyricsState = lyricsState,
                        positionMs = playbackState.positionMs,
                        artworkPalette = artworkPalette,
                        onExpandLyrics = onOpenLyrics,
                        onToggleRomanize = onToggleRomanizeLyrics,
                        onRetryLyrics = { onRetryLyrics(track) },
                    )

                    Spacer(Modifier.height(16.dp))

                    // 8. Spotify "Credits" Card with "Show all" + persisted Follow/Following artist pills
                    TrackCreditsCard(
                        artists = creditArtists,
                        followedArtistIds = followedArtistIds,
                        onToggleFollowArtist = onToggleFollowArtist,
                        onArtistClick = { artistName ->
                            onDismiss()
                            onViewArtist(artistName, track.artworkUri)
                        },
                        onShowAll = { showAllCreditsDialog = true },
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

                    Spacer(Modifier.height(24.dp))
                }
                    } // end NowPlayingTab.OVERVIEW
                } // end when (selectedTab)
            }

            if (showAllCreditsDialog) {
                TrackCreditsDetailDialog(
                    track = track,
                    artists = creditArtists,
                    followedArtistIds = followedArtistIds,
                    onToggleFollowArtist = onToggleFollowArtist,
                    onArtistClick = { artistName ->
                        showAllCreditsDialog = false
                        onDismiss()
                        onViewArtist(artistName, track.artworkUri)
                    },
                    onDismiss = { showAllCreditsDialog = false },
                )
            }
        }
    }
}

private fun nowPlayingOutputIcon(deviceType: Int) = when (deviceType) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    -> Icons.Rounded.BluetoothAudio
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    -> Icons.Rounded.Headphones
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE,
    -> Icons.Rounded.Usb
    AudioDeviceInfo.TYPE_HDMI,
    AudioDeviceInfo.TYPE_HDMI_ARC,
    -> Icons.Rounded.Tv
    else -> Icons.Rounded.SpeakerGroup
}

internal fun parseCreditArtists(artistField: String): List<String> {
    val parts = artistField
        .split(Regex("\\s*(?:,|&|\\bfeat(?:\\.|\\b)|\\bft(?:\\.|\\b)|\\bfeaturing\\b|\\bx\\b)\\s*", RegexOption.IGNORE_CASE))
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase(Locale.ROOT) }
    return if (parts.isNotEmpty()) parts else listOf(artistField.ifBlank { "Unknown Artist" })
}

@Composable
private fun LyricsPeekCard(
    lyricsState: LyricsUiState,
    positionMs: Long,
    artworkPalette: ArtworkPaletteColors?,
    onExpandLyrics: () -> Unit,
    onToggleRomanize: () -> Unit = {},
    onRetryLyrics: () -> Unit = {},
) {
    val cardColor = remember(artworkPalette) {
        val accent = artworkPalette?.primary ?: artworkPalette?.containerTint ?: Color(0xFF2A5B47)
        val darkened = lerp(accent, Color(0xFF1A1A1A), 0.30f)
        if (darkened.luminance() > 0.55f) lerp(darkened, Color(0xFF141414), 0.38f) else darkened
    }

    val lines = lyricsState.result?.lines.orEmpty()
    val isSynced = lyricsState.result?.isSynced == true
    val showRomanized = lyricsState.showRomanized
    val adjustedPositionMs = (positionMs + lyricsState.syncOffsetMs).coerceAtLeast(0L)
    val activePreviewIdx = if (isSynced && lines.isNotEmpty()) {
        lines.indexOfLast { adjustedPositionMs >= it.startMs }.coerceAtLeast(0)
    } else {
        0
    }
    val previewLines = remember(lines, activePreviewIdx, isSynced, showRomanized) {
        if (lines.isEmpty()) {
            emptyList()
        } else {
            val window = if (isSynced) {
                lines.drop(activePreviewIdx).take(4)
            } else {
                lines.take(4)
            }
            window.map { line ->
                if (showRomanized) {
                    line.romanizedText?.takeIf { it.isNotBlank() }
                        ?: LyricsTransliterator.transliterate(line.text)
                } else {
                    line.text
                }
            }.filter { it.isNotBlank() }
        }
    }

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onExpandLyrics)
            .testTag("now_playing_lyrics_button"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.lyrics_preview_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = if (showRomanized) Color(0xFF1DB954) else Color.Black.copy(alpha = 0.28f),
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onToggleRomanize)
                            .testTag("now_playing_lyrics_romanize_pill"),
                    ) {
                        Text(
                            text = stringResource(
                                if (showRomanized) R.string.action_lyrics_original else R.string.action_romanize_en,
                            ),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (showRomanized) Color.Black else Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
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
            }

            if (lyricsState.isLoading) {
                Text(
                    text = "Loading synced lyrics…",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.85f),
                )
            } else if (previewLines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    previewLines.forEachIndexed { idx, lineText ->
                        Text(
                            text = lineText,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = if (idx == 0) 20.sp else 18.sp,
                                lineHeight = 25.sp,
                            ),
                            color = if (idx == 0) Color.White else Color.White.copy(alpha = 0.68f),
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

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onExpandLyrics,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color.Black,
                    ),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("now_playing_show_lyrics_pill"),
                ) {
                    Text(
                        text = stringResource(R.string.action_show_lyrics),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }

                if (previewLines.isEmpty() && !lyricsState.isLoading) {
                    OutlinedButton(
                        onClick = onRetryLyrics,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .testTag("now_playing_lyrics_retry_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_retry_lyrics),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackCreditsCard(
    artists: List<String>,
    followedArtistIds: Set<String>,
    onToggleFollowArtist: (String, String?) -> Unit,
    onArtistClick: (String) -> Unit,
    onShowAll: () -> Unit,
) {
    Surface(
        color = SpotifySurfaceCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SpotifyHairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_playing_credits_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.credits_card_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                TextButton(
                    onClick = onShowAll,
                    modifier = Modifier.testTag("now_playing_credits_show_all"),
                ) {
                    Text(
                        text = stringResource(R.string.action_show_all),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFF1DB954),
                    )
                }
            }

            artists.take(3).forEachIndexed { idx, artistName ->
                val followKey = remember(artistName) { "local:${artistName.trim().lowercase(Locale.ROOT)}" }
                val isFollowing = followedArtistIds.contains(followKey)
                val roleLabel = if (idx == 0) {
                    stringResource(R.string.credits_main_artist)
                } else {
                    stringResource(R.string.credits_featured_artist)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onArtistClick(artistName) }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                    ) {
                        Text(
                            text = artistName,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = roleLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB3B3B3),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    OutlinedButton(
                        onClick = { onToggleFollowArtist(followKey, artistName) },
                        shape = CircleShape,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isFollowing) Color(0xFF1DB954) else Color.White.copy(alpha = 0.55f),
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (isFollowing) Color(0xFF1DB954).copy(alpha = 0.16f) else Color.Transparent,
                            contentColor = if (isFollowing) Color(0xFF1DB954) else Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .testTag("now_playing_credit_follow_$idx"),
                    ) {
                        Text(
                            text = stringResource(if (isFollowing) R.string.action_following else R.string.action_follow),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackCreditsDetailDialog(
    track: AudioTrack,
    artists: List<String>,
    followedArtistIds: Set<String>,
    onToggleFollowArtist: (String, String?) -> Unit,
    onArtistClick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1E1E),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Column {
                Text(
                    text = stringResource(R.string.credits_card_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB3B3B3),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                artists.forEachIndexed { idx, artistName ->
                    val followKey = "local:${artistName.trim().lowercase(Locale.ROOT)}"
                    val isFollowing = followedArtistIds.contains(followKey)
                    val roleLabel = if (idx == 0) {
                        stringResource(R.string.credits_main_artist)
                    } else {
                        stringResource(R.string.credits_featured_artist)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onArtistClick(artistName) },
                        ) {
                            Text(
                                text = artistName,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                            )
                            Text(
                                text = roleLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB3B3B3),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { onToggleFollowArtist(followKey, artistName) },
                            shape = CircleShape,
                            border = BorderStroke(
                                1.dp,
                                if (isFollowing) Color(0xFF1DB954) else Color.White.copy(alpha = 0.55f),
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (isFollowing) Color(0xFF1DB954) else Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = stringResource(if (isFollowing) R.string.action_following else R.string.action_follow),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                    }
                }

                if (track.album.isNotBlank()) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                    Column {
                        Text(
                            text = stringResource(R.string.credits_album_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB3B3B3),
                        )
                        Text(
                            text = track.album,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = Color.White,
                        )
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                Column {
                    Text(
                        text = stringResource(R.string.credits_source_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFB3B3B3),
                    )
                    Text(
                        text = track.resolvedClientName?.takeIf { it.isNotBlank() } ?: track.source.name,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = Color.White,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.credits_dialog_close),
                    color = Color(0xFF1DB954),
                    fontWeight = FontWeight.Bold,
                )
            }
        },
    )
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
    onStartSongRadio: () -> Unit,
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
            text = { Text(stringResource(R.string.action_go_to_song_radio)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Radio,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            onClick = {
                onDismiss()
                onStartSongRadio()
            },
            modifier = Modifier.testTag("player_menu_song_radio"),
        )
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
    favoriteMediaIds: Set<String> = emptySet(),
    bulkLikeProgress: BulkLikeProgress? = null,
    onBulkLikeTracks: (List<AudioTrack>) -> Unit = {},
    onToggleAutoplay: () -> Unit = {},
    onDismiss: () -> Unit,
    onJumpToIndex: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit = { _, _ -> },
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.nav_queue),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "${playbackState.queue.size} songs",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (playbackState.smartShuffleEnabled) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.smart_shuffle_label),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (playbackState.queue.isNotEmpty()) {
                                HeartPlusActionButton(
                                    tracks = playbackState.queue,
                                    favoriteMediaIds = favoriteMediaIds,
                                    bulkLikeProgress = bulkLikeProgress,
                                    onConfirmBulkLike = onBulkLikeTracks,
                                    compact = true,
                                    testTag = "queue_heart_plus_button",
                                )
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

                    // Endless Autoplay toggle bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AllInclusive,
                                contentDescription = null,
                                tint = if (playbackState.autoplayEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp),
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.autoplay_title),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                                Text(
                                    text = if (playbackState.isFetchingAutoplay) {
                                        "Fetching related songs…"
                                    } else {
                                        stringResource(R.string.autoplay_desc)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (playbackState.isFetchingAutoplay) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (playbackState.isFetchingAutoplay) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .size(16.dp),
                            )
                        }
                        Switch(
                            checked = playbackState.autoplayEnabled,
                            onCheckedChange = { onToggleAutoplay() },
                            modifier = Modifier.testTag("queue_autoplay_switch"),
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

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
                        val keyedQueue = remember(queue) {
                            val counts = mutableMapOf<String, Int>()
                            queue.map { item ->
                                val occ = (counts[item.mediaId] ?: 0) + 1
                                counts[item.mediaId] = occ
                                "${item.mediaId}#$occ" to item
                            }
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("queue_list"),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            itemsIndexed(
                                items = keyedQueue,
                                key = { _, (stableKey, _) -> stableKey },
                            ) { index, (_, track) ->
                                val isCurrent = index == playbackState.currentIndex
                                val isResolving = track.mediaId == resolvingMediaId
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
                                    if (isResolving) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .padding(end = 6.dp)
                                                .size(18.dp),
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
                                    if (queue.size > 1) {
                                        IconButton(
                                            onClick = { onMoveItem(index, index - 1) },
                                            enabled = index > 0,
                                            modifier = Modifier.testTag("queue_move_up_$index"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                                contentDescription = "Move up",
                                                tint = if (index > 0) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { onMoveItem(index, index + 1) },
                                            enabled = index < queue.lastIndex,
                                            modifier = Modifier.testTag("queue_move_down_$index"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = "Move down",
                                                tint = if (index < queue.lastIndex) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                                modifier = Modifier.size(20.dp),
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
