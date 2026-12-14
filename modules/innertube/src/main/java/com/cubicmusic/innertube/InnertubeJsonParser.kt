package com.cubicmusic.innertube

import org.json.JSONArray
import org.json.JSONObject

/**
 * Resilient JSON parser for YouTube Music Innertube v1 responses across search,
 * suggestions, home quick picks, moods & genres, artist/album/playlist browse, related tracks, and comments.
 */
internal object InnertubeJsonParser {

    fun parseSearchSuggestions(root: JSONObject): List<SearchSuggestion> {
        val out = mutableListOf<SearchSuggestion>()
        val contents = root.optJSONArray("contents") ?: return emptyList()
        for (i in 0 until contents.length()) {
            val section = contents.optJSONObject(i)
                ?.optJSONObject("searchSuggestionsSectionRenderer")
                ?.optJSONArray("contents") ?: continue
            for (j in 0 until section.length()) {
                val item = section.optJSONObject(j) ?: continue
                val sug = item.optJSONObject("searchSuggestionRenderer")
                val hist = item.optJSONObject("historySuggestionRenderer")
                val renderer = sug ?: hist
                if (renderer != null) {
                    val text = extractRunsText(renderer.optJSONObject("suggestion"))
                        .ifBlank {
                            renderer.optJSONObject("navigationEndpoint")
                                ?.optJSONObject("searchEndpoint")
                                ?.optString("query")
                                .orEmpty()
                        }
                        .trim()
                    if (text.isNotEmpty()) {
                        out += SearchSuggestion(text = text, isHistory = hist != null)
                    }
                } else {
                    // YouTube Music sometimes returns rich entity rows inside suggestions
                    val rich = item.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                    val flex0 = rich.optJSONArray("flexColumns")?.optJSONObject(0)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")
                    val title = extractRunsText(flex0).trim()
                    if (title.isNotEmpty()) {
                        out += SearchSuggestion(text = title, isHistory = false)
                    }
                }
            }
        }
        return out.distinctBy { it.text.lowercase() }
    }

    fun parseSearchResult(query: String, root: JSONObject): InnertubeSearchResult {
        val tracks = mutableListOf<InnertubeTrack>()
        val albums = mutableListOf<InnertubeAlbumSummary>()
        val artists = mutableListOf<InnertubeArtistSummary>()
        val playlists = mutableListOf<InnertubePlaylistSummary>()

        // Check musicCardShelfRenderer top result (could be Song, Artist, Album, or Playlist)
        val cardShelves = collectAllObjectsNamed(root, "musicCardShelfRenderer")
        for (card in cardShelves) {
            val title = extractRunsText(card.optJSONObject("title")).trim()
            if (title.isEmpty()) continue
            val subtitleParts = extractSubtitleSegments(card.optJSONObject("subtitle"))
            val thumb = extractBestThumbnail(card.optJSONObject("thumbnail"))
            val onTap = card.optJSONObject("onTap")
            val videoId = onTap?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { it.isNotBlank() }
                ?: card.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
                    ?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
                    ?.optString("videoId")?.takeIf { it.isNotBlank() }

            if (videoId != null) {
                val durationMs = subtitleParts.firstOrNull { looksLikeDuration(it) }?.let(::parseDurationTextToMs) ?: 0L
                val artistPart = subtitleParts.firstOrNull { !looksLikeTypeTag(it) && !looksLikeDuration(it) && !looksLikePlaysOrViews(it) }
                    ?: "Unknown Artist"
                tracks += InnertubeTrack(
                    mediaId = PoTokenAndSignatureEngine.normalizeMediaId(videoId),
                    title = title,
                    artists = splitArtists(artistPart),
                    durationMs = durationMs,
                    thumbnailUrl = thumb,
                )
            } else {
                val browseId = onTap?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { it.isNotBlank() }
                    ?: card.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
                        ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                        ?.optString("browseId")?.takeIf { it.isNotBlank() }
                if (browseId != null) {
                    routeBrowseEntity(browseId, title, subtitleParts, thumb, albums, artists, playlists)
                }
            }
        }

        val listItems = collectAllObjectsNamed(root, "musicResponsiveListItemRenderer")
        for (item in listItems) {
            parseResponsiveListItem(item, tracks, albums, artists, playlists)
        }

        return InnertubeSearchResult(
            query = query,
            tracks = tracks.distinctBy { it.mediaId },
            albums = albums.distinctBy { it.browseId },
            artists = artists.distinctBy { it.browseId },
            playlists = playlists.distinctBy { it.browseId },
        )
    }

