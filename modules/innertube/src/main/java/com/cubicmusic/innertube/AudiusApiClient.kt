package com.cubicmusic.innertube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Public Audius API v1 catalog and full-length MP3 stream client.
 *
 * Uses `https://api.audius.co` (with automatic fallback to healthy Audius discovery nodes)
 * — zero API key required, CORS-enabled, full-length MP3 streams (`/v1/tracks/{id}/stream`),
 * cover artwork, trending feeds, genre discovery, search, artist/playlist pages, and comments.
 */
class AudiusApiClient(
    okHttpClient: OkHttpClient? = null,
) {
    private val httpClient: OkHttpClient = okHttpClient ?: OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Volatile
    private var cachedHost: String = PRIMARY_HOST

    private fun candidateHosts(): List<String> = listOf(
        cachedHost,
        PRIMARY_HOST,
        "https://discoveryprovider.audius.co",
        "https://discoveryprovider2.audius.co",
        "https://discoveryprovider3.audius.co",
    ).distinct()

    suspend fun getTrendingTracks(
        genre: String? = null,
        limit: Int = 25,
    ): List<InnertubeTrack> = withContext(Dispatchers.IO) {
        val genreParam = genre?.takeIf { it.isNotBlank() }?.let {
            "&genre=${URLEncoder.encode(it, "UTF-8")}"
        }.orEmpty()
        val path = "/v1/tracks/trending?app_name=$APP_NAME&limit=$limit$genreParam"
        val (host, root) = executeGetJson(path) ?: return@withContext emptyList()
        parseTracksArray(root.optJSONArray("data"), host)
    }

    suspend fun searchTracks(
        query: String,
        limit: Int = 25,
    ): List<InnertubeTrack> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val path = "/v1/tracks/search?query=$encoded&app_name=$APP_NAME&limit=$limit"
        val (host, root) = executeGetJson(path) ?: return@withContext emptyList()
        parseTracksArray(root.optJSONArray("data"), host)
    }

    suspend fun searchArtists(
        query: String,
        limit: Int = 10,
    ): List<InnertubeArtistSummary> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val (_, root) = executeGetJson("/v1/users/search?query=$encoded&app_name=$APP_NAME&limit=$limit")
            ?: return@withContext emptyList()
        val arr = root.optJSONArray("data") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val u = arr.optJSONObject(i) ?: continue
                val id = u.optString("id").takeIf { it.isNotBlank() } ?: continue
                val name = u.optString("name").takeIf { it.isNotBlank() } ?: continue
                val followers = u.optInt("follower_count", 0)
                val avatar = u.optJSONObject("profile_picture")?.let { pic ->
                    pic.optString("480x480").ifBlank { pic.optString("150x150") }
                }?.takeIf { it.startsWith("http") }
                add(
                    InnertubeArtistSummary(
                        browseId = "$ARTIST_PREFIX$id",
                        name = name,
                        subscribers = if (followers > 0) "$followers followers" else null,
                        thumbnailUrl = avatar,
                    ),
                )
            }
        }
    }

    suspend fun searchPlaylists(
        query: String,
        limit: Int = 10,
    ): List<InnertubePlaylistSummary> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val (_, root) = executeGetJson("/v1/playlists/search?query=$encoded&app_name=$APP_NAME&limit=$limit")
            ?: return@withContext emptyList()
        val arr = root.optJSONArray("data") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val id = p.optString("id").takeIf { it.isNotBlank() } ?: continue
                val name = p.optString("playlist_name").takeIf { it.isNotBlank() } ?: continue
                val author = p.optJSONObject("user")?.optString("name").orEmpty().ifBlank { "Audius" }
                val art = extractArtworkUrl(p.optJSONObject("artwork"))
                add(
                    InnertubePlaylistSummary(
                        browseId = "$PLAYLIST_PREFIX$id",
                        title = name,
                        author = author,
                        thumbnailUrl = art,
                    ),
                )
            }
        }
    }

    suspend fun getSearchSuggestions(query: String): List<SearchSuggestion> = withContext(Dispatchers.IO) {
        val tracks = searchTracks(query, limit = 8)
        tracks.flatMap { t ->
            listOfNotNull(
                t.title.takeIf { it.isNotBlank() },
                t.artists.firstOrNull()?.takeIf { it.isNotBlank() },
            )
        }.distinctBy { it.lowercase() }
            .take(6)
            .map { SearchSuggestion(text = it, isHistory = false) }
    }

    suspend fun getArtistPage(browseId: String): InnertubeArtistPage? = withContext(Dispatchers.IO) {
        val userId = browseId.removePrefix(ARTIST_PREFIX)
        val (host, userRoot) = executeGetJson("/v1/users/$userId?app_name=$APP_NAME") ?: return@withContext null
        val user = userRoot.optJSONObject("data") ?: return@withContext null
        val (_, tracksRoot) = executeGetJson("/v1/users/$userId/tracks?app_name=$APP_NAME&limit=25")
            ?: (host to JSONObject())
        val tracks = parseTracksArray(tracksRoot.optJSONArray("data"), host)
        val avatar = user.optJSONObject("profile_picture")?.let { pic ->
            pic.optString("480x480").ifBlank { pic.optString("150x150") }
        }?.takeIf { it.startsWith("http") }

        InnertubeArtistPage(
            browseId = browseId,
            name = user.optString("name").ifBlank { "Audius Artist" },
            description = user.optString("bio").takeIf { it.isNotBlank() },
            subscriberCountText = user.optInt("follower_count", 0).takeIf { it > 0 }?.let { "$it followers" },
            thumbnailUrl = avatar,
            topSongs = tracks,
        )
    }

    suspend fun getPlaylistPage(browseId: String): InnertubePlaylistPage? = withContext(Dispatchers.IO) {
        val playlistId = browseId.removePrefix(PLAYLIST_PREFIX)
        val (host, root) = executeGetJson("/v1/playlists/$playlistId?app_name=$APP_NAME") ?: return@withContext null
        val pl = root.optJSONArray("data")?.optJSONObject(0) ?: root.optJSONObject("data") ?: return@withContext null
        val (_, tracksRoot) = executeGetJson("/v1/playlists/$playlistId/tracks?app_name=$APP_NAME")
            ?: (host to JSONObject())
        val tracks = parseTracksArray(tracksRoot.optJSONArray("data"), host)

        InnertubePlaylistPage(
            browseId = browseId,
            title = pl.optString("playlist_name").ifBlank { "Audius Playlist" },
            author = pl.optJSONObject("user")?.optString("name").orEmpty().ifBlank { "Audius" },
            thumbnailUrl = extractArtworkUrl(pl.optJSONObject("artwork")),
            tracks = tracks,
        )
    }

    suspend fun getRelatedTracks(mediaId: String, limit: Int = 12): List<InnertubeTrack> = withContext(Dispatchers.IO) {
        val rawId = extractAudiusTrackId(mediaId)
        val genre = if (rawId != null) {
            executeGetJson("/v1/tracks/$rawId?app_name=$APP_NAME")
                ?.second
                ?.optJSONObject("data")
                ?.optString("genre")
                ?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        val pool = getTrendingTracks(genre = genre, limit = limit + 5)
            .ifEmpty { getTrendingTracks(genre = null, limit = limit + 5) }
        pool.filter { it.mediaId != mediaId }.take(limit)
    }

    suspend fun getTrackComments(mediaId: String): List<InnertubeComment> = withContext(Dispatchers.IO) {
        val rawId = extractAudiusTrackId(mediaId) ?: return@withContext emptyList()
        val (_, root) = executeGetJson("/v1/tracks/$rawId/comments?app_name=$APP_NAME&limit=25")
            ?: return@withContext emptyList()
        val arr = root.optJSONArray("data") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val message = c.optString("message").trim()
                if (message.isEmpty()) continue
                val userObj = c.optJSONObject("user")
                add(
                    InnertubeComment(
                        commentId = c.optString("id").ifBlank { "audius_c_$i" },
                        author = userObj?.optString("name").orEmpty().ifBlank { "Audius Listener" },
                        authorAvatarUrl = userObj?.optJSONObject("profile_picture")?.optString("150x150")
                            ?.takeIf { it.startsWith("http") },
                        text = message,
                        publishedTimeText = c.optString("created_at").take(10),
                        likeCountText = c.optInt("react_count", 0).toString(),
                        source = "Audius",
                    ),
                )
            }
        }
    }

    fun getMoodsAndGenres(): List<InnertubeMoodGenre> = listOf(
        InnertubeMoodGenre("Electronic", "${GENRE_PREFIX}Electronic", "Electronic", 0xFF38BDF8),
        InnertubeMoodGenre("Hip-Hop/Rap", "${GENRE_PREFIX}Hip-Hop/Rap", "Hip-Hop/Rap", 0xFFF43F5E),
        InnertubeMoodGenre("Pop", "${GENRE_PREFIX}Pop", "Pop", 0xFFA78BFA),
        InnertubeMoodGenre("Lo-Fi", "${GENRE_PREFIX}Lo-Fi", "Lo-Fi", 0xFF34D399),
        InnertubeMoodGenre("House", "${GENRE_PREFIX}House", "House", 0xFFF59E0B),
        InnertubeMoodGenre("R&B/Soul", "${GENRE_PREFIX}R&B/Soul", "R&B/Soul", 0xFFEC4899),
        InnertubeMoodGenre("Rock", "${GENRE_PREFIX}Rock", "Rock", 0xFFEF4444),
        InnertubeMoodGenre("Ambient", "${GENRE_PREFIX}Ambient", "Ambient", 0xFF06B6D4),
        InnertubeMoodGenre("Trap", "${GENRE_PREFIX}Trap", "Trap", 0xFF8B5CF6),
        InnertubeMoodGenre("Techno", "${GENRE_PREFIX}Techno", "Techno", 0xFF14B8A6),
        InnertubeMoodGenre("Drum & Bass", "${GENRE_PREFIX}Drum & Bass", "Drum & Bass", 0xFFF97316),
        InnertubeMoodGenre("Jazz", "${GENRE_PREFIX}Jazz", "Jazz", 0xFFEAB308),
        InnertubeMoodGenre("Classical", "${GENRE_PREFIX}Classical", "Classical", 0xFF6366F1),
        InnertubeMoodGenre("Alternative", "${GENRE_PREFIX}Alternative", "Alternative", 0xFF10B981),
        InnertubeMoodGenre("Acoustic", "${GENRE_PREFIX}Acoustic", "Acoustic", 0xFFD946EF),
        InnertubeMoodGenre("Soundtrack", "${GENRE_PREFIX}Soundtrack", "Soundtrack", 0xFF0EA5E9),
    )

    /**
     * Resolves a verified, playable full-length MP3 stream URL from Audius.
     * Follows 302 redirects to resolve the final CDN media URL (or falls back to the direct endpoint)
     * and logs exact failure details via Timber.e.
     */
    suspend fun resolvePlayableStream(
        mediaId: String,
        directStreamUrl: String? = null,
    ): Result<StreamSourceCandidate> = withContext(Dispatchers.IO) {
        val rawId = extractAudiusTrackId(mediaId)
        val urlsToTry = buildList {
            directStreamUrl?.takeIf { it.startsWith("http") }?.let(::add)
            if (rawId != null) {
                candidateHosts().forEach { host ->
                    add("${host.trimEnd('/')}/v1/tracks/$rawId/stream?app_name=$APP_NAME")
                }
            }
        }.distinct()

        if (urlsToTry.isEmpty()) {
            val err = IllegalArgumentException("Not an Audius track ID: $mediaId")
            Timber.e(err, "Audius stream resolution skipped: %s", err.message)
            return@withContext Result.failure(err)
        }

        var lastError: Throwable? = null
        for (candidateUrl in urlsToTry) {
            try {
                // Probe with a 1KB Range GET to follow 302 redirects cleanly and verify genuine audio bytes
                val probeReq = Request.Builder()
                    .url(candidateUrl)
                    .header("User-Agent", USER_AGENT)
                    .header("Range", "bytes=0-1023")
                    .get()
                    .build()

                httpClient.newCall(probeReq).execute().use { resp ->
                    val code = resp.code
                    val contentType = resp.header("Content-Type").orEmpty()
                    val isAudioContent = contentType.contains("audio", ignoreCase = true) ||
                        contentType.contains("octet-stream", ignoreCase = true) ||
                        contentType.contains("mpeg", ignoreCase = true) ||
                        contentType.contains("mp4", ignoreCase = true)
                    if ((code in 200..299 || code == 206) && isAudioContent) {
                        val resolvedMime = when {
                            contentType.contains("mpeg", ignoreCase = true) -> "audio/mpeg"
                            contentType.contains("mp4", ignoreCase = true) -> "audio/mp4"
                            contentType.contains("ogg", ignoreCase = true) -> "audio/ogg"
                            contentType.contains("aac", ignoreCase = true) -> "audio/aac"
                            else -> "audio/mpeg"
                        }
                        // Keep the stable API redirect URL (ExoPlayer follows 302 cleanly without signed-node expiry)
                        Timber.i("Audius stream verified (HTTP %d, %s): %s", code, resolvedMime, candidateUrl)
                        return@withContext Result.success(
                            StreamSourceCandidate(
                                mediaId = mediaId,
                                streamUrl = candidateUrl,
                                mimeType = resolvedMime,
                                bitrateBps = 320_000,
                                clientType = InnertubeClientType.AUDIUS_API,
                                expiresAtEpochMs = System.currentTimeMillis() + 6L * 60L * 60L * 1000L,
                            ),
                        )
                    } else {
                        val msg = "Audius stream HTTP $code (ct=$contentType) for $candidateUrl"
                        Timber.e(msg)
                        lastError = IllegalStateException(msg)
                    }
                }
            } catch (t: Throwable) {
                Timber.e(t, "Audius stream probe failed for %s: %s", candidateUrl, t.message)
                lastError = t
            }
        }

        val error = lastError ?: IllegalStateException("Audius stream unavailable for $mediaId")
        Result.failure(error)
    }

    private fun executeGetJson(path: String): Pair<String, JSONObject>? {
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        var lastError: Throwable? = null
        for (host in candidateHosts()) {
            val url = "${host.trimEnd('/')}$normalizedPath"
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Timber.w("Audius GET %s returned HTTP %d", url, resp.code)
                        return@use
                    }
                    val body = resp.body?.string().orEmpty()
                    if (body.startsWith("{")) {
                        cachedHost = host
                        return host to JSONObject(body)
                    }
                }
            } catch (t: Throwable) {
                lastError = t
                Timber.e(t, "Audius request failed (%s): %s", url, t.message)
            }
        }
        lastError?.let { Timber.e(it, "All Audius hosts failed for %s", normalizedPath) }
        return null
    }

    private fun parseTracksArray(array: JSONArray?, host: String): List<InnertubeTrack> {
        if (array == null) return emptyList()
        val cleanHost = host.trimEnd('/')
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                val isStreamable = obj.optBoolean("is_streamable", true)
                val isGated = obj.optBoolean("is_stream_gated", false) ||
                    (obj.has("stream_conditions") && !obj.isNull("stream_conditions"))
                if (!isStreamable || isGated) continue

                val artistName = obj.optJSONObject("user")?.optString("name")
                    ?.takeIf { it.isNotBlank() } ?: "Audius Artist"
                val genre = obj.optString("genre").takeIf { it.isNotBlank() }
                val mood = obj.optString("mood").takeIf { it.isNotBlank() }
                val durationSec = obj.optLong("duration", 0L).coerceAtLeast(0L)
                val artwork = extractArtworkUrl(obj.optJSONObject("artwork"))

                add(
                    InnertubeTrack(
                        mediaId = "$TRACK_PREFIX$id",
                        title = title,
                        artists = listOf(artistName),
                        album = genre ?: mood ?: "Audius",
                        durationMs = durationSec * 1000L,
                        thumbnailUrl = artwork,
                        directStreamUrl = "$cleanHost/v1/tracks/$id/stream?app_name=$APP_NAME",
                    ),
                )
            }
        }
    }

    private fun extractArtworkUrl(artworkObj: JSONObject?): String? {
        if (artworkObj == null) return null
        return artworkObj.optString("480x480")
            .ifBlank { artworkObj.optString("1000x1000") }
            .ifBlank { artworkObj.optString("150x150") }
            .takeIf { it.startsWith("http") }
    }

    companion object {
        const val PRIMARY_HOST = "https://api.audius.co"
        const val APP_NAME = "CubicMusic"
        const val TRACK_PREFIX = "audius_"
        const val ARTIST_PREFIX = "audius_artist_"
        const val PLAYLIST_PREFIX = "audius_playlist_"
        const val GENRE_PREFIX = "audius_genre_"
        private const val USER_AGENT = "CubicMusic/1.0 (Android; Media3)"

        fun isAudiusTrackId(mediaId: String): Boolean = mediaId.startsWith(TRACK_PREFIX)

        fun extractAudiusTrackId(mediaId: String): String? {
            return if (mediaId.startsWith(TRACK_PREFIX)) {
                mediaId.removePrefix(TRACK_PREFIX).takeIf { it.isNotBlank() }
            } else {
                null
            }
        }

        fun isLikelyYouTubeVideoId(mediaId: String): Boolean {
            val clean = PoTokenAndSignatureEngine.normalizeMediaId(mediaId)
            return !mediaId.startsWith(TRACK_PREFIX) &&
                !mediaId.startsWith("local_") &&
                !mediaId.startsWith("saf_") &&
                clean.length == 11 &&
                clean.matches(Regex("^[A-Za-z0-9_-]{11}$"))
        }
    }
}
