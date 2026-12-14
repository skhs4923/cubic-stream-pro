package com.cubicmusic.innertube

/**
 * Supported online music streaming clients ordered for original-audio resolution.
 * - WEB_REMIX powers official YouTube Music catalog search, browse, suggestions, and radio.
 * - Direct `/youtubei/v1/player` audio resolution strictly follows:
 *   1) ANDROID_VR
 *   2) TVHTML5_SIMPLY_EMBEDDED_PLAYER
 *   3) IOS (fallback only)
 *   4) NEWPIPE_EXTRACTOR (final direct extractor fallback)
 * - YOUTUBE_IFRAME / Direct Watch serves as last-resort official audio when direct IPs are bot-gated.
 * - AUDIUS_API powers Audius-native tracks.
 */
enum class InnertubeClientType(
    val clientName: String,
    val clientVersion: String,
    val supportsPoToken: Boolean,
    val supportsAudioOnlyStreams: Boolean,
) {
    WEB_REMIX(
        clientName = "WEB_REMIX",
        clientVersion = "1.20250317.01.00",
        supportsPoToken = true,
        supportsAudioOnlyStreams = true,
    ),
    ANDROID_VR(
        clientName = "ANDROID_VR",
        clientVersion = "1.60.19",
        supportsPoToken = false,
        supportsAudioOnlyStreams = true,
    ),
    TVHTML5_SIMPLY_EMBEDDED_PLAYER(
        clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
        clientVersion = "2.0",
        supportsPoToken = false,
        supportsAudioOnlyStreams = true,
    ),
    IOS(
        clientName = "IOS",
        clientVersion = "20.10.4",
        supportsPoToken = false,
        supportsAudioOnlyStreams = true,
    ),
    NEWPIPE_EXTRACTOR(
        clientName = "NEWPIPE_EXTRACTOR",
        clientVersion = "0.26.5",
        supportsPoToken = false,
        supportsAudioOnlyStreams = true,
    ),
    ANDROID_MUSIC(
        clientName = "ANDROID_MUSIC",
        clientVersion = "8.05.51",
        supportsPoToken = true,
        supportsAudioOnlyStreams = true,
    ),
    IOS_MUSIC(
        clientName = "IOS_MUSIC",
        clientVersion = "7.21.1",
        supportsPoToken = true,
        supportsAudioOnlyStreams = true,
    ),
    YOUTUBE_IFRAME(
        clientName = "YOUTUBE_IFRAME",
        clientVersion = "1.0",
        supportsPoToken = false,
        supportsAudioOnlyStreams = true,
    ),
    AUDIUS_API(
        clientName = "AUDIUS_API",
        clientVersion = "1.0",
        supportsPoToken = false,
        supportsAudioOnlyStreams = true,
    );

    companion object {
        /**
         * Exact fallback order for direct YouTube audio stream resolution.
         * IOS is placed last (and auto-skipped after any HTTP 403) because YouTube often returns 403 without a poToken.
         */
        val DIRECT_STREAM_FALLBACK_ORDER: List<InnertubeClientType> = listOf(
            ANDROID_VR,
            TVHTML5_SIMPLY_EMBEDDED_PLAYER,
            NEWPIPE_EXTRACTOR,
            IOS,
        )

        const val DEFAULT_STREAM_USER_AGENT =
            "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
    }
}

data class InnertubeConfig(
    val apiKey: String = "",
    val poTokenEndpoint: String = "",
    val preferredClient: InnertubeClientType = InnertubeClientType.WEB_REMIX,
    val visitorData: String? = null,
)

data class InnertubeSessionContext(
    val authUser: String = "0",
    val pageId: String? = null,
    val cookieHeader: String? = null,
    val isUserLoggedOut: Boolean = true,
)

data class StreamSourceCandidate(
    val mediaId: String,
    val streamUrl: String,
    val mimeType: String,
    val bitrateBps: Int,
    val clientType: InnertubeClientType,
    val expiresAtEpochMs: Long,
    val userAgent: String = InnertubeClientType.DEFAULT_STREAM_USER_AGENT,
)

data class InnertubeTrack(
    val mediaId: String,
    val title: String,
    val artists: List<String>,
    val album: String? = null,
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null,
    val directStreamUrl: String? = null,
)
