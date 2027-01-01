package com.cubicmusic.innertube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder

/**
 * Multi-tier fallback resolver (Omada/Piped API + direct watch-page `ytInitialPlayerResponse` extractor)
 * used whenever primary Innertube endpoints return errors, 403s, or geo/client restrictions.
 */
class FallbackStreamAndMetadataResolver(
    private val httpClient: OkHttpClient,
    private val omadaBaseUrl: String = "https://api.omada.cafe",
) {
    private val normalizedBaseUrl: String = omadaBaseUrl.trimEnd('/')
    @Volatile
    private var omadaCooldownUntilMs: Long = 0L

    private fun isOmadaCoolingDown(): Boolean = System.currentTimeMillis() < omadaCooldownUntilMs

    private fun recordOmadaFailure(t: Throwable) {
        val cooldownMs = when (t) {
            is javax.net.ssl.SSLException -> 60L * 60L * 1000L // 1 hour for broken cert
            is java.net.ConnectException, is java.net.SocketTimeoutException -> 10L * 60L * 1000L // 10 min
            else -> 2L * 60L * 1000L
        }
        omadaCooldownUntilMs = System.currentTimeMillis() + cooldownMs
    }

    suspend fun resolveStreamViaOmada(videoId: String): StreamSourceCandidate? = withContext(Dispatchers.IO) {
        if (isOmadaCoolingDown()) return@withContext null
        val cleanId = PoTokenAndSignatureEngine.normalizeMediaId(videoId)
        val url = "$normalizedBaseUrl/streams/$cleanId"
        try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", FALLBACK_USER_AGENT)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val root = JSONObject(resp.body?.string().orEmpty())
                val audioStreams = root.optJSONArray("audioStreams") ?: return@withContext null
                var best: StreamSourceCandidate? = null
                for (i in 0 until audioStreams.length()) {
                    val obj = audioStreams.optJSONObject(i) ?: continue
                    val streamUrl = obj.optString("url").takeIf { it.isNotBlank() } ?: continue
                    val bitrate = obj.optInt("bitrate", 128_000)
                    val mimeType = obj.optString("mimeType").ifBlank { "audio/mp4" }
                    val candidate = StreamSourceCandidate(
                        mediaId = cleanId,
                        streamUrl = streamUrl,
                        mimeType = mimeType,
                        bitrateBps = bitrate,
                        clientType = InnertubeClientType.WEB_REMIX,
                        expiresAtEpochMs = System.currentTimeMillis() + 4L * 60L * 60L * 1000L,
                    )
                    if (best == null || candidate.bitrateBps > best.bitrateBps) {
                        best = candidate
                    }
                }
                best
            }
        } catch (t: Throwable) {
            recordOmadaFailure(t)
            Timber.w(t, "Omada stream fallback failed for %s (cooling down)", cleanId)
            null
        }
    }

    /**
     * Direct watch-page extractor (NewPipeExtractor-style `ytInitialPlayerResponse` JSON extraction)
     * as a third-tier zero-API-key fallback for audio-only adaptive streams.
     */
    suspend fun resolveStreamViaDirectExtractor(
        videoId: String,
        poTokenEngine: PoTokenAndSignatureEngine,
    ): StreamSourceCandidate? = withContext(Dispatchers.IO) {
        val cleanId = PoTokenAndSignatureEngine.normalizeMediaId(videoId)
        val watchUrl = "https://www.youtube.com/watch?v=$cleanId&bpctr=9999999999&has_verified=1"
        try {
            val req = Request.Builder()
                .url(watchUrl)
                .header("User-Agent", FALLBACK_USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val html = resp.body?.string().orEmpty()
                val jsonText = extractPlayerResponseJson(html) ?: return@withContext null
                val root = JSONObject(jsonText)
                val streamingData = root.optJSONObject("streamingData") ?: return@withContext null
                val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: return@withContext null
                var best: StreamSourceCandidate? = null
                for (i in 0 until adaptive.length()) {
                    val fmt = adaptive.optJSONObject(i) ?: continue
                    val mime = fmt.optString("mimeType")
                    if (!mime.startsWith("audio/")) continue
                    val streamUrl = poTokenEngine.extractPlayableUrl(fmt, poToken = null) ?: continue
                    val bitrate = fmt.optInt("bitrate", fmt.optInt("averageBitrate", 128_000))
                    val candidate = StreamSourceCandidate(
                        mediaId = cleanId,
                        streamUrl = streamUrl,
                        mimeType = mime.substringBefore(';'),
                        bitrateBps = bitrate,
                        clientType = InnertubeClientType.TVHTML5_SIMPLY_EMBEDDED_PLAYER,
                        expiresAtEpochMs = System.currentTimeMillis() + 5L * 60L * 60L * 1000L,
                    )
                    if (best == null || candidate.bitrateBps > best.bitrateBps) {
                        best = candidate
                    }
                }
                best
            }
        } catch (t: Throwable) {
            Timber.w(t, "Direct watch-page extractor fallback failed for %s", cleanId)
            null
        }
    }

    suspend fun searchViaOmada(query: String): InnertubeSearchResult = withContext(Dispatchers.IO) {
        if (isOmadaCoolingDown()) {
            return@withContext InnertubeSearchResult(query = query, resolvedViaFallback = true)
        }
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$normalizedBaseUrl/search?q=$encoded&filter=music_songs"
        try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", FALLBACK_USER_AGENT)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext InnertubeSearchResult(query = query, resolvedViaFallback = true)
                }
                val root = JSONObject(resp.body?.string().orEmpty())
                val items = root.optJSONArray("items") ?: JSONArray()
                val tracks = mutableListOf<InnertubeTrack>()
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val rawUrl = item.optString("url")
                    val id = PoTokenAndSignatureEngine.normalizeMediaId(rawUrl)
                    if (id.isBlank()) continue
                    val title = item.optString("title").takeIf { it.isNotBlank() } ?: continue
                    val artist = item.optString("uploaderName").ifBlank { "Unknown Artist" }
                    val durationSec = item.optLong("duration", 0L).coerceAtLeast(0L)
                    val thumb = item.optString("thumbnail").takeIf { it.isNotBlank() }
                    tracks += InnertubeTrack(
                        mediaId = id,
                        title = title,
                        artists = listOf(artist),
                        durationMs = durationSec * 1000L,
                        thumbnailUrl = thumb,
                    )
                }
                InnertubeSearchResult(
                    query = query,
                    tracks = tracks,
                    resolvedViaFallback = true,
                )
            }
        } catch (t: Throwable) {
            recordOmadaFailure(t)
            Timber.w(t, "Omada search fallback failed for query=%s (cooling down)", query)
            InnertubeSearchResult(query = query, resolvedViaFallback = true)
        }
    }

    suspend fun fetchCommentsViaOmada(videoId: String): List<InnertubeComment> = withContext(Dispatchers.IO) {
        if (isOmadaCoolingDown()) return@withContext emptyList()
        val cleanId = PoTokenAndSignatureEngine.normalizeMediaId(videoId)
        val url = "$normalizedBaseUrl/comments/$cleanId"
        try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", FALLBACK_USER_AGENT)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val arr = root.optJSONArray("comments") ?: return@withContext emptyList()
                val out = mutableListOf<InnertubeComment>()
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    val text = c.optString("commentText").trim()
                    if (text.isEmpty()) continue
                    out += InnertubeComment(
                        commentId = c.optString("commentId").ifBlank { "omada_$i" },
                        author = c.optString("author").ifBlank { "Listener" },
                        authorAvatarUrl = c.optString("thumbnail").takeIf { it.isNotBlank() },
                        text = text,
                        publishedTimeText = c.optString("commentedTime").ifBlank { "" },
                        likeCountText = c.optLong("likeCount", 0L).toString(),
                        source = "Omada",
                    )
                }
                out
            }
        } catch (t: Throwable) {
            Timber.w(t, "Omada comments fallback failed for %s", cleanId)
            emptyList()
        }
    }

    private fun extractPlayerResponseJson(html: String): String? {
        val marker = "var ytInitialPlayerResponse = "
        val startIdx = html.indexOf(marker).takeIf { it >= 0 } ?: return null
        val jsonStart = startIdx + marker.length
        var depth = 0
        var inString = false
        var escaped = false
        for (i in jsonStart until html.length) {
            val ch = html[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) {
                        return html.substring(jsonStart, i + 1)
                    }
                }
            }
        }
        return null
    }

    companion object {
        private const val FALLBACK_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Mobile Safari/537.36"
    }
}
