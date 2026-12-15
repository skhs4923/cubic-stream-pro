package com.cubicmusic.innertube

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end live verification of Cubic Music's search engine, browsing (Home, Moods,
 * Artist, Album, Playlist, Radio), and original-audio stream resolution across multiple real songs.
 */
class OriginalCatalogAndPlaybackTest {

    private val client = InnertubeHttpClient()

    @Test
    fun searchReturnsOriginalMainstreamSongsNotRemixes() = runBlocking {
        val queries = listOf(
            "The Weeknd Blinding Lights" to "The Weeknd",
            "Taylor Swift Cruel Summer" to "Taylor Swift",
            "Arijit Singh Kesariya" to "Kesariya",
            "Daft Punk Instant Crush" to "Daft Punk",
        )

        for ((query, expectedKeyword) in queries) {
            val result = client.search(query, SearchFilter.SONGS)
            assertFalse("Search for '$query' should use YouTube Music primary, not fallback", result.resolvedViaFallback)
            assertTrue("Search for '$query' returned no tracks", result.tracks.isNotEmpty())

            val top = result.tracks.first()
            val combined = "${top.title} ${top.artists.joinToString(" ")}".lowercase()
            assertTrue(
                "Top result for '$query' should match original '$expectedKeyword', got: ${top.title} - ${top.artists}",
                combined.contains(expectedKeyword.lowercase()),
            )
            assertFalse(
                "Top result for '$query' must NOT be an Audius remix: ${top.mediaId} / ${top.title}",
                AudiusApiClient.isAudiusTrackId(top.mediaId) || top.title.contains("Zaza Remix", ignoreCase = true),
            )
            assertTrue("Top track duration should be parsed > 0ms for '${top.title}'", top.durationMs > 30_000L)
            assertNotNull("Top track artwork should be present for '${top.title}'", top.thumbnailUrl)

            // Verify stream resolution returns playable original audio (direct or official YT IFrame)
            val stream = client.resolveAudioStream(
                videoId = top.mediaId,
                fallbackQuery = "${top.title} ${top.artists.joinToString(" ")}",
            )
            assertFalse(
                "Original song '${top.title}' (${top.mediaId}) must be playable, got: $stream",
                stream is StreamResolutionResult.Unavailable,
            )
            if (stream is StreamResolutionResult.Success) {
                assertFalse(
                    "Official YouTube song must NOT resolve to an Audius remix",
                    stream.primary.clientType == InnertubeClientType.AUDIUS_API,
                )
            }
        }
    }

    @Test
    fun searchSupportsAllFiltersArtistsAlbumsAndPlaylistsAndBrowsingWorks() = runBlocking {
        // 1. Live suggestions
        val suggestions = client.getSearchSuggestions("blinding li")
        assertTrue("Expected live search suggestions", suggestions.isNotEmpty())

        // 2. Search Artists & browse Artist page
        val artistSearch = client.search("The Weeknd", SearchFilter.ARTISTS)
        assertTrue("Expected artists for 'The Weeknd'", artistSearch.artists.isNotEmpty())
        val firstArtist = artistSearch.artists.first()
        val artistPage = client.browseArtist(firstArtist.browseId)
        assertNotNull("Artist page should load for ${firstArtist.name} (${firstArtist.browseId})", artistPage)
        assertTrue(
            "Artist page '${artistPage!!.name}' should have playable top songs",
            artistPage.topSongs.isNotEmpty(),
        )

        // 3. Search Albums & browse Album page
        val albumSearch = client.search("After Hours The Weeknd", SearchFilter.ALBUMS)
        assertTrue("Expected albums for 'After Hours The Weeknd'", albumSearch.albums.isNotEmpty())
        val firstAlbum = albumSearch.albums.first()
        val albumPage = client.browseAlbum(firstAlbum.browseId)
        assertNotNull("Album page should load for ${firstAlbum.title} (${firstAlbum.browseId})", albumPage)
        assertTrue(
            "Album '${albumPage!!.title}' should have tracks",
            albumPage.tracks.isNotEmpty(),
        )

        // 4. Search Playlists & browse Playlist page
        val playlistSearch = client.search("Top Global Hits", SearchFilter.PLAYLISTS)
        assertTrue("Expected playlists for 'Top Global Hits'", playlistSearch.playlists.isNotEmpty())
        val firstPlaylist = playlistSearch.playlists.first()
        val playlistPage = client.browsePlaylist(firstPlaylist.browseId)
        assertNotNull("Playlist page should load for ${firstPlaylist.title} (${firstPlaylist.browseId})", playlistPage)
        assertTrue(
            "Playlist '${playlistPage!!.title}' should have tracks",
            playlistPage.tracks.isNotEmpty(),
        )

        // 5. Search ALL returns mixed entities
        val allSearch = client.search("Coldplay", SearchFilter.ALL)
        assertTrue("Search ALL for 'Coldplay' should return tracks", allSearch.tracks.isNotEmpty())
        assertTrue(
            "Search ALL for 'Coldplay' should return artists/albums/playlists",
            allSearch.artists.isNotEmpty() || allSearch.albums.isNotEmpty() || allSearch.playlists.isNotEmpty(),
        )
    }

