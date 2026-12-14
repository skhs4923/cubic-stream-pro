package com.cubicmusic.innertube

enum class SearchFilter(val label: String, val innertubeParams: String?) {
    ALL("All", null),
    SONGS("Songs", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    ALBUMS("Albums", "EgWKAQIYAWoKEAkQBRAKEAMQBA%3D%3D"),
    ARTISTS("Artists", "EgWKAQIgAWoKEAkQBRAKEAMQBA%3D%3D"),
    PLAYLISTS("Playlists", "EgeKAQQoAEABagoQAxAEEAkQBRAK"),
}

data class SearchSuggestion(
    val text: String,
    val isHistory: Boolean = false,
)

data class InnertubeAlbumSummary(
    val browseId: String,
    val title: String,
    val artist: String,
    val year: String? = null,
    val thumbnailUrl: String? = null,
)

data class InnertubeArtistSummary(
    val browseId: String,
    val name: String,
    val subscribers: String? = null,
    val thumbnailUrl: String? = null,
)

data class InnertubePlaylistSummary(
    val browseId: String,
    val title: String,
    val author: String,
    val trackCountText: String? = null,
    val thumbnailUrl: String? = null,
)

data class InnertubeSearchResult(
    val query: String,
    val tracks: List<InnertubeTrack> = emptyList(),
    val albums: List<InnertubeAlbumSummary> = emptyList(),
    val artists: List<InnertubeArtistSummary> = emptyList(),
    val playlists: List<InnertubePlaylistSummary> = emptyList(),
    val continuationToken: String? = null,
    val resolvedViaFallback: Boolean = false,
)

data class InnertubeMoodGenre(
    val title: String,
    val browseId: String,
    val params: String? = null,
    val accentColorHex: Long = 0xFF38BDF8,
)

data class InnertubeHomeSection(
    val title: String,
    val tracks: List<InnertubeTrack> = emptyList(),
    val albums: List<InnertubeAlbumSummary> = emptyList(),
    val playlists: List<InnertubePlaylistSummary> = emptyList(),
)

data class InnertubeHomeFeed(
    val quickPicks: List<InnertubeTrack> = emptyList(),
    val sections: List<InnertubeHomeSection> = emptyList(),
    val moods: List<InnertubeMoodGenre> = emptyList(),
)

data class InnertubeArtistPage(
    val browseId: String,
    val name: String,
    val description: String? = null,
    val subscriberCountText: String? = null,
    val thumbnailUrl: String? = null,
    val topSongs: List<InnertubeTrack> = emptyList(),
    val albums: List<InnertubeAlbumSummary> = emptyList(),
)

data class InnertubeAlbumPage(
    val browseId: String,
    val title: String,
    val artist: String,
    val year: String? = null,
    val thumbnailUrl: String? = null,
    val tracks: List<InnertubeTrack> = emptyList(),
)

data class InnertubePlaylistPage(
    val browseId: String,
    val title: String,
    val author: String,
    val thumbnailUrl: String? = null,
    val tracks: List<InnertubeTrack> = emptyList(),
)

data class InnertubeComment(
    val commentId: String,
    val author: String,
    val authorAvatarUrl: String?,
    val text: String,
    val publishedTimeText: String,
    val likeCountText: String,
    val source: String = "Innertube",
)

sealed interface StreamResolutionResult {
    data class Success(
        val primary: StreamSourceCandidate,
        val alternates: List<StreamSourceCandidate> = emptyList(),
        val resolvedVia: String,
    ) : StreamResolutionResult

    data class YouTubeIFrameFallback(
        val videoId: String,
        val reason: String,
    ) : StreamResolutionResult

    data class Unavailable(
        val mediaId: String,
        val reason: String,
        val triedClients: List<String> = emptyList(),
    ) : StreamResolutionResult
}

sealed interface YtmSyncResult {
    data class Success(
        val likedSongs: List<InnertubeTrack>,
        val playlists: List<InnertubePlaylistPage>,
        val history: List<InnertubeTrack>,
        val artists: List<InnertubeArtistSummary>,
        val albums: List<InnertubeAlbumSummary>,
    ) : YtmSyncResult

    data class AuthErrorPreserveLocal(
        val httpCode: Int,
        val message: String,
        val isExplicitlyRevoked: Boolean = false,
    ) : YtmSyncResult

    data class NetworkErrorPreserveLocal(
        val message: String,
    ) : YtmSyncResult
}