    fun parseHomeFeed(root: JSONObject): InnertubeHomeFeed {
        val sections = mutableListOf<InnertubeHomeSection>()
        val quickPicks = mutableListOf<InnertubeTrack>()

        val carousels = collectAllObjectsNamed(root, "musicCarouselShelfRenderer")
        for (carousel in carousels) {
            val title = extractRunsText(
                carousel.optJSONObject("header")
                    ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                    ?.optJSONObject("title"),
            ).ifBlank { "Recommended" }

            val sectionTracks = mutableListOf<InnertubeTrack>()
            val sectionAlbums = mutableListOf<InnertubeAlbumSummary>()
            val sectionPlaylists = mutableListOf<InnertubePlaylistSummary>()
            val dummyArtists = mutableListOf<InnertubeArtistSummary>()

            val contents = carousel.optJSONArray("contents") ?: continue
            for (i in 0 until contents.length()) {
                val entry = contents.optJSONObject(i) ?: continue
                entry.optJSONObject("musicResponsiveListItemRenderer")?.let {
                    parseResponsiveListItem(it, sectionTracks, sectionAlbums, dummyArtists, sectionPlaylists)
                }
                entry.optJSONObject("musicTwoRowItemRenderer")?.let {
                    parseTwoRowItem(it, sectionTracks, sectionAlbums, sectionPlaylists)
                }
            }

            if (title.contains("quick pick", ignoreCase = true) ||
                title.contains("trending", ignoreCase = true) ||
                title.contains("hit", ignoreCase = true) ||
                (quickPicks.size < 16 && sectionTracks.isNotEmpty())
            ) {
                quickPicks.addAll(sectionTracks)
            }
            if (sectionTracks.isNotEmpty() || sectionAlbums.isNotEmpty() || sectionPlaylists.isNotEmpty()) {
                sections += InnertubeHomeSection(
                    title = title,
                    tracks = sectionTracks.distinctBy { it.mediaId },
                    albums = sectionAlbums.distinctBy { it.browseId },
                    playlists = sectionPlaylists.distinctBy { it.browseId },
                )
            }
        }

        // Also scan any top-level musicShelfRenderer / musicResponsiveListItemRenderer tracks on Home
        if (quickPicks.size < 12) {
            val extraTracks = mutableListOf<InnertubeTrack>()
            val dummyAlbums = mutableListOf<InnertubeAlbumSummary>()
            val dummyArtists = mutableListOf<InnertubeArtistSummary>()
            val dummyPlaylists = mutableListOf<InnertubePlaylistSummary>()
            for (item in collectAllObjectsNamed(root, "musicResponsiveListItemRenderer")) {
                parseResponsiveListItem(item, extraTracks, dummyAlbums, dummyArtists, dummyPlaylists)
            }
            quickPicks.addAll(extraTracks)
        }

        return InnertubeHomeFeed(
            quickPicks = quickPicks.distinctBy { it.mediaId },
            sections = sections,
        )
    }

