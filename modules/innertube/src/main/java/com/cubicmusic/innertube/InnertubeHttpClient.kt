package com.cubicmusic.innertube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Primary online music catalog & original-audio stream client for Cubic Music.
 *
 * Architecture:
 * 1. Official Catalog & Search: YouTube Music Innertube v1 (`WEB_REMIX`) for 100% original
 *    official Songs, Artists, Albums, Playlists, Live Suggestions, Home Quick Picks,
 *    Moods & Genres, Song Radio (`RDAMVM`), and Comments — no API key required on native Android OkHttp.
 * 2. Original Audio Streaming:
 *    - Tier 1: Direct YouTube Innertube audio-only streams (`ANDROID_VR`, `IOS`, `ANDROID_MUSIC`)
 *      verified via byte-range probe -> streams natively in Dual-Deck Media3 ExoPlayer (crossfade/DSP/downloads).
 *    - Tier 2: Official YouTube IFrame Player API (`ytiframe://{videoId}`) -> guarantees 100% original
 *      official full-length audio whenever direct `/player` is bot/poToken-gated, with automatic
 *      embeddable-official-audio recovery if any video ID has embed restrictions (Error 101/150/152).
 *    - Tier 3: Audius API strictly for Audius-native tracks (`audius_*`) or offline-resilient catalog fallback
 *      if YouTube Music is unreachable (never substituting remixes for official YouTube Music songs).
 */
