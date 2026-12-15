package com.example.playback

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.Visualizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Lifecycle-managed real-time audio FFT visualizer helper.
 *
 * Strictly checks both runtime [Manifest.permission.RECORD_AUDIO] AND AudioFlinger
 * effect capability via [AudioEffect.queryEffects] BEFORE ever invoking the native
 * [Visualizer] constructor so Android never emits native `E/AudioEffect` or
 * `E/Visualizer-JAVA: Error code -3` errors on emulators or devices without mic consent.
 *
 * Always pair with Compose `DisposableEffect` so [release] frees native AudioFX resources cleanly.
 */
class VisualizerHelper(
    private val bandCount: Int = 24,
) {
    private var visualizer: Visualizer? = null
    private var attachedSessionId: Int = -1

    @Volatile
    private var hardwareUnsupported: Boolean = false

    private val _bands = MutableStateFlow(FloatArray(bandCount) { 0.08f })
    val bands: StateFlow<FloatArray> = _bands.asStateFlow()

    private val _isHardwareActive = MutableStateFlow(false)
    val isHardwareActive: StateFlow<Boolean> = _isHardwareActive.asStateFlow()

    val isHardwareCaptureActive: Boolean
        get() = visualizer != null

    /**
     * Safely attaches hardware FFT capture ONLY if:
     * 1. [audioSessionId] is a valid non-zero session ID
     * 2. [Manifest.permission.RECORD_AUDIO] has been granted at runtime
     * 3. The device's AudioFlinger advertises [AudioEffect.EFFECT_TYPE_VISUALIZER]
     * 4. No previous native init failure has marked hardware capture unsupported
     */
    fun attach(context: Context, audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == attachedSessionId || hardwareUnsupported) {
            return
        }

        val hasRecordPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasRecordPermission) {
            // Never construct native Visualizer without RECORD_AUDIO; avoids Error code -3 in JNI/AudioFlinger.
            _isHardwareActive.value = false
            return
        }

        val effectSupported = isVisualizerEffectAvailable()
        if (effectSupported == false) {
            hardwareUnsupported = true
            _isHardwareActive.value = false
            Timber.d("AudioFlinger does not expose Visualizer effect; using reactive visual engine")
            return
        }
        if (effectSupported == null) {
            // Transient AudioEffect query failure — retry on next attach instead of permanently disabling
            _isHardwareActive.value = false
            return
        }

        release()
        try {
            val instance = Visualizer(audioSessionId).apply {
                val range = Visualizer.getCaptureSizeRange()
                val desiredSize = if (range.size >= 2) range[1].coerceAtMost(512) else 256
                captureSize = desiredSize
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            visualizer: Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int,
                        ) = Unit

                        override fun onFftDataCapture(
                            visualizer: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int,
                        ) {
                            if (fft == null || fft.size < 4) return
                            _bands.value = computeNormalizedBands(fft, bandCount)
                        }
                    },
                    (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(1000),
                    false,
                    true,
                )
                enabled = true
            }
            visualizer = instance
            attachedSessionId = audioSessionId
            _isHardwareActive.value = true
            Timber.d("VisualizerHelper attached to audioSessionId=%d", audioSessionId)
        } catch (t: Throwable) {
            // Do not permanently disable hardware capture on transient session/state exceptions
            Timber.d(t, "Hardware Visualizer temporarily unavailable for session %d; using reactive visual engine", audioSessionId)
            release()
        }
    }

    fun release() {
        runCatching {
            visualizer?.enabled = false
            visualizer?.release()
        }
        visualizer = null
        attachedSessionId = -1
        _isHardwareActive.value = false
        _bands.value = FloatArray(bandCount) { 0.08f }
    }

    private fun isVisualizerEffectAvailable(): Boolean? {
        return runCatching {
            val effects = AudioEffect.queryEffects() ?: return null
            effects.any { it.type == VISUALIZER_EFFECT_UUID }
        }.getOrNull()
    }

    companion object {
        // Standard Android AudioEffect EFFECT_TYPE_VISUALIZER UUID
        private val VISUALIZER_EFFECT_UUID: UUID =
            UUID.fromString("e46b26a0-dddd-11db-8afd-0002a5d5c51b")
    }

    private fun computeNormalizedBands(fft: ByteArray, count: Int): FloatArray {
        val bins = fft.size / 2
        val result = FloatArray(count)
        val step = (bins / count).coerceAtLeast(1)
        for (i in 0 until count) {
            var sum = 0f
            val start = i * step
            val end = (start + step).coerceAtMost(bins)
            for (k in start until end) {
                val re = fft[2 * k].toDouble()
                val im = fft[2 * k + 1].toDouble()
                val mag = hypot(re, im)
                sum += ln(1.0 + mag).toFloat()
            }
            val avg = if (end > start) sum / (end - start) else 0f
            result[i] = (avg / 4.8f).coerceIn(0.06f, 1.0f)
        }
        return result
    }
}