    fun parseMoodsAndGenres(root: JSONObject): List<InnertubeMoodGenre> {
        val buttons = collectAllObjectsNamed(root, "musicNavigationButtonRenderer")
        val out = mutableListOf<InnertubeMoodGenre>()
        for (btn in buttons) {
            val title = extractRunsText(btn.optJSONObject("buttonText")).trim()
            val browse = btn.optJSONObject("clickCommand")?.optJSONObject("browseEndpoint") ?: continue
            val browseId = browse.optString("browseId").takeIf { it.isNotBlank() } ?: continue
            val params = browse.optString("params").takeIf { it.isNotBlank() }
            val color = btn.optJSONObject("solid")?.optLong("leftStripeColor", 0xFF38BDF8) ?: 0xFF38BDF8
            if (title.isNotEmpty()) {
                out += InnertubeMoodGenre(
                    title = title,
                    browseId = browseId,
                    params = params,
                    accentColorHex = color,
                )
            }
        }
        return out.distinctBy { "${it.title}_${it.params}" }
    }

    fun parseMoodCategoryResult(root: JSONObject): Pair<List<InnertubeTrack>, List<InnertubePlaylistSummary>> {
        val tracks = mutableListOf<InnertubeTrack>()
        val albums = mutableListOf<InnertubeAlbumSummary>()
        val artists = mutableListOf<InnertubeArtistSummary>()
        val playlists = mutableListOf<InnertubePlaylistSummary>()

        for (item in collectAllObjectsNamed(root, "musicResponsiveListItemRenderer")) {
            parseResponsiveListItem(item, tracks, albums, artists, playlists)
        }
        for (item in collectAllObjectsNamed(root, "musicTwoRowItemRenderer")) {
            parseTwoRowItem(item, tracks, albums, playlists)
        }
        return tracks.distinctBy { it.mediaId } to playlists.distinctBy { it.browseId }
    }

    fun parseArtistPage(browseId: String, root: JSONObject): InnertubeArtistPage {
        val name = parseHeaderTitle(root)
        val desc = parseHeaderSubtitle(root).takeIf { it.isNotBlank() }
        val thumb = parseHeaderThumbnail(root)

        val tracks = mutableListOf<InnertubeTrack>()
        val albums = mutableListOf<InnertubeAlbumSummary>()
        val artists = mutableListOf<InnertubeArtistSummary>()
        val playlists = mutableListOf<InnertubePlaylistSummary>()

        for (item in collectAllObjectsNamed(root, "musicResponsiveListItemRenderer")) {
            parseResponsiveListItem(item, tracks, albums, artists, playlists, defaultArtist = name)
        }
        for (item in collectAllObjectsNamed(root, "musicTwoRowItemRenderer")) {
            parseTwoRowItem(item, tracks, albums, playlists)
        }

        val subText = collectAllObjectsNamed(root, "subscribeButtonRenderer")
            .firstOrNull()
            ?.let { extractRunsText(it.optJSONObject("subscriberCountText")).ifBlank { extractRunsText(it.optJSONObject("shortSubscriberCountText")) } }
            ?.takeIf { it.isNotBlank() }

        return InnertubeArtistPage(
            browseId = browseId,
            name = name,
            description = desc,
            subscriberCountText = subText,
            thumbnailUrl = thumb,
            topSongs = tracks.distinctBy { it.mediaId },
            albums = albums.distinctBy { it.browseId },
        )
    }

