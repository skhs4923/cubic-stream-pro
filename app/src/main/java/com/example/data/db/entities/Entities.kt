package com.example.data.db.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.AudioTrack
import com.example.data.TrackSource

@Entity(
    tableName = "songs",
    indices = [
        Index(value = ["title"]),
        Index(value = ["artist"]),
        Index(value = ["isFavorite"]),
        Index(value = ["playCount"]),
    ],
)
data class SongEntity(
    @PrimaryKey val mediaId: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long = -1L,
    val durationMs: Long = 0L,
    val artworkUri: String? = null,
    val customArtworkPath: String? = null,
    val mimeType: String? = null,
    val bitrateKbps: Int? = null,
    val sizeBytes: Long = 0L,
    val dateAddedSec: Long = 0L,
    val folderName: String? = null,
    val source: String = TrackSource.ON_DEVICE.name,
    val isFavorite: Boolean = false,
    val favoriteAtMs: Long? = null,
    val playCount: Int = 0,
    val totalPlayTimeMs: Long = 0L,
    val lastPlayedAtMs: Long? = null,
    val ytmClientLastWorked: String? = null,
) {
    fun toAudioTrack(): AudioTrack {
        val resolvedSource = TrackSource.entries.firstOrNull { it.name == source }
            ?: TrackSource.ON_DEVICE
        return AudioTrack(
            mediaId = mediaId,
            uri = uri,
            title = title,
            artist = artist,
            album = album,
            albumId = albumId,
            durationMs = durationMs,
            artworkUri = customArtworkPath?.takeIf { it.isNotBlank() } ?: artworkUri,
            mimeType = mimeType,
            bitrateKbps = bitrateKbps,
            sizeBytes = sizeBytes,
            dateAddedSec = dateAddedSec,
            folderName = folderName,
            source = resolvedSource,
        )
    }

    companion object {
        fun fromAudioTrack(track: AudioTrack): SongEntity = SongEntity(
            mediaId = track.mediaId,
            uri = track.uri,
            title = track.title,
            artist = track.artist,
            album = track.album,
            albumId = track.albumId,
            durationMs = track.durationMs,
            artworkUri = track.artworkUri,
            mimeType = track.mimeType,
            bitrateKbps = track.bitrateKbps,
            sizeBytes = track.sizeBytes,
            dateAddedSec = track.dateAddedSec,
            folderName = track.folderName,
            source = track.source.name,
        )
    }
}

@Entity(
    tableName = "playlists",
    indices = [
        Index(value = ["browseId"], unique = true),
        Index(value = ["name"]),
    ],
)
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val playlistId: Long = 0L,
    val browseId: String? = null,
    val name: String,
    val description: String? = null,
    val artworkPath: String? = null,
    val isPinned: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "playlist_song_map",
    primaryKeys = ["playlistId", "mediaId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["playlistId"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["mediaId"],
            childColumns = ["mediaId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["playlistId", "position"]),
        Index(value = ["mediaId"]),
    ],
)
data class PlaylistSongCrossRef(
    val playlistId: Long,
    val mediaId: String,
    val position: Int,
    val addedAtMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "listening_history",
    indices = [
        Index(value = ["playedAtMs"]),
        Index(value = ["dayKey"]),
        Index(value = ["mediaId"]),
        Index(value = ["artistName"]),
    ],
)
data class ListeningEventEntity(
    @PrimaryKey(autoGenerate = true) val eventId: Long = 0L,
    val mediaId: String,
    val title: String,
    val artistName: String,
    val playedAtMs: Long = System.currentTimeMillis(),
    val dayKey: String,
    val listenedDurationMs: Long = 0L,
    val completed: Boolean = false,
)

@Entity(tableName = "lyrics")
data class LyricsEntity(
    @PrimaryKey val mediaId: String,
    val provider: String,
    val syncedLrc: String? = null,
    val plainLyrics: String? = null,
    val wordTimingJson: String? = null,
    val translatedLrc: String? = null,
    val romanizedLrc: String? = null,
    val isEditedByUser: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

object DownloadStatus {
    const val QUEUED = "QUEUED"
    const val DOWNLOADING = "DOWNLOADING"
    const val COMPLETED = "COMPLETED"
    const val CORRUPT = "CORRUPT"
    const val FAILED = "FAILED"
}

@Entity(
    tableName = "downloads",
    indices = [Index(value = ["status"])],
)
data class DownloadEntryEntity(
    @PrimaryKey val mediaId: String,
    val localFilePath: String,
    val status: String = DownloadStatus.QUEUED,
    val progressPercent: Int = 0,
    val expectedBytes: Long = 0L,
    val actualBytes: Long = 0L,
    val checksumSha256: String? = null,
    val verifiedAtMs: Long? = null,
    val errorMessage: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "playback_cache",
    indices = [Index(value = ["lastAccessedAtMs"])],
)
data class PlaybackCacheEntity(
    @PrimaryKey val mediaId: String,
    val cacheKey: String,
    val cachedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val isComplete: Boolean = false,
    val lastAccessedAtMs: Long = System.currentTimeMillis(),
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "search_history",
    indices = [Index(value = ["searchedAtMs"])],
)
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val searchedAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "account_sessions")
data class AccountSessionEntity(
    @PrimaryKey val sessionId: String,
    val accountName: String,
    val accountEmail: String? = null,
    val authUser: String = "0",
    val pageId: String? = null,
    val avatarUrl: String? = null,
    val isActive: Boolean = true,
    val isUserLoggedOut: Boolean = false,
    val cookieHeader: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
)
