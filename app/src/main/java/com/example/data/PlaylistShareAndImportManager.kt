package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class ImportedPlaylistData(
    val name: String,
    val tracks: List<AudioTrack>,
)

/**
 * M3U8/M3U and JSON playlist export, share, and import engine for Music Stream Pro.
 */
object PlaylistShareAndImportManager {

    private const val JSON_FORMAT_VERSION = 1

    fun exportToM3u(
        playlistName: String,
        tracks: List<AudioTrack>,
    ): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#PLAYLIST:${playlistName.replace("\n", " ").trim()}")
        tracks.forEach { track ->
            val durationSec = (track.durationMs / 1000L).coerceAtLeast(-1L)
            val safeArtist = track.artist.replace("\n", " ").trim().ifBlank { "Unknown Artist" }
            val safeTitle = track.title.replace("\n", " ").trim().ifBlank { "Untitled Track" }
            appendLine("#EXTINF:$durationSec,$safeArtist - $safeTitle")
            val exportUri = track.uri.ifBlank {
                "https://music.youtube.com/watch?v=${track.mediaId}"
            }
            appendLine(exportUri)
        }
    }

    fun exportToJson(
        playlistName: String,
        tracks: List<AudioTrack>,
    ): String {
        val root = JSONObject().apply {
            put("formatVersion", JSON_FORMAT_VERSION)
            put("exportedBy", "Music Stream Pro")
            put("name", playlistName)
            put("exportedAtMs", System.currentTimeMillis())
            val arr = JSONArray()
            tracks.forEach { track ->
                arr.put(
                    JSONObject().apply {
                        put("mediaId", track.mediaId)
                        put("title", track.title)
                        put("artist", track.artist)
                        put("album", track.album)
                        put("durationMs", track.durationMs)
                        put("uri", track.uri)
                        if (!track.artworkUri.isNullOrBlank()) {
                            put("artworkUri", track.artworkUri)
                        }
                    },
                )
            }
            put("tracks", arr)
        }
        return root.toString(2)
    }

    fun parseM3u(
        content: String,
        fallbackName: String = "Imported M3U Playlist",
    ): ImportedPlaylistData {
        var playlistName = fallbackName
        val tracks = mutableListOf<AudioTrack>()
        var pendingDurationMs = 0L
        var pendingArtist = "Unknown Artist"
        var pendingTitle: String? = null

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            when {
                line.startsWith("#PLAYLIST:", ignoreCase = true) -> {
                    val parsed = line.substringAfter(":").trim()
                    if (parsed.isNotBlank()) playlistName = parsed
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val payload = line.substringAfter(":")
                    val durationPart = payload.substringBefore(",").trim().toLongOrNull() ?: 0L
                    pendingDurationMs = if (durationPart > 0L) durationPart * 1000L else 0L
                    val meta = payload.substringAfter(",", "").trim()
                    if (meta.contains(" - ")) {
                        pendingArtist = meta.substringBefore(" - ").trim().ifBlank { "Unknown Artist" }
                        pendingTitle = meta.substringAfter(" - ").trim().ifBlank { null }
                    } else if (meta.isNotBlank()) {
                        pendingTitle = meta
                        pendingArtist = "Unknown Artist"
                    }
                }
                !line.startsWith("#") -> {
                    val extractedId = extractYouTubeVideoId(line)
                        ?: "m3u_${(line + (pendingTitle ?: "")).hashCode().toUInt().toString(16)}"
                    val title = pendingTitle ?: line.substringAfterLast("/").substringBefore("?").ifBlank { "Track ${tracks.size + 1}" }
                    tracks.add(
                        AudioTrack(
                            mediaId = extractedId,
                            uri = line,
                            title = title,
                            artist = pendingArtist,
                            album = playlistName,
                            durationMs = pendingDurationMs,
                            artworkUri = null,
                            source = TrackSource.PLAYLIST,
                        ),
                    )
                    pendingDurationMs = 0L
                    pendingArtist = "Unknown Artist"
                    pendingTitle = null
                }
            }
        }

        return ImportedPlaylistData(name = playlistName, tracks = tracks)
    }

    fun parseJson(
        content: String,
        fallbackName: String = "Imported JSON Playlist",
    ): ImportedPlaylistData {
        val root = JSONObject(content)
        val playlistName = root.optString("name", "").trim().ifBlank { fallbackName }
        val tracksJson = root.optJSONArray("tracks") ?: JSONArray()
        val tracks = mutableListOf<AudioTrack>()
        for (i in 0 until tracksJson.length()) {
            val item = tracksJson.optJSONObject(i) ?: continue
            val uri = item.optString("uri", "").trim()
            val title = item.optString("title", "").trim().ifBlank { "Track ${i + 1}" }
            val artist = item.optString("artist", "").trim().ifBlank { "Unknown Artist" }
            val mediaId = item.optString("mediaId", "").trim().ifBlank {
                extractYouTubeVideoId(uri) ?: "json_${(title + artist + i).hashCode().toUInt().toString(16)}"
            }
            val effectiveUri = uri.ifBlank { "https://music.youtube.com/watch?v=$mediaId" }
            tracks.add(
                AudioTrack(
                    mediaId = mediaId,
                    uri = effectiveUri,
                    title = title,
                    artist = artist,
                    album = item.optString("album", "").trim().ifBlank { playlistName },
                    durationMs = item.optLong("durationMs", 0L).coerceAtLeast(0L),
                    artworkUri = item.optString("artworkUri", "").trim().takeIf { it.isNotBlank() },
                    source = TrackSource.PLAYLIST,
                ),
            )
        }
        return ImportedPlaylistData(name = playlistName, tracks = tracks)
    }

    fun parseAuto(
        content: String,
        fallbackName: String = "Imported Playlist",
    ): ImportedPlaylistData {
        val trimmed = content.trimStart()
        return if (trimmed.startsWith("{")) {
            parseJson(trimmed, fallbackName)
        } else {
            parseM3u(trimmed, fallbackName)
        }
    }

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
    ): Result<ImportedPlaylistData> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = resolveDisplayName(context, uri)
                ?.substringBeforeLast('.')
                ?.takeIf { it.isNotBlank() }
                ?: "Imported Playlist"
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: error("Unable to open playlist file")
            parseAuto(text, fallbackName = displayName)
        }
    }

    fun sharePlaylistText(
        context: Context,
        playlistName: String,
        payload: String,
        formatLabel: String,
    ) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "$playlistName ($formatLabel) — Music Stream Pro")
            putExtra(Intent.EXTRA_TEXT, payload)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Share $playlistName ($formatLabel)"))
        }
    }

    private fun extractYouTubeVideoId(uri: String): String? {
        val regex = Regex("""(?:v=|youtu\.be/|shorts/|embed/)([A-Za-z0-9_-]{11})""")
        return regex.find(uri)?.groupValues?.getOrNull(1)
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}