    fun parseAlbumPage(browseId: String, root: JSONObject): InnertubeAlbumPage {
        val title = parseHeaderTitle(root)
        val subtitleParts = parseHeaderSubtitle(root).split("•").map { it.trim() }.filter { it.isNotEmpty() }
        val artist = subtitleParts.firstOrNull { !looksLikeTypeTag(it) && !it.matches(Regex("\\d{4}")) }
            ?: collectAllObjectsNamed(root, "straplineTextOne").firstOrNull()?.let(::extractRunsText)?.takeIf { it.isNotBlank() }
            ?: "Unknown Artist"
        val year = subtitleParts.firstOrNull { it.matches(Regex("\\d{4}")) }
        val thumb = parseHeaderThumbnail(root)

        val tracks = mutableListOf<InnertubeTrack>()
        val albums = mutableListOf<InnertubeAlbumSummary>()
        val artists = mutableListOf<InnertubeArtistSummary>()
        val playlists = mutableListOf<InnertubePlaylistSummary>()

        for (item in collectAllObjectsNamed(root, "musicResponsiveListItemRenderer")) {
            parseResponsiveListItem(
                item = item,
                tracks = tracks,
                albums = albums,
                artists = artists,
                playlists = playlists,
                defaultArtist = artist,
                defaultAlbum = title,
                defaultThumb = thumb,
            )
        }

        return InnertubeAlbumPage(
            browseId = browseId,
            title = title,
            artist = artist,
            year = year,
            thumbnailUrl = thumb,
            tracks = tracks.distinctBy { it.mediaId },
        )
    }

    fun parsePlaylistPage(browseId: String, root: JSONObject): InnertubePlaylistPage {
        val title = parseHeaderTitle(root)
        val subtitle = parseHeaderSubtitle(root)
        val author = subtitle.split("•").map { it.trim() }
            .firstOrNull { !looksLikeTypeTag(it) && it.isNotEmpty() }
            ?: "YouTube Music"
        val thumb = parseHeaderThumbnail(root)

        val tracks = mutableListOf<InnertubeTrack>()
        val albums = mutableListOf<InnertubeAlbumSummary>()
        val artists = mutableListOf<InnertubeArtistSummary>()
        val playlists = mutableListOf<InnertubePlaylistSummary>()

        for (item in collectAllObjectsNamed(root, "musicResponsiveListItemRenderer")) {
            parseResponsiveListItem(item, tracks, albums, artists, playlists, defaultAlbum = title, defaultThumb = thumb)
        }

        return InnertubePlaylistPage(
            browseId = browseId,
            title = title,
            author = author,
            thumbnailUrl = thumb,
            tracks = tracks.distinctBy { it.mediaId },
        )
    }

    fun parseRelatedTracks(root: JSONObject): List<InnertubeTrack> {
        val panelItems = collectAllObjectsNamed(root, "playlistPanelVideoRenderer")
        val out = mutableListOf<InnertubeTrack>()
        for (item in panelItems) {
            val videoId = item.optString("videoId").takeIf { it.isNotBlank() } ?: continue
            val title = extractRunsText(item.optJSONObject("title")).ifBlank { continue }
            val byline = extractRunsText(item.optJSONObject("longBylineText"))
                .ifBlank { extractRunsText(item.optJSONObject("shortBylineText")) }
            val durationText = extractRunsText(item.optJSONObject("lengthText"))
            val thumb = extractBestThumbnail(item.optJSONObject("thumbnail"))
            out += InnertubeTrack(
                mediaId = PoTokenAndSignatureEngine.normalizeMediaId(videoId),
                title = title,
                artists = splitArtists(byline),
                durationMs = parseDurationTextToMs(durationText),
                thumbnailUrl = thumb,
            )
        }
        return out.distinctBy { it.mediaId }
    }

    fun parsePlaylistOrAlbumTracks(root: JSONObject): List<InnertubeTrack> {
        val tracks = mutableListOf<InnertubeTrack>()
        val albums = mutableListOf<InnertubeAlbumSummary>()
        val artists = mutableListOf<InnertubeArtistSummary>()
        val playlists = mutableListOf<InnertubePlaylistSummary>()
        val listItems = collectAllObjectsNamed(root, "musicResponsiveListItemRenderer")
        for (item in listItems) {
            parseResponsiveListItem(item, tracks, albums, artists, playlists)
        }
        return tracks.distinctBy { it.mediaId }
    }

