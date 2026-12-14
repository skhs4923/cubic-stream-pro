package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AudioTrack
import com.example.data.LocalSortOrder
import com.example.data.db.dao.PlaylistWithCount
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.SongEntity
import com.example.playback.ActiveDownloadState
import com.example.ui.LibrarySegment
import com.example.ui.LocalLibraryUiState
import com.example.ui.StorageOverviewState
import com.example.ui.components.AlphabetIndexScroller
import com.example.ui.components.DownloadDropdownMenuItem
import com.example.ui.components.TrackArtwork
import com.example.ui.components.TrackDownloadActionIcon
import com.example.ui.components.TrackDownloadVisualState
import com.example.ui.components.formatDurationMs
import com.example.ui.components.resolveTrackDownloadState
import com.example.ui.theme.ThemeSettings
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LocalLibraryScreen(
    libraryState: LocalLibraryUiState,
    listState: LazyListState,
    allSongsCount: Int,
    totalDurationMs: Long,
    dailyStreak: Int,
    themeSettings: ThemeSettings,
    storageOverview: StorageOverviewState,
    visibleSongs: List<SongEntity>,
    allSongs: List<SongEntity> = emptyList(),
    downloadedMediaIds: Set<String>,
    cachedMediaIds: Set<String>,
    activeDownloads: Map<String, ActiveDownloadState> = emptyMap(),
    downloadEntries: Map<String, DownloadEntryEntity> = emptyMap(),
    downloadedPlaylists: List<PlaylistWithCount> = emptyList(),
    corruptDownloads: List<DownloadEntryEntity>,
    playlists: List<PlaylistWithCount>,
    activeMediaId: String?,
    resolvingMediaId: String? = null,
    isPlaying: Boolean,
    onOpenSettings: () -> Unit = {},
    onOpenCreateSheet: () -> Unit = {},
    onOpenThemeDialog: () -> Unit,
    onQuickResume: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onScanDevice: () -> Unit,
    onImportAudioFiles: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSortOrderChange: (LocalSortOrder) -> Unit,
    onSelectSegment: (LibrarySegment) -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onTrackClick: (SongEntity) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onPlayNext: (AudioTrack) -> Unit,
    onAddToQueue: (AudioTrack) -> Unit,
    onAddToPlaylist: (Long, String, AudioTrack) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit = { _, _ -> },
    onDeletePlaylist: (Long, String) -> Unit = { _, _ -> },
    onPlayPlaylist: (Long) -> Unit = {},
    onRequestCustomArtwork: (String) -> Unit,
    onViewArtist: (String, String?) -> Unit,
    onViewAlbum: (String, String, String?) -> Unit,
    onOpenPlaylistDetail: (Long, String) -> Unit = { _, _ -> },
    onDownloadTrack: (AudioTrack) -> Unit = {},
    onSaveCachedTrack: (AudioTrack) -> Unit = onDownloadTrack,
    onSaveAllCached: (List<SongEntity>) -> Unit = {},
    isDownloadsPaused: Boolean = false,
    onPauseDownloads: () -> Unit = {},
    onResumeDownloads: () -> Unit = {},
    onCancelDownloads: (Collection<String>) -> Unit = {},
    onRemoveDownload: (String) -> Unit = {},
    onCancelDownload: (String) -> Unit = {},
    onRedownloadCorrupt: (String) -> Unit,
    onDeleteCorrupt: (String) -> Unit,
    onCleanUpCorrupt: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var playlistPickerTarget by remember { mutableStateOf<AudioTrack?>(null) }
    var renamePlaylistTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var deletePlaylistTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    var showPlaylistsOnly by rememberSaveable { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val songsById = remember(allSongs) { allSongs.associateBy { it.mediaId } }
    val searchQ = libraryState.searchQuery.trim().lowercase()
    val filteredPlaylists = remember(playlists, searchQ) {
        if (searchQ.isEmpty()) playlists else playlists.filter { it.playlist.name.lowercase().contains(searchQ) }
    }

    renamePlaylistTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renamePlaylistTarget = null },
            title = { Text("Rename Playlist") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    placeholder = { Text("Playlist name") },
                    modifier = Modifier.fillMaxWidth().testTag("rename_playlist_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = renameDraft.trim()
                        if (trimmed.isNotEmpty()) {
                            onRenamePlaylist(target.playlist.playlistId, trimmed)
                            renamePlaylistTarget = null
                        }
                    },
                    modifier = Modifier.testTag("confirm_rename_playlist_button"),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamePlaylistTarget = null }) { Text("Cancel") }
            },
        )
    }

    deletePlaylistTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deletePlaylistTarget = null },
            title = { Text("Delete Playlist?") },
            text = { Text("Delete \"${target.playlist.name}\"? Songs in your library won't be removed.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeletePlaylist(target.playlist.playlistId, target.playlist.name)
                        deletePlaylistTarget = null
                    },
                    modifier = Modifier.testTag("confirm_delete_playlist_button"),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deletePlaylistTarget = null }) { Text("Cancel") }
            },
        )
    }

    playlistPickerTarget?.let { targetTrack ->
        AlertDialog(
            onDismissRequest = { playlistPickerTarget = null },
            title = { Text("Add to Playlist") },
            text = {
                if (playlists.isEmpty()) {
                    Text("No playlists created yet. Tap Create in the bottom bar to start one.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        playlists.forEach { item ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        onAddToPlaylist(item.playlist.playlistId, item.playlist.name, targetTrack)
                                        playlistPickerTarget = null
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(item.playlist.name, style = MaterialTheme.typography.titleSmall, color = Color.White)
                                    Text(
                                        "${item.songCount} tracks",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { playlistPickerTarget = null }) { Text("Close") }
            },
        )
    }

    val showAlphabetScroller = !showPlaylistsOnly &&
        libraryState.selectedSegment != LibrarySegment.CORRUPT &&
        visibleSongs.size >= 10 &&
        (libraryState.sortOrder == LocalSortOrder.TITLE_ASC || libraryState.sortOrder == LocalSortOrder.ARTIST_ASC)
    val availableLetters = remember(visibleSongs, libraryState.sortOrder) {
        visibleSongs.mapNotNull { song ->
            val key = if (libraryState.sortOrder == LocalSortOrder.ARTIST_ASC) song.artist else song.title
            key.trim().firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() }
        }.distinct().sorted()
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .weight(1f)
            .fillMaxSize()
            .testTag("local_library_list"),
        contentPadding = PaddingValues(top = 12.dp, bottom = 128.dp),
    ) {
        // 1. Clean Spotify-Style Library Top Bar (Profile Avatar + "Your Library" + Search + Add)
        item(key = "library_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.primaryContainer,
                                    ),
                                ),
                            )
                            .clickable(onClick = onOpenSettings)
                            .testTag("library_profile_settings_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = stringResource(R.string.cd_profile_settings),
                            tint = Color.Black,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.nav_your_library),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            showSearchBar = !showSearchBar
                            if (!showSearchBar) onSearchQueryChange("")
                        },
                        modifier = Modifier.testTag("library_search_toggle_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search library",
                            tint = Color.White,
                        )
                    }
                    IconButton(
                        onClick = onOpenCreateSheet,
                        modifier = Modifier.testTag("library_add_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.nav_create),
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }
        }

        // Optional inline dark search input
        if (showSearchBar || libraryState.searchQuery.isNotEmpty()) {
            item(key = "library_search_bar") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .height(42.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (libraryState.searchQuery.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.search_local_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            BasicTextField(
                                value = libraryState.searchQuery,
                                onValueChange = onSearchQueryChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("local_search_input"),
                            )
                        }
                        if (libraryState.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchQueryChange("") },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_clear_search),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Pill Filter Row (Playlists, Songs, Downloaded, Cached, Corrupt, On Device)
        item(key = "library_pills") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryPillChip(
                    label = "Playlists (${playlists.size})",
                    selected = showPlaylistsOnly,
                    onClick = { showPlaylistsOnly = !showPlaylistsOnly },
                    testTag = "library_pill_playlists",
                )

                LibrarySegment.entries.forEach { seg ->
                    val count = when (seg) {
                        LibrarySegment.ALL_SONGS -> storageOverview.totalSongCount
                        LibrarySegment.DOWNLOADED -> storageOverview.downloadedCount
                        LibrarySegment.CACHED -> storageOverview.cachedCount
                        LibrarySegment.CORRUPT -> storageOverview.corruptCount
                        LibrarySegment.ON_DEVICE -> null
                    }
                    val label = if (count != null && count > 0) "${seg.label} ($count)" else seg.label
                    LibraryPillChip(
                        label = label,
                        selected = !showPlaylistsOnly && libraryState.selectedSegment == seg,
                        onClick = {
                            showPlaylistsOnly = false
                            onSelectSegment(seg)
                        },
                        testTag = "library_segment_${seg.name.lowercase()}",
                    )
                }
            }
        }

        // 3. Playlists View (or compact Playlists section when in All Songs)
        if (showPlaylistsOnly) {
            if (filteredPlaylists.isEmpty()) {
                item(key = "empty_playlists") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = if (searchQ.isNotEmpty()) "No matching playlists" else "No playlists yet",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        Text(
                            text = if (searchQ.isNotEmpty()) "Try a different search query." else "Create your first playlist or import a CSV from the Create button.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(filteredPlaylists, key = { "pl_row_${it.playlist.playlistId}" }) { item ->
                    PlaylistLibraryRow(
                        item = item,
                        onOpen = { onOpenPlaylistDetail(item.playlist.playlistId, item.playlist.name) },
                        onPlay = { onPlayPlaylist(item.playlist.playlistId) },
                        onRename = {
                            renameDraft = item.playlist.name
                            renamePlaylistTarget = item
                        },
                        onDelete = { deletePlaylistTarget = item },
                    )
                }
            }
        } else if (libraryState.selectedSegment == LibrarySegment.CORRUPT) {
            // 4. Isolated Corrupt Files Segment
            if (corruptDownloads.isEmpty()) {
                item(key = "no_corrupt_files") {
                    Text(
                        text = "All downloaded files passed integrity verification. 0 corrupt files.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    )
                }
            } else {
                item(key = "corrupt_cleanup_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Corrupt Files (${corruptDownloads.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.secondary,
                        )
                        TextButton(
                            onClick = onCleanUpCorrupt,
                            modifier = Modifier.testTag("clean_up_corrupt_button"),
                        ) {
                            Text(stringResource(R.string.action_clean_up_corrupt))
                        }
                    }
                }
                items(corruptDownloads, key = { "corrupt_${it.mediaId}" }) { corrupt ->
                    val matchedSong = songsById[corrupt.mediaId]
                    val displayTitle = matchedSong?.title ?: corrupt.mediaId
                    val displaySubtitle = listOfNotNull(
                        matchedSong?.artist,
                        corrupt.errorMessage ?: "Integrity check failed",
                    ).joinToString(" • ")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayTitle,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = displaySubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { onRedownloadCorrupt(corrupt.mediaId) }) { Text("Retry") }
                        TextButton(onClick = { onDeleteCorrupt(corrupt.mediaId) }) { Text("Clean Up") }
                    }
                }
            }
        } else {
            // Compact Playlists strip inside ALL_SONGS or DOWNLOADED
            val shownPlaylists = if (libraryState.selectedSegment == LibrarySegment.DOWNLOADED) {
                if (searchQ.isEmpty()) downloadedPlaylists else downloadedPlaylists.filter { it.playlist.name.lowercase().contains(searchQ) }
            } else if (libraryState.selectedSegment == LibrarySegment.ALL_SONGS) {
                if (searchQ.isEmpty()) playlists.take(4) else filteredPlaylists
            } else {
                emptyList()
            }

            if (shownPlaylists.isNotEmpty()) {
                items(shownPlaylists, key = { "inline_pl_${it.playlist.playlistId}" }) { pl ->
                    PlaylistLibraryRow(
                        item = pl,
                        subtitleOverride = if (libraryState.selectedSegment == LibrarySegment.DOWNLOADED) {
                            "Playlist • ${pl.songCount} tracks • Offline"
                        } else null,
                        onOpen = { onOpenPlaylistDetail(pl.playlist.playlistId, pl.playlist.name) },
                        onPlay = { onPlayPlaylist(pl.playlist.playlistId) },
                        onRename = {
                            renameDraft = pl.playlist.name
                            renamePlaylistTarget = pl
                        },
                        onDelete = { deletePlaylistTarget = pl },
                    )
                }
            }

            // Sort / Favorites + Play & Shuffle Action Row
            item(key = "library_sort_and_play") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LibraryPillChip(
                            label = stringResource(R.string.action_favorites_only),
                            selected = libraryState.favoritesOnly,
                            onClick = onToggleFavoritesOnly,
                            testTag = "filter_favorites_chip",
                        )
                        if (libraryState.selectedSegment == LibrarySegment.ON_DEVICE) {
                            LibraryPillChip(
                                label = stringResource(R.string.action_scan_device),
                                selected = false,
                                onClick = {
                                    if (libraryState.hasAudioPermission) onScanDevice() else onRequestAudioPermission()
                                },
                                testTag = "scan_device_button",
                            )
                            LibraryPillChip(
                                label = "Import",
                                selected = false,
                                onClick = onImportAudioFiles,
                                testTag = "import_audio_button",
                            )
                        }
                        LocalSortOrder.entries.forEach { order ->
                            LibraryPillChip(
                                label = order.label,
                                selected = libraryState.sortOrder == order,
                                onClick = { onSortOrderChange(order) },
                                testTag = "sort_chip_${order.name.lowercase()}",
                            )
                        }
                    }

                    if (visibleSongs.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconButton(
                                onClick = onShuffleAll,
                                modifier = Modifier.testTag("shuffle_all_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = stringResource(R.string.action_shuffle_all),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .clickable(onClick = onPlayAll)
                                    .testTag("play_all_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.action_play_all),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Permission notice only on On Device segment if permission not granted
            if (!libraryState.hasAudioPermission && libraryState.selectedSegment == LibrarySegment.ON_DEVICE) {
                item(key = "permission_banner") {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.permission_audio_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                            )
                            Text(
                                text = stringResource(R.string.permission_audio_rationale),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = onRequestAudioPermission,
                                shape = CircleShape,
                                modifier = Modifier.testTag("grant_audio_permission_button"),
                            ) {
                                Text(stringResource(R.string.action_grant_audio_permission))
                            }
                        }
                    }
                }
            }

            // Direct Cache-to-Offline Action Banner when viewing Cached songs
            if (libraryState.selectedSegment == LibrarySegment.CACHED && visibleSongs.isNotEmpty()) {
                item(key = "cached_save_action_banner") {
                    val cachedTrackIds = remember(visibleSongs) { visibleSongs.map { it.mediaId } }
                    val unsavedCount = remember(visibleSongs, downloadedMediaIds) {
                        visibleSongs.count { song ->
                            val isLocal = song.uri.startsWith("content://") ||
                                song.uri.startsWith("file://") ||
                                song.uri.startsWith("/")
                            !isLocal && song.mediaId !in downloadedMediaIds
                        }
                    }
                    val savedCount = (visibleSongs.size - unsavedCount).coerceAtLeast(0)
                    val activeCachedDownloads = remember(cachedTrackIds, activeDownloads) {
                        cachedTrackIds.mapNotNull { activeDownloads[it] }
                    }
                    val hasActiveCached = activeCachedDownloads.isNotEmpty()

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("cached_save_banner"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.cached_save_banner_title),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                    )
                                    Text(
                                        text = if (unsavedCount == 0) {
                                            "All ${visibleSongs.size} cached songs are saved offline"
                                        } else {
                                            stringResource(R.string.cached_save_banner_subtitle)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                if (unsavedCount > 0) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { onSaveAllCached(visibleSongs) }
                                            .testTag("save_all_cached_button"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = "Save All ($unsavedCount)",
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                } else {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                        shape = CircleShape,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DownloadDone,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = "Saved Offline",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }

                            if (hasActiveCached) {
                                val activePctAvg = activeCachedDownloads.sumOf { it.progressPercent } /
                                    (visibleSongs.size.coerceAtLeast(1) * 100f)
                                val progressFraction = ((savedCount.toFloat() / visibleSongs.size.coerceAtLeast(1).toFloat()) + activePctAvg)
                                    .coerceIn(0f, 1f)

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = if (isDownloadsPaused) {
                                                "Paused • Saved $savedCount / ${visibleSongs.size}"
                                            } else {
                                                "Saving offline • $savedCount / ${visibleSongs.size}"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(
                                                onClick = { if (isDownloadsPaused) onResumeDownloads() else onPauseDownloads() },
                                                modifier = Modifier.testTag("cached_save_pause_resume_button"),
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
                                                onClick = { onCancelDownloads(cachedTrackIds) },
                                                modifier = Modifier.testTag("cached_save_cancel_button"),
                                            ) {
                                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(2.dp))
                                                Text(stringResource(R.string.action_cancel))
                                            }
                                        }
                                    }
                                    LinearProgressIndicator(
                                        progress = { progressFraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(CircleShape),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Borderless Track Rows or Empty State
            if (visibleSongs.isEmpty() && !libraryState.isScanning) {
                item(key = "empty_state") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp),
                        )
                        Text(
                            text = if (libraryState.favoritesOnly) "No favorites yet" else "Nothing in ${libraryState.selectedSegment.label}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        Text(
                            text = "Play songs from Home or Search, download tracks for offline listening, or import local audio.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(
                    items = visibleSongs,
                    key = { it.mediaId },
                ) { song ->
                    val isCurrent = song.mediaId == activeMediaId
                    val audioTrack = song.toAudioTrack()
                    val dlState = resolveTrackDownloadState(song.mediaId, activeDownloads, downloadEntries)
                    val isCachedTrack = cachedMediaIds.contains(song.mediaId)
                    BorderlessLibrarySongRow(
                        song = song,
                        resolvedArtworkUri = audioTrack.artworkUri,
                        isActive = isCurrent,
                        isResolving = song.mediaId == resolvingMediaId,
                        isPlaying = isCurrent && isPlaying,
                        isLocalTrack = audioTrack.isLocal,
                        isDownloaded = downloadedMediaIds.contains(song.mediaId),
                        isCached = isCachedTrack,
                        downloadState = dlState,
                        onClick = { onTrackClick(song) },
                        onToggleFavorite = { onToggleFavorite(song.mediaId) },
                        onPlayNext = { onPlayNext(audioTrack) },
                        onAddToQueue = { onAddToQueue(audioTrack) },
                        onAddToPlaylist = { playlistPickerTarget = audioTrack },
                        onDownload = {
                            if (isCachedTrack) onSaveCachedTrack(audioTrack) else onDownloadTrack(audioTrack)
                        },
                        onRemoveDownload = { onRemoveDownload(song.mediaId) },
                        onCancelDownload = { onCancelDownload(song.mediaId) },
                        onChangeCover = { onRequestCustomArtwork(song.mediaId) },
                        onViewArtist = { onViewArtist(song.artist, audioTrack.artworkUri) },
                        onViewAlbum = { onViewAlbum(song.album, song.artist, audioTrack.artworkUri) },
                    )
                }
            }
        }
    }
    if (showAlphabetScroller && availableLetters.isNotEmpty()) {
        AlphabetIndexScroller(
            availableLetters = availableLetters,
            onSelectLetter = { letter ->
                val songIdx = visibleSongs.indexOfFirst { song ->
                    val key = if (libraryState.sortOrder == LocalSortOrder.ARTIST_ASC) song.artist else song.title
                    key.trim().firstOrNull()?.uppercaseChar() == letter
                }
                if (songIdx >= 0) {
                    val headerOffset = (listState.layoutInfo.totalItemsCount - visibleSongs.size).coerceAtLeast(0)
                    coroutineScope.launch {
                        listState.scrollToItem((songIdx + headerOffset).coerceAtLeast(0))
                    }
                }
            },
            modifier = Modifier.padding(top = 80.dp, bottom = 128.dp, end = 4.dp),
        )
    }
    }
}

