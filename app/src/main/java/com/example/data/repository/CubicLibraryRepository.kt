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

    @Volatile
    var onHistoryEventRecorded: ((track: AudioTrack, listenedDurationMs: Long, playedAtMs: Long) -> Unit)? = null

    suspend fun getPlaylistById(playlistId: Long): PlaylistEntity? = playlistDao.getPlaylistById(playlistId)

    val allSongsFlow: Flow<List<SongEntity>> = songDao.observeAllSongs()

    val favoriteSongsFlow: Flow<List<SongEntity>> = songDao.observeFavoriteSongs()

    val playlistsWithCountsFlow: Flow<List<PlaylistWithCount>> = playlistDao.observePlaylistsWithCounts()

    val recentHistoryFlow: Flow<List<ListeningEventEntity>> = historyDao.observeRecentHistory(limit = 100)

    val allHistoryFlow: Flow<List<ListeningEventEntity>> = historyDao.observeAllHistory()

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

    /**
     * Heart+ bulk-favorite: finds all tracks in [tracks] that are not yet favorited in Room,
     * safely upserts any missing online tracks without disturbing playlists, and marks them
     * favorite in small batches while emitting `(completed, total)` progress updates.
     */
    suspend fun bulkFavoriteTracks(
        tracks: List<AudioTrack>,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): Int = withContext(Dispatchers.IO) {
        val distinctTracks = tracks.distinctBy { it.mediaId }
        if (distinctTracks.isEmpty()) return@withContext 0

        val existingById = distinctTracks
            .map { it.mediaId }
            .chunked(500)
            .flatMap { chunk -> songDao.getSongsByIds(chunk) }
            .associateBy { it.mediaId }

        val unlikedTracks = distinctTracks.filter { track ->
            existingById[track.mediaId]?.isFavorite != true
        }
        val total = unlikedTracks.size
        if (total == 0) {
            onProgress(0, 0)
            return@withContext 0
        }

        val now = System.currentTimeMillis()
        val batchSize = 10
        var completed = 0
        onProgress(0, total)

        unlikedTracks.chunked(batchSize).forEach { batch ->
            val missingEntities = batch
                .filter { existingById[it.mediaId] == null }
                .map { SongEntity.fromAudioTrack(it).copy(isFavorite = true, favoriteAtMs = now) }
            if (missingEntities.isNotEmpty()) {
                songDao.upsertPreservingUserState(missingEntities)
            }
            songDao.bulkSetFavorite(
                mediaIds = batch.map { it.mediaId },
                isFavorite = true,
                timestampMs = now,
            )
            completed += batch.size
            onProgress(completed, total)
        }
        completed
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
        onHistoryEventRecorded?.invoke(track, listenedDurationMs.coerceAtLeast(0L), now)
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

    /**
     * Persists updated playlist name, optional description/bio, and optional custom cover image
     * (copied into app-managed internal storage) or resets custom artwork back to auto-collage.
     */
    suspend fun updatePlaylistDetails(
        playlistId: Long,
        newName: String,
        newDescription: String?,
        newCoverImageUri: Uri? = null,
        resetCoverToCollage: Boolean = false,
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return@withContext false
        val existing = playlistDao.getPlaylistById(playlistId) ?: return@withContext false
        val cleanDescription = newDescription?.trim()?.takeIf { it.isNotEmpty() }

        val resolvedArtworkPath: String? = when {
            resetCoverToCollage -> {
                deleteManagedArtworkFileIfPresent(existing.artworkPath)
                null
            }
            newCoverImageUri != null -> {
                persistPlaylistCoverImage(playlistId, newCoverImageUri)
                    ?.also { newPath ->
                        if (existing.artworkPath != newPath) {
                            deleteManagedArtworkFileIfPresent(existing.artworkPath)
                        }
                    }
                    ?: existing.artworkPath
            }
            else -> existing.artworkPath
        }

        playlistDao.updatePlaylistDetails(
            playlistId = playlistId,
            name = cleanName,
            description = cleanDescription,
            artworkPath = resolvedArtworkPath,
            updatedAtMs = System.currentTimeMillis(),
        )
        true
    }

    private fun persistPlaylistCoverImage(playlistId: Long, sourceImageUri: Uri): String? {
        return try {
            val destFile = File(customArtworkDir, "playlist_${playlistId}_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(sourceImageUri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            Uri.fromFile(destFile).toString()
        } catch (t: Throwable) {
            Timber.e(t, "Failed to persist custom playlist cover for playlist %d", playlistId)
            null
        }
    }

    private fun deleteManagedArtworkFileIfPresent(artworkUriString: String?) {
        if (artworkUriString.isNullOrBlank()) return
        runCatching {
            val uri = Uri.parse(artworkUriString)
            if (uri.scheme == "file") {
                val path = uri.path ?: return
                val file = File(path)
                if (file.exists() && file.parentFile?.canonicalPath == customArtworkDir.canonicalPath) {
                    file.delete()
                }
            }
        }
    }

    suspend fun deletePlaylist(playlistId: Long) {
        val existing = playlistDao.getPlaylistById(playlistId)
        deleteManagedArtworkFileIfPresent(existing?.artworkPath)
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
        private val UTC_TZ: TimeZone = TimeZone.getTimeZone("UTC")
        private const val MILLIS_PER_DAY = 86_400_000L

        private fun dayFormatter(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        fun formatDayKey(epochMs: Long): String = dayFormatter().format(Date(epochMs))

        private fun utcNoonEpochDay(year: Int, monthZeroBased: Int, dayOfMonth: Int): Long {
            val utc = Calendar.getInstance(UTC_TZ).apply {
                clear()
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, monthZeroBased)
                set(Calendar.DAY_OF_MONTH, dayOfMonth)
                set(Calendar.HOUR_OF_DAY, 12)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return Math.floorDiv(utc.timeInMillis, MILLIS_PER_DAY)
        }

        private fun parseDayKeyToEpochDay(key: String): Long? {
            val parts = key.trim().split('-')
            if (parts.size != 3) return null
            val year = parts[0].toIntOrNull() ?: return null
            val month = parts[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
            val day = parts[2].toIntOrNull()?.takeIf { it in 1..31 } ?: return null
            return utcNoonEpochDay(year, month - 1, day)
        }

        /**
         * Computes (currentStreakDays, longestStreakDays) from distinct `yyyy-MM-dd` day keys.
         * Uses local calendar date + UTC noon epoch-day math so DST/timezone offsets never drift day differences.
         */
        fun computeStreaks(distinctDaysDesc: List<String>): Pair<Int, Int> {
            if (distinctDaysDesc.isEmpty()) return 0 to 0
            val epochDays = distinctDaysDesc
                .mapNotNull(::parseDayKeyToEpochDay)
                .distinct()
                .sortedDescending()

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

            // Current streak counts backward starting from local today or local yesterday
            val localNow = Calendar.getInstance()
            val todayEpochDay = utcNoonEpochDay(
                year = localNow.get(Calendar.YEAR),
                monthZeroBased = localNow.get(Calendar.MONTH),
                dayOfMonth = localNow.get(Calendar.DAY_OF_MONTH),
            )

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
