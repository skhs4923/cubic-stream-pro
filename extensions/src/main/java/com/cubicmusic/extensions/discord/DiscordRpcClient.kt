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

/**
 * Discord Rich Presence WebSocket gateway client emitting "Listening to Cubic Music" activity updates.
 * Operates exclusively when the user provides a valid Discord token & enables Discord RPC in Settings.
 */
class DiscordRpcClient(
    applicationId: String = DEFAULT_APP_ID,
    okHttpClient: OkHttpClient? = null,
) {
    @Volatile
    private var configuredApplicationId: String = applicationId.trim().ifBlank { DEFAULT_APP_ID }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient: OkHttpClient = okHttpClient ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var lastSequence: Int? = null

    @Volatile
    private var currentToken: String? = null

    @Volatile
    private var latestPayload: DiscordActivityPayload? = null

    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null

    @Volatile
    private var isReady: Boolean = false

    @Volatile
    private var manualDisconnect: Boolean = false

    @Volatile
    private var reconnectAttempt: Int = 0

    private val _connectionState = MutableStateFlow(false)
    val connectionState: StateFlow<Boolean> = _connectionState.asStateFlow()

    @Volatile
    var onStateChanged: ((Boolean) -> Unit)? = null

    val isConnected: Boolean
        get() = webSocket != null && isReady

    fun setApplicationId(appId: String) {
        val clean = appId.trim()
        if (clean.isNotEmpty()) {
            configuredApplicationId = clean
        }
    }

    fun connect(userToken: String, appId: String? = null) {
        val cleanToken = userToken.trim()
        if (cleanToken.isEmpty()) return
        appId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            configuredApplicationId = it
        }
        disconnect()
        manualDisconnect = false
        reconnectAttempt = 0
        currentToken = cleanToken
        openSocket()
    }

    private fun openSocket() {
        val request = Request.Builder()
            .url(GATEWAY_URL)
            .build()

        webSocket = httpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleGatewayEvent(webSocket, text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Timber.w(t, "Discord RPC gateway connection failed")
                    heartbeatJob?.cancel()
                    isReady = false
                    this@DiscordRpcClient.webSocket = null
                    updateConnectionState(false)
                    scheduleReconnect()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    heartbeatJob?.cancel()
                    isReady = false
                    this@DiscordRpcClient.webSocket = null
                    updateConnectionState(false)
                    if (code != 1000) {
                        scheduleReconnect()
                    }
                }
            },
        )
    }

    private fun scheduleReconnect() {
        val token = currentToken
        if (manualDisconnect || token.isNullOrBlank()) return
        reconnectJob?.cancel()
        val attempt = (++reconnectAttempt).coerceAtMost(5)
        val backoffMs = (2_000L shl (attempt - 1)).coerceAtMost(32_000L)
        reconnectJob = scope.launch {
            delay(backoffMs)
            if (!manualDisconnect && currentToken == token && webSocket == null) {
                openSocket()
            }
        }
    }

    fun updateActivity(payload: DiscordActivityPayload) {
        latestPayload = payload
        val ws = webSocket ?: return
        sendPresenceUpdate(ws, payload)
    }

    fun clearActivity() {
        latestPayload = null
        val ws = webSocket ?: return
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
        manualDisconnect = true
        reconnectJob?.cancel()
        reconnectJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        isReady = false
        runCatching { webSocket?.close(1000, "Cubic Music RPC disconnected") }
        webSocket = null
        currentToken = null
        updateConnectionState(false)
    }

    private fun updateConnectionState(connected: Boolean) {
        if (_connectionState.value != connected) {
            _connectionState.value = connected
            onStateChanged?.invoke(connected)
        }
    }

    private fun handleGatewayEvent(ws: WebSocket, raw: String) {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val op = json.optInt("op", -1)
        if (!json.isNull("s")) {
            lastSequence = json.optInt("s")
        }
        if (op == 10) {
            // HELLO -> start heartbeat and send IDENTIFY; wait for READY before sending presence
            val intervalMs = json.optJSONObject("d")?.optLong("heartbeat_interval", 41_250L) ?: 41_250L
            startHeartbeat(ws, intervalMs)
            currentToken?.let { sendIdentify(ws, it) }
        } else if (op == 0 && json.optString("t") == "READY") {
            isReady = true
            reconnectAttempt = 0
            updateConnectionState(true)
            latestPayload?.let { sendPresenceUpdate(ws, it) }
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
            put("application_id", configuredApplicationId.ifBlank { DEFAULT_APP_ID })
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
        private const val DEFAULT_APP_ID = "1273700000000000000"
    }
}
