package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.DownloadStatus
import com.example.playback.ActiveDownloadState

sealed interface TrackDownloadVisualState {
    data object NotDownloaded : TrackDownloadVisualState
    data object Queued : TrackDownloadVisualState
    data class Downloading(val percent: Int) : TrackDownloadVisualState
    data class Paused(val percent: Int) : TrackDownloadVisualState
    data object Downloaded : TrackDownloadVisualState
    data class Failed(val reason: String?) : TrackDownloadVisualState
}

fun resolveTrackDownloadState(
    mediaId: String,
    activeDownloads: Map<String, ActiveDownloadState>,
    downloadEntries: Map<String, DownloadEntryEntity>,
): TrackDownloadVisualState {
    val active = activeDownloads[mediaId]
    if (active != null) {
        return when {
            active.isPaused -> TrackDownloadVisualState.Paused(active.progressPercent)
            active.isQueued -> TrackDownloadVisualState.Queued
            else -> TrackDownloadVisualState.Downloading(active.progressPercent)
        }
    }
    val entry = downloadEntries[mediaId] ?: return TrackDownloadVisualState.NotDownloaded
    return when (entry.status) {
        DownloadStatus.COMPLETED -> TrackDownloadVisualState.Downloaded
        DownloadStatus.QUEUED -> TrackDownloadVisualState.Queued
        DownloadStatus.DOWNLOADING -> TrackDownloadVisualState.Downloading(entry.progressPercent)
        DownloadStatus.FAILED, DownloadStatus.CORRUPT -> TrackDownloadVisualState.Failed(entry.errorMessage)
        else -> TrackDownloadVisualState.NotDownloaded
    }
}

