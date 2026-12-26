package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cubicmusic.extensions.CanvasAsset
import com.cubicmusic.extensions.CsvFormatType
import com.cubicmusic.extensions.CsvImportRow
import com.cubicmusic.extensions.DiscordActivityPayload
import com.cubicmusic.extensions.LyricsLine
import com.cubicmusic.extensions.LyricsProviderId
import com.cubicmusic.extensions.LyricsResult
import com.cubicmusic.extensions.csv.CsvImportProgress
import com.cubicmusic.extensions.discord.DiscordConnectionState
import com.cubicmusic.extensions.lyrics.LrcAndKaraokeParser
import com.cubicmusic.extensions.shazam.ShazamMatchResult
import com.example.CubicMusicApplication
import com.example.data.AudioTrack
import com.example.data.TrackSource
import com.example.data.db.entities.LyricsEntity
import com.example.playback.PlaybackUiState
import com.example.ui.components.TrackCommentsUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

data class LyricsUiState(
    val mediaId: String? = null,
    val isLoading: Boolean = false,
    val result: LyricsResult? = null,
    val activeProvider: LyricsProviderId? = null,
    val showRomanized: Boolean = false,
    val showTranslated: Boolean = false,
    val isTranslating: Boolean = false,
    val isEditedByUser: Boolean = false,
    val syncOffsetMs: Long = 0L,
    val statusMessage: String? = null,
)

data class CsvImportBubbleState(
    val progress: CsvImportProgress? = null,
    val isCollapsed: Boolean = false,
)

data class ShazamUiState(
    val isDialogVisible: Boolean = false,
    val isListening: Boolean = false,
    val amplitude: Float = 0f,
    val matchResult: ShazamMatchResult? = null,
)

/**
 * Coordinates Phase 5 extension features:
 * - Multi-provider Lyrics & word-by-word karaoke with automatic per-mediaId reset, SimpMusic fallback,
 *   romanization, translation, and inline Room-backed editing
 * - Cubic / Spotify Canvas metadata matching on fresh track transitions
 * - Floating collapsible CSV playlist import (dismissible only after completion)
 * - Shazam acoustic music recognition
 * - Discord Rich Presence activity sync
 */
class ExtensionsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as CubicMusicApplication
    private val lyricsEngine = app.lyricsEngine
    private val lyricsDao = app.database.lyricsDao()
    private val canvasResolver = app.canvasResolver
    private val csvImporter = app.csvImporter
    private val shazamEngine = app.shazamEngine
    private val discordRpcClient = app.discordRpcClient
    private val libraryRepository = app.libraryRepository
    private val innertubeRepository = app.innertubeRepository
    private val cloudSync = app.cloudSyncRepository

    private val lyricsPrefs = application.getSharedPreferences(LYRICS_PREFS_NAME, Context.MODE_PRIVATE)
    private val syncOffsetPrefs = application.getSharedPreferences(LYRICS_OFFSETS_PREFS_NAME, Context.MODE_PRIVATE)

    private fun loadSyncOffsetMs(mediaId: String?): Long {
        if (mediaId.isNullOrBlank()) return 0L
        return syncOffsetPrefs.getLong(mediaId, 0L).coerceIn(-30_000L, 30_000L)
    }

    fun adjustSyncOffset(mediaId: String, deltaMs: Long) {
        if (mediaId.isBlank()) return
        val next = (loadSyncOffsetMs(mediaId) + deltaMs).coerceIn(-30_000L, 30_000L)
        if (next == 0L) {
            syncOffsetPrefs.edit().remove(mediaId).apply()
        } else {
            syncOffsetPrefs.edit().putLong(mediaId, next).apply()
        }
        if (_lyricsState.value.mediaId == mediaId) {
            _lyricsState.update { it.copy(syncOffsetMs = next) }
        }
    }

    fun resetSyncOffset(mediaId: String) {
        if (mediaId.isBlank()) return
        syncOffsetPrefs.edit().remove(mediaId).apply()
        if (_lyricsState.value.mediaId == mediaId) {
            _lyricsState.update { it.copy(syncOffsetMs = 0L) }
        }
    }

    private val lastActiveTrackRef = MutableStateFlow<AudioTrack?>(null)
    private val durationResyncedMediaIds = mutableSetOf<String>()

    /**
     * Re-synthesizes estimated timestamps or re-fetches a better duration match when the real
     * player duration arrives after lyrics were loaded.
     */
    fun onTrackDurationUpdated(mediaId: String?, durationMs: Long) {
        if (mediaId.isNullOrBlank() || durationMs <= 15_000L) return
        val current = _lyricsState.value
        if (current.mediaId != mediaId || current.isLoading || current.isEditedByUser) return
        val res = current.result ?: return
        if (res.isSyntheticSync && res.lines.isNotEmpty()) {
            val lastEnd = res.lines.lastOrNull()?.endMs ?: 0L
            if (kotlin.math.abs(lastEnd - (durationMs * 0.94)) >= 5_000L) {
                val resynced = LrcAndKaraokeParser.synthesizeTimestamps(res.lines, durationMs)
                val updated = applyRomanizationIfEnabled(res.copy(lines = resynced), current.showRomanized)
                _lyricsState.update { it.copy(result = updated) }
            }
            return
        }
        // If synced lyrics were fetched while duration was missing/different by >12s, re-resolve once with real duration
        val matchedDur = res.matchedDurationMs
        if (res.provider == LyricsProviderId.LRCLIB &&
            matchedDur > 10_000L &&
            kotlin.math.abs(matchedDur - durationMs) > 12_000L &&
            durationResyncedMediaIds.add(mediaId)
        ) {
            val activeTrack = lastActiveTrackRef.value?.takeIf { it.mediaId == mediaId } ?: return
            retryOrSearchLyrics(activeTrack.copy(durationMs = durationMs), null, null)
        }
    }

    private val _lyricsState = MutableStateFlow(
        LyricsUiState(
            showRomanized = lyricsPrefs.getBoolean(KEY_ROMANIZE_EN, false),
        ),
    )
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

    private val _activeCanvas = MutableStateFlow<CanvasAsset?>(null)
    val activeCanvas: StateFlow<CanvasAsset?> = _activeCanvas.asStateFlow()

    private val _commentsState = MutableStateFlow(TrackCommentsUiState())
    val commentsState: StateFlow<TrackCommentsUiState> = _commentsState.asStateFlow()

    private val _csvBubbleState = MutableStateFlow(CsvImportBubbleState())
    val csvBubbleState: StateFlow<CsvImportBubbleState> = _csvBubbleState.asStateFlow()

    private val _shazamState = MutableStateFlow(ShazamUiState())
    val shazamState: StateFlow<ShazamUiState> = _shazamState.asStateFlow()

    val discordConnectionState: StateFlow<DiscordConnectionState> = discordRpcClient.connectionState

    val discordConnected: StateFlow<Boolean> = discordRpcClient.connectionState
        .map { it is DiscordConnectionState.Ready }
        .stateIn(viewModelScope, SharingStarted.Eagerly, discordRpcClient.isConnected)

    private val _extensionStatusBanner = MutableStateFlow<String?>(null)
    val extensionStatusBanner: StateFlow<String?> = _extensionStatusBanner.asStateFlow()

    init {
        viewModelScope.launch {
            val currentSchema = lyricsPrefs.getInt(KEY_LYRICS_CACHE_SCHEMA, 0)
            if (currentSchema < LYRICS_CACHE_SCHEMA_VERSION) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        lyricsDao.getAllLyricsSnapshot()
                            .filter { !it.isEditedByUser }
                            .forEach { lyricsDao.deleteLyrics(it.mediaId) }
                    }
                }
                lyricsPrefs.edit().putInt(KEY_LYRICS_CACHE_SCHEMA, LYRICS_CACHE_SCHEMA_VERSION).apply()
            }
        }
        viewModelScope.launch {
            discordRpcClient.connectionState.collect { state ->
                when (state) {
                    is DiscordConnectionState.Ready -> {
                        _extensionStatusBanner.value = "Discord Rich Presence connected"
                    }
                    is DiscordConnectionState.Error -> {
                        _extensionStatusBanner.value = "Discord RPC: ${state.message}"
                    }
                    else -> Unit
                }
            }
        }
        viewModelScope.launch {
            cloudSync.remoteRomanizeLyrics.collect { remoteRomanize ->
                if (remoteRomanize != null && remoteRomanize != _lyricsState.value.showRomanized) {
                    val currentResult = _lyricsState.value.result
                    val updatedResult = if (remoteRomanize && currentResult != null) {
                        currentResult.copy(lines = lyricsEngine.romanizeLyrics(currentResult.lines))
                    } else {
                        currentResult
                    }
                    _lyricsState.update {
                        it.copy(
                            showRomanized = remoteRomanize,
                            result = updatedResult,
                        )
                    }
                }
            }
        }
    }

    private var lyricsJob: Job? = null
    private var canvasJob: Job? = null
    private var commentsJob: Job? = null
    private var csvImportJob: Job? = null
    private var shazamJob: Job? = null

    /**
     * Automatically resets per-song lyrics & canvas state whenever [track.mediaId] changes
     * (crossfade, track skip, queue switch) so stale song lyrics never bleed across transitions.
     */
    fun onActiveTrackChanged(track: AudioTrack?) {
        val nextId = track?.mediaId
        lastActiveTrackRef.value = track
        if (nextId == _lyricsState.value.mediaId && nextId != null) return

        lyricsJob?.cancel()
        canvasJob?.cancel()
        commentsJob?.cancel()
        _activeCanvas.value = null
        _commentsState.value = TrackCommentsUiState(mediaId = nextId)

        val keepRomanized = _lyricsState.value.showRomanized
        val savedOffsetMs = loadSyncOffsetMs(nextId)

        if (track == null) {
            _lyricsState.value = LyricsUiState(showRomanized = keepRomanized)
            return
        }

        _lyricsState.value = LyricsUiState(
            mediaId = track.mediaId,
            isLoading = true,
            showRomanized = keepRomanized,
            syncOffsetMs = savedOffsetMs,
        )

        lyricsJob = viewModelScope.launch {
            // 1. Check Room cache / user-edited lyrics first (validate synced LRC quality unless user-edited)
            val stored = withContext(Dispatchers.IO) { lyricsDao.getLyrics(track.mediaId) }
            if (stored != null) {
                val parsed = parseStoredLyricsEntity(stored, track.durationMs)
                val cacheHealthy = parsed != null && parsed.lines.isNotEmpty() &&
                    (stored.isEditedByUser || parsed.isSyntheticSync || LrcAndKaraokeParser.isSyncedLrcHealthy(parsed.lines, track.durationMs))
                if (cacheHealthy && parsed != null) {
                    val prepared = applyRomanizationIfEnabled(parsed, _lyricsState.value.showRomanized)
                    _lyricsState.update {
                        it.copy(
                            isLoading = false,
                            result = prepared,
                            activeProvider = prepared.provider,
                            isEditedByUser = stored.isEditedByUser,
                            showTranslated = false,
                        )
                    }
                    return@launch
                }
            }

            // 2. Fetch live via 5-tier universal provider cascade
            // (LRCLIB -> SimpMusic -> YouTube Music Innertube -> YouTube TimedText -> Lyrics.ovh)
            val fetched = lyricsEngine.fetchLyrics(
                mediaId = track.mediaId,
                title = track.title,
                artist = track.artist,
                album = track.album.takeUnless { it.equals("Unknown Album", ignoreCase = true) },
                durationMs = track.durationMs,
            )

            if (fetched != null) {
                persistLyricsToRoom(fetched, isEditedByUser = false)
            }

            val prepared = fetched?.let { applyRomanizationIfEnabled(it, _lyricsState.value.showRomanized) }
            _lyricsState.update {
                it.copy(
                    isLoading = false,
                    result = prepared,
                    activeProvider = prepared?.provider,
                    isEditedByUser = false,
                )
            }
        }

        // Resolve fresh Canvas metadata matched to current song title/artist
        canvasJob = viewModelScope.launch {
            val canvas = canvasResolver.resolveCanvas(
                mediaId = track.mediaId,
                title = track.title,
                artist = track.artist,
            )
            if (_lyricsState.value.mediaId == track.mediaId) {
                _activeCanvas.value = canvas
            }
        }
    }

    fun retryOrSearchLyrics(
        track: AudioTrack,
        customTitle: String? = null,
        customArtist: String? = null,
    ) {
        lyricsJob?.cancel()
        val effectiveTitle = customTitle?.trim()?.takeIf { it.isNotBlank() } ?: track.title
        val effectiveArtist = customArtist?.trim()?.takeIf { it.isNotBlank() } ?: track.artist
        _lyricsState.update {
            it.copy(
                mediaId = track.mediaId,
                isLoading = true,
                showTranslated = false,
                statusMessage = null,
            )
        }
        lyricsJob = viewModelScope.launch {
            val fetched = lyricsEngine.fetchLyrics(
                mediaId = track.mediaId,
                title = effectiveTitle,
                artist = effectiveArtist,
                album = track.album.takeUnless { it.equals("Unknown Album", ignoreCase = true) },
                durationMs = track.durationMs,
            )
            if (fetched != null) {
                persistLyricsToRoom(fetched, isEditedByUser = false)
                val prepared = applyRomanizationIfEnabled(fetched, _lyricsState.value.showRomanized)
                _lyricsState.update {
                    it.copy(
                        isLoading = false,
                        result = prepared,
                        activeProvider = prepared.provider,
                        isEditedByUser = false,
                        statusMessage = "Loaded lyrics from ${prepared.provider.name}",
                    )
                }
            } else {
                _lyricsState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "No lyrics found across providers — try editing the title/artist search",
                    )
                }
            }
        }
    }

    fun switchLyricsProvider(track: AudioTrack, provider: LyricsProviderId) {
        lyricsJob?.cancel()
        _lyricsState.update {
            it.copy(
                mediaId = track.mediaId,
                isLoading = true,
                showTranslated = false,
                statusMessage = null,
            )
        }
        lyricsJob = viewModelScope.launch {
            val fetched = if (provider == LyricsProviderId.SIMPMUSIC) {
                lyricsEngine.fetchFromSimpMusic(
                    mediaId = track.mediaId,
                    title = track.title,
                    artist = track.artist,
                    durationMs = track.durationMs,
                )
            } else {
                lyricsEngine.fetchLyrics(
                    mediaId = track.mediaId,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    durationMs = track.durationMs,
                    preferredProvider = provider,
                )
            }

            if (fetched != null) {
                persistLyricsToRoom(fetched, isEditedByUser = false)
                val prepared = applyRomanizationIfEnabled(fetched, _lyricsState.value.showRomanized)
                _lyricsState.update {
                    it.copy(
                        isLoading = false,
                        result = prepared,
                        activeProvider = prepared.provider,
                        isEditedByUser = false,
                        statusMessage = "Loaded lyrics from ${provider.name}",
                    )
                }
            } else {
                _lyricsState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "No lyrics found on ${provider.name}",
                    )
                }
            }
        }
    }

    fun fetchFromSimpMusic(track: AudioTrack) {
        switchLyricsProvider(track, LyricsProviderId.SIMPMUSIC)
    }

    fun toggleRomanization() {
        val current = _lyricsState.value
        val enable = !current.showRomanized
        lyricsPrefs.edit().putBoolean(KEY_ROMANIZE_EN, enable).apply()
        val result = current.result
        if (!enable || result == null) {
            _lyricsState.update { it.copy(showRomanized = enable) }
            cloudSync.pushUserProfileAndSettings()
            return
        }
        val romanizedLines = lyricsEngine.romanizeLyrics(result.lines)
        _lyricsState.update {
            it.copy(
                showRomanized = true,
                result = result.copy(lines = romanizedLines),
            )
        }
        cloudSync.pushUserProfileAndSettings()
    }

    private fun applyRomanizationIfEnabled(result: LyricsResult, romanize: Boolean): LyricsResult {
        if (!romanize) return result
        return result.copy(lines = lyricsEngine.romanizeLyrics(result.lines))
    }

    fun toggleTranslation(targetLangCode: String = "en") {
        val current = _lyricsState.value
        val result = current.result ?: return
        if (current.showTranslated) {
            _lyricsState.update { it.copy(showTranslated = false) }
            return
        }
        if (result.lines.any { !it.translatedText.isNullOrBlank() }) {
            _lyricsState.update { it.copy(showTranslated = true) }
            return
        }
        viewModelScope.launch {
            _lyricsState.update { it.copy(isTranslating = true) }
            val translated = lyricsEngine.translateLyrics(result.lines, targetLangCode)
            _lyricsState.update {
                it.copy(
                    isTranslating = false,
                    showTranslated = true,
                    result = result.copy(lines = translated),
                )
            }
        }
    }

    fun saveInlineEditedLyrics(track: AudioTrack, rawEditedText: String) {
        val trimmed = rawEditedText.trim()
        if (trimmed.isEmpty()) return

        viewModelScope.launch {
            val isLrc = Regex("\\[\\d{1,2}:\\d{2}").containsMatchIn(trimmed)
            val lines: List<LyricsLine> = if (isLrc) {
                LrcAndKaraokeParser.parseLrc(trimmed)
            } else {
                LrcAndKaraokeParser.parsePlain(trimmed)
            }
            if (lines.isEmpty()) return@launch

            val editedResult = LyricsResult(
                mediaId = track.mediaId,
                provider = LyricsProviderId.LOCAL_EMBEDDED,
                isSynced = isLrc || lines.isNotEmpty(),
                hasWordTiming = lines.any { it.words.isNotEmpty() },
                lines = if (isLrc) lines else LrcAndKaraokeParser.synthesizeTimestamps(lines, track.durationMs),
                isSyntheticSync = !isLrc,
            )
            persistLyricsToRoom(editedResult, isEditedByUser = true)
            val prepared = applyRomanizationIfEnabled(editedResult, _lyricsState.value.showRomanized)
            _lyricsState.update {
                it.copy(
                    mediaId = track.mediaId,
                    result = prepared,
                    activeProvider = LyricsProviderId.LOCAL_EMBEDDED,
                    isEditedByUser = true,
                    statusMessage = "Saved custom lyrics to Room database",
                )
            }
        }
    }

    fun clearLyricsStatusMessage() {
        _lyricsState.update { it.copy(statusMessage = null) }
    }

    // ---- Live Track Comments (Audius / Innertube) ----

    fun loadCommentsForTrack(track: AudioTrack?, forceRefresh: Boolean = false) {
        if (track == null) return
        val existing = _commentsState.value
        if (!forceRefresh && existing.mediaId == track.mediaId && existing.comments.isNotEmpty()) {
            return
        }
        commentsJob?.cancel()
        _commentsState.value = TrackCommentsUiState(
            mediaId = track.mediaId,
            isLoading = true,
            comments = if (existing.mediaId == track.mediaId) existing.comments else emptyList(),
        )
        commentsJob = viewModelScope.launch {
            val fetched = withContext(Dispatchers.IO) {
                runCatching { innertubeRepository.getComments(track.mediaId) }.getOrDefault(emptyList())
            }
            if (_commentsState.value.mediaId == track.mediaId) {
                _commentsState.value = TrackCommentsUiState(
                    mediaId = track.mediaId,
                    isLoading = false,
                    comments = fetched,
                )
            }
        }
    }

    // ---- CSV Import with Floating Collapsible Bubble (dismissible only when completed) ----

    fun importCsvFromUri(uri: Uri) {
        csvImportJob?.cancel()
        csvImportJob = viewModelScope.launch {
            val fallbackName = resolveDisplayFileName(uri)
                .substringBeforeLast('.')
                .ifBlank { "Imported CSV Playlist" }

            _csvBubbleState.value = CsvImportBubbleState(
                progress = CsvImportProgress(
                    playlistName = fallbackName,
                    detectedFormat = com.cubicmusic.extensions.CsvFormatType.CUBIC_NATIVE,
                    totalRows = 1,
                    processedRows = 0,
                    matchedCount = 0,
                    failedCount = 0,
                    currentTrackTitle = "Reading CSV file…",
                    isCompleted = false,
                ),
                isCollapsed = false,
            )

            val parsedPair = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openInputStream(uri)?.use { stream ->
                        csvImporter.parseCsvStream(stream, defaultPlaylistName = fallbackName)
                    }
                }.getOrNull()
            }

            if (parsedPair == null) {
                _csvBubbleState.value = CsvImportBubbleState()
                _extensionStatusBanner.value = "Could not read selected CSV file"
                return@launch
            }

            val (format, rows) = parsedPair
            _csvBubbleState.value = CsvImportBubbleState(
                progress = CsvImportProgress(
                    playlistName = fallbackName,
                    detectedFormat = format,
                    totalRows = rows.size.coerceAtLeast(1),
                    processedRows = 0,
                    matchedCount = 0,
                    failedCount = 0,
                    currentTrackTitle = "Matching ${rows.size} track(s)…",
                    isCompleted = false,
                ),
                isCollapsed = false,
            )

            csvImporter.matchRowsFlow(
                format = format,
                rows = rows,
                fallbackPlaylistName = fallbackName,
            ).collect { progress ->
                _csvBubbleState.update { it.copy(progress = progress) }
                if (progress.isCompleted && progress.matchedTracks.isNotEmpty()) {
                    persistImportedCsvPlaylist(progress)
                }
            }
        }
    }

    fun importSpotifyPlaylist(spotifyUrl: String) {
        val playlistId = extractSpotifyPlaylistId(spotifyUrl)
        if (playlistId == null) {
            _extensionStatusBanner.value = "Invalid Spotify playlist link. Paste a link like https://open.spotify.com/playlist/..."
            return
        }
        csvImportJob?.cancel()
        csvImportJob = viewModelScope.launch {
            _csvBubbleState.value = CsvImportBubbleState(
                progress = CsvImportProgress(
                    playlistName = "Spotify Playlist",
                    detectedFormat = CsvFormatType.SPOTIFY_EXPORT,
                    totalRows = 1,
                    processedRows = 0,
                    matchedCount = 0,
                    failedCount = 0,
                    currentTrackTitle = "Fetching Spotify playlist…",
                    isCompleted = false,
                ),
                isCollapsed = false,
            )

            val fetched = withContext(Dispatchers.IO) {
                runCatching { fetchSpotifyPlaylistRows(playlistId) }
            }

            val pair = fetched.getOrNull()
            if (pair == null || pair.second.isEmpty()) {
                _csvBubbleState.value = CsvImportBubbleState()
                _extensionStatusBanner.value = fetched.exceptionOrNull()?.localizedMessage
                    ?: "Could not read Spotify playlist (make sure the playlist is public)"
                return@launch
            }

            val (playlistName, rows) = pair
            _csvBubbleState.value = CsvImportBubbleState(
                progress = CsvImportProgress(
                    playlistName = playlistName,
                    detectedFormat = CsvFormatType.SPOTIFY_EXPORT,
                    totalRows = rows.size.coerceAtLeast(1),
                    processedRows = 0,
                    matchedCount = 0,
                    failedCount = 0,
                    currentTrackTitle = "Matching ${rows.size} Spotify track(s)…",
                    isCompleted = false,
                ),
                isCollapsed = false,
            )

            csvImporter.matchRowsFlow(
                format = CsvFormatType.SPOTIFY_EXPORT,
                rows = rows,
                fallbackPlaylistName = playlistName,
            ).collect { progress ->
                _csvBubbleState.update { it.copy(progress = progress) }
                if (progress.isCompleted && progress.matchedTracks.isNotEmpty()) {
                    persistImportedCsvPlaylist(progress)
                }
            }
        }
    }

    private fun extractSpotifyPlaylistId(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val urlRegex = Regex("""(?:open\.spotify\.com/(?:embed/)?playlist/|spotify:playlist:)([A-Za-z0-9]+)""")
        urlRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        if (Regex("^[A-Za-z0-9]{15,32}$").matches(trimmed)) return trimmed
        return null
    }

    private fun fetchSpotifyPlaylistRows(playlistId: String): Pair<String, List<CsvImportRow>> {
        val embedUrl = "https://open.spotify.com/embed/playlist/$playlistId"
        val conn = (java.net.URL(embedUrl).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
            )
        }
        val html = try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Spotify returned HTTP $code")
            }
            body
        } finally {
            conn.disconnect()
        }

        val jsonMatch = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)
            ?.groupValues
            ?.getOrNull(1)
            ?: throw IllegalStateException("Could not parse Spotify playlist metadata")

        val root = org.json.JSONObject(jsonMatch)
        val entity = root.optJSONObject("props")
            ?.optJSONObject("pageProps")
            ?.optJSONObject("state")
            ?.optJSONObject("data")
            ?.optJSONObject("entity")
            ?: throw IllegalStateException("Playlist is private or unavailable")

        val playlistName = entity.optString("name").trim()
            .ifBlank { entity.optString("title").trim() }
            .ifBlank { "Spotify Playlist" }
        val trackList = entity.optJSONArray("trackList") ?: org.json.JSONArray()
        val rows = mutableListOf<CsvImportRow>()
        for (i in 0 until trackList.length()) {
            val item = trackList.optJSONObject(i) ?: continue
            val title = item.optString("title").trim()
            val artist = item.optString("subtitle").trim()
            if (title.isBlank()) continue
            val durationMs = item.optLong("duration", 0L).takeIf { it > 0L }
            rows += CsvImportRow(
                playlistBrowseId = null,
                playlistName = playlistName,
                mediaId = null,
                title = title,
                artists = artist,
                album = playlistName,
                durationMs = durationMs,
                thumbnailUrl = null,
                detectedFormat = CsvFormatType.SPOTIFY_EXPORT,
            )
        }

        // Spotify's /embed/playlist/ HTML caps trackList at 100 items.
        // When a playlist has >= 100 items and an anonymous web token is present in __NEXT_DATA__,
        // paginate the remaining tracks via Spotify's Pathfinder API.
        val accessToken = root.optJSONObject("props")
            ?.optJSONObject("pageProps")
            ?.optJSONObject("state")
            ?.optJSONObject("settings")
            ?.optJSONObject("session")
            ?.optString("accessToken")
            ?.trim()
            .orEmpty()

        if (trackList.length() >= 100 && accessToken.isNotBlank()) {
            runCatching {
                fetchRemainingSpotifyTracksViaPathfinder(
                    playlistId = playlistId,
                    playlistName = playlistName,
                    accessToken = accessToken,
                    startOffset = trackList.length(),
                    outRows = rows,
                )
            }
        }
        return playlistName to rows
    }

    private fun fetchRemainingSpotifyTracksViaPathfinder(
        playlistId: String,
        playlistName: String,
        accessToken: String,
        startOffset: Int,
        outRows: MutableList<CsvImportRow>,
    ) {
        val pageSize = 100
        var offset = startOffset
        var totalCount = Int.MAX_VALUE
        val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        while (offset < totalCount && offset < 5_000) {
            val payload = org.json.JSONObject().apply {
                put("operationName", "fetchPlaylistContents")
                put(
                    "variables",
                    org.json.JSONObject().apply {
                        put("uri", "spotify:playlist:$playlistId")
                        put("offset", offset)
                        put("limit", pageSize)
                    },
                )
                put(
                    "extensions",
                    org.json.JSONObject().apply {
                        put(
                            "persistedQuery",
                            org.json.JSONObject().apply {
                                put("version", 1)
                                put("sha256Hash", "7982b11e21535cd2594badc40030b745671b61a1fa66766e569d45e6364f3422")
                            },
                        )
                    },
                )
            }

            val conn = (java.net.URL("https://api-partner.spotify.com/pathfinder/v1/query").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", ua)
                setRequestProperty("app-platform", "WebPlayer")
            }
            val body = try {
                conn.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(payload.toString()) }
                val code = conn.responseCode
                if (code !in 200..299) break
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }

            val content = org.json.JSONObject(body)
                .optJSONObject("data")
                ?.optJSONObject("playlistV2")
                ?.optJSONObject("content")
                ?: break

            totalCount = content.optInt("totalCount", totalCount)
            val items = content.optJSONArray("items") ?: break
            if (items.length() == 0) break

            for (i in 0 until items.length()) {
                val trackData = items.optJSONObject(i)
                    ?.optJSONObject("itemV2")
                    ?.optJSONObject("data")
                    ?: continue
                val title = trackData.optString("name").trim()
                if (title.isBlank()) continue

                val artistArray = trackData.optJSONObject("artists")?.optJSONArray("items")
                val artistNames = buildList {
                    if (artistArray != null) {
                        for (a in 0 until artistArray.length()) {
                            val name = artistArray.optJSONObject(a)
                                ?.optJSONObject("profile")
                                ?.optString("name")
                                ?.trim()
                                .orEmpty()
                            if (name.isNotBlank()) add(name)
                        }
                    }
                }.joinToString(", ")

                val albumName = trackData.optJSONObject("albumOfTrack")
                    ?.optString("name")
                    ?.trim()
                    .orEmpty()
                    .ifBlank { playlistName }

                val durationMs = trackData.optJSONObject("trackDuration")
                    ?.optLong("totalMilliseconds", 0L)
                    ?.takeIf { it > 0L }

                outRows += CsvImportRow(
                    playlistBrowseId = null,
                    playlistName = playlistName,
                    mediaId = null,
                    title = title,
                    artists = artistNames,
                    album = albumName,
                    durationMs = durationMs,
                    thumbnailUrl = null,
                    detectedFormat = CsvFormatType.SPOTIFY_EXPORT,
                )
            }
            offset += items.length()
        }
    }

    private suspend fun persistImportedCsvPlaylist(progress: CsvImportProgress) {
        withContext(Dispatchers.IO) {
            try {
                val playlistId = libraryRepository.createPlaylist(
                    name = progress.playlistName,
                    description = "Imported from ${progress.detectedFormat.name} CSV",
                )
                progress.matchedTracks.forEach { ytTrack ->
                    val audioTrack = AudioTrack(
                        mediaId = ytTrack.mediaId,
                        uri = "ytm://${ytTrack.mediaId}",
                        title = ytTrack.title,
                        artist = ytTrack.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                        album = ytTrack.album ?: progress.playlistName,
                        durationMs = ytTrack.durationMs,
                        artworkUri = ytTrack.thumbnailUrl,
                        source = TrackSource.PLAYLIST,
                    )
                    libraryRepository.addSongToPlaylist(playlistId, audioTrack)
                }
                cloudSync.pushPlaylistById(playlistId)
                _extensionStatusBanner.value =
                    "Imported \"${progress.playlistName}\" (${progress.matchedCount} tracks)"
            } catch (t: Throwable) {
                Timber.e(t, "Failed to persist imported CSV playlist")
                _extensionStatusBanner.value = "CSV matched but failed to save playlist"
            }
        }
    }

    fun toggleCsvBubbleCollapsed() {
        _csvBubbleState.update { it.copy(isCollapsed = !it.isCollapsed) }
    }

    /**
     * Dismisses the floating CSV import bubble ONLY after the import has finished.
     */
    fun dismissCsvBubbleIfCompleted() {
        val current = _csvBubbleState.value.progress ?: return
        if (current.isCompleted) {
            _csvBubbleState.value = CsvImportBubbleState()
        }
    }

    // ---- Shazam Acoustic Recognition ----

    fun openAndStartShazam() {
        shazamJob?.cancel()
        _shazamState.value = ShazamUiState(
            isDialogVisible = true,
            isListening = true,
            amplitude = 0.05f,
            matchResult = null,
        )
        shazamJob = viewModelScope.launch {
            val result = shazamEngine.listenAndIdentify(
                sampleDurationMs = 4_500,
                onAmplitudeUpdate = { amp ->
                    _shazamState.update { it.copy(amplitude = amp) }
                },
            )
            _shazamState.update {
                it.copy(
                    isListening = false,
                    amplitude = 0f,
                    matchResult = result,
                )
            }
        }
    }

    fun closeShazamDialog() {
        shazamJob?.cancel()
        _shazamState.value = ShazamUiState(isDialogVisible = false)
    }

    // ---- Discord Rich Presence ----

    fun connectDiscordRpc(userToken: String, appId: String? = null) {
        if (userToken.isBlank()) {
            _extensionStatusBanner.value = "Enter a valid Discord token to connect"
            return
        }
        _extensionStatusBanner.value = "Connecting to Discord Rich Presence…"
        discordRpcClient.connect(userToken, appId)
    }

    fun disconnectDiscordRpc() {
        discordRpcClient.disconnect()
        _extensionStatusBanner.value = "Discord Rich Presence disconnected"
    }

    fun syncDiscordPlayback(state: PlaybackUiState) {
        if (!discordRpcClient.isConnected) return
        val track = state.currentTrack
        if (track == null) {
            discordRpcClient.clearActivity()
            return
        }
        val now = System.currentTimeMillis()
        val started = (now - state.positionMs).coerceAtLeast(0L)
        val ends = if (state.durationMs > state.positionMs) {
            now + (state.durationMs - state.positionMs)
        } else {
            null
        }
        discordRpcClient.updateActivity(
            DiscordActivityPayload(
                title = track.title,
                artist = track.artist,
                album = track.album,
                startedAtEpochMs = started,
                endsAtEpochMs = ends,
                isPaused = !state.isPlaying,
            ),
        )
    }

    fun clearExtensionBanner() {
        _extensionStatusBanner.value = null
    }

    private suspend fun persistLyricsToRoom(result: LyricsResult, isEditedByUser: Boolean) {
        withContext(Dispatchers.IO) {
            // Only persist real time-synced LRC (or user-edited lyrics) into syncedLrc.
            // Never save guessed synthetic timestamps as real LRC, or plain lyrics stay stuck desynced forever.
            val shouldStoreSynced = result.isSynced && (!result.isSyntheticSync || isEditedByUser)
            val syncedText = if (shouldStoreSynced) LrcAndKaraokeParser.serializeToLrc(result.lines) else null
            val plainText = result.lines.joinToString("\n") { it.text }
            lyricsDao.upsertLyrics(
                LyricsEntity(
                    mediaId = result.mediaId,
                    provider = result.provider.name,
                    syncedLrc = syncedText,
                    plainLyrics = plainText,
                    isEditedByUser = isEditedByUser,
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun parseStoredLyricsEntity(entity: LyricsEntity, durationMs: Long = 0L): LyricsResult? {
        val provider = LyricsProviderId.entries.firstOrNull { it.name == entity.provider }
            ?: LyricsProviderId.LOCAL_EMBEDDED
        val synced = entity.syncedLrc?.takeIf { it.isNotBlank() }
        if (synced != null) {
            val lines = LrcAndKaraokeParser.parseLrc(synced)
            if (lines.isNotEmpty()) {
                return LyricsResult(
                    mediaId = entity.mediaId,
                    provider = provider,
                    isSynced = true,
                    hasWordTiming = lines.any { it.words.isNotEmpty() },
                    lines = lines,
                )
            }
        }
        val plain = entity.plainLyrics?.takeIf { it.isNotBlank() } ?: return null
        val plainLines = LrcAndKaraokeParser.parsePlain(plain)
        return if (plainLines.isNotEmpty()) {
            val synthesized = LrcAndKaraokeParser.synthesizeTimestamps(plainLines, durationMs)
            LyricsResult(
                mediaId = entity.mediaId,
                provider = provider,
                isSynced = true,
                hasWordTiming = false,
                lines = synthesized,
                isSyntheticSync = true,
            )
        } else {
            null
        }
    }

    private fun resolveDisplayFileName(uri: Uri): String {
        return runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull().orEmpty().ifBlank { "Imported CSV Playlist" }
    }

    override fun onCleared() {
        super.onCleared()
        discordRpcClient.disconnect()
    }

    companion object {
        private const val LYRICS_PREFS_NAME = "lyrics_preferences"
        private const val LYRICS_OFFSETS_PREFS_NAME = "lyrics_sync_offsets"
        private const val KEY_ROMANIZE_EN = "romanize_lyrics_en"
        private const val KEY_LYRICS_CACHE_SCHEMA = "lyrics_cache_schema_v"
        private const val LYRICS_CACHE_SCHEMA_VERSION = 2
    }
}