    fun parseHeaderTitle(root: JSONObject): String {
        val detail = collectAllObjectsNamed(root, "musicDetailHeaderRenderer").firstOrNull()
        val responsive = collectAllObjectsNamed(root, "musicResponsiveHeaderRenderer").firstOrNull()
        val immersive = collectAllObjectsNamed(root, "musicImmersiveHeaderRenderer").firstOrNull()
        val header = detail ?: responsive ?: immersive ?: return "YouTube Music"
        return extractRunsText(header.optJSONObject("title")).ifBlank { "YouTube Music" }
    }

    fun parseHeaderSubtitle(root: JSONObject): String {
        val detail = collectAllObjectsNamed(root, "musicDetailHeaderRenderer").firstOrNull()
        val responsive = collectAllObjectsNamed(root, "musicResponsiveHeaderRenderer").firstOrNull()
        val immersive = collectAllObjectsNamed(root, "musicImmersiveHeaderRenderer").firstOrNull()
        val header = detail ?: responsive ?: immersive ?: return ""
        val strap = extractRunsText(header.optJSONObject("straplineTextOne"))
        val sub = extractRunsText(header.optJSONObject("subtitle"))
        val desc = extractRunsText(header.optJSONObject("description"))
        return listOf(strap, sub, desc).firstOrNull { it.isNotBlank() }.orEmpty()
    }

    fun parseHeaderThumbnail(root: JSONObject): String? {
        val detail = collectAllObjectsNamed(root, "musicDetailHeaderRenderer").firstOrNull()
        val responsive = collectAllObjectsNamed(root, "musicResponsiveHeaderRenderer").firstOrNull()
        val immersive = collectAllObjectsNamed(root, "musicImmersiveHeaderRenderer").firstOrNull()
        val header = detail ?: responsive ?: immersive ?: return null
        return extractBestThumbnail(header.optJSONObject("thumbnail"))
            ?: extractBestThumbnail(header.optJSONObject("croppedSquareThumbnailRenderer"))
    }

    fun parseCommentsFromNext(root: JSONObject): List<InnertubeComment> {
        val comments = mutableListOf<InnertubeComment>()
        val renderers = collectAllObjectsNamed(root, "commentRenderer")
        for (r in renderers) {
            val id = r.optString("commentId").ifBlank { "it_${comments.size}" }
            val author = extractRunsText(r.optJSONObject("authorText")).ifBlank { "Listener" }
            val text = extractRunsText(r.optJSONObject("contentText")).trim()
            if (text.isEmpty()) continue
            val avatar = extractBestThumbnail(r.optJSONObject("authorThumbnail"))
            val published = extractRunsText(r.optJSONObject("publishedTimeText"))
            val likes = extractRunsText(r.optJSONObject("voteCount")).ifBlank { "0" }
            comments += InnertubeComment(
                commentId = id,
                author = author,
                authorAvatarUrl = avatar,
                text = text,
                publishedTimeText = published,
                likeCountText = likes,
                source = "YouTube",
            )
        }
        return comments
    }

