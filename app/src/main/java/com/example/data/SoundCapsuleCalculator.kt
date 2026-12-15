package com.example.data

import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.SongEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class SoundCapsuleMonthKey(
    val year: Int,
    val monthZeroBased: Int, // 0 = Jan .. 11 = Dec
) : Comparable<SoundCapsuleMonthKey> {
    override fun compareTo(other: SoundCapsuleMonthKey): Int {
        val y = year.compareTo(other.year)
        return if (y != 0) y else monthZeroBased.compareTo(other.monthZeroBased)
    }

    fun formatLabel(locale: Locale = Locale.getDefault()): String {
        val cal = Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        return SimpleDateFormat("MMMM yyyy", locale).format(Date(cal.timeInMillis))
    }

    fun formatShortLabel(locale: Locale = Locale.getDefault()): String {
        val cal = Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        return SimpleDateFormat("MMM yy", locale).format(Date(cal.timeInMillis))
    }

    fun daysInMonth(): Int {
        val cal = Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        return cal.getActualMaximum(Calendar.DAY_OF_MONTH).coerceIn(28, 31)
    }

    companion object {
        fun fromEpochMs(epochMs: Long, timeZone: TimeZone = TimeZone.getDefault()): SoundCapsuleMonthKey {
            val cal = Calendar.getInstance(timeZone).apply { timeInMillis = epochMs }
            return SoundCapsuleMonthKey(
                year = cal.get(Calendar.YEAR),
                monthZeroBased = cal.get(Calendar.MONTH),
            )
        }

        fun current(timeZone: TimeZone = TimeZone.getDefault()): SoundCapsuleMonthKey =
            fromEpochMs(System.currentTimeMillis(), timeZone)
    }
}

enum class ListeningTimeOfDayBucket(
    val label: String,
    val windowLabel: String,
) {
    MORNING("Morning Listener", "5 AM – 11 AM"),
    AFTERNOON("Afternoon Groove", "12 PM – 4 PM"),
    EVENING("Evening Unwind", "5 PM – 9 PM"),
    LATE_NIGHT("Late Night Owl", "10 PM – 4 AM");

    companion object {
        fun fromHourOfDay(hour24: Int): ListeningTimeOfDayBucket = when (hour24.coerceIn(0, 23)) {
            in 5..11 -> MORNING
            in 12..16 -> AFTERNOON
            in 17..21 -> EVENING
            else -> LATE_NIGHT
        }
    }
}

data class DailyListeningTrendPoint(
    val dayOfMonth: Int,
    val listenedMs: Long,
    val playCount: Int,
)

data class SoundCapsuleArtistRank(
    val artistName: String,
    val playCount: Int,
    val totalDurationMs: Long,
    val artworkUri: String?,
)

data class SoundCapsuleTrackRank(
    val mediaId: String,
    val title: String,
    val artistName: String,
    val playCount: Int,
    val totalDurationMs: Long,
    val artworkUri: String?,
    val songEntity: SongEntity?,
)

data class MonthlySoundCapsuleSnapshot(
    val month: SoundCapsuleMonthKey,
    val totalListeningMs: Long,
    val totalPlays: Int,
    val activeDaysCount: Int,
    val peakDayOfMonth: Int?,
    val peakDayListeningMs: Long,
    val dailyTrend: List<DailyListeningTrendPoint>,
    val topArtists: List<SoundCapsuleArtistRank>,
    val topTracks: List<SoundCapsuleTrackRank>,
    val peakBucket: ListeningTimeOfDayBucket?,
    val peakHour24: Int?,
    val peakHourSharePercent: Int,
    val bucketDurationsMs: Map<ListeningTimeOfDayBucket, Long>,
) {
    val peakHourFormatted: String
        get() {
            val hr = peakHour24 ?: return "No peak yet"
            return "${formatHour12(hr)} – ${formatHour12((hr + 1) % 24)}"
        }

    companion object {
        fun formatHour12(hour24: Int): String {
            val h = ((hour24 % 24) + 24) % 24
            return when {
                h == 0 -> "12 AM"
                h < 12 -> "$h AM"
                h == 12 -> "12 PM"
                else -> "${h - 12} PM"
            }
        }
    }
}

/**
 * Pure analytics engine computing Spotify-style Monthly Sound Capsule reports directly
 * from Room listening history events.
 */
object SoundCapsuleCalculator {

    fun availableMonths(
        events: List<ListeningEventEntity>,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): List<SoundCapsuleMonthKey> {
        val currentMonth = SoundCapsuleMonthKey.fromEpochMs(nowMs, timeZone)
        val set = linkedSetOf(currentMonth)
        events.forEach { ev ->
            set.add(SoundCapsuleMonthKey.fromEpochMs(ev.playedAtMs, timeZone))
        }
        return set.sortedDescending()
    }

