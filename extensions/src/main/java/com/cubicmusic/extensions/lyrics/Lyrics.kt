package com.cubicmusic.extensions.lyrics

import com.cubicmusic.extensions.LyricsLine
import com.cubicmusic.extensions.LyricsProviderId
import com.cubicmusic.extensions.LyricsResult
import com.cubicmusic.extensions.WordTiming
import com.cubicmusic.innertube.InnertubeClientType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

data class NormalizedLyricsQuery(
    val cleanTitle: String,
    val cleanArtist: String,
    val simplifiedTitle: String,
    val primaryArtist: String,
)

data class TimedTextTrack(
    val langCode: String,
    val name: String = "",
    val kind: String = "",
)

/**
 * Strips YouTube/streaming metadata noise from song titles and artist names before lyrics lookup
 * and builds a secondary simplified query for fallback matching.
 */
object LyricsQueryNormalizer {

    private val BRACKET_NOISE_REGEX = Regex(
        """[\(\[\{]\s*(?:official\s*(?:music\s*)?(?:video|audio|lyric(?:al)?\s*video|visualizer|hd|4k)?|lyric(?:s|al)?(?:\s*video)?|full\s*(?:video|song|audio)|video\s*song|audio\s*song|audio\s*only|music\s*video|visualizer|hd|4k|hq|remaster(?:ed)?(?:\s*\d{4})?|live(?:\s*performance)?|explicit|clean|slowed|reverb|sped\s*up|from\s*["'“”]?[^)\]}]*["'“”]?|feat\.?[^)\]}]*|ft\.?[^)\]}]*|featuring[^)\]}]*)\s*[\)\]\}]""",
        RegexOption.IGNORE_CASE,
    )
    private val FROM_MOVIE_SUFFIX_REGEX = Regex(
        """(?:\s*[-–—|•]\s*|\s+)from\s+["'“”][^"'“”]+["'“”]""",
        RegexOption.IGNORE_CASE,
    )
    private val FEAT_SUFFIX_REGEX = Regex(
        """\s+(?:feat\.?|ft\.?|featuring)\s+.+$""",
        RegexOption.IGNORE_CASE,
    )
    private val PIPE_SUFFIX_REGEX = Regex("""\s*\|.*$""")
    private val TRAILING_NOISE_WORDS_REGEX = Regex(
        """\s*[-–—]\s*(?:official\s*(?:video|audio|music\s*video)|lyric(?:s|al)?(?:\s*video)?|full\s*(?:video|song)|video\s*song|hd|4k|topic)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val ARTIST_SUFFIX_REGEX = Regex("""\s*(?:-\s*topic|vevo|official)\s*$""", RegexOption.IGNORE_CASE)
    private val EXTRA_PUNCT_REGEX = Regex("""[•★☆♪♫~]+""")
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")

    fun normalize(title: String, artist: String): NormalizedLyricsQuery {
        var cleanTitle = title.trim()
        // Repeatedly strip bracketed noise blocks (e.g. "(Official Video) [4K]")
        repeat(3) {
            cleanTitle = BRACKET_NOISE_REGEX.replace(cleanTitle, " ")
        }
        cleanTitle = FROM_MOVIE_SUFFIX_REGEX.replace(cleanTitle, " ")
        cleanTitle = PIPE_SUFFIX_REGEX.replace(cleanTitle, " ")
        cleanTitle = TRAILING_NOISE_WORDS_REGEX.replace(cleanTitle, " ")
        cleanTitle = FEAT_SUFFIX_REGEX.replace(cleanTitle, " ")
        cleanTitle = EXTRA_PUNCT_REGEX.replace(cleanTitle, " ")
        cleanTitle = MULTI_SPACE_REGEX.replace(cleanTitle, " ").trim().trim('-', '–', '—', ':', '"', '\'')
        if (cleanTitle.isBlank()) cleanTitle = title.trim()

        var cleanArtist = artist.trim()
        cleanArtist = ARTIST_SUFFIX_REGEX.replace(cleanArtist, " ")
        cleanArtist = FEAT_SUFFIX_REGEX.replace(cleanArtist, " ")
        cleanArtist = EXTRA_PUNCT_REGEX.replace(cleanArtist, " ")
        cleanArtist = MULTI_SPACE_REGEX.replace(cleanArtist, " ").trim().trim('-', '–', '—', ',')
        if (cleanArtist.equals("Unknown Artist", ignoreCase = true) ||
            cleanArtist.equals("Various Artists", ignoreCase = true)
        ) {
            cleanArtist = ""
        }

        val simplifiedTitle = cleanTitle
            .substringBefore(" - ")
            .substringBefore(" – ")
            .substringBefore(" — ")
            .substringBefore(" / ")
            .replace(Regex("""\([^)]*\)|\[[^\]]*]"""), " ")
            .let { MULTI_SPACE_REGEX.replace(it, " ").trim() }
            .takeIf { it.length >= 2 }
            ?: cleanTitle

        val primaryArtist = cleanArtist
            .split(Regex("""\s*(?:,|&|;|/|\bx\b)\s*""", RegexOption.IGNORE_CASE))
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()

        return NormalizedLyricsQuery(
            cleanTitle = cleanTitle,
            cleanArtist = cleanArtist,
            simplifiedTitle = simplifiedTitle,
            primaryArtist = primaryArtist,
        )
    }
}

/**
 * Universal multi-provider synced, karaoke, and plain-to-synced Lyrics engine:
 * 1) LRCLIB (`/api/get` -> `/api/search` matching closest duration + simplified retry)
 * 2) SimpMusic Lyrics API (by videoId -> search + simplified retry)
 * 3) YouTube Music Innertube `next` + `browse` (`get_lyrics` / `MPLYt_`)
 * 4) YouTube TimedText dynamic caption track list discovery (multi-language, non-hardcoded)
 * 5) Lyrics.ovh public plain-lyrics fallback with evenly spaced synthetic timestamps
 */
class LyricsEngine(
    private val simpMusicBaseUrl: String = "https://api-lyrics.simpmusic.org",
    okHttpClient: OkHttpClient? = null,
) {
    private val httpClient: OkHttpClient = okHttpClient ?: OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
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
                LyricsProviderId.YOUTUBE_MUSIC,
                LyricsProviderId.YOUTUBE_TIMEDTEXT,
                LyricsProviderId.LYRICS_OVH,
            )
        }

        for (provider in providerOrder) {
            val result = when (provider) {
                LyricsProviderId.LRCLIB -> fetchFromLrcLib(mediaId, title, artist, album, durationMs)
                LyricsProviderId.SIMPMUSIC -> fetchFromSimpMusic(mediaId, title, artist, durationMs)
                LyricsProviderId.YOUTUBE_MUSIC -> fetchFromYouTubeMusicInnertube(mediaId, durationMs)
                LyricsProviderId.YOUTUBE_TIMEDTEXT -> fetchFromYoutubeTimedText(mediaId)
                LyricsProviderId.LYRICS_OVH -> fetchFromLyricsOvh(mediaId, title, artist, durationMs)
                LyricsProviderId.LOCAL_EMBEDDED -> null
            }
            if (result != null && result.lines.isNotEmpty()) {
                return@withContext result
            }
        }
        null
    }

    // ---- Provider 1: LRCLIB ----

    private fun fetchFromLrcLib(
        mediaId: String,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long,
    ): LyricsResult? {
        val normalized = LyricsQueryNormalizer.normalize(title, artist)
        val cleanAlbum = album?.trim()?.takeUnless {
            it.isBlank() || it.equals("Unknown Album", ignoreCase = true) ||
                it.equals("YouTube Music", ignoreCase = true) || it.equals("Single", ignoreCase = true)
        }

        try {
            // 1a. Exact /api/get lookup with normalized title + artist
            if (normalized.cleanArtist.isNotBlank()) {
                val encTitle = URLEncoder.encode(normalized.cleanTitle, "UTF-8")
                val encArtist = URLEncoder.encode(normalized.cleanArtist, "UTF-8")
                val durationParam = if (durationMs > 0L) "&duration=${durationMs / 1000L}" else ""
                val albumParam = if (cleanAlbum != null) "&album_name=${URLEncoder.encode(cleanAlbum, "UTF-8")}" else ""
                val getUrl = "https://lrclib.net/api/get?track_name=$encTitle&artist_name=$encArtist$albumParam$durationParam"
                executeJsonGet(getUrl)?.let { body ->
                    runCatching { JSONObject(body) }.getOrNull()?.let { obj ->
                        parseLrcLibEntry(mediaId, obj, durationMs)?.let { return it }
                    }
                }
            }

            // 1b. /api/search with clean title + artist, simplified, vowel-folded, and joined-word retries
            val compactTitle = compactTranslitVowels(normalized.simplifiedTitle)
            val titleWords = normalized.simplifiedTitle.split(Regex("\\s+")).filter { it.length >= 2 }
            val joinedFirstTwo = if (titleWords.size >= 2) "${titleWords[0]}${titleWords[1]}" else ""
            val joinedAll = if (titleWords.size in 2..4) titleWords.joinToString("") else ""
            val searchQueries = buildList {
                add("${normalized.cleanTitle} ${normalized.cleanArtist}".trim())
                val simplePair = "${normalized.simplifiedTitle} ${normalized.primaryArtist}".trim()
                if (simplePair.isNotBlank() && simplePair !in this) add(simplePair)
                if (normalized.simplifiedTitle.isNotBlank() && normalized.simplifiedTitle !in this) {
                    add(normalized.simplifiedTitle)
                }
                if (compactTitle.isNotBlank() && !compactTitle.equals(normalized.simplifiedTitle, ignoreCase = true)) {
                    val compactPair = "$compactTitle ${normalized.primaryArtist}".trim()
                    if (compactPair.isNotBlank() && compactPair !in this) add(compactPair)
                    if (compactTitle !in this) add(compactTitle)
                }
                if (joinedFirstTwo.isNotBlank() && joinedFirstTwo !in this) add(joinedFirstTwo)
                if (joinedAll.isNotBlank() && joinedAll != joinedFirstTwo && joinedAll !in this) add(joinedAll)
            }.take(4)

            var bestResult: LyricsResult? = null
            var bestScore = Double.NEGATIVE_INFINITY
            for (query in searchQueries) {
                val searchUrl = "https://lrclib.net/api/search?q=${URLEncoder.encode(query, "UTF-8")}"
                val body = executeJsonGet(searchUrl) ?: continue
                val arr = runCatching { JSONArray(body) }.getOrNull() ?: continue
                val scored = pickBestLrcLibCandidateScored(
                    mediaId = mediaId,
                    arr = arr,
                    targetTitle = normalized.simplifiedTitle,
                    targetArtist = normalized.primaryArtist.ifBlank { normalized.cleanArtist },
                    durationMs = durationMs,
                )
                if (scored != null && scored.second > bestScore) {
                    bestResult = scored.first
                    bestScore = scored.second
                    if (!bestResult.isSyntheticSync && bestScore >= 135.0) {
                        return bestResult
                    }
                }
            }
            if (bestResult != null) return bestResult
        } catch (t: Throwable) {
            Timber.w(t, "LRCLIB lookup failed for %s", title)
        }
        return null
    }

    private fun pickBestLrcLibCandidateScored(
        mediaId: String,
        arr: JSONArray,
        targetTitle: String,
        targetArtist: String,
        durationMs: Long,
    ): Pair<LyricsResult, Double>? {
        val targetSec = if (durationMs > 0L) durationMs / 1000.0 else -1.0
        var best: Pair<LyricsResult, Double>? = null

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val candTitle = obj.optString("trackName").ifBlank { obj.optString("name") }.trim()
            val candArtist = obj.optString("artistName").trim()
            val foldedTargetT = foldForMatch(targetTitle)
            val foldedCandT = foldForMatch(candTitle)
            if (foldedCandT.isBlank()) continue

            var titleScore = tokenJaccard(targetTitle, candTitle)
            var exactTitleBonus = 0.0
            val compactTargetT = foldedTargetT.replace(" ", "")
            val compactCandT = foldedCandT.replace(" ", "")
            if (foldedCandT == foldedTargetT || (compactCandT.isNotBlank() && compactCandT == compactTargetT)) {
                titleScore = 1.0
                exactTitleBonus = 22.0
            } else if (foldedTargetT.length >= 3 &&
                (foldedCandT.contains(foldedTargetT) ||
                    foldedTargetT.contains(foldedCandT) ||
                    (compactCandT.length >= 5 && (compactTargetT.contains(compactCandT) || compactCandT.contains(compactTargetT))))
            ) {
                titleScore = maxOf(titleScore, 0.78)
            }
            // Reject unrelated tracks that merely happen to share a similar duration
            if (titleScore < 0.25) continue

            // Penalize mashups, remixes, slowed/reverb, covers, live versions unless requested
            val lowerTarget = targetTitle.lowercase(Locale.US)
            val lowerCand = candTitle.lowercase(Locale.US)
            val variantPenalty = if (UNWANTED_VARIANT_WORDS.any { word ->
                    val rx = Regex("\\b${Regex.escape(word)}\\b", RegexOption.IGNORE_CASE)
                    rx.containsMatchIn(lowerCand) && !rx.containsMatchIn(lowerTarget)
                }
            ) {
                -45.0
            } else {
                0.0
            }

            val artistScore = if (targetArtist.isBlank()) {
                0.5
            } else {
                val foldedTargetA = foldForMatch(targetArtist)
                val foldedCandA = foldForMatch(candArtist)
                if (foldedCandA.isNotBlank() &&
                    (foldedCandA == foldedTargetA || foldedCandA.contains(foldedTargetA) || foldedTargetA.contains(foldedCandA))
                ) {
                    1.0
                } else {
                    tokenJaccard(targetArtist, candArtist)
                }
            }

            val candDurationSec = obj.optDouble("duration", -1.0)
            val durationScore = if (targetSec > 10.0 && candDurationSec > 10.0) {
                val delta = kotlin.math.abs(candDurationSec - targetSec)
                when {
                    delta <= 3.0 -> 45.0
                    delta <= 8.0 -> 32.0
                    delta <= 15.0 -> 16.0
                    delta <= LRCLIB_MAX_DURATION_DELTA_SEC -> 4.0
                    delta <= LRCLIB_RELAXED_DURATION_DELTA_SEC -> -20.0
                    else -> -60.0
                }
            } else {
                0.0
            }

            val parsed = parseLrcLibEntry(mediaId, obj, durationMs) ?: continue
            val evalDurationMs = if (candDurationSec > 10.0) (candDurationSec * 1000.0).toLong() else durationMs
            val lrcQualityBonus = if (!parsed.isSyntheticSync) {
                LrcAndKaraokeParser.evaluateQuality(parsed.lines, evalDurationMs)
            } else {
                8.0
            }
            if (!parsed.isSyntheticSync && lrcQualityBonus < -40.0) continue

            val totalScore = titleScore * 55.0 + exactTitleBonus + variantPenalty + artistScore * 30.0 + durationScore + lrcQualityBonus
            if (totalScore < 20.0) continue

            if (best == null || totalScore > best.second) {
                best = parsed to totalScore
            }
        }
        return best
    }

    private fun compactTranslitVowels(input: String): String =
        input
            .replace(Regex("aa", RegexOption.IGNORE_CASE), "a")
            .replace(Regex("ee", RegexOption.IGNORE_CASE), "e")
            .replace(Regex("oo", RegexOption.IGNORE_CASE), "o")
            .replace(Regex("ii", RegexOption.IGNORE_CASE), "i")
            .replace(Regex("uu", RegexOption.IGNORE_CASE), "u")
            .trim()

    private fun foldForMatch(input: String): String =
        input
            .lowercase(Locale.US)
            .replace(Regex("aa+"), "a")
            .replace(Regex("ee+"), "i")
            .replace(Regex("oo+"), "u")
            .replace(Regex("ii+"), "i")
            .replace(Regex("uu+"), "u")
            .replace("ph", "f")
            .replace("bh", "b")
            .replace("dh", "d")
            .replace("th", "t")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("sh", "s")
            .replace('v', 'w')
            .replace(Regex("[^a-z0-9\\u0900-\\u0D7F\\u3040-\\u9FFF\\uAC00-\\uD7AF\\s]"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()

    private fun tokenJaccard(a: String, b: String): Double {
        val ta = foldForMatch(a).split(' ').filter { it.length >= 2 }.toSet()
        val tb = foldForMatch(b).split(' ').filter { it.length >= 2 }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val inter = ta.intersect(tb).size
        val union = (ta.size + tb.size - inter).coerceAtLeast(1)
        return inter.toDouble() / union.toDouble()
    }

    private fun parseLrcLibEntry(mediaId: String, obj: JSONObject, durationMs: Long): LyricsResult? {
        val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        val candDurSec = obj.optDouble("duration", -1.0)
        val candDurMs = if (candDurSec > 10.0) (candDurSec * 1000.0).toLong() else 0L
        if (synced != null) {
            val lines = LrcAndKaraokeParser.parseLrc(synced)
            val quality = LrcAndKaraokeParser.evaluateQuality(lines, if (candDurMs > 0L) candDurMs else durationMs)
            if (lines.isNotEmpty() && quality >= -40.0) {
                return LyricsResult(
                    mediaId = mediaId,
                    provider = LyricsProviderId.LRCLIB,
                    isSynced = true,
                    hasWordTiming = lines.any { it.words.isNotEmpty() },
                    lines = lines,
                    isSyntheticSync = false,
                    matchedDurationMs = candDurMs,
                )
            }
        }
        if (plain != null) {
            return buildPlainBackedResult(
                mediaId = mediaId,
                provider = LyricsProviderId.LRCLIB,
                rawPlain = plain,
                durationMs = durationMs,
            )
        }
        return null
    }

    // ---- Provider 2: SimpMusic Lyrics API ----

    suspend fun fetchFromSimpMusic(
        mediaId: String,
        title: String,
        artist: String,
        durationMs: Long = 0L,
    ): LyricsResult? = withContext(Dispatchers.IO) {
        val normalized = LyricsQueryNormalizer.normalize(title, artist)
        try {
            // 2a. Direct videoId lookup on SimpMusic API
            if (!isLocalOrNonYouTubeId(mediaId)) {
                val directUrl = "$normalizedSimpUrl/v1/${URLEncoder.encode(mediaId, "UTF-8")}"
                executeJsonGet(directUrl)?.let { body ->
                    parseSimpMusicPayload(mediaId, body, durationMs)?.let { return@withContext it }
                }
            }

            // 2b. Query search fallback (clean, then simplified)
            val durSec = (durationMs / 1000L).coerceAtLeast(0L)
            val queries = listOf(
                "${normalized.cleanTitle} ${normalized.cleanArtist}".trim(),
                "${normalized.simplifiedTitle} ${normalized.primaryArtist}".trim(),
            ).filter { it.isNotBlank() }.distinct()

            for (q in queries) {
                val searchUrl = "$normalizedSimpUrl/v1/search?q=${URLEncoder.encode(q, "UTF-8")}&duration=$durSec"
                executeJsonGet(searchUrl)?.let { body ->
                    parseSimpMusicPayload(mediaId, body, durationMs)?.let { return@withContext it }
                }
            }
        } catch (t: Throwable) {
            Timber.w(t, "SimpMusic lyrics lookup failed for %s", mediaId)
        }
        null
    }

    private fun parseSimpMusicPayload(mediaId: String, rawJson: String, durationMs: Long): LyricsResult? {
        if (rawJson.isBlank()) return null
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val dataObj = root.optJSONArray("data")?.optJSONObject(0)
            ?: root.optJSONObject("data")
            ?: root

        val richSynced = dataObj.optString("richSyncLyrics").takeIf { it.isNotBlank() && it != "null" }
        val synced = dataObj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        val plain = dataObj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }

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
                    isSyntheticSync = false,
                )
            }
        }
        if (plain != null) {
            return buildPlainBackedResult(
                mediaId = mediaId,
                provider = LyricsProviderId.SIMPMUSIC,
                rawPlain = plain,
                durationMs = durationMs,
            )
        }
        return null
    }

    // ---- Provider 3: YouTube Music Innertube browse (get_lyrics / MPLYt_) ----

    private fun fetchFromYouTubeMusicInnertube(mediaId: String, durationMs: Long): LyricsResult? {
        if (isLocalOrNonYouTubeId(mediaId)) return null
        return try {
            val nextPayload = JSONObject().apply {
                put("videoId", mediaId)
                put("isAudioOnly", true)
                put("context", buildWebRemixContext())
            }
            val nextJson = postYtmInnertube("next", nextPayload) ?: return null
            val lyricsBrowseId = extractLyricsBrowseId(nextJson) ?: return null

            val browsePayload = JSONObject().apply {
                put("browseId", lyricsBrowseId)
                put("context", buildWebRemixContext())
            }
            val browseJson = postYtmInnertube("browse", browsePayload) ?: return null
            parseYouTubeMusicLyricsPayload(mediaId, browseJson, durationMs)
        } catch (t: Throwable) {
            Timber.d(t, "YouTube Music Innertube lyrics unavailable for %s", mediaId)
            null
        }
    }

    private fun buildWebRemixContext(): JSONObject = JSONObject().apply {
        put(
            "client",
            JSONObject().apply {
                put("clientName", InnertubeClientType.WEB_REMIX.clientName)
                put("clientVersion", InnertubeClientType.WEB_REMIX.clientVersion)
                put("hl", "en")
                put("gl", "US")
            },
        )
    }

    private fun postYtmInnertube(endpoint: String, payload: JSONObject): JSONObject? {
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("User-Agent", WEB_USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", InnertubeClientType.WEB_REMIX.clientVersion)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.isSuccessful && body.startsWith("{")) {
                runCatching { JSONObject(body) }.getOrNull()
            } else {
                null
            }
        }
    }

    // ---- Provider 4: YouTube TimedText (Dynamic Track List Discovery) ----

    private fun fetchFromYoutubeTimedText(mediaId: String): LyricsResult? {
        if (isLocalOrNonYouTubeId(mediaId)) return null
        val encodedId = URLEncoder.encode(mediaId, "UTF-8")
        val deviceLang = Locale.getDefault().language
            .trim()
            .lowercase(Locale.US)
            .takeIf { it.isNotBlank() && it.length in 2..5 }

        // 4a. Discover all available caption tracks dynamically via type=list
        val discoveredTracks = try {
            val listUrl = "https://www.youtube.com/api/timedtext?type=list&v=$encodedId"
            val listReq = Request.Builder().url(listUrl).header("User-Agent", WEB_USER_AGENT).get().build()
            httpClient.newCall(listReq).execute().use { resp ->
                if (resp.isSuccessful) parseTimedTextTrackList(resp.body?.string().orEmpty()) else emptyList()
            }
        } catch (t: Throwable) {
            Timber.d(t, "TimedText track list fetch failed for %s", mediaId)
            emptyList()
        }

        val orderedCandidates: List<TimedTextTrack> = if (discoveredTracks.isNotEmpty()) {
            rankTimedTextTracks(discoveredTracks, deviceLang)
        } else {
            listOfNotNull(deviceLang, "en", "hi", "kn", "ta", "te")
                .distinct()
                .map { TimedTextTrack(langCode = it) }
        }

        for (track in orderedCandidates.take(4)) {
            val queryParams = buildString {
                append("v=").append(encodedId)
                append("&lang=").append(URLEncoder.encode(track.langCode, "UTF-8"))
                if (track.name.isNotBlank()) {
                    append("&name=").append(URLEncoder.encode(track.name, "UTF-8"))
                }
                if (track.kind.isNotBlank()) {
                    append("&kind=").append(URLEncoder.encode(track.kind, "UTF-8"))
                }
            }
            // Prefer json3 for word-level timings, then XML fallback
            fetchTimedTextJson3(mediaId, "https://www.youtube.com/api/timedtext?$queryParams&fmt=json3")?.let { return it }
            fetchTimedTextXml(mediaId, "https://www.youtube.com/api/timedtext?$queryParams")?.let { return it }
        }
        return null
    }

    private fun fetchTimedTextJson3(mediaId: String, url: String): LyricsResult? {
        return try {
            val req = Request.Builder().url(url).header("User-Agent", WEB_USER_AGENT).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                if (!body.startsWith("{")) return@use null
                val root = JSONObject(body)
                val events = root.optJSONArray("events") ?: return@use null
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
                if (lines.isEmpty()) return@use null
                LyricsResult(
                    mediaId = mediaId,
                    provider = LyricsProviderId.YOUTUBE_TIMEDTEXT,
                    isSynced = true,
                    hasWordTiming = lines.any { it.words.size > 1 },
                    lines = lines,
                    isSyntheticSync = false,
                )
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun fetchTimedTextXml(mediaId: String, url: String): LyricsResult? {
        return try {
            val req = Request.Builder().url(url).header("User-Agent", WEB_USER_AGENT).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val xml = resp.body?.string().orEmpty()
                val lines = parseTimedTextXmlBody(xml)
                if (lines.isEmpty()) return@use null
                LyricsResult(
                    mediaId = mediaId,
                    provider = LyricsProviderId.YOUTUBE_TIMEDTEXT,
                    isSynced = true,
                    hasWordTiming = false,
                    lines = lines,
                    isSyntheticSync = false,
                )
            }
        } catch (_: Throwable) {
            null
        }
    }

    // ---- Provider 5: Lyrics.ovh Public Plain-Lyrics Fallback ----

    private fun fetchFromLyricsOvh(
        mediaId: String,
        title: String,
        artist: String,
        durationMs: Long,
    ): LyricsResult? {
        val normalized = LyricsQueryNormalizer.normalize(title, artist)
        val compactTitle = compactTranslitVowels(normalized.simplifiedTitle)
        val pairs = buildList {
            if (normalized.cleanArtist.isNotBlank() && normalized.cleanTitle.isNotBlank()) {
                add(normalized.cleanArtist to normalized.cleanTitle)
            }
            if (normalized.primaryArtist.isNotBlank() && normalized.simplifiedTitle.isNotBlank()) {
                val simple = normalized.primaryArtist to normalized.simplifiedTitle
                if (simple !in this) add(simple)
            }
            if (normalized.primaryArtist.isNotBlank() && compactTitle.isNotBlank()) {
                val folded = normalized.primaryArtist to compactTitle
                if (folded !in this) add(folded)
            }
        }

        for ((candArtist, candTitle) in pairs) {
            try {
                val encArtist = encodeUrlPathSegment(candArtist)
                val encTitle = encodeUrlPathSegment(candTitle)
                val url = "https://api.lyrics.ovh/v1/$encArtist/$encTitle"
                val body = executeJsonGet(url) ?: continue
                val obj = runCatching { JSONObject(body) }.getOrNull() ?: continue
                val rawLyrics = obj.optString("lyrics").takeIf { it.isNotBlank() && it != "null" } ?: continue
                val cleanedLyrics = rawLyrics
                    .replace("\r\n", "\n")
                    .lines()
                    .dropWhile { it.startsWith("Paroles de la chanson", ignoreCase = true) }
                    .joinToString("\n")
                    .trim()
                if (cleanedLyrics.isNotBlank()) {
                    buildPlainBackedResult(
                        mediaId = mediaId,
                        provider = LyricsProviderId.LYRICS_OVH,
                        rawPlain = cleanedLyrics,
                        durationMs = durationMs,
                    )?.let { return it }
                }
            } catch (t: Throwable) {
                Timber.d(t, "Lyrics.ovh lookup failed for %s - %s", candArtist, candTitle)
            }
        }
        return null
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

    fun romanizeLyrics(lines: List<LyricsLine>): List<LyricsLine> =
        LyricsTransliterator.transliterateLines(lines)

    private fun executeJsonGet(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    }

    private fun isLocalOrNonYouTubeId(mediaId: String): Boolean {
        return mediaId.isBlank() ||
            mediaId.startsWith("local_") ||
            mediaId.startsWith("saf_") ||
            mediaId.startsWith("audius_")
    }

    private fun encodeUrlPathSegment(segment: String): String =
        URLEncoder.encode(segment.trim(), "UTF-8").replace("+", "%20")

    companion object {
        private const val USER_AGENT = "MusicStreamPro/1.0 (Android; Media3)"
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val LRCLIB_MAX_DURATION_DELTA_SEC = 20.0
        private const val LRCLIB_RELAXED_DURATION_DELTA_SEC = 35.0
        private val UNWANTED_VARIANT_WORDS = listOf(
            "mashup", "remix", "slowed", "reverb", "sped up", "lofi", "lo-fi",
            "8d", "karaoke", "instrumental", "cover", "medley", "ringtone", "status",
            "tribute", "parody", "live", "unplugged", "acoustic",
        )

        private val TIMED_TEXT_TRACK_REGEX = Regex("""<track\b([^>]+)/?>""", RegexOption.IGNORE_CASE)
        private val XML_ATTR_REGEX = Regex("""(\w+)\s*=\s*"([^"]*)"""")
        private val TIMED_TEXT_NODE_REGEX = Regex(
            """<text\b[^>]*start="([0-9.]+)"[^>]*(?:dur="([0-9.]+)")?[^>]*>(.*?)</text>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val PREFERRED_TIMEDTEXT_LANGS = listOf(
            "hi", "kn", "ta", "te", "ml", "mr", "pa", "bn", "gu", "en", "ko", "ja", "es", "fr",
        )

        /**
         * Builds a synced [LyricsResult] from plain unsynced lyrics by synthesizing evenly spaced
         * timestamps across [durationMs] (skipping intro & outro padding) so synced scrolling and
         * word-by-word karaoke highlighting work seamlessly.
         */
        fun buildPlainBackedResult(
            mediaId: String,
            provider: LyricsProviderId,
            rawPlain: String,
            durationMs: Long,
        ): LyricsResult? {
            val plainLines = LrcAndKaraokeParser.parsePlain(rawPlain)
            if (plainLines.isEmpty()) return null
            val synthesized = LrcAndKaraokeParser.synthesizeTimestamps(plainLines, durationMs)
            return LyricsResult(
                mediaId = mediaId,
                provider = provider,
                isSynced = true,
                hasWordTiming = false,
                lines = synthesized,
                isSyntheticSync = true,
            )
        }

        fun parseTimedTextTrackList(xml: String): List<TimedTextTrack> {
            if (xml.isBlank()) return emptyList()
            val tracks = mutableListOf<TimedTextTrack>()
            TIMED_TEXT_TRACK_REGEX.findAll(xml).forEach { match ->
                val attrs = mutableMapOf<String, String>()
                XML_ATTR_REGEX.findAll(match.groupValues[1]).forEach { attrMatch ->
                    attrs[attrMatch.groupValues[1].lowercase(Locale.US)] = decodeHtmlEntities(attrMatch.groupValues[2])
                }
                val langCode = attrs["lang_code"]?.trim().orEmpty()
                if (langCode.isNotEmpty()) {
                    tracks += TimedTextTrack(
                        langCode = langCode,
                        name = attrs["name"]?.trim().orEmpty(),
                        kind = attrs["kind"]?.trim().orEmpty(),
                    )
                }
            }
            return tracks
        }

        fun rankTimedTextTracks(
            tracks: List<TimedTextTrack>,
            deviceLang: String? = null,
        ): List<TimedTextTrack> {
            val priorityLangs = buildList {
                deviceLang?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }?.let { add(it) }
                PREFERRED_TIMEDTEXT_LANGS.forEach { if (it !in this) add(it) }
            }
            return tracks.sortedWith(
                compareByDescending<TimedTextTrack> { track ->
                    var score = 0
                    val baseLang = track.langCode.lowercase(Locale.US).substringBefore('-')
                    if (!track.kind.equals("asr", ignoreCase = true)) score += 100
                    if (track.name.contains("lyric", ignoreCase = true) ||
                        track.name.contains("music", ignoreCase = true)
                    ) {
                        score += 60
                    }
                    val langIdx = priorityLangs.indexOf(baseLang)
                    if (langIdx >= 0) {
                        score += (priorityLangs.size - langIdx) * 4
                    }
                    score
                },
            )
        }

        fun selectBestTimedTextTrack(
            tracks: List<TimedTextTrack>,
            deviceLang: String? = null,
        ): TimedTextTrack? = rankTimedTextTracks(tracks, deviceLang).firstOrNull()

        fun parseTimedTextXmlBody(xml: String): List<LyricsLine> {
            if (xml.isBlank()) return emptyList()
            val raw = mutableListOf<Triple<Long, Long, String>>()
            TIMED_TEXT_NODE_REGEX.findAll(xml).forEach { m ->
                val startSec = m.groupValues[1].toDoubleOrNull() ?: return@forEach
                val durSec = m.groupValues[2].toDoubleOrNull() ?: 3.0
                val text = decodeHtmlEntities(m.groupValues[3])
                    .replace(Regex("<[^>]+>"), " ")
                    .replace("\n", " ")
                    .replace(Regex("\\s{2,}"), " ")
                    .trim()
                if (text.isNotEmpty()) {
                    val startMs = (startSec * 1000.0).toLong().coerceAtLeast(0L)
                    val endMs = startMs + (durSec * 1000.0).toLong().coerceAtLeast(500L)
                    raw += Triple(startMs, endMs, text)
                }
            }
            val sorted = raw.sortedBy { it.first }
            return sorted.mapIndexed { idx, (startMs, endMs, text) ->
                val nextStart = sorted.getOrNull(idx + 1)?.first
                val clampedEnd = if (nextStart != null && nextStart > startMs) {
                    minOf(endMs, nextStart)
                } else {
                    endMs
                }.coerceAtLeast(startMs + 400L)
                LyricsLine(startMs = startMs, endMs = clampedEnd, text = text)
            }
        }

        fun extractLyricsBrowseId(nextJson: JSONObject): String? {
            fun scan(node: Any?): String? {
                when (node) {
                    is JSONObject -> {
                        val browseId = node.optString("browseId")
                        if (browseId.startsWith("MPLYt_")) return browseId
                        val keys = node.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            scan(node.opt(k))?.let { return it }
                        }
                    }
                    is JSONArray -> {
                        for (i in 0 until node.length()) {
                            scan(node.opt(i))?.let { return it }
                        }
                    }
                }
                return null
            }
            return scan(nextJson)
        }

        fun parseYouTubeMusicLyricsPayload(
            mediaId: String,
            browseJson: JSONObject,
            durationMs: Long,
        ): LyricsResult? {
            // 1. Prefer genuinely synced timedLyricsData if YouTube Music provides it
            fun findTimedLyrics(node: Any?): List<LyricsLine>? {
                when (node) {
                    is JSONObject -> {
                        val timedArr = node.optJSONArray("timedLyricsData")
                        if (timedArr != null && timedArr.length() > 0) {
                            val timed = mutableListOf<Pair<Long, String>>()
                            for (i in 0 until timedArr.length()) {
                                val row = timedArr.optJSONObject(i) ?: continue
                                val lineText = row.optString("lyricLine").trim()
                                val cue = row.optJSONObject("cueRange")
                                val startMs = cue?.optString("startTimeMilliseconds")?.toLongOrNull()
                                    ?: cue?.optLong("startTimeMilliseconds", -1L)
                                    ?: -1L
                                if (lineText.isNotEmpty() && startMs >= 0L) {
                                    timed += startMs to lineText
                                }
                            }
                            if (timed.isNotEmpty()) {
                                val sorted = timed.sortedBy { it.first }
                                return sorted.mapIndexed { idx, (startMs, text) ->
                                    val nextStart = sorted.getOrNull(idx + 1)?.first ?: (startMs + 6_000L)
                                    val cappedEnd = minOf(nextStart, startMs + 12_000L).coerceAtLeast(startMs + 500L)
                                    LyricsLine(startMs = startMs, endMs = cappedEnd, text = text)
                                }
                            }
                        }
                        val keys = node.keys()
                        while (keys.hasNext()) {
                            findTimedLyrics(node.opt(keys.next()))?.let { return it }
                        }
                    }
                    is JSONArray -> {
                        for (i in 0 until node.length()) {
                            findTimedLyrics(node.opt(i))?.let { return it }
                        }
                    }
                }
                return null
            }

            findTimedLyrics(browseJson)?.let { syncedLines ->
                return LyricsResult(
                    mediaId = mediaId,
                    provider = LyricsProviderId.YOUTUBE_MUSIC,
                    isSynced = true,
                    hasWordTiming = false,
                    lines = syncedLines,
                    isSyntheticSync = false,
                )
            }

            // 2. Fallback to musicDescriptionShelfRenderer.description.runs (plain text)
            fun findDescriptionText(node: Any?): String? {
                when (node) {
                    is JSONObject -> {
                        val shelf = node.optJSONObject("musicDescriptionShelfRenderer")
                        if (shelf != null) {
                            val runs = shelf.optJSONObject("description")?.optJSONArray("runs")
                            if (runs != null && runs.length() > 0) {
                                val sb = StringBuilder()
                                for (i in 0 until runs.length()) {
                                    sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
                                }
                                val joined = sb.toString().trim()
                                if (joined.isNotBlank()) return joined
                            }
                        }
                        val keys = node.keys()
                        while (keys.hasNext()) {
                            findDescriptionText(node.opt(keys.next()))?.let { return it }
                        }
                    }
                    is JSONArray -> {
                        for (i in 0 until node.length()) {
                            findDescriptionText(node.opt(i))?.let { return it }
                        }
                    }
                }
                return null
            }

            val rawText = findDescriptionText(browseJson) ?: return null
            if (rawText.equals("Lyrics not available", ignoreCase = true)) return null
            return buildPlainBackedResult(
                mediaId = mediaId,
                provider = LyricsProviderId.YOUTUBE_MUSIC,
                rawPlain = rawText,
                durationMs = durationMs,
            )
        }

        private fun decodeHtmlEntities(input: String): String {
            return input
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
        }
    }
}

