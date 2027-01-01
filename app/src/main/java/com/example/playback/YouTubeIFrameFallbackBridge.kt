package com.example.playback

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cubicmusic.innertube.PoTokenAndSignatureEngine
import com.example.data.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

enum class YouTubePlaybackMode {
    IFRAME_EMBED,
    DIRECT_WATCH,
}

data class YouTubeIFrameState(
    val isActive: Boolean = false,
    val videoId: String? = null,
    val track: AudioTrack? = null,
    val queue: List<AudioTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackRate: Float = 1.0f,
    val shuffleEnabled: Boolean = false,
    val smartShuffleEnabled: Boolean = false,
    val autoplayEnabled: Boolean = true,
    val repeatMode: RepeatModeState = RepeatModeState.OFF,
    val playbackMode: YouTubePlaybackMode = YouTubePlaybackMode.IFRAME_EMBED,
    val errorMessage: String? = null,
)

/**
 * Dual-mode official YouTube WebView audio playback bridge:
 *
 * 1. **Tier A — Official YouTube IFrame Player API (`IFRAME_EMBED`)**:
 *    Uses the real app package HTTPS origin (`https://<packageName>/`), third-party cookies,
 *    and `strict-origin-when-cross-origin` referrer policy to satisfy YouTube's embedder
 *    identity verification (fixes Error 152 / 153).
 *
 * 2. **Tier B — First-Party Mobile Watch Mode (`DIRECT_WATCH` on `https://m.youtube.com/watch?v={id}`)**:
 *    If any label disables third-party embedding or the WebView hits Error 101/150/152/153,
 *    automatically switches the exact same original official `videoId` to first-party
 *    `m.youtube.com/watch?v={id}` with an injected HTML5 `<video>` controller synced to
 *    Play/Pause, Seek, Speed, Volume, Queue Auto-Advance, Shuffle, and Repeat.
 */
object YouTubeIFrameFallbackBridge {

    const val SCHEME_PREFIX = "ytiframe://"
    private const val DEFAULT_APP_ORIGIN = "https://com.aistudio.cubicmusic.v7k2mp"
    private const val CHROME_MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(YouTubeIFrameState())
    val state: StateFlow<YouTubeIFrameState> = _state.asStateFlow()

    @Volatile
    private var webViewRef: WeakReference<WebView>? = null

    @Volatile
    private var retainedBackgroundWebView: WebView? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var isPlayerReady: Boolean = false

    @Volatile
    private var pendingAutoPlay: Boolean = false

    @Volatile
    private var pendingStartPositionMs: Long = 0L

    internal val isPendingAutoPlayForTests: Boolean
        get() = pendingAutoPlay

    private val directWatchVideoIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var recoveryJob: Job? = null

    @Volatile
    private var bufferingWatchdogJob: Job? = null

    private fun startBufferingWatchdog(expectedMediaId: String) {
        bufferingWatchdogJob?.cancel()
        bufferingWatchdogJob = scope.launch {
            kotlinx.coroutines.delay(6_500L)
            val current = _state.value
            if (current.isActive && current.isBuffering && !current.isPlaying && current.track?.mediaId == expectedMediaId) {
                Timber.w("Buffering watchdog triggered after 6.5s for %s (%s)", expectedMediaId, current.videoId)
                onJsError(5)
            }
        }
    }

    private val triedEmbedIdsForCurrentTrack: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Hook wired by [com.example.CubicMusicApplication] to find an alternate official YouTube
     * videoId if a video is unavailable or removed even in Direct Watch mode.
     */
    @Volatile
    var onEmbedRestrictedResolver: (suspend (AudioTrack, Set<String>) -> String?)? = null

    /**
     * Hook wired by [com.example.CubicMusicApplication] to record play history & stats in Room.
     */
    @Volatile
    var onTrackStartedCallback: ((AudioTrack) -> Unit)? = null

    /**
     * Hook wired to hand off playback cleanly when a mixed queue advances to a local/Audius track.
     */
    @Volatile
    var onExternalTrackRequested: ((List<AudioTrack>, Int) -> Unit)? = null

    /**
     * Hook wired by [PlayerServiceModern] to check and consume an active End-of-Track sleep timer
     * when a `ytiframe://` track finishes.
     */
    @Volatile
    var onCheckSleepTimerEndOfTrack: (() -> Boolean)? = null

    /**
     * Hook wired by [PlayerServiceModern] to fetch related tracks for Endless Autoplay and Smart Shuffle.
     */
    @Volatile
    var onAutoplayTracksNeeded: (suspend (AudioTrack, Set<String>) -> List<AudioTrack>)? = null

    @Volatile
    private var autoplayJob: Job? = null

    fun isYouTubeIFrameUri(uri: String): Boolean = uri.startsWith(SCHEME_PREFIX)

    fun isNonYouTubeTrack(track: AudioTrack): Boolean {
        val uri = track.uri
        return uri.startsWith("content://") ||
            uri.startsWith("file://") ||
            uri.startsWith("/") ||
            track.mediaId.startsWith("local_") ||
            track.mediaId.startsWith("saf_") ||
            track.mediaId.startsWith("audius_")
    }

    fun extractVideoId(uri: String): String = uri.removePrefix(SCHEME_PREFIX).trim()

    fun resolveVideoIdForTrack(track: AudioTrack): String {
        if (isYouTubeIFrameUri(track.uri)) return sanitizeId(extractVideoId(track.uri))
        return sanitizeId(PoTokenAndSignatureEngine.normalizeMediaId(track.mediaId))
    }

    fun loadTrack(track: AudioTrack, videoId: String) {
        playQueue(listOf(track), startIndex = 0, resolvedVideoId = videoId)
    }

