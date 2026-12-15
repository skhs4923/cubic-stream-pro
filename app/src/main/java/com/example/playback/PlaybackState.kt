package com.example.playback

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.AudioTrack
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dspDataStore by preferencesDataStore(name = "cubic_dsp_preferences")

enum class RepeatModeState {
    OFF,
    ALL,
    ONE,
}

/**
 * 5-band Equalizer presets centered at 60Hz, 230Hz, 910Hz, 3.6kHz, and 14kHz (values in dB, -12..+12).
 */
enum class EqualizerPreset(
    val label: String,
    val bandLevelsDb: List<Float>,
    val defaultBassBoost: Int = 0,
) {
    FLAT("Flat", listOf(0f, 0f, 0f, 0f, 0f), defaultBassBoost = 0),
    BASS_BOOST("Bass Boost", listOf(6.5f, 4.0f, 0.5f, -0.5f, 0.5f), defaultBassBoost = 550),
    POP("Pop", listOf(-1.5f, 2.5f, 4.5f, 2.0f, -1.0f), defaultBassBoost = 150),
    ROCK("Rock", listOf(4.5f, 2.0f, -1.5f, 3.0f, 5.0f), defaultBassBoost = 250),
    JAZZ("Jazz", listOf(3.0f, 1.5f, -1.0f, 2.5f, 3.5f), defaultBassBoost = 150),
    ELECTRONIC("Electronic", listOf(5.5f, 3.0f, 0.0f, 2.5f, 4.5f), defaultBassBoost = 450),
    VOCAL("Vocal", listOf(-2.5f, 1.0f, 4.5f, 3.5f, 0.5f), defaultBassBoost = 0),
    CUSTOM("Custom", listOf(0f, 0f, 0f, 0f, 0f), defaultBassBoost = 0);

    companion object {
        val BAND_LABELS: List<String> = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
        val BAND_CENTER_HZ: List<Int> = listOf(60, 230, 910, 3_600, 14_000)

        fun normalizeBands(raw: List<Float>): List<Float> {
            return List(5) { idx -> raw.getOrElse(idx) { 0f }.coerceIn(-12f, 12f) }
        }
    }
}

data class DspSettings(
    val crossfadeSeconds: Float = 0f,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val skipSilenceEnabled: Boolean = false,
    val volumeNormalizationEnabled: Boolean = false,
    val normalizationGainMb: Int = 450,
    val equalizerEnabled: Boolean = false,
    val equalizerPreset: EqualizerPreset = EqualizerPreset.FLAT,
    val eqBandLevelsDb: List<Float> = EqualizerPreset.FLAT.bandLevelsDb,
    val bassBoostStrength: Int = 0, // 0..1000
) {
    val crossfadeDurationMs: Long
        get() = (crossfadeSeconds * 1000f).toLong().coerceIn(0L, 12_000L)

    val normalizedEqBands: List<Float>
        get() = EqualizerPreset.normalizeBands(eqBandLevelsDb)

    val clampedBassBoostStrength: Int
        get() = bassBoostStrength.coerceIn(0, 1000)

    companion object {
        const val MIN_SPEED: Float = 0.5f
        const val MAX_SPEED: Float = 3.0f
        val SPEED_PRESETS: List<Float> = listOf(0.5f, 0.8f, 1.0f, 1.2f, 1.5f, 2.0f, 2.5f, 3.0f)
    }
}

data class PlaybackErrorState(
    val mediaId: String,
    val message: String,
    val recoveryAttempt: Int,
    val canRetry: Boolean = true,
)

data class PlaybackUiState(
    val currentTrack: AudioTrack? = null,
    val queue: List<AudioTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isCrossfading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val smartShuffleEnabled: Boolean = false,
    val autoplayEnabled: Boolean = true,
    val isFetchingAutoplay: Boolean = false,
    val repeatMode: RepeatModeState = RepeatModeState.OFF,
    val dspSettings: DspSettings = DspSettings(),
    val sleepTimerRemainingMs: Long? = null,
    val sleepTimerEndOfTrack: Boolean = false,
    val activeDeckLabel: String = "Deck A",
    val audioSessionId: Int = 0,
    val offlineModeEnabled: Boolean = false,
    val videoModeEnabled: Boolean = false,
    val awaitingNetworkResume: Boolean = false,
    val error: PlaybackErrorState? = null,
) {
    val isSleepTimerActive: Boolean
        get() = sleepTimerEndOfTrack || (sleepTimerRemainingMs != null && sleepTimerRemainingMs > 0L)
}

