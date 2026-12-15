package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AudioTrack
import com.example.data.db.dao.PlaylistWithCount
import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.SongEntity
import com.example.data.repository.ListeningStatsSnapshot
import com.example.ui.StorageOverviewState
import com.example.ui.components.TrackArtwork
import com.example.ui.components.formatTotalDuration
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * Full-screen swipeable Cubic Rewind recap cards powered by real Room listening analytics.
 */
@Composable
fun CubicRewindOverlay(
    visible: Boolean,
    stats: ListeningStatsSnapshot,
    allSongs: List<SongEntity>,
    playlists: List<PlaylistWithCount>,
    storageOverview: StorageOverviewState,
    recentHistory: List<ListeningEventEntity>,
    excludedTasteMediaIds: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onPlayTopMix: (List<AudioTrack>) -> Unit,
    onOpenSoundCapsule: () -> Unit = {},
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it / 3 }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it / 3 }) + fadeOut(),
    ) {
        BackHandler(enabled = visible) { onDismiss() }

        val context = LocalContext.current
        val pagerState = rememberPagerState(pageCount = { 4 })
        val scope = rememberCoroutineScope()

        val eligibleSongs = remember(allSongs, excludedTasteMediaIds) {
            if (excludedTasteMediaIds.isEmpty()) allSongs
            else allSongs.filter { it.mediaId !in excludedTasteMediaIds }
        }
        val eligibleHistory = remember(recentHistory, excludedTasteMediaIds) {
            if (excludedTasteMediaIds.isEmpty()) recentHistory
            else recentHistory.filter { it.mediaId !in excludedTasteMediaIds }
        }

        val topSongs = remember(eligibleSongs) {
            eligibleSongs
                .sortedWith(compareByDescending<SongEntity> { it.playCount }.thenByDescending { it.totalPlayTimeMs })
                .take(5)
        }
        val listenerPersona = remember(stats, eligibleHistory, storageOverview) {
            computeListenerPersona(stats, eligibleHistory, storageOverview)
        }

        val bg = MaterialTheme.colorScheme.background
        val primary = MaterialTheme.colorScheme.primary
        val secondary = MaterialTheme.colorScheme.secondary
        val tertiary = MaterialTheme.colorScheme.tertiary

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.22f),
                            bg,
                            secondary.copy(alpha = 0.18f),
                        ),
                    ),
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("cubic_rewind_screen"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Story progress segments
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    repeat(4) { index ->
                        val active = index <= pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (active) primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                ),
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Top header bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = stringResource(R.string.rewind_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                onDismiss()
                                onOpenSoundCapsule()
                            },
                            modifier = Modifier.testTag("rewind_open_sound_capsule_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoGraph,
                                contentDescription = stringResource(R.string.sound_capsule_title),
                                tint = primary,
                            )
                        }
                        IconButton(
                            onClick = {
                                val topArtist = stats.topArtists.firstOrNull()?.artistName ?: "Discovering new artists"
                                val topTrack = topSongs.firstOrNull()?.let { "${it.title} by ${it.artist}" } ?: "Building my mix"
                                val shareSummary = buildString {
                                    appendLine("My Music Rewind Recap")
                                    appendLine("Persona: ${listenerPersona.first}")
                                    appendLine("Listening Time: ${formatTotalDuration(stats.totalListeningMs)} (${stats.totalPlays} plays)")
                                    appendLine("Streak: ${stats.currentDailyStreak}d current • ${stats.longestDailyStreak}d best")
                                    appendLine("Top Artist: $topArtist")
                                    append("Top Track: $topTrack")
                                }
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "My Music Rewind Recap")
                                    putExtra(Intent.EXTRA_TEXT, shareSummary)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(intent, "Share Music Rewind"))
                                }
                            },
                            modifier = Modifier.testTag("rewind_share_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.action_share),
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("rewind_close_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_close_rewind),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 560.dp),
                ) { page ->
                    when (page) {
                        0 -> RewindPulseCard(
                            stats = stats,
                            persona = listenerPersona,
                            primary = primary,
                            secondary = secondary,
                        )
                        1 -> RewindTopArtistsCard(
                            stats = stats,
                            primary = primary,
                            tertiary = tertiary,
                        )
                        2 -> RewindTopTracksCard(
                            topSongs = topSongs,
                            primary = primary,
                            secondary = secondary,
                            onPlayTopMix = {
                                val mix = topSongs.map(SongEntity::toAudioTrack)
                                if (mix.isNotEmpty()) {
                                    onPlayTopMix(mix)
                                    onDismiss()
                                }
                            },
                        )
                        else -> RewindLibraryHabitsCard(
                            stats = stats,
                            storageOverview = storageOverview,
                            playlistCount = playlists.size,
                            recentHistory = eligibleHistory,
                            primary = primary,
                            tertiary = tertiary,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Footer pager navigation
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            if (pagerState.currentPage > 0) {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                            }
                        },
                        enabled = pagerState.currentPage > 0,
                        modifier = Modifier.testTag("rewind_prev_card"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Previous card")
                    }

                    Text(
                        text = "${pagerState.currentPage + 1} / 4",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    FilledTonalIconButton(
                        onClick = {
                            if (pagerState.currentPage < 3) {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            } else {
                                onDismiss()
                            }
                        },
                        modifier = Modifier.testTag("rewind_next_card"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Next card")
                    }
                }
            }
        }
    }
}

