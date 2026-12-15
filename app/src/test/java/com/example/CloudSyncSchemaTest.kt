package com.example

import com.example.data.AudioTrack
import com.example.data.PlaylistFolder
import com.example.data.TrackSource
import com.example.data.cloud.CloudFirebaseBootstrap
import com.example.data.cloud.CloudSyncSchema
import com.example.data.db.entities.PlaylistEntity
import com.example.playback.DspSettings
import com.example.playback.EqualizerPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncSchemaTest {

    private val sampleTrack = AudioTrack(
        mediaId = "dQw4w9WgXcQ",
        uri = "ytiframe://dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artist = "Rick Astley",
        album = "Whenever You Need Somebody",
        durationMs = 213_000L,
        artworkUri = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
        folderName = "Pop",
        source = TrackSource.SEARCH,
    )

    @Test
    fun firebaseBootstrapTargetsExactWebProjectAndNamedDatabase() {
        assertEquals("tranquil-site-6k4jk", CloudFirebaseBootstrap.PROJECT_ID)
        assertEquals("1:180554954946:android:306b71880d964942cf235b", CloudFirebaseBootstrap.APPLICATION_ID)
        assertEquals("180554954946", CloudFirebaseBootstrap.GCM_SENDER_ID)
        assertEquals("tranquil-site-6k4jk.firebasestorage.app", CloudFirebaseBootstrap.STORAGE_BUCKET)
        assertEquals(
            "ai-studio-b8a27c2d-a579-46aa-bc75-ce34b88703a9",
            CloudFirebaseBootstrap.FIRESTORE_DATABASE_ID,
        )
        assertEquals(
            "180554954946-q3k2c26692t1u9d7hn5fm189cbjhb4be.apps.googleusercontent.com",
            CloudFirebaseBootstrap.WEB_SERVER_CLIENT_ID,
        )
    }

    @Test
    fun sanitizeDocIdEnforcesWebFirestoreRegexAndLengthBounds() {
        val inputs = listOf(
            "dQw4w9WgXcQ",
            "content://media/external/audio/media/42",
            "ytm:abc-123_XYZ",
            "",
            "   ",
            "日本語の曲タイトル/テスト?a=1&b=2",
            "x".repeat(250),
        )
        inputs.forEach { raw ->
            val sanitized = CloudSyncSchema.sanitizeDocId(raw)
            assertTrue("Expected valid docId for '$raw', got '$sanitized'", CloudSyncSchema.isValidDocId(sanitized))
            assertTrue("Length must be in 1..128, got ${sanitized.length}", sanitized.length in 1..128)
        }

        // Distinct special-character URIs stay distinct after sanitization
        val a = CloudSyncSchema.sanitizeDocId("content://media/external/audio/1")
        val b = CloudSyncSchema.sanitizeDocId("content://media/external/audio/2")
        assertNotEquals(a, b)
    }

    @Test
    fun userProfilePayloadMatchesWebSchemaAndPreservesCreatedAtOnUpdate() {
        val dsp = DspSettings(
            crossfadeSeconds = 4.5f,
            playbackSpeed = 1.25f,
            equalizerEnabled = true,
            equalizerPreset = EqualizerPreset.BASS_BOOST,
            eqBandLevelsDb = EqualizerPreset.BASS_BOOST.bandLevelsDb,
        )
        val createPayload = CloudSyncSchema.buildUserProfilePayload(
            uid = "user_123",
            displayName = "Alex",
            email = "alex@example.com",
            photoURL = "https://example.com/a.jpg",
            followedArtists = listOf("UC123", "UC456"),
            hiddenTrackIds = listOf("trk1"),
            tasteExcludedTrackIds = listOf("trk2"),
            tasteExcludedPlaylistIds = listOf("pl1"),
            dspSettings = dsp,
            autoplay = true,
            smartShuffle = true,
            romanizeLyrics = true,
            includeCreatedAt = true,
        )
        assertTrue(createPayload.containsKey("createdAt"))
        assertTrue(createPayload.containsKey("updatedAt"))
        assertEquals("user_123", createPayload["uid"])
        assertEquals(listOf("UC123", "UC456"), createPayload["followedArtists"])
        assertEquals(listOf("trk1"), createPayload["hiddenTrackIds"])
        assertEquals(listOf("trk2"), createPayload["tasteExcludedTrackIds"])
        assertEquals(listOf("pl1"), createPayload["tasteExcludedPlaylistIds"])

        @Suppress("UNCHECKED_CAST")
        val settings = createPayload["settings"] as Map<String, Any>
        assertEquals(1.25, settings["playbackSpeed"] as Double, 0.001)
        assertEquals(4.5, settings["crossfadeSec"] as Double, 0.001)
        assertEquals(true, settings["autoplay"])
        assertEquals(true, settings["smartShuffle"])
        assertEquals(true, settings["romanizeLyrics"])
        assertEquals("bass_boost", settings["eqPreset"])
        assertEquals(5, (settings["equalizerGains"] as List<*>).size)
        assertEquals(false, settings["preferAudiusEngine"])
        assertEquals(1.0, settings["volume"] as Double, 0.001)

        val updatePayload = CloudSyncSchema.buildUserProfilePayload(
            uid = "user_123",
            displayName = "Alex",
            email = "alex@example.com",
            photoURL = "",
            followedArtists = emptyList(),
            hiddenTrackIds = emptyList(),
            tasteExcludedTrackIds = emptyList(),
            tasteExcludedPlaylistIds = emptyList(),
            dspSettings = dsp,
            autoplay = false,
            smartShuffle = false,
            romanizeLyrics = false,
            includeCreatedAt = false,
        )
        assertFalse("Update payload must omit createdAt", updatePayload.containsKey("createdAt"))
        assertTrue(updatePayload.containsKey("updatedAt"))
    }

    @Test
    fun playlistFolderLikedHistoryAndSearchPayloadsMatchWebCollections() {
        val playlistPayload = CloudSyncSchema.buildPlaylistPayload(
            cloudPlaylistId = "pl_night_drive",
            uid = "user_123",
            name = "Night Drive",
            description = "Synthwave & chill",
            coverUrl = "https://example.com/cover.jpg",
            folderId = "fld_chill",
            excludeFromTaste = false,
            tracks = listOf(sampleTrack),
            hiddenTrackIds = setOf("dQw4w9WgXcQ"),
            includeCreatedAt = true,
        )
        assertEquals("pl_night_drive", playlistPayload["id"])
        assertEquals("user_123", playlistPayload["ownerId"])
        assertEquals("Night Drive", playlistPayload["name"])
        assertEquals("fld_chill", playlistPayload["folderId"])
        assertTrue(playlistPayload.containsKey("coverGradient"))
        assertTrue(playlistPayload.containsKey("createdAt"))
        assertTrue(playlistPayload.containsKey("updatedAt"))
        assertEquals(1, (playlistPayload["tracks"] as List<*>).size)

        val folderPayload = CloudSyncSchema.buildFolderPayload(
            folder = PlaylistFolder(id = "fld_chill", name = "Chill Vibes"),
            uid = "user_123",
            includeCreatedAt = true,
        )
        assertEquals("fld_chill", folderPayload["id"])
        assertEquals("user_123", folderPayload["ownerId"])
        assertEquals("Chill Vibes", folderPayload["name"])
        assertTrue(folderPayload.containsKey("createdAt"))

        val (likedId, likedPayload) = CloudSyncSchema.buildLikedSongPayload(sampleTrack, "user_123")
        assertTrue(CloudSyncSchema.isValidDocId(likedId))
        assertEquals(likedId, likedPayload["trackId"])
        assertEquals("user_123", likedPayload["ownerId"])
        assertEquals("dQw4w9WgXcQ", likedPayload["youtubeId"])
        assertEquals(213L, likedPayload["durationSec"])
        assertTrue(likedPayload.containsKey("likedAt"))

        val playedAtMs = 1_735_689_600_000L // 2025-01-01 UTC
        val (histId, histPayload) = CloudSyncSchema.buildHistoryPayload(
            track = sampleTrack,
            uid = "user_123",
            listenedDurationMs = 95_000L,
            playedAtMs = playedAtMs,
        )
        assertTrue(CloudSyncSchema.isValidDocId(histId))
        assertEquals(histId, histPayload["entryId"])
        assertEquals("user_123", histPayload["ownerId"])
        assertEquals(95L, histPayload["listenedSec"])
        assertTrue(Regex("^\\d{4}-\\d{2}$").matches(histPayload["monthKey"] as String))
        assertTrue(histPayload.containsKey("playedAt"))

        val (searchId, searchPayload) = CloudSyncSchema.buildSearchHistoryPayload(
            query = "Daft Punk",
            category = "songs",
            uid = "user_123",
        )
        assertTrue(CloudSyncSchema.isValidDocId(searchId))
        assertEquals(searchId, searchPayload["searchId"])
        assertEquals("user_123", searchPayload["ownerId"])
        assertEquals("Daft Punk", searchPayload["query"])
        assertEquals("songs", searchPayload["category"])
        assertTrue(searchPayload.containsKey("searchedAt"))
    }

    @Test
    fun compactTrackAndSettingsRoundTripSuccessfully() {
        val compact = CloudSyncSchema.buildCompactTrackMap(sampleTrack)
        val parsed = CloudSyncSchema.parseCompactTrackMap(compact)
        assertNotNull(parsed)
        assertEquals("dQw4w9WgXcQ", parsed!!.mediaId)
        assertEquals("Never Gonna Give You Up", parsed.title)
        assertEquals("Rick Astley", parsed.artist)
        assertEquals(213_000L, parsed.durationMs)
        assertEquals("ytiframe://dQw4w9WgXcQ", parsed.uri)

        val remoteSettings = mapOf<String, Any?>(
            "playbackSpeed" to 1.5,
            "crossfadeSec" to 6.0,
            "autoplay" to false,
            "smartShuffle" to true,
            "romanizeLyrics" to true,
            "eqPreset" to "rock",
            "equalizerGains" to listOf(4.5, 2.0, -1.5, 3.0, 5.0),
        )
        val parsedSettings = CloudSyncSchema.parseRemoteUserSettings(remoteSettings, DspSettings())
        assertEquals(1.5f, parsedSettings.dspSettings.playbackSpeed, 0.001f)
        assertEquals(6.0f, parsedSettings.dspSettings.crossfadeSeconds, 0.001f)
        assertEquals(EqualizerPreset.ROCK, parsedSettings.dspSettings.equalizerPreset)
        assertEquals(false, parsedSettings.autoplay)
        assertEquals(true, parsedSettings.smartShuffle)
        assertEquals(true, parsedSettings.romanizeLyrics)

        val pl = PlaylistEntity(playlistId = 7L, browseId = "cloud:my_web_pl_1", name = "Web Playlist")
        assertEquals("my_web_pl_1", CloudSyncSchema.playlistCloudId(pl))
    }
}
