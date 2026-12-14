package com.example.playback

import android.content.Context
import com.cubicmusic.innertube.InnertubeClientType

/**
 * Persists the last Innertube streaming client that actually reached ExoPlayer `Player.STATE_READY`
 * (and any clients that returned HTTP 403, such as `IOS`) in SharedPreferences so cold launches
 * immediately pick the proven working client with zero startup fallback delay.
 */
class StreamClientPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLastWorkingClient(): InnertubeClientType? {
        val name = prefs.getString(KEY_LAST_WORKING_CLIENT, null) ?: return null
        return InnertubeClientType.entries.firstOrNull {
            it.clientName == name && it in InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER
        }
    }

    fun setLastWorkingClient(clientType: InnertubeClientType) {
        if (clientType !in InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER) return
        val updatedSkipped = getSkipped403Clients().toMutableSet().apply { remove(clientType) }
        prefs.edit()
            .putString(KEY_LAST_WORKING_CLIENT, clientType.clientName)
            .putStringSet(KEY_SKIPPED_403_CLIENTS, updatedSkipped.map { it.clientName }.toSet())
            .apply()
    }

    fun getSkipped403Clients(): Set<InnertubeClientType> {
        val raw = prefs.getStringSet(KEY_SKIPPED_403_CLIENTS, emptySet()).orEmpty()
        return raw.mapNotNull { name ->
            InnertubeClientType.entries.firstOrNull {
                it.clientName == name && it in InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER
            }
        }.toSet()
    }

    fun recordClientFailedWith403(clientType: InnertubeClientType) {
        if (clientType !in InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER) return
        val updatedSkipped = getSkipped403Clients().toMutableSet().apply { add(clientType) }
        val editor = prefs.edit()
            .putStringSet(KEY_SKIPPED_403_CLIENTS, updatedSkipped.map { it.clientName }.toSet())
        if (getLastWorkingClient() == clientType) {
            editor.remove(KEY_LAST_WORKING_CLIENT)
        }
        editor.apply()
    }

    companion object {
        private const val PREFS_NAME = "cubic_stream_client_prefs"
        private const val KEY_LAST_WORKING_CLIENT = "last_ready_stream_client"
        private const val KEY_SKIPPED_403_CLIENTS = "skipped_403_stream_clients"
    }
}