object LrcAndKaraokeParser {

    private val LINE_TAG_REGEX = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?]")
    private val OFFSET_TAG_REGEX = Regex("^\\[offset:\\s*([+-]?\\d+)\\s*]$", RegexOption.IGNORE_CASE)
    private val WORD_TAG_REGEX = Regex("<(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?>([^<]+)")

    fun parseLrc(rawLrc: String): List<LyricsLine> {
        val rawTimed = mutableListOf<Triple<Long, String, List<WordTiming>>>()
        var offsetMs = 0L

        rawLrc.lines().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach
            OFFSET_TAG_REGEX.matchEntire(trimmed)?.let { om ->
                offsetMs = om.groupValues[1].toLongOrNull() ?: 0L
                return@forEach
            }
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
                    val wStart = (toMillis(match.groupValues[1], match.groupValues[2], match.groupValues[3]) - offsetMs)
                        .coerceAtLeast(0L)
                    val wText = match.groupValues[4].trim()
                    if (wText.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append(wText)
                        val nextStart = wordMatches.getOrNull(idx + 1)?.let {
                            (toMillis(it.groupValues[1], it.groupValues[2], it.groupValues[3]) - offsetMs)
                                .coerceAtLeast(0L)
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

            // Skip blank instrumental marker lines (e.g. "[00:47.19] ") so they don't steal activeIndex
            if (cleanText.isBlank()) return@forEach

            lineMatches.forEach { m ->
                val startMs = (toMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3]) - offsetMs)
                    .coerceAtLeast(0L)
                rawTimed += Triple(startMs, cleanText, words)
            }
        }

        val sorted = rawTimed.sortedBy { it.first }
        return sorted.mapIndexed { idx, (startMs, text, words) ->
            val nextStart = sorted.getOrNull(idx + 1)?.first ?: (startMs + 6_000L)
            val cappedEnd = minOf(nextStart, startMs + 12_000L).coerceAtLeast(startMs + 400L)
            LyricsLine(
                startMs = startMs,
                endMs = cappedEnd,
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

    /**
     * Evaluates whether parsed synced LRC lines look genuinely synchronized across the track.
     * Returns >= 0 for healthy synced lyrics, or a strongly negative score for broken/mashup/bunched files
     * (e.g., lines crammed < 0.55s apart or starting halfway through the song).
     */
    fun evaluateQuality(lines: List<LyricsLine>, durationMs: Long = 0L): Double {
        if (lines.size < 4) return -80.0
        val starts = lines.map { it.startMs }.sorted()
        val uniqueBuckets = starts.map { it / 500L }.toSet().size
        if (uniqueBuckets < starts.size * 0.5) return -90.0

        var tinyGaps = 0
        for (i in 1 until starts.size) {
            if (starts[i] - starts[i - 1] < 550L) tinyGaps++
        }
        val tinyGapRatio = tinyGaps.toDouble() / (starts.size - 1).coerceAtLeast(1).toDouble()
        if (tinyGapRatio > 0.35) return -90.0

        var score = 35.0
        if (tinyGapRatio > 0.15) score -= 20.0

        val firstMs = starts.first()
        val spanMs = starts.last() - firstMs
        if (durationMs > 45_000L) {
            if (firstMs > (durationMs * 0.42).toLong()) return -85.0
            if (firstMs > (durationMs * 0.28).toLong()) score -= 25.0
            if (spanMs < (durationMs * 0.22).toLong()) return -75.0
            if (spanMs < (durationMs * 0.40).toLong()) score -= 20.0
            if (spanMs >= (durationMs * 0.55).toLong()) score += 10.0
        }
        if (starts.size >= 12) score += 8.0
        return score
    }

    fun isSyncedLrcHealthy(lines: List<LyricsLine>, durationMs: Long = 0L): Boolean =
        evaluateQuality(lines, durationMs) >= -40.0

    /**
     * Synthesizes evenly spaced timestamps across [durationMs] for plain unsynced lyrics,
     * skipping intro & outro padding so scrolling and karaoke highlighting follow the track smoothly.
     */
    fun synthesizeTimestamps(
        plainLines: List<LyricsLine>,
        durationMs: Long,
    ): List<LyricsLine> {
        if (plainLines.isEmpty()) return emptyList()
        val effectiveDurationMs = if (durationMs > 15_000L) {
            durationMs
        } else {
            (plainLines.size * 3_500L + 14_000L).coerceAtLeast(60_000L)
        }
        val introPadMs = (effectiveDurationMs * 0.08).toLong().coerceIn(2_000L, 12_000L)
        val outroPadMs = (effectiveDurationMs * 0.06).toLong().coerceIn(2_000L, 10_000L)
        val activeWindowMs = (effectiveDurationMs - introPadMs - outroPadMs).coerceAtLeast(plainLines.size * 500L)

        // Blend uniform spacing (60%) with gentle line-length weighting (40%) for natural pacing
        val uniformWeight = 1.0
        val avgChars = plainLines.map { it.text.length.coerceAtLeast(4) }.average().coerceAtLeast(4.0)
        val weights = plainLines.map { line ->
            0.6 * uniformWeight + 0.4 * (line.text.length.coerceAtLeast(4) / avgChars)
        }
        val totalWeight = weights.sum().coerceAtLeast(1.0)

        var cursor = introPadMs.toDouble()
        val windowEndMs = introPadMs + activeWindowMs
        return plainLines.mapIndexed { idx, line ->
            val slice = activeWindowMs * (weights[idx] / totalWeight)
            val startMs = cursor.toLong()
            cursor += slice
            val endMs = if (idx == plainLines.lastIndex) {
                windowEndMs
            } else {
                cursor.toLong().coerceAtLeast(startMs + 400L)
            }
            line.copy(startMs = startMs, endMs = endMs)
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
 * Backwards-compatible wrapper delegating to [LyricsTransliterator].
 */
object LyricRomanizer {
    fun romanize(input: String): String = LyricsTransliterator.transliterate(input)
}