    private fun parseResponsiveListItem(
        item: JSONObject,
        tracks: MutableList<InnertubeTrack>,
        albums: MutableList<InnertubeAlbumSummary>,
        artists: MutableList<InnertubeArtistSummary>,
        playlists: MutableList<InnertubePlaylistSummary>,
        defaultArtist: String? = null,
        defaultAlbum: String? = null,
        defaultThumb: String? = null,
    ) {
        val flexColumns = item.optJSONArray("flexColumns") ?: return
        val col0 = flexColumns.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
        val col1 = flexColumns.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
        val col2 = flexColumns.optJSONObject(2)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")

        val title = extractRunsText(col0).trim()
        if (title.isEmpty()) return

        val subtitleParts = (extractSubtitleSegments(col1) + extractSubtitleSegments(col2)).distinct()
        val fixedCols = item.optJSONArray("fixedColumns")
        val fixedText = fixedCols?.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
            ?.optJSONObject("text")
            ?.let(::extractRunsText)
            ?.trim()
            .orEmpty()

        val thumb = extractBestThumbnail(item.optJSONObject("thumbnail")) ?: defaultThumb

        val videoId = findVideoId(item)
        if (videoId != null) {
            val durationMs = parseDurationTextToMs(fixedText).takeIf { it > 0L }
                ?: subtitleParts.lastOrNull { looksLikeDuration(it) }?.let(::parseDurationTextToMs)
                ?: 0L
            val cleanSegments = subtitleParts.filter {
                !looksLikeTypeTag(it) && !looksLikeDuration(it) && !looksLikePlaysOrViews(it)
            }
            val artistPart = cleanSegments.firstOrNull() ?: defaultArtist ?: "Unknown Artist"
            val albumPart = cleanSegments.drop(1).firstOrNull() ?: defaultAlbum
            tracks += InnertubeTrack(
                mediaId = PoTokenAndSignatureEngine.normalizeMediaId(videoId),
                title = title,
                artists = splitArtists(artistPart),
                album = albumPart,
                durationMs = durationMs,
                thumbnailUrl = thumb,
            )
            return
        }

        val browseId = item.optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")
            ?.optString("browseId")
            ?.takeIf { it.isNotBlank() } ?: return

        routeBrowseEntity(browseId, title, subtitleParts, thumb, albums, artists, playlists)
    }

    private fun routeBrowseEntity(
        browseId: String,
        title: String,
        subtitleParts: List<String>,
        thumb: String?,
        albums: MutableList<InnertubeAlbumSummary>,
        artists: MutableList<InnertubeArtistSummary>,
        playlists: MutableList<InnertubePlaylistSummary>,
    ) {
        when {
            browseId.startsWith("MPRE") || browseId.startsWith("OLAK") -> {
                albums += InnertubeAlbumSummary(
                    browseId = browseId,
                    title = title,
                    artist = subtitleParts.firstOrNull { !looksLikeTypeTag(it) && !it.matches(Regex("\\d{4}")) }
                        ?: "Unknown Artist",
                    year = subtitleParts.lastOrNull { it.matches(Regex("\\d{4}")) },
                    thumbnailUrl = thumb,
                )
            }
            browseId.startsWith("UC") -> {
                artists += InnertubeArtistSummary(
                    browseId = browseId,
                    name = title,
                    subscribers = subtitleParts.lastOrNull { !looksLikeTypeTag(it) },
                    thumbnailUrl = thumb,
                )
            }
            browseId.startsWith("VL") || browseId.startsWith("PL") || browseId.startsWith("RD") -> {
                playlists += InnertubePlaylistSummary(
                    browseId = browseId,
                    title = title,
                    author = subtitleParts.firstOrNull { !looksLikeTypeTag(it) } ?: "YouTube Music",
                    trackCountText = subtitleParts.lastOrNull { !looksLikeTypeTag(it) },
                    thumbnailUrl = thumb,
                )
            }
        }
    }

    private fun parseTwoRowItem(
        item: JSONObject,
        tracks: MutableList<InnertubeTrack>,
        albums: MutableList<InnertubeAlbumSummary>,
        playlists: MutableList<InnertubePlaylistSummary>,
    ) {
        val title = extractRunsText(item.optJSONObject("title")).trim()
        if (title.isEmpty()) return
        val subtitle = extractRunsText(item.optJSONObject("subtitle"))
        val thumb = extractBestThumbnail(item.optJSONObject("thumbnailRenderer"))
        val nav = item.optJSONObject("navigationEndpoint")
        val overlayWatchId = item.optJSONObject("thumbnailOverlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")
            ?.takeIf { it.isNotBlank() }
        val watchId = nav?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: overlayWatchId
        if (watchId != null) {
            tracks += InnertubeTrack(
                mediaId = PoTokenAndSignatureEngine.normalizeMediaId(watchId),
                title = title,
                artists = splitArtists(subtitle),
                thumbnailUrl = thumb,
            )
            return
        }
        val browseId = nav?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { it.isNotBlank() }
            ?: return
        val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
        if (browseId.startsWith("MPRE") || browseId.startsWith("OLAK")) {
            albums += InnertubeAlbumSummary(
                browseId = browseId,
                title = title,
                artist = parts.firstOrNull { !looksLikeTypeTag(it) && !it.matches(Regex("\\d{4}")) } ?: subtitle,
                year = parts.firstOrNull { it.matches(Regex("\\d{4}")) },
                thumbnailUrl = thumb,
            )
        } else if (browseId.startsWith("VL") || browseId.startsWith("PL") || browseId.startsWith("RD")) {
            playlists += InnertubePlaylistSummary(
                browseId = browseId,
                title = title,
                author = parts.firstOrNull { !looksLikeTypeTag(it) } ?: "YouTube Music",
                thumbnailUrl = thumb,
            )
        }
    }

