package com.example.ui.components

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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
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
import com.cubicmusic.extensions.lyrics.LrcAndKaraokeParser
import com.cubicmusic.extensions.shazam.ShazamMatchResult
import com.example.R
import com.example.data.AudioTrack
import com.example.ui.CsvImportBubbleState
import com.example.ui.LyricsUiState
import com.example.ui.ShazamUiState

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
) {
    AnimatedVisibility(
        visible = visible && track != null,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
    ) {
        BackHandler(enabled = visible) { onDismiss() }

        val currentTrack = track ?: return@AnimatedVisibility
        var showEditorDialog by remember(currentTrack.mediaId) { mutableStateOf(false) }
        var editorDraft by remember(currentTrack.mediaId) { mutableStateOf("") }

        val lines = lyricsState.result?.lines.orEmpty()
        val isSynced = lyricsState.result?.isSynced == true
        val activeIndex = remember(lines, positionMs, isSynced) {
            if (!isSynced || lines.isEmpty()) -1
            else lines.indexOfLast { positionMs >= it.startMs }.coerceAtLeast(0)
        }
        val listState = rememberLazyListState()

        LaunchedEffect(activeIndex, currentTrack.mediaId) {
            if (activeIndex >= 0 && activeIndex < lines.size) {
                runCatching {
                    listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                }
            }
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
                                if (lyricsState.result?.hasWordTiming == true) append(" • KARAOKE")
                                if (lyricsState.isEditedByUser) append(" • EDITED")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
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

                // Provider Picker Row (LRCLIB, SimpMusic, YouTube TimedText)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        LyricsProviderId.LRCLIB to "LRCLIB",
                        LyricsProviderId.SIMPMUSIC to "SimpMusic",
                        LyricsProviderId.YOUTUBE_TIMEDTEXT to "YouTube",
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

                // Lyrics Tools Toolbar (Fetch from SimpMusic, Romanize, Translate, Edit)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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
                    FilterChip(
                        selected = lyricsState.showRomanized,
                        onClick = onToggleRomanize,
                        label = { Text(stringResource(R.string.action_romanize)) },
                        modifier = Modifier.testTag("lyrics_romanize_button"),
                    )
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
                                    text = stringResource(R.string.lyrics_empty_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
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
                                    LyricLineItem(
                                        line = line,
                                        isActive = isActive,
                                        isSynced = isSynced,
                                        positionMs = positionMs,
                                        showRomanized = lyricsState.showRomanized,
                                        showTranslated = lyricsState.showTranslated,
                                        onClick = {
                                            if (isSynced && line.startMs >= 0L) {
                                                onSeekTo(line.startMs)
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
    isActive: Boolean,
    isSynced: Boolean,
    positionMs: Long,
    showRomanized: Boolean,
    showTranslated: Boolean,
    onClick: () -> Unit,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val spokenColor = MaterialTheme.colorScheme.onBackground
    val dimColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = isSynced, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        if (isActive && line.words.isNotEmpty()) {
            // Word-by-word karaoke highlighting
            val karaokeText = buildAnnotatedString {
                line.words.forEachIndexed { i, word ->
                    if (i > 0) append(" ")
                    val color = when {
                        positionMs in word.startMs..word.endMs -> activeColor
                        positionMs > word.endMs -> spokenColor
                        else -> dimColor
                    }
                    withStyle(
                        SpanStyle(
                            color = color,
                            fontWeight = if (positionMs >= word.startMs) FontWeight.Bold else FontWeight.Medium,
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
                text = line.text,
                style = if (isActive) {
                    MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                } else {
                    MaterialTheme.typography.titleMedium
                },
                color = if (isActive || !isSynced) spokenColor else dimColor,
            )
        }

        if (showRomanized && !line.romanizedText.isNullOrBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = line.romanizedText.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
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
