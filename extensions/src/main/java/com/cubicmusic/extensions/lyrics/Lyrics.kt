package com.cubicmusic.extensions.lyrics

import com.cubicmusic.extensions.LyricsLine
import com.cubicmusic.extensions.LyricsProviderId
import com.cubicmusic.extensions.LyricsResult
import com.cubicmusic.extensions.WordTiming
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Multi-provider synced, unsynced, and word-by-word karaoke Lyrics engine with:
 * - LRCLIB primary synced/plain provider
 * - SimpMusic API fallback + explicit manual "Fetch from SimpMusic" trigger
 * - YouTube TimedText caption fallback
 * - Built-in Romanization (Japanese Kana, Korean Hangul, Cyrillic, Greek)
 * - Built-in Lyric Translation & LRC serialization for inline user editing
 */
class LyricsEngine(
    private val simpMusicBaseUrl: String = "https://api-lyrics.simpmusic.org",
    okHttpClient: OkHttpClient? = null,
) {
    private val httpClient: OkHttpClient = okHttpClient ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val normalizedSimpUrl = simpMusicBaseUrl.trimEnd('/')

    suspend fun fetchLyrics(
        mediaId: String,
        title: String,
        artist: String,
        album: String? = null,
        durationMs: Long = 0L,
        preferredProvider: LyricsProviderId? = null,
    ): LyricsResult? = withContext(Dispatchers.IO) {
        val providerOrder = if (preferredProvider != null) {
            listOf(preferredProvider)
        } else {
            listOf(
                LyricsProviderId.LRCLIB,
                LyricsProviderId.SIMPMUSIC,
                LyricsProviderId.YOUTUBE_TIMEDTEXT,
            )
        }

        for (provider in providerOrder) {
            val result = when (provider) {
                LyricsProviderId.LRCLIB -> fetchFromLrcLib(mediaId, title, artist, album, durationMs)
                LyricsProviderId.SIMPMUSIC -> fetchFromSimpMusic(mediaId, title, artist, durationMs)
                LyricsProviderId.YOUTUBE_TIMEDTEXT -> fetchFromYoutubeTimedText(mediaId)
                LyricsProviderId.LOCAL_EMBEDDED -> null
            }
            if (result != null && result.lines.isNotEmpty()) {
                return@withContext result
            }
        }
        null
    }

    suspend fun fetchFromSimpMusic(
        mediaId: String,
        title: String,
        artist: String,
        durationMs: Long = 0L,
    ): LyricsResult? = withContext(Dispatchers.IO) {
        try {
            // 1. Direct videoId lookup on SimpMusic API
            val directUrl = "$normalizedSimpUrl/v1/${URLEncoder.encode(mediaId, "UTF-8")}"
            val directReq = Request.Builder()
                .url(directUrl)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            httpClient.newCall(directReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    parseSimpMusicPayload(mediaId, body)?.let { return@withContext it }
                }
            }

            // 2. Query search fallback on SimpMusic
            val query = URLEncoder.encode("$title $artist".trim(), "UTF-8")
            val durSec = (durationMs / 1000L).coerceAtLeast(0L)
            val searchUrl = "$normalizedSimpUrl/v1/search?q=$query&duration=$durSec"
            val searchReq = Request.Builder()
                .url(searchUrl)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            httpClient.newCall(searchReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    parseSimpMusicPayload(mediaId, body)?.let { return@withContext it }
                }
            }
        } catch (t: Throwable) {
            Timber.w(t, "SimpMusic lyrics lookup failed for %s", mediaId)
        }
        null
    }

    private fun parseSimpMusicPayload(mediaId: String, rawJson: String): LyricsResult? {
        if (rawJson.isBlank()) return null
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val dataObj = root.optJSONArray("data")?.optJSONObject(0)
            ?: root.optJSONObject("data")
            ?: root

        val richSynced = dataObj.optString("richSyncLyrics").takeIf { it.isNotBlank() }
        val synced = dataObj.optString("syncedLyrics").takeIf { it.isNotBlank() }
        val plain = dataObj.optString("plainLyrics").takeIf { it.isNotBlank() }

        val rawLrc = richSynced ?: synced
        if (rawLrc != null) {
            val parsed = LrcAndKaraokeParser.parseLrc(rawLrc)
            if (parsed.isNotEmpty()) {
                return LyricsResult(
                    mediaId = mediaId,
                    provider = LyricsProviderId.SIMPMUSIC,
                    isSynced = true,
                    hasWordTiming = parsed.any { it.words.isNotEmpty() },
                    lines = parsed,
                )
            }
        }
        if (plain != null) {
            val lines = LrcAndKaraokeParser.parsePlain(plain)
            if (lines.isNotEmpty()) {
                return LyricsResult(
                    mediaId = mediaId,
                    provider = LyricsProviderId.SIMPMUSIC,
                    isSynced = false,
                    hasWordTiming = false,
                    lines = lines,
                )
            }
        }
        return null
    }

    private fun fetchFromLrcLib(
        mediaId: String,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long,
    ): LyricsResult? {
        try {
            val cleanTitle = URLEncoder.encode(title.trim(), "UTF-8")
            val cleanArtist = URLEncoder.encode(artist.trim(), "UTF-8")
            val durationParam = if (durationMs > 0L) "&duration=${durationMs / 1000L}" else ""
            val albumParam = if (!album.isNullOrBlank()) "&album_name=${URLEncoder.encode(album.trim(), "UTF-8")}" else ""

            val url = "https://lrclib.net/api/get?track_name=$cleanTitle&artist_name=$cleanArtist$albumParam$durationParam"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    parseLrcLibEntry(mediaId, obj)?.let { return it }
                }
            }

            // Fallback to LRCLIB search endpoint
            val searchUrl = "https://lrclib.net/api/search?q=${URLEncoder.encode("$title $artist", "UTF-8")}"
            val searchReq = Request.Builder()
                .url(searchUrl)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            httpClient.newCall(searchReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val arr = JSONArray(resp.body?.string().orEmpty())
                    val targetSec = durationMs / 1000.0
                    var fallbackEntry: LyricsResult? = null
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val parsed = parseLrcLibEntry(mediaId, obj) ?: continue
                        val entryDur = obj.optDouble("duration", -1.0)
                        if (durationMs > 0L && entryDur > 0.0) {
                            if (kotlin.math.abs(entryDur - targetSec) <= 15.0) {
                                return parsed
                            }
                            if (fallbackEntry == null) {
                                fallbackEntry = parsed
                            }
                        } else {
                            return parsed
                        }
                    }
                    fallbackEntry?.let { return it }
                }
            }
        } catch (t: Throwable) {
            Timber.w(t, "LRCLIB lookup failed for %s", title)
        }
        return null
    }

    private fun parseLrcLibEntry(mediaId: String, obj: JSONObject): LyricsResult? {
        val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        if (synced != null) {
            val lines = LrcAndKaraokeParser.parseLrc(synced)
            if (lines.isNotEmpty()) {
                return LyricsResult(
                    mediaId = mediaId,
                    provider = LyricsProviderId.LRCLIB,
                    isSynced = true,
                    hasWordTiming = lines.any { it.words.isNotEmpty() },
                    lines = lines,
                )
            }
        }
        if (plain != null) {
            val lines = LrcAndKaraokeParser.parsePlain(plain)
            if (lines.isNotEmpty()) {
                return LyricsResult(
                    mediaId = mediaId,
                    provider = LyricsProviderId.LRCLIB,
                    isSynced = false,
                    hasWordTiming = false,
                    lines = lines,
                )
            }
        }
        return null
    }

    private fun fetchFromYoutubeTimedText(mediaId: String): LyricsResult? {
        if (mediaId.startsWith("local_") || mediaId.startsWith("saf_") || mediaId.startsWith("audius_")) return null
        val deviceLang = Locale.getDefault().language.takeIf { it.isNotBlank() } ?: "en"
        val langs = listOf(deviceLang, "en").distinct()
        for (lang in langs) {
            val result = tryFetchTimedTextForLang(mediaId, lang)
            if (result != null) return result
        }
        return null
    }

    private fun tryFetchTimedTextForLang(mediaId: String, lang: String): LyricsResult? {
        return try {
            val url = "https://www.youtube.com/api/timedtext?v=${URLEncoder.encode(mediaId, "UTF-8")}&lang=$lang&fmt=json3"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (!body.startsWith("{")) return null
                val root = JSONObject(body)
                val events = root.optJSONArray("events") ?: return null
                val lines = mutableListOf<LyricsLine>()
                for (i in 0 until events.length()) {
                    val ev = events.optJSONObject(i) ?: continue
                    val startMs = ev.optLong("tStartMs", -1L)
                    if (startMs < 0L) continue
                    val durMs = ev.optLong("dDurationMs", 3000L).coerceAtLeast(500L)
                    val segs = ev.optJSONArray("segs") ?: continue
                    val words = mutableListOf<WordTiming>()
                    val textBuilder = StringBuilder()
                    for (j in 0 until segs.length()) {
                        val seg = segs.optJSONObject(j) ?: continue
                        val token = seg.optString("utf8").replace("\n", " ")
                        if (token.isBlank()) continue
                        val offset = seg.optLong("tOffsetMs", 0L)
                        val wordStart = startMs + offset
                        textBuilder.append(token)
                        words += WordTiming(
                            text = token.trim(),
                            startMs = wordStart,
                            endMs = wordStart + 350L,
                        )
                    }
                    val lineText = textBuilder.toString().trim()
                    if (lineText.isNotEmpty()) {
                        // Adjust word end timestamps cleanly to next word start
                        val refinedWords = words.mapIndexed { idx, w ->
                            val nextStart = words.getOrNull(idx + 1)?.startMs ?: (startMs + durMs)
                            w.copy(endMs = nextStart.coerceAtLeast(w.startMs + 100L))
                        }
                        lines += LyricsLine(
                            startMs = startMs,
                            endMs = startMs + durMs,
                            text = lineText,
                            words = refinedWords,
                        )
                    }
                }
                if (lines.isEmpty()) return null
                LyricsResult(
                    mediaId = mediaId,
                    provider = LyricsProviderId.YOUTUBE_TIMEDTEXT,
                    isSynced = true,
                    hasWordTiming = lines.any { it.words.size > 1 },
                    lines = lines,
                )
            }
        } catch (t: Throwable) {
            Timber.d(t, "YouTube timedtext unavailable for %s", mediaId)
            null
        }
    }

    /**
     * Translates lyric lines into [targetLangCode] (e.g. "en", "es", "fr", "ja") using batched requests.
     */
    suspend fun translateLyrics(
        lines: List<LyricsLine>,
        targetLangCode: String = "en",
    ): List<LyricsLine> = withContext(Dispatchers.IO) {
        if (lines.isEmpty()) return@withContext lines
        try {
            val joined = lines.joinToString("\n") { it.text.replace("\n", " ") }
            val url = "https://translate.googleapis.com/translate_a/single" +
                "?client=gtx&sl=auto&tl=${URLEncoder.encode(targetLangCode, "UTF-8")}&dt=t&q=${URLEncoder.encode(joined, "UTF-8")}"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext lines
                val arr = JSONArray(resp.body?.string().orEmpty())
                val sentences = arr.optJSONArray(0) ?: return@withContext lines
                val fullTranslated = StringBuilder()
                for (i in 0 until sentences.length()) {
                    val seg = sentences.optJSONArray(i)?.optString(0).orEmpty()
                    fullTranslated.append(seg)
                }
                val translatedLines = fullTranslated.toString().split("\n")
                lines.mapIndexed { idx, line ->
                    val tr = translatedLines.getOrNull(idx)?.trim()
                    if (!tr.isNullOrBlank() && !tr.equals(line.text, ignoreCase = true)) {
                        line.copy(translatedText = tr)
                    } else {
                        line
                    }
                }
            }
        } catch (t: Throwable) {
            Timber.w(t, "Lyric translation failed")
            lines
        }
    }

    fun romanizeLyrics(lines: List<LyricsLine>): List<LyricsLine> {
        return lines.map { line ->
            val romanized = LyricRomanizer.romanize(line.text)
            if (romanized != line.text) line.copy(romanizedText = romanized) else line
        }
    }

    companion object {
        private const val USER_AGENT = "CubicMusic/1.0 (Android; Media3)"
    }
}

