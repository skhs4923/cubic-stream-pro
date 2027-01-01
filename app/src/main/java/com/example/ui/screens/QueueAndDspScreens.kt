package com.example.ui.screens

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import android.widget.Toast
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cubicmusic.extensions.discord.DiscordConnectionState
import com.example.BuildConfig
import com.example.R
import com.example.data.AudioTrack
import com.example.data.cloud.CloudSyncState
import com.example.data.cloud.CloudSyncStatus
import com.example.playback.DspSettings
import com.example.playback.EngineStorageSettings
import com.example.playback.EqualizerPreset
import com.example.playback.PlaybackUiState
import com.example.playback.StreamerEngineMode
import com.example.system.ReleaseCheckState
import com.example.ui.StorageOverviewState
import com.example.ui.components.BulkLikeProgress
import com.example.ui.components.HeartPlusActionButton
import com.example.ui.components.TrackArtwork
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.PlayerSurfaceStyle
import com.example.ui.theme.ThemeSettings
import com.example.ui.theme.VisualizerStyle
import com.example.widget.CubicMusicWidgetProvider
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
fun QueueScreen(
    playbackState: PlaybackUiState,
    resolvingMediaId: String? = null,
    favoriteMediaIds: Set<String> = emptySet(),
    bulkLikeProgress: BulkLikeProgress? = null,
    onBulkLikeTracks: (List<AudioTrack>) -> Unit = {},
    onToggleAutoplay: () -> Unit = {},
    onJumpToIndex: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit = { _, _ -> },
    onRemoveAt: (Int) -> Unit,
    onClearQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val queue = playbackState.queue
    val keyedQueue = remember(queue) {
        val counts = mutableMapOf<String, Int>()
        queue.map { item ->
            val occ = (counts[item.mediaId] ?: 0) + 1
            counts[item.mediaId] = occ
            "${item.mediaId}#$occ" to item
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("queue_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "queue_header") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.nav_queue),
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "${queue.size} songs",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (playbackState.smartShuffleEnabled) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = stringResource(R.string.smart_shuffle_label),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    if (queue.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            HeartPlusActionButton(
                                tracks = queue,
                                favoriteMediaIds = favoriteMediaIds,
                                bulkLikeProgress = bulkLikeProgress,
                                onConfirmBulkLike = onBulkLikeTracks,
                                compact = true,
                                testTag = "queue_screen_heart_plus_button",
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
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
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
                            Text(
                                text = stringResource(R.string.autoplay_title),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            )
                        }
                        Switch(
                            checked = playbackState.autoplayEnabled,
                            onCheckedChange = { onToggleAutoplay() },
                            modifier = Modifier.testTag("queue_screen_autoplay_switch"),
                        )
                    }
                }
            }
        }

        if (queue.isEmpty()) {
            item(key = "empty_queue") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = stringResource(R.string.empty_queue_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = stringResource(R.string.empty_queue_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            itemsIndexed(
                items = keyedQueue,
                key = { _, (stableKey, _) -> stableKey },
            ) { index, (_, track) ->
                val isCurrent = index == playbackState.currentIndex
                val isResolving = track.mediaId == resolvingMediaId
                Surface(
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onJumpToIndex(index) }
                        .testTag("queue_item_$index"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackArtwork(
                            artworkUri = track.artworkUri,
                            modifier = Modifier.size(44.dp),
                            shape = RoundedCornerShape(10.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${track.artist} • ${formatDurationMs(track.durationMs)}",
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
                                modifier = Modifier.padding(end = 6.dp),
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
                                    tint = if (index > 0) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    },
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
                                    tint = if (index < queue.lastIndex) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    },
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
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Clean, minimal Settings screen combining Appearance (Theme + Player Surface Switcher),
 * Audio & DSP controls, Offline & Storage, and App Tools.
 */
@Composable
fun AudioEngineDspScreen(
    playbackState: PlaybackUiState,
    storageSettings: EngineStorageSettings,
    storageOverview: StorageOverviewState,
    themeSettings: ThemeSettings = ThemeSettings(),
    releaseCheckState: ReleaseCheckState = ReleaseCheckState(),
    onOpenThemeDialog: () -> Unit = {},
    onUpdateThemeSettings: (ThemeSettings) -> Unit = {},
    onUpdateDsp: (DspSettings) -> Unit,
    onResetDsp: () -> Unit,
    onSelectSleepTimer: (Int) -> Unit,
    onSelectSleepTimerEndOfTrack: () -> Unit = {},
    onOpenSleepTimerSheet: () -> Unit = {},
    onUpdateStorageSettings: (EngineStorageSettings) -> Unit,
    onSaveAllCached: () -> Unit = {},
    onClearPlaybackCache: () -> Unit,
    onVerifyDownloads: () -> Unit,
    onOpenSettingsAssistant: () -> Unit = {},
    onOpenSoundCapsule: () -> Unit = {},
    onEnterTvMode: () -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onDownloadUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    onOpenReleaseUrl: (String) -> Unit = {},
    discordConnectionState: DiscordConnectionState = DiscordConnectionState.Disconnected,
    onConnectDiscord: (String, String?) -> Unit = { _, _ -> },
    onDisconnectDiscord: () -> Unit = {},
    cloudSyncState: CloudSyncState = CloudSyncState(),
    onGoogleSignIn: () -> Unit = {},
    onGoogleBrowserSignIn: () -> Unit = {},
    onCloudSignOut: () -> Unit = {},
    onCloudSyncNow: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dsp = playbackState.dspSettings
    val sleepPresets = listOf(0 to "Off", 5 to "5m", 10 to "10m", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m")
    val cachePresetsMb = listOf(128, 256, 512, 1024, 2048)
    var selectedSleepPresetMinutes by rememberSaveable { mutableStateOf<Int?>(null) }
    var discordTokenInput by rememberSaveable { mutableStateOf("") }
    var discordAppIdInput by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(playbackState.isSleepTimerActive, playbackState.sleepTimerEndOfTrack) {
        if (!playbackState.isSleepTimerActive || playbackState.sleepTimerEndOfTrack) {
            selectedSleepPresetMinutes = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Minimal Settings Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.nav_settings),
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            )
            IconButton(
                onClick = onOpenSettingsAssistant,
                modifier = Modifier.testTag("open_settings_assistant_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = stringResource(R.string.settings_assistant_title),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // 0. CLOUD SYNC (Live Two-Way Sync with Music Stream Pro Web)
        SettingsSectionLabel(text = stringResource(R.string.cloud_sync_title))
        SettingsGroupCard {
            val syncIcon = when (cloudSyncState.status) {
                CloudSyncStatus.SYNCED -> Icons.Rounded.CloudDone
                CloudSyncStatus.SYNCING, CloudSyncStatus.SIGNING_IN -> Icons.Rounded.CloudSync
                else -> Icons.Rounded.CloudOff
            }
            val syncBadge = when (cloudSyncState.status) {
                CloudSyncStatus.SYNCED -> stringResource(R.string.cloud_sync_status_live)
                CloudSyncStatus.SYNCING -> stringResource(R.string.cloud_sync_status_syncing)
                CloudSyncStatus.SIGNING_IN -> stringResource(R.string.cloud_sync_status_signing_in)
                CloudSyncStatus.NOT_CONFIGURED -> stringResource(R.string.cloud_sync_status_setup)
                CloudSyncStatus.ERROR -> "Sync error"
                CloudSyncStatus.SIGNED_OUT -> stringResource(R.string.cloud_sync_status_signed_out)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_cloud_sync_card"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = syncIcon,
                        contentDescription = null,
                        tint = if (cloudSyncState.status == CloudSyncStatus.SYNCED) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(24.dp),
                    )
                    Column {
                        Text(
                            text = if (cloudSyncState.isSignedIn) {
                                cloudSyncState.displayName?.ifBlank { null }
                                    ?: cloudSyncState.email
                                    ?: "Signed in with Google"
                            } else {
                                stringResource(R.string.cloud_sync_title)
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        )
                        Text(
                            text = if (cloudSyncState.isSignedIn) {
                                "${cloudSyncState.email.orEmpty()} • $syncBadge".trim(' ', '•')
                            } else {
                                stringResource(R.string.cloud_sync_subtitle)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Surface(
                    color = if (cloudSyncState.status == CloudSyncStatus.SYNCED) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = syncBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (cloudSyncState.status == CloudSyncStatus.SYNCED) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            if (cloudSyncState.isSignedIn) {
                val statsLine = buildString {
                    append("${cloudSyncState.syncedPlaylistsCount} playlists • ")
                    append("${cloudSyncState.syncedLikedCount} liked • ")
                    append("${cloudSyncState.syncedFoldersCount} folders")
                    cloudSyncState.lastSyncedAtMs?.let { ts ->
                        val fmt = java.text.SimpleDateFormat("HH:mm:ss", Locale.US)
                        append(" • Last synced ${fmt.format(java.util.Date(ts))}")
                    }
                }
                Text(
                    text = statsLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!cloudSyncState.errorMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_cloud_error_banner"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = "Sign-in error",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Sign-In Diagnostic",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                text = cloudSyncState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            } else if (!cloudSyncState.statusMessage.isNullOrBlank() && !cloudSyncState.isSignedIn) {
                Text(
                    text = cloudSyncState.statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (cloudSyncState.isSignedIn) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onCloudSyncNow,
                        enabled = cloudSyncState.status != CloudSyncStatus.SYNCING,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_cloud_sync_now_button"),
                    ) {
                        if (cloudSyncState.status == CloudSyncStatus.SYNCING) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.cloud_sync_now))
                    }
                    OutlinedButton(
                        onClick = onCloudSignOut,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("settings_cloud_sign_out_button"),
                    ) {
                        Text(stringResource(R.string.cloud_sync_sign_out))
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onGoogleSignIn,
                        enabled = cloudSyncState.status != CloudSyncStatus.SIGNING_IN,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_cloud_google_sign_in_button"),
                    ) {
                        if (cloudSyncState.status == CloudSyncStatus.SIGNING_IN) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.cloud_sync_sign_in_google))
                    }

                    if (cloudSyncState.recommendBrowserSignIn || !cloudSyncState.errorMessage.isNullOrBlank()) {
                        FilledTonalButton(
                            onClick = onGoogleBrowserSignIn,
                            enabled = cloudSyncState.status != CloudSyncStatus.SIGNING_IN,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_cloud_google_browser_sign_in_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.cloud_sync_continue_google_browser),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = onGoogleBrowserSignIn,
                            enabled = cloudSyncState.status != CloudSyncStatus.SIGNING_IN,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_cloud_google_browser_sign_in_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.cloud_sync_continue_google_browser))
                        }
                    }
                }
            }
        }

        // Quick Profile Highlight: Monthly Sound Capsule
        SettingsGroupCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenSoundCapsule)
                    .padding(vertical = 4.dp)
                    .testTag("settings_sound_capsule_row"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoGraph,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.sound_capsule_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        )
                        Text(
                            text = stringResource(R.string.sound_capsule_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 1. APPEARANCE (Theme Palette + Player Surface Switcher + Visualizer + Canvas)
        SettingsSectionLabel(text = stringResource(R.string.settings_appearance_title))
        SettingsGroupCard {
            // Theme Palette picker row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenThemeDialog)
                    .padding(vertical = 4.dp)
                    .testTag("settings_theme_palette_row"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text("Theme & Palette", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${themeSettings.paletteMode.label} • ${themeSettings.brightnessMode.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Player Surface Switcher (moved cleanly from Now Playing top bar into Settings -> Appearance)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.player_surface_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlayerSurfaceStyle.entries.forEach { surface ->
                        FilterChip(
                            selected = themeSettings.playerSurfaceStyle == surface,
                            onClick = {
                                onUpdateThemeSettings(themeSettings.copy(playerSurfaceStyle = surface))
                            },
                            label = { Text(surface.label) },
                            modifier = Modifier.testTag("surface_chip_${surface.name.lowercase(Locale.US)}"),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.visualizer_style_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VisualizerStyle.entries.forEach { viz ->
                        FilterChip(
                            selected = themeSettings.visualizerStyle == viz,
                            onClick = {
                                onUpdateThemeSettings(themeSettings.copy(visualizerStyle = viz))
                            },
                            label = { Text(viz.label) },
                            modifier = Modifier.testTag("visualizer_chip_${viz.name.lowercase(Locale.US)}"),
                        )
                    }
                }
            }

            SettingsSwitchRow(
                title = stringResource(R.string.canvas_bg_title),
                subtitle = stringResource(R.string.canvas_bg_desc),
                checked = themeSettings.canvasEnabled,
                onCheckedChange = { onUpdateThemeSettings(themeSettings.copy(canvasEnabled = it)) },
                testTag = "canvas_bg_switch",
            )

            SettingsSwitchRow(
                title = stringResource(R.string.comments_toggle_title),
                subtitle = stringResource(R.string.comments_toggle_desc),
                checked = themeSettings.commentsEnabled,
                onCheckedChange = { onUpdateThemeSettings(themeSettings.copy(commentsEnabled = it)) },
                testTag = "comments_enabled_switch",
            )
        }

        // 2. AUDIO & DSP
        SettingsSectionLabel(text = stringResource(R.string.settings_audio_dsp_title))
        SettingsGroupCard {
            DspSliderRow(
                title = stringResource(R.string.dsp_crossfade),
                valueLabel = if (dsp.crossfadeSeconds < 0.5f) {
                    "Off (Gapless)"
                } else {
                    String.format(Locale.US, "%.1fs", dsp.crossfadeSeconds)
                },
                value = dsp.crossfadeSeconds,
                valueRange = 0f..12f,
                steps = 23,
                testTag = "dsp_crossfade_slider",
                onValueChange = { raw ->
                    val snapped = (raw * 2f).roundToInt() / 2f
                    onUpdateDsp(dsp.copy(crossfadeSeconds = snapped))
                },
            )

            DspSliderRow(
                title = stringResource(R.string.dsp_speed),
                valueLabel = String.format(Locale.US, "%.2fx", dsp.playbackSpeed),
                value = dsp.playbackSpeed.coerceIn(DspSettings.MIN_SPEED, DspSettings.MAX_SPEED),
                valueRange = DspSettings.MIN_SPEED..DspSettings.MAX_SPEED,
                steps = 49,
                testTag = "dsp_speed_slider",
                onValueChange = { raw ->
                    val snapped = ((raw * 20f).roundToInt() / 20f)
                        .coerceIn(DspSettings.MIN_SPEED, DspSettings.MAX_SPEED)
                    onUpdateDsp(dsp.copy(playbackSpeed = snapped))
                },
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.playback_speed_presets_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DspSettings.SPEED_PRESETS.forEach { preset ->
                        val label = String.format(Locale.US, "%.1fx", preset)
                        val isSelected = kotlin.math.abs(dsp.playbackSpeed - preset) < 0.03f
                        FilterChip(
                            selected = isSelected,
                            onClick = { onUpdateDsp(dsp.copy(playbackSpeed = preset)) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("dsp_speed_preset_$label"),
                        )
                    }
                }
            }

            DspSliderRow(
                title = stringResource(R.string.dsp_pitch),
                valueLabel = String.format(Locale.US, "%.2fx", dsp.playbackPitch),
                value = dsp.playbackPitch,
                valueRange = 0.5f..2.0f,
                steps = 29,
                testTag = "dsp_pitch_slider",
                onValueChange = { raw ->
                    val snapped = (raw * 20f).roundToInt() / 20f
                    onUpdateDsp(dsp.copy(playbackPitch = snapped))
                },
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            SettingsSwitchRow(
                title = stringResource(R.string.dsp_skip_silence),
                subtitle = stringResource(R.string.dsp_skip_silence_desc),
                checked = dsp.skipSilenceEnabled,
                onCheckedChange = { onUpdateDsp(dsp.copy(skipSilenceEnabled = it)) },
                testTag = "dsp_skip_silence_switch",
            )

            SettingsSwitchRow(
                title = stringResource(R.string.dsp_volume_norm),
                subtitle = stringResource(R.string.dsp_volume_norm_desc),
                checked = dsp.volumeNormalizationEnabled,
                onCheckedChange = { onUpdateDsp(dsp.copy(volumeNormalizationEnabled = it)) },
                testTag = "dsp_volume_norm_switch",
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 5-Band Hardware Equalizer + Presets + Bass Boost
            val eqBands = dsp.normalizedEqBands
            val bassPercent = ((dsp.clampedBassBoostStrength / 1000f) * 100f).roundToInt()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Equalizer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.dsp_equalizer_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            text = stringResource(R.string.dsp_equalizer_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = dsp.equalizerEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateDsp(dsp.copy(equalizerEnabled = enabled))
                    },
                    modifier = Modifier.testTag("dsp_equalizer_switch"),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.dsp_eq_presets),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EqualizerPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = dsp.equalizerPreset == preset,
                            onClick = {
                                if (preset == EqualizerPreset.CUSTOM) {
                                    onUpdateDsp(
                                        dsp.copy(
                                            equalizerEnabled = true,
                                            equalizerPreset = EqualizerPreset.CUSTOM,
                                        ),
                                    )
                                } else {
                                    onUpdateDsp(
                                        dsp.copy(
                                            equalizerEnabled = true,
                                            equalizerPreset = preset,
                                            eqBandLevelsDb = preset.bandLevelsDb,
                                            bassBoostStrength = preset.defaultBassBoost,
                                        ),
                                    )
                                }
                            },
                            label = { Text(preset.label) },
                            modifier = Modifier.testTag("eq_preset_${preset.name.lowercase(Locale.US)}"),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                EqualizerPreset.BAND_LABELS.forEachIndexed { bandIdx, freqLabel ->
                    val bandDb = eqBands[bandIdx]
                    val signPrefix = if (bandDb > 0.05f) "+" else ""
                    DspSliderRow(
                        title = freqLabel,
                        valueLabel = String.format(Locale.US, "%s%.1f dB", signPrefix, bandDb),
                        value = bandDb,
                        valueRange = -12f..12f,
                        steps = 47,
                        testTag = "eq_band_slider_$bandIdx",
                        onValueChange = { raw ->
                            val snapped = (raw * 2f).roundToInt() / 2f
                            val updatedBands = eqBands.toMutableList().apply {
                                this[bandIdx] = snapped.coerceIn(-12f, 12f)
                            }
                            onUpdateDsp(
                                dsp.copy(
                                    equalizerEnabled = true,
                                    equalizerPreset = EqualizerPreset.CUSTOM,
                                    eqBandLevelsDb = updatedBands,
                                ),
                            )
                        },
                    )
                }

                DspSliderRow(
                    title = stringResource(R.string.dsp_bass_boost),
                    valueLabel = "$bassPercent%",
                    value = dsp.clampedBassBoostStrength.toFloat(),
                    valueRange = 0f..1000f,
                    steps = 19,
                    testTag = "dsp_bass_boost_slider",
                    onValueChange = { raw ->
                        val snapped = ((raw / 50f).roundToInt() * 50).coerceIn(0, 1000)
                        onUpdateDsp(
                            dsp.copy(
                                equalizerEnabled = if (snapped > 0) true else dsp.equalizerEnabled,
                                bassBoostStrength = snapped,
                            ),
                        )
                    },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Sleep Timer
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.dsp_sleep_timer),
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    when {
                        playbackState.sleepTimerEndOfTrack -> {
                            Text(
                                text = stringResource(R.string.sleep_timer_end_of_track),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        playbackState.sleepTimerRemainingMs != null -> {
                            Text(
                                text = "${com.example.ui.components.formatSleepTimerCountdown(playbackState.sleepTimerRemainingMs)} left",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val remainingCeilMins = playbackState.sleepTimerRemainingMs?.let {
                        ceil(it / 60_000.0).toInt().coerceAtLeast(1)
                    }
                    val activePresetMinutes = when {
                        !playbackState.isSleepTimerActive || playbackState.sleepTimerEndOfTrack -> null
                        selectedSleepPresetMinutes != null -> selectedSleepPresetMinutes
                        remainingCeilMins != null -> sleepPresets.map { it.first }.firstOrNull { it > 0 && it == remainingCeilMins }
                        else -> null
                    }
                    sleepPresets.forEach { (mins, label) ->
                        val isSelected = if (mins == 0) {
                            !playbackState.isSleepTimerActive
                        } else {
                            playbackState.isSleepTimerActive &&
                                !playbackState.sleepTimerEndOfTrack &&
                                activePresetMinutes == mins
                        }
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedSleepPresetMinutes = if (mins > 0) mins else null
                                onSelectSleepTimer(mins)
                            },
                            label = { Text(label) },
                            modifier = Modifier.testTag("sleep_timer_chip_$mins"),
                        )
                    }
                    FilterChip(
                        selected = playbackState.sleepTimerEndOfTrack,
                        onClick = {
                            selectedSleepPresetMinutes = null
                            onSelectSleepTimerEndOfTrack()
                        },
                        label = { Text(stringResource(R.string.sleep_timer_end_of_track)) },
                        modifier = Modifier.testTag("sleep_timer_chip_end_of_track"),
                    )
                    FilterChip(
                        selected = playbackState.isSleepTimerActive &&
                            !playbackState.sleepTimerEndOfTrack &&
                            activePresetMinutes == null,
                        onClick = onOpenSleepTimerSheet,
                        label = { Text("Custom…") },
                        modifier = Modifier.testTag("sleep_timer_chip_custom"),
                    )
                }
            }

            OutlinedButton(
                onClick = onResetDsp,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dsp_reset_button"),
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.dsp_reset))
            }
        }

        // 3. OFFLINE & STORAGE
        SettingsSectionLabel(text = "Offline & Storage")
        SettingsGroupCard {
            SettingsSwitchRow(
                title = "Offline Mode",
                subtitle = "Play only local, downloaded, and cached tracks",
                checked = storageSettings.offlineModeEnabled,
                onCheckedChange = { onUpdateStorageSettings(storageSettings.copy(offlineModeEnabled = it)) },
                testTag = "offline_mode_switch",
            )

            SettingsSwitchRow(
                title = stringResource(R.string.data_saver_title),
                subtitle = stringResource(R.string.data_saver_desc),
                checked = storageSettings.dataSaverEnabled,
                onCheckedChange = { onUpdateStorageSettings(storageSettings.copy(dataSaverEnabled = it)) },
                testTag = "data_saver_switch",
            )

            SettingsSwitchRow(
                title = "Video Mode",
                subtitle = "Keep off for audio-only playback",
                checked = storageSettings.videoModeEnabled,
                onCheckedChange = { onUpdateStorageSettings(storageSettings.copy(videoModeEnabled = it)) },
                testTag = "video_mode_switch",
            )

            SettingsSwitchRow(
                title = stringResource(R.string.autoplay_title),
                subtitle = stringResource(R.string.autoplay_desc),
                checked = storageSettings.autoplayEnabled,
                onCheckedChange = { onUpdateStorageSettings(storageSettings.copy(autoplayEnabled = it)) },
                testTag = "autoplay_switch",
            )

            // Streamer Engine Selector + Live Tuned Status
            val currentStreamLabel = remember(playbackState.currentTrack, storageSettings.streamerMode) {
                val track = playbackState.currentTrack
                when {
                    track?.resolvedClientName?.isNotBlank() == true -> track.resolvedClientName
                    track?.uri?.startsWith("ytiframe://") == true -> "YOUTUBE_IFRAME"
                    track?.uri?.startsWith("http") == true -> "DIRECT_HTTP"
                    track?.isLocal == true -> "LOCAL_FILE"
                    else -> storageSettings.streamerMode.label
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(12.dp)
                    .testTag("streamer_engine_selector"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Streamer Engine",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = storageSettings.streamerMode.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        color = com.example.ui.theme.SpotifyGreen.copy(alpha = 0.16f),
                        shape = CircleShape,
                    ) {
                        Text(
                            text = "Tuned: $currentStreamLabel",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = com.example.ui.theme.SpotifyGreen,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StreamerEngineMode.entries.forEach { mode ->
                        val selected = storageSettings.streamerMode == mode
                        Surface(
                            color = if (selected) com.example.ui.theme.SpotifyGreen else MaterialTheme.colorScheme.surface,
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    onUpdateStorageSettings(storageSettings.copy(streamerMode = mode))
                                }
                                .testTag("streamer_chip_${mode.id.lowercase()}"),
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (selected) Color.Black else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            SettingsSwitchRow(
                title = "Auto-Resume on Reconnect",
                subtitle = "Resume playback automatically after network drops",
                checked = storageSettings.autoResumeOnNetworkRestore,
                onCheckedChange = { onUpdateStorageSettings(storageSettings.copy(autoResumeOnNetworkRestore = it)) },
                testTag = "network_auto_resume_switch",
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val usedMb = storageOverview.totalCachedBytes / (1024f * 1024f)
                Text(
                    text = "Playback Cache: ${storageSettings.maxPlaybackCacheMb} MB (${
                        String.format(Locale.US, "%.1f", usedMb)
                    } MB used)",
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    cachePresetsMb.forEach { mb ->
                        FilterChip(
                            selected = storageSettings.maxPlaybackCacheMb == mb,
                            onClick = { onUpdateStorageSettings(storageSettings.copy(maxPlaybackCacheMb = mb)) },
                            label = { Text(if (mb >= 1024) "${mb / 1024} GB" else "$mb MB") },
                        )
                    }
                }
            }

            if (storageOverview.cachedCount > 0) {
                FilledTonalButton(
                    onClick = onSaveAllCached,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_save_all_cached_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${stringResource(R.string.action_save_all_cached)} (${storageOverview.cachedCount})",
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onClearPlaybackCache,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("clear_cache_button"),
                ) {
                    Text("Clear Cache", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onVerifyDownloads,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("verify_downloads_button"),
                ) {
                    Text("Verify Files", maxLines = 1)
                }
            }
        }

        // 4. CONNECTED DEVICES & UPDATES
        SettingsSectionLabel(text = "Devices & Updates")
        SettingsGroupCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Android Auto", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Browse favorites, playlists, and downloads in your car",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            val appWidgetManager = AppWidgetManager.getInstance(context)
                            if (appWidgetManager.isRequestPinAppWidgetSupported) {
                                val provider = ComponentName(context, CubicMusicWidgetProvider::class.java)
                                appWidgetManager.requestPinAppWidget(provider, null, null)
                            } else {
                                Toast.makeText(
                                    context,
                                    "Add the Music Stream Pro widget from your launcher's widget picker",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        } else {
                            Toast.makeText(
                                context,
                                "Add the Music Stream Pro widget from your launcher's widget picker",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                    .padding(vertical = 4.dp)
                    .testTag("pin_home_widget_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Widgets, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Home Screen Widget", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Tap to pin artwork & playback controls to your home screen",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "Pin",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            FilledTonalButton(
                onClick = onEnterTvMode,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("launch_tv_mode_button"),
            ) {
                Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.tv_mode_title))
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Discord Rich Presence
            val isDiscordActive = discordConnectionState is DiscordConnectionState.Ready ||
                discordConnectionState is DiscordConnectionState.Connecting ||
                discordConnectionState is DiscordConnectionState.Reconnecting
            val discordStatusText = when (discordConnectionState) {
                is DiscordConnectionState.Disconnected -> "Disconnected"
                is DiscordConnectionState.Connecting -> "Connecting to Discord Gateway…"
                is DiscordConnectionState.Ready -> "Connected • Broadcasting Listening status"
                is DiscordConnectionState.Reconnecting -> "Reconnecting (attempt ${discordConnectionState.attempt})…"
                is DiscordConnectionState.Error -> "Error: ${discordConnectionState.message}"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.HeadsetMic,
                    contentDescription = null,
                    tint = if (discordConnectionState is DiscordConnectionState.Ready) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("Discord Rich Presence", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = discordStatusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (discordConnectionState) {
                            is DiscordConnectionState.Ready -> MaterialTheme.colorScheme.primary
                            is DiscordConnectionState.Error -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            if (!isDiscordActive) {
                OutlinedTextField(
                    value = discordTokenInput,
                    onValueChange = { discordTokenInput = it },
                    label = { Text("Discord Token") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("discord_token_input"),
                )
                OutlinedTextField(
                    value = discordAppIdInput,
                    onValueChange = { discordAppIdInput = it },
                    label = { Text("Application ID (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("discord_app_id_input"),
                )
                FilledTonalButton(
                    onClick = {
                        val token = discordTokenInput.trim()
                        if (token.isNotEmpty()) {
                            onConnectDiscord(token, discordAppIdInput.trim().ifBlank { null })
                        }
                    },
                    enabled = discordTokenInput.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("discord_connect_button"),
                ) {
                    Text("Connect Discord RPC")
                }
            } else {
                OutlinedButton(
                    onClick = onDisconnectDiscord,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("discord_disconnect_button"),
                ) {
                    Text("Disconnect Discord RPC")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = stringResource(R.string.release_checker_title),
                    style = MaterialTheme.typography.titleSmall,
                )
            }

            Text(
                text = releaseCheckState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = if (releaseCheckState.isUpdateAvailable) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )

            if (releaseCheckState.isDownloading) {
                LinearProgressIndicator(
                    progress = { (releaseCheckState.downloadProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if ((releaseCheckState.isUpdateAvailable && releaseCheckState.apkDownloadUrl != null) ||
                releaseCheckState.downloadedApkPath != null ||
                releaseCheckState.isDownloading
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (releaseCheckState.apkDownloadUrl != null || releaseCheckState.isDownloading) {
                        OutlinedButton(
                            onClick = onDownloadUpdate,
                            enabled = !releaseCheckState.isDownloading && releaseCheckState.apkDownloadUrl != null,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("download_apk_button"),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    releaseCheckState.isDownloading -> "${releaseCheckState.downloadProgress}%"
                                    releaseCheckState.downloadedApkPath != null -> "Re-download"
                                    else -> "Download"
                                },
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Button(
                        onClick = onInstallUpdate,
                        enabled = releaseCheckState.downloadedApkPath != null && !releaseCheckState.isDownloading,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("install_apk_button"),
                    ) {
                        Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Install",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onCheckUpdates,
                    enabled = !releaseCheckState.isChecking && !releaseCheckState.isDownloading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("check_github_updates_button"),
                ) {
                    if (releaseCheckState.isChecking) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        "Check",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = { onOpenReleaseUrl(releaseCheckState.releaseUrl) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_github_release_button"),
                ) {
                    Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "GitHub",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        SettingsSectionLabel(text = "Diagnostics & Bug Reports")
        SettingsGroupCard {
            var autoBugReport by remember {
                mutableStateOf(com.example.system.BugReporter.isAutoReportEnabled(context))
            }
            var bugReportStatus by remember { mutableStateOf<String?>(null) }
            var sendingBugReport by remember { mutableStateOf(false) }
            val bugScope = androidx.compose.runtime.rememberCoroutineScope()

            SettingsSwitchRow(
                title = "Auto-Report Errors to GitHub",
                subtitle = "Automatically send sanitized crashes, WebView code 5, and download errors (no emails/tokens)",
                checked = autoBugReport,
                onCheckedChange = { enabled ->
                    autoBugReport = enabled
                    com.example.system.BugReporter.setAutoReportEnabled(context, enabled)
                },
                testTag = "auto_bug_report_switch",
            )

            if (bugReportStatus != null) {
                Text(
                    text = bugReportStatus.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        sendingBugReport = true
                        bugReportStatus = "Uploading sanitized logs..."
                        bugScope.launch {
                            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.example.system.BugReporter.sendManualDiagnostics(context)
                            }
                            sendingBugReport = false
                            bugReportStatus = when (res) {
                                is com.example.system.BugReportSendResult.SentToGitHub ->
                                    if (res.deduplicated) "Updated existing GitHub issue ✓" else "Reported to GitHub ✓"
                                com.example.system.BugReportSendResult.NotConfigured -> {
                                    com.example.system.BugReporter.openManualGitHubIssue(context)
                                    "Server token not set yet — opened pre-filled GitHub issue."
                                }
                                is com.example.system.BugReportSendResult.Failed ->
                                    "Upload failed (${res.reason}). Tap Open Issue."
                            }
                        }
                    },
                    enabled = !sendingBugReport,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("send_diagnostics_button"),
                ) {
                    Text("Send Logs", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = { com.example.system.BugReporter.openManualGitHubIssue(context) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_bug_issue_button"),
                ) {
                    Text("Open Issue", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Text(
            text = stringResource(
                R.string.current_app_version_format,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE,
            ),
            style = MaterialTheme.typography.bodySmall.copy(
                fontFeatureSettings = "tnum",
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 4.dp)
                .testTag("current_app_version_text"),
        )
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun SettingsGroupCard(
    content: @Composable () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun DspSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    testTag: String,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag),
        )
    }
}
