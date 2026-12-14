package com.example.playback

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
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

data class DspSettings(
    val crossfadeSeconds: Float = 0f,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val skipSilenceEnabled: Boolean = false,
    val volumeNormalizationEnabled: Boolean = false,
    val normalizationGainMb: Int = 450,
) {
    val crossfadeDurationMs: Long
        get() = (crossfadeSeconds * 1000f).toLong().coerceIn(0L, 12_000L)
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
        DspSettings(
            crossfadeSeconds = prefs[KEY_CROSSFADE_SEC] ?: 0f,
            playbackSpeed = prefs[KEY_SPEED] ?: 1.0f,
            playbackPitch = prefs[KEY_PITCH] ?: 1.0f,
            skipSilenceEnabled = prefs[KEY_SKIP_SILENCE] ?: false,
            volumeNormalizationEnabled = prefs[KEY_VOLUME_NORM] ?: false,
            normalizationGainMb = prefs[KEY_NORM_GAIN_MB] ?: 450,
        )
    }

    suspend fun updateDspSettings(settings: DspSettings) {
        context.dspDataStore.edit { prefs ->
            prefs[KEY_CROSSFADE_SEC] = settings.crossfadeSeconds.coerceIn(0f, 12f)
            prefs[KEY_SPEED] = settings.playbackSpeed.coerceIn(0.5f, 2.0f)
            prefs[KEY_PITCH] = settings.playbackPitch.coerceIn(0.5f, 2.0f)
            prefs[KEY_SKIP_SILENCE] = settings.skipSilenceEnabled
            prefs[KEY_VOLUME_NORM] = settings.volumeNormalizationEnabled
            prefs[KEY_NORM_GAIN_MB] = settings.normalizationGainMb.coerceIn(0, 1200)
        }
    }

    companion object {
        private val KEY_CROSSFADE_SEC = floatPreferencesKey("crossfade_seconds")
        private val KEY_SPEED = floatPreferencesKey("playback_speed")
        private val KEY_PITCH = floatPreferencesKey("playback_pitch")
        private val KEY_SKIP_SILENCE = booleanPreferencesKey("skip_silence")
        private val KEY_VOLUME_NORM = booleanPreferencesKey("volume_normalization")
        private val KEY_NORM_GAIN_MB = intPreferencesKey("normalization_gain_mb")
    }
}