    @Test
    fun browseHomeMoodsRadioAndEmbedAlternateRecoveryWork() = runBlocking {
        // 1. Browse Home
        val home = client.browseHome()
        assertTrue("Home Quick Picks should not be empty", home.quickPicks.isNotEmpty())
        assertTrue("Home Moods & Genres should not be empty", home.moods.isNotEmpty())

        // 2. Browse a Mood category
        val firstMood = home.moods.first()
        val moodTracks = client.browseMoodCategory(firstMood.browseId, firstMood.params)
        assertTrue("Mood '${firstMood.title}' should return playable tracks", moodTracks.isNotEmpty())

        // 3. Song Radio / Related tracks for a mainstream song
        val seedTrack = home.quickPicks.first()
        val related = client.getRelatedTracks(seedTrack.mediaId)
        assertTrue("Related radio tracks for '${seedTrack.title}' should not be empty", related.isNotEmpty())
        assertTrue("Related tracks should not duplicate seed mediaId", related.none { it.mediaId == seedTrack.mediaId })

        // 4. Embed alternate recovery finds a different embeddable official videoId
        val alternate = client.findEmbeddableAlternateVideoId(
            title = "Blinding Lights",
            artist = "The Weeknd",
            excludeIds = setOf("J7p4bzqLvCw"),
        )
        assertNotNull("Expected an embeddable alternate videoId for Blinding Lights", alternate)
        assertTrue("Alternate videoId should differ from excluded ID", alternate != "J7p4bzqLvCw")
    }

    @Test
    fun audiusTracksFilterGatedItemsAndStreamValidAudio() = runBlocking {
        val trending = client.audiusClient.getTrendingTracks(limit = 5)
        assertTrue("Audius trending should return streamable non-gated tracks", trending.isNotEmpty())
        val first = trending.first()
        assertTrue(first.mediaId.startsWith(AudiusApiClient.TRACK_PREFIX))
        val stream = client.resolveAudioStream(first.mediaId, directStreamUrl = first.directStreamUrl)
        assertTrue("Audius native track should resolve cleanly: $stream", stream is StreamResolutionResult.Success)
    }

