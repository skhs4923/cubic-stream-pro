package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AudioTrack
import com.example.data.DailyListeningTrendPoint
import com.example.data.ListeningTimeOfDayBucket
import com.example.data.MonthlySoundCapsuleSnapshot
import com.example.data.SoundCapsuleCalculator
import com.example.data.SoundCapsuleMonthKey
import com.example.data.TrackSource
import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.SongEntity
import com.example.ui.components.TrackArtwork
import com.example.ui.components.formatTotalDuration

/**
 * Spotify-style Monthly Sound Capsule overlay displaying monthly listening time, daily listening
 * trend bar chart, top 5 artists, top 5 tracks, and peak listening time-of-day computed from Room
 * listening history.
 */
@Composable
fun SoundCapsuleOverlay(
    visible: Boolean,
    allHistory: List<ListeningEventEntity>,
    allSongs: List<SongEntity>,
    excludedTasteMediaIds: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onPlayTracks: (List<AudioTrack>, Int) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it / 4 }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it / 4 }) + fadeOut(),
    ) {
        BackHandler(enabled = visible) { onDismiss() }
        SoundCapsuleContent(
            allHistory = allHistory,
            allSongs = allSongs,
            excludedTasteMediaIds = excludedTasteMediaIds,
            showBackButton = true,
            onDismiss = onDismiss,
            onPlayTracks = onPlayTracks,
            onOpenArtist = onOpenArtist,
            modifier = Modifier
                .statusBarsPadding()
                .navigationBarsPadding(),
        )
    }
}

