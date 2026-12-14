package com.example

import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.playback.RepeatModeState
import com.example.playback.YouTubeIFrameFallbackBridge
import com.example.playback.YouTubePlaybackMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
@Config(sdk = [34])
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
    fun error152AutomaticallyEscalatesToDirectWatchModeAndRemembersForNextTrack() {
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

        // Subsequent track in queue starts immediately in Direct Watch Mode (zero Error 152 delay!)
        assertTrue(YouTubeIFrameFallbackBridge.skipToNext())
        val nextState = YouTubeIFrameFallbackBridge.state.value
        assertEquals("EW8oNyuGg3g", nextState.videoId)
        assertEquals(YouTubePlaybackMode.DIRECT_WATCH, nextState.playbackMode)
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
        assertFalse("Must NOT spoof youtube.com as embedder origin (triggers Error 152)", html.contains("origin: 'https://www.youtube.com'"))
        assertFalse(html.contains("height: '1'"))

        val watchJs = YouTubeIFrameFallbackBridge.buildDirectWatchControllerJs("TMY1g8pAktk", 1.25f)
        assertTrue(watchJs.contains("__cubicUserPaused"))
        assertTrue(watchJs.contains("CubicBridge.onStateChange(1)"))
        assertTrue(watchJs.contains("CubicBridge.onStateChange(0)"))
        assertTrue(watchJs.contains("CubicBridge.onProgress"))
        assertTrue(watchJs.contains("window.cubicPlay"))
        assertTrue(watchJs.contains("window.cubicPause"))
        assertTrue(watchJs.contains("window.cubicSeekTo"))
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
}