    private fun findVideoId(item: JSONObject): String? {
        item.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }?.let { return it }
        item.optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }

        val flexColumns = item.optJSONArray("flexColumns")
        val firstRunNav = flexColumns?.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs")
            ?.optJSONObject(0)
            ?.optJSONObject("navigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")
        if (!firstRunNav.isNullOrBlank()) return firstRunNav
        return null
    }

    fun extractBestThumbnail(node: JSONObject?): String? {
        if (node == null) return null
        val thumbs = node.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?: node.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            ?: node.optJSONArray("thumbnails")
            ?: return null
        var bestUrl: String? = null
        var bestWidth = -1
        for (i in 0 until thumbs.length()) {
            val t = thumbs.optJSONObject(i) ?: continue
            val url = t.optString("url").takeIf { it.isNotBlank() } ?: continue
            val width = t.optInt("width", 0)
            if (width >= bestWidth) {
                bestWidth = width
                bestUrl = url
            }
        }
        return bestUrl
    }

    fun extractRunsText(textObj: JSONObject?): String {
        if (textObj == null) return ""
        val simple = textObj.optString("simpleText")
        if (simple.isNotBlank()) return simple
        val runs = textObj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString()
    }

    private fun extractSubtitleSegments(textObj: JSONObject?): List<String> {
        val raw = extractRunsText(textObj)
        if (raw.isBlank()) return emptyList()
        return raw.split("•").map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun splitArtists(raw: String): List<String> {
        val cleaned = raw.split("•")
            .map { it.trim() }
            .firstOrNull { !looksLikeTypeTag(it) && !looksLikeDuration(it) && !looksLikePlaysOrViews(it) && it.isNotEmpty() }
            ?: raw.trim()
        if (cleaned.isBlank()) return listOf("Unknown Artist")
        return cleaned.split(",", "&", "feat.", "ft.")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(cleaned) }
    }

    private fun looksLikeTypeTag(s: String): Boolean {
        return s.equals("Song", true) ||
            s.equals("Video", true) ||
            s.equals("Album", true) ||
            s.equals("Single", true) ||
            s.equals("EP", true) ||
            s.equals("Artist", true) ||
            s.equals("Playlist", true) ||
            s.equals("Community playlist", true) ||
            s.equals("Featured playlist", true)
    }

    private fun looksLikePlaysOrViews(s: String): Boolean {
        return s.contains("plays", ignoreCase = true) ||
            s.contains("views", ignoreCase = true) ||
            s.contains("subscribers", ignoreCase = true) ||
            s.contains("monthly audience", ignoreCase = true)
    }

    private fun looksLikeDuration(s: String): Boolean =
        s.matches(Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$"))

    fun parseDurationTextToMs(text: String): Long {
        if (!looksLikeDuration(text.trim())) return 0L
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun collectAllObjectsNamed(root: Any?, targetKey: String): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = node.opt(key)
                        if (key == targetKey && value is JSONObject) {
                            result += value
                        } else {
                            walk(value)
                        }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        walk(node.opt(i))
                    }
                }
            }
        }
        walk(root)
        return result
    }
}