@Composable
private fun RewindCardContainer(
    accentStart: Color,
    accentEnd: Color,
    content: @Composable () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 8.dp)
            .border(
                width = 1.5.dp,
                brush = Brush.linearGradient(listOf(accentStart.copy(alpha = 0.65f), accentEnd.copy(alpha = 0.55f))),
                shape = RoundedCornerShape(28.dp),
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            accentStart.copy(alpha = 0.14f),
                            Color.Transparent,
                            accentEnd.copy(alpha = 0.14f),
                        ),
                    ),
                )
                .padding(24.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun RewindPulseCard(
    stats: ListeningStatsSnapshot,
    persona: Pair<String, String>,
    primary: Color,
    secondary: Color,
) {
    RewindCardContainer(accentStart = primary, accentEnd = secondary) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "LISTENING PULSE",
                    style = MaterialTheme.typography.labelMedium,
                    color = primary,
                )
                Text(
                    text = formatTotalDuration(stats.totalListeningMs),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "across ${stats.totalPlays} logged play sessions",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(primary.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WorkspacePremium,
                            contentDescription = null,
                            tint = primary,
                        )
                    }
                    Column {
                        Text(
                            text = persona.first,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = persona.second,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RewindMetricPill(
                    icon = Icons.Rounded.LocalFireDepartment,
                    label = "Current Streak",
                    value = "${stats.currentDailyStreak} days",
                    accent = secondary,
                    modifier = Modifier.weight(1f),
                )
                RewindMetricPill(
                    icon = Icons.Rounded.AutoAwesome,
                    label = "Best Streak",
                    value = "${stats.longestDailyStreak} days",
                    accent = primary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun RewindTopArtistsCard(
    stats: ListeningStatsSnapshot,
    primary: Color,
    tertiary: Color,
) {
    RewindCardContainer(accentStart = tertiary, accentEnd = primary) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "TOP ARTISTS",
                    style = MaterialTheme.typography.labelMedium,
                    color = tertiary,
                )
                Text(
                    text = if (stats.topArtists.isNotEmpty()) {
                        stats.topArtists.first().artistName
                    } else {
                        "Your Soundtrack Awaits"
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (stats.topArtists.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Play songs in Library or Discover to unlock your ranked artist podium.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val maxPlays = stats.topArtists.maxOf { it.playCount }.coerceAtLeast(1)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    stats.topArtists.take(5).forEachIndexed { idx, summary ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "#${idx + 1}  ${summary.artistName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${summary.playCount} plays",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = primary,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (summary.playCount.toFloat() / maxPlays).coerceIn(0.08f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = if (idx == 0) primary else tertiary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RewindTopTracksCard(
    topSongs: List<SongEntity>,
    primary: Color,
    secondary: Color,
    onPlayTopMix: () -> Unit,
) {
    RewindCardContainer(accentStart = secondary, accentEnd = primary) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "HEAVY ROTATION",
                    style = MaterialTheme.typography.labelMedium,
                    color = secondary,
                )
                Text(
                    text = "Your Top Tracks",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )

                if (topSongs.isEmpty()) {
                    Text(
                        text = "Listen to tracks to build your personal Top Mix.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        topSongs.forEachIndexed { idx, song ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%02d", idx + 1),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = primary,
                                    modifier = Modifier.width(26.dp),
                                )
                                TrackArtwork(
                                    artworkUri = song.customArtworkPath ?: song.artworkUri,
                                    modifier = Modifier.size(44.dp),
                                    shape = RoundedCornerShape(10.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = song.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = "${song.playCount}×",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = secondary,
                                )
                            }
                        }
                    }
                }
            }

            if (topSongs.isNotEmpty()) {
                Button(
                    onClick = onPlayTopMix,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rewind_play_top_mix_button"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_play_top_mix))
                }
            }
        }
    }
}

@Composable
private fun RewindLibraryHabitsCard(
    stats: ListeningStatsSnapshot,
    storageOverview: StorageOverviewState,
    playlistCount: Int,
    recentHistory: List<ListeningEventEntity>,
    primary: Color,
    tertiary: Color,
) {
    val peakTimeLabel = remember(recentHistory) {
        if (recentHistory.isEmpty()) return@remember "Anytime"
        val cal = Calendar.getInstance()
        val buckets = IntArray(4) // 0=Night, 1=Morning, 2=Afternoon, 3=Evening
        recentHistory.forEach { ev ->
            cal.timeInMillis = ev.playedAtMs
            when (cal.get(Calendar.HOUR_OF_DAY)) {
                in 0..5 -> buckets[0]++
                in 6..11 -> buckets[1]++
                in 12..17 -> buckets[2]++
                else -> buckets[3]++
            }
        }
        when (buckets.indices.maxByOrNull { buckets[it] } ?: 3) {
            0 -> "Late Night"
            1 -> "Morning"
            2 -> "Afternoon"
            else -> "Evening"
        }
    }

    RewindCardContainer(accentStart = primary, accentEnd = tertiary) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "LIBRARY & HABITS",
                    style = MaterialTheme.typography.labelMedium,
                    color = primary,
                )
                Text(
                    text = "Peak Listening: $peakTimeLabel",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Your offline resilience & curated collection at a glance.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RewindMetricPill(
                        icon = Icons.Rounded.MusicNote,
                        label = "Library Songs",
                        value = storageOverview.totalSongCount.toString(),
                        accent = primary,
                        modifier = Modifier.weight(1f),
                    )
                    RewindMetricPill(
                        icon = Icons.Rounded.AutoAwesome,
                        label = "Favorites",
                        value = storageOverview.favoriteCount.toString(),
                        accent = tertiary,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RewindMetricPill(
                        icon = Icons.Rounded.WorkspacePremium,
                        label = "Playlists",
                        value = playlistCount.toString(),
                        accent = tertiary,
                        modifier = Modifier.weight(1f),
                    )
                    RewindMetricPill(
                        icon = Icons.Rounded.LocalFireDepartment,
                        label = "Offline Ready",
                        value = "${storageOverview.downloadedCount + storageOverview.cachedCount}",
                        accent = primary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Text(
                text = "Music Stream Pro • ${stats.totalPlays} total logged plays stored locally in Room DB",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RewindMetricPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun computeListenerPersona(
    stats: ListeningStatsSnapshot,
    recentHistory: List<ListeningEventEntity>,
    storageOverview: StorageOverviewState,
): Pair<String, String> = when {
    stats.currentDailyStreak >= 7 -> "Streak Virtuoso" to "Consistent daily listening momentum."
    storageOverview.downloadedCount >= 10 -> "Offline Audiophile" to "Always ready with verified offline downloads."
    recentHistory.size >= 25 -> "Deep Explorer" to "Constantly cycling fresh tracks and mixes."
    stats.totalPlays > 0 -> "Studio Listener" to "Building your sonic archive in Music Stream Pro."
    else -> "Fresh Session" to "Start streaming or importing tracks to unlock your persona."
}