    fun playQueue(
        tracks: List<AudioTrack>,
        startIndex: Int = 0,
        resolvedVideoId: String? = null,
        startPositionMs: Long = 0L,
    ) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val target = tracks[safeIndex]

        // Hand off local/Audius tracks in a mixed queue back to ExoPlayer instead of passing non-YT IDs to YouTube
        if (resolvedVideoId == null && isNonYouTubeTrack(target)) {
            val externalHandler = onExternalTrackRequested
            if (externalHandler != null) {
                stopAndDeactivate()
                externalHandler.invoke(tracks, safeIndex)
                return
            }
        }

        val vid = sanitizeId(resolvedVideoId ?: resolveVideoIdForTrack(target))
        if (vid.isBlank()) {
            Timber.e("Cannot start YouTube playback: blank videoId for %s", target.title)
            return
        }

        recoveryJob?.cancel()
        triedEmbedIdsForCurrentTrack.clear()
        triedEmbedIdsForCurrentTrack.add(vid)

        val prev = _state.value
        val mode = if (vid in directWatchVideoIds) {
            YouTubePlaybackMode.DIRECT_WATCH
        } else {
            YouTubePlaybackMode.IFRAME_EMBED
        }
        Timber.i(
            "Starting YouTube original audio (%s) for videoId=%s (%s) [index %d/%d]",
            mode,
            vid,
            target.title,
            safeIndex + 1,
            tracks.size,
        )
        val safeStartMs = startPositionMs.coerceAtLeast(0L)
        pendingStartPositionMs = safeStartMs
        _state.value = YouTubeIFrameState(
            isActive = true,
            videoId = vid,
            track = target,
            queue = tracks,
            currentIndex = safeIndex,
            isPlaying = false,
            isBuffering = true,
            positionMs = safeStartMs,
            durationMs = target.durationMs,
            playbackRate = prev.playbackRate,
            shuffleEnabled = prev.shuffleEnabled,
            smartShuffleEnabled = prev.smartShuffleEnabled,
            autoplayEnabled = prev.autoplayEnabled,
            repeatMode = prev.repeatMode,
            playbackMode = mode,
            errorMessage = null,
        )
        pendingAutoPlay = true
        startBufferingWatchdog(target.mediaId)
        onTrackStartedCallback?.invoke(target)
        keepAliveInBackground()

