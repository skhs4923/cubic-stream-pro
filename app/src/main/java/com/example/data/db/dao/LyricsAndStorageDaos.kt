package com.example.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.db.entities.AccountSessionEntity
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.DownloadStatus
import com.example.data.db.entities.LyricsEntity
import com.example.data.db.entities.PlaybackCacheEntity
import com.example.data.db.entities.SearchHistoryEntity
import com.example.data.db.entities.SongEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LyricsDao {

    @Query("SELECT * FROM lyrics WHERE mediaId = :mediaId LIMIT 1")
    fun observeLyrics(mediaId: String): Flow<LyricsEntity?>

    @Query("SELECT * FROM lyrics WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getLyrics(mediaId: String): LyricsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLyrics(lyrics: LyricsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLyricsRaw(items: List<LyricsEntity>)

    @Query("DELETE FROM lyrics WHERE mediaId = :mediaId")
    suspend fun deleteLyrics(mediaId: String)

    @Query("SELECT * FROM lyrics")
    suspend fun getAllLyricsSnapshot(): List<LyricsEntity>

    @Query("DELETE FROM lyrics")
    suspend fun clearAllLyrics()
}

@Dao
interface DownloadAndCacheDao {

    // Segmented Library View 1: Verified Healthy Downloads (never polluted by corrupt files)
    @Query(
        """
        SELECT s.*
        FROM songs s
        INNER JOIN downloads d ON s.mediaId = d.mediaId
        WHERE d.status = '${DownloadStatus.COMPLETED}'
        ORDER BY d.updatedAtMs DESC
        """,
    )
    fun observeDownloadedSongs(): Flow<List<SongEntity>>

    // Segmented Library View 2: Verified Corrupt Files (isolated for inspection/redownload)
    @Query("SELECT * FROM downloads WHERE status = '${DownloadStatus.CORRUPT}' ORDER BY updatedAtMs DESC")
    fun observeCorruptDownloads(): Flow<List<DownloadEntryEntity>>

    // Segmented Library View 3: Cached Audio Tracks (preserving cached indicators)
    @Query(
        """
        SELECT s.*
        FROM songs s
        INNER JOIN playback_cache c ON s.mediaId = c.mediaId
        ORDER BY c.lastAccessedAtMs DESC
        """,
    )
    fun observeCachedSongs(): Flow<List<SongEntity>>

    @Query("SELECT * FROM downloads ORDER BY updatedAtMs DESC")
    fun observeAllDownloads(): Flow<List<DownloadEntryEntity>>

    @Query("SELECT * FROM downloads WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getDownload(mediaId: String): DownloadEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownload(entry: DownloadEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownloadsRaw(entries: List<DownloadEntryEntity>)

    @Query(
        """
        UPDATE downloads
        SET status = '${DownloadStatus.CORRUPT}',
            errorMessage = :reason,
            verifiedAtMs = :verifiedAtMs,
            updatedAtMs = :verifiedAtMs
        WHERE mediaId = :mediaId
        """,
    )
    suspend fun markDownloadCorrupt(
        mediaId: String,
        reason: String,
        verifiedAtMs: Long = System.currentTimeMillis(),
    )

    @Query("DELETE FROM downloads WHERE mediaId = :mediaId")
    suspend fun deleteDownload(mediaId: String)

    @Query("SELECT * FROM downloads")
    suspend fun getAllDownloadsSnapshot(): List<DownloadEntryEntity>

    @Query("DELETE FROM downloads")
    suspend fun clearAllDownloads()

    @Query("SELECT COALESCE(SUM(cachedBytes), 0) FROM playback_cache")
    fun observeTotalCachedBytes(): Flow<Long>

    @Query("SELECT * FROM playback_cache ORDER BY lastAccessedAtMs ASC")
    suspend fun getCacheEntriesOldestFirst(): List<PlaybackCacheEntity>

    @Query("SELECT * FROM playback_cache WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getCacheEntry(mediaId: String): PlaybackCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCacheEntry(entry: PlaybackCacheEntity)

    @Query("UPDATE playback_cache SET lastAccessedAtMs = :timestampMs WHERE mediaId = :mediaId")
    suspend fun touchCacheEntry(mediaId: String, timestampMs: Long = System.currentTimeMillis())

    @Query("DELETE FROM playback_cache WHERE mediaId = :mediaId")
    suspend fun deleteCacheEntry(mediaId: String)

    @Query("DELETE FROM playback_cache")
    suspend fun clearPlaybackCache()
}

@Dao
interface SearchAndSessionDao {

    @Query("SELECT * FROM search_history ORDER BY searchedAtMs DESC LIMIT :limit")
    fun observeSearchHistory(limit: Int = 50): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchQuery(entry: SearchHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchHistoryRaw(entries: List<SearchHistoryEntity>)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun deleteSearchQuery(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearAllSearchHistory()

    @Query("SELECT * FROM search_history")
    suspend fun getAllSearchHistorySnapshot(): List<SearchHistoryEntity>

    @Query("SELECT * FROM account_sessions WHERE isActive = 1 LIMIT 1")
    fun observeActiveSession(): Flow<AccountSessionEntity?>

    @Query("SELECT * FROM account_sessions WHERE isActive = 1 AND isUserLoggedOut = 0 ORDER BY updatedAtMs DESC LIMIT 1")
    suspend fun getActiveSessionSnapshot(): AccountSessionEntity?

    @Query("SELECT * FROM account_sessions ORDER BY updatedAtMs DESC")
    fun observeAllSessions(): Flow<List<AccountSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: AccountSessionEntity)

    @Query("UPDATE account_sessions SET isActive = 0 WHERE sessionId != :activeSessionId")
    suspend fun deactivateOtherSessions(activeSessionId: String)

    @Query("UPDATE account_sessions SET isUserLoggedOut = :loggedOut, updatedAtMs = :updatedAtMs WHERE sessionId = :sessionId")
    suspend fun setUserLoggedOut(
        sessionId: String,
        loggedOut: Boolean,
        updatedAtMs: Long = System.currentTimeMillis(),
    )
}
