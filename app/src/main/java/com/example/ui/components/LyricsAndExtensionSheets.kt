package com.example.ui.components

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.cubicmusic.extensions.LyricsLine
import com.cubicmusic.extensions.LyricsProviderId
import com.cubicmusic.extensions.WordTiming
import com.cubicmusic.extensions.lyrics.LrcAndKaraokeParser
import com.cubicmusic.extensions.lyrics.LyricsQueryNormalizer
import com.cubicmusic.extensions.lyrics.LyricsTransliterator
import com.cubicmusic.extensions.shazam.ShazamMatchResult
import com.example.R
import com.example.data.AudioTrack
import com.example.ui.CsvImportBubbleState
import com.example.ui.LyricsUiState
import com.example.ui.ShazamUiState

/**
 * Returns explicit word-level timestamps when provided by the lyrics provider, or smoothly
 * interpolates word-by-word karaoke timings across the line's active window weighted by word length.
 * When [useRomanized] is true, displays phonetic English spelling while preserving exact timestamps.
 */
internal fun computeEffectiveWordTimings(
    line: LyricsLine,
    nextLineStartMs: Long?,
    defaultLineDurationMs: Long = 4_000L,
    useRomanized: Boolean = false,
): List<WordTiming> {
    if (line.words.isNotEmpty()) {
        return if (!useRomanized) {
            line.words
        } else {
            line.words.map { w ->
                val phonetic = w.romanizedText?.takeIf { it.isNotBlank() }
                    ?: LyricsTransliterator.transliterate(w.text)
                w.copy(text = phonetic)
            }
        }
    }
    val displayText = if (useRomanized) {
        line.romanizedText?.takeIf { it.isNotBlank() }
            ?: LyricsTransliterator.transliterate(line.text)
    } else {
        line.text
    }
    val tokens = displayText.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return emptyList()

    val start = line.startMs.coerceAtLeast(0L)
    val inferredEnd = when {
        line.endMs > start + 250L -> line.endMs
        nextLineStartMs != null && nextLineStartMs > start + 250L -> nextLineStartMs
        else -> start + defaultLineDurationMs
    }
    val span = (inferredEnd - start).coerceAtLeast(tokens.size * 80L)
    val weights = tokens.map { token -> (token.length.coerceAtLeast(2) + 1).toDouble() }
    val totalWeight = weights.sum().coerceAtLeast(1.0)

    var cursor = start.toDouble()
    return tokens.mapIndexed { idx, word ->
        val slice = span * (weights[idx] / totalWeight)
        val wordStart = cursor.toLong()
        cursor += slice
        val wordEnd = if (idx == tokens.lastIndex) inferredEnd else cursor.toLong().coerceAtLeast(wordStart + 40L)
        WordTiming(text = word, startMs = wordStart, endMs = wordEnd)
    }
}

internal fun formatShareableLyricsQuote(
    track: AudioTrack,
    selectedLines: List<String>,
): String {
    val body = selectedLines
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
    return buildString {
        append("“")
        append(body)
        append("”\n\n— ")
        append(track.title)
        append(" • ")
        append(track.artist)
        append("\nShared via Music Stream Pro")
    }
}

