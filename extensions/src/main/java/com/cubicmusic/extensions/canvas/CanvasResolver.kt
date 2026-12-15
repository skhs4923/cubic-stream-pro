package com.cubicmusic.extensions.canvas

import com.cubicmusic.extensions.CanvasAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Resolves Cubic Canvas and Spotify Canvas looping video backgrounds matched
 * against fresh song metadata (`mediaId`, `title`, `artist`) with per-mediaId TTL caching.
 */
class CanvasResolver(
    private val spotifyClientId: String = "",
    private val spotifyClientSecret: String = "",
    private val cubicCanvasEndpoint: String = "https://api.omada.cafe",
    okHttpClient: OkHttpClient? = null,
) {
    private val httpClient: OkHttpClient = okHttpClient ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val cache = ConcurrentHashMap<String, CanvasAsset>()

    @Volatile
    private var spotifyAccessToken: String? = null

    @Volatile
    private var spotifyTokenExpiryMs: Long = 0L

    suspend fun resolveCanvas(
        mediaId: String,
        title: String,
        artist: String,
    ): CanvasAsset? = withContext(Dispatchers.IO) {
        val cacheKey = "${mediaId}_${title.lowercase()}_${artist.lowercase()}"
        cache[cacheKey]?.let { return@withContext it }

        // 1. Try Cubic Canvas metadata lookup first
        fetchCubicCanvas(mediaId, title, artist)?.let { asset ->
            cache[cacheKey] = asset
            return@withContext asset
        }

        // 2. Try Spotify Canvas metadata match when Spotify credentials are configured via Secrets
        if (spotifyClientId.isNotBlank() && spotifyClientSecret.isNotBlank()) {
            fetchSpotifyCanvasMatch(mediaId, title, artist)?.let { asset ->
                cache[cacheKey] = asset
                return@withContext asset
            }
        }
        null
    }

    private fun fetchCubicCanvas(mediaId: String, title: String, artist: String): CanvasAsset? {
        if (cubicCanvasEndpoint.isBlank() || cubicCanvasEndpoint.contains("api.omada.cafe", ignoreCase = true)) {
            return null
        }
        return try {
            val q = URLEncoder.encode("$title $artist".trim(), "UTF-8")
            val url = "${cubicCanvasEndpoint.trimEnd('/')}/canvas?id=${URLEncoder.encode(mediaId, "UTF-8")}&q=$q"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                val videoUrl = json.optString("canvasUrl")
                    .ifBlank { json.optString("videoUrl") }
                    .takeIf(::isPlayableCanvasVideoUrl) ?: return null
                CanvasAsset(
                    mediaId = mediaId,
                    videoUrl = videoUrl,
                    source = "Cubic Canvas",
                )
            }
        } catch (t: Throwable) {
            Timber.d(t, "Cubic Canvas lookup unavailable for %s", mediaId)
            null
        }
    }

    private fun fetchSpotifyCanvasMatch(mediaId: String, title: String, artist: String): CanvasAsset? {
        val token = getOrRefreshSpotifyToken() ?: return null
        return try {
            val q = URLEncoder.encode("track:$title artist:$artist", "UTF-8")
            val req = Request.Builder()
                .url("https://api.spotify.com/v1/search?q=$q&type=track&limit=1")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string().orEmpty())
                val item = root.optJSONObject("tracks")?.optJSONArray("items")?.optJSONObject(0) ?: return null
                // Spotify's public /v1/search endpoint only exposes audio `preview_url` (MP3)
                // and web page links (`open.spotify.com/track/...`), neither of which is a Canvas video stream.
                // Only accept an explicit video canvas URL if provided.
                val canvasVideoUrl = item.optString("canvas_url")
                    .ifBlank { item.optJSONObject("canvas")?.optString("url").orEmpty() }
                    .takeIf(::isPlayableCanvasVideoUrl) ?: return null
                CanvasAsset(
                    mediaId = mediaId,
                    videoUrl = canvasVideoUrl,
                    source = "Spotify Canvas",
                )
            }
        } catch (t: Throwable) {
            Timber.d(t, "Spotify Canvas lookup failed for %s", mediaId)
            null
        }
    }

    private fun isPlayableCanvasVideoUrl(rawUrl: String): Boolean {
        val url = rawUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        val lower = url.lowercase()
        // Reject Spotify HTML track pages and MP3 audio previews
        if (lower.contains("open.spotify.com/")) return false
        if (lower.contains("p.scdn.co/mp3-preview")) return false
        val pathOnly = lower.substringBefore('?')
        if (pathOnly.endsWith(".mp3") || pathOnly.endsWith(".html") || pathOnly.endsWith(".htm")) {
            return false
        }
        return pathOnly.endsWith(".mp4") ||
            pathOnly.endsWith(".webm") ||
            pathOnly.endsWith(".m3u8") ||
            lower.contains("canvaz.scdn.co/")
    }

    private fun getOrRefreshSpotifyToken(): String? {
        val now = System.currentTimeMillis()
        spotifyAccessToken?.let { tok ->
            if (now < spotifyTokenExpiryMs - 30_000L) return tok
        }
        return try {
            val rawAuth = "$spotifyClientId:$spotifyClientSecret".toByteArray(Charsets.UTF_8)
            val encoded = android.util.Base64.encodeToString(rawAuth, android.util.Base64.NO_WRAP)
            val req = Request.Builder()
                .url("https://accounts.spotify.com/api/token")
                .header("Authorization", "Basic $encoded")
                .post(FormBody.Builder().add("grant_type", "client_credentials").build())
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                val token = json.optString("access_token").takeIf { it.isNotBlank() } ?: return null
                val expiresIn = json.optLong("expires_in", 3600L)
                spotifyAccessToken = token
                spotifyTokenExpiryMs = now + expiresIn * 1000L
                token
            }
        } catch (t: Throwable) {
            Timber.w(t, "Spotify client-credentials token refresh failed")
            null
        }
    }
}
