package com.example.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.db.entities.SongEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {

    @Query("SELECT * FROM songs ORDER BY LOWER(title) ASC, LOWER(artist) ASC, mediaId ASC")
    fun observeAllSongs(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE isFavorite = 1 ORDER BY favoriteAtMs DESC, LOWER(title) ASC")
    fun observeFavoriteSongs(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE playCount > 0 ORDER BY playCount DESC, totalPlayTimeMs DESC LIMIT :limit")
    fun observeMostPlayedSongs(limit: Int = 25): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getSongById(mediaId: String): SongEntity?

    @Query("SELECT * FROM songs WHERE mediaId IN (:mediaIds)")
    suspend fun getSongsByIds(mediaIds: List<String>): List<SongEntity>

    @Query("SELECT * FROM songs")
    suspend fun getAllSongsSnapshot(): List<SongEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(songs: List<SongEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(song: SongEntity): Long

    @Update
    suspend fun updateAll(songs: List<SongEntity>)

    @Update
    suspend fun update(song: SongEntity)

    /**
     * Non-destructive upsert that NEVER uses `OnConflictStrategy.REPLACE`.
     * SQLite's `INSERT OR REPLACE` deletes and re-inserts conflicting rows, which fires
     * `ON DELETE CASCADE` on `playlist_song_map` and causes songs to vanish from playlists.
     */
    @Transaction
    suspend fun upsertAllRaw(songs: List<SongEntity>) {
        if (songs.isEmpty()) return
        val deduped = songs.associateBy { it.mediaId }.values.toList()
        val insertResults = insertAllIgnore(deduped)
        val toUpdate = deduped.filterIndexed { index, _ -> insertResults.getOrNull(index) == -1L }
        if (toUpdate.isNotEmpty()) {
            updateAll(toUpdate)
        }
    }

    @Transaction
    suspend fun upsertRaw(song: SongEntity) {
        if (insertIgnore(song) == -1L) {
            update(song)
        }
    }

    /**
     * Upserts scanned or fetched songs using INSERT(IGNORE) + UPDATE (never DELETE+INSERT)
     * so playlist memberships in `playlist_song_map` are never cascade-deleted, while strictly
     * preserving user-owned fields: custom artwork, favorites, play stats, and last working client.
     */
    @Transaction
    suspend fun upsertPreservingUserState(incoming: List<SongEntity>) {
        if (incoming.isEmpty()) return
        val dedupedIncoming = incoming.associateBy { it.mediaId }.values.toList()
        val existingById = dedupedIncoming
            .map { it.mediaId }
            .chunked(500)
            .flatMap { chunk -> getSongsByIds(chunk) }
            .associateBy { it.mediaId }
        val toInsert = mutableListOf<SongEntity>()
        val toUpdate = mutableListOf<SongEntity>()

        for (fresh in dedupedIncoming) {
            val old = existingById[fresh.mediaId]
            if (old == null) {
                toInsert += fresh
            } else {
                val mergedAlbum = fresh.album.takeIf {
                    it.isNotBlank() && it != "YouTube Music" && it != "Single"
                } ?: old.album
                val mergedArtist = fresh.artist.takeIf {
                    it.isNotBlank() && it != "Unknown Artist"
                } ?: old.artist
                toUpdate += fresh.copy(
                    artist = mergedArtist,
                    album = mergedAlbum,
                    customArtworkPath = old.customArtworkPath ?: fresh.customArtworkPath,
                    artworkUri = old.customArtworkPath ?: fresh.artworkUri ?: old.artworkUri,
                    isFavorite = old.isFavorite,
                    favoriteAtMs = old.favoriteAtMs,
                    playCount = old.playCount,
                    totalPlayTimeMs = old.totalPlayTimeMs,
                    lastPlayedAtMs = old.lastPlayedAtMs,
                    ytmClientLastWorked = old.ytmClientLastWorked ?: fresh.ytmClientLastWorked,
                )
            }
        }

        if (toInsert.isNotEmpty()) {
            val insertResults = insertAllIgnore(toInsert)
            val conflicted = toInsert.filterIndexed { index, _ -> insertResults.getOrNull(index) == -1L }
            if (conflicted.isNotEmpty()) {
                toUpdate.addAll(conflicted)
            }
        }
        if (toUpdate.isNotEmpty()) {
            updateAll(toUpdate)
        }
    }

    @Query(
        """
        UPDATE songs
        SET isFavorite = :isFavorite,
            favoriteAtMs = CASE WHEN :isFavorite = 1 THEN :timestampMs ELSE NULL END
        WHERE mediaId = :mediaId
        """,
    )
    suspend fun setFavorite(mediaId: String, isFavorite: Boolean, timestampMs: Long = System.currentTimeMillis())

    @Query(
        """
        UPDATE songs
        SET isFavorite = :isFavorite,
            favoriteAtMs = CASE WHEN :isFavorite = 1 THEN :timestampMs ELSE NULL END
        WHERE mediaId IN (:mediaIds)
        """,
    )
    suspend fun bulkSetFavorite(
        mediaIds: List<String>,
        isFavorite: Boolean = true,
        timestampMs: Long = System.currentTimeMillis(),
    )

    @Query(
        """
        UPDATE songs
        SET playCount = playCount + 1,
            totalPlayTimeMs = totalPlayTimeMs + :addedDurationMs,
            lastPlayedAtMs = :playedAtMs
        WHERE mediaId = :mediaId
        """,
    )
    suspend fun incrementPlayStats(
        mediaId: String,
        addedDurationMs: Long,
        playedAtMs: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE songs SET customArtworkPath = :localArtworkPath WHERE mediaId = :mediaId")
    suspend fun updateCustomArtwork(mediaId: String, localArtworkPath: String?)

    @Query("UPDATE songs SET ytmClientLastWorked = :clientName WHERE mediaId = :mediaId")
    suspend fun updateLastWorkingClient(mediaId: String, clientName: String)

    @Query("DELETE FROM songs WHERE mediaId = :mediaId")
    suspend fun deleteSong(mediaId: String)

    @Query("DELETE FROM songs")
    suspend fun clearAllSongs()
}
