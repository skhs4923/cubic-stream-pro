package com.example.playback

import android.content.Context
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.ConnectivityManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.example.data.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Dual-player Media3 ExoPlayer audio engine (Deck A & Deck B).
 *
 * Features:
 * - Audio-first video-disabled track selector attached to both decks (optional Video Mode toggle)
 * - Media3 SimpleCache data source factory on both decks for seamless offline caching
 * - Decoder fallback enabled on both decks
 * - True equal-power crossfade (1..12s) and gapless (0s) transitions
 * - Real-time DSP: speed, pitch, skip-silence, and LoudnessEnhancer normalization
 * - Smart queue: Play Next with deduplication, preserved queue tail on track tap, shuffle, repeat
 * - Automatic OnPlayerError source recovery via alternate Innertube/Omada clients + network auto-resume
 * - Verified local offline file preference & full Offline Mode support
 */
@OptIn(UnstableApi::class)
class DualPlayerCrossfadeController(
    private val context: Context,
    private val dataSourceFactory: DataSource.Factory? = null,
    private val offlineUriResolver: (suspend (String) -> String?)? = null,
    private val cacheCheckResolver: (suspend (String, String) -> Boolean)? = null,
    private val streamRecoveryResolver: (suspend (AudioTrack, Set<String>, Int?) -> AudioTrack?)? = null,
    private val relatedTracksResolver: (suspend (AudioTrack, Set<String>) -> List<AudioTrack>)? = null,
    private val onActivePlayerSwapped: (Player) -> Unit = {},
    private val onTrackStartedPlaying: (AudioTrack) -> Unit = {},
    private val onTrackPlaybackReady: (AudioTrack) -> Unit = {},
    private val isMeteredNetworkChecker: (() -> Boolean)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val trackSelectorA = createTrackSelector(videoEnabled = false)
    private val trackSelectorB = createTrackSelector(videoEnabled = false)
    private val deckA: ExoPlayer = createAudioFirstExoPlayer(deckName = "Deck A", trackSelector = trackSelectorA)
    private val deckB: ExoPlayer = createAudioFirstExoPlayer(deckName = "Deck B", trackSelector = trackSelectorB)

    private var activeDeck: ExoPlayer = deckA
    private var standbyDeck: ExoPlayer = deckB
    private var activeDeckName: String = "Deck A"

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var equalizerEffect: Equalizer? = null
    private var bassBoostEffect: BassBoost? = null
    private var boundAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private var queueTracks: MutableList<AudioTrack> = mutableListOf()
    private var dspSettings: DspSettings = DspSettings()
    private var storageSettings: EngineStorageSettings = EngineStorageSettings()
    private var lastKnownPositionMs: Long = 0L
    private var lastConfirmedMediaId: String? = null
    private var consecutiveErrorCount: Int = 0
    private val failedClientsForCurrentTrack = mutableSetOf<String>()
    private var isCrossfadeRunning: Boolean = false
    private var awaitingNetworkResume: Boolean = false

    private var positionTickerJob: Job? = null
    private var crossfadeJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sleepTimerTargetEndMs: Long = 0L
    private var recoveryJob: Job? = null
    private var playTracksJob: Job? = null
    private var preResolveNextJob: Job? = null
    private var skipResolveJob: Job? = null
    private var autoplayJob: Job? = null
    private var smartShuffleJob: Job? = null
    private var preBufferJob: Job? = null
    private var pendingTargetIndex: Int? = null
    private var preBufferedMediaId: String? = null
    private var preBufferedUri: String? = null
    private var preBufferedQueueIndex: Int = C.INDEX_UNSET

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    @Volatile
    private var hasSharedAudioFocus: Boolean = false
    @Volatile
    private var pausedByTransientFocusLoss: Boolean = false
    @Volatile
    private var duckedByFocusLoss: Boolean = false

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        handleAudioFocusChange(focusChange)
    }

    val currentPlayer: ExoPlayer
        get() = activeDeck

    internal val preBufferedNextMediaId: String?
        get() = preBufferedMediaId

    internal val standbyPlayerForTests: ExoPlayer
        get() = standbyDeck

    internal val hasSharedAudioFocusForTests: Boolean
        get() = hasSharedAudioFocus

    internal val isDuckedForTests: Boolean
        get() = duckedByFocusLoss

    internal fun simulateAudioFocusChangeForTests(focusChange: Int) {
        handleAudioFocusChange(focusChange)
    }

    internal fun simulateReplaceTrackInPlaceForTests(
        index: Int,
        updatedTrack: AudioTrack,
        resumePosMs: Long,
    ) {
        replaceTrackInPlaceAndResume(index, updatedTrack, resumePosMs)
    }

    private val activePlayerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                consecutiveErrorCount = 0
                failedClientsForCurrentTrack.clear()
                awaitingNetworkResume = false
                _uiState.update {
                    it.copy(
                        isPlaying = true,
                        isBuffering = false,
                        awaitingNetworkResume = false,
                        audioSessionId = activeDeck.audioSessionId.coerceAtLeast(0),
                        error = null,
                    )
                }
                currentTrackOrNull()?.let(onTrackPlaybackReady)
                ensurePositionTicker()
            } else {
                lastKnownPositionMs = activeDeck.currentPosition.coerceAtLeast(0L)
                _uiState.update { it.copy(isPlaying = false) }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            val isReady = playbackState == Player.STATE_READY
            val duration = activeDeck.duration.takeIf { it > 0 && it != C.TIME_UNSET }
                ?: currentTrackOrNull()?.durationMs
                ?: 0L
            if (isReady) {
                consecutiveErrorCount = 0
                failedClientsForCurrentTrack.clear()
                awaitingNetworkResume = false
                syncNormalizationEffect()
                currentTrackOrNull()?.let(onTrackPlaybackReady)
            }
            if (playbackState == Player.STATE_ENDED) {
                if (_uiState.value.sleepTimerEndOfTrack) {
                    activeDeck.pause()
                    invalidateStandbyPreBuffer("sleep_timer_end_of_track")
                    _uiState.update { it.copy(sleepTimerEndOfTrack = false, isPlaying = false) }
                } else {
                    val preBufIdx = preBufferedQueueIndex
                    if (preBufIdx in queueTracks.indices && swapToPreBufferedStandbyDeck(preBufIdx)) {
                        return
                    }
                    if (storageSettings.autoplayEnabled && _uiState.value.repeatMode == RepeatModeState.OFF) {
                        currentTrackOrNull()?.let { seed ->
                            triggerEndlessAutoplay(seedTrack = seed, autoPlayFirstAppended = true)
                        }
                    }
                }
            }
            _uiState.update {
                it.copy(
                    isBuffering = buffering,
                    durationMs = duration,
                    audioSessionId = activeDeck.audioSessionId.coerceAtLeast(0),
                    error = if (isReady) null else it.error,
                    awaitingNetworkResume = if (isReady) false else it.awaitingNetworkResume,
                )
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (isCrossfadeRunning) return
            if (_uiState.value.sleepTimerEndOfTrack &&
                (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
            ) {
                activeDeck.pause()
                activeDeck.seekTo(0L)
                invalidateStandbyPreBuffer("sleep_timer_end_of_track")
                _uiState.update { it.copy(sleepTimerEndOfTrack = false, isPlaying = false) }
                syncStateFromActiveDeck()
                return
            }
            val idx = activeDeck.currentMediaItemIndex
            val nextTrack = queueTracks.getOrNull(idx)
            if (mediaItem == null || queueTracks.isEmpty() || activeDeck.mediaItemCount == 0) {
                invalidateStandbyPreBuffer("queue_empty_transition")
                syncStateFromActiveDeck()
                return
            }
            if (nextTrack != null && YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(nextTrack.uri)) {
                invalidateStandbyPreBuffer("handoff_ytiframe")
                handoffQueueIndexToYouTubeIFrame(idx)
                return
            }
            // If ExoPlayer auto-transitioned to the next track but hasn't buffered it yet,
            // promote the already-READY pre-buffered standbyDeck for a zero-pause handoff.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                idx == preBufferedQueueIndex &&
                nextTrack != null &&
                isStandbyPreBufferedFor(idx, nextTrack.mediaId) &&
                standbyDeck.playbackState == Player.STATE_READY &&
                activeDeck.playbackState != Player.STATE_READY &&
                swapToPreBufferedStandbyDeck(idx)
            ) {
                return
            }
            // Clear stale standby pre-buffer if it pointed to the track now active on activeDeck
            if (preBufferedQueueIndex == idx || (nextTrack != null && preBufferedMediaId == nextTrack.mediaId)) {
                invalidateStandbyPreBuffer("active_deck_transitioned")
            }
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                requestSharedAudioFocus()
                if (activeDeck.playWhenReady && activeDeck.playbackState == Player.STATE_IDLE) {
                    ensureActiveDeckPreparedAndPlaying()
                }
            }
            syncStateFromActiveDeck()
            val newId = mediaItem.mediaId
            if (newId != lastConfirmedMediaId) {
                currentTrackOrNull()?.let(onTrackStartedPlaying)
            }
            lastConfirmedMediaId = newId
            lastKnownPositionMs = 0L
            consecutiveErrorCount = 0
            failedClientsForCurrentTrack.clear()
            preResolveNextTrackIfStale()
            if (storageSettings.autoplayEnabled &&
                _uiState.value.repeatMode == RepeatModeState.OFF &&
                idx == queueTracks.lastIndex &&
                nextTrack != null
            ) {
                triggerEndlessAutoplay(seedTrack = nextTrack, autoPlayFirstAppended = false)
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            syncNormalizationEffect()
            _uiState.update { it.copy(audioSessionId = audioSessionId.coerceAtLeast(0)) }
        }

        override fun onPlayerError(error: PlaybackException) {
            handlePlayerError(error)
        }
    }

    init {
        activeDeck.addListener(activePlayerListener)
        ensurePositionTicker()
    }

    private fun createTrackSelector(videoEnabled: Boolean): DefaultTrackSelector {
        return DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !videoEnabled)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setForceHighestSupportedBitrate(true)
                .build()
        }
    }

    private fun createAudioFirstExoPlayer(
        deckName: String,
        trackSelector: DefaultTrackSelector,
    ): ExoPlayer {
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 300_000,
                /* bufferForPlaybackMs = */ 250,
                /* bufferForPlaybackAfterRebufferMs = */ 1_000,
            )
            .setTargetBufferBytes(16 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val builder = ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            // Single shared AudioFocus is managed at the DualPlayerCrossfadeController level
            // so Deck A and Deck B never trigger AUDIOFOCUS_LOSS against each other on swap/crossfade.
            .setAudioAttributes(audioAttributes, false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)

        dataSourceFactory?.let { factory ->
            builder.setMediaSourceFactory(DefaultMediaSourceFactory(factory))
        }

        return builder.build().also {
            Timber.d("Initialized %s (audio-first, shared-audio-focus, cache-backed=%b, decoder fallback=true)", deckName, dataSourceFactory != null)
        }
    }

    @Suppress("DEPRECATION")
    private fun requestSharedAudioFocus(): Boolean {
        val manager = audioManager ?: return true
        if (hasSharedAudioFocus) {
            pausedByTransientFocusLoss = false
            return true
        }
        val result = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AndroidAudioAttributes.Builder()
                            .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
                            .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAcceptsDelayedFocusGain(true)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener)
                    .build()
                    .also { audioFocusRequest = it }
                manager.requestAudioFocus(request)
            } else {
                manager.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN,
                )
            }
        } catch (t: Throwable) {
            Timber.w(t, "requestSharedAudioFocus failed — continuing playback")
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        hasSharedAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (hasSharedAudioFocus) {
            pausedByTransientFocusLoss = false
            duckedByFocusLoss = false
        }
        return hasSharedAudioFocus
    }

    @Suppress("DEPRECATION")
    private fun abandonSharedAudioFocus() {
        val manager = audioManager
        if (manager != null && hasSharedAudioFocus) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    audioFocusRequest?.let { manager.abandonAudioFocusRequest(it) }
                } else {
                    manager.abandonAudioFocus(audioFocusChangeListener)
                }
            }
        }
        hasSharedAudioFocus = false
        pausedByTransientFocusLoss = false
        duckedByFocusLoss = false
    }

    private fun handleAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasSharedAudioFocus = true
                if (duckedByFocusLoss) {
                    duckedByFocusLoss = false
                    if (!isCrossfadeRunning) {
                        activeDeck.volume = 1f
                    }
                }
                if (pausedByTransientFocusLoss) {
                    pausedByTransientFocusLoss = false
                    if (activeDeck.mediaItemCount > 0) {
                        if (activeDeck.playbackState == Player.STATE_IDLE) {
                            activeDeck.prepare()
                        }
                        activeDeck.playWhenReady = true
                        activeDeck.play()
                        syncStateFromActiveDeck()
                    }
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                duckedByFocusLoss = true
                if (!isCrossfadeRunning) {
                    activeDeck.volume = 0.25f
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (activeDeck.isPlaying || activeDeck.playWhenReady) {
                    pausedByTransientFocusLoss = true
                    lastKnownPositionMs = activeDeck.currentPosition.coerceAtLeast(0L)
                    activeDeck.pause()
                    syncStateFromActiveDeck()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                hasSharedAudioFocus = false
                pausedByTransientFocusLoss = false
                duckedByFocusLoss = false
                cancelCrossfade()
                if (activeDeck.isPlaying || activeDeck.playWhenReady) {
                    lastKnownPositionMs = activeDeck.currentPosition.coerceAtLeast(0L)
                    activeDeck.pause()
                    syncStateFromActiveDeck()
                }
            }
        }
    }

    fun updateStorageSettings(settings: EngineStorageSettings) {
        val prev = storageSettings
        storageSettings = settings
        val maxAudioBitrate = if (settings.dataSaverEnabled) 96_000 else Int.MAX_VALUE
        trackSelectorA.parameters = trackSelectorA.buildUponParameters()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !settings.videoModeEnabled || settings.dataSaverEnabled)
            .setForceHighestSupportedBitrate(!settings.dataSaverEnabled)
            .setMaxAudioBitrate(maxAudioBitrate)
            .build()
        trackSelectorB.parameters = trackSelectorB.buildUponParameters()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !settings.videoModeEnabled || settings.dataSaverEnabled)
            .setForceHighestSupportedBitrate(!settings.dataSaverEnabled)
            .setMaxAudioBitrate(maxAudioBitrate)
            .build()
        if ((settings.dataSaverEnabled && !prev.dataSaverEnabled) ||
            (settings.offlineModeEnabled && !prev.offlineModeEnabled)
        ) {
            invalidateStandbyPreBuffer("storage_policy_restricted")
        }
        _uiState.update {
            it.copy(
                offlineModeEnabled = settings.offlineModeEnabled,
                videoModeEnabled = settings.videoModeEnabled && !settings.dataSaverEnabled,
                autoplayEnabled = settings.autoplayEnabled,
            )
        }
    }

    fun playTracks(tracks: List<AudioTrack>, startIndex: Int = 0, startPositionMs: Long = 0L) {
        if (tracks.isEmpty()) return
        val safeStartMs = startPositionMs.coerceAtLeast(0L)
        invalidateStandbyPreBuffer("playTracks")
        playTracksJob?.cancel()
        playTracksJob = scope.launch {
            cancelCrossfade()
            invalidateStandbyPreBuffer("playTracks_launch")
            recoveryJob?.cancel()
            preResolveNextJob?.cancel()
            skipResolveJob?.cancel()
            pendingTargetIndex = null
            consecutiveErrorCount = 0
            failedClientsForCurrentTrack.clear()
            awaitingNetworkResume = false

            // Prefer verified local downloaded files FIRST (zero network/Innertube calls)
            val resolvedQueue = tracks.map { track ->
                val offlineUri = offlineUriResolver?.invoke(track.mediaId)
                if (offlineUri != null) {
                    track.copy(uri = offlineUri, resolvedClientName = "LOCAL_DOWNLOAD")
                } else {
                    track
                }
            }.toMutableList()
            val safeIndex = startIndex.coerceIn(0, resolvedQueue.lastIndex)
            var targetTrack = resolvedQueue[safeIndex]

            // Never try stale unverified googlevideo.com / watch URLs from Room without a client label
            if (
                !isLocalOrFileUri(targetTrack.uri) &&
                !YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(targetTrack.uri) &&
                isStaleDirectRemoteUri(targetTrack) &&
                !storageSettings.offlineModeEnabled &&
                streamRecoveryResolver != null
            ) {
                _uiState.update { it.copy(isBuffering = true, error = null) }
                val fresh = streamRecoveryResolver.invoke(targetTrack, emptySet(), null)
                if (fresh != null) {
                    resolvedQueue[safeIndex] = fresh
                    targetTrack = fresh
                }
            }

            // Populate queueTracks BEFORE any early ytiframe:// handoff so queue state stays consistent
            queueTracks = resolvedQueue.toMutableList()

            // Never hand ytiframe:// URIs to ExoPlayer — route cleanly to official YouTube IFrame Player
            if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(targetTrack.uri)) {
                abandonSharedAudioFocus()
                activeDeck.pause()
                activeDeck.stop()
                _uiState.update {
                    it.copy(
                        currentTrack = targetTrack,
                        queue = queueTracks.toList(),
                        currentIndex = safeIndex,
                        error = null,
                        isBuffering = false,
                    )
                }
                YouTubeIFrameFallbackBridge.playQueue(
                    tracks = queueTracks.toList(),
                    startIndex = safeIndex,
                    resolvedVideoId = YouTubeIFrameFallbackBridge.extractVideoId(targetTrack.uri),
                    startPositionMs = safeStartMs,
                )
                return@launch
            }

            // Enforce Offline Mode for uncached remote streams
            if (storageSettings.offlineModeEnabled && !isLocalOrFileUri(targetTrack.uri)) {
                val cached = cacheCheckResolver?.invoke(targetTrack.mediaId, targetTrack.uri) == true
                if (!cached) {
                    _uiState.update {
                        it.copy(
                            error = PlaybackErrorState(
                                mediaId = targetTrack.mediaId,
                                message = "Offline Mode active: \"${targetTrack.title}\" is not downloaded or cached.",
                                recoveryAttempt = 0,
                                canRetry = false,
                            ),
                        )
                    }
                    return@launch
                }
            }

            val mediaItems = queueTracks.map { it.toMediaItem() }
            requestSharedAudioFocus()
            activeDeck.setMediaItems(mediaItems, safeIndex, safeStartMs)
            applyDspToPlayer(activeDeck, dspSettings)
            activeDeck.volume = if (duckedByFocusLoss) 0.25f else 1f
            activeDeck.prepare()
            activeDeck.playWhenReady = true
            activeDeck.play()

            lastConfirmedMediaId = queueTracks[safeIndex].mediaId
            lastKnownPositionMs = safeStartMs
            onTrackStartedPlaying(queueTracks[safeIndex])
            syncStateFromActiveDeck()
            preResolveNextTrackIfStale()
        }
    }

    fun playSingleTrack(track: AudioTrack) {
        playTracks(listOf(track), startIndex = 0)
    }

    fun playNext(track: AudioTrack) {
        if (queueTracks.isEmpty() || activeDeck.mediaItemCount == 0) {
            playSingleTrack(track)
            return
        }
        val activeIndex = activeDeck.currentMediaItemIndex.coerceIn(0, queueTracks.lastIndex)
        if (queueTracks[activeIndex].mediaId == track.mediaId) return

        var adjustedActiveIndex = activeIndex
        for (i in queueTracks.lastIndex downTo 0) {
            if (i != adjustedActiveIndex && queueTracks[i].mediaId == track.mediaId) {
                queueTracks.removeAt(i)
                activeDeck.removeMediaItem(i)
                if (i < adjustedActiveIndex) adjustedActiveIndex--
            }
        }

        val insertIndex = (adjustedActiveIndex + 1).coerceAtMost(queueTracks.size)
        invalidateStandbyPreBuffer("playNext")
        queueTracks.add(insertIndex, track)
        activeDeck.addMediaItem(insertIndex, track.toMediaItem())
        syncStateFromActiveDeck()
        preResolveNextTrackIfStale()
    }

    fun addToQueue(track: AudioTrack) {
        if (queueTracks.isEmpty() || activeDeck.mediaItemCount == 0) {
            playSingleTrack(track)
            return
        }
        if (queueTracks.any { it.mediaId == track.mediaId }) return
        queueTracks.add(track)
        activeDeck.addMediaItem(track.toMediaItem())
        syncStateFromActiveDeck()
        preResolveQueuedTrackIfNeeded(track)
    }

    private fun preResolveQueuedTrackIfNeeded(track: AudioTrack) {
        if (storageSettings.offlineModeEnabled) return
        if (isLocalOrFileUri(track.uri) || YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(track.uri)) {
            return
        }
        val needsRemoteResolve = isStaleDirectRemoteUri(track) && streamRecoveryResolver != null
        val canCheckOffline = offlineUriResolver != null
        if (!needsRemoteResolve && !canCheckOffline) return

        scope.launch {
            val offlineUri = offlineUriResolver?.invoke(track.mediaId)
            val resolvedTrack = if (offlineUri != null && offlineUri != track.uri) {
                track.copy(uri = offlineUri, resolvedClientName = "LOCAL_DOWNLOAD")
            } else if (needsRemoteResolve) {
                streamRecoveryResolver.invoke(track, emptySet(), null)
            } else {
                null
            } ?: return@launch

            val idx = queueTracks.indexOfFirst { it.mediaId == track.mediaId }
            if (idx in queueTracks.indices) {
                queueTracks[idx] = resolvedTrack
                if (!YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(resolvedTrack.uri) &&
                    idx < activeDeck.mediaItemCount &&
                    activeDeck.currentMediaItemIndex != idx
                ) {
                    activeDeck.replaceMediaItem(idx, resolvedTrack.toMediaItem())
                }
                syncStateFromActiveDeck()
            }
        }
    }

    fun removeFromQueue(index: Int) {
        if (index !in queueTracks.indices) return
        if (queueTracks.size == 1) {
            stopAndClearQueue()
            return
        }
        invalidateStandbyPreBuffer("removeFromQueue")
        queueTracks.removeAt(index)
        activeDeck.removeMediaItem(index)
        syncStateFromActiveDeck()
        preResolveNextTrackIfStale()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.moveQueueItem(fromIndex, toIndex)
            if (fromIndex in queueTracks.indices && toIndex in queueTracks.indices) {
                val moved = queueTracks.removeAt(fromIndex)
                queueTracks.add(toIndex, moved)
            }
            return
        }
        if (fromIndex !in queueTracks.indices || toIndex !in queueTracks.indices) return
        cancelCrossfade()
        invalidateStandbyPreBuffer("moveQueueItem")
        val moved = queueTracks.removeAt(fromIndex)
        queueTracks.add(toIndex, moved)
        if (fromIndex < activeDeck.mediaItemCount && toIndex < activeDeck.mediaItemCount) {
            activeDeck.moveMediaItem(fromIndex, toIndex)
        }
        syncStateFromActiveDeck()
        preResolveNextTrackIfStale()
    }

    fun preResolveNextTrackIfStale() {
        val nextIdx = resolveUpcomingQueueIndex() ?: return
        val nextTrack = queueTracks.getOrNull(nextIdx) ?: return
        if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(nextTrack.uri)) {
            invalidateStandbyPreBuffer("next_is_ytiframe")
            return
        }
        if (isLocalOrFileUri(nextTrack.uri)) {
            prePrepareNextTrackOnStandby(nextIdx)
            return
        }
        if (storageSettings.offlineModeEnabled) {
            // In Offline Mode, still pre-prepare on standbyDeck if the track is already cached
            prePrepareNextTrackOnStandby(nextIdx)
            return
        }
        val needsRemoteResolve = isStaleDirectRemoteUri(nextTrack) && streamRecoveryResolver != null
        val canCheckOffline = offlineUriResolver != null
        if (!needsRemoteResolve && !canCheckOffline) {
            if (!storageSettings.dataSaverEnabled) {
                prePrepareNextTrackOnStandby(nextIdx)
            }
            return
        }

        preResolveNextJob?.cancel()
        preResolveNextJob = scope.launch {
            val offlineUri = offlineUriResolver?.invoke(nextTrack.mediaId)
            val resolvedTrack = if (offlineUri != null && offlineUri != nextTrack.uri) {
                nextTrack.copy(uri = offlineUri, resolvedClientName = "LOCAL_DOWNLOAD")
            } else if (needsRemoteResolve) {
                streamRecoveryResolver.invoke(nextTrack, emptySet(), null)
            } else {
                null
            }

            if (resolvedTrack != null && nextIdx in queueTracks.indices && queueTracks[nextIdx].mediaId == nextTrack.mediaId) {
                queueTracks[nextIdx] = resolvedTrack
                if (!YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(resolvedTrack.uri) &&
                    nextIdx < activeDeck.mediaItemCount &&
                    activeDeck.currentMediaItemIndex != nextIdx
                ) {
                    activeDeck.replaceMediaItem(nextIdx, resolvedTrack.toMediaItem())
                }
                syncStateFromActiveDeck()
            }

            val finalTrack = queueTracks.getOrNull(nextIdx) ?: return@launch
            if (finalTrack.mediaId != nextTrack.mediaId) return@launch
            if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(finalTrack.uri)) {
                invalidateStandbyPreBuffer("resolved_next_is_ytiframe")
                return@launch
            }
            // Pre-prepare standbyDeck immediately after resolving (unless Data Saver defers remote streams)
            if (!storageSettings.dataSaverEnabled || isLocalOrFileUri(finalTrack.uri)) {
                prePrepareNextTrackOnStandby(nextIdx)
            }
        }
    }

    fun jumpToQueueIndex(index: Int) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.jumpToQueueIndex(index)
            return
        }
        if (index !in queueTracks.indices) return
        seekAndPlayQueueIndex(index)
    }

    fun togglePlayPause() {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.togglePlayPause()
            return
        }
        if (activeDeck.mediaItemCount == 0) return
        if (activeDeck.isPlaying) {
            lastKnownPositionMs = activeDeck.currentPosition.coerceAtLeast(0L)
            activeDeck.pause()
            abandonSharedAudioFocus()
        } else {
            requestSharedAudioFocus()
            activeDeck.volume = if (duckedByFocusLoss) 0.25f else 1f
            if (activeDeck.playbackState == Player.STATE_IDLE) {
                activeDeck.prepare()
                if (lastKnownPositionMs > 0L) {
                    activeDeck.seekTo(lastKnownPositionMs)
                }
            } else if (activeDeck.playbackState == Player.STATE_ENDED) {
                activeDeck.seekTo(0L)
            }
            activeDeck.playWhenReady = true
            activeDeck.play()
        }
        syncStateFromActiveDeck()
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        lastKnownPositionMs = clamped
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.seekTo(clamped)
            return
        }
        activeDeck.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun seekBy(deltaMs: Long) {
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.seekBy(deltaMs)
            return
        }
        val currentPos = activeDeck.currentPosition.coerceAtLeast(0L)
        val rawDuration = activeDeck.duration
        val duration = if (rawDuration != C.TIME_UNSET && rawDuration > 0L) {
            rawDuration
        } else {
            _uiState.value.durationMs
        }
        val target = (currentPos + deltaMs).let { candidate ->
            if (duration > 0L) candidate.coerceIn(0L, duration) else candidate.coerceAtLeast(0L)
        }
        seekTo(target)
    }

    fun skipToNext() {
        cancelCrossfade()
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.skipToNext()
            return
        }
        if (queueTracks.isEmpty()) return
        val currentIdx = pendingTargetIndex
            ?: activeDeck.currentMediaItemIndex.takeIf { it in queueTracks.indices }
            ?: _uiState.value.currentIndex.coerceIn(0, queueTracks.lastIndex)

        val targetIndex = if (activeDeck.shuffleModeEnabled && pendingTargetIndex == null) {
            val exoNext = activeDeck.nextMediaItemIndex
            when {
                exoNext != C.INDEX_UNSET && exoNext != currentIdx && exoNext in queueTracks.indices -> exoNext
                currentIdx + 1 in queueTracks.indices -> currentIdx + 1
                _uiState.value.repeatMode == RepeatModeState.ALL -> 0
                else -> null
            }
        } else {
            when {
                currentIdx + 1 in queueTracks.indices -> currentIdx + 1
                _uiState.value.repeatMode == RepeatModeState.ALL -> 0
                else -> null
            }
        }
        if (targetIndex == null) {
            if (storageSettings.autoplayEnabled) {
                val seed = queueTracks.getOrNull(currentIdx) ?: currentTrackOrNull()
                if (seed != null) {
                    triggerEndlessAutoplay(seedTrack = seed, autoPlayFirstAppended = true)
                }
            }
            return
        }
        if (swapToPreBufferedStandbyDeck(targetIndex)) {
            return
        }
        seekAndPlayQueueIndex(targetIndex)
    }

    fun skipToPrevious() {
        cancelCrossfade()
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.skipToPrevious()
            return
        }
        if (queueTracks.isEmpty()) return
        if (pendingTargetIndex == null && activeDeck.currentPosition > 3_500L) {
            skipResolveJob?.cancel()
            activeDeck.seekTo(0L)
            ensureActiveDeckPreparedAndPlaying()
            syncStateFromActiveDeck()
            return
        }
        val currentIdx = pendingTargetIndex
            ?: activeDeck.currentMediaItemIndex.takeIf { it in queueTracks.indices }
            ?: _uiState.value.currentIndex.coerceIn(0, queueTracks.lastIndex)

        val targetIndex = if (activeDeck.shuffleModeEnabled && pendingTargetIndex == null) {
            val exoPrev = activeDeck.previousMediaItemIndex
            when {
                exoPrev != C.INDEX_UNSET && exoPrev != currentIdx && exoPrev in queueTracks.indices -> exoPrev
                currentIdx > 0 -> currentIdx - 1
                _uiState.value.repeatMode == RepeatModeState.ALL -> queueTracks.lastIndex
                else -> 0
            }
        } else {
            when {
                currentIdx > 0 -> currentIdx - 1
                _uiState.value.repeatMode == RepeatModeState.ALL -> queueTracks.lastIndex
                else -> 0
            }
        }
        seekAndPlayQueueIndex(targetIndex)
    }

    private fun ensureActiveDeckPreparedAndPlaying() {
        requestSharedAudioFocus()
        activeDeck.volume = if (duckedByFocusLoss) 0.25f else 1f
        if (activeDeck.playbackState == Player.STATE_IDLE || activeDeck.playbackState == Player.STATE_ENDED) {
            activeDeck.prepare()
        }
        activeDeck.playWhenReady = true
        activeDeck.play()
    }

    private fun seekAndPlayQueueIndex(targetIndex: Int) {
        if (targetIndex !in queueTracks.indices) return
        if (swapToPreBufferedStandbyDeck(targetIndex)) {
            return
        }
        cancelCrossfade()
        invalidateStandbyPreBuffer("seekAndPlayQueueIndex")
        recoveryJob?.cancel()
        skipResolveJob?.cancel()
        preResolveNextJob?.cancel()
        consecutiveErrorCount = 0
        failedClientsForCurrentTrack.clear()
        awaitingNetworkResume = false
        lastKnownPositionMs = 0L

        val targetTrack = queueTracks[targetIndex]
        if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(targetTrack.uri)) {
            pendingTargetIndex = null
            handoffQueueIndexToYouTubeIFrame(targetIndex)
            return
        }

        val alreadyLocal = isLocalOrFileUri(targetTrack.uri)
        val needsRemoteResolve = !alreadyLocal &&
            isStaleDirectRemoteUri(targetTrack) &&
            !storageSettings.offlineModeEnabled &&
            streamRecoveryResolver != null
        val canCheckOffline = !alreadyLocal && offlineUriResolver != null

        if (!needsRemoteResolve && !canCheckOffline) {
            pendingTargetIndex = null
            seekDeckAndStartPlaying(targetIndex, targetTrack)
            return
        }

        pendingTargetIndex = targetIndex
        _uiState.update {
            it.copy(
                currentTrack = targetTrack,
                currentIndex = targetIndex,
                positionMs = 0L,
                durationMs = targetTrack.durationMs,
                isBuffering = needsRemoteResolve,
                error = null,
                awaitingNetworkResume = false,
            )
        }

        skipResolveJob = scope.launch {
            var resolvedTrack = targetTrack
            val offlineUri = offlineUriResolver?.invoke(targetTrack.mediaId)
            if (offlineUri != null) {
                resolvedTrack = targetTrack.copy(uri = offlineUri, resolvedClientName = "LOCAL_DOWNLOAD")
            } else if (needsRemoteResolve) {
                val fresh = streamRecoveryResolver.invoke(targetTrack, emptySet(), null)
                if (fresh != null) {
                    resolvedTrack = fresh
                }
            }

            if (!isActive) return@launch
            pendingTargetIndex = null
            if (targetIndex !in queueTracks.indices || queueTracks[targetIndex].mediaId != targetTrack.mediaId) {
                return@launch
            }

            if (resolvedTrack != targetTrack) {
                queueTracks[targetIndex] = resolvedTrack
                if (!YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(resolvedTrack.uri) &&
                    targetIndex < activeDeck.mediaItemCount
                ) {
                    activeDeck.replaceMediaItem(targetIndex, resolvedTrack.toMediaItem())
                }
            }

            if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(resolvedTrack.uri)) {
                handoffQueueIndexToYouTubeIFrame(targetIndex)
                return@launch
            }

            if (storageSettings.offlineModeEnabled && !isLocalOrFileUri(resolvedTrack.uri)) {
                val cached = cacheCheckResolver?.invoke(resolvedTrack.mediaId, resolvedTrack.uri) == true
                if (!cached) {
                    _uiState.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            error = PlaybackErrorState(
                                mediaId = resolvedTrack.mediaId,
                                message = "Offline Mode active: \"${resolvedTrack.title}\" is not downloaded or cached.",
                                recoveryAttempt = 0,
                                canRetry = false,
                            ),
                        )
                    }
                    return@launch
                }
            }

            seekDeckAndStartPlaying(targetIndex, resolvedTrack)
        }
    }

    private fun seekDeckAndStartPlaying(targetIndex: Int, targetTrack: AudioTrack) {
        if (activeDeck.mediaItemCount != queueTracks.size) {
            activeDeck.setMediaItems(queueTracks.map { it.toMediaItem() }, targetIndex, 0L)
            applyDspToPlayer(activeDeck, dspSettings)
        } else {
            activeDeck.seekTo(targetIndex, 0L)
        }
        activeDeck.volume = 1f
        ensureActiveDeckPreparedAndPlaying()
        if (targetTrack.mediaId != lastConfirmedMediaId) {
            lastConfirmedMediaId = targetTrack.mediaId
            onTrackStartedPlaying(targetTrack)
        }
        syncStateFromActiveDeck()
        preResolveNextTrackIfStale()
    }

    private fun handoffQueueIndexToYouTubeIFrame(index: Int) {
        val target = queueTracks.getOrNull(index) ?: return
        invalidateStandbyPreBuffer("handoff_ytiframe")
        abandonSharedAudioFocus()
        activeDeck.pause()
        activeDeck.stop()
        _uiState.update {
            it.copy(
                currentTrack = target,
                queue = queueTracks.toList(),
                currentIndex = index,
                error = null,
                isBuffering = false,
            )
        }
        YouTubeIFrameFallbackBridge.playQueue(
            tracks = queueTracks.toList(),
            startIndex = index,
            resolvedVideoId = YouTubeIFrameFallbackBridge.extractVideoId(target.uri),
        )
    }

    /**
     * Cycles shuffle mode cleanly: OFF -> SHUFFLE -> SMART_SHUFFLE -> OFF.
     * In Smart Shuffle mode, related recommendations are interleaved into the upcoming queue.
     */
    fun toggleShuffle() {
        invalidateStandbyPreBuffer("toggleShuffle")
        val currentState = _uiState.value
        when {
            !currentState.shuffleEnabled -> {
                activeDeck.shuffleModeEnabled = true
                standbyDeck.shuffleModeEnabled = true
                _uiState.update { it.copy(shuffleEnabled = true, smartShuffleEnabled = false) }
            }
            currentState.shuffleEnabled && !currentState.smartShuffleEnabled -> {
                activeDeck.shuffleModeEnabled = true
                standbyDeck.shuffleModeEnabled = true
                _uiState.update { it.copy(shuffleEnabled = true, smartShuffleEnabled = true) }
                interleaveSmartShuffleTracks()
            }
            else -> {
                smartShuffleJob?.cancel()
                activeDeck.shuffleModeEnabled = false
                standbyDeck.shuffleModeEnabled = false
                _uiState.update { it.copy(shuffleEnabled = false, smartShuffleEnabled = false) }
            }
        }
        preResolveNextTrackIfStale()
    }

    fun triggerEndlessAutoplay(
        seedTrack: AudioTrack,
        autoPlayFirstAppended: Boolean = false,
    ) {
        if (storageSettings.offlineModeEnabled) return
        val resolver = relatedTracksResolver ?: return
        if (autoplayJob?.isActive == true) return

        autoplayJob = scope.launch {
            _uiState.update { it.copy(isFetchingAutoplay = true) }
            try {
                val existingIds = queueTracks.mapTo(HashSet()) { it.mediaId }
                val fetched = runCatching { resolver.invoke(seedTrack, existingIds) }
                    .getOrDefault(emptyList())
                    .filter { it.mediaId.isNotBlank() && it.mediaId !in existingIds }
                    .distinctBy { it.mediaId }
                    .take(8)

                if (fetched.isNotEmpty()) {
                    val startAppendIndex = queueTracks.size
                    queueTracks.addAll(fetched)
                    activeDeck.addMediaItems(fetched.map { it.toMediaItem() })
                    syncStateFromActiveDeck()
                    if (autoPlayFirstAppended && startAppendIndex in queueTracks.indices) {
                        seekAndPlayQueueIndex(startAppendIndex)
                    } else {
                        preResolveNextTrackIfStale()
                    }
                }
            } finally {
                _uiState.update { it.copy(isFetchingAutoplay = false) }
            }
        }
    }

    private fun interleaveSmartShuffleTracks() {
        if (storageSettings.offlineModeEnabled) return
        val resolver = relatedTracksResolver ?: return
        val seed = currentTrackOrNull() ?: queueTracks.firstOrNull() ?: return

        smartShuffleJob?.cancel()
        smartShuffleJob = scope.launch {
            _uiState.update { it.copy(isFetchingAutoplay = true) }
            try {
                val existingIds = queueTracks.mapTo(HashSet()) { it.mediaId }
                val recommendations = runCatching { resolver.invoke(seed, existingIds) }
                    .getOrDefault(emptyList())
                    .filter { it.mediaId.isNotBlank() && it.mediaId !in existingIds }
                    .distinctBy { it.mediaId }
                    .take(5)

                if (recommendations.isEmpty() || !_uiState.value.smartShuffleEnabled) return@launch

                val activeIdx = activeDeck.currentMediaItemIndex.coerceIn(0, queueTracks.lastIndex.coerceAtLeast(0))
                var cursor = activeIdx + 2
                recommendations.forEach { rec ->
                    val insertAt = cursor.coerceAtMost(queueTracks.size)
                    queueTracks.add(insertAt, rec)
                    if (insertAt <= activeDeck.mediaItemCount) {
                        activeDeck.addMediaItem(insertAt, rec.toMediaItem())
                    } else {
                        activeDeck.addMediaItem(rec.toMediaItem())
                    }
                    cursor = insertAt + 3
                }
                syncStateFromActiveDeck()
                preResolveNextTrackIfStale()
            } finally {
                _uiState.update { it.copy(isFetchingAutoplay = false) }
            }
        }
    }

    fun cycleRepeatMode() {
        invalidateStandbyPreBuffer("cycleRepeatMode")
        val nextMode = when (_uiState.value.repeatMode) {
            RepeatModeState.OFF -> RepeatModeState.ALL
            RepeatModeState.ALL -> RepeatModeState.ONE
            RepeatModeState.ONE -> RepeatModeState.OFF
        }
        val playerRepeat = when (nextMode) {
            RepeatModeState.OFF -> Player.REPEAT_MODE_OFF
            RepeatModeState.ALL -> Player.REPEAT_MODE_ALL
            RepeatModeState.ONE -> Player.REPEAT_MODE_ONE
        }
        activeDeck.repeatMode = playerRepeat
        standbyDeck.repeatMode = playerRepeat
        _uiState.update { it.copy(repeatMode = nextMode) }
        preResolveNextTrackIfStale()
    }

    fun updateDspSettings(newSettings: DspSettings) {
        dspSettings = newSettings
        applyDspToPlayer(deckA, newSettings)
        applyDspToPlayer(deckB, newSettings)
        syncNormalizationEffect()
        _uiState.update { it.copy(dspSettings = newSettings) }
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes <= 0) {
            sleepTimerTargetEndMs = 0L
            _uiState.update { it.copy(sleepTimerRemainingMs = null, sleepTimerEndOfTrack = false) }
            return
        }
        sleepTimerTargetEndMs = System.currentTimeMillis() + minutes * 60_000L
        _uiState.update {
            it.copy(
                sleepTimerEndOfTrack = false,
                sleepTimerRemainingMs = (sleepTimerTargetEndMs - System.currentTimeMillis()).coerceAtLeast(0L),
            )
        }
        launchSleepCountdownJob()
    }

    fun startSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerTargetEndMs = 0L
        _uiState.update {
            it.copy(
                sleepTimerRemainingMs = null,
                sleepTimerEndOfTrack = true,
            )
        }
    }

    fun extendSleepTimer(addMinutes: Int) {
        if (addMinutes <= 0) return
        val currentRemaining = _uiState.value.sleepTimerRemainingMs
        if (currentRemaining == null || sleepTimerTargetEndMs <= System.currentTimeMillis()) {
            startSleepTimer(addMinutes)
            return
        }
        sleepTimerTargetEndMs += addMinutes * 60_000L
        _uiState.update {
            it.copy(
                sleepTimerEndOfTrack = false,
                sleepTimerRemainingMs = (sleepTimerTargetEndMs - System.currentTimeMillis()).coerceAtLeast(0L),
            )
        }
        if (sleepTimerJob?.isActive != true) {
            launchSleepCountdownJob()
        }
    }

    private fun launchSleepCountdownJob() {
        sleepTimerJob?.cancel()
        sleepTimerJob = scope.launch {
            while (isActive) {
                val remaining = sleepTimerTargetEndMs - System.currentTimeMillis()
                if (remaining <= 0L) {
                    val steps = 20
                    val initialVolume = activeDeck.volume
                    for (i in steps downTo 0) {
                        val factor = i.toFloat() / steps
                        activeDeck.volume = initialVolume * factor
                        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                            YouTubeIFrameFallbackBridge.setVolumePercent((factor * 100).toInt())
                        }
                        delay(100L)
                    }
                    activeDeck.pause()
                    activeDeck.volume = 1f
                    if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                        YouTubeIFrameFallbackBridge.pause()
                        YouTubeIFrameFallbackBridge.setVolumePercent(100)
                    }
                    sleepTimerTargetEndMs = 0L
                    _uiState.update {
                        it.copy(
                            sleepTimerRemainingMs = null,
                            sleepTimerEndOfTrack = false,
                            isPlaying = false,
                        )
                    }
                    break
                }
                _uiState.update { it.copy(sleepTimerRemainingMs = remaining) }
                delay(1000L)
            }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerTargetEndMs = 0L
        _uiState.update { it.copy(sleepTimerRemainingMs = null, sleepTimerEndOfTrack = false) }
    }

    /**
     * Atomically checks and consumes an active End-of-Track sleep timer (used by
     * [YouTubeIFrameFallbackBridge] when a `ytiframe://` track finishes).
     */
    fun consumeSleepTimerEndOfTrack(): Boolean {
        if (!_uiState.value.sleepTimerEndOfTrack) return false
        _uiState.update { it.copy(sleepTimerEndOfTrack = false, isPlaying = false) }
        return true
    }

    /**
     * Called by [PlayerServiceModern]'s ConnectivityManager callback when network access returns.
     * Automatically recovers and resumes interrupted streams at [lastKnownPositionMs] without restarting.
     */
    fun onNetworkRestored() {
        if (!awaitingNetworkResume || !storageSettings.autoResumeOnNetworkRestore || storageSettings.offlineModeEnabled) {
            return
        }
        Timber.i("Network restored — auto-resuming interrupted stream at %d ms", lastKnownPositionMs)
        retryCurrentTrack()
    }

    fun retryCurrentTrack() {
        val currentIdx = activeDeck.currentMediaItemIndex
        if (currentIdx !in queueTracks.indices) return
        val failingTrack = queueTracks[currentIdx]
        consecutiveErrorCount = 0
        failedClientsForCurrentTrack.clear()
        awaitingNetworkResume = false
        _uiState.update { it.copy(error = null, awaitingNetworkResume = false) }

        recoveryJob?.cancel()
        recoveryJob = scope.launch {
            if (!isLocalOrFileUri(failingTrack.uri) && streamRecoveryResolver != null) {
                val recovered = streamRecoveryResolver.invoke(failingTrack, emptySet(), null)
                if (recovered != null) {
                    if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(recovered.uri)) {
                        queueTracks[currentIdx] = recovered
                        handoffQueueIndexToYouTubeIFrame(currentIdx)
                    } else {
                        replaceTrackInPlaceAndResume(currentIdx, recovered, lastKnownPositionMs)
                    }
                    return@launch
                }
            }
            requestSharedAudioFocus()
            if (lastKnownPositionMs > 0L) {
                activeDeck.seekTo(currentIdx, lastKnownPositionMs)
            }
            activeDeck.volume = if (duckedByFocusLoss) 0.25f else 1f
            activeDeck.prepare()
            activeDeck.playWhenReady = true
            activeDeck.play()
        }
    }

    fun stopAndClearQueue() {
        cancelCrossfade()
        recoveryJob?.cancel()
        preResolveNextJob?.cancel()
        skipResolveJob?.cancel()
        pendingTargetIndex = null
        queueTracks.clear()
        invalidateStandbyPreBuffer("stopAndClearQueue")
        abandonSharedAudioFocus()
        activeDeck.stop()
        activeDeck.clearMediaItems()
        standbyDeck.stop()
        standbyDeck.clearMediaItems()
        invalidateStandbyPreBuffer("stopAndClearQueue_post")
        lastKnownPositionMs = 0L
        lastConfirmedMediaId = null
        consecutiveErrorCount = 0
        failedClientsForCurrentTrack.clear()
        awaitingNetworkResume = false
        _uiState.update {
            it.copy(
                currentTrack = null,
                queue = emptyList(),
                currentIndex = -1,
                isPlaying = false,
                isBuffering = false,
                awaitingNetworkResume = false,
                positionMs = 0L,
                durationMs = 0L,
                error = null,
            )
        }
    }

    internal fun extractHttpStatusCode(error: PlaybackException): Int? =
        Companion.extractHttpStatusCode(error)

    internal fun formatPlaybackErrorMessage(
        error: PlaybackException,
        httpStatusCode: Int?,
        clientName: String?,
        recovering: Boolean = false,
    ): String = Companion.formatPlaybackErrorMessage(error, httpStatusCode, clientName, recovering)

    private fun handlePlayerError(error: PlaybackException) {
        val currentIdx = activeDeck.currentMediaItemIndex
        val failingTrack = queueTracks.getOrNull(currentIdx) ?: currentTrackOrNull()
        val mediaId = failingTrack?.mediaId ?: lastConfirmedMediaId.orEmpty()
        val httpStatusCode = extractHttpStatusCode(error)
        val failingClient = failingTrack?.resolvedClientName
        if (!failingClient.isNullOrBlank()) {
            failedClientsForCurrentTrack.add(failingClient)
        }
        consecutiveErrorCount++

        val detailedMsg = formatPlaybackErrorMessage(
            error = error,
            httpStatusCode = httpStatusCode,
            clientName = failingClient,
            recovering = false,
        )
        Timber.e(
            error,
            "PlaybackException on %s: %s (attempt=%d, failedClients=%s)",
            mediaId,
            detailedMsg,
            consecutiveErrorCount,
            failedClientsForCurrentTrack.joinToString(),
        )

        val isBadHttp = httpStatusCode != null || error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        val isNetworkError = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
            isBadHttp
        // Walk the full fallback chain (ANDROID_VR -> TVHTML5 -> NEWPIPE -> IOS -> OMADA) on ANY
        // remote network/IO/HTTP error — even when clientName is blank ("DIRECT").
        val maxFallbackAttempts = if (isNetworkError) 5 else 2

        val isRemoteTrack = failingTrack != null && !isLocalOrFileUri(failingTrack.uri)
        val canAutoRecover = isRemoteTrack &&
            !storageSettings.offlineModeEnabled &&
            streamRecoveryResolver != null

        val tryYouTubeIFrameFallback: () -> Boolean = {
            if (isRemoteTrack && !storageSettings.offlineModeEnabled) {
                val fallbackVideoId = extractFallbackYouTubeVideoId(failingTrack)
                if (fallbackVideoId != null && currentIdx in queueTracks.indices) {
                    Timber.i(
                        "Direct streams exhausted for %s (%s) — automatically handing off to YouTubeIFrameFallbackBridge (videoId=%s)",
                        mediaId,
                        detailedMsg,
                        fallbackVideoId,
                    )
                    val iframeTrack = failingTrack.copy(
                        uri = "${YouTubeIFrameFallbackBridge.SCHEME_PREFIX}$fallbackVideoId",
                        resolvedClientName = "YOUTUBE_IFRAME",
                    )
                    queueTracks[currentIdx] = iframeTrack
                    consecutiveErrorCount = 0
                    failedClientsForCurrentTrack.clear()
                    awaitingNetworkResume = false
                    abandonSharedAudioFocus()
                    activeDeck.pause()
                    activeDeck.stop()
                    _uiState.update {
                        it.copy(
                            currentTrack = iframeTrack,
                            queue = queueTracks.toList(),
                            currentIndex = currentIdx,
                            isBuffering = false,
                            awaitingNetworkResume = false,
                            error = null,
                        )
                    }
                    YouTubeIFrameFallbackBridge.playQueue(
                        tracks = queueTracks.toList(),
                        startIndex = currentIdx,
                        resolvedVideoId = fallbackVideoId,
                    )
                    true
                } else {
                    false
                }
            } else {
                false
            }
        }

        if (consecutiveErrorCount <= maxFallbackAttempts && failingTrack != null && canAutoRecover) {
            // Hide the red error banner during automatic fallback recovery — show normal buffering only
            _uiState.update {
                it.copy(
                    isBuffering = true,
                    awaitingNetworkResume = false,
                    error = null,
                )
            }
            recoveryJob?.cancel()
            recoveryJob = scope.launch {
                delay(if (httpStatusCode == 403 || error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED) 120L else 300L)
                // Evict cached URL & resolve via the NEXT client in the fallback chain
                val fresh = streamRecoveryResolver.invoke(
                    failingTrack,
                    failedClientsForCurrentTrack.toSet(),
                    httpStatusCode,
                )
                if (fresh != null && currentIdx in queueTracks.indices) {
                    if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(fresh.uri)) {
                        queueTracks[currentIdx] = fresh
                        _uiState.update { it.copy(error = null, isBuffering = false) }
                        handoffQueueIndexToYouTubeIFrame(currentIdx)
                    } else {
                        replaceTrackInPlaceAndResume(currentIdx, fresh, lastKnownPositionMs)
                    }
                    return@launch
                }
                // All direct fallback clients returned null — automatically escalate to YouTubeIFrameFallbackBridge
                if (tryYouTubeIFrameFallback()) {
                    return@launch
                }
                // Only if YouTube IFrame fallback is not applicable (e.g. non-YouTube track), show error
                if (isNetworkError && !isBadHttp) {
                    awaitingNetworkResume = true
                    _uiState.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            awaitingNetworkResume = true,
                            error = PlaybackErrorState(
                                mediaId = mediaId,
                                message = "$detailedMsg — will auto-resume when online.",
                                recoveryAttempt = consecutiveErrorCount,
                                canRetry = true,
                            ),
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            error = PlaybackErrorState(
                                mediaId = mediaId,
                                message = detailedMsg,
                                recoveryAttempt = consecutiveErrorCount,
                                canRetry = true,
                            ),
                        )
                    }
                }
            }
        } else if (isNetworkError && tryYouTubeIFrameFallback()) {
            // Exhausted direct attempts (or no streamRecoveryResolver) on remote YouTube track -> IFrame fallback
            return
        } else if (activeDeck.hasNextMediaItem() && !isNetworkError && !canAutoRecover) {
            Timber.w("Skipping unplayable track %s after %d attempts (%s)", mediaId, consecutiveErrorCount, detailedMsg)
            consecutiveErrorCount = 0
            failedClientsForCurrentTrack.clear()
            _uiState.update {
                it.copy(
                    isBuffering = false,
                    error = PlaybackErrorState(
                        mediaId = mediaId,
                        message = "Skipped unplayable track: $detailedMsg",
                        recoveryAttempt = consecutiveErrorCount,
                        canRetry = true,
                    ),
                )
            }
            activeDeck.seekToNextMediaItem()
            activeDeck.prepare()
            activeDeck.play()
        } else {
            awaitingNetworkResume = isNetworkError && !isBadHttp
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    awaitingNetworkResume = isNetworkError && !isBadHttp,
                    error = PlaybackErrorState(
                        mediaId = mediaId,
                        message = detailedMsg,
                        recoveryAttempt = consecutiveErrorCount,
                        canRetry = true,
                    ),
                )
            }
        }
    }

    internal fun simulatePlayerErrorForTests(error: PlaybackException) {
        handlePlayerError(error)
    }

    internal fun simulatePlaybackEndedForTests() {
        activePlayerListener.onPlaybackStateChanged(Player.STATE_ENDED)
    }

    internal fun triggerPreBufferCheckForTests(positionMs: Long, durationMs: Long) {
        maybePreBufferNextTrack(positionMs = positionMs, durationMs = durationMs, ignoreIsPlaying = true)
    }

    private fun isMeteredNetwork(): Boolean {
        isMeteredNetworkChecker?.let { return it.invoke() }
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.isActiveNetworkMetered == true
        }.getOrDefault(false)
    }

    private fun resolveUpcomingQueueIndex(): Int? {
        if (queueTracks.size < 2) return null
        if (_uiState.value.repeatMode == RepeatModeState.ONE) return null
        if (_uiState.value.sleepTimerEndOfTrack) return null

        val currentIdx = pendingTargetIndex
            ?: activeDeck.currentMediaItemIndex.takeIf { it in queueTracks.indices }
            ?: _uiState.value.currentIndex.takeIf { it in queueTracks.indices }
            ?: return null

        val exoNext = if (pendingTargetIndex == null) activeDeck.nextMediaItemIndex else C.INDEX_UNSET
        val candidate = when {
            exoNext != C.INDEX_UNSET && exoNext != currentIdx && exoNext in queueTracks.indices -> exoNext
            currentIdx + 1 in queueTracks.indices -> currentIdx + 1
            _uiState.value.repeatMode == RepeatModeState.ALL -> 0
            else -> null
        }
        return candidate?.takeIf { it != currentIdx && it in queueTracks.indices }
    }

    private fun invalidateStandbyPreBuffer(reason: String = "queue_changed") {
        preBufferJob?.cancel()
        preBufferJob = null
        val hadPreBuffer = preBufferedMediaId != null || preBufferedQueueIndex != C.INDEX_UNSET
        preBufferedMediaId = null
        preBufferedUri = null
        preBufferedQueueIndex = C.INDEX_UNSET
        if (!isCrossfadeRunning && (hadPreBuffer || standbyDeck.mediaItemCount > 0)) {
            standbyDeck.playWhenReady = false
            standbyDeck.stop()
            standbyDeck.clearMediaItems()
            standbyDeck.volume = 1f
            Timber.d("Invalidated standbyDeck pre-buffer (%s)", reason)
        }
    }

    private fun isStandbyPreBufferedFor(targetIndex: Int, mediaId: String): Boolean {
        if (isCrossfadeRunning) return false
        if (preBufferedMediaId != mediaId || preBufferedQueueIndex != targetIndex) return false
        if (standbyDeck.playerError != null) return false
        val state = standbyDeck.playbackState
        if (state != Player.STATE_READY && state != Player.STATE_BUFFERING) return false
        return standbyDeck.currentMediaItem?.mediaId == mediaId
    }

    private fun prePrepareNextTrackOnStandby(nextIndex: Int) {
        if (isCrossfadeRunning || YouTubeIFrameFallbackBridge.state.value.isActive) return
        val nextTrack = queueTracks.getOrNull(nextIndex) ?: return
        if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(nextTrack.uri)) {
            invalidateStandbyPreBuffer("skip_ytiframe")
            return
        }
        if (preBufferedQueueIndex == nextIndex &&
            preBufferedMediaId == nextTrack.mediaId &&
            preBufferedUri == nextTrack.uri &&
            standbyDeck.playerError == null &&
            (standbyDeck.playbackState == Player.STATE_READY || standbyDeck.playbackState == Player.STATE_BUFFERING)
        ) {
            return
        }

        preBufferJob?.cancel()
        preBufferJob = scope.launch {
            var targetTrack = nextTrack

            // Prefer verified local download or fresh stream URL if stale
            if (!isLocalOrFileUri(targetTrack.uri)) {
                val offlineUri = offlineUriResolver?.invoke(targetTrack.mediaId)
                if (offlineUri != null) {
                    targetTrack = targetTrack.copy(uri = offlineUri, resolvedClientName = "LOCAL_DOWNLOAD")
                } else if (!storageSettings.offlineModeEnabled &&
                    isStaleDirectRemoteUri(targetTrack) &&
                    streamRecoveryResolver != null
                ) {
                    val fresh = streamRecoveryResolver.invoke(targetTrack, emptySet(), null)
                    if (fresh != null) {
                        targetTrack = fresh
                    }
                }
            }

            if (!isActive || isCrossfadeRunning || YouTubeIFrameFallbackBridge.state.value.isActive) return@launch
            if (nextIndex !in queueTracks.indices || queueTracks[nextIndex].mediaId != nextTrack.mediaId) {
                return@launch
            }
            if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(targetTrack.uri)) {
                invalidateStandbyPreBuffer("skip_ytiframe_resolved")
                return@launch
            }

            val isLocal = isLocalOrFileUri(targetTrack.uri)
            if (!isLocal) {
                val isCached = cacheCheckResolver?.invoke(targetTrack.mediaId, targetTrack.uri) == true
                // Guard: Offline Mode skips uncached remote streams
                if (storageSettings.offlineModeEnabled && !isCached) {
                    Timber.d("Skipping standby pre-buffer for uncached track %s in Offline Mode", targetTrack.mediaId)
                    return@launch
                }
                // Guard: Data Saver skips remote uncached pre-buffering on metered connections
                if (storageSettings.dataSaverEnabled && !isCached && isMeteredNetwork()) {
                    Timber.d("Skipping standby pre-buffer for %s under Data Saver on metered network", targetTrack.mediaId)
                    return@launch
                }
            }

            // Persist resolved URI back into the queue & activeDeck if it improved
            if (targetTrack != nextTrack) {
                queueTracks[nextIndex] = targetTrack
                if (nextIndex < activeDeck.mediaItemCount && activeDeck.currentMediaItemIndex != nextIndex) {
                    activeDeck.replaceMediaItem(nextIndex, targetTrack.toMediaItem())
                }
                syncStateFromActiveDeck()
            }

            // Skip redundant re-prepare if already prepared with exact same media & URI
            if (preBufferedQueueIndex == nextIndex &&
                preBufferedMediaId == targetTrack.mediaId &&
                preBufferedUri == targetTrack.uri &&
                standbyDeck.playerError == null &&
                (standbyDeck.playbackState == Player.STATE_READY || standbyDeck.playbackState == Player.STATE_BUFFERING)
            ) {
                return@launch
            }

            preBufferedMediaId = targetTrack.mediaId
            preBufferedUri = targetTrack.uri
            preBufferedQueueIndex = nextIndex

            standbyDeck.stop()
            standbyDeck.setMediaItem(targetTrack.toMediaItem())
            standbyDeck.shuffleModeEnabled = activeDeck.shuffleModeEnabled
            standbyDeck.repeatMode = activeDeck.repeatMode
            applyDspToPlayer(standbyDeck, dspSettings)
            standbyDeck.playWhenReady = false
            standbyDeck.volume = 0f
            standbyDeck.prepare()

            Timber.d(
                "Pre-preparing next track '%s' (%s, idx=%d) on standbyDeck",
                targetTrack.title,
                targetTrack.mediaId,
                nextIndex,
            )
        }
    }

    private fun swapToPreBufferedStandbyDeck(targetIndex: Int): Boolean {
        val targetTrack = queueTracks.getOrNull(targetIndex) ?: return false
        if (!isStandbyPreBufferedFor(targetIndex, targetTrack.mediaId)) return false

        cancelCrossfade()
        recoveryJob?.cancel()
        skipResolveJob?.cancel()
        preResolveNextJob?.cancel()
        preBufferJob?.cancel()
        pendingTargetIndex = null
        consecutiveErrorCount = 0
        failedClientsForCurrentTrack.clear()
        awaitingNetworkResume = false
        lastKnownPositionMs = 0L

        val outgoing = activeDeck
        val incoming = standbyDeck
        val incomingDeckLabel = if (incoming === deckA) "Deck A" else "Deck B"
        val wasShuffle = outgoing.shuffleModeEnabled
        val wasRepeat = outgoing.repeatMode

        preBufferedMediaId = null
        preBufferedUri = null
        preBufferedQueueIndex = C.INDEX_UNSET

        outgoing.removeListener(activePlayerListener)
        outgoing.pause()
        outgoing.stop()
        outgoing.clearMediaItems()
        outgoing.volume = 1f

        // Splice full queue around index 0 (already pre-buffered in incoming) without re-buffering
        if (incoming.mediaItemCount == 1 && incoming.currentMediaItem?.mediaId == targetTrack.mediaId) {
            val beforeItems = if (targetIndex > 0) {
                queueTracks.subList(0, targetIndex).map { it.toMediaItem() }
            } else {
                emptyList()
            }
            val afterItems = if (targetIndex + 1 < queueTracks.size) {
                queueTracks.subList(targetIndex + 1, queueTracks.size).map { it.toMediaItem() }
            } else {
                emptyList()
            }
            if (beforeItems.isNotEmpty()) {
                incoming.addMediaItems(0, beforeItems)
            }
            if (afterItems.isNotEmpty()) {
                incoming.addMediaItems(afterItems)
            }
        } else {
            incoming.setMediaItems(queueTracks.map { it.toMediaItem() }, targetIndex, 0L)
        }

        incoming.shuffleModeEnabled = wasShuffle
        incoming.repeatMode = wasRepeat
        applyDspToPlayer(incoming, dspSettings)
        requestSharedAudioFocus()
        incoming.volume = if (duckedByFocusLoss) 0.25f else 1f
        incoming.addListener(activePlayerListener)

        activeDeck = incoming
        standbyDeck = outgoing
        activeDeckName = incomingDeckLabel

        if (incoming.playbackState == Player.STATE_IDLE || incoming.playbackState == Player.STATE_ENDED) {
            incoming.prepare()
        }
        incoming.playWhenReady = true
        incoming.play()

        if (targetTrack.mediaId != lastConfirmedMediaId) {
            lastConfirmedMediaId = targetTrack.mediaId
            onTrackStartedPlaying(targetTrack)
        }
        if (incoming.playbackState == Player.STATE_READY) {
            onTrackPlaybackReady(targetTrack)
        }

        onActivePlayerSwapped(activeDeck)
        syncNormalizationEffect()
        syncStateFromActiveDeck()
        ensurePositionTicker()

        Timber.i(
            "Seamless pre-buffered deck swap to '%s' (%s) on %s (state=%d)",
            targetTrack.title,
            targetTrack.mediaId,
            activeDeckName,
            incoming.playbackState,
        )

        preResolveNextTrackIfStale()
        return true
    }

    private fun maybePreBufferNextTrack(
        positionMs: Long,
        durationMs: Long,
        ignoreIsPlaying: Boolean = false,
    ) {
        if (isCrossfadeRunning || (!ignoreIsPlaying && !activeDeck.isPlaying)) return
        if (YouTubeIFrameFallbackBridge.state.value.isActive) return
        if (_uiState.value.repeatMode == RepeatModeState.ONE) return
        if (_uiState.value.sleepTimerEndOfTrack) return
        if (durationMs <= 0L) return

        val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
        val thresholdMs = if (storageSettings.dataSaverEnabled) {
            DATA_SAVER_PREBUFFER_WINDOW_MS
        } else {
            PREBUFFER_WINDOW_MS
        }
        if (remainingMs > thresholdMs) return

        val nextIdx = resolveUpcomingQueueIndex() ?: return
        prePrepareNextTrackOnStandby(nextIdx)
    }

    private fun replaceTrackInPlaceAndResume(index: Int, updatedTrack: AudioTrack, resumePosMs: Long) {
        if (index !in queueTracks.indices) return
        val safeResumePosMs = if (updatedTrack.mediaId != lastConfirmedMediaId) {
            0L
        } else {
            resumePosMs.coerceAtLeast(0L)
        }
        lastConfirmedMediaId = updatedTrack.mediaId
        lastKnownPositionMs = safeResumePosMs
        queueTracks[index] = updatedTrack
        if (index < activeDeck.mediaItemCount) {
            activeDeck.replaceMediaItem(index, updatedTrack.toMediaItem())
        } else {
            activeDeck.setMediaItems(queueTracks.map { it.toMediaItem() }, index, safeResumePosMs)
        }
        requestSharedAudioFocus()
        activeDeck.seekTo(index, safeResumePosMs)
        activeDeck.volume = if (duckedByFocusLoss) 0.25f else 1f
        activeDeck.prepare()
        activeDeck.playWhenReady = true
        activeDeck.play()
        syncStateFromActiveDeck()
    }

    private fun ensurePositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (isActive) {
                val pos = activeDeck.currentPosition.coerceAtLeast(0L)
                val dur = activeDeck.duration.takeIf { it > 0 && it != C.TIME_UNSET }
                    ?: currentTrackOrNull()?.durationMs
                    ?: 0L

                if (activeDeck.isPlaying) {
                    lastKnownPositionMs = pos
                }

                _uiState.update {
                    if (it.positionMs != pos || it.durationMs != dur) {
                        it.copy(positionMs = pos, durationMs = dur)
                    } else {
                        it
                    }
                }

                maybePreBufferNextTrack(positionMs = pos, durationMs = dur)
                maybeTriggerCrossfade(positionMs = pos, durationMs = dur)
                delay(250L)
            }
        }
    }

    private fun maybeTriggerCrossfade(positionMs: Long, durationMs: Long) {
        val crossfadeMs = dspSettings.crossfadeDurationMs
        if (crossfadeMs <= 0L || isCrossfadeRunning || !activeDeck.isPlaying) return
        if (durationMs <= crossfadeMs + 1_500L) return
        if (_uiState.value.repeatMode == RepeatModeState.ONE) return
        if (_uiState.value.sleepTimerEndOfTrack) return

        val remainingMs = durationMs - positionMs
        if (remainingMs in 150L..crossfadeMs) {
            val nextIndex = activeDeck.nextMediaItemIndex
            if (nextIndex != C.INDEX_UNSET && nextIndex in queueTracks.indices) {
                beginDualDeckCrossfade(nextIndex, remainingMs.coerceAtLeast(300L))
            }
        }
    }

    private fun beginDualDeckCrossfade(nextIndex: Int, fadeDurationMs: Long) {
        val nextTrack = queueTracks.getOrNull(nextIndex) ?: return
        // Never crossfade a ytiframe:// track into ExoPlayer — let normal transition hand off cleanly
        if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(nextTrack.uri)) return

        val alreadyPreBuffered = isStandbyPreBufferedFor(nextIndex, nextTrack.mediaId)
        preBufferJob?.cancel()
        preBufferJob = null
        preBufferedMediaId = null
        preBufferedUri = null
        preBufferedQueueIndex = C.INDEX_UNSET

        isCrossfadeRunning = true
        _uiState.update { it.copy(isCrossfading = true) }

        val outgoing = activeDeck
        val incoming = standbyDeck
        val incomingDeckLabel = if (incoming === deckA) "Deck A" else "Deck B"

        crossfadeJob?.cancel()
        crossfadeJob = scope.launch {
            // Guard against uncached remote tracks in Offline Mode
            if (storageSettings.offlineModeEnabled && !isLocalOrFileUri(nextTrack.uri)) {
                val cached = cacheCheckResolver?.invoke(nextTrack.mediaId, nextTrack.uri) == true
                if (!cached) {
                    isCrossfadeRunning = false
                    _uiState.update { it.copy(isCrossfading = false) }
                    return@launch
                }
            }

            if (alreadyPreBuffered && incoming.mediaItemCount == 1 && incoming.currentMediaItem?.mediaId == nextTrack.mediaId) {
                // Reuse pre-buffered standbyDeck without resetting its buffered audio pipeline
                val beforeItems = if (nextIndex > 0) {
                    queueTracks.subList(0, nextIndex).map { it.toMediaItem() }
                } else {
                    emptyList()
                }
                val afterItems = if (nextIndex + 1 < queueTracks.size) {
                    queueTracks.subList(nextIndex + 1, queueTracks.size).map { it.toMediaItem() }
                } else {
                    emptyList()
                }
                if (beforeItems.isNotEmpty()) incoming.addMediaItems(0, beforeItems)
                if (afterItems.isNotEmpty()) incoming.addMediaItems(afterItems)
                incoming.shuffleModeEnabled = outgoing.shuffleModeEnabled
                incoming.repeatMode = outgoing.repeatMode
                applyDspToPlayer(incoming, dspSettings)
                incoming.volume = 0f
                incoming.playWhenReady = false
            } else {
                val mediaItems = queueTracks.map { it.toMediaItem() }
                incoming.setMediaItems(mediaItems, nextIndex, 0L)
                incoming.shuffleModeEnabled = outgoing.shuffleModeEnabled
                incoming.repeatMode = outgoing.repeatMode
                applyDspToPlayer(incoming, dspSettings)
                incoming.volume = 0f
                incoming.prepare()
                incoming.playWhenReady = false
            }

            // Wait up to 2 seconds for incoming deck to reach Player.STATE_READY before fading out outgoing
            var waitedMs = 0L
            val maxReadyWaitMs = 2_000L
            while (
                isActive &&
                waitedMs < maxReadyWaitMs &&
                incoming.playbackState != Player.STATE_READY &&
                incoming.playbackState != Player.STATE_ENDED &&
                incoming.playerError == null
            ) {
                delay(40L)
                waitedMs += 40L
            }

            if (incoming.playbackState != Player.STATE_READY || incoming.playerError != null) {
                Timber.w(
                    "Aborting crossfade to %s — incoming deck not ready within %dms (state=%d)",
                    nextTrack.mediaId,
                    waitedMs,
                    incoming.playbackState,
                )
                incoming.stop()
                incoming.clearMediaItems()
                incoming.volume = 1f
                outgoing.volume = 1f
                isCrossfadeRunning = false
                _uiState.update { it.copy(isCrossfading = false) }
                return@launch
            }

            requestSharedAudioFocus()
            incoming.playWhenReady = true
            incoming.play()
            val effectiveFadeMs = (fadeDurationMs - waitedMs).coerceAtLeast(300L)
            val stepMs = 50L
            val totalSteps = (effectiveFadeMs / stepMs).toInt().coerceAtLeast(6)
            for (step in 1..totalSteps) {
                val t = step.toFloat() / totalSteps.toFloat()
                outgoing.volume = cos(t * (PI / 2.0)).toFloat().coerceIn(0f, 1f)
                incoming.volume = sin(t * (PI / 2.0)).toFloat().coerceIn(0f, 1f)
                delay(stepMs)
            }

            outgoing.removeListener(activePlayerListener)
            outgoing.pause()
            outgoing.stop()
            outgoing.clearMediaItems()
            outgoing.volume = 1f

            incoming.volume = if (duckedByFocusLoss) 0.25f else 1f
            incoming.addListener(activePlayerListener)

            activeDeck = incoming
            standbyDeck = outgoing
            activeDeckName = incomingDeckLabel
            isCrossfadeRunning = false
            lastKnownPositionMs = activeDeck.currentPosition.coerceAtLeast(0L)
            val incomingTrack = queueTracks.getOrNull(nextIndex)
            lastConfirmedMediaId = incomingTrack?.mediaId
            if (incomingTrack != null) {
                onTrackStartedPlaying(incomingTrack)
            }

            onActivePlayerSwapped(activeDeck)
            syncNormalizationEffect()
            syncStateFromActiveDeck()
            _uiState.update {
                it.copy(
                    isCrossfading = false,
                    activeDeckLabel = activeDeckName,
                    audioSessionId = activeDeck.audioSessionId.coerceAtLeast(0),
                )
            }
            preResolveNextTrackIfStale()
        }
    }

    private fun cancelCrossfade() {
        crossfadeJob?.cancel()
        crossfadeJob = null
        if (isCrossfadeRunning) {
            standbyDeck.stop()
            standbyDeck.clearMediaItems()
            standbyDeck.volume = 1f
            activeDeck.volume = 1f
            isCrossfadeRunning = false
            _uiState.update { it.copy(isCrossfading = false) }
        }
    }

    private fun applyDspToPlayer(player: ExoPlayer, settings: DspSettings) {
        player.playbackParameters = PlaybackParameters(
            settings.playbackSpeed.coerceIn(DspSettings.MIN_SPEED, DspSettings.MAX_SPEED),
            settings.playbackPitch.coerceIn(0.5f, 2.0f),
        )
        player.skipSilenceEnabled = settings.skipSilenceEnabled
    }

    private fun syncNormalizationEffect() {
        val sessionId = activeDeck.audioSessionId
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return

        val sessionChanged = boundAudioSessionId != sessionId
        if (sessionChanged) {
            releaseAudioEffects()
            boundAudioSessionId = sessionId
        }

        // 1. Volume Normalization (LoudnessEnhancer)
        try {
            if (loudnessEnhancer == null) {
                loudnessEnhancer = LoudnessEnhancer(sessionId)
            }
            loudnessEnhancer?.apply {
                setTargetGain(if (dspSettings.volumeNormalizationEnabled) dspSettings.normalizationGainMb else 0)
                enabled = dspSettings.volumeNormalizationEnabled
            }
        } catch (t: Throwable) {
            Timber.w(t, "LoudnessEnhancer unavailable on this audio output device")
        }

        // 2. 5-Band Hardware Equalizer
        try {
            if (equalizerEffect == null) {
                equalizerEffect = Equalizer(0, sessionId)
            }
            equalizerEffect?.let { eq ->
                val numBands = eq.numberOfBands.toInt().coerceAtLeast(0)
                val range = eq.bandLevelRange
                val minMb = range.getOrElse(0) { (-1200).toShort() }.toInt()
                val maxMb = range.getOrElse(1) { 1200.toShort() }.toInt()
                val desiredDb = dspSettings.normalizedEqBands

                for (hwBand in 0 until numBands) {
                    val centerHz = (eq.getCenterFreq(hwBand.toShort()) / 1000).coerceAtLeast(20)
                    val virtualIndex = nearestVirtualEqBandIndex(centerHz)
                    val db = desiredDb.getOrElse(virtualIndex) { 0f }
                    val targetMb = (db * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                    eq.setBandLevel(hwBand.toShort(), targetMb)
                }
                eq.enabled = dspSettings.equalizerEnabled
            }
        } catch (t: Throwable) {
            Timber.w(t, "Hardware Equalizer unavailable on this audio output device")
        }

        // 3. Hardware BassBoost
        try {
            if (bassBoostEffect == null) {
                bassBoostEffect = BassBoost(0, sessionId)
            }
            bassBoostEffect?.let { bb ->
                val strength = dspSettings.clampedBassBoostStrength.toShort()
                val shouldEnable = dspSettings.equalizerEnabled && strength > 0
                if (bb.strengthSupported) {
                    bb.setStrength(if (shouldEnable) strength else 0.toShort())
                }
                bb.enabled = shouldEnable
            }
        } catch (t: Throwable) {
            Timber.w(t, "Hardware BassBoost unavailable on this audio output device")
        }
    }

    private fun releaseAudioEffects() {
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        runCatching { equalizerEffect?.release() }
        equalizerEffect = null
        runCatching { bassBoostEffect?.release() }
        bassBoostEffect = null
    }

    private fun isLocalOrFileUri(uri: String): Boolean {
        return uri.startsWith("content://") || uri.startsWith("file://") || uri.startsWith("/")
    }

    private fun isStaleDirectRemoteUri(track: AudioTrack): Boolean {
        val uri = track.uri
        if (uri.contains("music.youtube.com/watch") || uri.contains("youtube.com/watch")) return true
        return uri.contains("googlevideo.com") && track.resolvedClientName.isNullOrBlank()
    }

    private fun currentTrackOrNull(): AudioTrack? {
        val idx = activeDeck.currentMediaItemIndex
        return queueTracks.getOrNull(idx)
            ?: activeDeck.currentMediaItem?.let(AudioTrack::fromMediaItem)
    }

    private fun syncStateFromActiveDeck() {
        val idx = activeDeck.currentMediaItemIndex.takeIf { it in queueTracks.indices } ?: -1
        val track = queueTracks.getOrNull(idx)
            ?: activeDeck.currentMediaItem?.let(AudioTrack::fromMediaItem)
        val dur = activeDeck.duration.takeIf { it > 0 && it != C.TIME_UNSET }
            ?: track?.durationMs
            ?: 0L

        _uiState.update {
            it.copy(
                currentTrack = track,
                queue = queueTracks.toList(),
                currentIndex = idx,
                isPlaying = activeDeck.isPlaying,
                positionMs = activeDeck.currentPosition.coerceAtLeast(0L),
                durationMs = dur,
                shuffleEnabled = activeDeck.shuffleModeEnabled,
                activeDeckLabel = activeDeckName,
                audioSessionId = activeDeck.audioSessionId.coerceAtLeast(0),
            )
        }
    }

    fun release() {
        cancelCrossfade()
        invalidateStandbyPreBuffer("release")
        recoveryJob?.cancel()
        preResolveNextJob?.cancel()
        skipResolveJob?.cancel()
        autoplayJob?.cancel()
        smartShuffleJob?.cancel()
        preBufferJob?.cancel()
        pendingTargetIndex = null
        playTracksJob?.cancel()
        sleepTimerJob?.cancel()
        positionTickerJob?.cancel()
        releaseAudioEffects()
        abandonSharedAudioFocus()
        deckA.removeListener(activePlayerListener)
        deckB.removeListener(activePlayerListener)
        deckA.release()
        deckB.release()
        scope.cancel()
    }

    companion object {
        private const val PREBUFFER_WINDOW_MS = 20_000L
        private const val DATA_SAVER_PREBUFFER_WINDOW_MS = 10_000L
        private val YT_VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{10,16}$")

        internal fun extractFallbackYouTubeVideoId(track: AudioTrack): String? {
            if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(track.uri)) {
                return YouTubeIFrameFallbackBridge.extractVideoId(track.uri).takeIf { it.isNotBlank() }
            }
            val cleanId = track.mediaId.trim()
            if (
                cleanId.isNotEmpty() &&
                !cleanId.startsWith("local_") &&
                !cleanId.startsWith("saf_") &&
                !cleanId.startsWith("audius_") &&
                YT_VIDEO_ID_REGEX.matches(cleanId)
            ) {
                return cleanId
            }
            val match = Regex("[?&]v=([A-Za-z0-9_-]{10,16})").find(track.uri)
            return match?.groupValues?.getOrNull(1)
        }

        internal fun nearestVirtualEqBandIndex(centerHz: Int): Int {
            var bestIdx = 0
            var bestDiff = Int.MAX_VALUE
            EqualizerPreset.BAND_CENTER_HZ.forEachIndexed { idx, freq ->
                val diff = kotlin.math.abs(centerHz - freq)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestIdx = idx
                }
            }
            return bestIdx
        }
        internal fun extractHttpStatusCode(error: PlaybackException): Int? {
            var cause: Throwable? = error.cause
            var depth = 0
            while (cause != null && depth < 10) {
                if (cause is HttpDataSource.InvalidResponseCodeException) {
                    return cause.responseCode
                }
                cause = cause.cause
                depth++
            }
            return null
        }

        internal fun formatPlaybackErrorMessage(
            error: PlaybackException,
            httpStatusCode: Int?,
            clientName: String?,
            recovering: Boolean = false,
        ): String {
            val client = clientName?.takeIf { it.isNotBlank() } ?: "DIRECT"
            val core = if (httpStatusCode != null) {
                "Source error (HTTP $httpStatusCode - $client) [${error.errorCodeName}]"
            } else {
                "Source error (${error.errorCodeName} - $client)"
            }
            return if (recovering) "$core — switching fallback client…" else core
        }
    }
}
