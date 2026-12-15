package com.example.data

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

enum class LocalSortOrder(val label: String) {
    TITLE_ASC("Title A–Z"),
    ARTIST_ASC("Artist A–Z"),
    DATE_ADDED_DESC("Recently Added"),
    DURATION_DESC("Longest First"),
}

sealed interface MediaStoreScanResult {
    data class Success(val tracks: List<AudioTrack>) : MediaStoreScanResult
    data class PermissionDenied(
        val message: String = "Audio storage permission is required to scan on-device music",
    ) : MediaStoreScanResult
    data class Error(
        val message: String,
        val cause: Throwable? = null,
    ) : MediaStoreScanResult
}

/**
 * Production on-device audio scanner supporting:
 * 1. MediaStore.Audio.Media full-device scanning (API 24..36 scoped-storage compliant).
 * 2. Zero-permission Storage Access Framework (SAF) audio file import with embedded cover extraction.
 */
class LocalAudioScanner(private val context: Context) {

    @Volatile
    var lastScanError: String? = null
        private set

    private val artworkCacheDir: File by lazy {
        File(context.filesDir, "imported_artwork").apply { mkdirs() }
    }

    suspend fun scanMediaStore(
        sortOrder: LocalSortOrder = LocalSortOrder.TITLE_ASC,
        minDurationMs: Long = 3_000L,
    ): List<AudioTrack> = when (val result = scanMediaStoreResult(sortOrder, minDurationMs)) {
        is MediaStoreScanResult.Success -> result.tracks
        is MediaStoreScanResult.PermissionDenied,
        is MediaStoreScanResult.Error -> emptyList()
    }

    suspend fun scanMediaStoreResult(
        sortOrder: LocalSortOrder = LocalSortOrder.TITLE_ASC,
        minDurationMs: Long = 3_000L,
    ): MediaStoreScanResult = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<AudioTrack>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.DATE_ADDED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val selectionArgs = arrayOf(minDurationMs.toString())