class DspPreferencesRepository(private val context: Context) {

    val dspSettingsFlow: Flow<DspSettings> = context.dspDataStore.data.map { prefs ->
        val presetName = prefs[KEY_EQ_PRESET]
        val preset = EqualizerPreset.entries.firstOrNull { it.name == presetName } ?: EqualizerPreset.FLAT
        val parsedBands = prefs[KEY_EQ_BANDS]
            ?.split(',')
            ?.mapNotNull { it.trim().toFloatOrNull() }
            ?.takeIf { it.size == 5 }
            ?.let(EqualizerPreset::normalizeBands)
            ?: preset.bandLevelsDb

        DspSettings(
            crossfadeSeconds = prefs[KEY_CROSSFADE_SEC] ?: 0f,
            playbackSpeed = prefs[KEY_SPEED] ?: 1.0f,
            playbackPitch = prefs[KEY_PITCH] ?: 1.0f,
            skipSilenceEnabled = prefs[KEY_SKIP_SILENCE] ?: false,
            volumeNormalizationEnabled = prefs[KEY_VOLUME_NORM] ?: false,
            normalizationGainMb = prefs[KEY_NORM_GAIN_MB] ?: 450,
            equalizerEnabled = prefs[KEY_EQ_ENABLED] ?: false,
            equalizerPreset = preset,
            eqBandLevelsDb = parsedBands,
            bassBoostStrength = (prefs[KEY_BASS_BOOST] ?: 0).coerceIn(0, 1000),
        )
    }

    suspend fun updateDspSettings(settings: DspSettings) {
        val normalizedBands = settings.normalizedEqBands
        context.dspDataStore.edit { prefs ->
            prefs[KEY_CROSSFADE_SEC] = settings.crossfadeSeconds.coerceIn(0f, 12f)
            prefs[KEY_SPEED] = settings.playbackSpeed.coerceIn(DspSettings.MIN_SPEED, DspSettings.MAX_SPEED)
            prefs[KEY_PITCH] = settings.playbackPitch.coerceIn(0.5f, 2.0f)
            prefs[KEY_SKIP_SILENCE] = settings.skipSilenceEnabled
            prefs[KEY_VOLUME_NORM] = settings.volumeNormalizationEnabled
            prefs[KEY_NORM_GAIN_MB] = settings.normalizationGainMb.coerceIn(0, 1200)
            prefs[KEY_EQ_ENABLED] = settings.equalizerEnabled
            prefs[KEY_EQ_PRESET] = settings.equalizerPreset.name
            prefs[KEY_EQ_BANDS] = normalizedBands.joinToString(",")
            prefs[KEY_BASS_BOOST] = settings.clampedBassBoostStrength
        }
    }

    companion object {
        private val KEY_CROSSFADE_SEC = floatPreferencesKey("crossfade_seconds")
        private val KEY_SPEED = floatPreferencesKey("playback_speed")
        private val KEY_PITCH = floatPreferencesKey("playback_pitch")
        private val KEY_SKIP_SILENCE = booleanPreferencesKey("skip_silence")
        private val KEY_VOLUME_NORM = booleanPreferencesKey("volume_normalization")
        private val KEY_NORM_GAIN_MB = intPreferencesKey("normalization_gain_mb")
        private val KEY_EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        private val KEY_EQ_PRESET = stringPreferencesKey("eq_preset")
        private val KEY_EQ_BANDS = stringPreferencesKey("eq_bands_db")
        private val KEY_BASS_BOOST = intPreferencesKey("bass_boost_strength")
    }
}
