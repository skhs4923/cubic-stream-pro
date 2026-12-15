package com.example.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.db.entities.ListeningEventEntity
import kotlinx.coroutines.flow.Flow

data class ArtistPlaySummary(
    val artistName: String,
    val playCount: Int,
    val totalDurationMs: Long,
)

@Dao
interface HistoryAndStatsDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: ListeningEventEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEventsRaw(events: List<ListeningEventEntity>)

    @Query("SELECT * FROM listening_history ORDER BY playedAtMs DESC LIMIT :limit")
    fun observeRecentHistory(limit: Int = 100): Flow<List<ListeningEventEntity>>

    @Query("SELECT * FROM listening_history ORDER BY playedAtMs DESC")
    fun observeAllHistory(): Flow<List<ListeningEventEntity>>

    @Query("SELECT DISTINCT dayKey FROM listening_history ORDER BY dayKey DESC")
    fun observeDistinctListeningDays(): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM listening_history")
    fun observeTotalPlayCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(listenedDurationMs), 0) FROM listening_history WHERE playedAtMs >= :sinceMs")
    fun observeListeningTimeSince(sinceMs: Long): Flow<Long>

    @Query(
        """
        SELECT artistName, COUNT(*) AS playCount, COALESCE(SUM(listenedDurationMs), 0) AS totalDurationMs
        FROM listening_history
        WHERE playedAtMs >= :sinceMs
        GROUP BY artistName
        ORDER BY playCount DESC, totalDurationMs DESC
        LIMIT :limit
        """,
    )
    fun observeTopArtistsSince(sinceMs: Long, limit: Int = 10): Flow<List<ArtistPlaySummary>>

    @Query("SELECT * FROM listening_history")
    suspend fun getAllEventsSnapshot(): List<ListeningEventEntity>

    @Query("DELETE FROM listening_history")
    suspend fun clearHistory()
}