@Composable
private fun LibraryPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = CircleShape,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun PlaylistLibraryRow(
    item: PlaylistWithCount,
    subtitleOverride: String? = null,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember(item.playlist.playlistId) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("library_playlist_${item.playlist.playlistId}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.playlist.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitleOverride ?: "Playlist • ${item.songCount} tracks",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Playlist options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_play_all)) },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onPlay()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Rename Playlist") },
                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Delete Playlist") },
                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    },
                )
            }
        }
    }
}

@Composable
private fun BorderlessLibrarySongRow(
    song: SongEntity,
    resolvedArtworkUri: String?,
    isActive: Boolean,
    isResolving: Boolean = false,
    isPlaying: Boolean,
    isLocalTrack: Boolean,
    isDownloaded: Boolean,
    isCached: Boolean,
    downloadState: TrackDownloadVisualState,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onRemoveDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onChangeCover: () -> Unit,
    onViewArtist: () -> Unit,
    onViewAlbum: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("track_row_${song.mediaId}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            TrackArtwork(
                artworkUri = resolvedArtworkUri,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(6.dp),
            )
            if (isActive || isResolving) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isResolving) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (isActive) MaterialTheme.colorScheme.primary else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                when {
                    downloadState is TrackDownloadVisualState.Downloading -> CircularProgressIndicator(
                        progress = { (downloadState.percent / 100f).coerceIn(0.08f, 1f) },
                        strokeWidth = 1.8.dp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    downloadState is TrackDownloadVisualState.Queued -> Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = "Queued",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    downloadState is TrackDownloadVisualState.Paused -> Icon(
                        imageVector = Icons.Rounded.PauseCircleOutline,
                        contentDescription = "Paused",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(13.dp),
                    )
                    downloadState is TrackDownloadVisualState.Failed -> Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Failed",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(13.dp),
                    )
                    isDownloaded || downloadState is TrackDownloadVisualState.Downloaded -> Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = "Downloaded",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (song.durationMs > 0L) {
            Text(
                text = formatDurationMs(song.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = 2.dp),
            )
        }

        if (isCached && !isLocalTrack) {
            TrackDownloadActionIcon(
                state = if (isDownloaded) TrackDownloadVisualState.Downloaded else downloadState,
                onDownload = onDownload,
                onRemove = onRemoveDownload,
                onCancel = onCancelDownload,
                modifier = Modifier.testTag("track_save_cached_${song.mediaId}"),
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.testTag("track_menu_${song.mediaId}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.cd_track_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                if (!isLocalTrack) {
                    DownloadDropdownMenuItem(
                        state = if (isDownloaded) TrackDownloadVisualState.Downloaded else downloadState,
                        onDismissMenu = { menuExpanded = false },
                        onDownload = onDownload,
                        onRemove = onRemoveDownload,
                        onCancel = onCancelDownload,
                        notDownloadedLabel = if (isCached) stringResource(R.string.action_save_cached) else null,
                        testTag = "track_menu_download_${song.mediaId}",
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (song.isFavorite) "Remove from Favorites" else "Add to Favorites") },
                    leadingIcon = {
                        Icon(
                            imageVector = if (song.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = if (song.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleFavorite()
                    },
                    modifier = Modifier.testTag("track_fav_${song.mediaId}"),
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_play_next)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_add_to_queue)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onAddToQueue()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_add_to_playlist)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onAddToPlaylist()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_view_artist)) },
                    leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onViewArtist()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_view_album)) },
                    leadingIcon = { Icon(Icons.Rounded.Album, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onViewAlbum()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_change_cover)) },
                    leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onChangeCover()
                    },
                )
            }
        }
    }
}
