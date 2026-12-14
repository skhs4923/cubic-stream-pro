package com.example.ui.screens

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import android.widget.Toast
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.playback.DspSettings
import com.example.playback.EngineStorageSettings
import com.example.playback.PlaybackUiState
import com.example.system.ReleaseCheckState
import com.example.ui.StorageOverviewState
import com.example.ui.components.TrackArtwork
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.PlayerSurfaceStyle
import com.example.ui.theme.ThemeSettings
import com.example.ui.theme.VisualizerStyle
import com.example.widget.CubicMusicWidgetProvider
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun QueueScreen(
    playbackState: PlaybackUiState,
    resolvingMediaId: String? = null,
    onJumpToIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    onRemoveAt: (Int) -> Unit,
    onClearQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val queue = playbackState.queue

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("queue_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "queue_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.nav_queue),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = "${queue.size} songs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (queue.isNotEmpty()) {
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
            val stableKeys = remember(queue) {
                val seen = HashMap<String, Int>()
                queue.map { item ->
                    val count = seen.getOrDefault(item.mediaId, 0)
                    seen[item.mediaId] = count + 1
                    "${item.mediaId}#$count"
                }
            }
            itemsIndexed(
                items = queue,
                key = { idx, _ -> stableKeys[idx] },
            ) { index, track ->
                val isCurrent = index == playbackState.currentIndex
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
                        if (track.mediaId == resolvingMediaId) {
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
                        if (index > 0) {
                            IconButton(
                                onClick = { onMoveQueueItem(index, index - 1) },
                                modifier = Modifier
                                    .size(34.dp)
                                    .testTag("queue_move_up_$index"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = "Move up",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        if (index < queue.lastIndex) {
                            IconButton(
                                onClick = { onMoveQueueItem(index, index + 1) },
                                modifier = Modifier
                                    .size(34.dp)
                                    .testTag("queue_move_down_$index"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowDownward,
                                    contentDescription = "Move down",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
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
    onEnterTvMode: () -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onOpenReleaseUrl: (String) -> Unit = {},
    discordConnected: Boolean = false,
    onConnectDiscord: (String, String) -> Unit = { _, _ -> },
    onDisconnectDiscord: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dsp = playbackState.dspSettings
    val sleepPresets = listOf(0 to "Off", 5 to "5m", 10 to "10m", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m")
    val cachePresetsMb = listOf(128, 256, 512, 1024, 2048)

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
                value = dsp.playbackSpeed,
                valueRange = 0.5f..2.0f,
                steps = 29,
                testTag = "dsp_speed_slider",
                onValueChange = { raw ->
                    val snapped = (raw * 20f).roundToInt() / 20f
                    onUpdateDsp(dsp.copy(playbackSpeed = snapped))
                },
            )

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
                var selectedSleepPreset by remember { mutableStateOf<Int?>(null) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sleepPresets.forEach { (mins, label) ->
                        val isSelected = if (mins == 0) {
                            !playbackState.isSleepTimerActive
                        } else {
                            playbackState.isSleepTimerActive &&
                                !playbackState.sleepTimerEndOfTrack &&
                                selectedSleepPreset == mins
                        }
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedSleepPreset = if (mins <= 0) null else mins
                                onSelectSleepTimer(mins)
                            },
                            label = { Text(label) },
                            modifier = Modifier.testTag("sleep_timer_chip_$mins"),
                        )
                    }
                    FilterChip(
                        selected = playbackState.sleepTimerEndOfTrack,
                        onClick = {
                            selectedSleepPreset = null
                            onSelectSleepTimerEndOfTrack()
                        },
                        label = { Text(stringResource(R.string.sleep_timer_end_of_track)) },
                        modifier = Modifier.testTag("sleep_timer_chip_end_of_track"),
                    )
                    val isCustomSelected = playbackState.isSleepTimerActive &&
                        !playbackState.sleepTimerEndOfTrack &&
                        selectedSleepPreset !in sleepPresets.mapNotNull { if (it.first > 0) it.first else null }
                    FilterChip(
                        selected = isCustomSelected,
                        onClick = {
                            selectedSleepPreset = null
                            onOpenSleepTimerSheet()
                        },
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
                title = "Video Mode",
                subtitle = "Keep off for audio-only playback",
                checked = storageSettings.videoModeEnabled,
                onCheckedChange = { onUpdateStorageSettings(storageSettings.copy(videoModeEnabled = it)) },
                testTag = "video_mode_switch",
            )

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
                            val manager = AppWidgetManager.getInstance(context)
                            val provider = ComponentName(context, CubicMusicWidgetProvider::class.java)
                            if (manager.isRequestPinAppWidgetSupported) {
                                manager.requestPinAppWidget(provider, null, null)
                            } else {
                                Toast.makeText(
                                    context,
                                    "Add Cubic Music from your launcher's Widgets drawer",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        } else {
                            Toast.makeText(
                                context,
                                "Add Cubic Music from your launcher's Widgets drawer",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                    .padding(vertical = 4.dp)
                    .testTag("pin_widget_row"),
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
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Discord Rich Presence
            var discordTokenDraft by remember { mutableStateOf("") }
            var discordAppIdDraft by remember { mutableStateOf("") }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Discord Rich Presence", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (discordConnected) "Connected" else "Disconnected",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (discordConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!discordConnected) {
                    OutlinedTextField(
                        value = discordTokenDraft,
                        onValueChange = { discordTokenDraft = it },
                        label = { Text("Discord User Token") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("discord_token_input"),
                    )
                    OutlinedTextField(
                        value = discordAppIdDraft,
                        onValueChange = { discordAppIdDraft = it },
                        label = { Text("Discord App ID (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("discord_appid_input"),
                    )
                    FilledTonalButton(
                        onClick = { onConnectDiscord(discordTokenDraft, discordAppIdDraft) },
                        enabled = discordTokenDraft.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("discord_connect_button"),
                    ) {
                        Text("Connect Discord RPC")
                    }
                } else {
                    OutlinedButton(
                        onClick = onDisconnectDiscord,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("discord_disconnect_button"),
                    ) {
                        Text("Disconnect Discord RPC")
                    }
                }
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onCheckUpdates,
                    enabled = !releaseCheckState.isChecking,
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
                    Text(stringResource(R.string.release_checker_check_now), maxLines = 1)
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
                    Text(stringResource(R.string.release_checker_open_github), maxLines = 1)
                }
            }
        }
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
