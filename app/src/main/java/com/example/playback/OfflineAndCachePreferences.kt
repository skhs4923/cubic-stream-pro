package com.example.playback

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.storagePrefsDataStore by preferencesDataStore(name = "cubic_storage_engine_prefs")

data class EngineStorageSettings(
    val offlineModeEnabled: Boolean = false,
    val maxPlaybackCacheMb: Int = 512,
    val videoModeEnabled: Boolean = false,
    val autoResumeOnNetworkRestore: Boolean = true,
    val autoplayEnabled: Boolean = true,
    val dataSaverEnabled: Boolean = false,
) {
    val maxPlaybackCacheBytes: Long
        get() = maxPlaybackCacheMb.toLong().coerceIn(64L, 4096L) * 1024L * 1024L
}

class OfflineAndCachePreferences(private val context: Context) {

    val settingsFlow: Flow<EngineStorageSettings> = context.storagePrefsDataStore.data.map { prefs ->
        EngineStorageSettings(
            offlineModeEnabled = prefs[KEY_OFFLINE_MODE] ?: false,
            maxPlaybackCacheMb = prefs[KEY_MAX_CACHE_MB] ?: 512,
            videoModeEnabled = prefs[KEY_VIDEO_MODE] ?: false,
            autoResumeOnNetworkRestore = prefs[KEY_AUTO_RESUME_NET] ?: true,
            autoplayEnabled = prefs[KEY_AUTOPLAY_ENABLED] ?: true,
            dataSaverEnabled = prefs[KEY_DATA_SAVER] ?: false,
        )
    }

    suspend fun updateSettings(settings: EngineStorageSettings) {
        context.storagePrefsDataStore.edit { prefs ->
            prefs[KEY_OFFLINE_MODE] = settings.offlineModeEnabled
            prefs[KEY_MAX_CACHE_MB] = settings.maxPlaybackCacheMb.coerceIn(64, 4096)
            prefs[KEY_VIDEO_MODE] = settings.videoModeEnabled
            prefs[KEY_AUTO_RESUME_NET] = settings.autoResumeOnNetworkRestore
            prefs[KEY_AUTOPLAY_ENABLED] = settings.autoplayEnabled
            prefs[KEY_DATA_SAVER] = settings.dataSaverEnabled
        }
    }

    companion object {
        private val KEY_OFFLINE_MODE = booleanPreferencesKey("offline_mode_enabled")
        private val KEY_MAX_CACHE_MB = intPreferencesKey("max_playback_cache_mb")
        private val KEY_VIDEO_MODE = booleanPreferencesKey("video_mode_enabled")
        private val KEY_AUTO_RESUME_NET = booleanPreferencesKey("auto_resume_network")
        private val KEY_AUTOPLAY_ENABLED = booleanPreferencesKey("autoplay_enabled")
        private val KEY_DATA_SAVER = booleanPreferencesKey("data_saver_enabled")
    }
}
