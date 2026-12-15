package com.example

import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.playback.RepeatModeState
import com.example.playback.YouTubeIFrameFallbackBridge
import com.example.playback.YouTubePlaybackMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests verifying Cubic Music's YouTube WebView playback bridge, HTTP 403 error surfacing,
 * and ResolvingDataSource per-URL User-Agent header injection.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CubicMusicPlaybackAndSearchTest {

    private fun sampleTrack(id: String, title: String, artist: String = "The Weeknd") = AudioTrack(
        mediaId = id,
        uri = "${YouTubeIFrameFallbackBridge.SCHEME_PREFIX}$id",
        title = title,
        artist = artist,
        album = "After Hours",
        durationMs = 200_000L,
        source = TrackSource.SEARCH,
    )

    @After
    fun tearDown() {
        YouTubeIFrameFallbackBridge.onEmbedRestrictedResolver = null
        YouTubeIFrameFallbackBridge.onTrackStartedCallback = null
        YouTubeIFrameFallbackBridge.onExternalTrackRequested = null
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        YouTubeIFrameFallbackBridge.detachAndDestroyWebView()
        YouTubeIFrameFallbackBridge.resetSessionModeForTests()
    }

    @Test
    fun youtubeIFrameBridgeQueueNextPreviousAndAutoAdvanceWork() {
        val t1 = sampleTrack("J7p4bzqLvCw", "Blinding Lights")
        val t2 = sampleTrack("fHI8X4OXluQ", "Save Your Tears")
        val t3 = sampleTrack("4NRXx6U8ABQ", "In Your Eyes")

        val startedIds = mutableListOf<String>()
        YouTubeIFrameFallbackBridge.onTrackStartedCallback = { startedIds += it.mediaId }

        YouTubeIFrameFallbackBridge.playQueue(listOf(t1, t2, t3), startIndex = 0)
        var st = YouTubeIFrameFallbackBridge.state.value
        assertTrue(st.isActive)
        assertEquals(0, st.currentIndex)
        assertEquals("J7p4bzqLvCw", st.videoId)
        assertEquals(3, st.queue.size)
        assertEquals(listOf("J7p4bzqLvCw"), startedIds)

        // Skip to Next
        assertTrue(YouTubeIFrameFallbackBridge.skipToNext())
        st = YouTubeIFrameFallbackBridge.state.value
        assertEquals(1, st.currentIndex)
        assertEquals("fHI8X4OXluQ", st.videoId)

        // Auto-advance when YouTube reports ENDED (state == 0)
        YouTubeIFrameFallbackBridge.onJsStateChanged(0)
        st = YouTubeIFrameFallbackBridge.state.value
        assertEquals(2, st.currentIndex)
        assertEquals("4NRXx6U8ABQ", st.videoId)

        // Repeat ONE keeps same track on ENDED
        YouTubeIFrameFallbackBridge.cycleRepeatMode() // ALL
        YouTubeIFrameFallbackBridge.cycleRepeatMode() // ONE
        assertEquals(RepeatModeState.ONE, YouTubeIFrameFallbackBridge.state.value.repeatMode)
        YouTubeIFrameFallbackBridge.onJsStateChanged(0)
        assertEquals(2, YouTubeIFrameFallbackBridge.state.value.currentIndex)

        // Skip Previous moves back when positionMs <= 3500ms
        YouTubeIFrameFallbackBridge.seekTo(1_000L)
        assertTrue(YouTubeIFrameFallbackBridge.skipToPrevious())
        assertEquals(1, YouTubeIFrameFallbackBridge.state.value.currentIndex)
    }

    @Test
    fun playNextDeduplicatesAndRemoveFromQueueMaintainsIndex() {
        val t1 = sampleTrack("J7p4bzqLvCw", "Blinding Lights")
        val t2 = sampleTrack("fHI8X4OXluQ", "Save Your Tears")
        val t3 = sampleTrack("4NRXx6U8ABQ", "In Your Eyes")

        YouTubeIFrameFallbackBridge.playQueue(listOf(t1, t2, t3), startIndex = 0)
        YouTubeIFrameFallbackBridge.playNext(t3)
        val queueIds = YouTubeIFrameFallbackBridge.state.value.queue.map { it.mediaId }
        assertEquals(listOf("J7p4bzqLvCw", "4NRXx6U8ABQ", "fHI8X4OXluQ"), queueIds)

        YouTubeIFrameFallbackBridge.removeFromQueue(1)
        assertEquals(listOf("J7p4bzqLvCw", "fHI8X4OXluQ"), YouTubeIFrameFallbackBridge.state.value.queue.map { it.mediaId })
        assertEquals(0, YouTubeIFrameFallbackBridge.state.value.currentIndex)
    }

    @Test
    fun error152AutomaticallyEscalatesToDirectWatchModePerTrack() {
        val t1 = sampleTrack("TMY1g8pAktk", "Track One")
        val t2 = sampleTrack("EW8oNyuGg3g", "Track Two")

        YouTubeIFrameFallbackBridge.playQueue(listOf(t1, t2), startIndex = 0)
        assertEquals(YouTubePlaybackMode.IFRAME_EMBED, YouTubeIFrameFallbackBridge.state.value.playbackMode)

        // Simulate Error 152 from YouTube IFrame API on TMY1g8pAktk
        YouTubeIFrameFallbackBridge.onJsError(152)

        val escalated = YouTubeIFrameFallbackBridge.state.value
        assertEquals(YouTubePlaybackMode.DIRECT_WATCH, escalated.playbackMode)
        assertEquals("TMY1g8pAktk", escalated.videoId)
        assertNull("Error 152 must escalate silently to Direct Watch without showing failure", escalated.errorMessage)
        assertTrue(escalated.isBuffering)

        // Next track starts fresh in IFRAME_EMBED (escalation is scoped per track, not entire session)
        assertTrue(YouTubeIFrameFallbackBridge.skipToNext())
        val nextState = YouTubeIFrameFallbackBridge.state.value
        assertEquals("EW8oNyuGg3g", nextState.videoId)
        assertEquals(YouTubePlaybackMode.IFRAME_EMBED, nextState.playbackMode)
        assertNull(nextState.errorMessage)
    }

    @Test
    fun embedError150AutomaticallyRecoversToAlternateOfficialVideoId() = runBlocking {
        val t1 = sampleTrack("J7p4bzqLvCw", "Blinding Lights")
        var resolverCalled = false
        YouTubeIFrameFallbackBridge.onEmbedRestrictedResolver = { track, tried ->
            resolverCalled = true
            assertEquals("Blinding Lights", track.title)
            assertTrue("J7p4bzqLvCw" in tried)
            "fHI8X4OXluQ"
        }

        YouTubeIFrameFallbackBridge.playQueue(listOf(t1), startIndex = 0)
        YouTubeIFrameFallbackBridge.onJsError(150)

        var attempts = 0
        while (!resolverCalled && attempts < 20) {
            delay(25L)
            attempts++
        }
        delay(50L)

        val st = YouTubeIFrameFallbackBridge.state.value
        assertTrue("Embed error resolver must be invoked on Error 150", resolverCalled)
        assertEquals("fHI8X4OXluQ", st.videoId)
        assertNull("Recovered embed error must clear errorMessage", st.errorMessage)
    }

    @Test
    fun mixedQueueHandsOffLocalTracksToExternalEngineInsteadOfSendingInvalidIdToYouTube() {
        val ytTrack = sampleTrack("J7p4bzqLvCw", "Blinding Lights")
        val localTrack = AudioTrack(
            mediaId = "local_42",
            uri = "content://media/external/audio/media/42",
            title = "My Recording",
            artist = "Local Artist",
            album = "Device",
            durationMs = 180_000L,
            source = TrackSource.ON_DEVICE,
        )

        var handedOffIndex: Int? = null
        var handedOffMediaId: String? = null
        YouTubeIFrameFallbackBridge.onExternalTrackRequested = { tracks, index ->
            handedOffIndex = index
            handedOffMediaId = tracks[index].mediaId
        }

        YouTubeIFrameFallbackBridge.playQueue(listOf(ytTrack, localTrack), startIndex = 0)
        assertTrue(YouTubeIFrameFallbackBridge.state.value.isActive)

        YouTubeIFrameFallbackBridge.skipToNext()
        assertFalse("YT IFrame must deactivate when handing off to local track", YouTubeIFrameFallbackBridge.state.value.isActive)
        assertEquals(1, handedOffIndex)
        assertEquals("local_42", handedOffMediaId)
    }

    @Test
    fun iframeHtmlUsesAppPackageOriginReferrerPolicyAndDirectWatchScriptSupportsControls() {
        val origin = "https://com.aistudio.cubicmusic.v7k2mp"
        val html = YouTubeIFrameFallbackBridge.buildIframePlayerHtml("TMY1g8pAktk", origin)
        assertTrue(html.contains("height: '100%'"))
        assertTrue(html.contains("width: '100%'"))
        assertTrue(html.contains("<meta name=\"referrer\" content=\"strict-origin-when-cross-origin\">"))
        assertTrue(html.contains("origin: '$origin'"))
        assertTrue(html.contains("widget_referrer: '$origin'"))
        assertTrue(html.contains("referrerpolicy"))
        assertTrue(html.contains("lastLoadedId = null;"))
        assertTrue(html.contains("if (forceReload || vid !== lastLoadedId)"))
        assertTrue(html.contains("var pendingAutoPlay = true;"))
        assertTrue(html.contains("(e.data === 5 || e.data === -1) && pendingAutoPlay"))
        assertFalse("Must NOT spoof youtube.com as embedder origin (triggers Error 152)", html.contains("origin: 'https://www.youtube.com'"))
        assertFalse(html.contains("height: '1'"))

        val watchJs = YouTubeIFrameFallbackBridge.buildDirectWatchControllerJs("TMY1g8pAktk", 1.25f)
        assertTrue(watchJs.contains("__cubicUserPaused"))
        assertTrue(watchJs.contains("addEventListener('loadedmetadata'"))
        assertTrue(watchJs.contains("addEventListener('canplay'"))
        assertTrue(watchJs.contains("CubicBridge.onStateChange(1)"))
        assertTrue(watchJs.contains("CubicBridge.onStateChange(0)"))
        assertTrue(watchJs.contains("CubicBridge.onProgress"))
        assertTrue(watchJs.contains("window.cubicPlay"))
        assertTrue(watchJs.contains("window.cubicPause"))
        assertTrue(watchJs.contains("window.cubicSeekTo"))
    }

    @Test
    fun youtubeIFrameBridgeMoveQueueItemUpdatesOrderAndCurrentIndex() {
        val t1 = sampleTrack("J7p4bzqLvCw", "Blinding Lights")
        val t2 = sampleTrack("fHI8X4OXluQ", "Save Your Tears")
        val t3 = sampleTrack("4NRXx6U8ABQ", "In Your Eyes")

        YouTubeIFrameFallbackBridge.playQueue(listOf(t1, t2, t3), startIndex = 1)
        assertEquals(1, YouTubeIFrameFallbackBridge.state.value.currentIndex)

        // Move active item (index 1) to index 2
        YouTubeIFrameFallbackBridge.moveQueueItem(1, 2)
        assertEquals(
            listOf("J7p4bzqLvCw", "4NRXx6U8ABQ", "fHI8X4OXluQ"),
            YouTubeIFrameFallbackBridge.state.value.queue.map { it.mediaId },
        )
        assertEquals(2, YouTubeIFrameFallbackBridge.state.value.currentIndex)

        // Move item before active (index 0) after active (index 2) -> active index shifts down to 1
        YouTubeIFrameFallbackBridge.moveQueueItem(0, 2)
        assertEquals(
            listOf("4NRXx6U8ABQ", "fHI8X4OXluQ", "J7p4bzqLvCw"),
            YouTubeIFrameFallbackBridge.state.value.queue.map { it.mediaId },
        )
        assertEquals(1, YouTubeIFrameFallbackBridge.state.value.currentIndex)
    }

    @Test
    @OptIn(UnstableApi::class)
    fun dualPlayerSkipNextPreviousAndJumpResolveStaleUrlsAndAlwaysAutoplay() = runBlocking {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val resolvedIds = mutableListOf<String>()
        val controller = com.example.playback.DualPlayerCrossfadeController(
            context = context,
            streamRecoveryResolver = { track, _, _ ->
                resolvedIds += track.mediaId
                track.copy(
                    uri = "https://stream.example.com/audio/${track.mediaId}.m4a",
                    resolvedClientName = "ANDROID_VR",
                )
            },
        )
        try {
            val t0 = AudioTrack(
                mediaId = "vid_0",
                uri = "https://stream.example.com/audio/vid_0.m4a",
                title = "Track 0",
                artist = "Artist",
                album = "Album",
                durationMs = 180_000L,
                resolvedClientName = "ANDROID_VR",
            )
            val t1 = AudioTrack(
                mediaId = "vid_1",
                uri = "https://music.youtube.com/watch?v=vid_1",
                title = "Track 1",
                artist = "Artist",
                album = "Album",
                durationMs = 180_000L,
            )
            val t2 = AudioTrack(
                mediaId = "vid_2",
                uri = "https://music.youtube.com/watch?v=vid_2",
                title = "Track 2",
                artist = "Artist",
                album = "Album",
                durationMs = 180_000L,
            )

            controller.playTracks(listOf(t0, t1, t2), startIndex = 0)
            // Pause explicitly before skipping
            controller.currentPlayer.pause()
            assertFalse(controller.currentPlayer.playWhenReady)

            // Skip to next from paused state: must resolve watch URL and resume playWhenReady = true
            controller.skipToNext()
            assertEquals("vid_1", controller.uiState.value.currentTrack?.mediaId)
            assertEquals("https://stream.example.com/audio/vid_1.m4a", controller.uiState.value.currentTrack?.uri)
            assertTrue("skipToNext must set playWhenReady=true even when paused", controller.currentPlayer.playWhenReady)
            assertTrue("vid_1" in resolvedIds)

            // Jump to index 0, pause, enable RepeatModeState.ALL, and skipToPrevious -> must wrap to index 2 and play
            controller.jumpToQueueIndex(0)
            controller.currentPlayer.pause()
            controller.cycleRepeatMode() // OFF -> ALL
            assertEquals(RepeatModeState.ALL, controller.uiState.value.repeatMode)

            controller.skipToPrevious()
            assertEquals(2, controller.uiState.value.currentIndex)
            assertEquals("vid_2", controller.uiState.value.currentTrack?.mediaId)
            assertEquals("https://stream.example.com/audio/vid_2.m4a", controller.uiState.value.currentTrack?.uri)
            assertTrue("skipToPrevious wrap-around must set playWhenReady=true", controller.currentPlayer.playWhenReady)
            assertTrue("vid_2" in resolvedIds)
        } finally {
            controller.release()
        }
    }

    @Test
    @OptIn(UnstableApi::class)
    fun playbackErrorFormattingSurfacesHttpStatusCodeClientNameAndErrorCodeName() {
        val dummySpec = androidx.media3.datasource.DataSpec(android.net.Uri.parse("https://rr1---sn.googlevideo.com/videoplayback"))
        val http403 = androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(
            403,
            "Forbidden",
            null,
            emptyMap(),
            dummySpec,
            ByteArray(0),
        )
        val playbackException = androidx.media3.common.PlaybackException(
            "Source error",
            http403,
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        )

        val statusCode = com.example.playback.DualPlayerCrossfadeController.extractHttpStatusCode(playbackException)
        assertEquals(403, statusCode)

        val formatted = com.example.playback.DualPlayerCrossfadeController.formatPlaybackErrorMessage(
            error = playbackException,
            httpStatusCode = statusCode,
            clientName = "IOS",
            recovering = false,
        )
        assertTrue(formatted.contains("HTTP 403 - IOS"))
        assertTrue(formatted.contains("ERROR_CODE_IO_BAD_HTTP_STATUS"))

        val resolvedSpec = com.example.playback.CubicDownloadAndCacheManager.resolveDataSpecWithUserAgent(
            dataSpec = dummySpec,
            userAgentResolver = { url ->
                if (url.contains("googlevideo.com")) "com.google.android.apps.youtube.vr.oculus/1.60.19" else null
            },
        )
        assertEquals(
            "com.google.android.apps.youtube.vr.oculus/1.60.19",
            resolvedSpec.httpRequestHeaders["User-Agent"],
        )
    }

    @Test
    fun streamClientPreferencesPersistsWorkingClientAnd403Skips() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        context.getSharedPreferences("cubic_stream_client_prefs", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        val prefs = com.example.playback.StreamClientPreferences(context)

        assertNull(prefs.getLastWorkingClient())
        assertTrue(prefs.getSkipped403Clients().isEmpty())

        prefs.recordClientFailedWith403(com.cubicmusic.innertube.InnertubeClientType.IOS)
        assertTrue(com.cubicmusic.innertube.InnertubeClientType.IOS in prefs.getSkipped403Clients())

        prefs.setLastWorkingClient(com.cubicmusic.innertube.InnertubeClientType.NEWPIPE_EXTRACTOR)
        assertEquals(com.cubicmusic.innertube.InnertubeClientType.NEWPIPE_EXTRACTOR, prefs.getLastWorkingClient())

        // Saving a previously-403 client as working removes it from the 403 skip set
        prefs.setLastWorkingClient(com.cubicmusic.innertube.InnertubeClientType.IOS)
        assertEquals(com.cubicmusic.innertube.InnertubeClientType.IOS, prefs.getLastWorkingClient())
        assertFalse(com.cubicmusic.innertube.InnertubeClientType.IOS in prefs.getSkipped403Clients())

        // Marking the current working client as 403 clears it as lastWorkingClient
        prefs.recordClientFailedWith403(com.cubicmusic.innertube.InnertubeClientType.IOS)
        assertNull(prefs.getLastWorkingClient())
        assertTrue(com.cubicmusic.innertube.InnertubeClientType.IOS in prefs.getSkipped403Clients())
    }

    @Test
    fun resolveTrackDownloadStateCoversAllDownloadLifecycleStates() {
        val id = "vid12345678"
        assertEquals(
            com.example.ui.components.TrackDownloadVisualState.NotDownloaded,
            com.example.ui.components.resolveTrackDownloadState(id, emptyMap(), emptyMap()),
        )

        val queued = mapOf(
            id to com.example.playback.ActiveDownloadState(
                mediaId = id,
                title = "Track",
                progressPercent = 0,
                isQueued = true,
            ),
        )
        assertEquals(
            com.example.ui.components.TrackDownloadVisualState.Queued,
            com.example.ui.components.resolveTrackDownloadState(id, queued, emptyMap()),
        )

        val downloading = mapOf(
            id to com.example.playback.ActiveDownloadState(
                mediaId = id,
                title = "Track",
                progressPercent = 47,
                isQueued = false,
            ),
        )
        assertEquals(
            com.example.ui.components.TrackDownloadVisualState.Downloading(47),
            com.example.ui.components.resolveTrackDownloadState(id, downloading, emptyMap()),
        )

        val paused = mapOf(
            id to com.example.playback.ActiveDownloadState(
                mediaId = id,
                title = "Track",
                progressPercent = 47,
                isPaused = true,
            ),
        )
        assertEquals(
            com.example.ui.components.TrackDownloadVisualState.Paused(47),
            com.example.ui.components.resolveTrackDownloadState(id, paused, emptyMap()),
        )

        val completedEntry = mapOf(
            id to com.example.data.db.entities.DownloadEntryEntity(
                mediaId = id,
                localFilePath = "/tmp/vid12345678.m4a",
                status = com.example.data.db.entities.DownloadStatus.COMPLETED,
                progressPercent = 100,
                expectedBytes = 3_200_000L,
                actualBytes = 3_200_000L,
            ),
        )
        assertEquals(
            com.example.ui.components.TrackDownloadVisualState.Downloaded,
            com.example.ui.components.resolveTrackDownloadState(id, emptyMap(), completedEntry),
        )

        val corruptEntry = mapOf(
            id to com.example.data.db.entities.DownloadEntryEntity(
                mediaId = id,
                localFilePath = "/tmp/vid12345678.m4a",
                status = com.example.data.db.entities.DownloadStatus.CORRUPT,
                errorMessage = "Truncated container",
            ),
        )
        assertEquals(
            com.example.ui.components.TrackDownloadVisualState.Failed("Truncated container"),
            com.example.ui.components.resolveTrackDownloadState(id, emptyMap(), corruptEntry),
        )
    }

    @Test
    @OptIn(UnstableApi::class)
    fun equalizerPresetCurvesDspClampingAndBandMapping() {
        assertEquals(8, com.example.playback.EqualizerPreset.entries.size)
        com.example.playback.EqualizerPreset.entries.forEach { preset ->
            assertEquals(5, preset.bandLevelsDb.size)
            assertTrue(preset.defaultBassBoost in 0..1000)
        }

        val rawDsp = com.example.playback.DspSettings(
            equalizerEnabled = true,
            equalizerPreset = com.example.playback.EqualizerPreset.CUSTOM,
            eqBandLevelsDb = listOf(-25f, 4.5f, 18f),
            bassBoostStrength = 1450,
        )
        assertEquals(listOf(-12f, 4.5f, 12f, 0f, 0f), rawDsp.normalizedEqBands)
        assertEquals(1000, rawDsp.clampedBassBoostStrength)

        // Verify frequency-to-virtual-band nearest mapping
        assertEquals(0, com.example.playback.DualPlayerCrossfadeController.nearestVirtualEqBandIndex(60))
        assertEquals(1, com.example.playback.DualPlayerCrossfadeController.nearestVirtualEqBandIndex(230))
        assertEquals(2, com.example.playback.DualPlayerCrossfadeController.nearestVirtualEqBandIndex(910))
        assertEquals(3, com.example.playback.DualPlayerCrossfadeController.nearestVirtualEqBandIndex(3_600))
        assertEquals(4, com.example.playback.DualPlayerCrossfadeController.nearestVirtualEqBandIndex(14_000))
    }

    @Test
    fun karaokeWordTimingInterpolationAndShareLyricsQuote() {
        val syncedLine = com.cubicmusic.extensions.LyricsLine(
            startMs = 10_000L,
            endMs = 13_000L,
            text = "Blinding lights tonight",
            words = emptyList(),
        )
        val interpolated = com.example.ui.components.computeEffectiveWordTimings(
            line = syncedLine,
            nextLineStartMs = 13_000L,
        )
        assertEquals(3, interpolated.size)
        assertEquals("Blinding", interpolated[0].text)
        assertEquals("lights", interpolated[1].text)
        assertEquals("tonight", interpolated[2].text)
        assertEquals(10_000L, interpolated.first().startMs)
        assertTrue(interpolated[0].endMs <= interpolated[1].startMs)
        assertTrue(interpolated[1].endMs <= interpolated[2].startMs)
        assertTrue(interpolated.last().endMs <= 13_000L)

        // Explicit word timings are preserved directly
        val explicitTimings = listOf(
            com.cubicmusic.extensions.WordTiming("Hello", 1_000L, 1_500L),
            com.cubicmusic.extensions.WordTiming("world", 1_500L, 2_200L),
        )
        val explicitLine = com.cubicmusic.extensions.LyricsLine(
            startMs = 1_000L,
            endMs = 2_200L,
            text = "Hello world",
            words = explicitTimings,
        )
        assertEquals(explicitTimings, com.example.ui.components.computeEffectiveWordTimings(explicitLine, 5_000L))

        val quote = com.example.ui.components.formatShareableLyricsQuote(
            track = sampleTrack("J7p4bzqLvCw", "Blinding Lights", "The Weeknd"),
            selectedLines = listOf(syncedLine.text),
        )
        assertTrue(quote.contains("Blinding lights tonight"))
        assertTrue(quote.contains("Blinding Lights"))
        assertTrue(quote.contains("The Weeknd"))
    }

    @Test
    @OptIn(UnstableApi::class)
    fun smartShuffleCyclesThreeStatesInterleavesAndAutoplayAppendsRelatedTracks() = runBlocking {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val relatedBatch = listOf(
            AudioTrack(
                mediaId = "rec_1",
                uri = "https://stream.example.com/audio/rec_1.m4a",
                title = "Recommended One",
                artist = "Radio Artist",
                album = "Radio",
                durationMs = 190_000L,
                resolvedClientName = "ANDROID_VR",
            ),
            AudioTrack(
                mediaId = "rec_2",
                uri = "https://stream.example.com/audio/rec_2.m4a",
                title = "Recommended Two",
                artist = "Radio Artist",
                album = "Radio",
                durationMs = 205_000L,
                resolvedClientName = "ANDROID_VR",
            ),
        )
        val controller = com.example.playback.DualPlayerCrossfadeController(
            context = context,
            relatedTracksResolver = { _, existingIds ->
                relatedBatch.filter { it.mediaId !in existingIds }
            },
        )
        try {
            val t0 = AudioTrack(
                mediaId = "seed_0",
                uri = "https://stream.example.com/audio/seed_0.m4a",
                title = "Seed Track 0",
                artist = "Seed Artist",
                album = "Seed Album",
                durationMs = 180_000L,
                resolvedClientName = "ANDROID_VR",
            )
            val t1 = AudioTrack(
                mediaId = "seed_1",
                uri = "https://stream.example.com/audio/seed_1.m4a",
                title = "Seed Track 1",
                artist = "Seed Artist",
                album = "Seed Album",
                durationMs = 180_000L,
                resolvedClientName = "ANDROID_VR",
            )

            controller.playTracks(listOf(t0, t1), startIndex = 0)
            assertFalse(controller.uiState.value.shuffleEnabled)
            assertFalse(controller.uiState.value.smartShuffleEnabled)

            // 1st tap: OFF -> SHUFFLE
            controller.toggleShuffle()
            assertTrue(controller.uiState.value.shuffleEnabled)
            assertFalse(controller.uiState.value.smartShuffleEnabled)

            // 2nd tap: SHUFFLE -> SMART_SHUFFLE (interleaves recommendations)
            controller.toggleShuffle()
            assertTrue(controller.uiState.value.shuffleEnabled)
            assertTrue(controller.uiState.value.smartShuffleEnabled)

            var waitTries = 0
            while (controller.uiState.value.queue.size <= 2 && waitTries < 30) {
                delay(25L)
                waitTries++
            }
            val queueIdsAfterSmart = controller.uiState.value.queue.map { it.mediaId }
            assertTrue("Smart Shuffle should interleave related tracks", "rec_1" in queueIdsAfterSmart)

            // 3rd tap: SMART_SHUFFLE -> OFF
            controller.toggleShuffle()
            assertFalse(controller.uiState.value.shuffleEnabled)
            assertFalse(controller.uiState.value.smartShuffleEnabled)

            // Endless Autoplay: play single track and skipToNext at end of queue -> fetches related tracks
            controller.playTracks(listOf(t0), startIndex = 0)
            controller.updateStorageSettings(com.example.playback.EngineStorageSettings(autoplayEnabled = true))
            assertTrue(controller.uiState.value.autoplayEnabled)
            controller.skipToNext()

            var autoplayWait = 0
            while (controller.uiState.value.queue.size <= 1 && autoplayWait < 30) {
                delay(25L)
                autoplayWait++
            }
            val autoplayQueueIds = controller.uiState.value.queue.map { it.mediaId }
            assertTrue("Endless Autoplay should append related tracks at end of queue", "rec_1" in autoplayQueueIds)
            assertEquals("rec_1", controller.uiState.value.currentTrack?.mediaId)
        } finally {
            controller.release()
        }
    }

    @Test
    fun bulkFavoriteTracksPersistsAllUnlikedAndReportsProgress() = runBlocking {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.db.CubicMusicDatabase::class.java,
        ).allowMainThreadQueries().build()
        try {
            val repo = com.example.data.repository.CubicLibraryRepository(context, db)
            val tracks = listOf(
                sampleTrack("bulk_1", "Song One"),
                sampleTrack("bulk_2", "Song Two"),
                sampleTrack("bulk_3", "Song Three"),
            )
            // Pre-insert bulk_1 already liked
            repo.syncAudioTracks(listOf(tracks[0]))
            repo.toggleFavorite("bulk_1")

            val progressEvents = mutableListOf<Pair<Int, Int>>()
            val updatedCount = repo.bulkFavoriteTracks(tracks) { completed, total ->
                progressEvents += completed to total
            }

            assertEquals(2, updatedCount)
            assertTrue(progressEvents.isNotEmpty())
            assertEquals(2 to 2, progressEvents.last())

            val stored = db.songDao().getSongsByIds(listOf("bulk_1", "bulk_2", "bulk_3"))
            assertEquals(3, stored.size)
            assertTrue(stored.all { it.isFavorite })
        } finally {
            db.close()
        }
    }

    @Test
    fun ipv4FirstDnsPrioritizesIpv4BeforeIpv6() {
        val ipv6 = java.net.InetAddress.getByName("2607:f8b0:4005:80b::200e")
        val ipv4 = java.net.InetAddress.getByName("142.250.190.78")
        val ipv6Second = java.net.InetAddress.getByName("2001:4860:4860::8888")
        val ipv4Second = java.net.InetAddress.getByName("8.8.8.8")

        val dns = com.cubicmusic.innertube.Ipv4FirstDns(
            object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> =
                    listOf(ipv6, ipv4, ipv6Second, ipv4Second)
            },
        )
        val resolved = dns.lookup("rr1---sn-example.googlevideo.com")
        assertEquals(4, resolved.size)
        assertTrue(resolved[0] is java.net.Inet4Address)
        assertTrue(resolved[1] is java.net.Inet4Address)
        assertTrue(resolved[2] is java.net.Inet6Address)
        assertTrue(resolved[3] is java.net.Inet6Address)
        assertEquals("142.250.190.78", resolved[0].hostAddress)
        assertEquals("8.8.8.8", resolved[1].hostAddress)
    }

    @Test
    @OptIn(UnstableApi::class)
    fun networkConnectionFailedDirectWalksFallbackAndEscalatesToYouTubeIFrame() = runBlocking {
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        var recoveryCalls = 0
        val controller = com.example.playback.DualPlayerCrossfadeController(
            context = context,
            streamRecoveryResolver = { _, _, _ ->
                recoveryCalls++
                // Simulate all direct googlevideo.com clients failing on carrier network
                null
            },
        )
        try {
            val directTrack = AudioTrack(
                mediaId = "dQw4w9WgXcQ",
                uri = "https://rr3---sn-example.googlevideo.com/videoplayback?id=123",
                title = "Mobile Network Track",
                artist = "Test Artist",
                album = "Test Album",
                durationMs = 212_000L,
                source = TrackSource.SEARCH,
                resolvedClientName = null, // Labeled DIRECT when blank/null
            )
            controller.playTracks(listOf(directTrack), startIndex = 0)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            recoveryCalls = 0

            val networkError = androidx.media3.common.PlaybackException(
                "Connection failed",
                java.io.IOException("IPv6 route unreachable"),
                androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            )
            controller.simulatePlayerErrorForTests(networkError)

            var tries = 0
            while (!YouTubeIFrameFallbackBridge.state.value.isActive && tries < 20) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper(150L, java.util.concurrent.TimeUnit.MILLISECONDS)
                delay(15L)
                tries++
            }

            assertTrue("Should have attempted direct stream recovery after network error", recoveryCalls >= 1)
            assertTrue(
                "Should automatically escalate to YouTubeIFrameFallbackBridge instead of red Retry banner",
                YouTubeIFrameFallbackBridge.state.value.isActive,
            )
            assertEquals("dQw4w9WgXcQ", YouTubeIFrameFallbackBridge.state.value.videoId)
            assertNull("Should not leave user stuck on a red error banner", controller.uiState.value.error)
        } finally {
            YouTubeIFrameFallbackBridge.stopAndDeactivate()
            controller.release()
        }
    }

    @Test
    fun dailyMixGeneratorBuildsPersonalizedMixesFromHistoryAndSongs() {
        val now = System.currentTimeMillis()
        val songs = listOf(
            com.example.data.db.entities.SongEntity(
                mediaId = "s1",
                uri = "https://music.youtube.com/watch?v=s1",
                title = "Blinding Lights",
                artist = "The Weeknd",
                album = "After Hours",
                durationMs = 200_000L,
                playCount = 12,
                isFavorite = true,
                lastPlayedAtMs = now - 60_000L,
            ),
            com.example.data.db.entities.SongEntity(
                mediaId = "s2",
                uri = "https://music.youtube.com/watch?v=s2",
                title = "Starboy",
                artist = "The Weeknd",
                album = "Starboy",
                durationMs = 210_000L,
                playCount = 8,
            ),
            com.example.data.db.entities.SongEntity(
                mediaId = "s3",
                uri = "https://music.youtube.com/watch?v=s3",
                title = "Get Lucky",
                artist = "Daft Punk",
                album = "RAM",
                durationMs = 248_000L,
                playCount = 5,
                lastPlayedAtMs = now - 120_000L,
            ),
        )
        val history = listOf(
            com.example.data.db.entities.ListeningEventEntity(
                eventId = 1L,
                mediaId = "s1",
                title = "Blinding Lights",
                artistName = "The Weeknd",
                playedAtMs = now - 60_000L,
                dayKey = "2026-12-14",
                listenedDurationMs = 200_000L,
            ),
            com.example.data.db.entities.ListeningEventEntity(
                eventId = 2L,
                mediaId = "s3",
                title = "Get Lucky",
                artistName = "Daft Punk",
                playedAtMs = now - 120_000L,
                dayKey = "2026-12-14",
                listenedDurationMs = 248_000L,
            ),
        )

        val mixes = com.example.data.DailyMixGenerator.buildDailyMixes(songs, history)
        assertEquals(2, mixes.size)
        assertEquals("Daily Mix 1", mixes[0].title)
        assertTrue(mixes[0].subtitle.contains("The Weeknd"))
        assertEquals(2, mixes[0].tracks.size)
        assertEquals("Daily Mix 2", mixes[1].title)
        assertTrue(mixes[1].subtitle.contains("Daft Punk"))

        val jumpBackIn = com.example.data.DailyMixGenerator.buildJumpBackInTracks(songs, history)
        assertEquals(listOf("s1", "s3"), jumpBackIn.map { it.mediaId })
    }

    @Test
    fun playlistM3uAndJsonExportImportRoundTrip() {
        val tracks = listOf(
            AudioTrack(
                mediaId = "J7p4bzqLvCw",
                uri = "https://music.youtube.com/watch?v=J7p4bzqLvCw",
                title = "Blinding Lights",
                artist = "The Weeknd",
                album = "After Hours",
                durationMs = 200_000L,
            ),
            AudioTrack(
                mediaId = "fHI8X4OXluQ",
                uri = "https://music.youtube.com/watch?v=fHI8X4OXluQ",
                title = "Save Your Tears",
                artist = "The Weeknd",
                album = "After Hours",
                durationMs = 215_000L,
            ),
        )

        val m3u = com.example.data.PlaylistShareAndImportManager.exportToM3u("Night Drive", tracks)
        assertTrue(m3u.startsWith("#EXTM3U"))
        assertTrue(m3u.contains("#PLAYLIST:Night Drive"))
        val parsedM3u = com.example.data.PlaylistShareAndImportManager.parseAuto(m3u)
        assertEquals("Night Drive", parsedM3u.name)
        assertEquals(2, parsedM3u.tracks.size)
        assertEquals("J7p4bzqLvCw", parsedM3u.tracks[0].mediaId)
        assertEquals("Blinding Lights", parsedM3u.tracks[0].title)
        assertEquals("The Weeknd", parsedM3u.tracks[0].artist)
        assertEquals(200_000L, parsedM3u.tracks[0].durationMs)

        val json = com.example.data.PlaylistShareAndImportManager.exportToJson("Night Drive", tracks)
        assertTrue(json.contains("Music Stream Pro"))
        val parsedJson = com.example.data.PlaylistShareAndImportManager.parseAuto(json)
        assertEquals("Night Drive", parsedJson.name)
        assertEquals(2, parsedJson.tracks.size)
        assertEquals("fHI8X4OXluQ", parsedJson.tracks[1].mediaId)
        assertEquals("Save Your Tears", parsedJson.tracks[1].title)
        assertEquals(215_000L, parsedJson.tracks[1].durationMs)
    }

    @Test
    @OptIn(UnstableApi::class)
    fun standbyDeckPreBuffersNextTrackAndSwapsSeamlesslyOnSkipToNext() = runBlocking {
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        var swappedCount = 0
        var lastSwappedPlayer: androidx.media3.common.Player? = null
        val controller = com.example.playback.DualPlayerCrossfadeController(
            context = context,
            streamRecoveryResolver = { track, _, _ ->
                track.copy(
                    uri = "https://rr2---sn-example.googlevideo.com/videoplayback?id=${track.mediaId}",
                    resolvedClientName = "ANDROID_VR",
                )
            },
            onActivePlayerSwapped = { newActive ->
                swappedCount++
                lastSwappedPlayer = newActive
            },
            isMeteredNetworkChecker = { false },
        )
        try {
            val t1 = AudioTrack(
                mediaId = "pb_t1",
                uri = "https://rr1---sn-example.googlevideo.com/videoplayback?id=pb_t1",
                title = "Track One",
                artist = "Artist A",
                album = "Test Album",
                durationMs = 180_000L,
                resolvedClientName = "ANDROID_VR",
            )
            val t2 = AudioTrack(
                mediaId = "pb_t2",
                uri = "https://music.youtube.com/watch?v=pb_t2",
                title = "Track Two",
                artist = "Artist B",
                album = "Test Album",
                durationMs = 200_000L,
                resolvedClientName = null,
            )
            val t3 = AudioTrack(
                mediaId = "pb_t3",
                uri = "https://rr1---sn-example.googlevideo.com/videoplayback?id=pb_t3",
                title = "Track Three",
                artist = "Artist C",
                album = "Test Album",
                durationMs = 210_000L,
                resolvedClientName = "ANDROID_VR",
            )

            val initialDeck = controller.currentPlayer
            val initialStandby = controller.standbyPlayerForTests

            controller.playTracks(listOf(t1, t2, t3), startIndex = 0)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            assertEquals("standbyDeck should pre-buffer resolved next track t2", "pb_t2", controller.preBufferedNextMediaId)
            assertEquals("pb_t2", initialStandby.currentMediaItem?.mediaId)
            assertFalse("standbyDeck must remain paused while pre-buffering", initialStandby.playWhenReady)
            assertEquals(0f, initialStandby.volume, 0.001f)
            assertTrue(
                "standbyDeck must be prepared (READY or BUFFERING)",
                initialStandby.playbackState == androidx.media3.common.Player.STATE_READY ||
                    initialStandby.playbackState == androidx.media3.common.Player.STATE_BUFFERING,
            )

            controller.skipToNext()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            assertEquals("skipToNext should swap decks seamlessly", 1, swappedCount)
            assertEquals("Former standbyDeck should now be activeDeck", initialStandby, lastSwappedPlayer)
            assertEquals(initialStandby, controller.currentPlayer)
            assertEquals("Former activeDeck should now be standbyDeck", initialDeck, controller.standbyPlayerForTests)
            assertEquals("New activeDeck must play at full volume", 1f, controller.currentPlayer.volume, 0.001f)
            assertTrue("New activeDeck must start playing immediately", controller.currentPlayer.playWhenReady)
            assertEquals("Full 3-track queue must be matched on swapped activeDeck", 3, controller.currentPlayer.mediaItemCount)
            assertEquals(1, controller.currentPlayer.currentMediaItemIndex)
            assertEquals("pb_t2", controller.currentPlayer.currentMediaItem?.mediaId)
            assertEquals("pb_t2", controller.uiState.value.currentTrack?.mediaId)
            // After swapping to t2, the new standbyDeck should pre-buffer t3
            assertEquals("pb_t3", controller.preBufferedNextMediaId)
        } finally {
            controller.release()
        }
    }

    @Test
    @OptIn(UnstableApi::class)
    fun standbyDeckPreBufferedTrackSwapsSeamlesslyOnStateEndedGapless() = runBlocking {
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        var swappedCount = 0
        val controller = com.example.playback.DualPlayerCrossfadeController(
            context = context,
            onActivePlayerSwapped = { swappedCount++ },
            isMeteredNetworkChecker = { false },
        )
        try {
            // Explicitly ensure 0s gapless crossfade
            controller.updateDspSettings(com.example.playback.DspSettings(crossfadeSeconds = 0f))
            val t1 = AudioTrack(
                mediaId = "gapless_1",
                uri = "https://rr1---sn-example.googlevideo.com/videoplayback?id=gapless_1",
                title = "Gapless First",
                artist = "Artist",
                album = "Test Album",
                durationMs = 180_000L,
                resolvedClientName = "ANDROID_VR",
            )
            val t2 = AudioTrack(
                mediaId = "gapless_2",
                uri = "https://rr1---sn-example.googlevideo.com/videoplayback?id=gapless_2",
                title = "Gapless Second",
                artist = "Artist",
                album = "Test Album",
                durationMs = 195_000L,
                resolvedClientName = "ANDROID_VR",
            )

            val initialStandby = controller.standbyPlayerForTests
            controller.playTracks(listOf(t1, t2), startIndex = 0)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            // Also verify 20s-remaining ticker check keeps t2 pre-buffered on standbyDeck
            controller.triggerPreBufferCheckForTests(positionMs = 165_000L, durationMs = 180_000L)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertEquals("gapless_2", controller.preBufferedNextMediaId)

            controller.simulatePlaybackEndedForTests()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            assertEquals("STATE_ENDED should swap seamlessly to pre-buffered standbyDeck", 1, swappedCount)
            assertEquals(initialStandby, controller.currentPlayer)
            assertEquals("gapless_2", controller.uiState.value.currentTrack?.mediaId)
            assertEquals(1f, controller.currentPlayer.volume, 0.001f)
            assertTrue(controller.currentPlayer.playWhenReady)
            assertEquals(2, controller.currentPlayer.mediaItemCount)
            assertEquals(1, controller.currentPlayer.currentMediaItemIndex)
        } finally {
            controller.release()
        }
    }

    @Test
    @OptIn(UnstableApi::class)
    fun standbyDeckPreBufferSkipsYouTubeIFrameOfflineUncachedAndDataSaverMetered() = runBlocking {
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        var metered = true
        val controller = com.example.playback.DualPlayerCrossfadeController(
            context = context,
            cacheCheckResolver = { _, _ -> false },
            isMeteredNetworkChecker = { metered },
        )
        try {
            val activeTrack = AudioTrack(
                mediaId = "guard_active",
                uri = "https://rr1---sn-example.googlevideo.com/videoplayback?id=guard_active",
                title = "Active Track",
                artist = "Artist",
                album = "Test Album",
                durationMs = 200_000L,
                resolvedClientName = "ANDROID_VR",
            )
            val iframeNext = AudioTrack(
                mediaId = "dQw4w9WgXcQ",
                uri = "${YouTubeIFrameFallbackBridge.SCHEME_PREFIX}dQw4w9WgXcQ",
                title = "IFrame Next",
                artist = "Artist",
                album = "Test Album",
                durationMs = 212_000L,
                resolvedClientName = "YOUTUBE_IFRAME",
            )
            val remoteNext = AudioTrack(
                mediaId = "guard_remote_next",
                uri = "https://rr1---sn-example.googlevideo.com/videoplayback?id=guard_remote_next",
                title = "Remote Next",
                artist = "Artist",
                album = "Test Album",
                durationMs = 205_000L,
                resolvedClientName = "ANDROID_VR",
            )

            // 1. Skip ytiframe:// tracks
            controller.playTracks(listOf(activeTrack, iframeNext), startIndex = 0)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertNull("Must skip standby pre-buffer for ytiframe:// tracks", controller.preBufferedNextMediaId)
            assertEquals(0, controller.standbyPlayerForTests.mediaItemCount)

            // 2. Skip uncached remote tracks in Offline Mode
            controller.updateStorageSettings(
                com.example.playback.EngineStorageSettings(offlineModeEnabled = true, dataSaverEnabled = false),
            )
            controller.playTracks(
                listOf(activeTrack.copy(uri = "file:///offline/active.m4a", resolvedClientName = "LOCAL_DOWNLOAD"), remoteNext),
                startIndex = 0,
            )
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertNull("Must skip standby pre-buffer for uncached remote track in Offline Mode", controller.preBufferedNextMediaId)
            assertEquals(0, controller.standbyPlayerForTests.mediaItemCount)

            // 3. Skip remote uncached tracks in Data Saver on metered network
            metered = true
            controller.updateStorageSettings(
                com.example.playback.EngineStorageSettings(offlineModeEnabled = false, dataSaverEnabled = true),
            )
            controller.playTracks(listOf(activeTrack, remoteNext), startIndex = 0)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.triggerPreBufferCheckForTests(positionMs = 195_000L, durationMs = 200_000L)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertNull("Must skip standby pre-buffer under Data Saver on metered network", controller.preBufferedNextMediaId)
            assertEquals(0, controller.standbyPlayerForTests.mediaItemCount)

            // On unmetered Wi-Fi with Data Saver enabled, pre-buffer triggers only inside 10s window
            metered = false
            controller.triggerPreBufferCheckForTests(positionMs = 185_000L, durationMs = 200_000L) // 15s remaining -> outside 10s Data Saver window
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertNull("Data Saver should defer remote pre-buffer until <=10s remaining", controller.preBufferedNextMediaId)

            controller.triggerPreBufferCheckForTests(positionMs = 192_000L, durationMs = 200_000L) // 8s remaining -> inside 10s window
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertEquals("guard_remote_next", controller.preBufferedNextMediaId)
        } finally {
            controller.release()
        }
    }

    @Test
    @OptIn(UnstableApi::class)
    fun standbyDeckPreBufferInvalidatesOnQueueMutationsAndModeChanges() = runBlocking {
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val controller = com.example.playback.DualPlayerCrossfadeController(
            context = context,
            isMeteredNetworkChecker = { false },
        )
        try {
            val t1 = AudioTrack("inv_1", "https://rr1---sn-example.googlevideo.com/v?1", "T1", "A", "Album", durationMs = 180_000L, resolvedClientName = "ANDROID_VR")
            val t2 = AudioTrack("inv_2", "https://rr1---sn-example.googlevideo.com/v?2", "T2", "A", "Album", durationMs = 180_000L, resolvedClientName = "ANDROID_VR")
            val t3 = AudioTrack("inv_3", "https://rr1---sn-example.googlevideo.com/v?3", "T3", "A", "Album", durationMs = 180_000L, resolvedClientName = "ANDROID_VR")
            val tUrgent = AudioTrack("inv_urgent", "https://rr1---sn-example.googlevideo.com/v?u", "Urgent", "A", "Album", durationMs = 180_000L, resolvedClientName = "ANDROID_VR")

            controller.playTracks(listOf(t1, t2, t3), startIndex = 0)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertEquals("inv_2", controller.preBufferedNextMediaId)

            // playNext replaces the upcoming track -> standbyDeck updates to tUrgent
            controller.playNext(tUrgent)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertEquals("inv_urgent", controller.preBufferedNextMediaId)

            // removeFromQueue(1) removes tUrgent -> standbyDeck updates back to t2
            controller.removeFromQueue(1)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertEquals("inv_2", controller.preBufferedNextMediaId)

            // moveQueueItem(2 -> 1) moves t3 ahead of t2 -> standbyDeck updates to t3
            controller.moveQueueItem(2, 1)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertEquals("inv_3", controller.preBufferedNextMediaId)

            // cycleRepeatMode: OFF -> ALL -> ONE (REPEAT_ONE clears standbyDeck pre-buffer)
            controller.cycleRepeatMode() // ALL
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertEquals("inv_3", controller.preBufferedNextMediaId)

            controller.cycleRepeatMode() // ONE
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertNull("REPEAT_ONE must invalidate standby pre-buffer", controller.preBufferedNextMediaId)
            assertEquals(0, controller.standbyPlayerForTests.mediaItemCount)

            controller.cycleRepeatMode() // OFF again -> restores pre-buffer
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertEquals("inv_3", controller.preBufferedNextMediaId)

            // toggleShuffle invalidates and re-evaluates upcoming track cleanly
            controller.toggleShuffle()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue(controller.uiState.value.shuffleEnabled)

            // stopAndClearQueue clears standby pre-buffer completely
            controller.stopAndClearQueue()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertNull(controller.preBufferedNextMediaId)
            assertEquals(0, controller.standbyPlayerForTests.mediaItemCount)
        } finally {
            controller.release()
        }
    }

    @Test
    fun trackPreferencesPersistsHiddenPlaylistTracksAndTasteExclusions() = runBlocking {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val repo = com.example.data.TrackPreferencesRepository(context)

        // Toggle hide in playlist 42 for mediaId "song_hidden_1"
        val hiddenNow = repo.toggleHideInPlaylist(42L, "song_hidden_1")
        assertTrue("Expected song to be hidden in playlist 42", hiddenNow)
        val hiddenMap1 = repo.hiddenPlaylistTracksFlow.first()
        assertTrue(hiddenMap1[42L]?.contains("song_hidden_1") == true)

        // Toggle again -> unhidden
        val stillHidden = repo.toggleHideInPlaylist(42L, "song_hidden_1")
        assertFalse("Expected song to be unhidden after second toggle", stillHidden)
        val hiddenMap2 = repo.hiddenPlaylistTracksFlow.first()
        assertFalse(hiddenMap2[42L]?.contains("song_hidden_1") == true)

        // Toggle taste profile exclusion for "song_excluded_1"
        val excludedNow = repo.toggleExcludeFromTasteProfile("song_excluded_1")
        assertTrue("Expected song to be excluded from taste profile", excludedNow)
        val excludedSet1 = repo.excludedTasteProfileIdsFlow.first()
        assertTrue(excludedSet1.contains("song_excluded_1"))

        // Toggle again -> re-included
        val stillExcluded = repo.toggleExcludeFromTasteProfile("song_excluded_1")
        assertFalse("Expected song to be included back in taste profile", stillExcluded)
        val excludedSet2 = repo.excludedTasteProfileIdsFlow.first()
        assertFalse(excludedSet2.contains("song_excluded_1"))
    }

    @Test
    fun dailyMixGeneratorIgnoresExcludedTasteProfileTracks() {
        val now = System.currentTimeMillis()
        val songs = listOf(
            com.example.data.db.entities.SongEntity(
                mediaId = "t_keep",
                uri = "https://music.youtube.com/watch?v=t_keep",
                title = "Keep Track",
                artist = "Keep Artist",
                album = "Album A",
                durationMs = 200_000L,
                playCount = 5,
                lastPlayedAtMs = now - 10_000L,
            ),
            com.example.data.db.entities.SongEntity(
                mediaId = "t_excl",
                uri = "https://music.youtube.com/watch?v=t_excl",
                title = "Sleep Noise Track",
                artist = "Rain Sounds",
                album = "White Noise",
                durationMs = 300_000L,
                playCount = 99,
                lastPlayedAtMs = now - 5_000L,
            ),
        )
        val history = listOf(
            com.example.data.db.entities.ListeningEventEntity(
                eventId = 1L,
                mediaId = "t_excl",
                title = "Sleep Noise Track",
                artistName = "Rain Sounds",
                playedAtMs = now - 5_000L,
                dayKey = "2026-12-14",
                listenedDurationMs = 300_000L,
            ),
            com.example.data.db.entities.ListeningEventEntity(
                eventId = 2L,
                mediaId = "t_keep",
                title = "Keep Track",
                artistName = "Keep Artist",
                playedAtMs = now - 10_000L,
                dayKey = "2026-12-14",
                listenedDurationMs = 200_000L,
            ),
        )

        val excluded = setOf("t_excl")
        val mixes = com.example.data.DailyMixGenerator.buildDailyMixes(
            allSongs = songs,
            recentHistory = history,
            excludedMediaIds = excluded,
        )
        assertEquals(1, mixes.size)
        assertTrue(mixes.flatMap { it.tracks }.none { it.mediaId == "t_excl" })
        assertEquals(listOf("t_keep"), mixes.first().tracks.map { it.mediaId })

        val jumpBackIn = com.example.data.DailyMixGenerator.buildJumpBackInTracks(
            allSongs = songs,
            recentHistory = history,
            excludedMediaIds = excluded,
        )
        assertEquals(listOf("t_keep"), jumpBackIn.map { it.mediaId })
    }

    @Test
    fun youtubeIFrameBridgeRetainsBackgroundWebViewUntilExplicitDestroy() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        YouTubeIFrameFallbackBridge.detachAndDestroyWebView()
        assertNull(YouTubeIFrameFallbackBridge.getRetainedWebViewForTests())

        YouTubeIFrameFallbackBridge.ensureBackgroundWebView(context)
        val wv1 = YouTubeIFrameFallbackBridge.getRetainedWebViewForTests()
        assertTrue("Background WebView should be created on applicationContext", wv1 != null)

        YouTubeIFrameFallbackBridge.ensureBackgroundWebView(context)
        val wv2 = YouTubeIFrameFallbackBridge.getRetainedWebViewForTests()
        assertTrue("Background WebView should be reused rather than recreated", wv1 === wv2)

        // Calling keepAliveInBackground should keep bridge usable without throwing
        YouTubeIFrameFallbackBridge.keepAliveInBackground()
        assertTrue(YouTubeIFrameFallbackBridge.getRetainedWebViewForTests() === wv1)

        // Explicit service teardown clears and releases the retained WebView
        YouTubeIFrameFallbackBridge.detachAndDestroyWebView()
        assertNull("detachAndDestroyWebView must clear retained WebView", YouTubeIFrameFallbackBridge.getRetainedWebViewForTests())

        YouTubeIFrameFallbackBridge.ensureBackgroundWebView(context)
        val wv3 = YouTubeIFrameFallbackBridge.getRetainedWebViewForTests()
        assertTrue("After explicit destroy, a fresh WebView should be provisioned", wv3 != null && wv3 !== wv1)
        YouTubeIFrameFallbackBridge.detachAndDestroyWebView()
    }

    @Test
    fun playbackServiceBridgeStartsForegroundServiceOnDispatch() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        shadowApp.clearStartedServices()

        com.example.playback.PlaybackServiceBridge.ensureForegroundServiceStarted(app)

        val startedIntent = shadowApp.nextStartedService
        assertTrue(
            "Expected PlayerServiceModern service start intent to be dispatched",
            startedIntent != null && startedIntent.component?.className == com.example.playback.PlayerServiceModern::class.java.name,
        )
    }

    @Test
    @OptIn(UnstableApi::class)
    fun sharedAudioFocusPreventsDualDeckCollisionAndHandlesTransientLossAndGain() = runBlocking {
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val controller = com.example.playback.DualPlayerCrossfadeController(
            context = context,
            isMeteredNetworkChecker = { false },
        )
        try {
            val t1 = AudioTrack(
                mediaId = "af_1",
                uri = "https://rr1---sn-example.googlevideo.com/videoplayback?id=af_1",
                title = "Focus Track 1",
                artist = "Artist One",
                album = "Album",
                durationMs = 180_000L,
                resolvedClientName = "ANDROID_VR",
            )
            val t2 = AudioTrack(
                mediaId = "af_2",
                uri = "https://rr1---sn-example.googlevideo.com/videoplayback?id=af_2",
                title = "Focus Track 2",
                artist = "Artist Two",
                album = "Album",
                durationMs = 190_000L,
                resolvedClientName = "ANDROID_VR",
            )

            controller.playTracks(listOf(t1, t2), startIndex = 0)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("Shared AudioFocus must be held while playing", controller.hasSharedAudioFocusForTests)
            assertTrue("Initial active deck must be playWhenReady=true", controller.currentPlayer.playWhenReady)

            // Auto-advance swap to pre-buffered standbyDeck must NOT collide over AudioFocus or pause
            controller.simulatePlaybackEndedForTests()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("Shared AudioFocus must remain held across deck swap", controller.hasSharedAudioFocusForTests)
            assertTrue("Newly swapped activeDeck must stay playWhenReady=true", controller.currentPlayer.playWhenReady)
            assertEquals("af_2", controller.uiState.value.currentTrack?.mediaId)

            // Duck on AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK and restore on AUDIOFOCUS_GAIN
            controller.simulateAudioFocusChangeForTests(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
            assertTrue(controller.isDuckedForTests)
            assertEquals(0.25f, controller.currentPlayer.volume, 0.01f)
            controller.simulateAudioFocusChangeForTests(android.media.AudioManager.AUDIOFOCUS_GAIN)
            assertFalse(controller.isDuckedForTests)
            assertEquals(1f, controller.currentPlayer.volume, 0.01f)

            // Pause on AUDIOFOCUS_LOSS_TRANSIENT and auto-resume on AUDIOFOCUS_GAIN
            controller.simulateAudioFocusChangeForTests(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
            assertFalse("Transient focus loss must pause activeDeck", controller.currentPlayer.playWhenReady)
            controller.simulateAudioFocusChangeForTests(android.media.AudioManager.AUDIOFOCUS_GAIN)
            assertTrue("Focus regain after transient loss must resume activeDeck", controller.currentPlayer.playWhenReady)

            // Permanent AUDIOFOCUS_LOSS pauses without auto-resuming
            controller.simulateAudioFocusChangeForTests(android.media.AudioManager.AUDIOFOCUS_LOSS)
            assertFalse(controller.hasSharedAudioFocusForTests)
            assertFalse(controller.currentPlayer.playWhenReady)
        } finally {
            controller.release()
        }
    }

    @Test
    @OptIn(UnstableApi::class)
    fun replaceTrackInPlaceResetsPositionToZeroWhenRecoveringNewAutoAdvancedTrack() = runBlocking {
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val controller = com.example.playback.DualPlayerCrossfadeController(
            context = context,
            isMeteredNetworkChecker = { false },
        )
        try {
            val t1 = AudioTrack(
                mediaId = "rec_1",
                uri = "https://rr1---sn-example.googlevideo.com/videoplayback?id=rec_1",
                title = "Track 1",
                artist = "Artist",
                album = "Album",
                durationMs = 180_000L,
                resolvedClientName = "ANDROID_VR",
            )
            val t2 = AudioTrack(
                mediaId = "rec_2",
                uri = "https://rr1---sn-example.googlevideo.com/videoplayback?id=rec_2",
                title = "Track 2",
                artist = "Artist",
                album = "Album",
                durationMs = 200_000L,
                resolvedClientName = "ANDROID_VR",
            )

            controller.playTracks(listOf(t1, t2), startIndex = 0)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            // Recovering track 2 (different from lastConfirmedMediaId rec_1) with stale 175s position must reset to 0L
            val freshT2 = t2.copy(
                uri = "https://rr3---sn-example.googlevideo.com/videoplayback?id=rec_2_fresh",
                resolvedClientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            )
            controller.simulateReplaceTrackInPlaceForTests(index = 1, updatedTrack = freshT2, resumePosMs = 175_000L)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            assertEquals("rec_2", controller.uiState.value.currentTrack?.mediaId)
            assertEquals("New auto-advanced track recovery must reset position to 0ms", 0L, controller.uiState.value.positionMs)
            assertTrue("Recovered track must immediately play", controller.currentPlayer.playWhenReady)
        } finally {
            controller.release()
        }
    }

    @Test
    fun youtubeIFrameBridgeKeepsPendingAutoPlayActiveOnTrackEndedAndCued() {
        YouTubeIFrameFallbackBridge.resetSessionModeForTests()
        YouTubeIFrameFallbackBridge.stopAndDeactivate()
        YouTubeIFrameFallbackBridge.onCheckSleepTimerEndOfTrack = null

        val t1 = AudioTrack(
            mediaId = "dQw4w9WgXcQ",
            uri = "${YouTubeIFrameFallbackBridge.SCHEME_PREFIX}dQw4w9WgXcQ",
            title = "First YT Track",
            artist = "Artist A",
            album = "Album",
            durationMs = 210_000L,
        )
        val t2 = AudioTrack(
            mediaId = "9bZkp7q19f0",
            uri = "${YouTubeIFrameFallbackBridge.SCHEME_PREFIX}9bZkp7q19f0",
            title = "Second YT Track",
            artist = "Artist B",
            album = "Album",
            durationMs = 220_000L,
        )

        YouTubeIFrameFallbackBridge.playQueue(listOf(t1, t2), startIndex = 0)
        assertTrue("Initial playQueue must set pendingAutoPlay=true", YouTubeIFrameFallbackBridge.isPendingAutoPlayForTests)

        // First track starts playing -> pendingAutoPlay clears
        YouTubeIFrameFallbackBridge.onJsStateChanged(1)
        assertFalse("PLAYING state clears pendingAutoPlay", YouTubeIFrameFallbackBridge.isPendingAutoPlayForTests)

        // First track ends -> auto-advances to t2 with pendingAutoPlay=true
        YouTubeIFrameFallbackBridge.onJsStateChanged(0)
        assertEquals("9bZkp7q19f0", YouTubeIFrameFallbackBridge.state.value.videoId)
        assertEquals(1, YouTubeIFrameFallbackBridge.state.value.currentIndex)
        assertTrue("Auto-advance on ENDED must keep pendingAutoPlay=true", YouTubeIFrameFallbackBridge.isPendingAutoPlayForTests)

        // CUED (5) and UNSTARTED (-1) must keep pendingAutoPlay=true so playback kicks automatically
        YouTubeIFrameFallbackBridge.onJsStateChanged(5)
        assertTrue("CUED state must preserve pendingAutoPlay=true", YouTubeIFrameFallbackBridge.isPendingAutoPlayForTests)
        assertTrue("CUED while pendingAutoPlay should show buffering instead of stalled pause", YouTubeIFrameFallbackBridge.state.value.isBuffering)

        // Explicit PLAYING (1) confirms start and clears pendingAutoPlay
        YouTubeIFrameFallbackBridge.onJsStateChanged(1)
        assertFalse(YouTubeIFrameFallbackBridge.isPendingAutoPlayForTests)
        assertTrue(YouTubeIFrameFallbackBridge.state.value.isPlaying)

        // Explicit user pause clears pendingAutoPlay
        YouTubeIFrameFallbackBridge.pause()
        assertFalse(YouTubeIFrameFallbackBridge.isPendingAutoPlayForTests)

        YouTubeIFrameFallbackBridge.stopAndDeactivate()
    }

    @Test
    fun parseCreditArtistsSplitsCollaboratorsCleanly() {
        val parsed = com.example.ui.components.parseCreditArtists(
            "The Weeknd, Daft Punk feat. Pharrell Williams & Gesaffelstein",
        )
        assertEquals(
            listOf("The Weeknd", "Daft Punk", "Pharrell Williams", "Gesaffelstein"),
            parsed,
        )
        assertEquals(listOf("Unknown Artist"), com.example.ui.components.parseCreditArtists("   "))
    }

    @Test
    fun queryAudioOutputRoutesReturnsLiveDeviceNameAndActiveRoute() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val (activeLabel, routes) = com.example.ui.components.queryAudioOutputRoutes(context)
        assertTrue("Active output device name must not be blank", activeLabel.isNotBlank())
        assertTrue("Should return at least one audio output route", routes.isNotEmpty())
        assertTrue("At least one audio output route must be marked active", routes.any { it.isActive })
    }

    @Test
    fun lyricsQueryNormalizerStripsVideoTagsMovieFromAndFeatNoise() {
        val query = com.cubicmusic.extensions.lyrics.LyricsQueryNormalizer.normalize(
            title = "Kesariya (Official Video) [4K] From \"Brahmastra\" ft. Pritam | Full Song",
            artist = "Arijit Singh - Topic",
        )
        assertEquals("Kesariya", query.cleanTitle)
        assertEquals("Arijit Singh", query.cleanArtist)
        assertEquals("Kesariya", query.simplifiedTitle)
        assertEquals("Arijit Singh", query.primaryArtist)

        val collab = com.cubicmusic.extensions.lyrics.LyricsQueryNormalizer.normalize(
            title = "Belageddu - Kirik Party (Lyrical Video)",
            artist = "Vijay Prakash, B. Ajaneesh Loknath VEVO",
        )
        assertEquals("Belageddu - Kirik Party", collab.cleanTitle)
        assertEquals("Belageddu", collab.simplifiedTitle)
        assertEquals("Vijay Prakash", collab.primaryArtist)
    }

    @Test
    fun timedTextTrackListDiscoverySelectsBestNativeOrManualTrack() {
        val trackListXml = """
            <transcript_list docid="12345">
              <track id="0" name="" lang_code="en" kind="asr"/>
              <track id="1" name="Hindi Lyrics" lang_code="hi"/>
              <track id="2" name="" lang_code="kn"/>
            </transcript_list>
        """.trimIndent()

        val tracks = com.cubicmusic.extensions.lyrics.LyricsEngine.parseTimedTextTrackList(trackListXml)
        assertEquals(3, tracks.size)

        val best = com.cubicmusic.extensions.lyrics.LyricsEngine.selectBestTimedTextTrack(tracks, deviceLang = "en")
        assertEquals("hi", best?.langCode)
        assertEquals("Hindi Lyrics", best?.name)

        // Even when only a non-English native track exists, it must still be selected
        val kannadaOnly = com.cubicmusic.extensions.lyrics.LyricsEngine.parseTimedTextTrackList(
            """<transcript_list><track id="0" name="" lang_code="kn"/></transcript_list>""",
        )
        val bestKn = com.cubicmusic.extensions.lyrics.LyricsEngine.selectBestTimedTextTrack(kannadaOnly, deviceLang = "en")
        assertEquals("kn", bestKn?.langCode)

        // XML caption body parsing produces sorted non-overlapping synced lines
        val captionXml = """
            <transcript>
              <text start="12.5" dur="3.2">Kesariya tera &amp; ishq hai piya</text>
              <text start="16.0" dur="3.5">Rang jaaun jo main haath lagaaun</text>
            </transcript>
        """.trimIndent()
        val parsedLines = com.cubicmusic.extensions.lyrics.LyricsEngine.parseTimedTextXmlBody(captionXml)
        assertEquals(2, parsedLines.size)
        assertEquals(12_500L, parsedLines[0].startMs)
        assertEquals("Kesariya tera & ishq hai piya", parsedLines[0].text)
        assertEquals(16_000L, parsedLines[1].startMs)
    }

    @Test
    fun youtubeMusicInnertubeLyricsExtractionAndSyntheticTimestamps() {
        val nextJson = org.json.JSONObject(
            """
            {
              "contents": {
                "singleColumnMusicWatchNextResultsRenderer": {
                  "tabbedRenderer": {
                    "watchNextTabbedResultsRenderer": {
                      "tabs": [
                        { "tabRenderer": { "title": "Up next" } },
                        {
                          "tabRenderer": {
                            "title": "Lyrics",
                            "endpoint": {
                              "browseEndpoint": {
                                "browseId": "MPLYt_abc123XYZ"
                              }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
            """.trimIndent(),
        )
        assertEquals(
            "MPLYt_abc123XYZ",
            com.cubicmusic.extensions.lyrics.LyricsEngine.extractLyricsBrowseId(nextJson),
        )

        val browseJson = org.json.JSONObject(
            """
            {
              "contents": {
                "sectionListRenderer": {
                  "contents": [
                    {
                      "musicDescriptionShelfRenderer": {
                        "description": {
                          "runs": [
                            { "text": "Line one of song\nLine two of song\nLine three of song\nLine four of song" }
                          ]
                        }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        )
        val result = com.cubicmusic.extensions.lyrics.LyricsEngine.parseYouTubeMusicLyricsPayload(
            mediaId = "vid123",
            browseJson = browseJson,
            durationMs = 200_000L,
        )
        assertTrue("Expected parsed YT Music lyrics result", result != null)
        assertEquals(com.cubicmusic.extensions.LyricsProviderId.YOUTUBE_MUSIC, result!!.provider)
        assertTrue("Plain lyrics should synthesize synced timestamps", result.isSynced)
        assertTrue("Plain lyrics should mark isSyntheticSync=true", result.isSyntheticSync)
        assertEquals(4, result.lines.size)
        assertTrue("Should skip intro padding (> 0ms)", result.lines.first().startMs > 0L)
        assertTrue("Should leave outro padding (< durationMs)", result.lines.last().endMs < 200_000L)
        for (i in 0 until result.lines.lastIndex) {
            assertTrue(
                "Synthesized line timestamps must be strictly increasing",
                result.lines[i].startMs < result.lines[i + 1].startMs,
            )
        }
    }

    @Test
    fun lyricsTransliteratorConvertsNonLatinScriptsAndPreservesWordTimestamps() {
        val transliterator = com.cubicmusic.extensions.lyrics.LyricsTransliterator

        // Pure Latin text must remain unchanged
        assertFalse(transliterator.containsNonLatinScript("Hello world, keep singing!"))
        assertEquals("Hello world, keep singing!", transliterator.transliterate("Hello world, keep singing!"))

        // Fallback Unicode-table transliterator must convert Indic, Korean, and Japanese to ASCII phonetics
        val hindi = transliterator.transliterateFallback("तुम ही हो")
        assertFalse("Hindi fallback should contain only Latin/ASCII", transliterator.containsNonLatinScript(hindi))
        assertTrue("Hindi phonetic output should resemble 'tum hi ho' (got: $hindi)", hindi.lowercase().contains("tum") && hindi.lowercase().contains("ho"))

        val kannada = transliterator.transliterateFallback("ನೀನೇ")
        assertFalse("Kannada fallback should contain only Latin/ASCII", transliterator.containsNonLatinScript(kannada))
        assertTrue("Kannada phonetic output should not be blank (got: $kannada)", kannada.isNotBlank())

        val tamil = transliterator.transliterateFallback("வணக்கம்")
        assertFalse("Tamil fallback should contain only Latin/ASCII", transliterator.containsNonLatinScript(tamil))
        assertTrue("Tamil phonetic output should not be blank (got: $tamil)", tamil.isNotBlank())

        val telugu = transliterator.transliterateFallback("నమస్కారం")
        assertFalse("Telugu fallback should contain only Latin/ASCII", transliterator.containsNonLatinScript(telugu))
        assertTrue("Telugu phonetic output should not be blank (got: $telugu)", telugu.isNotBlank())

        val korean = transliterator.transliterateFallback("사랑해")
        assertFalse("Korean fallback should contain only Latin/ASCII", transliterator.containsNonLatinScript(korean))
        assertTrue("Korean phonetic output should contain 'sa' (got: $korean)", korean.lowercase().contains("sa"))

        val japanese = transliterator.transliterateFallback("さくら")
        assertFalse("Japanese fallback should contain only Latin/ASCII", transliterator.containsNonLatinScript(japanese))
        assertEquals("sakura", japanese.lowercase())

        // transliterateLines + computeEffectiveWordTimings must preserve exact word timestamps
        val syncedLine = com.cubicmusic.extensions.LyricsLine(
            startMs = 10_000L,
            endMs = 14_000L,
            text = "तुम ही हो",
            words = listOf(
                com.cubicmusic.extensions.WordTiming(startMs = 10_000L, endMs = 11_200L, text = "तुम"),
                com.cubicmusic.extensions.WordTiming(startMs = 11_200L, endMs = 12_400L, text = "ही"),
                com.cubicmusic.extensions.WordTiming(startMs = 12_400L, endMs = 14_000L, text = "हो"),
            ),
        )
        val romanizedLines = transliterator.transliterateLines(listOf(syncedLine))
        assertEquals(1, romanizedLines.size)
        val romLine = romanizedLines.first()
        assertEquals(10_000L, romLine.startMs)
        assertEquals(14_000L, romLine.endMs)
        assertFalse("Romanized line should be Latin/ASCII", transliterator.containsNonLatinScript(romLine.romanizedText.orEmpty()))

        val effectiveWords = com.example.ui.components.computeEffectiveWordTimings(
            line = romLine,
            nextLineStartMs = 15_000L,
            useRomanized = true,
        )
        assertEquals(3, effectiveWords.size)
        assertEquals(10_000L, effectiveWords[0].startMs)
        assertEquals(11_200L, effectiveWords[0].endMs)
        assertEquals(11_200L, effectiveWords[1].startMs)
        assertEquals(12_400L, effectiveWords[1].endMs)
        assertEquals(12_400L, effectiveWords[2].startMs)
        assertEquals(14_000L, effectiveWords[2].endMs)
        effectiveWords.forEach { w ->
            assertFalse("Karaoke word '${w.text}' should be phonetic Latin", transliterator.containsNonLatinScript(w.text))
            assertTrue("Karaoke word should be non-blank", w.text.isNotBlank())
        }
    }

    @Test
    fun widgetDynamicArtworkColorSamplingAndDarkFallback() {
        val style = com.example.widget.WidgetStyleAndTiles
        assertEquals(style.DEFAULT_DARK_BG_COLOR, style.sampleWidgetBackgroundColor(null))

        // Vivid crimson album art -> should sample a distinct, dark, legible red-tinted card surface
        val redArt = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        redArt.eraseColor(android.graphics.Color.rgb(220, 35, 45))
        val redTint = style.sampleWidgetBackgroundColor(redArt)
        assertEquals(0xFF, android.graphics.Color.alpha(redTint))
        assertTrue(
            "Red artwork tint should lean warmer/redder than blue channel",
            android.graphics.Color.red(redTint) > android.graphics.Color.blue(redTint),
        )
        assertTrue(
            "Tinted widget background must stay dark enough for high-contrast white text",
            androidx.core.graphics.ColorUtils.calculateLuminance(redTint) < 0.25,
        )

        // Vivid emerald album art -> should lean greener
        val greenArt = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        greenArt.eraseColor(android.graphics.Color.rgb(29, 185, 84))
        val greenTint = style.sampleWidgetBackgroundColor(greenArt)
        assertTrue(
            "Green artwork tint should lean greener than red channel",
            android.graphics.Color.green(greenTint) > android.graphics.Color.red(greenTint),
        )

        // Rounded square bitmap center-crops both square and rectangular art into an ARGB_8888 square
        val rounded = style.createRoundedSquareBitmap(redArt, targetSizePx = 128, cornerRadiusRatio = 0.20f)
        assertEquals(128, rounded.width)
        assertEquals(128, rounded.height)
        assertFalse(rounded.isRecycled)
        assertEquals(android.graphics.Bitmap.Config.ARGB_8888, rounded.config)

        val landscapeArt = android.graphics.Bitmap.createBitmap(120, 60, android.graphics.Bitmap.Config.ARGB_8888)
        landscapeArt.eraseColor(android.graphics.Color.rgb(30, 80, 210))
        val roundedLandscape = style.createRoundedSquareBitmap(landscapeArt, targetSizePx = 144, cornerRadiusRatio = 0.16f)
        assertEquals(144, roundedLandscape.width)
        assertEquals(144, roundedLandscape.height)
        assertFalse(roundedLandscape.isRecycled)
    }

    @Test
    fun widgetResponsiveLayoutSwitchesBetweenCompact4x1AndExpanded4x2() {
        val style = com.example.widget.WidgetStyleAndTiles
        val compactBundle = android.os.Bundle().apply {
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72)
        }
        val boundaryCompactBundle = android.os.Bundle().apply {
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 119)
        }
        val expandedBundle = android.os.Bundle().apply {
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 120)
        }
        val tallExpandedBundle = android.os.Bundle().apply {
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
        }

        assertEquals(com.example.widget.WidgetLayoutMode.COMPACT_4X1, style.resolveLayoutMode(compactBundle))
        assertEquals(com.example.widget.WidgetLayoutMode.COMPACT_4X1, style.resolveLayoutMode(boundaryCompactBundle))
        assertEquals(com.example.widget.WidgetLayoutMode.EXPANDED_4X2, style.resolveLayoutMode(expandedBundle))
        assertEquals(com.example.widget.WidgetLayoutMode.EXPANDED_4X2, style.resolveLayoutMode(tallExpandedBundle))
        assertEquals(com.example.widget.WidgetLayoutMode.COMPACT_4X1, style.resolveLayoutMode(null, defaultCompact = true))
        assertEquals(com.example.widget.WidgetLayoutMode.EXPANDED_4X2, style.resolveLayoutMode(null, defaultCompact = false))

        // Verify both RemoteViews layouts build cleanly with real resource IDs
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val compactRv = com.example.widget.CubicMusicWidgetProvider.buildRemoteViews(
            context = context,
            mode = com.example.widget.WidgetLayoutMode.COMPACT_4X1,
            title = "Blinding Lights",
            artist = "The Weeknd",
            isPlaying = true,
            backgroundTintColor = style.DEFAULT_DARK_BG_COLOR,
            artworkBitmap = null,
            recentTiles = emptyList(),
            recentTileBitmaps = emptyList(),
        )
        assertEquals(R.layout.widget_cubic_music_compact, compactRv.layoutId)

        val expandedRv = com.example.widget.CubicMusicWidgetProvider.buildRemoteViews(
            context = context,
            mode = com.example.widget.WidgetLayoutMode.EXPANDED_4X2,
            title = "Blinding Lights",
            artist = "The Weeknd",
            isPlaying = false,
            backgroundTintColor = style.DEFAULT_DARK_BG_COLOR,
            artworkBitmap = null,
            recentTiles = listOf(
                com.example.widget.WidgetQuickTile(
                    kind = com.example.widget.WidgetQuickTileKind.PLAYLIST,
                    title = "Night Drive",
                    playlistId = 7L,
                ),
                com.example.widget.WidgetQuickTile(
                    kind = com.example.widget.WidgetQuickTileKind.ALBUM,
                    title = "After Hours",
                    albumName = "After Hours",
                    artistName = "The Weeknd",
                ),
            ),
            recentTileBitmaps = listOf(null, null),
        )
        assertEquals(R.layout.widget_cubic_music_expanded, expandedRv.layoutId)
    }

    @Test
    fun widgetRecentCollectionTilesAndLaunchCommandRoundTrip() {
        val style = com.example.widget.WidgetStyleAndTiles
        val song1 = com.example.data.db.entities.SongEntity(
            mediaId = "s1",
            uri = "https://music.youtube.com/watch?v=s1",
            title = "Blinding Lights",
            artist = "The Weeknd",
            album = "After Hours",
            artworkUri = "https://img.example/after_hours.jpg",
            lastPlayedAtMs = 5_000L,
        )
        val song2 = com.example.data.db.entities.SongEntity(
            mediaId = "s2",
            uri = "https://music.youtube.com/watch?v=s2",
            title = "Random Single",
            artist = "Indie Artist",
            album = "Single",
            lastPlayedAtMs = 9_000L,
        )
        val pl = com.example.data.db.entities.PlaylistEntity(
            playlistId = 42L,
            name = "Late Night Synth",
            isPinned = true,
            updatedAtMs = 10_000L,
        )
        val mapping = com.example.data.db.entities.PlaylistSongCrossRef(
            playlistId = 42L,
            mediaId = "s1",
            position = 0,
        )

        // Slot 3 gets pinned playlist with song artwork inherited; slot 4 gets non-generic album "After Hours"
        val tiles = style.buildRecentCollectionTiles(
            playlists = listOf(pl),
            mappings = listOf(mapping),
            songs = listOf(song1, song2),
        )
        assertEquals(2, tiles.size)
        assertEquals(com.example.widget.WidgetQuickTileKind.PLAYLIST, tiles[0].kind)
        assertEquals("Late Night Synth", tiles[0].title)
        assertEquals("https://img.example/after_hours.jpg", tiles[0].artworkUri)

        assertEquals(com.example.widget.WidgetQuickTileKind.ALBUM, tiles[1].kind)
        assertEquals("After Hours", tiles[1].title)

        // Empty library falls back cleanly to Quick Picks & Your Library
        val fallbackTiles = style.buildRecentCollectionTiles(emptyList(), emptyList(), emptyList())
        assertEquals(2, fallbackTiles.size)
        assertEquals(com.example.widget.WidgetQuickTileKind.QUICK_PICKS, fallbackTiles[0].kind)
        assertEquals(com.example.widget.WidgetQuickTileKind.LIBRARY, fallbackTiles[1].kind)

        // Round-trip launch command parsing for Liked Songs, Song Radio, Playlist, and Album
        val likedIntent = style.applyTileExtras(
            android.content.Intent(),
            com.example.widget.WidgetQuickTile(com.example.widget.WidgetQuickTileKind.LIKED_SONGS, "Liked Songs"),
        )
        assertEquals(com.example.widget.WidgetLaunchCommand.PlayLikedSongs, style.parseLaunchCommand(likedIntent))

        val radioIntent = style.applyTileExtras(
            android.content.Intent(),
            com.example.widget.WidgetQuickTile(com.example.widget.WidgetQuickTileKind.SONG_RADIO, "Song Radio"),
        )
        assertEquals(com.example.widget.WidgetLaunchCommand.PlaySongRadio, style.parseLaunchCommand(radioIntent))

        val plIntent = style.applyTileExtras(android.content.Intent(), tiles[0])
        assertEquals(
            com.example.widget.WidgetLaunchCommand.PlayPlaylist(42L, "Late Night Synth"),
            style.parseLaunchCommand(plIntent),
        )

        val albumIntent = style.applyTileExtras(android.content.Intent(), tiles[1])
        assertEquals(
            com.example.widget.WidgetLaunchCommand.PlayAlbum("After Hours", "The Weeknd", "https://img.example/after_hours.jpg"),
            style.parseLaunchCommand(albumIntent),
        )
    }

    @Test
    fun widgetTransportBroadcastRoutesToYouTubeIFrameWhenActive() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val t1 = sampleTrack("J7p4bzqLvCw", "Blinding Lights")
        val t2 = sampleTrack("fHI8X4OXluQ", "Save Your Tears")
        YouTubeIFrameFallbackBridge.playQueue(listOf(t1, t2), startIndex = 0)
        YouTubeIFrameFallbackBridge.onJsStateChanged(1) // PLAYING
        assertEquals(0, YouTubeIFrameFallbackBridge.state.value.currentIndex)
        assertTrue(YouTubeIFrameFallbackBridge.state.value.isPlaying)

        val provider = com.example.widget.CubicMusicWidgetProvider()
        provider.onReceive(
            context,
            android.content.Intent(com.example.widget.CubicMusicWidgetProvider.ACTION_SKIP_NEXT),
        )
        assertEquals("Widget Next broadcast must advance YouTubeIFrameFallbackBridge", 1, YouTubeIFrameFallbackBridge.state.value.currentIndex)

        YouTubeIFrameFallbackBridge.seekTo(1_000L)
        provider.onReceive(
            context,
            android.content.Intent(com.example.widget.CubicMusicWidgetProvider.ACTION_SKIP_PREV),
        )
        assertEquals("Widget Prev broadcast must skip back on YouTubeIFrameFallbackBridge", 0, YouTubeIFrameFallbackBridge.state.value.currentIndex)

        YouTubeIFrameFallbackBridge.onJsStateChanged(1) // PLAYING
        provider.onReceive(
            context,
            android.content.Intent(com.example.widget.CubicMusicWidgetProvider.ACTION_TOGGLE_PLAY_PAUSE),
        )
        assertFalse("Widget Play/Pause broadcast must pause active YouTubeIFrameFallbackBridge", YouTubeIFrameFallbackBridge.state.value.isPlaying)
    }

    @Test
    fun playlistDetailsUpdatePersistsNameDescriptionAndResetsCover() = runBlocking {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.db.CubicMusicDatabase::class.java,
        ).allowMainThreadQueries().build()
        try {
            val dao = db.playlistDao()
            val id = dao.insertPlaylist(
                com.example.data.db.entities.PlaylistEntity(
                    name = "Initial Mix",
                    description = null,
                    artworkPath = null,
                ),
            )
            dao.updatePlaylistDetails(
                playlistId = id,
                name = "Late Night Synthwave",
                description = "Neon highway drives and lo-fi beats",
                artworkPath = "/data/user/0/custom_cover_1.jpg",
                updatedAtMs = 123_456L,
            )
            val saved = dao.getPlaylistById(id)
            assertNotNull(saved)
            assertEquals("Late Night Synthwave", saved!!.name)
            assertEquals("Neon highway drives and lo-fi beats", saved.description)
            assertEquals("/data/user/0/custom_cover_1.jpg", saved.artworkPath)

            // Reset custom cover back to null (auto-collage) while preserving name & description
            dao.updatePlaylistDetails(
                playlistId = id,
                name = "Late Night Synthwave",
                description = "Updated bio",
                artworkPath = null,
                updatedAtMs = 200_000L,
            )
            val afterReset = dao.getPlaylistById(id)!!
            assertNull("Reset cover should clear artworkPath to null for auto-collage", afterReset.artworkPath)
            assertEquals("Updated bio", afterReset.description)
        } finally {
            db.close()
        }
    }

    @Test
    fun playlistFoldersPersistenceCreateRenameMoveAndDeleteWork() = runBlocking {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val repo = com.example.data.TrackPreferencesRepository(context)

        val workout = repo.createPlaylistFolder("Workout")
        val chill = repo.createPlaylistFolder("Chill Vibes")
        assertNotNull(workout)
        assertNotNull(chill)

        repo.movePlaylistToFolder(playlistId = 101L, folderId = workout!!.id)
        repo.movePlaylistToFolder(playlistId = 102L, folderId = workout.id)
        repo.movePlaylistToFolder(playlistId = 103L, folderId = chill!!.id)

        val state1 = repo.playlistFoldersFlow.first()
        assertEquals(workout.id, state1.folderForPlaylist(101L)?.id)
        assertEquals(setOf(101L, 102L), state1.playlistIdsInFolder(workout.id))
        assertEquals(setOf(103L), state1.playlistIdsInFolder(chill.id))

        repo.renamePlaylistFolder(workout.id, "Gym & Run")
        val state2 = repo.playlistFoldersFlow.first()
        assertEquals("Gym & Run", state2.folders.first { it.id == workout.id }.name)

        // Move playlist 102 out to root (null folder)
        repo.movePlaylistToFolder(playlistId = 102L, folderId = null)
        val state3 = repo.playlistFoldersFlow.first()
        assertNull(state3.folderForPlaylist(102L))
        assertEquals(setOf(101L), state3.playlistIdsInFolder(workout.id))

        // Deleting folder keeps playlists unassigned at root
        repo.deletePlaylistFolder(workout.id)
        val state4 = repo.playlistFoldersFlow.first()
        assertNull(state4.folderForPlaylist(101L))
        assertTrue(state4.folders.none { it.id == workout.id })
        assertTrue(state4.folders.any { it.id == chill.id })
    }

    @Test
    fun soundCapsuleCalculatorComputesMonthlyTrendTop5AndPeakTimeOfDay() {
        val cal = java.util.Calendar.getInstance()
        fun ts(year: Int, monthZeroBased: Int, day: Int, hour: Int): Long {
            cal.clear()
            cal.set(year, monthZeroBased, day, hour, 15, 0)
            return cal.timeInMillis
        }

        // March 2026 (monthZeroBased = 2, 31 days) + February 2026 (monthZeroBased = 1)
        val marchKey = com.example.data.SoundCapsuleMonthKey(2026, 2)
        val febKey = com.example.data.SoundCapsuleMonthKey(2026, 1)

        val events = listOf(
            // March Day 5 @ 23:15 (Late Night) — Artist A x2 (10 min total)
            com.example.data.db.entities.ListeningEventEntity(
                eventId = 1,
                mediaId = "s1",
                title = "Midnight City",
                artistName = "M83",
                playedAtMs = ts(2026, 2, 5, 23),
                dayKey = "2026-03-05",
                listenedDurationMs = 300_000L,
            ),
            com.example.data.db.entities.ListeningEventEntity(
                eventId = 2,
                mediaId = "s1",
                title = "Midnight City",
                artistName = "M83",
                playedAtMs = ts(2026, 2, 5, 23),
                dayKey = "2026-03-05",
                listenedDurationMs = 300_000L,
            ),
            // March Day 12 @ 19:15 (Evening) — Artist B (3 min)
            com.example.data.db.entities.ListeningEventEntity(
                eventId = 3,
                mediaId = "s2",
                title = "Starboy",
                artistName = "The Weeknd",
                playedAtMs = ts(2026, 2, 12, 19),
                dayKey = "2026-03-12",
                listenedDurationMs = 180_000L,
            ),
            // March Day 12 @ 09:15 (Morning) — Excluded track (should be ignored)
            com.example.data.db.entities.ListeningEventEntity(
                eventId = 4,
                mediaId = "s_excl",
                title = "Rain Loop",
                artistName = "White Noise",
                playedAtMs = ts(2026, 2, 12, 9),
                dayKey = "2026-03-12",
                listenedDurationMs = 900_000L,
            ),
            // Feb Day 20 @ 14:15 (Afternoon) — Artist C (4 min)
            com.example.data.db.entities.ListeningEventEntity(
                eventId = 5,
                mediaId = "s3",
                title = "Instant Crush",
                artistName = "Daft Punk",
                playedAtMs = ts(2026, 1, 20, 14),
                dayKey = "2026-02-20",
                listenedDurationMs = 240_000L,
            ),
        )

        val months = com.example.data.SoundCapsuleCalculator.availableMonths(events)
        assertTrue(months.contains(marchKey))
        assertTrue(months.contains(febKey))

        val march = com.example.data.SoundCapsuleCalculator.computeForMonth(
            month = marchKey,
            events = events,
            allSongs = emptyList(),
            excludedMediaIds = setOf("s_excl"),
        )
        assertEquals(3, march.totalPlays)
        assertEquals(780_000L, march.totalListeningMs)
        assertEquals(2, march.activeDaysCount)
        assertEquals(31, march.dailyTrend.size)
        assertEquals(5, march.peakDayOfMonth)
        assertEquals(600_000L, march.peakDayListeningMs)
        assertEquals(com.example.data.ListeningTimeOfDayBucket.LATE_NIGHT, march.peakBucket)
        assertEquals(23, march.peakHour24)
        assertEquals("M83", march.topArtists.first().artistName)
        assertEquals("s1", march.topTracks.first().mediaId)
        assertTrue("Excluded track must not appear in Top 5", march.topTracks.none { it.mediaId == "s_excl" })
    }

    @Test
    fun playbackSpeedPresetsSupportUpTo3xAnd15sSeekClampsSafely() {
        val presets = com.example.playback.DspSettings.SPEED_PRESETS
        assertTrue("Presets must start at 0.5x", presets.first() == 0.5f)
        assertTrue("Presets must reach 3.0x", presets.last() == 3.0f)
        assertTrue("Presets must include 1.0x, 1.5x, 2.0x, 2.5x", listOf(1.0f, 1.5f, 2.0f, 2.5f).all { it in presets })

        val track = sampleTrack("speed_15s_id", "Podcast & Fast Track")
        YouTubeIFrameFallbackBridge.playQueue(listOf(track), startIndex = 0)
        YouTubeIFrameFallbackBridge.onJsProgress(currentSec = 20.0, durationSec = 40.0)

        // Speed clamping 0.5x..3.0x
        YouTubeIFrameFallbackBridge.setPlaybackRate(3.0f)
        assertEquals(3.0f, YouTubeIFrameFallbackBridge.state.value.playbackRate, 0.001f)
        YouTubeIFrameFallbackBridge.setPlaybackRate(4.5f)
        assertEquals(3.0f, YouTubeIFrameFallbackBridge.state.value.playbackRate, 0.001f)
        YouTubeIFrameFallbackBridge.setPlaybackRate(0.1f)
        assertEquals(0.5f, YouTubeIFrameFallbackBridge.state.value.playbackRate, 0.001f)

        // +15s seek from 20s -> 35s
        YouTubeIFrameFallbackBridge.seekBy(15_000L)
        assertEquals(35_000L, YouTubeIFrameFallbackBridge.state.value.positionMs)

        // Another +15s clamps cleanly to track duration (40s)
        YouTubeIFrameFallbackBridge.seekBy(15_000L)
        assertEquals(40_000L, YouTubeIFrameFallbackBridge.state.value.positionMs)

        // -15s -> 25s, then -50s clamps cleanly to 0ms
        YouTubeIFrameFallbackBridge.seekBy(-15_000L)
        assertEquals(25_000L, YouTubeIFrameFallbackBridge.state.value.positionMs)
        YouTubeIFrameFallbackBridge.seekBy(-50_000L)
        assertEquals(0L, YouTubeIFrameFallbackBridge.state.value.positionMs)
    }
}




