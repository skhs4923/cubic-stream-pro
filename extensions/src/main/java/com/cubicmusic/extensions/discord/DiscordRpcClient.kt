package com.cubicmusic.extensions.discord

import com.cubicmusic.extensions.DiscordActivityPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit

sealed interface DiscordConnectionState {
    data object Disconnected : DiscordConnectionState
    data object Connecting : DiscordConnectionState
    data object Ready : DiscordConnectionState
    data class Reconnecting(val attempt: Int, val delayMs: Long) : DiscordConnectionState
    data class Error(val message: String) : DiscordConnectionState
}

/**
 * Discord Rich Presence WebSocket gateway client emitting "Listening to Cubic Music" activity updates.
 * Operates exclusively when the user provides a valid Discord token & enables Discord RPC in Settings.
 */
class DiscordRpcClient(
    applicationId: String = DEFAULT_APP_ID,
    okHttpClient: OkHttpClient? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient: OkHttpClient = okHttpClient ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Volatile
    private var activeApplicationId: String = applicationId.trim().ifBlank { DEFAULT_APP_ID }

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var isGatewayReady: Boolean = false

    @Volatile
    private var isManuallyDisconnected: Boolean = true

    @Volatile
    private var lastSequence: Int? = null

    @Volatile
    private var currentToken: String? = null

    @Volatile
    private var latestPayload: DiscordActivityPayload? = null

    @Volatile
    private var reconnectAttempt: Int = 0

    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null

    private val _connectionState = MutableStateFlow<DiscordConnectionState>(DiscordConnectionState.Disconnected)
    val connectionState: StateFlow<DiscordConnectionState> = _connectionState.asStateFlow()

    val isConnected: Boolean
        get() = _connectionState.value is DiscordConnectionState.Ready

    val currentApplicationId: String
        get() = activeApplicationId

    fun setApplicationId(appId: String?) {
        val cleaned = appId?.trim().orEmpty()
        activeApplicationId = cleaned.ifBlank { DEFAULT_APP_ID }
    }

    fun connect(userToken: String, appId: String? = null) {
        val cleanToken = userToken.trim()
        if (cleanToken.isEmpty()) {
            _connectionState.value = DiscordConnectionState.Error("Discord token cannot be blank")
            return
        }
        if (!appId.isNullOrBlank()) {
            setApplicationId(appId)
        }
        disconnect(resetState = false)
        isManuallyDisconnected = false
        currentToken = cleanToken
        reconnectAttempt = 0
        openGatewaySocket()
    }

    private fun openGatewaySocket() {
        val token = currentToken ?: return
        if (isManuallyDisconnected || token.isBlank()) return

        heartbeatJob?.cancel()
        heartbeatJob = null
        isGatewayReady = false
        _connectionState.value = DiscordConnectionState.Connecting

        val request = Request.Builder()
            .url(GATEWAY_URL)
            .build()

        activeWebSocket = httpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (webSocket !== activeWebSocket) return
                    handleGatewayEvent(webSocket, text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (webSocket !== activeWebSocket) return
                    Timber.w(t, "Discord RPC gateway connection failed")
                    heartbeatJob?.cancel()
                    activeWebSocket = null
                    isGatewayReady = false
                    if (!isManuallyDisconnected) {
                        scheduleReconnect(t.localizedMessage ?: "Gateway connection lost")
                    } else {
                        _connectionState.value = DiscordConnectionState.Disconnected
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (webSocket !== activeWebSocket) return
                    heartbeatJob?.cancel()
                    activeWebSocket = null
                    isGatewayReady = false
                    if (isManuallyDisconnected || code == 1000) {
                        _connectionState.value = DiscordConnectionState.Disconnected
                    } else if (code in FATAL_CLOSE_CODES) {
                        isManuallyDisconnected = true
                        currentToken = null
                        _connectionState.value = DiscordConnectionState.Error(
                            "Discord auth rejected (code $code${if (reason.isNotBlank()) ": $reason" else ""})",
                        )
                    } else {
                        scheduleReconnect("Closed ($code${if (reason.isNotBlank()) ": $reason" else ""})")
                    }
                }
            },
        )
    }

    private fun scheduleReconnect(reason: String) {
        if (isManuallyDisconnected || currentToken.isNullOrBlank()) return
        reconnectJob?.cancel()
        val nextAttempt = reconnectAttempt + 1
        if (nextAttempt > MAX_RECONNECT_ATTEMPTS) {
            _connectionState.value = DiscordConnectionState.Error("Reconnect failed: $reason")
            return
        }
        reconnectAttempt = nextAttempt
        val delayMs = (BASE_RECONNECT_DELAY_MS * (1L shl (nextAttempt - 1).coerceAtMost(5)))
            .coerceAtMost(MAX_RECONNECT_DELAY_MS)
        _connectionState.value = DiscordConnectionState.Reconnecting(nextAttempt, delayMs)
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!isManuallyDisconnected && !currentToken.isNullOrBlank()) {
                openGatewaySocket()
            }
        }
    }

    fun updateActivity(payload: DiscordActivityPayload) {
        latestPayload = payload
        val ws = activeWebSocket ?: return
        if (!isGatewayReady) return
        sendPresenceUpdate(ws, payload)
    }

    fun clearActivity() {
        latestPayload = null
        val ws = activeWebSocket ?: return
        if (!isGatewayReady) return
        val presence = JSONObject().apply {
            put("op", 3)
            put(
                "d",
                JSONObject().apply {
                    put("since", JSONObject.NULL)
                    put("activities", JSONArray())
                    put("status", "online")
                    put("afk", false)
                },
            )
        }
        ws.send(presence.toString())
    }

    fun disconnect() {
        disconnect(resetState = true)
    }

    private fun disconnect(resetState: Boolean) {
        isManuallyDisconnected = true
        reconnectJob?.cancel()
        reconnectJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        isGatewayReady = false
        val ws = activeWebSocket
        activeWebSocket = null
        runCatching { ws?.close(1000, "Cubic Music RPC disconnected") }
        currentToken = null
        lastSequence = null
        reconnectAttempt = 0
        if (resetState) {
            _connectionState.value = DiscordConnectionState.Disconnected
        }
    }

    private fun handleGatewayEvent(ws: WebSocket, raw: String) {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val op = json.optInt("op", -1)
        if (!json.isNull("s")) {
            lastSequence = json.optInt("s")
        }
        when (op) {
            10 -> {
                // HELLO -> start heartbeat and send IDENTIFY; wait for READY before sending presence
                val intervalMs = json.optJSONObject("d")?.optLong("heartbeat_interval", 41_250L) ?: 41_250L
                startHeartbeat(ws, intervalMs)
                currentToken?.let { sendIdentify(ws, it) }
            }
            0 -> {
                val eventName = json.optString("t")
                if (eventName == "READY") {
                    isGatewayReady = true
                    reconnectAttempt = 0
                    _connectionState.value = DiscordConnectionState.Ready
                    latestPayload?.let { sendPresenceUpdate(ws, it) }
                }
            }
            7 -> {
                // RECONNECT requested by gateway
                runCatching { ws.close(4000, "Gateway requested reconnect") }
            }
            9 -> {
                // INVALID_SESSION -> re-identify on fresh socket with backoff
                isGatewayReady = false
                runCatching { ws.close(4000, "Invalid session") }
            }
        }
    }

    private fun startHeartbeat(ws: WebSocket, intervalMs: Long) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(intervalMs)
                val hb = JSONObject().apply {
                    put("op", 1)
                    put("d", lastSequence ?: JSONObject.NULL)
                }
                ws.send(hb.toString())
            }
        }
    }

    private fun sendIdentify(ws: WebSocket, token: String) {
        val identify = JSONObject().apply {
            put("op", 2)
            put(
                "d",
                JSONObject().apply {
                    put("token", token)
                    put(
                        "properties",
                        JSONObject().apply {
                            put("os", "Android")
                            put("browser", "Cubic Music")
                            put("device", "Android")
                        },
                    )
                },
            )
        }
        ws.send(identify.toString())
    }

    private fun sendPresenceUpdate(ws: WebSocket, payload: DiscordActivityPayload) {
        if (payload.isPaused) {
            clearActivity()
            return
        }
        val activity = JSONObject().apply {
            put("name", "Cubic Music")
            put("type", 2) // Listening
            put("application_id", activeApplicationId.ifBlank { DEFAULT_APP_ID })
            put("details", payload.title)
            put("state", payload.artist)
            put(
                "timestamps",
                JSONObject().apply {
                    put("start", payload.startedAtEpochMs)
                    payload.endsAtEpochMs?.let { put("end", it) }
                },
            )
        }
        val frame = JSONObject().apply {
            put("op", 3)
            put(
                "d",
                JSONObject().apply {
                    put("since", JSONObject.NULL)
                    put("activities", JSONArray().put(activity))
                    put("status", "online")
                    put("afk", false)
                },
            )
        }
        ws.send(frame.toString())
    }

    companion object {
        private const val GATEWAY_URL = "wss://gateway.discord.gg/?v=10&encoding=json"
        const val DEFAULT_APP_ID = "1273700000000000000"
        private const val BASE_RECONNECT_DELAY_MS = 2_000L
        private const val MAX_RECONNECT_DELAY_MS = 60_000L
        private const val MAX_RECONNECT_ATTEMPTS = 6
        private val FATAL_CLOSE_CODES = setOf(4004, 4010, 4011, 4012, 4013, 4014)
    }
}
