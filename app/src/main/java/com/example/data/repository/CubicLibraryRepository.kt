package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.AudioTrack
import com.example.data.db.CubicMusicDatabase
import com.example.data.db.dao.ArtistPlaySummary
import com.example.data.db.dao.PlaylistWithCount
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.LyricsEntity
import com.example.data.db.entities.PlaylistEntity
import com.example.data.db.entities.SearchHistoryEntity
import com.example.data.db.entities.SongEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ListeningStatsSnapshot(
    val totalPlays: Int = 0,
    val totalListeningMs: Long = 0L,
    val currentDailyStreak: Int = 0,
    val longestDailyStreak: Int = 0,
    val topArtists: List<ArtistPlaySummary> = emptyList(),
)

/**
 * Single source of truth coordinating Room persistence for songs, playlists,
 * play counts, daily listening streaks, lyrics, downloads, playback cache, and custom artwork.
 */
class CubicLibraryRepository(
    private val context: Context,
    private val db: CubicMusicDatabase,
) {
    private val songDao = db.songDao()
    private val playlistDao = db.playlistDao()
    private val historyDao = db.historyAndStatsDao()
    private val lyricsDao = db.lyricsDao()
    private val downloadAndCacheDao = db.downloadAndCacheDao()
    private val searchAndSessionDao = db.searchAndSessionDao()

    private val customArtworkDir: File by lazy {
        File(context.filesDir, "custom_artwork").apply { mkdirs() }
    }

    val allSongsFlow: Flow<List<SongEntity>> = songDao.observeAllSongs()

    val favoriteSongsFlow: Flow<List<SongEntity>> = songDao.observeFavoriteSongs()

    val playlistsWithCountsFlow: Flow<List<PlaylistWithCount>> = playlistDao.observePlaylistsWithCounts()

    val recentHistoryFlow: Flow<List<ListeningEventEntity>> = historyDao.observeRecentHistory(limit = 100)

    val downloadedSongsFlow: Flow<List<SongEntity>> = downloadAndCacheDao.observeDownloadedSongs()

    val cachedSongsFlow: Flow<List<SongEntity>> = downloadAndCacheDao.observeCachedSongs()

    val corruptDownloadsFlow: Flow<List<DownloadEntryEntity>> = downloadAndCacheDao.observeCorruptDownloads()

    val totalCachedBytesFlow: Flow<Long> = downloadAndCacheDao.observeTotalCachedBytes()

    val searchHistoryFlow: Flow<List<SearchHistoryEntity>> = searchAndSessionDao.observeSearchHistory(limit = 50)

    val listeningStatsFlow: Flow<ListeningStatsSnapshot> = combine(
        historyDao.observeTotalPlayCount(),
        historyDao.observeListeningTimeSince(0L),
        historyDao.observeDistinctListeningDays(),
        historyDao.observeTopArtistsSince(sinceMs = 0L, limit = 5),
    ) { totalPlays, totalMs, distinctDays, topArtists ->
        val (currentStreak, longestStreak) = computeStreaks(distinctDays)
        ListeningStatsSnapshot(
            totalPlays = totalPlays,
            totalListeningMs = totalMs,
            currentDailyStreak = currentStreak,
            longestDailyStreak = longestStreak,
            topArtists = topArtists,
        )
    }

    fun observeSongsInPlaylist(playlistId: Long): Flow<List<SongEntity>> =
        playlistDao.observeSongsInPlaylist(playlistId)

    fun observeLyrics(mediaId: String): Flow<LyricsEntity?> =
        lyricsDao.observeLyrics(mediaId)

    suspend fun syncAudioTracks(tracks: List<AudioTrack>) {
        if (tracks.isEmpty()) return
        songDao.upsertPreservingUserState(tracks.map(SongEntity::fromAudioTrack))
    }

    suspend fun toggleFavorite(mediaId: String) {
        val existing = songDao.getSongById(mediaId) ?: return
        songDao.setFavorite(mediaId, !existing.isFavorite)
    }

    suspend fun recordTrackPlayed(
        track: AudioTrack,
        listenedDurationMs: Long = track.durationMs.coerceAtLeast(15_000L),
        completed: Boolean = true,
    ) {
        val now = System.currentTimeMillis()
        // Ensure song row exists before incrementing stats
        if (songDao.getSongById(track.mediaId) == null) {
            songDao.upsertPreservingUserState(listOf(SongEntity.fromAudioTrack(track)))
        }
        songDao.incrementPlayStats(
            mediaId = track.mediaId,
            addedDurationMs = listenedDurationMs.coerceAtLeast(0L),
            playedAtMs = now,
        )
        historyDao.insertEvent(
            ListeningEventEntity(
                mediaId = track.mediaId,
                title = track.title,
                artistName = track.artist,
                playedAtMs = now,
                dayKey = formatDayKey(now),
                listenedDurationMs = listenedDurationMs.coerceAtLeast(0L),
                completed = completed,
            ),
        )
    }

    suspend fun createPlaylist(name: String, description: String? = null): Long {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Playlist name cannot be blank" }
        return playlistDao.insertPlaylist(
            PlaylistEntity(
                name = cleanName,
                description = description?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isNotEmpty()) {
            playlistDao.renamePlaylist(playlistId, cleanName)
        }
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun addSongToPlaylist(playlistId: Long, track: AudioTrack) {
        if (songDao.getSongById(track.mediaId) == null) {
            songDao.upsertPreservingUserState(listOf(SongEntity.fromAudioTrack(track)))
        }
        playlistDao.appendSongToPlaylist(playlistId, track.mediaId)
    }

    suspend fun removeSongFromPlaylist(playlistId: Long, mediaId: String) {
        playlistDao.removeSongFromPlaylist(playlistId, mediaId)
    }

    /**
     * Copies a user-selected cover image (from Android Photo Picker) into app-managed internal storage
     * and binds it to [mediaId] so remote metadata refreshes never overwrite custom artwork.
     */
    suspend fun setCustomArtwork(mediaId: String, sourceImageUri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(mediaId.toByteArray())
                .take(8)
                .joinToString("") { "%02x".format(it) }
            val destFile = File(customArtworkDir, "cover_$hash.jpg")
            context.contentResolver.openInputStream(sourceImageUri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext null

            val fileUri = Uri.fromFile(destFile).toString()
            songDao.updateCustomArtwork(mediaId, fileUri)
            fileUri
        } catch (t: Throwable) {
            Timber.e(t, "Failed to persist custom artwork for %s", mediaId)
            null
        }
    }

    suspend fun saveSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            searchAndSessionDao.upsertSearchQuery(SearchHistoryEntity(query = trimmed))
        }
    }

    suspend fun clearAllSearchHistory() {
        searchAndSessionDao.clearAllSearchHistory()
    }

    companion object {
        private fun dayFormatter(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        fun formatDayKey(epochMs: Long): String = dayFormatter().format(Date(epochMs))

        /**
         * Computes (currentStreakDays, longestStreakDays) from sorted distinct `yyyy-MM-dd` day keys.
         * Uses UTC noon epoch-day math so local timezone offsets and DST transitions never shift day boundaries.
         */
        fun computeStreaks(distinctDaysDesc: List<String>): Pair<Int, Int> {
            if (distinctDaysDesc.isEmpty()) return 0 to 0
            val utc = TimeZone.getTimeZone("UTC")
            val fmt = dayFormatter().apply { timeZone = utc }
            val epochDays = distinctDaysDesc.mapNotNull { key ->
                runCatching {
                    val date = fmt.parse(key) ?: return@runCatching null
                    val cal = Calendar.getInstance(utc).apply {
                        time = date
                        set(Calendar.HOUR_OF_DAY, 12)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    cal.timeInMillis / 86_400_000L
                }.getOrNull()
            }.distinct().sortedDescending()

            if (epochDays.isEmpty()) return 0 to 0

            // Longest streak scan
            var longest = 1
            var running = 1
            for (i in 1 until epochDays.size) {
                if (epochDays[i - 1] - epochDays[i] == 1L) {
                    running++
                    if (running > longest) longest = running
                } else {
                    running = 1
                }
            }

            // Current streak counts backward starting from today or yesterday (in local calendar date)
            val localToday = Calendar.getInstance()
            val todayEpochDay = Calendar.getInstance(utc).apply {
                set(Calendar.YEAR, localToday.get(Calendar.YEAR))
                set(Calendar.MONTH, localToday.get(Calendar.MONTH))
                set(Calendar.DAY_OF_MONTH, localToday.get(Calendar.DAY_OF_MONTH))
                set(Calendar.HOUR_OF_DAY, 12)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis / 86_400_000L

            val mostRecent = epochDays.first()
            val current = if (todayEpochDay - mostRecent <= 1L) {
                var streak = 1
                for (i in 1 until epochDays.size) {
                    if (epochDays[i - 1] - epochDays[i] == 1L) {
                        streak++
                    } else {
                        break
                    }
                }
                streak
            } else {
                0
            }

            return current to longest
        }
    }
}
