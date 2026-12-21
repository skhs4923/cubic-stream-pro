package com.example.playback

import android.content.Context
import com.example.data.AudioTrack
import com.example.data.TrackSource
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

data class SavedPlaybackSnapshot(
    val track: AudioTrack,
    val queue: List<AudioTrack>,
    val currentIndex: Int,
    val positionMs: Long,
    val durationMs: Long,
    val shuffleEnabled: Boolean,
    val repeatMode: RepeatModeState,
    val wasYouTubeIframe: Boolean,
    val savedAtMs: Long,
)

/**
 * Lightweight SharedPreferences store that persists the last-played track, windowed queue,
 * and playback position so the app restores the last song paused in place after being
 * backgrounded, swiped away, or closed.
 */
object LastPlaybackStateStore {

    private const val PREFS_NAME = "cubic_last_playback_state"
    private const val KEY_SNAPSHOT_JSON = "snapshot_v1"
    private const val MAX_QUEUE_SIZE = 80

    fun save(
        context: Context,
        track: AudioTrack,
        queue: List<AudioTrack>,
        currentIndex: Int,
        positionMs: Long,
        durationMs: Long,
        shuffleEnabled: Boolean,
        repeatMode: RepeatModeState,
        wasYouTubeIframe: Boolean,
    ) {
        runCatching {
            val fullQueue = if (queue.isNotEmpty()) queue else listOf(track)
            val clampedIdx = currentIndex.coerceIn(0, fullQueue.lastIndex)
            val (windowQueue, windowIdx) = if (fullQueue.size > MAX_QUEUE_SIZE) {
                val start = (clampedIdx - 20).coerceIn(0, fullQueue.size - MAX_QUEUE_SIZE)
                fullQueue.subList(start, start + MAX_QUEUE_SIZE) to (clampedIdx - start)
            } else {
                fullQueue to clampedIdx
            }

            val queueArray = JSONArray()
            windowQueue.forEach { item ->
                queueArray.put(trackToJson(item))
            }

            val root = JSONObject().apply {
                put("track", trackToJson(track))
                put("queue", queueArray)
                put("currentIndex", windowIdx)
                put("positionMs", positionMs.coerceAtLeast(0L))
                put("durationMs", durationMs.coerceAtLeast(0L))
                put("shuffleEnabled", shuffleEnabled)
                put("repeatMode", repeatMode.name)
                put("wasYouTubeIframe", wasYouTubeIframe)
                put("savedAtMs", System.currentTimeMillis())
            }

            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SNAPSHOT_JSON, root.toString())
                .apply()
        }.onFailure { err ->
            Timber.w(err, "Failed to save last playback snapshot")
        }
    }

    fun load(context: Context): SavedPlaybackSnapshot? {
        return runCatching {
            val raw = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_SNAPSHOT_JSON, null)
                ?.takeIf { it.isNotBlank() }
                ?: return null

            val root = JSONObject(raw)
            val trackJson = root.optJSONObject("track") ?: return null
            val track = trackFromJson(trackJson) ?: return null

            val queueArray = root.optJSONArray("queue")
            val parsedQueue = buildList {
                if (queueArray != null) {
                    for (i in 0 until queueArray.length()) {
                        val obj = queueArray.optJSONObject(i) ?: continue
                        trackFromJson(obj)?.let(::add)
                    }
                }
            }.ifEmpty { listOf(track) }

            val idx = root.optInt("currentIndex", 0).coerceIn(0, parsedQueue.lastIndex)
            val posMs = root.optLong("positionMs", 0L).coerceAtLeast(0L)
            val durMs = root.optLong("durationMs", track.durationMs).coerceAtLeast(0L)
            val shuffle = root.optBoolean("shuffleEnabled", false)
            val repeatName = root.optString("repeatMode", RepeatModeState.OFF.name)
            val repeat = RepeatModeState.entries.firstOrNull { it.name == repeatName } ?: RepeatModeState.OFF
            val wasYt = root.optBoolean("wasYouTubeIframe", false)
            val savedAt = root.optLong("savedAtMs", 0L)

            SavedPlaybackSnapshot(
                track = track,
                queue = parsedQueue,
                currentIndex = idx,
                positionMs = posMs,
                durationMs = if (durMs > 0L) durMs else track.durationMs,
                shuffleEnabled = shuffle,
                repeatMode = repeat,
                wasYouTubeIframe = wasYt,
                savedAtMs = savedAt,
            )
        }.onFailure { err ->
            Timber.w(err, "Failed to restore last playback snapshot")
        }.getOrNull()
    }

    fun clear(context: Context) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_SNAPSHOT_JSON)
                .apply()
        }
    }

    private fun trackToJson(track: AudioTrack): JSONObject = JSONObject().apply {
        put("mediaId", track.mediaId)
        put("uri", track.uri)
        put("title", track.title)
        put("artist", track.artist)
        put("album", track.album)
        put("albumId", track.albumId)
        put("durationMs", track.durationMs)
        if (!track.artworkUri.isNullOrBlank()) put("artworkUri", track.artworkUri)
        if (!track.mimeType.isNullOrBlank()) put("mimeType", track.mimeType)
        track.bitrateKbps?.let { put("bitrateKbps", it) }
        put("sizeBytes", track.sizeBytes)
        put("dateAddedSec", track.dateAddedSec)
        if (!track.folderName.isNullOrBlank()) put("folderName", track.folderName)
        put("source", track.source.name)
        if (!track.streamUserAgent.isNullOrBlank()) put("streamUserAgent", track.streamUserAgent)
        if (!track.resolvedClientName.isNullOrBlank()) put("resolvedClientName", track.resolvedClientName)
    }

    private fun trackFromJson(obj: JSONObject): AudioTrack? {
        val mediaId = obj.optString("mediaId", "").trim()
        val title = obj.optString("title", "").trim()
        if (mediaId.isEmpty() || title.isEmpty()) return null
        val sourceName = obj.optString("source", TrackSource.QUICK_PICKS.name)
        val source = TrackSource.entries.firstOrNull { it.name == sourceName } ?: TrackSource.QUICK_PICKS
        return AudioTrack(
            mediaId = mediaId,
            uri = obj.optString("uri", ""),
            title = title,
            artist = obj.optString("artist", "Unknown Artist"),
            album = obj.optString("album", ""),
            albumId = obj.optLong("albumId", -1L),
            durationMs = obj.optLong("durationMs", 0L),
            artworkUri = obj.optString("artworkUri", "").takeIf { it.isNotBlank() },
            mimeType = obj.optString("mimeType", "").takeIf { it.isNotBlank() },
            bitrateKbps = if (obj.has("bitrateKbps") && !obj.isNull("bitrateKbps")) obj.optInt("bitrateKbps") else null,
            sizeBytes = obj.optLong("sizeBytes", 0L),
            dateAddedSec = obj.optLong("dateAddedSec", 0L),
            folderName = obj.optString("folderName", "").takeIf { it.isNotBlank() },
            source = source,
            streamUserAgent = obj.optString("streamUserAgent", "").takeIf { it.isNotBlank() },
            resolvedClientName = obj.optString("resolvedClientName", "").takeIf { it.isNotBlank() },
        )
    }
}