    fun computeForMonth(
        month: SoundCapsuleMonthKey,
        events: List<ListeningEventEntity>,
        allSongs: List<SongEntity>,
        excludedMediaIds: Set<String> = emptySet(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): MonthlySoundCapsuleSnapshot {
        val songsById = allSongs.associateBy { it.mediaId }
        val cal = Calendar.getInstance(timeZone)

        val monthEvents = events.filter { ev ->
            if (ev.mediaId in excludedMediaIds) return@filter false
            cal.timeInMillis = ev.playedAtMs
            cal.get(Calendar.YEAR) == month.year && cal.get(Calendar.MONTH) == month.monthZeroBased
        }

        val daysCount = month.daysInMonth()
        val dailyMs = LongArray(daysCount + 1)
        val dailyPlays = IntArray(daysCount + 1)
        val hourMs = LongArray(24)
        val bucketMs = mutableMapOf<ListeningTimeOfDayBucket, Long>().apply {
            ListeningTimeOfDayBucket.entries.forEach { put(it, 0L) }
        }

        val artistStats = linkedMapOf<String, MutableList<ListeningEventEntity>>()
        val trackStats = linkedMapOf<String, MutableList<ListeningEventEntity>>()

        var totalMs = 0L
        for (ev in monthEvents) {
            val dur = ev.listenedDurationMs.coerceAtLeast(0L)
            totalMs += dur
            cal.timeInMillis = ev.playedAtMs
            val day = cal.get(Calendar.DAY_OF_MONTH).coerceIn(1, daysCount)
            val hour = cal.get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
            dailyMs[day] += dur
            dailyPlays[day] += 1
            hourMs[hour] += dur
            val bucket = ListeningTimeOfDayBucket.fromHourOfDay(hour)
            bucketMs[bucket] = (bucketMs[bucket] ?: 0L) + dur

            val artistKey = ev.artistName.trim().ifBlank { "Unknown Artist" }
            artistStats.getOrPut(artistKey) { mutableListOf() }.add(ev)
            trackStats.getOrPut(ev.mediaId) { mutableListOf() }.add(ev)
        }

        val dailyTrend = (1..daysCount).map { day ->
            DailyListeningTrendPoint(
                dayOfMonth = day,
                listenedMs = dailyMs[day],
                playCount = dailyPlays[day],
            )
        }
        val activeDays = dailyTrend.count { it.playCount > 0 }
        val peakDay = dailyTrend.filter { it.playCount > 0 }.maxByOrNull { it.listenedMs }

        val topArtists = artistStats.entries
            .map { (artistName, evList) ->
                val art = evList.firstNotNullOfOrNull { ev ->
                    val s = songsById[ev.mediaId]
                    s?.customArtworkPath?.takeIf { it.isNotBlank() } ?: s?.artworkUri
                } ?: allSongs.firstOrNull { it.artist.equals(artistName, ignoreCase = true) }?.toAudioTrack()?.artworkUri
                SoundCapsuleArtistRank(
                    artistName = artistName,
                    playCount = evList.size,
                    totalDurationMs = evList.sumOf { it.listenedDurationMs.coerceAtLeast(0L) },
                    artworkUri = art,
                )
            }
            .sortedWith(
                compareByDescending<SoundCapsuleArtistRank> { it.totalDurationMs }
                    .thenByDescending { it.playCount }
                    .thenBy { it.artistName.lowercase() },
            )
            .take(5)

        val topTracks = trackStats.entries
            .map { (mediaId, evList) ->
                val matchedSong = songsById[mediaId]
                val latest = evList.maxByOrNull { it.playedAtMs } ?: evList.first()
                SoundCapsuleTrackRank(
                    mediaId = mediaId,
                    title = matchedSong?.title ?: latest.title,
                    artistName = matchedSong?.artist ?: latest.artistName,
                    playCount = evList.size,
                    totalDurationMs = evList.sumOf { it.listenedDurationMs.coerceAtLeast(0L) },
                    artworkUri = matchedSong?.toAudioTrack()?.artworkUri,
                    songEntity = matchedSong,
                )
            }
            .sortedWith(
                compareByDescending<SoundCapsuleTrackRank> { it.playCount }
                    .thenByDescending { it.totalDurationMs }
                    .thenBy { it.title.lowercase() },
            )
            .take(5)

        val peakBucket = if (monthEvents.isEmpty()) {
            null
        } else {
            bucketMs.entries.maxByOrNull { it.value }?.takeIf { it.value > 0L }?.key
        }
        val peakHourIdx = if (monthEvents.isEmpty()) {
            null
        } else {
            (0 until 24).maxByOrNull { hourMs[it] }?.takeIf { hourMs[it] > 0L }
        }
        val peakHourShare = if (peakHourIdx != null && totalMs > 0L) {
            ((hourMs[peakHourIdx].toDouble() / totalMs.toDouble()) * 100.0).toInt().coerceIn(1, 100)
        } else {
            0
        }

        return MonthlySoundCapsuleSnapshot(
            month = month,
            totalListeningMs = totalMs,
            totalPlays = monthEvents.size,
            activeDaysCount = activeDays,
            peakDayOfMonth = peakDay?.dayOfMonth,
            peakDayListeningMs = peakDay?.listenedMs ?: 0L,
            dailyTrend = dailyTrend,
            topArtists = topArtists,
            topTracks = topTracks,
            peakBucket = peakBucket,
            peakHour24 = peakHourIdx,
            peakHourSharePercent = peakHourShare,
            bucketDurationsMs = bucketMs.toMap(),
        )
    }
}
