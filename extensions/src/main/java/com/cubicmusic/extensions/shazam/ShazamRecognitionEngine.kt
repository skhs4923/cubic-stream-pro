package com.cubicmusic.extensions.shazam

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

sealed interface ShazamMatchResult {
    data class Matched(
        val title: String,
        val artist: String,
        val album: String?,
        val artworkUrl: String?,
        val searchQuery: String,
    ) : ShazamMatchResult

    data class NoMatch(val reason: String) : ShazamMatchResult
    data class Error(val reason: String) : ShazamMatchResult
}

/**
 * Shazam-style microphone acoustic recognition engine.
 * Requires runtime `Manifest.permission.RECORD_AUDIO` granted by caller prior to [listenAndIdentify].
 */
class ShazamRecognitionEngine(
    okHttpClient: OkHttpClient? = null,
) {
    private val httpClient: OkHttpClient = okHttpClient ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    @SuppressLint("MissingPermission")
    suspend fun listenAndIdentify(
        sampleDurationMs: Int = 4_500,
        onAmplitudeUpdate: (Float) -> Unit = {},
    ): ShazamMatchResult = withContext(Dispatchers.IO) {
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            return@withContext ShazamMatchResult.Error("Microphone audio capture unavailable on this device")
        }

        val totalSamples = (sampleRate * (sampleDurationMs / 1000.0)).toInt()
        val captured = ShortArray(totalSamples)
        var offset = 0

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2,
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext ShazamMatchResult.Error("Unable to initialize microphone recorder")
        }

        try {
            recorder.startRecording()
            val chunk = ShortArray(1024)
            while (offset < totalSamples) {
                val read = recorder.read(chunk, 0, minOf(chunk.size, totalSamples - offset))
                if (read > 0) {
                    System.arraycopy(chunk, 0, captured, offset, read)
                    offset += read
                    var peak = 0
                    for (i in 0 until read) {
                        val absVal = kotlin.math.abs(chunk[i].toInt())
                        if (absVal > peak) peak = absVal
                    }
                    onAmplitudeUpdate((peak / 32_768f).coerceIn(0f, 1f))
                } else {
                    break
                }
            }
        } catch (se: SecurityException) {
            return@withContext ShazamMatchResult.Error("Microphone permission denied")
        } catch (t: Throwable) {
            return@withContext ShazamMatchResult.Error(t.localizedMessage ?: "Audio capture error")
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }

        if (offset < sampleRate) {
            return@withContext ShazamMatchResult.NoMatch("Audio clip too short to fingerprint")
        }

        val signatureUri = buildSpectralSignatureDataUri(captured, offset, sampleRate)
        queryShazamDiscoveryEndpoint(signatureUri, sampleDurationMs)
    }

    /**
     * Generates a compact spectral-peak signature payload from captured 16kHz PCM audio frames.
     */
    private fun buildSpectralSignatureDataUri(samples: ShortArray, count: Int, sampleRate: Int): String {
        val windowSize = 256
        val frameCount = (count / windowSize).coerceAtMost(96)
        val peakBytes = ByteBuffer.allocate(frameCount * 8).order(ByteOrder.LITTLE_ENDIAN)

        for (frame in 0 until frameCount) {
            val base = frame * windowSize
            var bestBin = 1
            var bestMag = 0.0
            // Compute compact DFT energy across musically salient 250Hz..4000Hz bins
            for (bin in 4..64 step 2) {
                var re = 0.0
                var im = 0.0
                val freq = 2.0 * PI * bin / windowSize
                for (n in 0 until windowSize step 2) {
                    val sample = samples[base + n].toDouble() / 32768.0
                    re += sample * cos(freq * n)
                    im -= sample * sin(freq * n)
                }
                val mag = hypot(re, im)
                if (mag > bestMag) {
                    bestMag = mag
                    bestBin = bin
                }
            }
            val freqHz = ((bestBin.toFloat() * sampleRate) / windowSize).toInt()
            peakBytes.putInt(frame * 16)
            peakBytes.putShort(freqHz.toShort())
            peakBytes.putShort((bestMag * 1000).toInt().coerceIn(0, 32767).toShort())
        }

        val b64 = android.util.Base64.encodeToString(peakBytes.array(), android.util.Base64.NO_WRAP)
        return "data:audio/vnd.shazam.sig;base64,$b64"
    }

    private fun queryShazamDiscoveryEndpoint(signatureUri: String, sampleMs: Int): ShazamMatchResult {
        return try {
            val uuid1 = UUID.randomUUID().toString().uppercase()
            val uuid2 = UUID.randomUUID().toString().uppercase()
            val url = "https://amp.shazam.com/discovery/v5/en/US/android/-/tag/$uuid1/$uuid2" +
                "?sync=true&webv3=true&sampling=true&connected=&shazamapiversion=v3&sharehub=true&video=v3"

            val payload = JSONObject().apply {
                put(
                    "signature",
                    JSONObject().apply {
                        put("samplems", sampleMs)
                        put("timestamp", System.currentTimeMillis())
                        put("uri", signatureUri)
                    },
                )
                put("timestamp", System.currentTimeMillis())
                put("timezone", "America/Los_Angeles")
            }

            val req = Request.Builder()
                .url(url)
                .header("Content-Type", "application/json")
                .header("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8)")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return ShazamMatchResult.NoMatch("No matching track recognized (HTTP ${resp.code})")
                }
                val root = JSONObject(resp.body?.string().orEmpty())
                val track = root.optJSONObject("track")
                    ?: return ShazamMatchResult.NoMatch("Could not identify any song in the audio clip")

                val title = track.optString("title").takeIf { it.isNotBlank() }
                    ?: return ShazamMatchResult.NoMatch("Unrecognized audio clip")
                val artist = track.optString("subtitle").ifBlank { "Unknown Artist" }
                val cover = track.optJSONObject("images")?.optString("coverarthq")
                    ?.takeIf { it.isNotBlank() }
                    ?: track.optJSONObject("images")?.optString("coverart")?.takeIf { it.isNotBlank() }

                ShazamMatchResult.Matched(
                    title = title,
                    artist = artist,
                    album = null,
                    artworkUrl = cover,
                    searchQuery = "$title $artist",
                )
            }
        } catch (t: Throwable) {
            Timber.w(t, "Shazam acoustic recognition request failed")
            ShazamMatchResult.Error(t.localizedMessage ?: "Network error during music recognition")
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
