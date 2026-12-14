package com.example.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cubicmusic.extensions.CanvasAsset
import com.cubicmusic.extensions.DiscordActivityPayload
import com.cubicmusic.extensions.LyricsLine
import com.cubicmusic.extensions.LyricsProviderId
import com.cubicmusic.extensions.LyricsResult
import com.cubicmusic.extensions.csv.CsvImportProgress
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    private val _lyricsState = MutableStateFlow(LyricsUiState())
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

    private val _activeCanvas = MutableStateFlow<CanvasAsset?>(null)
    val activeCanvas: StateFlow<CanvasAsset?> = _activeCanvas.asStateFlow()

    private val _commentsState = MutableStateFlow(TrackCommentsUiState())
    val commentsState: StateFlow<TrackCommentsUiState> = _commentsState.asStateFlow()

    private val _csvBubbleState = MutableStateFlow(CsvImportBubbleState())
    val csvBubbleState: StateFlow<CsvImportBubbleState> = _csvBubbleState.asStateFlow()

    private val _shazamState = MutableStateFlow(ShazamUiState())
    val shazamState: StateFlow<ShazamUiState> = _shazamState.asStateFlow()

    private val _discordConnected = MutableStateFlow(false)
    val discordConnected: StateFlow<Boolean> = _discordConnected.asStateFlow()

    private val _extensionStatusBanner = MutableStateFlow<String?>(null)
    val extensionStatusBanner: StateFlow<String?> = _extensionStatusBanner.asStateFlow()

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
        if (nextId == _lyricsState.value.mediaId && nextId != null) return

        lyricsJob?.cancel()
        canvasJob?.cancel()
        commentsJob?.cancel()
        _activeCanvas.value = null
        _commentsState.value = TrackCommentsUiState(mediaId = nextId)

        if (track == null) {
            _lyricsState.value = LyricsUiState()
            return
        }

        _lyricsState.value = LyricsUiState(
            mediaId = track.mediaId,
            isLoading = true,
        )

        lyricsJob = viewModelScope.launch {
            // 1. Check Room cache / user-edited lyrics first
            val stored = withContext(Dispatchers.IO) { lyricsDao.getLyrics(track.mediaId) }
            if (stored != null) {
                val parsed = parseStoredLyricsEntity(stored)
                if (parsed != null && parsed.lines.isNotEmpty()) {
                    _lyricsState.update {
                        it.copy(
                            isLoading = false,
                            result = parsed,
                            activeProvider = parsed.provider,
                            isEditedByUser = stored.isEditedByUser,
                            showRomanized = false,
                            showTranslated = false,
                        )
                    }
                    return@launch
                }
            }

            // 2. Fetch live via multi-provider pipeline (LRCLIB -> SimpMusic -> YouTube TimedText)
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

            _lyricsState.update {
                it.copy(
                    isLoading = false,
                    result = fetched,
                    activeProvider = fetched?.provider,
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

    fun switchLyricsProvider(track: AudioTrack, provider: LyricsProviderId) {
        lyricsJob?.cancel()
        _lyricsState.update {
            it.copy(
                mediaId = track.mediaId,
                isLoading = true,
                showRomanized = false,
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
                _lyricsState.update {
                    it.copy(
                        isLoading = false,
                        result = fetched,
                        activeProvider = fetched.provider,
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
        val result = current.result ?: return
        val enable = !current.showRomanized
        if (!enable) {
            _lyricsState.update { it.copy(showRomanized = false) }
            return
        }
        val romanizedLines = lyricsEngine.romanizeLyrics(result.lines)
        _lyricsState.update {
            it.copy(
                showRomanized = true,
                result = result.copy(lines = romanizedLines),
            )
        }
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
                isSynced = isLrc,
                hasWordTiming = lines.any { it.words.isNotEmpty() },
                lines = lines,
            )
            persistLyricsToRoom(editedResult, isEditedByUser = true)
            _lyricsState.update {
                it.copy(
                    mediaId = track.mediaId,
                    result = editedResult,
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

            val parsedPair = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openInputStream(uri)?.use { stream ->
                        csvImporter.parseCsvStream(stream, defaultPlaylistName = fallbackName)
                    }
                }.getOrNull()
            }

            if (parsedPair == null) {
                _extensionStatusBanner.value = "Could not read selected CSV file"
                return@launch
            }

            val (format, rows) = parsedPair
            _csvBubbleState.value = CsvImportBubbleState(
                progress = null,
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

    fun connectDiscordRpc(userToken: String) {
        if (userToken.isBlank()) return
        discordRpcClient.connect(userToken)
        _discordConnected.value = true
        _extensionStatusBanner.value = "Discord Rich Presence connected"
    }

    fun disconnectDiscordRpc() {
        discordRpcClient.disconnect()
        _discordConnected.value = false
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
            val syncedText = if (result.isSynced) LrcAndKaraokeParser.serializeToLrc(result.lines) else null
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

    private fun parseStoredLyricsEntity(entity: LyricsEntity): LyricsResult? {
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
        val lines = LrcAndKaraokeParser.parsePlain(plain)
        return if (lines.isNotEmpty()) {
            LyricsResult(
                mediaId = entity.mediaId,
                provider = provider,
                isSynced = false,
                hasWordTiming = false,
                lines = lines,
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
}
