package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.system.ReleaseCheckState
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.SpotifySurfaceElevated
import com.example.ui.theme.SpotifyTextPrimary
import com.example.ui.theme.SpotifyTextSecondary

@Composable
fun UpdateAvailableDialog(
    visible: Boolean,
    releaseCheckState: ReleaseCheckState,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenGitHub: (String) -> Unit,
) {
    if (!visible) return

    val tag = releaseCheckState.latestTag ?: return
    val hasDownloaded = releaseCheckState.downloadedApkPath != null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SpotifySurfaceElevated,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(SpotifyGreen.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdateAlt,
                    contentDescription = null,
                    tint = SpotifyGreen,
                    modifier = Modifier.size(26.dp),
                )
            }
        },
        title = {
            Text(
                text = "${stringResource(R.string.update_dialog_title)} ($tag)",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = SpotifyTextPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Installed v${releaseCheckState.currentVersion} (code ${BuildConfig.VERSION_CODE}) → $tag",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = SpotifyGreen,
                )

                val notes = releaseCheckState.releaseNotes
                if (!notes.isNullOrBlank()) {
                    Text(
                        text = notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = SpotifyTextSecondary,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = releaseCheckState.statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = SpotifyTextPrimary.copy(alpha = 0.9f),
                )

                if (releaseCheckState.isDownloading) {
                    LinearProgressIndicator(
                        progress = { (releaseCheckState.downloadProgress / 100f).coerceIn(0f, 1f) },
                        color = SpotifyGreen,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                }
            }
        },
        confirmButton = {
            when {
                hasDownloaded && !releaseCheckState.isDownloading -> {
                    Button(
                        onClick = onInstall,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SpotifyGreen,
                            contentColor = Color.Black,
                        ),
                        modifier = Modifier.testTag("update_dialog_install_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdateAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.update_dialog_install), fontWeight = FontWeight.Bold)
                    }
                }
                releaseCheckState.apkDownloadUrl != null -> {
                    Button(
                        onClick = onDownload,
                        enabled = !releaseCheckState.isDownloading,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SpotifyGreen,
                            contentColor = Color.Black,
                        ),
                        modifier = Modifier.testTag("update_dialog_download_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (releaseCheckState.isDownloading) {
                                "${releaseCheckState.downloadProgress}%"
                            } else {
                                stringResource(R.string.update_dialog_download)
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                else -> {
                    Button(
                        onClick = { onOpenGitHub(releaseCheckState.releaseUrl) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SpotifyGreen,
                            contentColor = Color.Black,
                        ),
                        modifier = Modifier.testTag("update_dialog_github_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.update_dialog_github), fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("update_dialog_later_button"),
                ) {
                    Text(
                        stringResource(R.string.update_dialog_later),
                        color = SpotifyTextSecondary,
                    )
                }
            }
        },
    )
}
