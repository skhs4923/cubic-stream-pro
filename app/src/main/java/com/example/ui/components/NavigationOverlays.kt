package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.cloud.CloudSyncState
import com.example.data.cloud.CloudSyncStatus

@Composable
fun CreateActionSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onCreatePlaylistFolder: (String) -> Unit = {},
    onImportCsv: () -> Unit,
    onImportSpotifyPlaylist: (String) -> Unit = {},
    onImportPlaylistFile: () -> Unit = {},
    onImportLocalAudio: () -> Unit,
    onOpenRewind: () -> Unit,
    onOpenSoundCapsule: () -> Unit = {},
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
) {
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showSpotifyImportDialog by remember { mutableStateOf(false) }
    var playlistNameDraft by remember { mutableStateOf("") }
    var spotifyUrlDraft by remember { mutableStateOf("") }

    if (showCreateFolderDialog) {
        PlaylistFolderNameDialog(
            title = stringResource(R.string.action_new_playlist_folder),
            confirmLabel = "Create",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                onCreatePlaylistFolder(name)
                showCreateFolderDialog = false
                onDismiss()
            },
        )
    }

    if (showSpotifyImportDialog) {
        AlertDialog(
            onDismissRequest = { showSpotifyImportDialog = false },
            title = { Text("Import from Spotify") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste a public Spotify playlist link:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = spotifyUrlDraft,
                        onValueChange = { spotifyUrlDraft = it },
                        placeholder = { Text("https://open.spotify.com/playlist/...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("spotify_playlist_url_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = spotifyUrlDraft.trim()
                        if (trimmed.isNotEmpty()) {
                            onImportSpotifyPlaylist(trimmed)
                            spotifyUrlDraft = ""
                            showSpotifyImportDialog = false
                            onDismiss()
                        }
                    },
                    modifier = Modifier.testTag("confirm_import_spotify_button"),
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSpotifyImportDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text(stringResource(R.string.action_create_playlist)) },
            text = {
                OutlinedTextField(
                    value = playlistNameDraft,
                    onValueChange = { playlistNameDraft = it },
                    placeholder = { Text("Late Night Drive, Gym Mix…") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_playlist_name_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (playlistNameDraft.isNotBlank()) {
                            onCreatePlaylist(playlistNameDraft.trim())
                            playlistNameDraft = ""
                            showCreatePlaylistDialog = false
                            onDismiss()
                        }
                    },
                    modifier = Modifier.testTag("confirm_create_playlist_button"),
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
    ) {
        BackHandler(enabled = visible) { onDismiss() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .clickable(enabled = false) {}
                    .testTag("create_action_sheet"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.28f)),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.nav_create),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }

                    CreateSheetRow(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        title = "Playlist",
                        subtitle = "Create a new playlist for songs and downloads",
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = { showCreatePlaylistDialog = true },
                        testTag = "create_sheet_new_playlist",
                    )
                    CreateSheetRow(
                        icon = Icons.Rounded.CreateNewFolder,
                        title = stringResource(R.string.action_new_playlist_folder),
                        subtitle = "Group playlists together inside Your Library",
                        accent = Color(0xFF60A5FA),
                        onClick = { showCreateFolderDialog = true },
                        testTag = "create_sheet_new_folder",
                    )
                    CreateSheetRow(
                        icon = Icons.Rounded.TableChart,
                        title = "Import CSV Playlist",
                        subtitle = "Match and import tracks from a CSV file",
                        accent = Color(0xFF38BDF8),
                        onClick = {
                            onDismiss()
                            onImportCsv()
                        },
                        testTag = "create_sheet_import_csv",
                    )
                    CreateSheetRow(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        title = "Import from Spotify",
                        subtitle = "Paste a public Spotify playlist URL to import tracks",
                        accent = Color(0xFF1DB954),
                        onClick = { showSpotifyImportDialog = true },
                        testTag = "create_sheet_import_spotify",
                    )
                    CreateSheetRow(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        title = stringResource(R.string.action_import_playlist_file),
                        subtitle = "Import tracks from a standard .m3u, .m3u8, or .json playlist",
                        accent = Color(0xFF1DB954),
                        onClick = {
                            onDismiss()
                            onImportPlaylistFile()
                        },
                        testTag = "create_sheet_import_m3u_json",
                    )
                    CreateSheetRow(
                        icon = Icons.Rounded.FileUpload,
                        title = "Import Audio Files",
                        subtitle = "Add MP3, FLAC, M4A, or WAV from your device",
                        accent = Color(0xFFA78BFA),
                        onClick = {
                            onDismiss()
                            onImportLocalAudio()
                        },
                        testTag = "create_sheet_import_audio",
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        modifier = Modifier.padding(vertical = 6.dp),
                    )

                    CreateSheetRow(
                        icon = Icons.Rounded.AutoGraph,
                        title = stringResource(R.string.sound_capsule_title),
                        subtitle = stringResource(R.string.sound_capsule_subtitle),
                        accent = Color(0xFF34D399),
                        onClick = {
                            onDismiss()
                            onOpenSoundCapsule()
                        },
                        testTag = "create_sheet_sound_capsule",
                    )
                    CreateSheetRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = stringResource(R.string.rewind_title),
                        subtitle = "View your listening recap and top mix",
                        accent = Color(0xFFFFB703),
                        onClick = {
                            onDismiss()
                            onOpenRewind()
                        },
                        testTag = "create_sheet_rewind",
                    )
                    CreateSheetRow(
                        icon = Icons.Rounded.Backup,
                        title = stringResource(R.string.action_export_backup),
                        subtitle = "Save playlists, history, and settings to a ZIP file",
                        accent = Color(0xFF81C784),
                        onClick = {
                            onDismiss()
                            onExportBackup()
                        },
                        testTag = "create_sheet_export_backup",
                    )
                    CreateSheetRow(
                        icon = Icons.Rounded.Restore,
                        title = stringResource(R.string.action_restore_backup),
                        subtitle = "Restore your library from a backup ZIP",
                        accent = Color(0xFF64B5F6),
                        onClick = {
                            onDismiss()
                            onRestoreBackup()
                        },
                        testTag = "create_sheet_restore_backup",
                    )
                }
            }
        }
    }
}