@Composable
fun LyricsOverlaySheet(
    visible: Boolean,
    track: AudioTrack?,
    positionMs: Long,
    lyricsState: LyricsUiState,
    onDismiss: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSelectProvider: (AudioTrack, LyricsProviderId) -> Unit,
    onFetchFromSimpMusic: (AudioTrack) -> Unit,
    onToggleRomanize: () -> Unit,
    onToggleTranslate: () -> Unit,
    onSaveEditedLyrics: (AudioTrack, String) -> Unit,
    onRetryOrSearchLyrics: (AudioTrack, String?, String?) -> Unit = { _, _, _ -> },
    onAdjustSyncOffset: (AudioTrack, Long) -> Unit = { _, _ -> },
    onResetSyncOffset: (AudioTrack) -> Unit = {},
) {
    AnimatedVisibility(
        visible = visible && track != null,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
    ) {
        val currentTrack = track ?: return@AnimatedVisibility
        val context = LocalContext.current
        var showEditorDialog by remember(currentTrack.mediaId) { mutableStateOf(false) }
        var editorDraft by remember(currentTrack.mediaId) { mutableStateOf("") }
        var showSearchDialog by remember(currentTrack.mediaId) { mutableStateOf(false) }
        val normalizedDefaults = remember(currentTrack.title, currentTrack.artist) {
            LyricsQueryNormalizer.normalize(currentTrack.title, currentTrack.artist)
        }
        var searchTitleDraft by remember(currentTrack.mediaId) { mutableStateOf(normalizedDefaults.cleanTitle) }
        var searchArtistDraft by remember(currentTrack.mediaId) { mutableStateOf(normalizedDefaults.cleanArtist) }
        var shareSelectionMode by remember(currentTrack.mediaId) { mutableStateOf(false) }
        var selectedLineIndices by remember(currentTrack.mediaId) { mutableStateOf<Set<Int>>(emptySet()) }
        var showSharePreviewDialog by remember(currentTrack.mediaId) { mutableStateOf(false) }

        BackHandler(enabled = visible) {
            if (showSearchDialog) {
                showSearchDialog = false
            } else if (showSharePreviewDialog) {
                showSharePreviewDialog = false
            } else if (shareSelectionMode) {
                shareSelectionMode = false
                selectedLineIndices = emptySet()
            } else {
                onDismiss()
            }
        }

        val lines = lyricsState.result?.lines.orEmpty()
        val isSynced = lyricsState.result?.isSynced == true
        val isSyntheticSync = lyricsState.result?.isSyntheticSync == true
        val adjustedPositionMs = (positionMs + lyricsState.syncOffsetMs).coerceAtLeast(0L)
        val activeIndex = remember(lines, adjustedPositionMs, isSynced) {
            if (!isSynced || lines.isEmpty()) -1
            else lines.indexOfLast { adjustedPositionMs >= it.startMs - 120L }
        }
        val listState = rememberLazyListState()

        LaunchedEffect(activeIndex, currentTrack.mediaId, shareSelectionMode) {
            if (!shareSelectionMode && activeIndex >= 0 && activeIndex < lines.size) {
                runCatching {
                    listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                }
            }
        }

        val selectedTexts = remember(lines, selectedLineIndices, lyricsState.showRomanized) {
            selectedLineIndices.sorted().mapNotNull { idx ->
                val line = lines.getOrNull(idx) ?: return@mapNotNull null
                val text = if (lyricsState.showRomanized) {
                    line.romanizedText?.takeIf { it.isNotBlank() } ?: LyricsTransliterator.transliterate(line.text)
                } else {
                    line.text
                }
                text.takeIf { it.isNotBlank() }
            }
        }

        if (showSearchDialog) {
            AlertDialog(
                onDismissRequest = { showSearchDialog = false },
                title = { Text(stringResource(R.string.lyrics_search_dialog_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = searchTitleDraft,
                            onValueChange = { searchTitleDraft = it },
                            label = { Text(stringResource(R.string.lyrics_search_title_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lyrics_search_title_input"),
                        )
                        OutlinedTextField(
                            value = searchArtistDraft,
                            onValueChange = { searchArtistDraft = it },
                            label = { Text(stringResource(R.string.lyrics_search_artist_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lyrics_search_artist_input"),
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onRetryOrSearchLyrics(currentTrack, searchTitleDraft, searchArtistDraft)
                            showSearchDialog = false
                        },
                        modifier = Modifier.testTag("lyrics_search_submit_button"),
                    ) {
                        Text(stringResource(R.string.lyrics_search_submit))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSearchDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        if (showSharePreviewDialog && selectedTexts.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { showSharePreviewDialog = false },
                title = { Text(stringResource(R.string.action_share_lyrics)) },
                text = {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("lyrics_share_preview_card"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ),
                                    ),
                                )
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TrackArtwork(
                                    artworkUri = currentTrack.artworkUri,
                                    modifier = Modifier.size(40.dp),
                                    shape = RoundedCornerShape(8.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = currentTrack.title,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = currentTrack.artist,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                selectedTexts.forEach { quoteLine ->
                                    Text(
                                        text = quoteLine,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                    )
                                }
                            }
                            Text(
                                text = "CUBIC MUSIC",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val formatted = formatShareableLyricsQuote(currentTrack, selectedTexts)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, formatted)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(shareIntent, "Share Lyrics"))
                            }
                            showSharePreviewDialog = false
                            shareSelectionMode = false
                            selectedLineIndices = emptySet()
                        },
                        modifier = Modifier.testTag("lyrics_share_confirm_button"),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.lyrics_share_selected))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSharePreviewDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        if (showEditorDialog) {
            AlertDialog(
                onDismissRequest = { showEditorDialog = false },
                title = { Text(stringResource(R.string.action_edit_lyrics)) },
                text = {
                    OutlinedTextField(
                        value = editorDraft,
                        onValueChange = { editorDraft = it },
                        placeholder = { Text("[00:12.50] Paste synced LRC or plain lyrics…") },
                        minLines = 8,
                        maxLines = 14,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("lyrics_inline_editor_input"),
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onSaveEditedLyrics(currentTrack, editorDraft)
                            showEditorDialog = false
                        },
                        modifier = Modifier.testTag("save_edited_lyrics_button"),
                    ) {
                        Text(stringResource(R.string.action_save_lyrics))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEditorDialog = false }) {
                        Text("Cancel")
                    }
                },
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.background.copy(alpha = 0.98f),
            modifier = Modifier
                .fillMaxSize()
                .testTag("lyrics_overlay_sheet"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentTrack.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append(currentTrack.artist)
                                lyricsState.activeProvider?.let { append(" • ${it.name}") }
                                if (isSynced && isSyntheticSync) append(" • EST. SYNC")
                                else if (isSynced) append(" • KARAOKE")
                                if (lyricsState.syncOffsetMs != 0L) {
                                    val sec = lyricsState.syncOffsetMs / 1000.0
                                    append(if (sec > 0) " • +${sec}s" else " • ${sec}s")
                                }
                                if (lyricsState.showRomanized) append(" • PHONETIC EN")
                                if (lyricsState.isEditedByUser) append(" • EDITED")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (lines.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                if (shareSelectionMode) {
                                    shareSelectionMode = false
                                    selectedLineIndices = emptySet()
                                } else {
                                    shareSelectionMode = true
                                    selectedLineIndices = if (activeIndex in lines.indices) setOf(activeIndex) else setOf(0)
                                }
                            },
                            modifier = Modifier.testTag("lyrics_share_mode_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.action_share_lyrics),
                                tint = if (shareSelectionMode) MaterialTheme.colorScheme.primary else Color.White,
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_lyrics_sheet_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close lyrics",
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Universal 5-Provider Picker Row (LRCLIB, SimpMusic, YT Music, YouTube, Lyrics.ovh)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        LyricsProviderId.LRCLIB to "LRCLIB",
                        LyricsProviderId.SIMPMUSIC to "SimpMusic",
                        LyricsProviderId.YOUTUBE_MUSIC to "YT Music",
                        LyricsProviderId.YOUTUBE_TIMEDTEXT to "YouTube",
                        LyricsProviderId.LYRICS_OVH to "Lyrics.ovh",
                    ).forEach { (provider, label) ->
                        FilterChip(
                            selected = lyricsState.activeProvider == provider,
                            onClick = { onSelectProvider(currentTrack, provider) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("lyrics_provider_${provider.name.lowercase()}"),
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Lyrics Tools Toolbar (Romanize (EN)/Original, Search, SimpMusic, Share, Translate, Edit)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = lyricsState.showRomanized,
                        onClick = onToggleRomanize,
                        label = {
                            Text(
                                stringResource(
                                    if (lyricsState.showRomanized) {
                                        R.string.action_lyrics_original
                                    } else {
                                        R.string.action_romanize_en
                                    },
                                ),
                            )
                        },
                        modifier = Modifier.testTag("lyrics_romanize_button"),
                    )
                    if (isSynced) {
                        val offsetLabel = if (lyricsState.syncOffsetMs == 0L) {
                            "0.0s"
                        } else {
                            val sec = lyricsState.syncOffsetMs / 1000.0
                            if (sec > 0) "+${sec}s" else "${sec}s"
                        }
                        OutlinedButton(
                            onClick = { onAdjustSyncOffset(currentTrack, -500L) },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("lyrics_sync_delay_button"),
                        ) {
                            Text("-0.5s")
                        }
                        FilterChip(
                            selected = lyricsState.syncOffsetMs != 0L,
                            onClick = { onResetSyncOffset(currentTrack) },
                            label = { Text(offsetLabel) },
                            modifier = Modifier.testTag("lyrics_sync_reset_chip"),
                        )
                        OutlinedButton(
                            onClick = { onAdjustSyncOffset(currentTrack, 500L) },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("lyrics_sync_advance_button"),
                        ) {
                            Text("+0.5s")
                        }
                    }
                    FilledTonalButton(
                        onClick = { showSearchDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("lyrics_search_button"),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_search_lyrics))
                    }
                    FilledTonalButton(
                        onClick = { onFetchFromSimpMusic(currentTrack) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("fetch_from_simpmusic_button"),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_fetch_simpmusic))
                    }
                    if (lines.isNotEmpty()) {
                        FilterChip(
                            selected = shareSelectionMode,
                            onClick = {
                                if (shareSelectionMode) {
                                    shareSelectionMode = false
                                    selectedLineIndices = emptySet()
                                } else {
                                    shareSelectionMode = true
                                    selectedLineIndices = if (activeIndex in lines.indices) setOf(activeIndex) else setOf(0)
                                }
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text(stringResource(R.string.action_share_lyrics)) },
                            modifier = Modifier.testTag("lyrics_share_chip"),
                        )
                    }
                    FilterChip(
                        selected = lyricsState.showTranslated,
                        onClick = onToggleTranslate,
                        leadingIcon = {
                            if (lyricsState.isTranslating) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        },
                        label = { Text(stringResource(R.string.action_translate)) },
                        modifier = Modifier.testTag("lyrics_translate_button"),
                    )
                    OutlinedButton(
                        onClick = {
                            editorDraft = if (lines.isNotEmpty()) {
                                LrcAndKaraokeParser.serializeToLrc(lines)
                            } else {
                                ""
                            }
                            showEditorDialog = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("lyrics_edit_button"),
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_edit_lyrics))
                    }
                }

                if (shareSelectionMode && lines.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${stringResource(R.string.lyrics_select_lines_hint)} • ${selectedLineIndices.size} selected",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = { showSharePreviewDialog = true },
                                enabled = selectedTexts.isNotEmpty(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                shape = CircleShape,
                                modifier = Modifier.testTag("lyrics_open_share_preview_button"),
                            ) {
                                Text(stringResource(R.string.lyrics_share_selected))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Main Lyrics Content Area
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        lyricsState.isLoading -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "Resolving synced lyrics…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        lines.isEmpty() -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(24.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lyrics,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp),
                                )
                                Text(
                                    text = lyricsState.statusMessage ?: stringResource(R.string.lyrics_empty_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Button(
                                        onClick = { onRetryOrSearchLyrics(currentTrack, null, null) },
                                        shape = CircleShape,
                                        modifier = Modifier.testTag("lyrics_empty_retry_button"),
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.action_retry_lyrics))
                                    }
                                    OutlinedButton(
                                        onClick = { showSearchDialog = true },
                                        shape = CircleShape,
                                        modifier = Modifier.testTag("lyrics_empty_search_button"),
                                    ) {
                                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.action_search_lyrics))
                                    }
                                }
                            }
                        }
                        else -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("lyrics_lines_list"),
                                contentPadding = PaddingValues(vertical = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                itemsIndexed(lines, key = { idx, line -> "${idx}_${line.startMs}" }) { index, line ->
                                    val isActive = isSynced && index == activeIndex
                                    val nextStartMs = lines.getOrNull(index + 1)?.startMs
                                    val isSelectedForShare = index in selectedLineIndices
                                    LyricLineItem(
                                        line = line,
                                        nextLineStartMs = nextStartMs,
                                        isActive = isActive,
                                        isSynced = isSynced,
                                        positionMs = if (isActive) adjustedPositionMs else -1L,
                                        showRomanized = lyricsState.showRomanized,
                                        showTranslated = lyricsState.showTranslated,
                                        shareSelectionMode = shareSelectionMode,
                                        isSelectedForShare = isSelectedForShare,
                                        onClick = {
                                            if (shareSelectionMode) {
                                                selectedLineIndices = if (isSelectedForShare) {
                                                    selectedLineIndices - index
                                                } else if (selectedLineIndices.size < 6) {
                                                    selectedLineIndices + index
                                                } else {
                                                    selectedLineIndices
                                                }
                                            } else if (isSynced && line.startMs >= 0L) {
                                                onSeekTo((line.startMs - lyricsState.syncOffsetMs).coerceAtLeast(0L))
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricLineItem(
    line: LyricsLine,
    nextLineStartMs: Long?,
    isActive: Boolean,
    isSynced: Boolean,
    positionMs: Long,
    showRomanized: Boolean,
    showTranslated: Boolean,
    shareSelectionMode: Boolean,
    isSelectedForShare: Boolean,
    onClick: () -> Unit,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val spokenColor = MaterialTheme.colorScheme.onBackground
    val dimColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.56f)

    val primaryLineText = remember(line, showRomanized) {
        if (showRomanized) {
            line.romanizedText?.takeIf { it.isNotBlank() }
                ?: LyricsTransliterator.transliterate(line.text)
        } else {
            line.text
        }
    }

    val effectiveWords = remember(line, nextLineStartMs, isSynced, showRomanized) {
        if (isSynced) {
            computeEffectiveWordTimings(
                line = line,
                nextLineStartMs = nextLineStartMs,
                useRomanized = showRomanized,
            )
        } else {
            emptyList()
        }
    }

    val containerBg = when {
        shareSelectionMode && isSelectedForShare -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
        isActive -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.42f)
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(containerBg)
            .then(
                if (shareSelectionMode && isSelectedForShare) {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                } else {
                    Modifier
                },
            )
            .clickable(enabled = isSynced || shareSelectionMode, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (shareSelectionMode) {
            Icon(
                imageVector = if (isSelectedForShare) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (isSelectedForShare) "Selected" else "Select line",
                tint = if (isSelectedForShare) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(20.dp),
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            if (isActive && effectiveWords.isNotEmpty()) {
                // Smooth word-by-word karaoke highlighting (exact timestamps preserved in Romanize EN mode)
                val karaokeText = buildAnnotatedString {
                    effectiveWords.forEachIndexed { i, word ->
                        if (i > 0) append(" ")
                        val isCurrentWord = positionMs in word.startMs..word.endMs
                        val isSpoken = positionMs > word.endMs
                        val color = when {
                            isCurrentWord -> activeColor
                            isSpoken -> spokenColor
                            else -> dimColor
                        }
                        withStyle(
                            SpanStyle(
                                color = color,
                                fontWeight = if (isCurrentWord || isSpoken) FontWeight.Bold else FontWeight.Medium,
                            ),
                        ) {
                            append(word.text)
                        }
                    }
                }
                Text(
                    text = karaokeText,
                    style = MaterialTheme.typography.headlineSmall,
                )
            } else {
                Text(
                    text = primaryLineText,
                    style = if (isActive) {
                        MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    color = if (isActive || !isSynced) spokenColor else dimColor,
                )
            }

            if (showRomanized && !primaryLineText.equals(line.text, ignoreCase = true)) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = line.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }
            if (showTranslated && !line.translatedText.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = line.translatedText.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
}

/**
 * Floating collapsible CSV playlist import progress bubble anchored over Home Library.
 * Can be collapsed/expanded at any time, and dismissed strictly only once `isCompleted == true`.
 */
@Composable
fun FloatingCsvImportBubble(
    state: CsvImportBubbleState,
    onToggleCollapse: () -> Unit,
    onDismissCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = state.progress ?: return

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 8.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .border(
                width = 1.dp,
                color = if (progress.isCompleted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                },
                shape = RoundedCornerShape(18.dp),
            )
            .testTag("floating_csv_import_bubble"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (progress.isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.TableChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${progress.playlistName} (${progress.processedRows}/${progress.totalRows})",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${progress.detectedFormat.name} • ${progress.matchedCount} matched",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onToggleCollapse,
                    modifier = Modifier.testTag("csv_bubble_collapse_button"),
                ) {
                    Icon(
                        imageVector = if (state.isCollapsed) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = stringResource(R.string.cd_collapse_csv_bubble),
                    )
                }
                if (progress.isCompleted) {
                    IconButton(
                        onClick = onDismissCompleted,
                        modifier = Modifier.testTag("csv_bubble_dismiss_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_dismiss_csv_bubble),
                        )
                    }
                }
            }

            if (!state.isCollapsed) {
                LinearProgressIndicator(
                    progress = { progress.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
                Text(
                    text = progress.currentTrackTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun ShazamRecognitionDialog(
    state: ShazamUiState,
    onDismiss: () -> Unit,
    onRetryListen: () -> Unit,
    onSearchAndPlay: (String) -> Unit,
) {
    if (!state.isDialogVisible) return

    val pulseScale by animateFloatAsState(
        targetValue = if (state.isListening) 1f + (state.amplitude * 0.45f) else 1f,
        label = "shazam_pulse",
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (state.isListening) {
                    stringResource(R.string.shazam_listening_title)
                } else {
                    stringResource(R.string.action_identify_song)
                },
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("shazam_dialog_content"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (state.isListening) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.shazam_listening_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    when (val res = state.matchResult) {
                        is ShazamMatchResult.Matched -> {
                            TrackArtwork(
                                artworkUri = res.artworkUrl,
                                modifier = Modifier.size(96.dp),
                                shape = RoundedCornerShape(16.dp),
                            )
                            Text(
                                text = res.title,
                                style = MaterialTheme.typography.titleLarge,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = res.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                            )
                        }
                        is ShazamMatchResult.NoMatch -> {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = res.reason,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                        }
                        is ShazamMatchResult.Error -> {
                            Text(
                                text = res.reason,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.secondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                        null -> Unit
                    }
                }
            }
        },
        confirmButton = {
            val matched = state.matchResult as? ShazamMatchResult.Matched
            if (matched != null) {
                Button(
                    onClick = {
                        onDismiss()
                        onSearchAndPlay(matched.searchQuery)
                    },
                    modifier = Modifier.testTag("shazam_search_play_button"),
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_search_and_play))
                }
            } else if (!state.isListening) {
                Button(
                    onClick = onRetryListen,
                    modifier = Modifier.testTag("shazam_retry_button"),
                ) {
                    Text("Listen Again")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