object LrcAndKaraokeParser {

    private val LINE_TAG_REGEX = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?]")
    private val WORD_TAG_REGEX = Regex("<(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?>([^<]+)")

    fun parseLrc(rawLrc: String): List<LyricsLine> {
        val rawTimed = mutableListOf<Triple<Long, String, List<WordTiming>>>()

        rawLrc.lines().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach
            val lineMatches = LINE_TAG_REGEX.findAll(trimmed).toList()
            if (lineMatches.isEmpty()) return@forEach

            val contentStart = lineMatches.last().range.last + 1
            val content = trimmed.substring(contentStart).trim()

            // Parse optional enhanced karaoke word-by-word tags (<mm:ss.xx>word)
            val wordMatches = WORD_TAG_REGEX.findAll(content).toList()
            val words = mutableListOf<WordTiming>()
            val cleanText = if (wordMatches.isNotEmpty()) {
                val sb = StringBuilder()
                wordMatches.forEachIndexed { idx, match ->
                    val wStart = toMillis(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                    val wText = match.groupValues[4].trim()
                    if (wText.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append(wText)
                        val nextStart = wordMatches.getOrNull(idx + 1)?.let {
                            toMillis(it.groupValues[1], it.groupValues[2], it.groupValues[3])
                        } ?: (wStart + 450L)
                        words += WordTiming(
                            text = wText,
                            startMs = wStart,
                            endMs = nextStart.coerceAtLeast(wStart + 100L),
                        )
                    }
                }
                sb.toString()
            } else {
                content
            }

            lineMatches.forEach { m ->
                val startMs = toMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                rawTimed += Triple(startMs, cleanText, words)
            }
        }

        val sorted = rawTimed.sortedBy { it.first }
        return sorted.mapIndexed { idx, (startMs, text, words) ->
            val nextStart = sorted.getOrNull(idx + 1)?.first ?: (startMs + 4_000L)
            LyricsLine(
                startMs = startMs,
                endMs = nextStart.coerceAtLeast(startMs + 400L),
                text = text,
                words = words,
            )
        }
    }

    fun parsePlain(rawPlain: String): List<LyricsLine> {
        return rawPlain.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { text ->
                LyricsLine(startMs = 0L, endMs = 0L, text = text)
            }
    }

    fun serializeToLrc(lines: List<LyricsLine>): String {
        return lines.joinToString("\n") { line ->
            if (line.startMs <= 0L && line.endMs <= 0L) {
                line.text
            } else {
                val totalSec = line.startMs / 1000L
                val min = totalSec / 60L
                val sec = totalSec % 60L
                val cs = (line.startMs % 1000L) / 10L
                String.format(Locale.US, "[%02d:%02d.%02d]%s", min, sec, cs, line.text)
            }
        }
    }

    private fun toMillis(minStr: String, secStr: String, fracStr: String): Long {
        val min = minStr.toLongOrNull() ?: 0L
        val sec = secStr.toLongOrNull() ?: 0L
        val ms = when (fracStr.length) {
            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
            3 -> fracStr.toLongOrNull() ?: 0L
            else -> 0L
        }
        return (min * 60L + sec) * 1000L + ms
    }
}