@Composable
private fun CreateSheetRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SettingsOverlayScreen(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
        exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
    ) {
        BackHandler(enabled = visible) { onDismiss() }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("settings_overlay_screen"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("settings_overlay_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Box(modifier = Modifier.weight(1f)) {
                content()
            }
        }
    }
}

data class SpotifyNavDestination(
    val id: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

/**
 * 56dp Spotify-grade translucent top bar (#121212) with #1DB954 circular brand badge + black
 * music icon + "Music Stream Pro" title on the left and a compact white "Sign in" / user avatar
 * pill on the right.
 */
@Composable
fun MusicStreamProTopBar(
    userDisplayName: String?,
    cloudSyncState: CloudSyncState = CloudSyncState(),
    onBrandClick: () -> Unit,
    onProfilePillClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resolvedName = cloudSyncState.displayName?.takeIf { it.isNotBlank() }
        ?: cloudSyncState.email?.substringBefore('@')?.takeIf { it.isNotBlank() }
        ?: userDisplayName?.takeIf { it.isNotBlank() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(com.example.ui.theme.SpotifyCanvas.copy(alpha = 0.94f))
            .statusBarsPadding()
            .testTag("music_stream_pro_top_bar"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onBrandClick)
                    .padding(end = 8.dp, top = 4.dp, bottom = 4.dp)
                    .testTag("top_bar_brand_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val seasonalEvent = rememberSeasonalEvent()
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(
                        id = when (seasonalEvent) {
                            SeasonalEvent.NEW_YEAR -> R.drawable.ic_music_stream_pro_logo_new_year
                            SeasonalEvent.WINTER -> R.drawable.ic_music_stream_pro_logo_winter
                            SeasonalEvent.NONE -> R.drawable.ic_music_stream_pro_logo
                        },
                    ),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp,
                    ),
                    color = com.example.ui.theme.SpotifyTextPrimary,
                    maxLines = 1,
                )
            }

            if (resolvedName.isNullOrBlank()) {
                Surface(
                    color = Color.White,
                    shape = CircleShape,
                    modifier = Modifier
                        .height(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onProfilePillClick)
                        .testTag("top_bar_sign_in_pill"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (cloudSyncState.status == CloudSyncStatus.SIGNING_IN) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = Color.Black,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = if (cloudSyncState.status == CloudSyncStatus.SIGNING_IN) {
                                stringResource(R.string.cloud_sync_status_signing_in)
                            } else {
                                stringResource(R.string.action_sign_in)
                            },
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            color = Color.Black,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                val initial = resolvedName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "M"
                Surface(
                    color = com.example.ui.theme.SpotifySurfaceElevated,
                    shape = CircleShape,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (cloudSyncState.isSignedIn) {
                            com.example.ui.theme.SpotifyGreen.copy(alpha = 0.45f)
                        } else {
                            com.example.ui.theme.SpotifyHairlineBorder
                        },
                    ),
                    modifier = Modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onProfilePillClick)
                        .testTag("top_bar_user_avatar_pill"),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 4.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(com.example.ui.theme.SpotifyGreen),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = initial,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                                color = Color.Black,
                            )
                        }
                        Text(
                            text = resolvedName.trim().take(14),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                        )
                        if (cloudSyncState.isSignedIn) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (cloudSyncState.status == CloudSyncStatus.ERROR) {
                                            Color(0xFFF59E0B)
                                        } else {
                                            com.example.ui.theme.SpotifyGreen
                                        },
                                    ),
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(
            color = com.example.ui.theme.SpotifyHairlineBorder,
            thickness = 0.5.dp,
        )
    }
}