        try {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id,
                    )
                    val albumId = cursor.getLong(albumIdCol)
                    val artworkUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(ALBUM_ART_BASE_URI, albumId).toString()
                    } else {
                        null
                    }
                    val rawTitle = cursor.getString(titleCol).orEmpty().trim()
                    val rawArtist = cursor.getString(artistCol).orEmpty().trim()
                    val rawAlbum = cursor.getString(albumCol).orEmpty().trim()
                    val folder = if (relPathCol >= 0) {
                        cursor.getString(relPathCol)?.trimEnd('/')?.substringAfterLast('/')
                    } else {
                        null
                    }
                    val bitrateBps = if (bitrateCol >= 0) cursor.getInt(bitrateCol) else 0

                    tracks += AudioTrack(
                        mediaId = "local_$id",
                        uri = contentUri.toString(),
                        title = rawTitle.ifBlank { "Track #$id" },
                        artist = if (rawArtist.isBlank() || rawArtist == "<unknown>") "Unknown Artist" else rawArtist,
                        album = if (rawAlbum.isBlank() || rawAlbum == "<unknown>") "On Device" else rawAlbum,
                        albumId = albumId,
                        durationMs = cursor.getLong(durationCol).coerceAtLeast(0L),
                        artworkUri = artworkUri,
                        mimeType = cursor.getString(mimeCol),
                        bitrateKbps = if (bitrateBps > 0) bitrateBps / 1000 else null,
                        sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
                        dateAddedSec = cursor.getLong(dateCol),
                        folderName = folder,
                        source = TrackSource.ON_DEVICE,
                    )
                }
            }
        } catch (se: SecurityException) {
            Timber.w(se, "Audio storage permission not granted yet")
            val msg = "Audio storage permission not granted — allow access to scan device music"
            lastScanError = msg
            return@withContext MediaStoreScanResult.PermissionDenied(msg)
        } catch (t: Throwable) {
            Timber.e(t, "Error scanning MediaStore audio files")
            val msg = t.localizedMessage ?: "Failed to scan MediaStore audio library"
            lastScanError = msg
            return@withContext MediaStoreScanResult.Error(msg, t)
        }

        lastScanError = null
        MediaStoreScanResult.Success(sortTracksStably(tracks, sortOrder))
    }

    /**
     * Zero-permission import of audio tracks picked via Storage Access Framework (ACTION_OPEN_DOCUMENT).
     * Persists read URI permission when supported and extracts embedded ID3/Vorbis/FLAC metadata & artwork.
     */
    suspend fun importFromUris(uris: List<Uri>): List<AudioTrack> = withContext(Dispatchers.IO) {
        uris.mapNotNull { uri ->
            try {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                } catch (_: SecurityException) {
                    // Single-session URI grant (e.g. from Intent.ACTION_VIEW) still readable in-process.
                }

                val displayName = queryDisplayName(uri)
                val sizeBytes = queryFileSize(uri)
                val mimeType = context.contentResolver.getType(uri)

                val retriever = MediaMetadataRetriever()
                var title: String? = null
                var artist: String? = null
                var album: String? = null
                var durationMs = 0L
                var bitrateKbps: Int? = null
                var cachedArtUri: String? = null

                try {
                    retriever.setDataSource(context, uri)
                    title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                    bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                        ?.toIntOrNull()?.let { if (it > 0) it / 1000 else null }

                    val artBytes = retriever.embeddedPicture
                    if (artBytes != null && artBytes.isNotEmpty()) {
                        cachedArtUri = cacheEmbeddedArtwork(uri.toString(), artBytes)
                    }
                } finally {
                    retriever.release()
                }

                val fallbackTitle = displayName
                    ?.substringBeforeLast('.')
                    ?.takeIf { it.isNotBlank() }
                    ?: "Imported Audio"

                AudioTrack(
                    mediaId = "saf_${sha256Short(uri.toString())}",
                    uri = uri.toString(),
                    title = title?.trim()?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                    artist = artist?.trim()?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                    album = album?.trim()?.takeIf { it.isNotBlank() } ?: "Imported Audio",
                    durationMs = durationMs,
                    artworkUri = cachedArtUri,
                    mimeType = mimeType,
                    bitrateKbps = bitrateKbps,
                    sizeBytes = sizeBytes,
                    dateAddedSec = System.currentTimeMillis() / 1000L,
                    folderName = "Imported",
                    source = TrackSource.IMPORTED,
                )
            } catch (t: Throwable) {
                Timber.e(t, "Failed to import audio URI: %s", uri)
                null
            }
        }
    }

    fun sortTracksStably(tracks: List<AudioTrack>, sortOrder: LocalSortOrder): List<AudioTrack> {
        return when (sortOrder) {
            LocalSortOrder.TITLE_ASC -> tracks.sortedWith(
                compareBy<AudioTrack> { it.title.lowercase() }
                    .thenBy { it.artist.lowercase() }
                    .thenBy { it.mediaId },
            )
            LocalSortOrder.ARTIST_ASC -> tracks.sortedWith(
                compareBy<AudioTrack> { it.artist.lowercase() }
                    .thenBy { it.album.lowercase() }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.mediaId },
            )
            LocalSortOrder.DATE_ADDED_DESC -> tracks.sortedWith(
                compareByDescending<AudioTrack> { it.dateAddedSec }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.mediaId },
            )
            LocalSortOrder.DURATION_DESC -> tracks.sortedWith(
                compareByDescending<AudioTrack> { it.durationMs }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.mediaId },
            )
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }

    private fun queryFileSize(uri: Uri): Long {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else 0L
            } ?: 0L
    }

    private fun cacheEmbeddedArtwork(key: String, bytes: ByteArray): String? {
        return try {
            val file = File(artworkCacheDir, "art_${sha256Short(key)}.jpg")
            FileOutputStream(file).use { it.write(bytes) }
            Uri.fromFile(file).toString()
        } catch (t: Throwable) {
            Timber.w(t, "Failed to cache embedded artwork")
            null
        }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val ALBUM_ART_BASE_URI: Uri = Uri.parse("content://media/external/audio/albumart")
    }
}