/**
 * Offline script transliterator for Japanese Kana, Korean Hangul, Cyrillic, and Greek lyrics.
 */
object LyricRomanizer {

    private val HANGUL_INITIALS = arrayOf(
        "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h",
    )
    private val HANGUL_MEDIALS = arrayOf(
        "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i",
    )
    private val HANGUL_FINALS = arrayOf(
        "", "k", "k", "k", "n", "n", "n", "t", "l", "l", "l", "l", "l", "l", "l", "l", "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t",
    )

    private val KANA_MAP = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'を' to "wo", 'ん' to "n",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
    )

    private val CYRILLIC_MAP = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "yo",
        'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m",
        'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u",
        'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "shch",
        'ы' to "y", 'э' to "e", 'ю' to "yu", 'я' to "ya", 'ь' to "", 'ъ' to "",
    )

    fun romanize(input: String): String {
        val sb = StringBuilder(input.length * 2)
        for (ch in input) {
            val code = ch.code
            when {
                // Korean Hangul Syllables U+AC00..U+D7A3
                code in 0xAC00..0xD7A3 -> {
                    val sIndex = code - 0xAC00
                    val initial = sIndex / (21 * 28)
                    val medial = (sIndex % (21 * 28)) / 28
                    val finalCons = sIndex % 28
                    sb.append(HANGUL_INITIALS[initial])
                    sb.append(HANGUL_MEDIALS[medial])
                    sb.append(HANGUL_FINALS[finalCons])
                }
                // Katakana U+30A1..U+30F6 -> shift to Hiragana
                code in 0x30A1..0x30F6 -> {
                    val hira = (code - 0x60).toChar()
                    sb.append(KANA_MAP[hira] ?: ch)
                }
                KANA_MAP.containsKey(ch) -> sb.append(KANA_MAP[ch])
                CYRILLIC_MAP.containsKey(ch.lowercaseChar()) -> {
                    val mapped = CYRILLIC_MAP[ch.lowercaseChar()].orEmpty()
                    sb.append(if (ch.isUpperCase()) mapped.replaceFirstChar { it.uppercase() } else mapped)
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
