package com.cubicmusic.extensions

/**
 * Shared domain contracts for Cubic Music extensions:
 * - Synced / word-by-word karaoke lyrics & SimpMusic fallback
 * - Spotify / Cubic Canvas looping visual backgrounds
 * - Multilingual CSV importer formats
 * - Discord Rich Presence payloads
 * Full network providers and parsers are implemented in Phase 5.
 */
enum class LyricsProviderId {
    LRCLIB,
    SIMPMUSIC,
    YOUTUBE_MUSIC,
    YOUTUBE_TIMEDTEXT,
    LYRICS_OVH,
    LOCAL_EMBEDDED,
}

data class WordTiming(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val romanizedText: String? = null,
)

data class LyricsLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val translatedText: String? = null,
    val romanizedText: String? = null,
    val words: List<WordTiming> = emptyList(),
)

data class LyricsResult(
    val mediaId: String,
    val provider: LyricsProviderId,
    val isSynced: Boolean,
    val hasWordTiming: Boolean,
    val lines: List<LyricsLine>,
    val isSyntheticSync: Boolean = false,
    val matchedDurationMs: Long = 0L,
)

data class CanvasAsset(
    val mediaId: String,
    val videoUrl: String,
    val source: String,
)

enum class CsvFormatType {
    CUBIC_NATIVE,
    CUBIC_EXTENDED,
    SPOTIFY_EXPORT,
    EXPORTIFY,
}

data class CsvImportRow(
    val playlistBrowseId: String?,
    val playlistName: String,
    val mediaId: String?,
    val title: String,
    val artists: String,
    val album: String?,
    val durationMs: Long?,
    val thumbnailUrl: String?,
    val detectedFormat: CsvFormatType,
)

data class DiscordActivityPayload(
    val title: String,
    val artist: String,
    val album: String?,
    val startedAtEpochMs: Long,
    val endsAtEpochMs: Long?,
    val isPaused: Boolean,
)
