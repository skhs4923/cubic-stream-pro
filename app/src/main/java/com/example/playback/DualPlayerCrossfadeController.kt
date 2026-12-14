package com.example.playback

import android.content.Context
import android.media.audiofx.LoudnessEnhancer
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
    private val onActivePlayerSwapped: (Player) -> Unit = {},
    private val onTrackStartedPlaying: (AudioTrack) -> Unit = {},
    private val onTrackPlaybackReady: (AudioTrack) -> Unit = {},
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

    val currentPlayer: ExoPlayer
        get() = activeDeck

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
            if (playbackState == Player.STATE_ENDED && _uiState.value.sleepTimerEndOfTrack) {
                activeDeck.pause()
                _uiState.update { it.copy(sleepTimerEndOfTrack = false, isPlaying = false) }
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
                _uiState.update { it.copy(sleepTimerEndOfTrack = false, isPlaying = false) }
                syncStateFromActiveDeck()
                return
            }
            val idx = activeDeck.currentMediaItemIndex
            val nextTrack = queueTracks.getOrNull(idx)
            if (nextTrack != null && YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(nextTrack.uri)) {
                handoffQueueIndexToYouTubeIFrame(idx)
                return
            }
            syncStateFromActiveDeck()
            val newId = mediaItem?.mediaId
            if (newId != null && newId != lastConfirmedMediaId) {
                currentTrackOrNull()?.let(onTrackStartedPlaying)
            }
            lastConfirmedMediaId = newId
            lastKnownPositionMs = 0L
            consecutiveErrorCount = 0
            failedClientsForCurrentTrack.clear()
            preResolveNextTrackIfStale()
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
        YouTubeIFrameFallbackBridge.onCheckSleepTimerEndOfTrack = {
            if (_uiState.value.sleepTimerEndOfTrack) {
                _uiState.update { it.copy(sleepTimerEndOfTrack = false, isPlaying = false) }
                true
            } else {
                false
            }
        }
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
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000,
            )
            .setTargetBufferBytes(16 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val builder = ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)

        dataSourceFactory?.let { factory ->
            builder.setMediaSourceFactory(DefaultMediaSourceFactory(factory))
        }

        return builder.build().also {
            Timber.d("Initialized %s (audio-first, cache-backed=%b, decoder fallback=true)", deckName, dataSourceFactory != null)
        }
    }

    fun updateStorageSettings(settings: EngineStorageSettings) {
        storageSettings = settings
        trackSelectorA.parameters = trackSelectorA.buildUponParameters()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !settings.videoModeEnabled)
            .build()
        trackSelectorB.parameters = trackSelectorB.buildUponParameters()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !settings.videoModeEnabled)
            .build()
        _uiState.update {
            it.copy(
                offlineModeEnabled = settings.offlineModeEnabled,
                videoModeEnabled = settings.videoModeEnabled,
            )
        }
    }

    fun playTracks(tracks: List<AudioTrack>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        playTracksJob?.cancel()
        playTracksJob = scope.launch {
            cancelCrossfade()
            recoveryJob?.cancel()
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

            // Never hand ytiframe:// URIs to ExoPlayer — route cleanly to official YouTube IFrame Player
            if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(targetTrack.uri)) {
                queueTracks = resolvedQueue.toMutableList()
                activeDeck.pause()
                activeDeck.stop()
                _uiState.update { it.copy(error = null, isBuffering = false) }
                YouTubeIFrameFallbackBridge.playQueue(
                    tracks = resolvedQueue,
                    startIndex = safeIndex,
                    resolvedVideoId = YouTubeIFrameFallbackBridge.extractVideoId(targetTrack.uri),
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

            queueTracks = resolvedQueue.toMutableList()
            val mediaItems = queueTracks.map { it.toMediaItem() }
            activeDeck.setMediaItems(mediaItems, safeIndex, 0L)
            applyDspToPlayer(activeDeck, dspSettings)
            activeDeck.volume = 1f
            activeDeck.prepare()
            activeDeck.playWhenReady = true

            lastConfirmedMediaId = queueTracks[safeIndex].mediaId
            lastKnownPositionMs = 0L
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
        queueTracks.add(insertIndex, track)
        activeDeck.addMediaItem(insertIndex, track.toMediaItem())
        syncStateFromActiveDeck()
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
    }

    fun removeFromQueue(index: Int) {
        if (index !in queueTracks.indices) return
        if (queueTracks.size == 1) {
            stopAndClearQueue()
            return
        }
        queueTracks.removeAt(index)
        activeDeck.removeMediaItem(index)
        syncStateFromActiveDeck()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in queueTracks.indices || toIndex !in queueTracks.indices || fromIndex == toIndex) return
        val moved = queueTracks.removeAt(fromIndex)
        queueTracks.add(toIndex, moved)
        if (activeDeck.mediaItemCount > maxOf(fromIndex, toIndex)) {
            activeDeck.moveMediaItem(fromIndex, toIndex)
        }
        syncStateFromActiveDeck()
    }

    fun jumpToQueueIndex(index: Int) {
        if (index !in queueTracks.indices) return
        cancelCrossfade()
        if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(queueTracks[index].uri)) {
            handoffQueueIndexToYouTubeIFrame(index)
            return
        }
        activeDeck.seekTo(index, 0L)
        activeDeck.playWhenReady = true
        syncStateFromActiveDeck()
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
        } else {
            if (activeDeck.playbackState == Player.STATE_IDLE) {
                activeDeck.prepare()
                if (lastKnownPositionMs > 0L) {
                    activeDeck.seekTo(lastKnownPositionMs)
                }
            } else if (activeDeck.playbackState == Player.STATE_ENDED) {
                activeDeck.seekTo(0L)
            }
            activeDeck.play()
        }
        syncStateFromActiveDeck()
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        lastKnownPositionMs = clamped
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.seekTo(clamped)
            _uiState.update { it.copy(positionMs = clamped) }
            return
        }
        activeDeck.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun skipToNext() {
        cancelCrossfade()
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.skipToNext()
            return
        }
        val nextIdx = activeDeck.currentMediaItemIndex + 1
        if (nextIdx in queueTracks.indices && YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(queueTracks[nextIdx].uri)) {
            handoffQueueIndexToYouTubeIFrame(nextIdx)
            return
        }
        if (activeDeck.hasNextMediaItem()) {
            activeDeck.seekToNextMediaItem()
            activeDeck.playWhenReady = true
        } else if (queueTracks.isNotEmpty() && _uiState.value.repeatMode == RepeatModeState.ALL) {
            if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(queueTracks[0].uri)) {
                handoffQueueIndexToYouTubeIFrame(0)
                return
            }
            activeDeck.seekTo(0, 0L)
            activeDeck.playWhenReady = true
        }
        syncStateFromActiveDeck()
    }

    fun skipToPrevious() {
        cancelCrossfade()
        if (YouTubeIFrameFallbackBridge.state.value.isActive) {
            YouTubeIFrameFallbackBridge.skipToPrevious()
            return
        }
        if (activeDeck.currentPosition > 3_500L) {
            activeDeck.seekTo(0L)
        } else if (activeDeck.hasPreviousMediaItem()) {
            val prevIdx = (activeDeck.currentMediaItemIndex - 1).coerceAtLeast(0)
            if (prevIdx in queueTracks.indices && YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(queueTracks[prevIdx].uri)) {
                handoffQueueIndexToYouTubeIFrame(prevIdx)
                return
            }
            activeDeck.seekToPreviousMediaItem()
            activeDeck.playWhenReady = true
        } else {
            activeDeck.seekTo(0L)
        }
        syncStateFromActiveDeck()
    }

    private fun handoffQueueIndexToYouTubeIFrame(index: Int) {
        val target = queueTracks.getOrNull(index) ?: return
        activeDeck.pause()
        activeDeck.stop()
        YouTubeIFrameFallbackBridge.playQueue(
            tracks = queueTracks.toList(),
            startIndex = index,
            resolvedVideoId = YouTubeIFrameFallbackBridge.extractVideoId(target.uri),
        )
    }

    fun toggleShuffle() {
        val newShuffle = !activeDeck.shuffleModeEnabled
        activeDeck.shuffleModeEnabled = newShuffle
        standbyDeck.shuffleModeEnabled = newShuffle
        _uiState.update { it.copy(shuffleEnabled = newShuffle) }
    }

    fun cycleRepeatMode() {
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
            activeDeck.prepare()
            if (lastKnownPositionMs > 0L) {
                activeDeck.seekTo(currentIdx, lastKnownPositionMs)
            }
            activeDeck.playWhenReady = true
        }
    }

    fun stopAndClearQueue() {
        cancelCrossfade()
        recoveryJob?.cancel()
        activeDeck.stop()
        activeDeck.clearMediaItems()
        standbyDeck.stop()
        standbyDeck.clearMediaItems()
        queueTracks.clear()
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
            isBadHttp
        val maxFallbackAttempts = if (isBadHttp) 4 else 2

        val canAutoRecover = !isLocalOrFileUri(failingTrack?.uri.orEmpty()) &&
            !storageSettings.offlineModeEnabled &&
            streamRecoveryResolver != null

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
                delay(if (httpStatusCode == 403) 100L else 300L)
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
                // All fallback clients in the chain failed — NOW surface the red error banner with Retry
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
            activeDeck.playWhenReady = true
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

    private fun replaceTrackInPlaceAndResume(index: Int, updatedTrack: AudioTrack, resumePosMs: Long) {
        if (index !in queueTracks.indices) return
        queueTracks[index] = updatedTrack
        activeDeck.replaceMediaItem(index, updatedTrack.toMediaItem())
        activeDeck.prepare()
        activeDeck.seekTo(index, resumePosMs.coerceAtLeast(0L))
        activeDeck.playWhenReady = true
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
        if (YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(nextTrack.uri)) {
            return
        }

        isCrossfadeRunning = true
        _uiState.update { it.copy(isCrossfading = true) }

        val outgoing = activeDeck
        val incoming = standbyDeck
        val incomingDeckLabel = if (incoming === deckA) "Deck A" else "Deck B"

        crossfadeJob?.cancel()
        crossfadeJob = scope.launch {
            if (storageSettings.offlineModeEnabled && !isLocalOrFileUri(nextTrack.uri)) {
                val cached = cacheCheckResolver?.invoke(nextTrack.mediaId, nextTrack.uri) == true
                if (!cached) {
                    isCrossfadeRunning = false
                    _uiState.update { it.copy(isCrossfading = false) }
                    return@launch
                }
            }

            val mediaItems = queueTracks.map { it.toMediaItem() }
            incoming.setMediaItems(mediaItems, nextIndex, 0L)
            incoming.shuffleModeEnabled = outgoing.shuffleModeEnabled
            incoming.repeatMode = outgoing.repeatMode
            applyDspToPlayer(incoming, dspSettings)
            incoming.volume = 0f
            incoming.prepare()
            incoming.playWhenReady = true

            // Wait briefly for incoming deck to reach STATE_READY before fading out outgoing audio
            val maxWaitMs = minOf(fadeDurationMs / 2L, 2_000L).coerceAtLeast(300L)
            var waitedMs = 0L
            while (isActive && incoming.playbackState != Player.STATE_READY && waitedMs < maxWaitMs) {
                if (incoming.playerError != null || incoming.playbackState == Player.STATE_IDLE) {
                    cancelCrossfade()
                    return@launch
                }
                delay(50L)
                waitedMs += 50L
            }
            if (incoming.playbackState != Player.STATE_READY) {
                cancelCrossfade()
                return@launch
            }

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

            incoming.volume = 1f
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
            settings.playbackSpeed.coerceIn(0.5f, 2.0f),
            settings.playbackPitch.coerceIn(0.5f, 2.0f),
        )
        player.skipSilenceEnabled = settings.skipSilenceEnabled
    }

    private fun syncNormalizationEffect() {
        val sessionId = activeDeck.audioSessionId
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        try {
            if (boundAudioSessionId != sessionId) {
                loudnessEnhancer?.release()
                loudnessEnhancer = LoudnessEnhancer(sessionId)
                boundAudioSessionId = sessionId
            }
            loudnessEnhancer?.apply {
                setTargetGain(if (dspSettings.volumeNormalizationEnabled) dspSettings.normalizationGainMb else 0)
                enabled = dspSettings.volumeNormalizationEnabled
            }
        } catch (t: Throwable) {
            Timber.w(t, "LoudnessEnhancer unavailable on this audio output device")
        }
    }

    private fun preResolveNextTrackIfStale() {
        val nextIdx = activeDeck.nextMediaItemIndex
        if (nextIdx == C.INDEX_UNSET || nextIdx !in queueTracks.indices) return
        val nextTrack = queueTracks[nextIdx]
        if (isLocalOrFileUri(nextTrack.uri) ||
            YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(nextTrack.uri) ||
            !isStaleDirectRemoteUri(nextTrack) ||
            storageSettings.offlineModeEnabled ||
            streamRecoveryResolver == null
        ) {
            return
        }
        scope.launch {
            val fresh = streamRecoveryResolver.invoke(nextTrack, emptySet(), null) ?: return@launch
            if (nextIdx in queueTracks.indices &&
                queueTracks[nextIdx].mediaId == nextTrack.mediaId &&
                activeDeck.currentMediaItemIndex != nextIdx
            ) {
                queueTracks[nextIdx] = fresh
                if (!YouTubeIFrameFallbackBridge.isYouTubeIFrameUri(fresh.uri)) {
                    activeDeck.replaceMediaItem(nextIdx, fresh.toMediaItem())
                }
                syncStateFromActiveDeck()
            }
        }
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
        recoveryJob?.cancel()
        sleepTimerJob?.cancel()
        positionTickerJob?.cancel()
        try {
            loudnessEnhancer?.release()
        } catch (_: Throwable) {
        }
        loudnessEnhancer = null
        deckA.removeListener(activePlayerListener)
        deckB.removeListener(activePlayerListener)
        deckA.release()
        deckB.release()
        scope.cancel()
    }

    companion object {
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
