package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cubicmusic.extensions.lyrics.LyricsTransliterator
import com.example.R
import com.example.data.AudioTrack
import com.example.playback.DspSettings
import com.example.playback.EqualizerPreset
import com.example.playback.PlaybackUiState
import com.example.ui.LyricsUiState
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.SpotifyHairlineBorder
import com.example.ui.theme.SpotifySurfaceCard
import com.example.ui.theme.SpotifySurfaceElevated
import com.example.ui.theme.SpotifyTextMuted
import com.example.ui.theme.SpotifyTextPrimary
import com.example.ui.theme.SpotifyTextSecondary
import com.example.ui.theme.tabularNumerals
import java.util.Locale

@Composable
internal fun NowPlayingInlineLyricsTab(
    track: AudioTrack,
    lyricsState: LyricsUiState,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    onToggleRomanize: () -> Unit,
    onRetryLyrics: () -> Unit,
    onOpenFullLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lines = lyricsState.result?.lines.orEmpty()
    val isSynced = lyricsState.result?.isSynced == true
    val showRomanized = lyricsState.showRomanized
    val activeIdx = remember(lines, positionMs, isSynced) {
        if (!isSynced || lines.isEmpty()) -1
        else lines.indexOfLast { positionMs >= it.startMs }
    }

    Surface(
        color = SpotifySurfaceCard.copy(alpha = 0.92f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SpotifyHairlineBorder),
        modifier = modifier.testTag("now_playing_inline_lyrics_panel"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.now_playing_tab_lyrics),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = SpotifyTextPrimary,
                    )
                    Text(
                        text = "${track.title} • ${track.artist}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SpotifyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = if (showRomanized) SpotifyGreen else SpotifySurfaceElevated,
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onToggleRomanize)
                            .testTag("inline_lyrics_romanize_button"),
                    ) {
                        Text(
                            text = stringResource(
                                if (showRomanized) R.string.action_lyrics_original else R.string.action_romanize_en,
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (showRomanized) Color.Black else SpotifyTextPrimary,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                    }
                    IconButton(
                        onClick = onOpenFullLyrics,
                        modifier = Modifier.testTag("inline_lyrics_expand_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = stringResource(R.string.action_open_lyrics),
                            tint = SpotifyTextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (lyricsState.isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = SpotifyGreen,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Loading synced lyrics…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SpotifyTextSecondary,
                    )
                }
            } else if (lines.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "No lyrics loaded yet for this track.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SpotifyTextSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onRetryLyrics,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SpotifyGreen,
                                contentColor = Color.Black,
                            ),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_retry_lyrics),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenFullLyrics,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, SpotifyHairlineBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SpotifyTextPrimary),
                        ) {
                            Text("Search Lyrics")
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    lines.forEachIndexed { idx, line ->
                        val text = if (showRomanized) {
                            line.romanizedText?.takeIf { it.isNotBlank() }
                                ?: LyricsTransliterator.transliterate(line.text)
                        } else {
                            line.text
                        }
                        if (text.isNotBlank()) {
                            val isActive = idx == activeIdx
                            val isPast = activeIdx >= 0 && idx < activeIdx
                            Text(
                                text = text,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    fontSize = if (isActive) 19.sp else 16.sp,
                                    lineHeight = 24.sp,
                                ),
                                color = when {
                                    isActive -> SpotifyGreen
                                    isPast -> SpotifyTextMuted
                                    else -> SpotifyTextPrimary.copy(alpha = 0.84f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = isSynced) { onSeekTo(line.startMs) }
                                    .padding(vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NowPlayingInlineQueueTab(
    playbackState: PlaybackUiState,
    onJumpToIndex: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onToggleAutoplay: () -> Unit,
    onOpenFullQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val queue = playbackState.queue
    val currentIndex = playbackState.currentIndex

    Surface(
        color = SpotifySurfaceCard.copy(alpha = 0.92f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SpotifyHairlineBorder),
        modifier = modifier.testTag("now_playing_inline_queue_panel"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.now_playing_tab_queue),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = SpotifyTextPrimary,
                    )
                    Text(
                        text = "${queue.size} tracks in queue",
                        style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                        color = SpotifyTextSecondary,
                    )
                }
                OutlinedButton(
                    onClick = onOpenFullQueue,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, SpotifyHairlineBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SpotifyTextPrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("inline_queue_manage_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Manage", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                }
            }

            // Endless Autoplay toggle row
            Surface(
                color = SpotifySurfaceElevated,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, SpotifyHairlineBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AllInclusive,
                            contentDescription = null,
                            tint = if (playbackState.autoplayEnabled) SpotifyGreen else SpotifyTextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Endless Autoplay",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = SpotifyTextPrimary,
                        )
                    }
                    Switch(
                        checked = playbackState.autoplayEnabled,
                        onCheckedChange = { onToggleAutoplay() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = SpotifyGreen,
                        ),
                    )
                }
            }

            if (queue.isEmpty()) {
                Text(
                    text = "Your playback queue is empty.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SpotifyTextSecondary,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                queue.forEachIndexed { index, item ->
                    val isCurrent = index == currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isCurrent) SpotifyGreen.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { onJumpToIndex(index) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackArtwork(
                            artworkUri = item.artworkUri,
                            modifier = Modifier.size(40.dp),
                            shape = RoundedCornerShape(6.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isCurrent) SpotifyGreen else SpotifyTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = SpotifyTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!isCurrent) {
                            IconButton(onClick = { onRemoveAt(index) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove from queue",
                                    tint = SpotifyTextMuted,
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

@Composable
internal fun NowPlayingInlineEqTab(
    dspSettings: DspSettings,
    onSetPlaybackSpeed: (Float) -> Unit,
    onUpdateDsp: ((DspSettings) -> Unit)?,
    onOpenFullDsp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = SpotifySurfaceCard.copy(alpha = 0.92f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SpotifyHairlineBorder),
        modifier = modifier.testTag("now_playing_inline_eq_panel"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = SpotifyGreen,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.now_playing_tab_eq),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = SpotifyTextPrimary,
                    )
                }
                if (onUpdateDsp != null) {
                    Switch(
                        checked = dspSettings.equalizerEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateDsp(dspSettings.copy(equalizerEnabled = enabled))
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = SpotifyGreen,
                        ),
                    )
                }
            }

            // Equalizer Preset Pills
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "EQ Presets",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = SpotifyTextSecondary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EqualizerPreset.entries.filter { it != EqualizerPreset.CUSTOM }.forEach { preset ->
                        val selected = dspSettings.equalizerEnabled && dspSettings.equalizerPreset == preset
                        Surface(
                            color = if (selected) SpotifyGreen else SpotifySurfaceElevated,
                            shape = CircleShape,
                            border = if (selected) null else BorderStroke(1.dp, SpotifyHairlineBorder),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    onUpdateDsp?.invoke(
                                        dspSettings.copy(
                                            equalizerEnabled = true,
                                            equalizerPreset = preset,
                                            eqBandLevelsDb = preset.bandLevelsDb,
                                            bassBoostStrength = preset.defaultBassBoost,
                                        ),
                                    )
                                },
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (selected) Color.Black else SpotifyTextPrimary,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            // Bass Boost Slider
            if (onUpdateDsp != null) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Bass Boost",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = SpotifyTextPrimary,
                        )
                        Text(
                            text = "${(dspSettings.clampedBassBoostStrength / 10)}%",
                            style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                            color = SpotifyGreen,
                        )
                    }
                    Slider(
                        value = dspSettings.clampedBassBoostStrength.toFloat(),
                        onValueChange = { value ->
                            onUpdateDsp(
                                dspSettings.copy(
                                    equalizerEnabled = true,
                                    bassBoostStrength = value.toInt().coerceIn(0, 1000),
                                ),
                            )
                        },
                        valueRange = 0f..1000f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = SpotifyGreen,
                            inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                        ),
                    )
                }

                // Crossfade Slider
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Crossfade",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = SpotifyTextPrimary,
                        )
                        Text(
                            text = if (dspSettings.crossfadeSeconds <= 0.1f) "Off" else "${dspSettings.crossfadeSeconds.toInt()}s",
                            style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                            color = SpotifyGreen,
                        )
                    }
                    Slider(
                        value = dspSettings.crossfadeSeconds.coerceIn(0f, 12f),
                        onValueChange = { sec ->
                            onUpdateDsp(dspSettings.copy(crossfadeSeconds = sec.toInt().toFloat()))
                        },
                        valueRange = 0f..12f,
                        steps = 11,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = SpotifyGreen,
                            inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                        ),
                    )
                }
            }

            // Playback Speed Presets
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Playback Speed",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = SpotifyTextSecondary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DspSettings.SPEED_PRESETS.forEach { preset ->
                        val label = String.format(Locale.US, "%.1fx", preset)
                        val selected = kotlin.math.abs(dspSettings.playbackSpeed - preset) < 0.03f
                        Surface(
                            color = if (selected) SpotifyGreen else SpotifySurfaceElevated,
                            shape = CircleShape,
                            border = if (selected) null else BorderStroke(1.dp, SpotifyHairlineBorder),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onSetPlaybackSpeed(preset) },
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                ).tabularNumerals(),
                                color = if (selected) Color.Black else SpotifyTextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            if (onUpdateDsp != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Volume Normalization",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SpotifyTextPrimary,
                    )
                    Switch(
                        checked = dspSettings.volumeNormalizationEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateDsp(dspSettings.copy(volumeNormalizationEnabled = enabled))
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = SpotifyGreen,
                        ),
                    )
                }
            }

            Button(
                onClick = onOpenFullDsp,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color.Black,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .testTag("inline_eq_open_full_settings"),
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Open Full Audio & EQ Settings",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}