@Composable
fun TrackDownloadActionIcon(
    state: TrackDownloadVisualState,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        is TrackDownloadVisualState.NotDownloaded -> {
            IconButton(onClick = onDownload, modifier = modifier) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = stringResource(R.string.action_download),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        is TrackDownloadVisualState.Queued -> {
            IconButton(onClick = onCancel, modifier = modifier) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = "Queued for download",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        is TrackDownloadVisualState.Downloading -> {
            IconButton(onClick = onCancel, modifier = modifier) {
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { (state.percent / 100f).coerceIn(0.05f, 1f) },
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = "${state.percent}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        is TrackDownloadVisualState.Paused -> {
            IconButton(onClick = onDownload, modifier = modifier) {
                Icon(
                    imageVector = Icons.Rounded.PauseCircleOutline,
                    contentDescription = "Download paused",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        is TrackDownloadVisualState.Downloaded -> {
            IconButton(onClick = onRemove, modifier = modifier) {
                Icon(
                    imageVector = Icons.Rounded.DownloadDone,
                    contentDescription = stringResource(R.string.action_remove_download),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        is TrackDownloadVisualState.Failed -> {
            IconButton(onClick = onDownload, modifier = modifier) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = stringResource(R.string.action_retry_download),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
fun DownloadDropdownMenuItem(
    state: TrackDownloadVisualState,
    onDismissMenu: () -> Unit,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
    onCancel: () -> Unit,
    notDownloadedLabel: String? = null,
    testTag: String? = null,
) {
    val label = when (state) {
        is TrackDownloadVisualState.NotDownloaded -> notDownloadedLabel ?: stringResource(R.string.action_download)
        is TrackDownloadVisualState.Queued -> "Queued — Tap to Cancel"
        is TrackDownloadVisualState.Downloading -> "Downloading ${state.percent}% — Cancel"
        is TrackDownloadVisualState.Paused -> "Paused (${state.percent}%) — Resume"
        is TrackDownloadVisualState.Downloaded -> stringResource(R.string.action_remove_download)
        is TrackDownloadVisualState.Failed -> stringResource(R.string.action_retry_download)
    }

    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = {
            when (state) {
                is TrackDownloadVisualState.NotDownloaded -> Icon(Icons.Rounded.Download, contentDescription = null)
                is TrackDownloadVisualState.Queued -> Icon(Icons.Rounded.Schedule, contentDescription = null)
                is TrackDownloadVisualState.Downloading -> CircularProgressIndicator(
                    progress = { (state.percent / 100f).coerceIn(0.05f, 1f) },
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
                is TrackDownloadVisualState.Paused -> Icon(Icons.Rounded.PauseCircleOutline, contentDescription = null)
                is TrackDownloadVisualState.Downloaded -> Icon(
                    Icons.Rounded.DownloadDone,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                is TrackDownloadVisualState.Failed -> Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        },
        onClick = {
            onDismissMenu()
            when (state) {
                is TrackDownloadVisualState.NotDownloaded,
                is TrackDownloadVisualState.Paused,
                is TrackDownloadVisualState.Failed,
                -> onDownload()
                is TrackDownloadVisualState.Queued,
                is TrackDownloadVisualState.Downloading,
                -> onCancel()
                is TrackDownloadVisualState.Downloaded -> onRemove()
            }
        },
        modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier,
    )
}

@Composable
fun PlaylistDownloadControlsSection(
    trackMediaIds: List<String>,
    activeDownloads: Map<String, ActiveDownloadState>,
    downloadEntries: Map<String, DownloadEntryEntity>,
    isDownloadsPaused: Boolean,
    onDownloadPlaylist: () -> Unit,
    onPauseDownloads: () -> Unit,
    onResumeDownloads: () -> Unit,
    onCancelPlaylistDownloads: () -> Unit,
    onRemoveAllPlaylistDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (trackMediaIds.isEmpty()) return

    val totalCount = trackMediaIds.size
    val downloadedCount = trackMediaIds.count { id ->
        downloadEntries[id]?.status == DownloadStatus.COMPLETED
    }
    val activeForPlaylist = trackMediaIds.mapNotNull { activeDownloads[it] }
    val hasActive = activeForPlaylist.isNotEmpty()
    val allDownloaded = downloadedCount == totalCount && totalCount > 0

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!allDownloaded) {
                FilledTonalButton(
                    onClick = onDownloadPlaylist,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("download_playlist_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (downloadedCount > 0) {
                            "Download Remaining (${totalCount - downloadedCount})"
                        } else {
                            stringResource(R.string.action_download_playlist)
                        },
                        maxLines = 1,
                    )
                }
            }
            if (downloadedCount > 0) {
                OutlinedButton(
                    onClick = onRemoveAllPlaylistDownloads,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("remove_all_playlist_downloads_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_remove_all_downloads), maxLines = 1)
                }
            }
        }

        if (hasActive || downloadedCount > 0) {
            val activePctAvg = if (activeForPlaylist.isNotEmpty()) {
                activeForPlaylist.sumOf { it.progressPercent } / (totalCount * 100f)
            } else {
                0f
            }
            val progressFraction = ((downloadedCount.toFloat() / totalCount.toFloat()) + activePctAvg).coerceIn(0f, 1f)

            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .testTag("playlist_download_progress_banner"),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (allDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    allDownloaded -> "Downloaded $downloadedCount / $totalCount • Ready Offline"
                                    hasActive && isDownloadsPaused -> "Paused • Downloaded $downloadedCount / $totalCount"
                                    hasActive -> "Downloaded $downloadedCount / $totalCount"
                                    else -> "Downloaded $downloadedCount / $totalCount"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (hasActive) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { if (isDownloadsPaused) onResumeDownloads() else onPauseDownloads() },
                                    modifier = Modifier.testTag("playlist_download_pause_resume_button"),
                                ) {
                                    Icon(
                                        imageVector = if (isDownloadsPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(if (isDownloadsPaused) R.string.action_resume else R.string.action_pause))
                                }
                                TextButton(
                                    onClick = onCancelPlaylistDownloads,
                                    modifier = Modifier.testTag("playlist_download_cancel_button"),
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(2.dp))
                                    Text(stringResource(R.string.action_cancel))
                                }
                            }
                        }
                    }
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp),
                    )
                }
            }
        }
    }
}
