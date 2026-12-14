package com.cubicmusic.innertube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import timber.log.Timber
import java.io.IOException

/**
 * Final direct-stream fallback using NewPipeExtractor (`ServiceList.YouTube`).
 * Uses a single consistent OkHttp [Downloader] and returns both the extracted audio stream URL
 * and the exact matching [USER_AGENT] so ExoPlayer's HTTP requests never mismatch headers.
 */
class NewPipeStreamFallback(
    private val httpClient: OkHttpClient,
) {
    private fun ensureInitialized() {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return
            NewPipe.init(OkHttpNewPipeDownloader(httpClient), Localization("en", "US"))
            initialized = true
        }
    }

    suspend fun extractBestAudioStream(
        videoId: String,
        poTokenEngine: PoTokenAndSignatureEngine,
        validateReachability: Boolean = true,
    ): StreamSourceCandidate? = withContext(Dispatchers.IO) {
        try {
            ensureInitialized()
            val watchUrl = "https://www.youtube.com/watch?v=$videoId"
            val extractor = ServiceList.YouTube.getStreamExtractor(watchUrl)
            extractor.fetchPage()

            val streams = extractor.audioStreams.orEmpty()
                .filter { !it.content.isNullOrBlank() }
                .sortedWith(
                    compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                        val fmt = it.format?.mimeType.orEmpty().lowercase()
                        if (fmt.contains("mp4") || fmt.contains("m4a") || fmt.contains("webm")) 1 else 0
                    }.thenByDescending { it.averageBitrate },
                )

            for (stream in streams) {
                val url = stream.content.takeIf { it.startsWith("http") } ?: continue
                if (!validateReachability || poTokenEngine.validateStreamReachable(url, USER_AGENT)) {
                    val mime = stream.format?.mimeType?.takeIf { it.isNotBlank() } ?: "audio/mp4"
                    val bitrateBps = (stream.averageBitrate.coerceAtLeast(128)) * 1000
                    Timber.i(
                        "NewPipeExtractor resolved %s (%d kbps, %s)",
                        videoId,
                        bitrateBps / 1000,
                        mime,
                    )
                    return@withContext StreamSourceCandidate(
                        mediaId = videoId,
                        streamUrl = url,
                        mimeType = mime,
                        bitrateBps = bitrateBps,
                        clientType = InnertubeClientType.NEWPIPE_EXTRACTOR,
                        expiresAtEpochMs = System.currentTimeMillis() + 5L * 60L * 60L * 1000L,
                        userAgent = USER_AGENT,
                    )
                }
            }
            null
        } catch (t: Throwable) {
            Timber.w(t, "NewPipeExtractor fallback failed for %s: %s", videoId, t.message)
            null
        }
    }

    private class OkHttpNewPipeDownloader(
        private val client: OkHttpClient,
    ) : Downloader() {

        @Throws(IOException::class, ReCaptchaException::class)
        override fun execute(request: Request): Response {
            val httpMethod = request.httpMethod()
            val url = request.url()
            val headers = request.headers()
            val dataToSend = request.dataToSend()

            val headersBuilder = Headers.Builder()
            var hasUserAgent = false
            for ((headerName, headerValues) in headers) {
                if (headerName.equals("User-Agent", ignoreCase = true)) {
                    hasUserAgent = true
                }
                for (value in headerValues) {
                    headersBuilder.add(headerName, value)
                }
            }
            if (!hasUserAgent) {
                headersBuilder.add("User-Agent", USER_AGENT)
            }

            val reqBuilder = okhttp3.Request.Builder()
                .url(url)
                .headers(headersBuilder.build())

            val contentType = headers["Content-Type"]?.firstOrNull()?.toMediaTypeOrNull()
            when (httpMethod.uppercase()) {
                "GET" -> reqBuilder.get()
                "HEAD" -> reqBuilder.head()
                "POST" -> reqBuilder.post((dataToSend ?: ByteArray(0)).toRequestBody(contentType))
                else -> {
                    val body = dataToSend?.toRequestBody(contentType)
                    reqBuilder.method(httpMethod, body)
                }
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", url)
                }
                val bodyStr = resp.body?.string().orEmpty()
                val latestUrl = resp.request.url.toString()
                return Response(
                    resp.code,
                    resp.message,
                    resp.headers.toMultimap(),
                    bodyStr,
                    latestUrl,
                )
            }
        }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

        private val initLock = Any()

        @Volatile
        private var initialized = false
    }
}