@Composable
fun SoundCapsuleContent(
    allHistory: List<ListeningEventEntity>,
    allSongs: List<SongEntity>,
    excludedTasteMediaIds: Set<String> = emptySet(),
    showBackButton: Boolean = false,
    onDismiss: () -> Unit = {},
    onPlayTracks: (List<AudioTrack>, Int) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val availableMonths = remember(allHistory) {
        SoundCapsuleCalculator.availableMonths(allHistory)
    }
    var selectedMonth by remember {
        mutableStateOf(availableMonths.firstOrNull() ?: SoundCapsuleMonthKey.current())
    }
    LaunchedEffect(availableMonths) {
        if (selectedMonth !in availableMonths && availableMonths.isNotEmpty()) {
            selectedMonth = availableMonths.first()
        }
    }

    val snapshot = remember(selectedMonth, allHistory, allSongs, excludedTasteMediaIds) {
        SoundCapsuleCalculator.computeForMonth(
            month = selectedMonth,
            events = allHistory,
            allSongs = allSongs,
            excludedMediaIds = excludedTasteMediaIds,
        )
    }

    val currentIdx = availableMonths.indexOf(selectedMonth).coerceAtLeast(0)
    val canGoOlder = currentIdx < availableMonths.lastIndex
    val canGoNewer = currentIdx > 0

    val bg = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.20f),
                        tertiary.copy(alpha = 0.10f),
                        bg,
                        bg,
                    ),
                ),
            )
            .then(modifier)
            .testTag("sound_capsule_screen"),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 124.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            item(key = "capsule_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (showBackButton) {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("sound_capsule_back_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.action_close),
                                    tint = Color.White,
                                )
                            }
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.sound_capsule_title),
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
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
                    IconButton(
                        onClick = {
                            val summary = buildCapsuleShareText(snapshot)
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, summary)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(sendIntent, "Share Sound Capsule"))
                            }
                        },
                        modifier = Modifier.testTag("sound_capsule_share_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = stringResource(R.string.action_share),
                            tint = Color.White,
                        )
                    }
                }
            }

                // Month Selector Bar
                item(key = "capsule_month_selector") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                IconButton(
                                    onClick = {
                                        if (canGoOlder) selectedMonth = availableMonths[currentIdx + 1]
                                    },
                                    enabled = canGoOlder,
                                    modifier = Modifier.testTag("sound_capsule_prev_month"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronLeft,
                                        contentDescription = "Previous month",
                                        tint = if (canGoOlder) Color.White else Color.White.copy(alpha = 0.28f),
                                    )
                                }

                                Text(
                                    text = selectedMonth.formatLabel(),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    modifier = Modifier.testTag("sound_capsule_month_label"),
                                )

                                IconButton(
                                    onClick = {
                                        if (canGoNewer) selectedMonth = availableMonths[currentIdx - 1]
                                    },
                                    enabled = canGoNewer,
                                    modifier = Modifier.testTag("sound_capsule_next_month"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = "Next month",
                                        tint = if (canGoNewer) Color.White else Color.White.copy(alpha = 0.28f),
                                    )
                                }
                            }
                        }

                        if (availableMonths.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                availableMonths.forEach { mk ->
                                    val isSelected = mk == selectedMonth
                                    Surface(
                                        color = if (isSelected) primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { selectedMonth = mk }
                                            .testTag("sound_capsule_month_chip_${mk.year}_${mk.monthZeroBased + 1}"),
                                    ) {
                                        Text(
                                            text = mk.formatShortLabel(),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            ),
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else Color.White,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Hero Listening Summary Card
                item(key = "capsule_hero_stats") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoGraph,
                                    contentDescription = null,
                                    tint = primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = "TIME LISTENED",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = primary,
                                )
                            }

                            Text(
                                text = formatCapsuleMinutes(snapshot.totalListeningMs),
                                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
                                color = Color.White,
                                modifier = Modifier.testTag("sound_capsule_total_time"),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CapsuleStatMiniTile(
                                    label = "Total Plays",
                                    value = snapshot.totalPlays.toString(),
                                    modifier = Modifier.weight(1f),
                                )
                                CapsuleStatMiniTile(
                                    label = "Active Days",
                                    value = "${snapshot.activeDaysCount}/${snapshot.month.daysInMonth()}",
                                    modifier = Modifier.weight(1f),
                                )
                                CapsuleStatMiniTile(
                                    label = "Peak Day",
                                    value = snapshot.peakDayOfMonth?.let { "Day $it" } ?: "—",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                // Daily Listening Trend Chart Card
                item(key = "capsule_daily_trend") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.sound_capsule_daily_trend),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                                if (snapshot.peakDayOfMonth != null) {
                                    Text(
                                        text = "Peak: Day ${snapshot.peakDayOfMonth} (${formatCapsuleMinutes(snapshot.peakDayListeningMs)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = primary,
                                    )
                                }
                            }

                            DailyTrendBarChart(
                                points = snapshot.dailyTrend,
                                peakDay = snapshot.peakDayOfMonth,
                                accentColor = primary,
                                secondaryColor = tertiary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(136.dp)
                                    .testTag("sound_capsule_daily_chart"),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Day 1", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
                                Text("Day ${snapshot.month.daysInMonth() / 2}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
                                Text("Day ${snapshot.month.daysInMonth()}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
                            }
                        }
                    }
                }

                // Peak Listening Time of Day Card
                item(key = "capsule_peak_time") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = stringResource(R.string.sound_capsule_peak_time_title),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                            }

                            if (snapshot.peakBucket == null) {
                                Text(
                                    text = "Listen to a few tracks this month to unlock your peak listening rhythm.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column {
                                        Text(
                                            text = snapshot.peakBucket.label,
                                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                                            color = Color.White,
                                            modifier = Modifier.testTag("sound_capsule_peak_bucket"),
                                        )
                                        Text(
                                            text = "Peak hour: ${snapshot.peakHourFormatted} (${snapshot.peakHourSharePercent}% of month)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = primary,
                                        )
                                    }
                                }

                                Spacer(Modifier.height(4.dp))
                                val maxBucketMs = snapshot.bucketDurationsMs.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
                                ListeningTimeOfDayBucket.entries.forEach { bucket ->
                                    val ms = snapshot.bucketDurationsMs[bucket] ?: 0L
                                    val fraction = (ms.toFloat() / maxBucketMs.toFloat()).coerceIn(0f, 1f)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = "${bucket.label} (${bucket.windowLabel})",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (bucket == snapshot.peakBucket) Color.White else Color.White.copy(alpha = 0.72f),
                                            )
                                            Text(
                                                text = formatCapsuleMinutes(ms),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (bucket == snapshot.peakBucket) primary else Color.White.copy(alpha = 0.65f),
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { fraction },
                                            color = if (bucket == snapshot.peakBucket) primary else tertiary.copy(alpha = 0.65f),
                                            trackColor = Color.White.copy(alpha = 0.12f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(CircleShape),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Top 5 Artists Section
                item(key = "capsule_top_artists_header") {
                    Text(
                        text = stringResource(R.string.sound_capsule_top_artists),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                }

                if (snapshot.topArtists.isEmpty()) {
                    item(key = "capsule_no_artists") {
                        Text(
                            text = "No artist history recorded for ${selectedMonth.formatLabel()} yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    itemsIndexed(
                        items = snapshot.topArtists,
                        key = { _, item -> "capsule_artist_${item.artistName}" },
                    ) { index, artist ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onDismiss()
                                    onOpenArtist(artist.artistName, artist.artworkUri)
                                }
                                .testTag("sound_capsule_artist_$index"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    color = if (index == 0) primary else Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.width(22.dp),
                                )
                                TrackArtwork(
                                    artworkUri = artist.artworkUri,
                                    modifier = Modifier.size(46.dp),
                                    shape = CircleShape,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = artist.artistName,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${artist.playCount} plays • ${formatCapsuleMinutes(artist.totalDurationMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                // Top 5 Tracks Section
                item(key = "capsule_top_tracks_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.sound_capsule_top_tracks),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        if (snapshot.topTracks.isNotEmpty()) {
                            Button(
                                onClick = {
                                    val playable = snapshot.topTracks.map { rank ->
                                        rank.songEntity?.toAudioTrack() ?: AudioTrack(
                                            mediaId = rank.mediaId,
                                            uri = "https://music.youtube.com/watch?v=${rank.mediaId}",
                                            title = rank.title,
                                            artist = rank.artistName,
                                            album = selectedMonth.formatLabel(),
                                            durationMs = (rank.totalDurationMs / rank.playCount.coerceAtLeast(1)),
                                            artworkUri = rank.artworkUri,
                                            source = TrackSource.QUICK_PICKS,
                                        )
                                    }
                                    onPlayTracks(playable, 0)
                                },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("sound_capsule_play_top_tracks"),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Play Top ${snapshot.topTracks.size}")
                            }
                        }
                    }
                }

                if (snapshot.topTracks.isEmpty()) {
                    item(key = "capsule_no_tracks") {
                        Text(
                            text = "Play songs to see your Top 5 tracks for ${selectedMonth.formatLabel()}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    itemsIndexed(
                        items = snapshot.topTracks,
                        key = { _, item -> "capsule_track_${item.mediaId}" },
                    ) { index, rank ->
                        val playableAll = remember(snapshot.topTracks) {
                            snapshot.topTracks.map { r ->
                                r.songEntity?.toAudioTrack() ?: AudioTrack(
                                    mediaId = r.mediaId,
                                    uri = "https://music.youtube.com/watch?v=${r.mediaId}",
                                    title = r.title,
                                    artist = r.artistName,
                                    album = selectedMonth.formatLabel(),
                                    durationMs = (r.totalDurationMs / r.playCount.coerceAtLeast(1)),
                                    artworkUri = r.artworkUri,
                                    source = TrackSource.QUICK_PICKS,
                                )
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onPlayTracks(playableAll, index) }
                                .testTag("sound_capsule_track_$index"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    color = if (index == 0) primary else Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.width(22.dp),
                                )
                                TrackArtwork(
                                    artworkUri = rank.artworkUri,
                                    modifier = Modifier.size(46.dp),
                                    shape = RoundedCornerShape(6.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rank.title,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${rank.artistName} • ${rank.playCount} plays",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = formatCapsuleMinutes(rank.totalDurationMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = primary,
                                )
                            }
                        }
                }
            }
        }
    }
}

@Composable
private fun CapsuleStatMiniTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color.White.copy(alpha = 0.06f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 1,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.65f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DailyTrendBarChart(
    points: List<DailyListeningTrendPoint>,
    peakDay: Int?,
    accentColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier,
) {
    val maxMs = remember(points) { points.maxOfOrNull { it.listenedMs }?.coerceAtLeast(1L) ?: 1L }
    val avgMs = remember(points) {
        val active = points.filter { it.listenedMs > 0L }
        if (active.isEmpty()) 0L else active.sumOf { it.listenedMs } / active.size
    }

    Canvas(modifier = modifier) {
        if (points.isEmpty()) return@Canvas
        val barCount = points.size
        val slotW = size.width / barCount.toFloat()
        val barW = (slotW * 0.64f).coerceAtLeast(2f)
        val gapX = (slotW - barW) * 0.5f
        val chartH = size.height - 6f

        // Average dashed reference line
        if (avgMs > 0L) {
            val avgY = size.height - ((avgMs.toFloat() / maxMs.toFloat()) * chartH)
            drawLine(
                color = Color.White.copy(alpha = 0.25f),
                start = Offset(0f, avgY),
                end = Offset(size.width, avgY),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f),
            )
        }

        points.forEachIndexed { idx, pt ->
            val x = idx * slotW + gapX
            val fraction = (pt.listenedMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
            val h = if (pt.listenedMs > 0L) (fraction * chartH).coerceAtLeast(6f) else 3f
            val top = size.height - h
            val color = when {
                pt.listenedMs <= 0L -> Color.White.copy(alpha = 0.10f)
                pt.dayOfMonth == peakDay -> accentColor
                else -> secondaryColor.copy(alpha = 0.78f)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x, top),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW * 0.45f, barW * 0.45f),
            )
        }
    }
}

private fun formatCapsuleMinutes(durationMs: Long): String {
    if (durationMs <= 0L) return "0 min"
    val totalMinutes = (durationMs / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    val mins = totalMinutes % 60L
    return when {
        hours > 0L && mins > 0L -> "${hours}h ${mins}m"
        hours > 0L -> "${hours}h"
        else -> "$mins min"
    }
}

private fun buildCapsuleShareText(snapshot: MonthlySoundCapsuleSnapshot): String {
    val topArtist = snapshot.topArtists.firstOrNull()?.artistName ?: "None yet"
    val topTrack = snapshot.topTracks.firstOrNull()?.let { "${it.title} — ${it.artistName}" } ?: "None yet"
    return buildString {
        appendLine("My ${snapshot.month.formatLabel()} Sound Capsule on Music Stream Pro")
        appendLine("Time listened: ${formatCapsuleMinutes(snapshot.totalListeningMs)} (${snapshot.totalPlays} plays)")
        appendLine("Top Artist: $topArtist")
        appendLine("Top Track: $topTrack")
        snapshot.peakBucket?.let {
            appendLine("Peak Listening Rhythm: ${it.label} (${snapshot.peakHourFormatted})")
        }
    }.trim()
}
