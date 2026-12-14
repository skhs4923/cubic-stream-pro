package com.example.data

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

enum class TrackSource(val label: String) {
    ON_DEVICE("On Device"),
    IMPORTED("Imported File"),
    SEARCH("Search"),
    PLAYLIST("Playlist"),
    ALBUM("Album"),
    QUICK_PICKS("Quick Picks"),
}

data class AudioTrack(
    val mediaId: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long = -1L,
    val durationMs: Long = 0L,
    val artworkUri: String? = null,
    val mimeType: String? = null,
    val bitrateKbps: Int? = null,
    val sizeBytes: Long = 0L,
    val dateAddedSec: Long = 0L,
    val folderName: String? = null,
    val source: TrackSource = TrackSource.ON_DEVICE,
    val streamUserAgent: String? = null,
    val resolvedClientName: String? = null,
) {
    val isLocal: Boolean
        get() = source == TrackSource.ON_DEVICE || source == TrackSource.IMPORTED

    fun toMediaItem(): MediaItem {
        val extras = Bundle().apply {
            putString(EXTRA_SOURCE, source.name)
            putLong(EXTRA_DURATION_MS, durationMs)
            putLong(EXTRA_ALBUM_ID, albumId)
            putString(EXTRA_MIME_TYPE, mimeType)
            bitrateKbps?.let { putInt(EXTRA_BITRATE_KBPS, it) }
            putString(EXTRA_URI, uri)
            putString(EXTRA_ARTWORK_URI, artworkUri)
            putString(EXTRA_STREAM_USER_AGENT, streamUserAgent)
            putString(EXTRA_RESOLVED_CLIENT, resolvedClientName)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artworkUri?.let(Uri::parse))
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setExtras(extras)
            .build()

        val isRemoteHttp = uri.startsWith("http://") || uri.startsWith("https://")
        val builder = MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(Uri.parse(uri))
            .setMimeType(mimeType)
            .setMediaMetadata(metadata)
        if (isRemoteHttp && mediaId.isNotBlank()) {
            builder.setCustomCacheKey(mediaId)
        }
        return builder.build()
    }

    companion object {
        private const val EXTRA_SOURCE = "cubic_source"
        private const val EXTRA_DURATION_MS = "cubic_duration_ms"
        private const val EXTRA_ALBUM_ID = "cubic_album_id"
        private const val EXTRA_MIME_TYPE = "cubic_mime_type"
        private const val EXTRA_BITRATE_KBPS = "cubic_bitrate_kbps"
        private const val EXTRA_URI = "cubic_uri"
        private const val EXTRA_ARTWORK_URI = "cubic_artwork_uri"
        private const val EXTRA_STREAM_USER_AGENT = "cubic_stream_user_agent"
        private const val EXTRA_RESOLVED_CLIENT = "cubic_resolved_client"

        fun fromMediaItem(item: MediaItem): AudioTrack {
            val meta = item.mediaMetadata
            val extras = meta.extras
            val sourceName = extras?.getString(EXTRA_SOURCE)
            val resolvedSource = TrackSource.entries.firstOrNull { it.name == sourceName }
                ?: TrackSource.ON_DEVICE
            val uriString = item.localConfiguration?.uri?.toString()
                ?: extras?.getString(EXTRA_URI)
                ?: ""
            val artworkString = meta.artworkUri?.toString()
                ?: extras?.getString(EXTRA_ARTWORK_URI)
            val bitrate = if (extras?.containsKey(EXTRA_BITRATE_KBPS) == true) {
                extras.getInt(EXTRA_BITRATE_KBPS)
            } else {
                null
            }
            return AudioTrack(
                mediaId = item.mediaId.ifBlank { uriString },
                uri = uriString,
                title = meta.title?.toString()?.takeIf { it.isNotBlank() } ?: "Unknown Track",
                artist = meta.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                album = meta.albumTitle?.toString()?.takeIf { it.isNotBlank() } ?: "Unknown Album",
                albumId = extras?.getLong(EXTRA_ALBUM_ID, -1L) ?: -1L,
                durationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
                artworkUri = artworkString,
                mimeType = extras?.getString(EXTRA_MIME_TYPE),
                bitrateKbps = bitrate,
                source = resolvedSource,
                streamUserAgent = extras?.getString(EXTRA_STREAM_USER_AGENT),
                resolvedClientName = extras?.getString(EXTRA_RESOLVED_CLIENT),
            )
        }
    }
}
