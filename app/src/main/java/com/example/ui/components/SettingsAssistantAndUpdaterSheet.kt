package com.example.ui.components

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.playback.DspSettings
import com.example.playback.EngineStorageSettings
import com.example.ui.theme.CubicBrightnessMode
import com.example.ui.theme.CubicThemePaletteMode
import com.example.ui.theme.PlayerSurfaceStyle
import com.example.ui.theme.ThemeSettings
import com.example.ui.theme.VisualizerStyle
import com.example.widget.CubicMusicWidgetProvider

private data class SettingsAssistantEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val keywords: String,
    val icon: ImageVector,
    val actionLabel: String,
    val onApply: () -> Unit,
)

private data class StudioPresetProfile(
    val id: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val onApply: () -> Unit,
)

/**
 * Interactive Phase 8 Settings Assistant:
 * - 1-tap Studio Preset Profiles (Audiophile Gapless, Offline Commuter, Liquid Showcase, Late Night)
 * - Instant keyword search across all Cubic Music audio, theme, storage, widget, TV, Auto & update settings
 */
@Composable
fun SettingsAssistantOverlay(
    visible: Boolean,
    dspSettings: DspSettings,
    storageSettings: EngineStorageSettings,
    themeSettings: ThemeSettings,
    onDismiss: () -> Unit,
    onUpdateDsp: (DspSettings) -> Unit,
    onUpdateStorage: (EngineStorageSettings) -> Unit,
    onUpdateTheme: (ThemeSettings) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onOpenThemeDialog: () -> Unit,
    onEnterTvMode: () -> Unit,
    onCheckUpdates: () -> Unit,
    onExportBackup: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
    ) {
        BackHandler(enabled = visible) { onDismiss() }

        val context = LocalContext.current
        var query by remember { mutableStateOf("") }

        val presets = remember(dspSettings, storageSettings, themeSettings) {
            listOf(
                StudioPresetProfile(
                    id = "audiophile_gapless",
                    title = "Audiophile Gapless",
                    summary = "0.0s gapless • Normalization On • Standard Console • Spectrum Bars",
                    icon = Icons.Rounded.GraphicEq,
                    onApply = {
                        onUpdateDsp(
                            dspSettings.copy(
                                crossfadeSeconds = 0f,
                                playbackSpeed = 1.0f,
                                playbackPitch = 1.0f,
                                volumeNormalizationEnabled = true,
                                skipSilenceEnabled = false,
                            ),
                        )
                        onUpdateTheme(
                            themeSettings.copy(
                                playerSurfaceStyle = PlayerSurfaceStyle.STANDARD,
                                visualizerStyle = VisualizerStyle.SPECTRUM_BARS,
                            ),
                        )
                        onDismiss()
                    },
                ),
                StudioPresetProfile(
                    id = "offline_commuter",
                    title = "Offline Commuter",
                    summary = "Offline Mode On • 1 GB Cache • Pitch Black OLED • Auto-Resume",
                    icon = Icons.Rounded.OfflinePin,
                    onApply = {
                        onUpdateStorage(
                            storageSettings.copy(
                                offlineModeEnabled = true,
                                maxPlaybackCacheMb = 1024,
                                autoResumeOnNetworkRestore = true,
                            ),
                        )
                        onUpdateTheme(
                            themeSettings.copy(
                                paletteMode = CubicThemePaletteMode.AMOLED_PITCH_BLACK,
                                brightnessMode = CubicBrightnessMode.DARK,
                            ),
                        )
                        onDismiss()
                    },
                ),
                StudioPresetProfile(
                    id = "liquid_showcase",
                    title = "Liquid Visual Showcase",
                    summary = "Liquid Surface • Dynamic Artwork Palette • Canvas On • Radial Pulse",
                    icon = Icons.Rounded.Layers,
                    onApply = {
                        onUpdateTheme(
                            themeSettings.copy(
                                paletteMode = CubicThemePaletteMode.ARTWORK_DYNAMIC,
                                playerSurfaceStyle = PlayerSurfaceStyle.LIQUID,
                                visualizerStyle = VisualizerStyle.RADIAL_PULSE,
                                canvasEnabled = true,
                            ),
                        )
                        onDismiss()
                    },
                ),
                StudioPresetProfile(
                    id = "late_night",
                    title = "Late Night Relax",
                    summary = "3.5s Crossfade • 30m Sleep Timer • Normalization On • Dark Mode",
                    icon = Icons.Rounded.Bedtime,
                    onApply = {
                        onUpdateDsp(
                            dspSettings.copy(
                                crossfadeSeconds = 3.5f,
                                volumeNormalizationEnabled = true,
                                skipSilenceEnabled = false,
                            ),
                        )
                        onSetSleepTimer(30)
                        onDismiss()
                    },
                ),
            )
        }

        val allEntries = remember(dspSettings, storageSettings, themeSettings) {
            listOf(
                SettingsAssistantEntry(
                    id = "crossfade",
                    title = "Crossfade & Gapless Engine",
                    subtitle = if (dspSettings.crossfadeDurationMs > 0L) {
                        "Currently ${dspSettings.crossfadeSeconds}s — tap to switch to Gapless (0.0s)"
                    } else {
                        "Currently Gapless — tap to enable 3.0s Crossfade"
                    },
                    keywords = "crossfade gapless transition fade mix dj",
                    icon = Icons.Rounded.GraphicEq,
                    actionLabel = if (dspSettings.crossfadeDurationMs > 0L) "Gapless" else "3.0s Fade",
                    onApply = {
                        val nextSec = if (dspSettings.crossfadeDurationMs > 0L) 0f else 3.0f
                        onUpdateDsp(dspSettings.copy(crossfadeSeconds = nextSec))
                    },
                ),
                SettingsAssistantEntry(
                    id = "offline",
                    title = "Offline Mode",
                    subtitle = if (storageSettings.offlineModeEnabled) {
                        "Active — playing only local, downloaded & cached tracks"
                    } else {
                        "Disabled — streaming online tracks with cache-backed recovery"
                    },
                    keywords = "offline cache download airplane local storage",
                    icon = Icons.Rounded.OfflinePin,
                    actionLabel = if (storageSettings.offlineModeEnabled) "Turn Off" else "Turn On",
                    onApply = {
                        onUpdateStorage(storageSettings.copy(offlineModeEnabled = !storageSettings.offlineModeEnabled))
                    },
                ),
                SettingsAssistantEntry(
                    id = "surface",
                    title = "Player Surface Style",
                    subtitle = "Current: ${themeSettings.playerSurfaceStyle.label} (${themeSettings.playerSurfaceStyle.subtitle})",
                    keywords = "surface liquid standard alternative vinyl player ui",
                    icon = Icons.Rounded.Layers,
                    actionLabel = "Next Style",
                    onApply = {
                        val list = PlayerSurfaceStyle.entries
                        val next = list[(list.indexOf(themeSettings.playerSurfaceStyle) + 1) % list.size]
                        onUpdateTheme(themeSettings.copy(playerSurfaceStyle = next))
                    },
                ),
                SettingsAssistantEntry(
                    id = "comments",
                    title = "Track Comments Button",
                    subtitle = if (themeSettings.commentsEnabled) "Shown in player header" else "Hidden from player",
                    keywords = "comments community discussion hide show toggle",
                    icon = Icons.Rounded.ChatBubbleOutline,
                    actionLabel = if (themeSettings.commentsEnabled) "Hide" else "Show",
                    onApply = {
                        onUpdateTheme(themeSettings.copy(commentsEnabled = !themeSettings.commentsEnabled))
                    },
                ),
                SettingsAssistantEntry(
                    id = "theme",
                    title = "Theme & Dynamic Artwork Palette",
                    subtitle = "Current: ${themeSettings.paletteMode.label} • ${themeSettings.brightnessMode.label}",
                    keywords = "theme dark light amoled pitch black material you color artwork palette",
                    icon = Icons.Rounded.Palette,
                    actionLabel = "Customize",
                    onApply = {
                        onDismiss()
                        onOpenThemeDialog()
                    },
                ),
                SettingsAssistantEntry(
                    id = "tv_mode",
                    title = "Android TV 10-Foot Leanback Mode",
                    subtitle = "D-pad navigable shelves & oversized TV player hero",
                    keywords = "tv television leanback dpad remote big screen",
                    icon = Icons.Rounded.Tv,
                    actionLabel = "Launch TV",
                    onApply = {
                        onDismiss()
                        onEnterTvMode()
                    },
                ),
                SettingsAssistantEntry(
                    id = "android_auto",
                    title = "Android Auto Media Tree",
                    subtitle = "Active via MediaLibraryService — exposes Favorites, Playlists, Downloads, Recent & Search",
                    keywords = "auto car android auto driving voice browse",
                    icon = Icons.Rounded.DirectionsCar,
                    actionLabel = "Check",
                    onApply = {
                        val launchIntent = context.packageManager.getLaunchIntentForPackage("com.google.android.projection.gearhead")
                        if (launchIntent != null) {
                            runCatching { context.startActivity(launchIntent) }
                        } else {
                            Toast.makeText(
                                context,
                                "Connect to an Android Auto car display to browse Cubic Music",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                ),
                SettingsAssistantEntry(
                    id = "widget",
                    title = "Homescreen Playback Widget",
                    subtitle = "Pin Cubic Music's live artwork & transport widget to your Android home screen",
                    keywords = "widget homescreen launcher controls remoteviews",
                    icon = Icons.Rounded.Widgets,
                    actionLabel = "Pin Widget",
                    onApply = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            val manager = AppWidgetManager.getInstance(context)
                            val provider = ComponentName(context, CubicMusicWidgetProvider::class.java)
                            if (manager.isRequestPinAppWidgetSupported) {
                                manager.requestPinAppWidget(provider, null, null)
                                onDismiss()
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
                    },
                ),
                SettingsAssistantEntry(
                    id = "backup",
                    title = "Database ZIP Backup & Restore",
                    subtitle = "Export Room songs, playlists, streaks, lyrics & custom covers with SHA-256 verification",
                    keywords = "backup restore export zip database room migrate",
                    icon = Icons.Rounded.Backup,
                    actionLabel = "Export",
                    onApply = {
                        onDismiss()
                        onExportBackup()
                    },
                ),
                SettingsAssistantEntry(
                    id = "updates",
                    title = "GitHub Release Checker",
                    subtitle = "Safely checks GitHub Releases API and opens official release notes in browser",
                    keywords = "update version github release check changelog",
                    icon = Icons.Rounded.SystemUpdateAlt,
                    actionLabel = "Check Now",
                    onApply = {
                        onCheckUpdates()
                        onDismiss()
                    },
                ),
            )
        }

        val filteredEntries = remember(allEntries, query) {
            val q = query.trim().lowercase()
            if (q.isEmpty()) {
                allEntries
            } else {
                allEntries.filter {
                    it.title.lowercase().contains(q) ||
                        it.subtitle.lowercase().contains(q) ||
                        it.keywords.contains(q)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.97f))
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("settings_assistant_overlay"),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_assistant_title),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                text = stringResource(R.string.settings_assistant_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("settings_assistant_close"),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close assistant")
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.settings_assistant_search_hint)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_clear_search))
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("settings_assistant_search_input"),
                )

                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (query.isBlank()) {
                        item(key = "presets_header") {
                            Text(
                                text = "1-Tap Studio Presets",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        items(presets, key = { it.id }) { preset ->
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                        RoundedCornerShape(18.dp),
                                    )
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable(onClick = preset.onApply)
                                    .testTag("assistant_preset_${preset.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = preset.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(26.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = preset.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = preset.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "directory_header") {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Quick Settings Directory",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    items(filteredEntries, key = { it.id }) { entry ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                                    RoundedCornerShape(16.dp),
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = entry.icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = entry.title, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = entry.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                FilledTonalButton(
                                    onClick = entry.onApply,
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(entry.actionLabel, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