class InnertubeHttpClient(
    private val config: InnertubeConfig = InnertubeConfig(),
    omadaBaseUrl: String = "",
    okHttpClient: OkHttpClient? = null,
) {
    private val httpClient: OkHttpClient = okHttpClient ?: OkHttpClient.Builder()
        .dns(Ipv4FirstDns())
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Volatile
    var dataSaverMode: Boolean = false

    @Volatile
    var preferredStreamerMode: String = "AUTO"

    val audiusClient = AudiusApiClient(httpClient)
    val poTokenEngine = PoTokenAndSignatureEngine(httpClient, config)
    private val newPipeFallback = NewPipeStreamFallback(httpClient)
    private val fallbackResolver: FallbackStreamAndMetadataResolver? =
        omadaBaseUrl.trim().takeIf { it.isNotBlank() }?.let { baseUrl ->
            FallbackStreamAndMetadataResolver(httpClient, baseUrl)
        }

    private val lastWorkingClientRef = AtomicReference(InnertubeClientType.WEB_REMIX)
    private val preferredDirectClientRef = AtomicReference<InnertubeClientType?>(null)
    private val skipped403CooldownUntilMs =
        java.util.concurrent.ConcurrentHashMap<InnertubeClientType, Long>()
    private val consecutive403Counts =
        java.util.concurrent.ConcurrentHashMap<InnertubeClientType, Int>()
    private val loginRequiredCooldownUntilMs =
        java.util.concurrent.ConcurrentHashMap<InnertubeClientType, Long>()
    private val failedStreamUrls: MutableSet<String> = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap(),
    )
    private val activeSessionRef = AtomicReference(InnertubeSessionContext())

    val lastSuccessfulClient: InnertubeClientType
        get() = preferredDirectClientRef.get() ?: lastWorkingClientRef.get()

    fun setPreferredDirectClient(clientType: InnertubeClientType?) {
        if (clientType != null && clientType in InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER) {
            preferredDirectClientRef.set(clientType)
            skipped403CooldownUntilMs.remove(clientType)
            consecutive403Counts.remove(clientType)
            loginRequiredCooldownUntilMs.remove(clientType)
            lastWorkingClientRef.set(clientType)
        }
    }

    fun getPreferredDirectClient(): InnertubeClientType? = preferredDirectClientRef.get()

    /**
     * Applies a short cooldown (2 min) only after 3 consecutive HTTP 403 failures for a client,
     * so a single restricted track never permanently kills a working client like NEWPIPE_EXTRACTOR.
     * Returns true when the cooldown actually engaged.
     */
    fun markClientFailedWith403(clientType: InnertubeClientType): Boolean {
        if (clientType !in InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER) return false
        val count = (consecutive403Counts[clientType] ?: 0) + 1
        consecutive403Counts[clientType] = count
        if (count >= CLIENT_403_SKIP_THRESHOLD) {
            skipped403CooldownUntilMs[clientType] = System.currentTimeMillis() + CLIENT_403_COOLDOWN_MS
            consecutive403Counts[clientType] = 0
            if (preferredDirectClientRef.get() == clientType) {
                preferredDirectClientRef.set(null)
            }
            return true
        }
        return false
    }

    fun restoreSkipped403Clients(clients: Set<InnertubeClientType>) {
        skipped403CooldownUntilMs.clear()
        consecutive403Counts.clear()
        val until = System.currentTimeMillis() + CLIENT_403_COOLDOWN_MS
        clients.filter { it in InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER }.forEach {
            // Do not blindly lock out NEWPIPE_EXTRACTOR from stale persisted state across restarts
            if (it != InnertubeClientType.NEWPIPE_EXTRACTOR) {
                skipped403CooldownUntilMs[it] = until
            }
        }
    }

    fun markStreamUrlFailed(url: String) {
        if (url.isNotBlank()) {
            failedStreamUrls.add(url)
        }
    }

    fun isStreamUrlFailed(url: String): Boolean = url in failedStreamUrls

    /**
     * Computes the ordered direct client list:
     * 1. Persisted / last-working client that reached Player.STATE_READY goes FIRST.
     * 2. Remaining clients follow DIRECT_STREAM_FALLBACK_ORDER (ANDROID_VR -> TVHTML5 -> NEWPIPE -> IOS).
     * 3. Clients in [excludeClients] or [skipped403Clients] (e.g. IOS after a 403) are skipped automatically.
     */
    internal fun buildDirectClientOrder(
        preferredClient: InnertubeClientType? = null,
        excludeClients: Set<InnertubeClientType> = emptySet(),
    ): List<InnertubeClientType> {
        val base = InnertubeClientType.DIRECT_STREAM_FALLBACK_ORDER
        val preferred = preferredClient ?: preferredDirectClientRef.get()
        // Never promote heavy JS-scraping NEWPIPE_EXTRACTOR ahead of fast JSON /player clients
        val fastPreferred = preferred?.takeUnless {
            it == InnertubeClientType.NEWPIPE_EXTRACTOR && preferredClient == null
        }
        val ordered = buildList {
            if (fastPreferred != null && fastPreferred in base) {
                add(fastPreferred)
            }
            for (c in base) {
                if (c !in this) add(c)
            }
        }
        val now = System.currentTimeMillis()
        val coolingDown403 = skipped403CooldownUntilMs
            .filterValues { it > now }
            .keys
        val coolingDown = loginRequiredCooldownUntilMs
            .filterValues { it > now }
            .keys
        val filtered = ordered.filterNot { it in excludeClients || it in coolingDown403 || it in coolingDown }
        // If everything except a skipped client was excluded, still never retry explicitly excluded clients
        return filtered.ifEmpty {
            ordered.filterNot { it in excludeClients || (it == InnertubeClientType.IOS && it in coolingDown403) }
        }
    }

    fun updateSessionContext(session: InnertubeSessionContext) {
        activeSessionRef.set(session)
    }

    fun currentSessionContext(): InnertubeSessionContext = activeSessionRef.get()

    /** Pre-warms visitorData/poToken in the background so the first track play doesn't block on visitor_id. */
    suspend fun warmPoTokenBundle() {
        runCatching { poTokenEngine.getOrFetchPoTokenBundle() }
    }

    suspend fun getSearchSuggestions(query: String): List<SearchSuggestion> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()

        val payload = JSONObject().apply {
            put("input", clean)
            put("context", buildWebRemixContext())
        }
        val (_, root) = postYtmJson("music/get_search_suggestions", payload)
        if (root != null) {
            val parsed = InnertubeJsonParser.parseSearchSuggestions(root)
            if (parsed.isNotEmpty()) {
                lastWorkingClientRef.set(InnertubeClientType.WEB_REMIX)
                return@withContext parsed
            }
        }
        audiusClient.getSearchSuggestions(clean)
    }

    suspend fun search(
        query: String,
        filter: SearchFilter = SearchFilter.SONGS,
    ): InnertubeSearchResult = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext InnertubeSearchResult(query = "")

        val payload = JSONObject().apply {
            put("query", clean)
            filter.innertubeParams?.let { put("params", it) }
            put("context", buildWebRemixContext())
        }

        val (_, root) = postYtmJson("search", payload)
        if (root != null) {
            val parsed = InnertubeJsonParser.parseSearchResult(clean, root)
            val hasResults = parsed.tracks.isNotEmpty() ||
                parsed.artists.isNotEmpty() ||
                parsed.albums.isNotEmpty() ||
                parsed.playlists.isNotEmpty()
            if (hasResults) {
                lastWorkingClientRef.set(InnertubeClientType.WEB_REMIX)
                return@withContext parsed
            }
        }

        // Fallback to Omada/Piped search when configured before Audius
        if (fallbackResolver != null && (filter == SearchFilter.ALL || filter == SearchFilter.SONGS)) {
            val omadaSearch = fallbackResolver.searchViaOmada(clean)
            if (omadaSearch.tracks.isNotEmpty()) {
                return@withContext omadaSearch
            }
        }

        // Fallback to Audius only when YouTube Music search returned nothing or was unreachable
        Timber.w("YouTube Music search returned empty for '%s' (filter=%s); falling back to Audius", clean, filter)
        val tracks = if (filter == SearchFilter.ALL || filter == SearchFilter.SONGS) {
            audiusClient.searchTracks(clean, limit = 20)
        } else {
            emptyList()
        }
        val artists = if (filter == SearchFilter.ALL || filter == SearchFilter.ARTISTS) {
            audiusClient.searchArtists(clean, limit = 10)
        } else {
            emptyList()
        }
        val playlists = if (filter == SearchFilter.ALL || filter == SearchFilter.PLAYLISTS) {
            audiusClient.searchPlaylists(clean, limit = 10)
        } else {
            emptyList()
        }

        InnertubeSearchResult(
            query = clean,
            tracks = tracks,
            artists = artists,
            playlists = playlists,
            resolvedViaFallback = true,
        )
    }

    suspend fun browseHome(): InnertubeHomeFeed = withContext(Dispatchers.IO) {
        val homePayload = JSONObject().apply {
            put("browseId", "FEmusic_home")
            put("context", buildWebRemixContext())
        }
        val (_, homeRoot) = postYtmJson("browse", homePayload)
        val parsedHome = homeRoot?.let(InnertubeJsonParser::parseHomeFeed) ?: InnertubeHomeFeed()
        val moods = browseMoodsAndGenres()

        var quickPicks = parsedHome.quickPicks
        if (quickPicks.isEmpty()) {
            // If unauthenticated YTM Home returned curated playlists/albums first, unpack the top playlist into Quick Picks
            val firstPlaylistId = parsedHome.sections.firstOrNull { it.playlists.isNotEmpty() }
                ?.playlists?.firstOrNull()?.browseId
            if (firstPlaylistId != null) {
                quickPicks = browsePlaylist(firstPlaylistId)?.tracks.orEmpty()
            }
        }
        if (quickPicks.isEmpty()) {
            quickPicks = search("Top Global Hits", SearchFilter.SONGS).tracks
        }

        if (quickPicks.isNotEmpty() || parsedHome.sections.isNotEmpty()) {
            lastWorkingClientRef.set(InnertubeClientType.WEB_REMIX)
            return@withContext parsedHome.copy(
                quickPicks = quickPicks,
                moods = moods,
            )
        }

        // Fallback to Audius trending only if YouTube Music home is completely unreachable
        val trending = audiusClient.getTrendingTracks(genre = null, limit = 24)
        InnertubeHomeFeed(
            quickPicks = trending,
            sections = emptyList(),
            moods = moods.ifEmpty { audiusClient.getMoodsAndGenres() },
        )
    }

    suspend fun browseMoodsAndGenres(): List<InnertubeMoodGenre> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("browseId", "FEmusic_moods_and_genres")
            put("context", buildWebRemixContext())
        }
        val (_, root) = postYtmJson("browse", payload)
        val ytmMoods = root?.let(InnertubeJsonParser::parseMoodsAndGenres).orEmpty()
        if (ytmMoods.isNotEmpty()) {
            ytmMoods
        } else {
            audiusClient.getMoodsAndGenres()
        }
    }

    suspend fun browseMoodCategory(browseId: String, params: String?): List<InnertubeTrack> = withContext(Dispatchers.IO) {
        if (browseId.startsWith(AudiusApiClient.GENRE_PREFIX)) {
            val genre = params?.takeIf { it.isNotBlank() } ?: browseId.removePrefix(AudiusApiClient.GENRE_PREFIX)
            return@withContext audiusClient.getTrendingTracks(genre = genre, limit = 25)
        }

        val payload = JSONObject().apply {
            put("browseId", browseId)
            params?.takeIf { it.isNotBlank() }?.let { put("params", it) }
            put("context", buildWebRemixContext())
        }
        val (_, root) = postYtmJson("browse", payload)
        if (root != null) {
            val (directTracks, playlists) = InnertubeJsonParser.parseMoodCategoryResult(root)
            if (directTracks.isNotEmpty()) {
                return@withContext directTracks
            }
            // Many YTM mood categories list curated playlists first — unpack top playlist tracks automatically
            val firstPlaylistId = playlists.firstOrNull()?.browseId
            if (firstPlaylistId != null) {
                val plPage = browsePlaylist(firstPlaylistId)
                if (plPage != null && plPage.tracks.isNotEmpty()) {
                    return@withContext plPage.tracks
                }
            }
        }
        emptyList()
    }

    suspend fun browseArtist(browseId: String): InnertubeArtistPage? = withContext(Dispatchers.IO) {
        if (browseId.startsWith(AudiusApiClient.ARTIST_PREFIX)) {
            return@withContext audiusClient.getArtistPage(browseId)
        }
        val payload = JSONObject().apply {
            put("browseId", browseId)
            put("context", buildWebRemixContext())
        }
        val (_, root) = postYtmJson("browse", payload)
        val nonNullRoot = root ?: return@withContext null
        val page = InnertubeJsonParser.parseArtistPage(browseId, nonNullRoot)
        // If YTM artist shelf had few direct songs, enrich via targeted song search for the artist
        if (page.topSongs.isEmpty() && page.name.isNotBlank() && page.name != "YouTube Music") {
            val fallbackSongs = search(page.name, SearchFilter.SONGS).tracks
            page.copy(topSongs = fallbackSongs)
        } else {
            page
        }
    }

    suspend fun browseAlbum(browseId: String): InnertubeAlbumPage? = withContext(Dispatchers.IO) {
        if (browseId.startsWith(AudiusApiClient.PLAYLIST_PREFIX)) {
            val pl = audiusClient.getPlaylistPage(browseId) ?: return@withContext null
            return@withContext InnertubeAlbumPage(
                browseId = browseId,
                title = pl.title,
                artist = pl.author,
                thumbnailUrl = pl.thumbnailUrl,
                tracks = pl.tracks,
            )
        }
        val payload = JSONObject().apply {
            put("browseId", browseId)
            put("context", buildWebRemixContext())
        }
        val (_, root) = postYtmJson("browse", payload)
        root?.let { InnertubeJsonParser.parseAlbumPage(browseId, it) }
    }

    suspend fun browsePlaylist(browseId: String): InnertubePlaylistPage? = withContext(Dispatchers.IO) {
        if (browseId.startsWith(AudiusApiClient.PLAYLIST_PREFIX)) {
            return@withContext audiusClient.getPlaylistPage(browseId)
        }
        val normalizedId = if (browseId.startsWith("PL") || browseId.startsWith("RD") || browseId.startsWith("OLAK")) {
            "VL$browseId"
        } else {
            browseId
        }
        val payload = JSONObject().apply {
            put("browseId", normalizedId)
            put("context", buildWebRemixContext())
        }
        val (_, root) = postYtmJson("browse", payload)
        root?.let { InnertubeJsonParser.parsePlaylistPage(browseId, it) }
    }

    suspend fun getRelatedTracks(videoId: String): List<InnertubeTrack> = withContext(Dispatchers.IO) {
        if (AudiusApiClient.isAudiusTrackId(videoId)) {
            return@withContext audiusClient.getRelatedTracks(videoId, limit = 12)
        }
        val cleanId = PoTokenAndSignatureEngine.normalizeMediaId(videoId)
        val payload = JSONObject().apply {
            put("videoId", cleanId)
            put("playlistId", "RDAMVM$cleanId")
            put("enablePersistentPlaylistPanel", true)
            put("isAudioOnly", true)
            put("context", buildWebRemixContext())
        }
        val (_, root) = postYtmJson("next", payload)
        val related = root?.let(InnertubeJsonParser::parseRelatedTracks)
            .orEmpty()
            .filter { it.mediaId != cleanId }
        if (related.isNotEmpty()) {
            related.take(15)
        } else {
            emptyList()
        }
    }

    suspend fun getComments(videoId: String): List<InnertubeComment> = withContext(Dispatchers.IO) {
        if (AudiusApiClient.isAudiusTrackId(videoId)) {
            return@withContext audiusClient.getTrackComments(videoId)
        }
        val cleanId = PoTokenAndSignatureEngine.normalizeMediaId(videoId)
        val payload = JSONObject().apply {
            put("videoId", cleanId)
            put("context", buildWebRemixContext())
        }
        val (_, root) = postYtmJson("next", payload)
        val comments = root?.let(InnertubeJsonParser::parseCommentsFromNext).orEmpty()
        if (comments.isNotEmpty() || fallbackResolver == null) {
            comments
        } else {
            fallbackResolver.fetchCommentsViaOmada(cleanId)
        }
    }

    /**
     * Resolves a full-length ORIGINAL audio stream for [videoId] along with the exact matching
     * `User-Agent` of the client that produced it:
     * 1. Audius-native tracks (`audius_*`) -> verified Audius MP3 stream.
     * 2. Official YouTube Music tracks (11-char videoId) in strict fallback order:
     *    1) `ANDROID_VR` (direct playable audio without poToken or JS cipher)
     *    2) `TVHTML5_SIMPLY_EMBEDDED_PLAYER` (with `thirdParty.embedUrl = "https://www.youtube.com/"`)
     *    3) `IOS` (fallback only, with matching iOS User-Agent)
     *    4) `NewPipeExtractor` (final direct audio extractor fallback)
     *    5) Official YouTube WebView fallback (`ytiframe://{videoId}`) if all direct extractors are bot-gated.
     */
    suspend fun resolveAudioStream(
        videoId: String,
        preferredClient: InnertubeClientType? = null,
        validateReachability: Boolean = true,
        fallbackQuery: String? = null,
        directStreamUrl: String? = null,
        excludeClients: Set<InnertubeClientType> = emptySet(),
        timeoutMs: Long? = 8_000L,
    ): StreamResolutionResult = withContext(Dispatchers.IO) {
        val tried = mutableListOf<String>()
        var lastErrorMsg: String? = null

        // Path A: Native Audius tracks
        if (AudiusApiClient.isAudiusTrackId(videoId) || (directStreamUrl != null && directStreamUrl.contains("audius"))) {
            tried += InnertubeClientType.AUDIUS_API.clientName
            val audiusResult = audiusClient.resolvePlayableStream(videoId, directStreamUrl)
            audiusResult.onSuccess { candidate ->
                lastWorkingClientRef.set(InnertubeClientType.AUDIUS_API)
                return@withContext StreamResolutionResult.Success(
                    primary = candidate,
                    resolvedVia = InnertubeClientType.AUDIUS_API.clientName,
                )
            }.onFailure { err ->
                lastErrorMsg = err.message
                Timber.e(err, "Audius stream failed for %s: %s", videoId, err.message)
            }
            return@withContext StreamResolutionResult.Unavailable(
                mediaId = videoId,
                reason = lastErrorMsg ?: "Audius stream unavailable",
                triedClients = tried,
            )
        }

        // Path B: Official YouTube Music / YouTube videoId -> NEVER substitute remixes!
        // Try persisted last-working STATE_READY client FIRST, then ANDROID_VR -> TVHTML5 -> NEWPIPE -> IOS,
        // automatically skipping any client that hit HTTP 403 (such as IOS).
        val cleanYtId = PoTokenAndSignatureEngine.normalizeMediaId(videoId)
        if (AudiusApiClient.isLikelyYouTubeVideoId(cleanYtId)) {
            if (preferredStreamerMode == "YOUTUBE_IFRAME" && timeoutMs != null) {
                lastWorkingClientRef.set(InnertubeClientType.YOUTUBE_IFRAME)
                return@withContext StreamResolutionResult.YouTubeIFrameFallback(
                    videoId = cleanYtId,
                    reason = "Tuned to YouTube IFrame (Fast Web Mode)",
                )
            }

            val mappedPreferredClient = when (preferredStreamerMode) {
                "ANDROID_VR" -> InnertubeClientType.ANDROID_VR
                "TVHTML5" -> InnertubeClientType.TVHTML5_SIMPLY_EMBEDDED_PLAYER
                "NEWPIPE" -> InnertubeClientType.NEWPIPE_EXTRACTOR
                "IOS" -> InnertubeClientType.IOS
                else -> preferredClient
            }

            val resolveDirect: suspend () -> StreamResolutionResult.Success? = {
                val poBundle = runCatching { poTokenEngine.getOrFetchPoTokenBundle() }.getOrNull()
                val clientOrder = buildDirectClientOrder(
                    preferredClient = mappedPreferredClient,
                    excludeClients = excludeClients,
                )

                var found: StreamResolutionResult.Success? = null
                for (clientType in clientOrder) {
                    tried += clientType.clientName
                    val perClientTimeoutMs = if (timeoutMs != null) {
                        if (clientType == InnertubeClientType.NEWPIPE_EXTRACTOR) 5_000L else 3_000L
                    } else {
                        null
                    }
                    val attempt: suspend () -> StreamSourceCandidate? = {
                        if (clientType == InnertubeClientType.NEWPIPE_EXTRACTOR) {
                            newPipeFallback.extractBestAudioStream(
                                videoId = cleanYtId,
                                poTokenEngine = poTokenEngine,
                                validateReachability = validateReachability,
                            )?.takeUnless { it.streamUrl in failedStreamUrls }
                        } else {
                            tryResolveDirectYouTubeAudio(
                                videoId = cleanYtId,
                                clientType = clientType,
                                visitorData = poBundle?.visitorData,
                                poToken = poBundle?.poToken,
                                validateReachability = validateReachability,
                            )
                        }
                    }
                    val direct = if (perClientTimeoutMs != null) {
                        withTimeoutOrNull(perClientTimeoutMs) { attempt() }
                    } else {
                        attempt()
                    }
                    if (direct != null) {
                        Timber.i(
                            "Resolved direct original audio via %s (%d kbps, UA=%s) for %s",
                            clientType.clientName,
                            direct.bitrateBps / 1000,
                            direct.userAgent.take(40),
                            cleanYtId,
                        )
                        found = StreamResolutionResult.Success(
                            primary = direct,
                            resolvedVia = clientType.clientName,
                        )
                        break
                    }
                }
                found
            }

            val fastDirect = if (timeoutMs != null) {
                withTimeoutOrNull(timeoutMs) { resolveDirect() }
            } else {
                resolveDirect()
            }
            if (fastDirect != null) {
                return@withContext fastDirect
            }

            // Optional Omada/Piped fallback when omadaBaseUrl is configured
            if (fallbackResolver != null) {
                tried += "OMADA"
                val omadaCandidate = fallbackResolver.resolveStreamViaOmada(cleanYtId)
                    ?.takeUnless { it.streamUrl in failedStreamUrls }
                if (omadaCandidate != null) {
                    val reachable = !validateReachability ||
                        poTokenEngine.validateStreamReachable(omadaCandidate.streamUrl, omadaCandidate.userAgent)
                    if (reachable) {
                        val enriched = omadaCandidate.copy(
                            expiresAtEpochMs = parseStreamExpireEpochMs(
                                omadaCandidate.streamUrl,
                                fallbackTtlMs = 4L * 60L * 60L * 1000L,
                            ),
                        )
                        Timber.i("Resolved direct audio via Omada (%d kbps) for %s", enriched.bitrateBps / 1000, cleanYtId)
                        return@withContext StreamResolutionResult.Success(
                            primary = enriched,
                            resolvedVia = "OMADA",
                        )
                    }
                }
            }

            // Last-resort official YouTube WebView player when all direct extractors are bot-gated
            tried += InnertubeClientType.YOUTUBE_IFRAME.clientName
            val embeddableId = if (isYouTubeOEmbedAvailable(cleanYtId)) {
                cleanYtId
            } else {
                val alt = if (!fallbackQuery.isNullOrBlank()) {
                    findEmbeddableAlternateVideoId(
                        title = fallbackQuery,
                        artist = "",
                        excludeIds = setOf(cleanYtId),
                    )
                } else {
                    null
                }
                alt ?: cleanYtId
            }

            lastWorkingClientRef.set(InnertubeClientType.YOUTUBE_IFRAME)
            Timber.i(
                "All direct clients (%s) unavailable for %s; routing to official YouTube WebView (videoId=%s)",
                tried.joinToString(),
                cleanYtId,
                embeddableId,
            )
            return@withContext StreamResolutionResult.YouTubeIFrameFallback(
                videoId = embeddableId,
                reason = "Playing original official audio via YouTube Player",
            )
        }

        // Path C: Unknown non-YouTube external ID -> search YouTube Music for the original official track
        // Filter out unintended remix/cover/live/karaoke/slowed/sped-up versions unless explicitly requested.
        if (!fallbackQuery.isNullOrBlank()) {
            tried += "YTM_ORIGINAL_LOOKUP"
            val match = search(fallbackQuery, SearchFilter.SONGS).tracks.firstOrNull { candidate ->
                AudiusApiClient.isLikelyYouTubeVideoId(candidate.mediaId) &&
                    !isUnintendedVariantTitle(candidate.title, fallbackQuery)
            }
            if (match != null) {
                return@withContext resolveAudioStream(
                    videoId = match.mediaId,
                    preferredClient = preferredClient,
                    validateReachability = validateReachability,
                    fallbackQuery = null,
                    directStreamUrl = null,
                )
            }
        }

        StreamResolutionResult.Unavailable(
            mediaId = videoId,
            reason = lastErrorMsg ?: "Unable to resolve original audio stream for $videoId",
            triedClients = tried,
        )
    }

    /**
     * Finds an official, verified-embeddable alternate YouTube videoId for the exact same song
     * whenever a specific videoId returns YouTube IFrame Error 101/150/152 (embedding disabled by label).
     */
    suspend fun findEmbeddableAlternateVideoId(
        title: String,
        artist: String,
        excludeIds: Set<String> = emptySet(),
    ): String? = withContext(Dispatchers.IO) {
        val queries = listOf(
            "$title $artist official audio".trim(),
            "$title $artist".trim(),
        ).distinct().filter { it.isNotBlank() }

        for (q in queries) {
            val payload = JSONObject().apply {
                put("query", q)
                put("context", buildWebRemixContext())
            }
            val (_, root) = postYtmJson("search", payload)
            if (root != null) {
                val parsed = InnertubeJsonParser.parseSearchResult(q, root)
                for (candidate in parsed.tracks.take(8)) {
                    val cid = PoTokenAndSignatureEngine.normalizeMediaId(candidate.mediaId)
                    if (cid in excludeIds) continue
                    if (!AudiusApiClient.isLikelyYouTubeVideoId(cid)) continue
                    if (isYouTubeOEmbedAvailable(cid)) {
                        Timber.i("Found embeddable official alternate %s for '%s'", cid, q)
                        return@withContext cid
                    }
                }
            }
        }
        null
    }

    fun isYouTubeOEmbedAvailable(videoId: String): Boolean {
        return try {
            val req = Request.Builder()
                .url("https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$videoId&format=json")
                .header("User-Agent", WEB_USER_AGENT)
                .get()
                .build()
            httpClient.newCall(req).execute().use { it.code == 200 }
        } catch (_: Throwable) {
            // Do not block playback on transient oembed probe failure
            true
        }
    }

    internal fun buildPlayerRequestSpec(
        videoId: String,
        clientType: InnertubeClientType,
        visitorData: String?,
    ): PlayerRequestSpec {
        val (endpoint, ua, clientJson, clientNameHeader, thirdPartyJson) = when (clientType) {
            InnertubeClientType.ANDROID_VR -> Quint(
                "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                ANDROID_VR_USER_AGENT,
                JSONObject().apply {
                    put("clientName", "ANDROID_VR")
                    put("clientVersion", "1.65.10")
                    put("deviceMake", "Oculus")
                    put("deviceModel", "Quest 3")
                    put("osName", "Android")
                    put("osVersion", "12L")
                    put("androidSdkVersion", 32)
                    put("userAgent", ANDROID_VR_USER_AGENT)
                    put("hl", "en")
                    put("gl", "US")
                    if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
                },
                "28",
                null,
            )
            InnertubeClientType.TVHTML5_SIMPLY_EMBEDDED_PLAYER -> Quint(
                "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                TVHTML5_USER_AGENT,
                JSONObject().apply {
                    put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER")
                    put("clientVersion", "2.0")
                    put("hl", "en")
                    put("gl", "US")
                    if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
                },
                "85",
                JSONObject().apply {
                    put("embedUrl", "https://www.youtube.com/")
                },
            )
            InnertubeClientType.IOS -> Quint(
                "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                IOS_USER_AGENT,
                JSONObject().apply {
                    put("clientName", "IOS")
                    put("clientVersion", "21.26.4")
                    put("deviceMake", "Apple")
                    put("deviceModel", "iPhone16,2")
                    put("osName", "iPhone")
                    put("osVersion", "18.3.2.22D82")
                    put("userAgent", IOS_USER_AGENT)
                    put("hl", "en")
                    put("gl", "US")
                    if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
                },
                "5",
                null,
            )
            else -> Quint(
                "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                ANDROID_MUSIC_USER_AGENT,
                JSONObject().apply {
                    put("clientName", "ANDROID_MUSIC")
                    put("clientVersion", "8.05.51")
                    put("androidSdkVersion", 34)
                    put("hl", "en")
                    put("gl", "US")
                    if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
                },
                "21",
                null,
            )
        }

        val contextJson = JSONObject().apply {
            put("client", clientJson)
            if (thirdPartyJson != null) {
                put("thirdParty", thirdPartyJson)
            }
        }
        val payload = JSONObject().apply {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put("context", contextJson)
        }
        return PlayerRequestSpec(
            endpoint = endpoint,
            userAgent = ua,
            clientNameHeader = clientNameHeader,
            clientVersionHeader = clientType.clientVersion,
            payload = payload,
        )
    }

    private suspend fun tryResolveDirectYouTubeAudio(
        videoId: String,
        clientType: InnertubeClientType,
        visitorData: String?,
        poToken: String?,
        validateReachability: Boolean,
    ): StreamSourceCandidate? {
        return try {
            val spec = buildPlayerRequestSpec(videoId, clientType, visitorData)
            val reqBuilder = Request.Builder()
                .url(spec.endpoint)
                .header("User-Agent", spec.userAgent)
                .header("X-YouTube-Client-Name", spec.clientNameHeader)
                .header("X-YouTube-Client-Version", spec.clientVersionHeader)
                .post(spec.payload.toString().toRequestBody(JSON_MEDIA_TYPE))

            if (!visitorData.isNullOrBlank()) {
                reqBuilder.header("X-Goog-Visitor-Id", visitorData)
            }
            val session = activeSessionRef.get()
            if (!session.cookieHeader.isNullOrBlank() && !session.isUserLoggedOut) {
                reqBuilder.header("Cookie", session.cookieHeader)
                poTokenEngine.buildSapisidAuthorizationHeader(session.cookieHeader)?.let {
                    reqBuilder.header("Authorization", it)
                }
            }

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Timber.w("Direct /player (%s) returned HTTP %d for %s", clientType.clientName, resp.code, videoId)
                    if (resp.code == 403) {
                        markClientFailedWith403(clientType)
                    }
                    return null
                }
                val root = JSONObject(resp.body?.string().orEmpty())
                val playability = root.optJSONObject("playabilityStatus")
                val status = playability?.optString("status")
                if (status != "OK") {
                    Timber.w(
                        "Direct /player (%s) playability=%s (%s) for %s",
                        clientType.clientName,
                        status,
                        playability?.optString("reason"),
                        videoId,
                    )
                    if (status == "LOGIN_REQUIRED") {
                        loginRequiredCooldownUntilMs[clientType] =
                            System.currentTimeMillis() + LOGIN_REQUIRED_COOLDOWN_MS
                        if (preferredDirectClientRef.get() == clientType) {
                            preferredDirectClientRef.set(null)
                        }
                    }
                    return null
                }

                val adaptive = root.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return null
                val candidates = mutableListOf<StreamSourceCandidate>()
                for (i in 0 until adaptive.length()) {
                    val fmt = adaptive.optJSONObject(i) ?: continue
                    val mime = fmt.optString("mimeType")
                    if (!mime.startsWith("audio/")) continue
                    val streamUrl = poTokenEngine.extractPlayableUrl(fmt, poToken) ?: continue
                    val bitrate = fmt.optInt("bitrate", fmt.optInt("averageBitrate", 128_000))
                    candidates += StreamSourceCandidate(
                        mediaId = videoId,
                        streamUrl = streamUrl,
                        mimeType = mime.substringBefore(';'),
                        bitrateBps = bitrate,
                        clientType = clientType,
                        expiresAtEpochMs = parseStreamExpireEpochMs(streamUrl),
                        userAgent = spec.userAgent,
                    )
                }
                // Order audio candidates: Data Saver prefers <= 96 kbps streams; standard prefers highest bitrate
                var saw403Probe = false
                for (candidate in orderAudioCandidates(candidates, preferLowBitrate = dataSaverMode)) {
                    if (candidate.streamUrl in failedStreamUrls) continue
                    if (!validateReachability) {
                        return candidate
                    }
                    val probeCode = poTokenEngine.probeStreamStatusCode(candidate.streamUrl, spec.userAgent)
                    if (probeCode == 200 || probeCode == 206) {
                        return candidate
                    }
                    if (probeCode == 403) {
                        saw403Probe = true
                        markStreamUrlFailed(candidate.streamUrl)
                    }
                }
                if (saw403Probe) {
                    markClientFailedWith403(clientType)
                }
                Timber.w("All audio formats from %s failed reachability probe for %s", clientType.clientName, videoId)
                null
            }
        } catch (t: Throwable) {
            Timber.d(t, "Direct YouTube /player (%s) unavailable for %s", clientType.clientName, videoId)
            null
        }
    }

    internal fun parseStreamExpireEpochMs(
        streamUrl: String,
        fallbackTtlMs: Long = 5L * 60L * 60L * 1000L,
    ): Long {
        val expireSec = EXPIRE_PARAM_REGEX.find(streamUrl)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (expireSec != null && expireSec > 1_000_000_000L) {
            val epochMs = expireSec * 1000L
            if (epochMs > System.currentTimeMillis() - 60_000L) {
                return epochMs
            }
        }
        return System.currentTimeMillis() + fallbackTtlMs
    }

    internal fun isUnintendedVariantTitle(title: String, query: String): Boolean {
        val lowerTitle = title.lowercase()
        val lowerQuery = query.lowercase()
        return VARIANT_PATTERNS.any { (pattern, queryCheck) ->
            pattern.containsMatchIn(lowerTitle) && !queryCheck.containsMatchIn(lowerQuery)
        }
    }

    internal suspend fun postAuthenticatedBrowse(
        browseId: String,
        session: InnertubeSessionContext,
    ): Pair<Int, JSONObject?> = withContext(Dispatchers.IO) {
        if (session.cookieHeader.isNullOrBlank() || session.isUserLoggedOut) {
            return@withContext 401 to null
        }
        val payload = JSONObject().apply {
            put("browseId", browseId)
            put("context", buildWebRemixContext())
        }
        postYtmJson("browse", payload, sessionOverride = session)
    }

    private fun buildWebRemixContext(): JSONObject = JSONObject().apply {
        put(
            "client",
            JSONObject().apply {
                put("clientName", InnertubeClientType.WEB_REMIX.clientName)
                put("clientVersion", InnertubeClientType.WEB_REMIX.clientVersion)
                put("hl", "en")
                put("gl", "US")
            },
        )
    }

    private fun postYtmJson(
        endpoint: String,
        payload: JSONObject,
        sessionOverride: InnertubeSessionContext? = null,
    ): Pair<Int, JSONObject?> {
        val url = "https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false"
        return try {
            val session = sessionOverride ?: activeSessionRef.get()
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("User-Agent", WEB_USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", InnertubeClientType.WEB_REMIX.clientVersion)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))

            if (!session.cookieHeader.isNullOrBlank() && !session.isUserLoggedOut) {
                reqBuilder.header("Cookie", session.cookieHeader)
                reqBuilder.header("X-Goog-AuthUser", session.authUser)
                session.pageId?.takeIf { it.isNotBlank() }?.let {
                    reqBuilder.header("X-Goog-PageId", it)
                }
                poTokenEngine.buildSapisidAuthorizationHeader(session.cookieHeader)?.let {
                    reqBuilder.header("Authorization", it)
                }
            }

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful && body.startsWith("{")) {
                    resp.code to JSONObject(body)
                } else {
                    Timber.w("YTM POST %s returned HTTP %d", endpoint, resp.code)
                    resp.code to null
                }
            }
        } catch (t: Throwable) {
            Timber.e(t, "YTM POST %s failed: %s", endpoint, t.message)
            0 to null
        }
    }

    internal data class PlayerRequestSpec(
        val endpoint: String,
        val userAgent: String,
        val clientNameHeader: String,
        val clientVersionHeader: String,
        val payload: JSONObject,
    )

    private data class Quint<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E,
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val ANDROID_VR_USER_AGENT =
            "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        const val TVHTML5_USER_AGENT =
            "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/25.lts.30.1034943-gold (unlike Gecko), Unknown_TV_Unknown_0/Unknown (Unknown, Unknown)"
        const val IOS_USER_AGENT =
            "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
        const val ANDROID_MUSIC_USER_AGENT =
            "com.google.android.apps.youtube.music/8.05.51 (Linux; U; Android 14) gzip"
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        private val EXPIRE_PARAM_REGEX = Regex("[?&]expire=(\\d+)")
        private const val LOGIN_REQUIRED_COOLDOWN_MS = 10L * 60L * 1000L
        private const val CLIENT_403_SKIP_THRESHOLD = 3
        private const val CLIENT_403_COOLDOWN_MS = 2L * 60L * 1000L
        private val VARIANT_PATTERNS: List<Pair<Regex, Regex>> = listOf(
            Regex("\\bremix\\b") to Regex("\\bremix\\b"),
            Regex("\\bcover\\b") to Regex("\\bcover\\b"),
            Regex("\\blive\\b") to Regex("\\blive\\b"),
            Regex("\\bkaraoke\\b") to Regex("\\bkaraoke\\b"),
            Regex("\\bslowed\\b") to Regex("\\bslowed\\b"),
            Regex("\\bsped[\\s-]*up\\b") to Regex("\\bsped[\\s-]*up\\b"),
        )
        internal fun orderAudioCandidates(
            candidates: List<StreamSourceCandidate>,
            preferLowBitrate: Boolean,
        ): List<StreamSourceCandidate> {
            if (!preferLowBitrate) {
                return candidates.sortedByDescending { it.bitrateBps }
            }
            // Data Saver: prefer efficient 48-96 kbps streams first, then any remaining ascending by bitrate
            val sweetSpot = candidates.filter { it.bitrateBps in 40_000..96_000 }.sortedBy { it.bitrateBps }
            val remaining = candidates.filterNot { it in sweetSpot }.sortedBy { it.bitrateBps }
            return sweetSpot + remaining
        }
    }
}
