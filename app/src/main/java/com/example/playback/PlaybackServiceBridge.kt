package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Coordinates lifecycle-safe binding between UI ViewModels and [PlayerServiceModern],
 * keeping a reactive [PlaybackUiState] stream and ensuring the Media3 service is started
 * and promoted to a foreground service on demand so background/screen-off playback never stops.
 */
object PlaybackServiceBridge {

    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    @Volatile
    var cachedLocalTracks: List<AudioTrack> = emptyList()

    private var activeEngine: DualPlayerCrossfadeController? = null
    private var collectJob: Job? = null
    private var connectJob: Job? = null
    private var mediaController: MediaController? = null
    private val pendingCommands = mutableListOf<(DualPlayerCrossfadeController) -> Unit>()

    fun ensureForegroundServiceStarted(context: Context) {
        val appContext = context.applicationContext
        val serviceIntent = Intent(appContext, PlayerServiceModern::class.java)
        try {
            ContextCompat.startForegroundService(appContext, serviceIntent)
        } catch (t: Throwable) {
            Timber.w(t, "startForegroundService failed; falling back to startService")
            runCatching { appContext.startService(serviceIntent) }
                .onFailure { Timber.e(it, "Failed to start PlayerServiceModern") }
        }
    }

    fun ensureConnected(context: Context) {
        val appContext = context.applicationContext
        val existing = mediaController
        if (existing != null && existing.isConnected) return
        if (existing != null && !existing.isConnected) {
            runCatching { existing.release() }
            mediaController = null
        }
        if (connectJob?.isActive == true) return
        connectJob = bridgeScope.launch {
            try {
                val token = SessionToken(appContext, ComponentName(appContext, PlayerServiceModern::class.java))
                val controller = MediaController.Builder(appContext, token)
                    .setListener(
                        object : MediaController.Listener {
                            override fun onDisconnected(controller: MediaController) {
                                if (mediaController === controller) {
                                    mediaController = null
                                }
                                Timber.d("MediaController disconnected from PlayerServiceModern")
                            }
                        },
                    )
                    .buildAsync()
                    .await()
                mediaController = controller
                Timber.d("Connected MediaController to PlayerServiceModern")
            } catch (t: Throwable) {
                mediaController = null
                Timber.w(t, "Falling back to foreground service start for PlayerServiceModern")
                ensureForegroundServiceStarted(appContext)
            }
        }
    }

    internal fun attachEngine(engine: DualPlayerCrossfadeController) {
        activeEngine = engine
        collectJob?.cancel()
        collectJob = bridgeScope.launch {
            engine.uiState.collectLatest { state ->
                _playbackState.value = state
            }
        }
        if (pendingCommands.isNotEmpty()) {
            val queued = pendingCommands.toList()
            pendingCommands.clear()
            queued.forEach { it(engine) }
        }
    }

    internal fun detachEngine(engine: DualPlayerCrossfadeController) {
        if (activeEngine === engine) {
            collectJob?.cancel()
            collectJob = null
            activeEngine = null
        }
    }

    fun dispatch(
        context: Context,
        promoteForeground: Boolean = true,
        action: (DualPlayerCrossfadeController) -> Unit,
    ) {
        val appContext = context.applicationContext
        if (promoteForeground) {
            ensureForegroundServiceStarted(appContext)
        }
        val engine = activeEngine
        if (engine != null) {
            action(engine)
        } else {
            pendingCommands += action
            ensureConnected(appContext)
        }
    }
}
