package com.example.data.db.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.db.entities.PlaylistEntity
import com.example.data.db.entities.PlaylistSongCrossRef
import com.example.data.db.entities.SongEntity
import kotlinx.coroutines.flow.Flow

data class PlaylistWithCount(
    @Embedded val playlist: PlaylistEntity,
    val songCount: Int,
)

@Dao
interface PlaylistDao {

    @Query(
        """
        SELECT p.*, COUNT(m.mediaId) AS songCount
        FROM playlists p
        LEFT JOIN playlist_song_map m ON p.playlistId = m.playlistId
        GROUP BY p.playlistId
        ORDER BY p.isPinned DESC, LOWER(p.name) ASC, p.playlistId ASC
        """,
    )
    fun observePlaylistsWithCounts(): Flow<List<PlaylistWithCount>>

    @Query(
        """
        SELECT s.*
        FROM songs s
        INNER JOIN playlist_song_map m ON s.mediaId = m.mediaId
        WHERE m.playlistId = :playlistId
        ORDER BY m.position ASC, m.addedAtMs ASC
        """,
    )
    fun observeSongsInPlaylist(playlistId: Long): Flow<List<SongEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistIgnore(playlist: PlaylistEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistsIgnore(playlists: List<PlaylistEntity>): List<Long>

    @Update
    suspend fun updatePlaylist(playlist: PlaylistEntity)

    @Update
    suspend fun updatePlaylists(playlists: List<PlaylistEntity>)

    @Query("SELECT * FROM playlists WHERE browseId = :browseId LIMIT 1")
    suspend fun getPlaylistByBrowseId(browseId: String): PlaylistEntity?

    /**
     * Inserts a playlist or updates it in place without `OnConflictStrategy.REPLACE`
     * so `ON DELETE CASCADE` on `playlist_song_map` is never triggered.
     * On a unique `browseId` conflict, resolves the existing row and returns its real `playlistId`.
     */
    @Transaction
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long {
        val rowId = insertPlaylistIgnore(playlist)
        if (rowId != -1L) return rowId
        val browseId = playlist.browseId
        if (!browseId.isNullOrBlank()) {
            val existing = getPlaylistByBrowseId(browseId)
            if (existing != null) {
                updatePlaylist(
                    playlist.copy(
                        playlistId = existing.playlistId,
                        artworkPath = playlist.artworkPath ?: existing.artworkPath,
                        isPinned = existing.isPinned || playlist.isPinned,
                        createdAtMs = existing.createdAtMs,
                        updatedAtMs = System.currentTimeMillis(),
                    ),
                )
                return existing.playlistId
            }
        }
        updatePlaylist(playlist)
        return playlist.playlistId
    }

    @Transaction
    suspend fun upsertPlaylistsRaw(playlists: List<PlaylistEntity>) {
        if (playlists.isEmpty()) return
        val results = insertPlaylistsIgnore(playlists)
        val toUpdate = mutableListOf<PlaylistEntity>()
        playlists.forEachIndexed { index, playlist ->
            if (results.getOrNull(index) == -1L) {
                val browseId = playlist.browseId
                val resolved = if (playlist.playlistId <= 0L && !browseId.isNullOrBlank()) {
                    val existing = getPlaylistByBrowseId(browseId)
                    if (existing != null) playlist.copy(playlistId = existing.playlistId) else playlist
                } else {
                    playlist
                }
                toUpdate += resolved
            }
        }
        if (toUpdate.isNotEmpty()) {
            updatePlaylists(toUpdate)
        }
    }

    @Query("SELECT * FROM playlists WHERE playlistId = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: Long): PlaylistEntity?

    @Query("UPDATE playlists SET name = :name, updatedAtMs = :updatedAtMs WHERE playlistId = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String, updatedAtMs: Long = System.currentTimeMillis())

    @Query(
        """
        UPDATE playlists
        SET name = :name,
            description = :description,
            artworkPath = :artworkPath,
            updatedAtMs = :updatedAtMs
        WHERE playlistId = :playlistId
        """,
    )
    suspend fun updatePlaylistDetails(
        playlistId: Long,
        name: String,
        description: String?,
        artworkPath: String?,
        updatedAtMs: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE playlists SET isPinned = :pinned, updatedAtMs = :updatedAtMs WHERE playlistId = :playlistId")
    suspend fun setPinned(playlistId: Long, pinned: Boolean, updatedAtMs: Long = System.currentTimeMillis())

    @Query("DELETE FROM playlists WHERE playlistId = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_song_map WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSongMapping(mapping: PlaylistSongCrossRef)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSongMappingsRaw(mappings: List<PlaylistSongCrossRef>)

    @Transaction
    suspend fun appendSongToPlaylist(playlistId: Long, mediaId: String) {
        val nextPos = getMaxPosition(playlistId) + 1
        insertSongMapping(
            PlaylistSongCrossRef(
                playlistId = playlistId,
                mediaId = mediaId,
                position = nextPos,
            ),
        )
    }

    @Query("DELETE FROM playlist_song_map WHERE playlistId = :playlistId AND mediaId = :mediaId")
    suspend fun removeSongFromPlaylist(playlistId: Long, mediaId: String)

    @Query("DELETE FROM playlist_song_map WHERE playlistId = :playlistId")
    suspend fun deleteMappingsForPlaylist(playlistId: Long)

    @Query(
        """
        SELECT s.*
        FROM songs s
        INNER JOIN playlist_song_map m ON s.mediaId = m.mediaId
        WHERE m.playlistId = :playlistId
        ORDER BY m.position ASC, m.addedAtMs ASC
        """,
    )
    suspend fun getSongsInPlaylistSnapshot(playlistId: Long): List<SongEntity>

    @Transaction
    suspend fun replaceSongsInPlaylist(playlistId: Long, mediaIds: List<String>) {
        deleteMappingsForPlaylist(playlistId)
        val distinct = mediaIds.filter { it.isNotBlank() }.distinct()
        if (distinct.isEmpty()) return
        val now = System.currentTimeMillis()
        insertSongMappingsRaw(
            distinct.mapIndexed { index, mediaId ->
                PlaylistSongCrossRef(
                    playlistId = playlistId,
                    mediaId = mediaId,
                    position = index,
                    addedAtMs = now + index,
                )
            },
        )
    }

    @Query("SELECT * FROM playlists")
    suspend fun getAllPlaylistsSnapshot(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_song_map")
    suspend fun getAllMappingsSnapshot(): List<PlaylistSongCrossRef>

    @Query("DELETE FROM playlist_song_map")
    suspend fun clearAllMappings()

    @Query("DELETE FROM playlists")
    suspend fun clearAllPlaylists()
}
