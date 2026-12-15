package com.example.data.cloud

import com.example.data.AudioTrack
import com.example.data.PlaylistFolder
import com.example.data.TrackSource
import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.PlaylistEntity
import com.example.data.db.entities.SongEntity
import com.example.playback.DspSettings
import com.example.playback.EqualizerPreset
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

/**
 * Exact Music Stream Pro Web (`firestore.rules`) schema mappers, parsers, and document ID sanitizer.
 *
 * Guarantees:
 * - Every document ID matches `^[a-zA-Z0-9_\-]+$` (1..128 chars)
 * - Every subcollection document carries `ownerId = uid`
 * - Exact field names & update key-sets match Music Stream Pro Web's `firestore.rules`
 * - All numeric extractions use safe `(value as? Number)?.toLong()` / `.toDouble()` coercion
 * - All timestamps use `FieldValue.serverTimestamp()` on write and nullable `Timestamp?` on read
 */
object CloudSyncSchema {

    const val CLOUD_BROWSE_ID_PREFIX = "cloud:"
    private val DOC_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")
    private val INVALID_DOC_ID_CHARS = Regex("[^a-zA-Z0-9_\\-]")

    /**
     * Sanitizes any arbitrary mediaId / playlistId / folderId / query into a Firestore-safe
     * document ID matching `^[a-zA-Z0-9_\-]+$` with length in `1..128`.
     */
    fun sanitizeDocId(raw: String, fallbackPrefix: String = "doc"): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return "${fallbackPrefix}_${shortHash(fallbackPrefix)}"
        }
        val replaced = trimmed.replace(INVALID_DOC_ID_CHARS, "_")
            .replace(Regex("_+"), "_")
            .trim('_')
        val candidate = if (replaced.isEmpty()) {
            "${fallbackPrefix}_${shortHash(trimmed)}"
        } else if (replaced != trimmed && replaced.length <= 112) {
            // Preserve uniqueness when special characters were collapsed (e.g. content:// URIs)
            "${replaced}_${shortHash(trimmed).take(8)}"
        } else {
            replaced
        }
        return if (candidate.length <= 128) {
            candidate
        } else {
            "${candidate.take(115)}_${shortHash(trimmed).take(12)}"
        }
    }

    fun isValidDocId(docId: String): Boolean = DOC_ID_REGEX.matches(docId)

    fun searchDocId(query: String): String {
        val normalized = query.trim().lowercase(Locale.ROOT)
        return sanitizeDocId("sq_${shortHash(normalized)}", fallbackPrefix = "sq")
    }

    fun historyDocId(playedAtMs: Long, mediaId: String): String {
        val safeTrack = sanitizeDocId(mediaId, "trk").take(40)
        return sanitizeDocId("hist_${playedAtMs}_$safeTrack", fallbackPrefix = "hist")
    }

    fun playlistCloudId(playlist: PlaylistEntity): String {
        val existing = playlist.browseId
        if (!existing.isNullOrBlank() && existing.startsWith(CLOUD_BROWSE_ID_PREFIX)) {
            val raw = existing.removePrefix(CLOUD_BROWSE_ID_PREFIX)
            if (isValidDocId(raw)) return raw
        }
        if (!existing.isNullOrBlank()) {
            return sanitizeDocId(existing, fallbackPrefix = "pl")
        }
        return sanitizeDocId("pl_${playlist.playlistId}_${shortHash("${playlist.playlistId}:${playlist.createdAtMs}")}", "pl")
    }

    fun formatMonthKey(timestampMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM", Locale.US)
        fmt.timeZone = TimeZone.getDefault()
        return fmt.format(Date(timestampMs))
    }

    fun formatDayKey(timestampMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = TimeZone.getDefault()
        return fmt.format(Date(timestampMs))
    }

    fun mapEqPresetToWeb(preset: EqualizerPreset): String = when (preset) {
        EqualizerPreset.FLAT -> "flat"
        EqualizerPreset.BASS_BOOST -> "bass_boost"
        EqualizerPreset.POP -> "pop"
        EqualizerPreset.ROCK -> "rock"
        EqualizerPreset.JAZZ -> "jazz"
        EqualizerPreset.ELECTRONIC -> "electronic"
        EqualizerPreset.VOCAL -> "vocal"
        EqualizerPreset.CUSTOM -> "custom"
    }

    fun mapEqPresetFromWeb(raw: String?): EqualizerPreset {
        val normalized = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when (normalized) {
            "bass_boost", "bass boost", "bassboost" -> EqualizerPreset.BASS_BOOST
            "pop" -> EqualizerPreset.POP
            "rock" -> EqualizerPreset.ROCK
            "jazz" -> EqualizerPreset.JAZZ
            "electronic", "edm", "dance" -> EqualizerPreset.ELECTRONIC
            "vocal", "vocals" -> EqualizerPreset.VOCAL
            "custom" -> EqualizerPreset.CUSTOM
            else -> EqualizerPreset.FLAT
        }
    }

    fun extractYouTubeId(track: AudioTrack): String {
        val id = track.mediaId.trim()
        if (id.startsWith("ytm:", ignoreCase = true)) return id.substring(4).trim()
        if (id.startsWith("yt:", ignoreCase = true)) return id.substring(3).trim()
        if (track.uri.startsWith("ytiframe://", ignoreCase = true)) {
            return track.uri.removePrefix("ytiframe://").trim()
        }
        if (Regex("^[a-zA-Z0-9_\\-]{11}$").matches(id)) return id
        return ""
    }

    fun buildCompactTrackMap(
        track: AudioTrack,
        accentColor: String = "#1DB954",
    ): Map<String, Any> {
        val ytId = extractYouTubeId(track)
        val safeArtwork = track.artworkUri
            ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .orEmpty()
        val safeStream = track.uri
            .takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .orEmpty()
        val durationSec = (track.durationMs / 1000L).coerceAtLeast(0L)
        return mapOf(
            "id" to sanitizeDocId(track.mediaId, "trk"),
            "title" to track.title.take(200),
            "artist" to track.artist.take(200),
            "album" to track.album.take(200),
            "genre" to (track.folderName ?: "").take(80),
            "durationSec" to durationSec,
            "artworkUrl" to safeArtwork.take(500),
            "youtubeId" to ytId.take(64),
            "audiusId" to "",
            "streamUrl" to safeStream.take(600),
            "accentColor" to accentColor.take(32),
        )
    }

    fun parseCompactTrackMap(raw: Map<String, Any?>): AudioTrack? {
        val youtubeId = (raw["youtubeId"] as? String)?.trim().orEmpty()
        val rawId = (raw["id"] as? String)?.trim().orEmpty()
        val rawTrackId = (raw["trackId"] as? String)?.trim().orEmpty()
        val resolvedId = when {
            youtubeId.isNotEmpty() -> youtubeId
            rawTrackId.isNotEmpty() -> rawTrackId
            rawId.isNotEmpty() -> rawId
            else -> return null
        }
        val title = (raw["title"] as? String)?.trim().orEmpty().ifBlank { "Untitled Track" }
        val artist = (raw["artist"] as? String)?.trim().orEmpty().ifBlank { "Unknown Artist" }
        val album = (raw["album"] as? String)?.trim().orEmpty().ifBlank { "Single" }
        val genre = (raw["genre"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val durationSec = (raw["durationSec"] as? Number)?.toLong() ?: 0L
        val artworkUrl = (raw["artworkUrl"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val streamUrl = (raw["streamUrl"] as? String)?.trim().orEmpty()
        val uri = when {
            streamUrl.startsWith("http://", true) || streamUrl.startsWith("https://", true) -> streamUrl
            youtubeId.isNotEmpty() -> "ytiframe://$youtubeId"
            else -> "ytiframe://$resolvedId"
        }
        return AudioTrack(
            mediaId = resolvedId,
            uri = uri,
            title = title,
            artist = artist,
            album = album,
            durationMs = (durationSec * 1000L).coerceAtLeast(0L),
            artworkUri = artworkUrl,
            folderName = genre,
            source = TrackSource.PLAYLIST,
        )
    }

    fun buildUserProfilePayload(
        uid: String,
        displayName: String,
        email: String,
        photoURL: String,
        followedArtists: List<String>,
        hiddenTrackIds: List<String>,
        tasteExcludedTrackIds: List<String>,
        tasteExcludedPlaylistIds: List<String>,
        dspSettings: DspSettings,
        autoplay: Boolean,
        smartShuffle: Boolean,
        romanizeLyrics: Boolean,
        preferAudiusEngine: Boolean = false,
        volume: Double = 1.0,
        includeCreatedAt: Boolean,
    ): Map<String, Any> {
        val gains = dspSettings.normalizedEqBands.map { it.toDouble() }
        val settingsMap: Map<String, Any> = mapOf(
            "playbackSpeed" to dspSettings.playbackSpeed.toDouble().coerceIn(0.5, 3.0),
            "autoplay" to autoplay,
            "smartShuffle" to smartShuffle,
            "crossfadeSec" to dspSettings.crossfadeSeconds.toDouble().coerceIn(0.0, 12.0),
            "romanizeLyrics" to romanizeLyrics,
            "eqPreset" to mapEqPresetToWeb(dspSettings.equalizerPreset),
            "equalizerGains" to gains,
            "preferAudiusEngine" to preferAudiusEngine,
            "volume" to volume.coerceIn(0.0, 1.0),
        )
        val payload = linkedMapOf<String, Any>(
            "uid" to uid,
            "displayName" to displayName.take(120),
            "email" to email.take(200),
            "photoURL" to photoURL.take(500),
            "followedArtists" to followedArtists.map { it.take(200) }.distinct().take(100),
            "hiddenTrackIds" to hiddenTrackIds.map { it.take(200) }.distinct().take(200),
            "tasteExcludedTrackIds" to tasteExcludedTrackIds.map { it.take(200) }.distinct().take(200),
            "tasteExcludedPlaylistIds" to tasteExcludedPlaylistIds.map { it.take(200) }.distinct().take(100),
            "settings" to settingsMap,
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (includeCreatedAt) {
            payload["createdAt"] = FieldValue.serverTimestamp()
        }
        return payload
    }

    fun buildPlaylistPayload(
        cloudPlaylistId: String,
        uid: String,
        name: String,
        description: String?,
        coverUrl: String?,
        folderId: String?,
        excludeFromTaste: Boolean,
        tracks: List<AudioTrack>,
        hiddenTrackIds: Set<String>,
        includeCreatedAt: Boolean,
    ): Map<String, Any> {
        val safeCoverUrl = coverUrl
            ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .orEmpty()
        val safeFolderId = folderId?.takeIf { it.isNotBlank() }?.let { sanitizeDocId(it, "fld") }.orEmpty()
        val payload = linkedMapOf<String, Any>(
            "id" to sanitizeDocId(cloudPlaylistId, "pl"),
            "ownerId" to uid,
            "name" to name.trim().take(120).ifBlank { "Untitled Playlist" },
            "description" to (description?.trim().orEmpty()).take(500),
            "coverUrl" to safeCoverUrl.take(500),
            "coverGradient" to "linear-gradient(135deg, #1DB954 0%, #191414 100%)",
            "folderId" to safeFolderId,
            "excludeFromTaste" to excludeFromTaste,
            "tracks" to tracks.take(200).map { buildCompactTrackMap(it) },
            "hiddenTrackIds" to hiddenTrackIds.map { sanitizeDocId(it, "trk") }.distinct().take(200),
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (includeCreatedAt) {
            payload["createdAt"] = FieldValue.serverTimestamp()
        }
        return payload
    }

    fun buildFolderPayload(
        folder: PlaylistFolder,
        uid: String,
        includeCreatedAt: Boolean,
    ): Map<String, Any> {
        val safeId = sanitizeDocId(folder.id, "fld")
        val payload = linkedMapOf<String, Any>(
            "id" to safeId,
            "ownerId" to uid,
            "name" to folder.name.trim().take(80).ifBlank { "Folder" },
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (includeCreatedAt) {
            payload["createdAt"] = FieldValue.serverTimestamp()
        }
        return payload
    }

    /**
     * `users/{uid}/likedSongs/{trackId}` payload — create / delete ONLY (never update!).
     */
    fun buildLikedSongPayload(
        track: AudioTrack,
        uid: String,
        accentColor: String = "#1DB954",
    ): Pair<String, Map<String, Any>> {
        val trackDocId = sanitizeDocId(track.mediaId, "trk")
        val ytId = extractYouTubeId(track)
        val safeArtwork = track.artworkUri
            ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .orEmpty()
        val safeStream = track.uri
            .takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .orEmpty()
        val durationSec = (track.durationMs / 1000L).coerceIn(0L, 86400L)
        val payload: Map<String, Any> = mapOf(
            "trackId" to trackDocId,
            "ownerId" to uid,
            "title" to track.title.trim().ifBlank { "Untitled Track" }.take(200),
            "artist" to track.artist.trim().ifBlank { "Unknown Artist" }.take(200),
            "album" to track.album.take(200),
            "genre" to (track.folderName ?: "").take(80),
            "durationSec" to durationSec,
            "artworkUrl" to safeArtwork.take(500),
            "youtubeId" to ytId.take(64),
            "audiusId" to "",
            "streamUrl" to safeStream.take(600),
            "accentColor" to accentColor.take(32),
            "likedAt" to FieldValue.serverTimestamp(),
        )
        return trackDocId to payload
    }

    fun buildHistoryPayload(
        track: AudioTrack,
        uid: String,
        listenedDurationMs: Long,
        playedAtMs: Long,
        accentColor: String = "#1DB954",
    ): Pair<String, Map<String, Any>> {
        val entryId = historyDocId(playedAtMs, track.mediaId)
        val ytId = extractYouTubeId(track)
        val safeArtwork = track.artworkUri
            ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .orEmpty()
        val safeStream = track.uri
            .takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .orEmpty()
        val durationSec = (track.durationMs / 1000L).coerceIn(0L, 86400L)
        val listenedSec = (listenedDurationMs / 1000.0).roundToLong().coerceIn(0L, 86400L)
        val payload: Map<String, Any> = mapOf(
            "entryId" to entryId,
            "ownerId" to uid,
            "trackId" to sanitizeDocId(track.mediaId, "trk"),
            "title" to track.title.trim().ifBlank { "Untitled Track" }.take(200),
            "artist" to track.artist.trim().ifBlank { "Unknown Artist" }.take(200),
            "album" to track.album.take(200),
            "genre" to (track.folderName ?: "").take(80),
            "durationSec" to durationSec,
            "listenedSec" to listenedSec,
            "artworkUrl" to safeArtwork.take(500),
            "youtubeId" to ytId.take(64),
            "audiusId" to "",
            "streamUrl" to safeStream.take(600),
            "accentColor" to accentColor.take(32),
            "monthKey" to formatMonthKey(playedAtMs),
            "playedAt" to FieldValue.serverTimestamp(),
        )
        return entryId to payload
    }

    fun buildSearchHistoryPayload(
        query: String,
        category: String,
        uid: String,
    ): Pair<String, Map<String, Any>> {
        val cleanQuery = query.trim().take(160)
        val searchId = searchDocId(cleanQuery)
        val cleanCategory = category.trim().lowercase(Locale.ROOT).ifBlank { "all" }
        val payload: Map<String, Any> = mapOf(
            "searchId" to searchId,
            "ownerId" to uid,
            "query" to cleanQuery,
            "category" to cleanCategory,
            "searchedAt" to FieldValue.serverTimestamp(),
        )
        return searchId to payload
    }

    fun parseRemoteUserSettings(
        rawSettings: Map<String, Any?>,
        current: DspSettings,
    ): RemoteParsedSettings {
        val speed = (rawSettings["playbackSpeed"] as? Number)?.toFloat()?.coerceIn(0.5f, 3.0f)
            ?: current.playbackSpeed
        val crossfadeSec = (rawSettings["crossfadeSec"] as? Number)?.toFloat()?.coerceIn(0f, 12f)
            ?: current.crossfadeSeconds
        val preset = mapEqPresetFromWeb(rawSettings["eqPreset"] as? String)
        val rawGains = (rawSettings["equalizerGains"] as? List<*>)
            ?.mapNotNull { (it as? Number)?.toFloat() }
            ?.takeIf { it.size == 5 }
            ?.let(EqualizerPreset::normalizeBands)
            ?: current.normalizedEqBands
        val autoplay = (rawSettings["autoplay"] as? Boolean) ?: true
        val smartShuffle = (rawSettings["smartShuffle"] as? Boolean) ?: false
        val romanizeLyrics = (rawSettings["romanizeLyrics"] as? Boolean) ?: false
        val updatedDsp = current.copy(
            playbackSpeed = speed,
            crossfadeSeconds = crossfadeSec,
            equalizerPreset = preset,
            eqBandLevelsDb = rawGains,
            equalizerEnabled = current.equalizerEnabled || preset != EqualizerPreset.FLAT || rawGains.any { it != 0f },
        )
        return RemoteParsedSettings(
            dspSettings = updatedDsp,
            autoplay = autoplay,
            smartShuffle = smartShuffle,
            romanizeLyrics = romanizeLyrics,
        )
    }

    fun parseRemoteHistoryEvent(raw: Map<String, Any?>): Pair<ListeningEventEntity, SongEntity?>? {
        val track = parseCompactTrackMap(raw) ?: return null
        val playedAtMs = (raw["playedAt"] as? Timestamp)?.toDate()?.time
            ?: System.currentTimeMillis()
        val listenedSec = (raw["listenedSec"] as? Number)?.toLong()
            ?: (raw["durationSec"] as? Number)?.toLong()
            ?: 30L
        val event = ListeningEventEntity(
            mediaId = track.mediaId,
            title = track.title,
            artistName = track.artist,
            playedAtMs = playedAtMs,
            dayKey = formatDayKey(playedAtMs),
            listenedDurationMs = (listenedSec * 1000L).coerceAtLeast(1_000L),
            completed = true,
        )
        return event to SongEntity.fromAudioTrack(track)
    }

    private fun shortHash(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }
}

data class RemoteParsedSettings(
    val dspSettings: DspSettings,
    val autoplay: Boolean,
    val smartShuffle: Boolean,
    val romanizeLyrics: Boolean,
)