    @Test
    fun browseAndPlayDiverseSongsAcrossGenresArtistAlbumPlaylistAndMoods() = runBlocking {
        // 1. Search & play 5 diverse songs across Pop, Hip-Hop, Rock, Bollywood, Electronic
        val diverseQueries = listOf(
            "Dua Lipa Levitating" to "Levitating",
            "Kendrick Lamar HUMBLE" to "HUMBLE",
            "Linkin Park Numb" to "Numb",
            "A.R. Rahman Kun Faya Kun" to "Kun Faya",
            "Avicii Wake Me Up" to "Wake Me Up",
        )
        for ((query, expectedTitle) in diverseQueries) {
            val res = client.search(query, SearchFilter.SONGS)
            assertTrue("Expected songs for '$query'", res.tracks.isNotEmpty())
            val song = res.tracks.first()
            assertTrue(
                "Expected original song matching '$expectedTitle' for '$query', got '${song.title}' by ${song.artists}",
                "${song.title} ${song.artists.joinToString(" ")}".contains(expectedTitle, ignoreCase = true),
            )
            val stream = client.resolveAudioStream(song.mediaId, fallbackQuery = "$query")
            assertFalse(
                "Original song '${song.title}' (${song.mediaId}) must be playable, got $stream",
                stream is StreamResolutionResult.Unavailable,
            )
            if (stream is StreamResolutionResult.Success) {
                assertFalse(
                    "Must never substitute Audius remix for '${song.title}'",
                    stream.primary.clientType == InnertubeClientType.AUDIUS_API,
                )
            }
        }

        // 2. Browse an Artist page and play a top song from it
        val artistSearch = client.search("Coldplay", SearchFilter.ARTISTS)
        assertTrue("Expected Coldplay in artist search", artistSearch.artists.isNotEmpty())
        val artistPage = client.browseArtist(artistSearch.artists.first().browseId)
        assertNotNull("Expected Coldplay artist page", artistPage)
        assertTrue("Expected top songs on artist page", artistPage!!.topSongs.isNotEmpty())
        val artistTrack = artistPage.topSongs.first()
        val artistStream = client.resolveAudioStream(artistTrack.mediaId, fallbackQuery = "${artistTrack.title} ${artistTrack.artists.joinToString(" ")}")
        assertFalse("Artist top song '${artistTrack.title}' must be playable", artistStream is StreamResolutionResult.Unavailable)

        // 3. Browse an Album page and play an album track from it
        val albumSearch = client.search("Random Access Memories Daft Punk", SearchFilter.ALBUMS)
        assertTrue("Expected album search results", albumSearch.albums.isNotEmpty())
        val albumPage = client.browseAlbum(albumSearch.albums.first().browseId)
        assertNotNull("Expected album page", albumPage)
        assertTrue("Expected album tracks", albumPage!!.tracks.isNotEmpty())
        val albumTrack = albumPage.tracks.first()
        val albumStream = client.resolveAudioStream(albumTrack.mediaId, fallbackQuery = "${albumTrack.title} ${albumTrack.artists.joinToString(" ")}")
        assertFalse("Album track '${albumTrack.title}' must be playable", albumStream is StreamResolutionResult.Unavailable)

        // 4. Browse a Playlist page and play a track from it
        val playlistSearch = client.search("Today's Biggest Hits", SearchFilter.PLAYLISTS)
        assertTrue("Expected playlist search results", playlistSearch.playlists.isNotEmpty())
        val playlistPage = client.browsePlaylist(playlistSearch.playlists.first().browseId)
        assertNotNull("Expected playlist page", playlistPage)
        assertTrue("Expected playlist tracks", playlistPage!!.tracks.isNotEmpty())
        val playlistTrack = playlistPage.tracks.first()
        val playlistStream = client.resolveAudioStream(playlistTrack.mediaId, fallbackQuery = "${playlistTrack.title} ${playlistTrack.artists.joinToString(" ")}")
        assertFalse("Playlist track '${playlistTrack.title}' must be playable", playlistStream is StreamResolutionResult.Unavailable)

        // 5. Browse 2 Mood categories and play tracks from both
        val home = client.browseHome()
        assertTrue("Expected at least 2 moods", home.moods.size >= 2)
        for (mood in home.moods.take(2)) {
            val moodTracks = client.browseMoodCategory(mood.browseId, mood.params)
            assertTrue("Mood '${mood.title}' should yield tracks", moodTracks.isNotEmpty())
            val moodTrack = moodTracks.first()
            val moodStream = client.resolveAudioStream(moodTrack.mediaId, fallbackQuery = "${moodTrack.title} ${moodTrack.artists.joinToString(" ")}")
            assertFalse("Mood track '${moodTrack.title}' must be playable", moodStream is StreamResolutionResult.Unavailable)
        }

        // 6. Start Song Radio from an album track and verify first radio track is playable
        val radioTracks = client.getRelatedTracks(albumTrack.mediaId)
        assertTrue("Expected radio tracks for '${albumTrack.title}'", radioTracks.isNotEmpty())
        val radioFirst = radioTracks.first()
        val radioStream = client.resolveAudioStream(radioFirst.mediaId, fallbackQuery = "${radioFirst.title} ${radioFirst.artists.joinToString(" ")}")
        assertFalse("Radio track '${radioFirst.title}' must be playable", radioStream is StreamResolutionResult.Unavailable)
    }

