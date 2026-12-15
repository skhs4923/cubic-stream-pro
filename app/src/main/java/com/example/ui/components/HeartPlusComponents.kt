package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AudioTrack

data class BulkLikeProgress(
    val completed: Int,
    val total: Int,
) {
    val fraction: Float
        get() = if (total <= 0) 1f else (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

/**
 * Cubic Music "Heart+" Bulk-Like action button + confirmation dialog + live progress indicator.
 *
 * Computes how many tracks in [tracks] are not yet in [favoriteMediaIds], prompts the user
 * ("Add X unliked songs to Favorites?"), and invokes [onConfirmBulkLike] to bulk-favorite
 * them in Room with visible progress.
 */
@Composable
fun HeartPlusActionButton(
    tracks: List<AudioTrack>,
    favoriteMediaIds: Set<String>,
    bulkLikeProgress: BulkLikeProgress?,
    onConfirmBulkLike: (List<AudioTrack>) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    testTag: String = "heart_plus_button",
) {
    val unlikedTracks = remember(tracks, favoriteMediaIds) {
        tracks.distinctBy { it.mediaId }.filter { it.mediaId !in favoriteMediaIds }
    }
    val unlikedCount = unlikedTracks.size
    val allLiked = tracks.isNotEmpty() && unlikedCount == 0
    val isRunning = bulkLikeProgress != null && bulkLikeProgress.total > 0

    var showConfirmDialog by remember { mutableStateOf(false) }

    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { if (!isRunning) showConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.heart_plus_dialog_title),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (unlikedCount == 1) {
                            "Add 1 unliked song to Favorites?"
                        } else {
                            "Add $unlikedCount unliked songs to Favorites?"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (isRunning && bulkLikeProgress != null) {
                        LinearProgressIndicator(
                            progress = { bulkLikeProgress.fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                        )
                        Text(
                            text = "Saving ${bulkLikeProgress.completed} / ${bulkLikeProgress.total}…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isRunning && unlikedCount > 0,
                    onClick = {
                        onConfirmBulkLike(unlikedTracks)
                        showConfirmDialog = false
                    },
                    modifier = Modifier.testTag("heart_plus_confirm_button"),
                ) {
                    Text(stringResource(R.string.heart_plus_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isRunning,
                    onClick = { showConfirmDialog = false },
                    modifier = Modifier.testTag("heart_plus_cancel_button"),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (isRunning && bulkLikeProgress != null) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
            shape = CircleShape,
            modifier = modifier.testTag("${testTag}_progress"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CircularProgressIndicator(
                    progress = { bulkLikeProgress.fraction.coerceAtLeast(0.1f) },
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "${bulkLikeProgress.completed}/${bulkLikeProgress.total}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    } else if (compact) {
        FilledTonalButton(
            onClick = {
                if (unlikedCount > 0) {
                    showConfirmDialog = true
                }
            },
            enabled = tracks.isNotEmpty() && !allLiked,
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = modifier.testTag(testTag),
        ) {
            HeartPlusIcon(allLiked = allLiked, sizeDp = 16)
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (allLiked) "Liked" else stringResource(R.string.action_heart_plus),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    } else {
        Surface(
            onClick = {
                if (unlikedCount > 0) {
                    showConfirmDialog = true
                }
            },
            enabled = tracks.isNotEmpty() && !allLiked,
            color = if (allLiked) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            shape = CircleShape,
            modifier = modifier.testTag(testTag),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                HeartPlusIcon(allLiked = allLiked, sizeDp = 18)
                Text(
                    text = if (allLiked) {
                        "All Liked"
                    } else {
                        "${stringResource(R.string.action_heart_plus)} ($unlikedCount)"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = if (allLiked) MaterialTheme.colorScheme.primary else Color.White,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HeartPlusIcon(
    allLiked: Boolean,
    sizeDp: Int,
) {
    Box(contentAlignment = Alignment.Center) {
        Icon(
            imageVector = if (allLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = stringResource(R.string.action_heart_plus),
            tint = if (allLiked) MaterialTheme.colorScheme.primary else Color.White,
            modifier = Modifier.size(sizeDp.dp),
        )
        if (!allLiked) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size((sizeDp * 0.55f).dp),
            )
        }
    }
}