/**
 * Clean 64dp Spotify Bottom Navigation Bar (#121212, hairline top border, 5 tabs) that respects
 * WindowInsets.navigationBars so system gesture bars never overlap icons or labels.
 */
@Composable
fun SpotifyBottomNavBar(
    destinations: List<SpotifyNavDestination>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(com.example.ui.theme.SpotifyCanvas)
            .testTag("spotify_bottom_nav_bar"),
    ) {
        HorizontalDivider(
            color = com.example.ui.theme.SpotifyHairlineBorder,
            thickness = 0.75.dp,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(64.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            destinations.forEach { dest ->
                val isSelected = dest.id == selectedId
                val tint = if (isSelected) com.example.ui.theme.SpotifyTextPrimary else com.example.ui.theme.SpotifyTextMuted
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(dest.id) }
                        .testTag(dest.testTag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (isSelected) dest.selectedIcon else dest.unselectedIcon,
                        contentDescription = dest.label,
                        tint = if (isSelected) com.example.ui.theme.SpotifyGreen else com.example.ui.theme.SpotifyTextSecondary,
                        modifier = Modifier.size(23.dp),
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = dest.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = tint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun ProfileSignInDialog(
    currentName: String?,
    cloudSyncState: CloudSyncState = CloudSyncState(),
    onDismiss: () -> Unit,
    onGoogleSignIn: () -> Unit = {},
    onGoogleBrowserSignIn: () -> Unit = {},
    onCloudSignOut: () -> Unit = {},
    onCloudSyncNow: () -> Unit = {},
    onSaveProfileName: (String?) -> Unit,
    onOpenSettingsTab: () -> Unit,
    onSaveFirebaseApiKey: (String) -> Unit = {},
) {
    var draftName by remember(currentName) { mutableStateOf(currentName.orEmpty()) }
    var draftApiKey by remember { mutableStateOf("") }
    val statusBadgeText = when (cloudSyncState.status) {
        CloudSyncStatus.SYNCED -> stringResource(R.string.cloud_sync_status_live)
        CloudSyncStatus.SYNCING -> stringResource(R.string.cloud_sync_status_syncing)
        CloudSyncStatus.SIGNING_IN -> stringResource(R.string.cloud_sync_status_signing_in)
        CloudSyncStatus.NOT_CONFIGURED -> stringResource(R.string.cloud_sync_status_setup)
        CloudSyncStatus.ERROR -> "Sync error"
        CloudSyncStatus.SIGNED_OUT -> stringResource(R.string.cloud_sync_status_signed_out)
    }
    val statusIcon = when (cloudSyncState.status) {
        CloudSyncStatus.SYNCED -> Icons.Rounded.CloudDone
        CloudSyncStatus.SYNCING, CloudSyncStatus.SIGNING_IN -> Icons.Rounded.CloudSync
        else -> Icons.Rounded.CloudOff
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = com.example.ui.theme.SpotifySurfaceCard,
        title = {
            Text(
                text = if (cloudSyncState.isSignedIn) {
                    "Music Stream Pro Cloud"
                } else {
                    "Sign in to Music Stream Pro"
                },
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    color = com.example.ui.theme.SpotifySurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = null,
                                tint = if (cloudSyncState.status == CloudSyncStatus.SYNCED) {
                                    com.example.ui.theme.SpotifyGreen
                                } else {
                                    com.example.ui.theme.SpotifyTextSecondary
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (cloudSyncState.isSignedIn) {
                                        cloudSyncState.displayName?.ifBlank { null }
                                            ?: cloudSyncState.email
                                            ?: "Signed in"
                                    } else {
                                        stringResource(R.string.cloud_sync_title)
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                                Text(
                                    text = if (cloudSyncState.isSignedIn && !cloudSyncState.email.isNullOrBlank()) {
                                        "${cloudSyncState.email} • $statusBadgeText"
                                    } else {
                                        statusBadgeText
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = com.example.ui.theme.SpotifyTextSecondary,
                                )
                            }
                        }

                        if (!cloudSyncState.errorMessage.isNullOrBlank()) {
                            Surface(
                                color = Color(0xFF3F1616),
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    Color(0xFFF87171).copy(alpha = 0.45f),
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("profile_dialog_cloud_error_banner"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = "Sign-in error",
                                        tint = Color(0xFFFCA5A5),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "Sign-In Diagnostic",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = Color(0xFFFCA5A5),
                                        )
                                        Text(
                                            text = cloudSyncState.errorMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFFECACA),
                                        )
                                    }
                                }
                            }
                        } else if (!cloudSyncState.statusMessage.isNullOrBlank()) {
                            Text(
                                text = cloudSyncState.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = com.example.ui.theme.SpotifyTextSecondary,
                            )
                        }

                        if (!cloudSyncState.isConfigured) {
                            OutlinedTextField(
                                value = draftApiKey,
                                onValueChange = { draftApiKey = it },
                                label = { Text("Firebase Web API Key") },
                                placeholder = { Text("AIza...") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("profile_dialog_firebase_api_key_input"),
                            )
                            Button(
                                onClick = { onSaveFirebaseApiKey(draftApiKey) },
                                enabled = draftApiKey.isNotBlank(),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                    containerColor = com.example.ui.theme.SpotifyGreen,
                                    contentColor = Color.Black,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("profile_dialog_save_api_key_button"),
                            ) {
                                Text("Save API Key & Enable Sign-In", fontWeight = FontWeight.Bold)
                            }
                        }

                        if (cloudSyncState.isSignedIn) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = onCloudSyncNow,
                                    enabled = cloudSyncState.status != CloudSyncStatus.SYNCING,
                                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                        containerColor = com.example.ui.theme.SpotifyGreen,
                                        contentColor = Color.Black,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("profile_dialog_sync_now_button"),
                                ) {
                                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.cloud_sync_now), fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = onCloudSignOut,
                                    modifier = Modifier.testTag("profile_dialog_cloud_sign_out_button"),
                                ) {
                                    Text(stringResource(R.string.cloud_sync_sign_out))
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = onGoogleSignIn,
                                    enabled = cloudSyncState.status != CloudSyncStatus.SIGNING_IN,
                                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                        containerColor = Color.White,
                                        contentColor = Color.Black,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("profile_dialog_google_sign_in_button"),
                                ) {
                                    if (cloudSyncState.status == CloudSyncStatus.SIGNING_IN) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = Color.Black,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(
                                        text = stringResource(R.string.cloud_sync_sign_in_google),
                                        fontWeight = FontWeight.Bold,
                                    )
                                }

                                if (cloudSyncState.recommendBrowserSignIn || !cloudSyncState.errorMessage.isNullOrBlank()) {
                                    Button(
                                        onClick = onGoogleBrowserSignIn,
                                        enabled = cloudSyncState.status != CloudSyncStatus.SIGNING_IN,
                                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                            containerColor = com.example.ui.theme.SpotifyGreen,
                                            contentColor = Color.Black,
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("profile_dialog_google_browser_sign_in_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.OpenInBrowser,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.cloud_sync_continue_google_browser),
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = onGoogleBrowserSignIn,
                                        enabled = cloudSyncState.status != CloudSyncStatus.SIGNING_IN,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("profile_dialog_google_browser_sign_in_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.OpenInBrowser,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.cloud_sync_continue_google_browser),
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (!cloudSyncState.isSignedIn) {
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        label = { Text("Local display name (optional)") },
                        placeholder = { Text("e.g. Alex") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_display_name_input"),
                    )
                }

                TextButton(
                    onClick = {
                        onDismiss()
                        onOpenSettingsTab()
                    },
                    modifier = Modifier.testTag("profile_dialog_open_settings"),
                ) {
                    Text("Cloud Sync, Audio Engine & Theme Settings")
                }
            }
        },
        confirmButton = {
            if (!cloudSyncState.isSignedIn) {
                Button(
                    onClick = {
                        onSaveProfileName(draftName.trim().ifBlank { null })
                        onDismiss()
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = com.example.ui.theme.SpotifyGreen,
                        contentColor = Color.Black,
                    ),
                    modifier = Modifier.testTag("profile_dialog_save_button"),
                ) {
                    Text("Save Local", fontWeight = FontWeight.Bold)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_close))
                }
            }
        },
        dismissButton = {
            if (!cloudSyncState.isSignedIn) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        },
    )
}