    @Test
    fun directClientFallbackOrderAndRequestSpecsMatchSpecification() {
        assertEquals(
            listOf(
                InnertubeClientType.ANDROID_VR,
                InnertubeClientType.TVHTML5_SIMPLY_EMBEDDED_PLAYER,
                InnertubeClientType.NEWPIPE_EXTRACTOR,
                InnertubeClientType.IOS,
            ),
            InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER,
        )

        val vrSpec = client.buildPlayerRequestSpec("J7p4bzqLvCw", InnertubeClientType.ANDROID_VR, "test_visitor")
        val vrClient = vrSpec.payload.getJSONObject("context").getJSONObject("client")
        assertEquals("ANDROID_VR", vrClient.getString("clientName"))
        assertEquals("1.60.19", vrClient.getString("clientVersion"))
        assertEquals("Android", vrClient.getString("osName"))
        assertEquals("Oculus", vrClient.getString("deviceMake"))
        assertEquals("Quest 3", vrClient.getString("deviceModel"))
        assertEquals(InnertubeHttpClient.ANDROID_VR_USER_AGENT, vrSpec.userAgent)

        val tvSpec = client.buildPlayerRequestSpec("J7p4bzqLvCw", InnertubeClientType.TVHTML5_SIMPLY_EMBEDDED_PLAYER, "test_visitor")
        val tvCtx = tvSpec.payload.getJSONObject("context")
        assertEquals("TVHTML5_SIMPLY_EMBEDDED_PLAYER", tvCtx.getJSONObject("client").getString("clientName"))
        assertEquals("https://www.youtube.com/", tvCtx.getJSONObject("thirdParty").getString("embedUrl"))
        assertEquals(InnertubeHttpClient.TVHTML5_USER_AGENT, tvSpec.userAgent)

        val iosSpec = client.buildPlayerRequestSpec("J7p4bzqLvCw", InnertubeClientType.IOS, "test_visitor")
        assertEquals("IOS", iosSpec.payload.getJSONObject("context").getJSONObject("client").getString("clientName"))
        assertEquals(InnertubeHttpClient.IOS_USER_AGENT, iosSpec.userAgent)

        // Verify preferred working client is always tried FIRST and 403-failed IOS is skipped automatically
        val testClient = InnertubeHttpClient()
        testClient.setPreferredDirectClient(InnertubeClientType.NEWPIPE_EXTRACTOR)
        assertEquals(InnertubeClientType.NEWPIPE_EXTRACTOR, testClient.getPreferredDirectClient())

        testClient.markClientFailedWith403(InnertubeClientType.IOS)
        val ordered = testClient.buildDirectClientOrder(
            preferredClient = testClient.getPreferredDirectClient(),
            excludeClients = emptySet(),
        )
        assertEquals(InnertubeClientType.NEWPIPE_EXTRACTOR, ordered.first())
        assertFalse("IOS should be automatically skipped after HTTP 403", InnertubeClientType.IOS in ordered)

        // Verify stale failed stream URLs are blacklisted
        val staleUrl = "https://rr1---sn.googlevideo.com/videoplayback?id=stale403"
        assertFalse(testClient.isStreamUrlFailed(staleUrl))
        testClient.markStreamUrlFailed(staleUrl)
        assertTrue(testClient.isStreamUrlFailed(staleUrl))
    }

    @Test
    fun dataSaverOrdersLowerBitrateAudioCandidatesFirst() {
        val expiresAt = System.currentTimeMillis() + 3_600_000L
        val highBitrate = StreamSourceCandidate(
            mediaId = "vid1",
            streamUrl = "https://example.com/256k.webm",
            mimeType = "audio/webm",
            bitrateBps = 256_000,
            clientType = InnertubeClientType.ANDROID_VR,
            expiresAtEpochMs = expiresAt,
        )
        val mediumBitrate = StreamSourceCandidate(
            mediaId = "vid1",
            streamUrl = "https://example.com/128k.m4a",
            mimeType = "audio/mp4",
            bitrateBps = 128_000,
            clientType = InnertubeClientType.ANDROID_VR,
            expiresAtEpochMs = expiresAt,
        )
        val saverBitrate = StreamSourceCandidate(
            mediaId = "vid1",
            streamUrl = "https://example.com/64k.webm",
            mimeType = "audio/webm",
            bitrateBps = 64_000,
            clientType = InnertubeClientType.ANDROID_VR,
            expiresAtEpochMs = expiresAt,
        )

        val standardOrder = InnertubeHttpClient.orderAudioCandidates(
            candidates = listOf(saverBitrate, highBitrate, mediumBitrate),
            preferLowBitrate = false,
        )
        assertEquals(256_000, standardOrder.first().bitrateBps)

        val saverOrder = InnertubeHttpClient.orderAudioCandidates(
            candidates = listOf(highBitrate, mediumBitrate, saverBitrate),
            preferLowBitrate = true,
        )
        assertEquals(64_000, saverOrder.first().bitrateBps)
    }
}