        if (mode == YouTubePlaybackMode.DIRECT_WATCH) {
            loadDirectWatchUrl(vid)
        } else if (prev.isActive && prev.playbackMode == YouTubePlaybackMode.DIRECT_WATCH) {
            loadIframePlayerHtml(vid)
        } else if (isPlayerReady) {
            evalJs("window.cubicLoadVideo('$vid', true);")
        }
    }

    fun playNext(track: AudioTrack) {
        val current = _state.value
        if (!current.isActive || current.queue.isEmpty()) {
            playQueue(listOf(track), startIndex = 0)
            return
        }
        val activeIdx = current.currentIndex.coerceIn(0, current.queue.lastIndex)
        if (current.queue[activeIdx].mediaId == track.mediaId) return

        val mutable = current.queue.toMutableList()
        var adjustedActive = activeIdx
        for (i in mutable.lastIndex downTo 0) {
            if (i != adjustedActive && mutable[i].mediaId == track.mediaId) {
                mutable.removeAt(i)
                if (i < adjustedActive) adjustedActive--
            }
        }
        val insertIdx = (adjustedActive + 1).coerceAtMost(mutable.size)
        mutable.add(insertIdx, track)
        _state.update { it.copy(queue = mutable, currentIndex = adjustedActive) }
    }

    fun addToQueue(track: AudioTrack) {
        val current = _state.value
        if (!current.isActive || current.queue.isEmpty()) {
            playQueue(listOf(track), startIndex = 0)
            return
        }
        if (current.queue.any { it.mediaId == track.mediaId }) return
        _state.update { it.copy(queue = it.queue + track) }
    }

    fun removeFromQueue(index: Int) {
        val current = _state.value
        if (index !in current.queue.indices) return
        if (current.queue.size == 1) {
            stopAndDeactivate()
            return
        }
        val mutable = current.queue.toMutableList()
        mutable.removeAt(index)
        when {
            index < current.currentIndex -> {
                _state.update { it.copy(queue = mutable, currentIndex = it.currentIndex - 1) }
            }
            index == current.currentIndex -> {
                val nextIdx = index.coerceAtMost(mutable.lastIndex)
                playQueue(mutable, startIndex = nextIdx)
            }
            else -> {
                _state.update { it.copy(queue = mutable) }
            }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val current = _state.value
        if (!current.isActive || fromIndex == toIndex) return
        if (fromIndex !in current.queue.indices || toIndex !in current.queue.indices) return
        val mutable = current.queue.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        val newActiveIndex = when {
            current.currentIndex == fromIndex -> toIndex
            fromIndex < current.currentIndex && toIndex >= current.currentIndex -> current.currentIndex - 1
            fromIndex > current.currentIndex && toIndex <= current.currentIndex -> current.currentIndex + 1
            else -> current.currentIndex
        }
        _state.update { it.copy(queue = mutable, currentIndex = newActiveIndex) }
    }

    fun jumpToQueueIndex(index: Int) {
        val current = _state.value
        if (index !in current.queue.indices) return
        playQueue(current.queue, startIndex = index)
    }

    fun skipToNext(): Boolean {
        val current = _state.value
        if (!current.isActive || current.queue.isEmpty()) return false
        val nextIndex = computeNextIndex(current, userInitiated = true) ?: return false
        playQueue(current.queue, startIndex = nextIndex)
        return true
    }

    fun skipToPrevious(): Boolean {
        val current = _state.value
        if (!current.isActive || current.queue.isEmpty()) return false
        if (current.positionMs > 3_500L) {
            seekTo(0L)
            return true
        }
        val prevIndex = if (current.currentIndex > 0) {
            current.currentIndex - 1
        } else if (current.repeatMode == RepeatModeState.ALL) {
            current.queue.lastIndex
        } else {
            0
        }
        playQueue(current.queue, startIndex = prevIndex)
        return true
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        _state.update { it.copy(autoplayEnabled = enabled) }
    }

    fun toggleShuffle() {
        val current = _state.value
        when {
            !current.shuffleEnabled -> {
                _state.update { it.copy(shuffleEnabled = true, smartShuffleEnabled = false) }
            }
            current.shuffleEnabled && !current.smartShuffleEnabled -> {
                _state.update { it.copy(shuffleEnabled = true, smartShuffleEnabled = true) }
                interleaveSmartShuffleTracks()
            }
            else -> {
                _state.update { it.copy(shuffleEnabled = false, smartShuffleEnabled = false) }
            }
        }
    }

    private fun interleaveSmartShuffleTracks() {
        val current = _state.value
        val seed = current.track ?: return
        val resolver = onAutoplayTracksNeeded ?: return
        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            val existingIds = _state.value.queue.mapTo(HashSet()) { it.mediaId }
            val recs = runCatching { resolver.invoke(seed, existingIds) }
                .getOrDefault(emptyList())
                .filter { it.mediaId.isNotBlank() && it.mediaId !in existingIds }
                .distinctBy { it.mediaId }
                .take(5)
            if (recs.isEmpty()) return@launch
            _state.update { state ->
                if (!state.isActive || !state.smartShuffleEnabled) return@update state
                val mutable = state.queue.toMutableList()
                var cursor = state.currentIndex.coerceAtLeast(0) + 2
                recs.forEach { rec ->
                    val insertAt = cursor.coerceAtMost(mutable.size)
                    mutable.add(insertAt, rec)
                    cursor = insertAt + 3
                }
                state.copy(queue = mutable)
            }
        }
    }

    fun cycleRepeatMode() {
        _state.update {
            val next = when (it.repeatMode) {
                RepeatModeState.OFF -> RepeatModeState.ALL
                RepeatModeState.ALL -> RepeatModeState.ONE
                RepeatModeState.ONE -> RepeatModeState.OFF
            }
            it.copy(repeatMode = next)
        }
    }

    fun play() {
        pendingAutoPlay = true
        keepAliveInBackground()
        _state.update { if (it.isActive) it.copy(isPlaying = true) else it }
        evalJs("if (window.cubicPlay) window.cubicPlay();")
    }

    fun pause() {
        pendingAutoPlay = false
        bufferingWatchdogJob?.cancel()
        _state.update { if (it.isActive) it.copy(isPlaying = false, isBuffering = false) else it }
        evalJs("if (window.cubicPause) window.cubicPause();")
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else play()
    }

    fun seekTo(positionMs: Long) {
        pendingStartPositionMs = 0L
        val sec = (positionMs / 1000.0).coerceAtLeast(0.0)
        evalJs("if (window.cubicSeekTo) window.cubicSeekTo($sec);")
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun seekBy(deltaMs: Long) {
        val current = _state.value
        val base = current.positionMs.coerceAtLeast(0L)
        val duration = current.durationMs
        val target = (base + deltaMs).let { candidate ->
            if (duration > 0L) candidate.coerceIn(0L, duration) else candidate.coerceAtLeast(0L)
        }
        seekTo(target)
    }

    fun setPlaybackRate(speed: Float) {
        val clamped = speed.coerceIn(DspSettings.MIN_SPEED, DspSettings.MAX_SPEED)
        _state.update { it.copy(playbackRate = clamped) }
        evalJs("if (window.cubicSetRate) window.cubicSetRate($clamped);")
    }

    fun setVolumePercent(volume0To100: Int) {
        evalJs("if (window.cubicSetVolume) window.cubicSetVolume(${volume0To100.coerceIn(0, 100)});")
    }

    fun stopAndDeactivate() {
        recoveryJob?.cancel()
        pendingAutoPlay = false
        pendingStartPositionMs = 0L
        if (!_state.value.isActive) return
        evalJs("if (window.cubicStop) window.cubicStop();")
        isPlayerReady = false
        _state.value = YouTubeIFrameState(isActive = false)
    }

    internal fun resetSessionModeForTests() {
        directWatchVideoIds.clear()
        triedEmbedIdsForCurrentTrack.clear()
        isPlayerReady = false
        pendingAutoPlay = false
    }

    internal fun attachWebView(webView: WebView) {
        webViewRef = WeakReference(webView)
    }

    /**
     * Keeps the active fallback WebView and its JS/audio timers awake while the app is
     * backgrounded or the screen turns off.
     */
    fun keepAliveInBackground() {
        val wv = retainedBackgroundWebView ?: webViewRef?.get() ?: return
        val resumeTask = Runnable {
            runCatching {
                wv.onResume()
                wv.resumeTimers()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            resumeTask.run()
        } else {
            mainHandler.post(resumeTask)
        }
    }

    /**
     * Hosts and retains the fallback WebView on [Context.getApplicationContext] so closing,
     * pausing, or rotating [com.example.MainActivity] NEVER tears down background YouTube playback.
     * Destroyed exclusively in [PlayerServiceModern.onDestroy].
     */
    @SuppressLint("SetJavaScriptEnabled")
    fun ensureBackgroundWebView(context: Context) {
        val appContext = context.applicationContext
        val existing = retainedBackgroundWebView ?: webViewRef?.get()
        if (existing != null) {
            webViewRef = WeakReference(existing)
            keepAliveInBackground()
            return
        }
        val createTask = Runnable {
            if (retainedBackgroundWebView != null) {
                keepAliveInBackground()
                return@Runnable
            }
            runCatching {
                val appOrigin = "https://${appContext.packageName}"
                val webView = WebView(appContext).apply {
                    layoutParams = ViewGroup.LayoutParams(240, 240)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.userAgentString = CHROME_MOBILE_UA

                    val self = this
                    runCatching {
                        CookieManager.getInstance().apply {
                            setAcceptCookie(true)
                            setAcceptThirdPartyCookies(self, true)
                        }
                    }

                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val url = request?.url?.toString().orEmpty()
                            if (url.startsWith("intent:") || url.startsWith("vnd.youtube:") || url.startsWith("market:")) {
                                return true
                            }
                            return !(url.startsWith("https://m.youtube.com") ||
                                url.startsWith("https://www.youtube.com") ||
                                url.startsWith("https://music.youtube.com") ||
                                url.startsWith("https://consent.youtube.com") ||
                                url.startsWith("https://accounts.google.com") ||
                                url.startsWith(appOrigin))
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            if (view != null) {
                                onDirectWatchPageFinished(view, url)
                            }
                        }
                    }

                    addJavascriptInterface(CubicYouTubeJsInterface(), "CubicBridge")
                    measure(
                        android.view.View.MeasureSpec.makeMeasureSpec(240, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(240, android.view.View.MeasureSpec.EXACTLY),
                    )
                    layout(0, 0, 240, 240)
                    onResume()
                    resumeTimers()
                }
                retainedBackgroundWebView = webView
                webViewRef = WeakReference(webView)

                val current = _state.value
                val vid = current.videoId
                if (current.isActive && !vid.isNullOrBlank()) {
                    if (current.playbackMode == YouTubePlaybackMode.DIRECT_WATCH) {
                        loadDirectWatchUrl(vid)
                    } else {
                        loadIframePlayerHtml(vid)
                    }
                }
            }.onFailure { err ->
                Timber.e(err, "Failed to initialize applicationContext background WebView")
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            createTask.run()
        } else {
            mainHandler.post(createTask)
        }
    }

    internal fun getRetainedWebViewForTests(): WebView? = retainedBackgroundWebView

    internal fun detachAndDestroyWebView() {
        val wv = retainedBackgroundWebView ?: webViewRef?.get()
        retainedBackgroundWebView = null
        webViewRef = null
        isPlayerReady = false
        if (wv != null) {
            val destroyTask = Runnable {
                runCatching {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                    wv.destroy()
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                destroyTask.run()
            } else {
                mainHandler.post(destroyTask)
            }
        }
    }

    internal fun onDirectWatchPageFinished(webView: WebView, url: String?) {
        val current = _state.value
        if (!current.isActive || current.playbackMode != YouTubePlaybackMode.DIRECT_WATCH) return
        val activeVid = current.videoId ?: return
        val safeUrl = url.orEmpty()
        if (safeUrl.contains("youtube.com") || safeUrl.contains("consent.")) {
            val js = buildDirectWatchControllerJs(activeVid, current.playbackRate)
            webView.post {
                runCatching { webView.evaluateJavascript(js, null) }
                    .onFailure { Timber.e(it, "Failed to inject Direct Watch controller JS") }
            }
        }
    }

    internal fun onJsReady() {
        isPlayerReady = true
        val current = _state.value
        val vid = current.videoId ?: return
        if (current.playbackMode == YouTubePlaybackMode.DIRECT_WATCH) {
            evalJs("if (window.cubicSetRate) window.cubicSetRate(${current.playbackRate});")
            return
        }
        evalJs("if (window.cubicSetRate) window.cubicSetRate(${current.playbackRate});")
        evalJs("if (window.cubicLoadVideo) window.cubicLoadVideo('${sanitizeId(vid)}', false);")
        val resumeMs = pendingStartPositionMs
        if (resumeMs > 1_000L) {
            evalJs("if (window.cubicSeekTo) window.cubicSeekTo(${resumeMs / 1000.0});")
        }
    }

    internal fun onJsStateChanged(ytState: Int) {
        // YT.PlayerState: -1 unstarted, 0 ended, 1 playing, 2 paused, 3 buffering, 5 cued
        if (ytState == 0) {
            handleTrackEnded()
            return
        }
        if (ytState == 1) {
            pendingAutoPlay = false
            bufferingWatchdogJob?.cancel()
            val resumeMs = pendingStartPositionMs
            if (resumeMs > 1_000L) {
                pendingStartPositionMs = 0L
                evalJs("if (window.cubicSeekTo) window.cubicSeekTo(${resumeMs / 1000.0});")
            }
        } else if ((ytState == 5 || ytState == -1) && pendingAutoPlay && _state.value.isActive) {
            keepAliveInBackground()
            evalJs("if (window.cubicPlay) window.cubicPlay();")
        }
        _state.update {
            it.copy(
                isPlaying = ytState == 1,
                isBuffering = ytState == 3 || ytState == -1 || (ytState == 5 && pendingAutoPlay),
                errorMessage = if (ytState == 1) null else it.errorMessage,
            )
        }
    }

    internal fun onJsProgress(currentSec: Double, durationSec: Double) {
        val posMs = (currentSec * 1000.0).toLong().coerceAtLeast(0L)
        val pendingMs = pendingStartPositionMs
        if (pendingMs > 1_000L && posMs < 1_000L) return
        val reportedDur = (durationSec * 1000.0).toLong()
        val durMs = if (reportedDur > 0L) reportedDur else (_state.value.track?.durationMs ?: 0L)
        _state.update { it.copy(positionMs = posMs, durationMs = durMs) }
    }

    internal fun onJsError(errorCode: Int) {
        val current = _state.value
        val activeTrack = current.track
        val activeVid = current.videoId
        Timber.w(
            "YouTube WebView (%s) reported error=%d for videoId=%s (%s)",
            current.playbackMode,
            errorCode,
            activeVid,
            activeTrack?.title,
        )

        // Tier B automatic escalation:
        // If IFrame Embed hits Error 101 / 150 / 152 / 153 (embedder/label restriction),
        // switch the EXACT same original official song directly to first-party m.youtube.com/watch!
        val isEmbedRestriction = errorCode in setOf(101, 150, 152, 153)
        val hasAttachedWebView = webViewRef?.get() != null
        val shouldEscalateToDirectWatch = current.playbackMode == YouTubePlaybackMode.IFRAME_EMBED &&
            (errorCode in setOf(152, 153) || (isEmbedRestriction && hasAttachedWebView))

        if (shouldEscalateToDirectWatch && activeVid != null) {
            directWatchVideoIds.add(activeVid)
            switchToDirectWatchMode(activeVid, reason = "embed error $errorCode")
            return
        }

        // Tier C: If Direct Watch or video-not-found fails, search for an official alternate videoId
        val isRecoverable = errorCode in setOf(100, 101, 150, 152, 153, 5)
        val resolver = onEmbedRestrictedResolver
        if (isRecoverable && activeTrack != null && resolver != null && triedEmbedIdsForCurrentTrack.size < 3) {
            _state.update { it.copy(isBuffering = true, errorMessage = null) }
            recoveryJob?.cancel()
            recoveryJob = scope.launch {
                val altId = runCatching {
                    resolver.invoke(activeTrack, triedEmbedIdsForCurrentTrack.toSet())
                }.getOrNull()?.let(::sanitizeId)?.takeIf { it.isNotBlank() && it !in triedEmbedIdsForCurrentTrack }

                if (altId != null) {
                    triedEmbedIdsForCurrentTrack.add(altId)
                    Timber.i("Auto-recovered error %d -> switching to official videoId=%s for '%s'", errorCode, altId, activeTrack.title)
                    _state.update { it.copy(videoId = altId, isBuffering = true, errorMessage = null) }
                    if (_state.value.playbackMode == YouTubePlaybackMode.DIRECT_WATCH) {
                        loadDirectWatchUrl(altId)
                    } else if (isPlayerReady) {
                        evalJs("if (window.cubicLoadVideo) window.cubicLoadVideo('$altId', true);")
                    }
                } else {
                    surfacePlaybackError(errorCode)
                }
            }
            return
        }

        surfacePlaybackError(errorCode)
    }

    private fun switchToDirectWatchMode(videoId: String, reason: String) {
        val safeId = sanitizeId(videoId)
        Timber.i("Switching videoId=%s to First-Party Direct Watch Mode (%s) — zero embed restrictions", safeId, reason)
        isPlayerReady = false
        _state.update {
            it.copy(
                playbackMode = YouTubePlaybackMode.DIRECT_WATCH,
                videoId = safeId,
                isBuffering = true,
                errorMessage = null,
            )
        }
        _state.value.track?.mediaId?.let(::startBufferingWatchdog)
        loadDirectWatchUrl(safeId)
    }

    private fun loadDirectWatchUrl(videoId: String) {
        val safeId = sanitizeId(videoId)
        val wv = webViewRef?.get() ?: return
        val watchUrl = "https://m.youtube.com/watch?v=$safeId"
        val headers = mapOf("Referer" to "https://m.youtube.com/")
        wv.post {
            runCatching {
                wv.stopLoading()
                wv.loadUrl(watchUrl, headers)
            }.onFailure {
                Timber.e(it, "Failed to load Direct Watch URL %s", watchUrl)
            }
        }
    }

    private fun loadIframePlayerHtml(videoId: String) {
        val safeId = sanitizeId(videoId)
        val wv = webViewRef?.get() ?: return
        isPlayerReady = false
        wv.post {
            runCatching {
                val appOrigin = "https://${wv.context.packageName}"
                wv.stopLoading()
                wv.loadDataWithBaseURL(
                    "$appOrigin/",
                    buildIframePlayerHtml(safeId, appOrigin),
                    "text/html",
                    "UTF-8",
                    null,
                )
            }.onFailure {
                Timber.e(it, "Failed to reload IFrame player HTML for %s", safeId)
            }
        }
    }

    private fun handleTrackEnded() {
        val current = _state.value
        if (!current.isActive) return
        if (onCheckSleepTimerEndOfTrack?.invoke() == true) {
            pendingAutoPlay = false
            pause()
            _state.update { it.copy(isPlaying = false, isBuffering = false) }
            return
        }
        if (current.repeatMode == RepeatModeState.ONE) {
            pendingAutoPlay = true
            seekTo(0L)
            play()
            return
        }
        val nextIndex = computeNextIndex(current, userInitiated = false)
        if (nextIndex != null) {
            pendingAutoPlay = true
            keepAliveInBackground()
            playQueue(current.queue, startIndex = nextIndex)
        } else if (current.autoplayEnabled && current.repeatMode == RepeatModeState.OFF && current.track != null) {
            val seed = current.track
            val resolver = onAutoplayTracksNeeded
            if (resolver != null) {
                pendingAutoPlay = true
                autoplayJob?.cancel()
                autoplayJob = scope.launch {
                    val existingIds = current.queue.mapTo(HashSet()) { it.mediaId }
                    val recs = runCatching { resolver.invoke(seed, existingIds) }
                        .getOrDefault(emptyList())
                        .filter { it.mediaId.isNotBlank() && it.mediaId !in existingIds }
                        .distinctBy { it.mediaId }
                        .take(8)
                    if (recs.isNotEmpty()) {
                        val updatedQueue = _state.value.queue + recs
                        val startIdx = updatedQueue.size - recs.size
                        playQueue(updatedQueue, startIndex = startIdx)
                    } else {
                        pendingAutoPlay = false
                        _state.update { it.copy(isPlaying = false, isBuffering = false) }
                    }
                }
            } else {
                pendingAutoPlay = false
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
            }
        } else {
            pendingAutoPlay = false
            _state.update { it.copy(isPlaying = false, isBuffering = false) }
        }
    }

    private fun computeNextIndex(state: YouTubeIFrameState, userInitiated: Boolean): Int? {
        if (state.queue.isEmpty()) return null
        if (state.queue.size == 1) {
            return if (state.repeatMode == RepeatModeState.ALL || state.repeatMode == RepeatModeState.ONE) 0 else null
        }
        if (state.shuffleEnabled) {
            val candidates = state.queue.indices.filter { it != state.currentIndex }
            return candidates.randomOrNull(Random.Default)
        }
        val next = state.currentIndex + 1
        return when {
            next in state.queue.indices -> next
            state.repeatMode == RepeatModeState.ALL -> 0
            userInitiated -> 0
            else -> null
        }
    }

    private fun surfacePlaybackError(errorCode: Int) {
        val readable = when (errorCode) {
            2 -> "Invalid track ID (code 2)"
            5 -> "WebView HTML5 playback error (code 5)"
            100 -> "Track removed or private (code 100)"
            101, 150, 152, 153 -> "Playback restricted (code $errorCode) — tap Retry"
            else -> "YouTube playback error (code $errorCode)"
        }
        Timber.e("YouTube WebView playback failed for %s: %s", _state.value.videoId, readable)
        com.example.system.BugReporter.reportNonFatal(
            category = "webview-playback",
            title = readable,
            details = "videoId=${_state.value.videoId.orEmpty()}\nerrorCode=$errorCode",
            fingerprintSeed = "yt-webview-$errorCode",
        )
        _state.update {
            it.copy(
                isPlaying = false,
                isBuffering = false,
                errorMessage = readable,
            )
        }
    }

    private fun evalJs(script: String) {
        val wv = webViewRef?.get() ?: return
        wv.post {
            runCatching { wv.evaluateJavascript(script, null) }
                .onFailure { Timber.e(it, "YouTube WebView JS call failed: %s", script) }
        }
    }

    private fun sanitizeId(videoId: String): String =
        videoId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }

    internal fun buildIframePlayerHtml(
        initialVideoId: String,
        appOrigin: String = DEFAULT_APP_ORIGIN,
    ): String {
        val safeId = sanitizeId(initialVideoId)
        val cleanOrigin = appOrigin.trimEnd('/')
        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <meta name="referrer" content="strict-origin-when-cross-origin">
              <style>html,body,#player{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;}</style>
            </head>
            <body>
              <div id="player"></div>
              <script src="https://www.youtube.com/iframe_api"></script>
              <script>
                var player = null;
                var pendingVideoId = '$safeId';
                var lastLoadedId = null;
                var pendingAutoPlay = true;
                var pollTimer = null;
                var autoPlayRetryTimer = null;

                function scheduleAutoPlayKick() {
                  if (autoPlayRetryTimer) clearTimeout(autoPlayRetryTimer);
                  autoPlayRetryTimer = setTimeout(function() {
                    if (pendingAutoPlay && player && typeof player.getPlayerState === 'function') {
                      var st = player.getPlayerState();
                      if (st !== 1) {
                        try { player.unMute(); player.setVolume(100); player.playVideo(); } catch (err) {}
                      }
                    }
                  }, 450);
                }

                function applyIframePolicy() {
                  var iframe = document.querySelector('iframe');
                  if (iframe) {
                    iframe.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
                    iframe.setAttribute('allow', 'autoplay; encrypted-media');
                  }
                }

                function onYouTubeIframeAPIReady() {
                  player = new YT.Player('player', {
                    host: 'https://www.youtube.com',
                    height: '100%',
                    width: '100%',
                    videoId: pendingVideoId,
                    playerVars: {
                      autoplay: 1,
                      controls: 0,
                      playsinline: 1,
                      rel: 0,
                      fs: 0,
                      iv_load_policy: 3,
                      enablejsapi: 1,
                      origin: '$cleanOrigin',
                      widget_referrer: '$cleanOrigin'
                    },
                    events: {
                      onReady: function(e) {
                        applyIframePolicy();
                        lastLoadedId = pendingVideoId;
                        pendingAutoPlay = true;
                        try { e.target.unMute(); e.target.setVolume(100); } catch (err) {}
                        CubicBridge.onReady();
                        if (pendingVideoId) {
                          e.target.playVideo();
                          scheduleAutoPlayKick();
                        }
                        startProgressPolling();
                      },
                      onStateChange: function(e) {
                        if (e.data === 1) {
                          pendingAutoPlay = false;
                          if (autoPlayRetryTimer) { clearTimeout(autoPlayRetryTimer); autoPlayRetryTimer = null; }
                        } else if (e.data === 0) {
                          pendingAutoPlay = true;
                        } else if ((e.data === 5 || e.data === -1) && pendingAutoPlay) {
                          try { e.target.unMute(); e.target.playVideo(); } catch (err) {}
                          scheduleAutoPlayKick();
                        }
                        CubicBridge.onStateChange(e.data);
                      },
                      onError: function(e) {
                        lastLoadedId = null;
                        CubicBridge.onError(e.data);
                      }
                    }
                  });
                  setTimeout(applyIframePolicy, 50);
                }

                function startProgressPolling() {
                  if (pollTimer) clearInterval(pollTimer);
                  pollTimer = setInterval(function() {
                    if (player && typeof player.getCurrentTime === 'function') {
                      var pos = player.getCurrentTime() || 0;
                      var dur = player.getDuration() || 0;
                      CubicBridge.onProgress(pos, dur);
                    }
                  }, 250);
                }

                window.cubicLoadVideo = function(vid, forceReload) {
                  pendingVideoId = vid;
                  pendingAutoPlay = true;
                  if (player && typeof player.loadVideoById === 'function') {
                    if (forceReload || vid !== lastLoadedId) {
                      lastLoadedId = vid;
                      player.loadVideoById({ videoId: vid, startSeconds: 0 });
                    }
                    try { player.unMute(); player.setVolume(100); } catch (err) {}
                    player.playVideo();
                    scheduleAutoPlayKick();
                  }
                };
                window.cubicPlay = function() {
                  pendingAutoPlay = true;
                  if (player) {
                    try { player.unMute(); player.setVolume(100); } catch (e) {}
                    player.playVideo();
                    scheduleAutoPlayKick();
                  }
                };
                window.cubicPause = function() {
                  pendingAutoPlay = false;
                  if (autoPlayRetryTimer) { clearTimeout(autoPlayRetryTimer); autoPlayRetryTimer = null; }
                  if (player) player.pauseVideo();
                };
                window.cubicStop = function() {
                  pendingAutoPlay = false;
                  if (autoPlayRetryTimer) { clearTimeout(autoPlayRetryTimer); autoPlayRetryTimer = null; }
                  if (player) { lastLoadedId = null; player.stopVideo(); }
                };
                window.cubicSeekTo = function(sec) { if (player) player.seekTo(sec, true); };
                window.cubicSetRate = function(rate) {
                  if (player && typeof player.setPlaybackRate === 'function') {
                    var target = rate;
                    if (typeof player.getAvailablePlaybackRates === 'function') {
                      var rates = player.getAvailablePlaybackRates();
                      if (rates && rates.length > 0) {
                        var maxSupported = rates[rates.length - 1];
                        if (target > maxSupported) target = maxSupported;
                      }
                    }
                    player.setPlaybackRate(target);
                  }
                };
                window.cubicSetVolume = function(vol) { if (player && typeof player.setVolume === 'function') player.setVolume(vol); };
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    /**
     * First-party `m.youtube.com/watch` HTML5 `<video>` controller injected when Direct Watch
     * Mode is active. Bypasses all third-party embed restrictions (Error 101/150/152/153) while
     * streaming 100% original official YouTube audio synced to Cubic Music's playback controls.
     */
    internal fun buildDirectWatchControllerJs(
        expectedVideoId: String,
        initialRate: Float = 1.0f,
    ): String {
        val safeId = sanitizeId(expectedVideoId)
        val clampedRate = initialRate.coerceIn(0.25f, 2.0f)
        return """
            (function() {
              // Auto-accept YouTube cookie consent wall if redirected there
              if (location.hostname && location.hostname.indexOf('consent.') !== -1) {
                var consentBtn = document.querySelector('form button[type="submit"], button[aria-label*="Accept"]');
                if (consentBtn) { consentBtn.click(); }
                return;
              }

              window.__cubicExpectedId = '$safeId';
              window.__cubicUserPaused = false;
              window.__cubicEndedNotified = false;
              window.__cubicTargetRate = $clampedRate;
              window.__cubicTargetVolume = 1.0;

              function getVideo() {
                return document.querySelector('video.html5-main-video') || document.querySelector('video');
              }

              function isAdPlaying() {
                return document.querySelector('.ad-showing, .ad-interrupting') !== null;
              }

              function trySkipAd() {
                var skip = document.querySelector('.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern');
                if (skip) { try { skip.click(); } catch (e) {} }
              }

              function autoPlayIfAllowed(v) {
                if (!v || isAdPlaying()) return;
                if (!window.__cubicUserPaused && !window.__cubicEndedNotified && v.paused) {
                  try { v.muted = false; v.volume = window.__cubicTargetVolume; } catch (e) {}
                  var pr = v.play();
                  if (pr && pr.catch) pr.catch(function(){});
                }
              }

              function bindVideo(v) {
                if (!v || v.__cubicBound) return;
                v.__cubicBound = true;
                v.addEventListener('loadedmetadata', function() {
                  autoPlayIfAllowed(v);
                });
                v.addEventListener('canplay', function() {
                  autoPlayIfAllowed(v);
                });
                v.addEventListener('playing', function() {
                  if (isAdPlaying()) return;
                  window.__cubicEndedNotified = false;
                  CubicBridge.onStateChange(1);
                });
                v.addEventListener('pause', function() {
                  if (isAdPlaying()) return;
                  if (!window.__cubicEndedNotified) {
                    CubicBridge.onStateChange(2);
                  }
                });
                v.addEventListener('waiting', function() {
                  CubicBridge.onStateChange(3);
                });
                v.addEventListener('ended', function() {
                  if (isAdPlaying()) return;
                  if (!window.__cubicEndedNotified) {
                    window.__cubicEndedNotified = true;
                    try { v.pause(); } catch (e) {}
                    CubicBridge.onStateChange(0);
                  }
                });
                CubicBridge.onReady();
                autoPlayIfAllowed(v);
              }

              window.cubicPlay = function() {
                window.__cubicUserPaused = false;
                window.__cubicEndedNotified = false;
                var v = getVideo();
                if (v) {
                  try { v.muted = false; v.volume = window.__cubicTargetVolume; } catch (e) {}
                  var p = v.play();
                  if (p && p.catch) p.catch(function(){});
                }
              };
              window.cubicPause = function() {
                window.__cubicUserPaused = true;
                var v = getVideo();
                if (v) { try { v.pause(); } catch (e) {} }
              };
              window.cubicStop = function() {
                window.__cubicUserPaused = true;
                var v = getVideo();
                if (v) { try { v.pause(); } catch (e) {} }
              };
              window.cubicSeekTo = function(sec) {
                var v = getVideo();
                if (v && !isNaN(sec)) {
                  window.__cubicEndedNotified = false;
                  try { v.currentTime = sec; } catch (e) {}
                }
              };
              window.cubicSetRate = function(rate) {
                window.__cubicTargetRate = rate;
                var v = getVideo();
                if (v) { try { v.playbackRate = rate; } catch (e) {} }
              };
              window.cubicSetVolume = function(vol) {
                window.__cubicTargetVolume = Math.max(0, Math.min(1, vol / 100.0));
                var v = getVideo();
                if (v) { try { v.volume = window.__cubicTargetVolume; } catch (e) {} }
              };
              window.cubicLoadVideo = function(vid) {
                window.__cubicExpectedId = vid;
                window.__cubicUserPaused = false;
                window.__cubicEndedNotified = false;
                location.href = 'https://m.youtube.com/watch?v=' + vid;
              };

              if (window.__cubicWatchTimer) clearInterval(window.__cubicWatchTimer);
              var missingVideoPolls = 0;
              window.__cubicWatchTimer = setInterval(function() {
                var v = getVideo();
                if (!v) {
                  missingVideoPolls++;
                  if (missingVideoPolls >= 60) {
                    clearInterval(window.__cubicWatchTimer);
                    window.__cubicWatchTimer = null;
                    CubicBridge.onError(5);
                  }
                  return;
                }
                missingVideoPolls = 0;
                bindVideo(v);

                if (isAdPlaying()) {
                  v.muted = true;
                  trySkipAd();
                  return;
                }

                // Unmute and start playback automatically unless the user paused or track ended
                if (!window.__cubicUserPaused && !window.__cubicEndedNotified) {
                  if (v.muted) {
                    try { v.muted = false; } catch (e) {}
                    var unmuteBtn = document.querySelector('button.ytp-unmute, .ytp-unmute');
                    if (unmuteBtn) { try { unmuteBtn.click(); } catch (e) {} }
                  }
                  if (Math.abs(v.volume - window.__cubicTargetVolume) > 0.02) {
                    try { v.volume = window.__cubicTargetVolume; } catch (e) {}
                  }
                  if (Math.abs(v.playbackRate - window.__cubicTargetRate) > 0.02) {
                    try { v.playbackRate = window.__cubicTargetRate; } catch (e) {}
                  }
                  if (v.paused && v.readyState >= 2) {
                    var playBtn = document.querySelector('button.ytp-large-play-button, button[aria-label="Play"]');
                    if (playBtn) { try { playBtn.click(); } catch (e) {} }
                    var pr = v.play();
                    if (pr && pr.catch) pr.catch(function(){});
                  }
                }

                var dur = isFinite(v.duration) ? v.duration : 0;
                var pos = isFinite(v.currentTime) ? v.currentTime : 0;
                if (dur > 0) {
                  CubicBridge.onProgress(pos, dur);
                  // Preempt YouTube mobile Up-Next autoplay at track end so Cubic Music's queue stays in control
                  if (!window.__cubicUserPaused && !window.__cubicEndedNotified && dur > 10 && pos >= dur - 0.35) {
                    window.__cubicEndedNotified = true;
                    try { v.pause(); } catch (e) {}
                    CubicBridge.onStateChange(0);
                  }
                }
              }, 250);
            })();
        """.trimIndent()
    }
}

private class CubicYouTubeJsInterface {
    @JavascriptInterface
    fun onReady() {
        YouTubeIFrameFallbackBridge.onJsReady()
    }

    @JavascriptInterface
    fun onStateChange(state: Int) {
        YouTubeIFrameFallbackBridge.onJsStateChanged(state)
    }

    @JavascriptInterface
    fun onProgress(currentSec: Double, durationSec: Double) {
        YouTubeIFrameFallbackBridge.onJsProgress(currentSec, durationSec)
    }

    @JavascriptInterface
    fun onError(code: Int) {
        YouTubeIFrameFallbackBridge.onJsError(code)
    }
}

/**
 * Background-safe lifecycle bridge for the official YouTube WebView engine.
 *
 * The underlying WebView is hosted on `applicationContext` and retained across Activity pauses,
 * screen-off transitions, and app switches — it is only torn down when [PlayerServiceModern.onDestroy]
 * shuts down playback completely.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeIFrameHiddenHost() {
    val context = LocalContext.current
    val ytState by YouTubeIFrameFallbackBridge.state.collectAsStateWithLifecycle()
    val videoId = ytState.videoId

    LaunchedEffect(ytState.isActive, videoId, ytState.isPlaying) {
        if (ytState.isActive && !videoId.isNullOrBlank()) {
            PlaybackServiceBridge.ensureForegroundServiceStarted(context.applicationContext)
            YouTubeIFrameFallbackBridge.ensureBackgroundWebView(context.applicationContext)
            if (ytState.isPlaying || ytState.isBuffering) {
                YouTubeIFrameFallbackBridge.keepAliveInBackground()
            }
        }
    }
}
