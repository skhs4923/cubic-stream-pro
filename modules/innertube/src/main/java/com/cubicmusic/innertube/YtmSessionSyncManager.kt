package com.cubicmusic.innertube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Optional YouTube Music Session Sync manager supporting account switching (`authUser` / `pageId`).
 *
 * Syncs:
 * - Liked songs (`FEmusic_liked_videos`) with normalized media IDs
 * - Library playlists + full track contents (`FEmusic_liked_playlists`)
 * - Listening history (`FEmusic_history`)
 * - Library artists (`FEmusic_library_corpus_track_artists`) & albums (`FEmusic_liked_albums`)
 *
 * Strictly preserves local Room user data on 401/403/network errors; never wipes local tables
 * unless the user explicitly logs out (`isUserLoggedOut = true`).
 */
class YtmSessionSyncManager(
    private val client: InnertubeHttpClient,
) {
    suspend fun syncAccountLibrary(session: InnertubeSessionContext): YtmSyncResult = withContext(Dispatchers.IO) {
        if (session.isUserLoggedOut || session.cookieHeader.isNullOrBlank()) {
            return@withContext YtmSyncResult.AuthErrorPreserveLocal(
                httpCode = 401,
                message = "No active YouTube Music session. Local library preserved.",
                isExplicitlyRevoked = session.isUserLoggedOut,
            )
        }

        try {
            // 1. Liked songs (with normalized media IDs)
            val (likedCode, likedJson) = client.postAuthenticatedBrowse("FEmusic_liked_videos", session)
            if (likedCode == 401 || likedCode == 403) {
                return@withContext YtmSyncResult.AuthErrorPreserveLocal(
                    httpCode = likedCode,
                    message = "Session authentication expired ($likedCode). Local user data preserved.",
                    isExplicitlyRevoked = false,
                )
            }
            if (likedCode !in 200..299 || likedJson == null) {
                return@withContext YtmSyncResult.NetworkErrorPreserveLocal(
                    message = "Could not reach YouTube Music (HTTP $likedCode). Local library preserved.",
                )
            }
            val likedSongs = InnertubeJsonParser.parsePlaylistOrAlbumTracks(likedJson)
                .map { it.copy(mediaId = PoTokenAndSignatureEngine.normalizeMediaId(it.mediaId)) }
                .distinctBy { it.mediaId }

            // 2. Playlists + full track contents
            val (_, playlistsRoot) = client.postAuthenticatedBrowse("FEmusic_liked_playlists", session)
            val playlistSummaries = playlistsRoot
                ?.let { InnertubeJsonParser.parseSearchResult("", it).playlists }
                .orEmpty()
                .take(25)

            val fullPlaylists = playlistSummaries.mapNotNull { summary ->
                client.browsePlaylist(summary.browseId)?.copy(
                    title = summary.title.ifBlank { "Playlist" },
                )
            }

            // 3. History
            val (_, historyRoot) = client.postAuthenticatedBrowse("FEmusic_history", session)
            val historyTracks = historyRoot
                ?.let(InnertubeJsonParser::parsePlaylistOrAlbumTracks)
                .orEmpty()

            // 4. Artists & Albums
            val (_, artistsRoot) = client.postAuthenticatedBrowse("FEmusic_library_corpus_track_artists", session)
            val artists = artistsRoot
                ?.let { InnertubeJsonParser.parseSearchResult("", it).artists }
                .orEmpty()

            val (_, albumsRoot) = client.postAuthenticatedBrowse("FEmusic_liked_albums", session)
            val albums = albumsRoot
                ?.let { InnertubeJsonParser.parseSearchResult("", it).albums }
                .orEmpty()

            Timber.i(
                "YTM sync succeeded: %d liked, %d playlists, %d history, %d artists, %d albums",
                likedSongs.size,
                fullPlaylists.size,
                historyTracks.size,
                artists.size,
                albums.size,
            )

            YtmSyncResult.Success(
                likedSongs = likedSongs,
                playlists = fullPlaylists,
                history = historyTracks,
                artists = artists,
                albums = albums,
            )
        } catch (t: Throwable) {
            Timber.e(t, "YTM sync failed; preserving local user data")
            YtmSyncResult.NetworkErrorPreserveLocal(
                message = t.localizedMessage ?: "Network error during sync. Local data preserved.",
            )
        }
    }
}
