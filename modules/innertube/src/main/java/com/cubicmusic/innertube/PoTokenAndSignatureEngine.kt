package com.cubicmusic.innertube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

data class PoTokenBundle(
    val visitorData: String,
    val poToken: String?,
    val fetchedAtMs: Long = System.currentTimeMillis(),
) {
    fun isFresh(ttlMs: Long = 6L * 60L * 60L * 1000L): Boolean =
        (System.currentTimeMillis() - fetchedAtMs) < ttlMs
}

/**
 * Manages Innertube visitorData / PO-Token acquisition, signatureCipher parsing,
 * SAPISIDHASH cookie authentication headers, and HTTP stream reachability validation.
 */
class PoTokenAndSignatureEngine(
    private val httpClient: OkHttpClient,
    private val config: InnertubeConfig,
) {
    private val cachedBundles = ConcurrentHashMap<String, PoTokenBundle>()

    suspend fun getOrFetchPoTokenBundle(cacheKey: String = "default"): PoTokenBundle = withContext(Dispatchers.IO) {
        val existing = cachedBundles[cacheKey]
        if (existing != null && existing.isFresh()) {
            return@withContext existing
        }

        // 1. Optional custom PO-token provider configured via Secrets panel
        if (config.poTokenEndpoint.isNotBlank()) {
            val remote = fetchFromExternalPoTokenEndpoint(config.poTokenEndpoint)
            if (remote != null) {
                cachedBundles[cacheKey] = remote
                return@withContext remote
            }
        }

        // 2. Acquire fresh visitorData directly from Innertube visitor_id endpoint
        val visitorData = config.visitorData?.takeIf { it.isNotBlank() }
            ?: fetchVisitorDataFromInnertube()
            ?: DEFAULT_VISITOR_DATA

        val bundle = PoTokenBundle(
            visitorData = visitorData,
            poToken = null,
        )
        cachedBundles[cacheKey] = bundle
        bundle
    }

    private fun fetchFromExternalPoTokenEndpoint(endpoint: String): PoTokenBundle? {
        return try {
            val req = Request.Builder()
                .url(endpoint)
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val visitorData = json.optString("visitorData").ifBlank { DEFAULT_VISITOR_DATA }
                val poToken = json.optString("poToken").takeIf { it.isNotBlank() }
                PoTokenBundle(visitorData = visitorData, poToken = poToken)
            }
        } catch (t: Throwable) {
            Timber.w(t, "External PO-token endpoint failed; falling back to visitorData")
            null
        }
    }

    private fun fetchVisitorDataFromInnertube(): String? {
        return try {
            val payload = JSONObject().apply {
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB_REMIX")
                                put("clientVersion", InnertubeClientType.WEB_REMIX.clientVersion)
                                put("hl", "en")
                                put("gl", "US")
                            },
                        )
                    },
                )
            }
            val req = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string().orEmpty())
                root.optJSONObject("responseContext")
                    ?.optString("visitorData")
                    ?.takeIf { it.isNotBlank() }
            }
        } catch (t: Throwable) {
            Timber.w(t, "Unable to fetch visitorData from Innertube")
            null
        }
    }

    /**
     * Resolves a direct stream URL or decodes a `signatureCipher` / `cipher` query block,
     * appending `pot` (poToken) when available.
     */
    fun extractPlayableUrl(formatJson: JSONObject, poToken: String?): String? {
        val directUrl = formatJson.optString("url").takeIf { it.isNotBlank() }
        val resolvedUrl = if (directUrl != null) {
            directUrl
        } else {
            val cipher = formatJson.optString("signatureCipher")
                .ifBlank { formatJson.optString("cipher") }
            if (cipher.isBlank()) return null
            parseSignatureCipher(cipher) ?: return null
        }

        return if (!poToken.isNullOrBlank() && !resolvedUrl.contains("pot=")) {
            val sep = if (resolvedUrl.contains("?")) "&" else "?"
            "$resolvedUrl${sep}pot=${URLEncoder.encode(poToken, "UTF-8")}"
        } else {
            resolvedUrl
        }
    }

    private fun parseSignatureCipher(cipher: String): String? {
        val params = cipher.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            k to v
        }.toMap()

        val baseUrl = params["url"]?.takeIf { it.isNotBlank() } ?: return null
        val sig = params["s"]
        // Ciphered-only formats require JS signature deciphering; never append raw undeciphered `s`.
        if (!sig.isNullOrBlank()) return null

        return baseUrl
    }

    /**
     * Computes YouTube Music's `SAPISIDHASH` authorization header from the `SAPISID` or `__Secure-3PAPISID` cookie.
     */
    fun buildSapisidAuthorizationHeader(
        cookieHeader: String?,
        origin: String = "https://music.youtube.com",
    ): String? {
        if (cookieHeader.isNullOrBlank()) return null
        val cookies = cookieHeader.split(";").mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
        }.toMap()

        val sapisid = cookies["SAPISID"]
            ?: cookies["__Secure-3PAPISID"]
            ?: cookies["__Secure-1PAPISID"]
            ?: return null

        val timestampSec = System.currentTimeMillis() / 1000L
        val hashInput = "$timestampSec $sapisid $origin"
        val sha1Hex = MessageDigest.getInstance("SHA-1")
            .digest(hashInput.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        return "SAPISIDHASH ${timestampSec}_$sha1Hex"
    }

    /**
     * Lightweight byte-range probe returning the HTTP status code (`200`/`206` on success, `403` on forbidden, `0` on network error).
     */
    suspend fun probeStreamStatusCode(
        url: String,
        userAgent: String,
    ): Int = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Range", "bytes=0-1")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                resp.code
            }
        } catch (t: Throwable) {
            Timber.d(t, "Stream validation probe failed")
            0
        }
    }

    /**
     * Lightweight byte-range probe confirming the resolved audio URL is live and not 403/410-expired.
     */
    suspend fun validateStreamReachable(
        url: String,
        userAgent: String,
    ): Boolean {
        val code = probeStreamStatusCode(url, userAgent)
        return code == 200 || code == 206
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val DEFAULT_VISITOR_DATA = "CgtFQl9fWVRNVVNJQyjo6pK5BjIKCgJVUxIEGgAgSw%3D%3D"

        /**
         * Normalizes full YouTube URLs or raw IDs down to clean 11-char media IDs when possible.
         */
        fun normalizeMediaId(rawId: String): String {
            val trimmed = rawId.trim()
            if (trimmed.length == 11 && !trimmed.contains("/")) return trimmed
            val vParam = Regex("[?&]v=([A-Za-z0-9_-]{11})").find(trimmed)?.groupValues?.getOrNull(1)
            if (vParam != null) return vParam
            val shortUrl = Regex("youtu\\.be/([A-Za-z0-9_-]{11})").find(trimmed)?.groupValues?.getOrNull(1)
            if (shortUrl != null) return shortUrl
            return trimmed
        }
    }
}
