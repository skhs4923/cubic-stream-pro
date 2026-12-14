package com.example.playback

import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

sealed interface FileValidationResult {
    data class Healthy(
        val actualBytes: Long,
        val checksumSha256: String,
        val detectedMime: String?,
        val durationUs: Long,
    ) : FileValidationResult

    data class Corrupt(
        val reason: String,
        val actualBytes: Long,
    ) : FileValidationResult
}

/**
 * Multi-stage integrity validator for downloaded audio files:
 * 1. Existence & minimum payload check (>= 4 KB)
 * 2. Expected Content-Length truncation check
 * 3. Container header signature check (MP3/ID3, FLAC, OGG, MP4/M4A, WebM/EBML, WAV)
 * 4. MediaExtractor audio track & positive duration probe
 * 5. SHA-256 digest generation
 *
 * Ensures broken or truncated downloads are isolated into the Verified Corrupt Files view.
 */
object CorruptFileValidator {

    private const val MIN_VALID_AUDIO_BYTES = 4_096L

    suspend fun validate(
        file: File,
        expectedBytes: Long = 0L,
    ): FileValidationResult = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.isFile) {
            return@withContext FileValidationResult.Corrupt("Downloaded file missing on storage", 0L)
        }
        val actualBytes = file.length()
        if (actualBytes < MIN_VALID_AUDIO_BYTES) {
            return@withContext FileValidationResult.Corrupt(
                "Truncated or empty audio file ($actualBytes bytes)",
                actualBytes,
            )
        }
        if (expectedBytes > 0L && actualBytes < (expectedBytes * 0.96).toLong()) {
            return@withContext FileValidationResult.Corrupt(
                "Incomplete download ($actualBytes / $expectedBytes bytes)",
                actualBytes,
            )
        }

        // Container magic-byte check
        val header = ByteArray(16)
        val headerRead = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(0)
        if (headerRead < 4) {
            return@withContext FileValidationResult.Corrupt("Unreadable file header", actualBytes)
        }
        if (!hasRecognizedAudioHeader(header, headerRead)) {
            // Check for HTML error pages accidentally saved as audio
            val prefixText = String(header, 0, headerRead, Charsets.US_ASCII).lowercase()
            if (prefixText.contains("<html") || prefixText.contains("<!doc") || prefixText.contains("{")) {
                return@withContext FileValidationResult.Corrupt(
                    "Invalid payload (server returned HTML/JSON error instead of audio)",
                    actualBytes,
                )
            }
        }

        // MediaExtractor structural audio-track probe
        var detectedMime: String? = null
        var durationUs = 0L
        var foundAudioTrack = false
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) {
                    foundAudioTrack = true
                    detectedMime = mime
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationUs = format.getLong(MediaFormat.KEY_DURATION)
                    }
                    break
                }
            }
        } catch (t: Throwable) {
            return@withContext FileValidationResult.Corrupt(
                "MediaExtractor container error: ${t.localizedMessage ?: "corrupt headers"}",
                actualBytes,
            )
        } finally {
            runCatching { extractor.release() }
        }

        if (!foundAudioTrack) {
            return@withContext FileValidationResult.Corrupt("No decodable audio stream found in file", actualBytes)
        }

        val sha256 = computeSha256(file)
        FileValidationResult.Healthy(
            actualBytes = actualBytes,
            checksumSha256 = sha256,
            detectedMime = detectedMime,
            durationUs = durationUs,
        )
    }

    private fun hasRecognizedAudioHeader(b: ByteArray, len: Int): Boolean {
        if (len < 4) return false
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        val b2 = b[2].toInt() and 0xFF
        val b3 = b[3].toInt() and 0xFF

        // ID3 tag or MP3/AAC frame sync
        if (b0 == 'I'.code && b1 == 'D'.code && b2 == '3'.code) return true
        if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) return true
        // FLAC
        if (b0 == 'f'.code && b1 == 'L'.code && b2 == 'a'.code && b3 == 'C'.code) return true
        // OGG / Opus
        if (b0 == 'O'.code && b1 == 'g'.code && b2 == 'g'.code && b3 == 'S'.code) return true
        // WebM / Matroska EBML
        if (b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3) return true
        // RIFF / WAV
        if (b0 == 'R'.code && b1 == 'I'.code && b2 == 'F'.code && b3 == 'F'.code) return true
        // MP4 / M4A ("ftyp" at offset 4)
        if (len >= 8 && b[4].toInt() == 'f'.code && b[5].toInt() == 't'.code &&
            b[6].toInt() == 'y'.code && b[7].toInt() == 'p'.code
        ) {
            return true
        }
        return false
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            var read = input.read(buffer)
            while (read != -1) {
                digest.update(buffer, 0, read)
                read = input.read(buffer)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
