package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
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
import com.example.data.PlaylistFolder
import com.example.data.PlaylistFoldersState
import com.example.data.db.dao.PlaylistWithCount
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.SongEntity
import com.example.playback.ActiveDownloadState
import com.example.ui.LibrarySegment
import com.example.ui.LocalLibraryUiState
import com.example.ui.StorageOverviewState
import com.example.ui.components.AlphabetIndexScroller
import com.example.ui.components.DownloadDropdownMenuItem
import com.example.ui.components.MovePlaylistToFolderDialog
import com.example.ui.components.PlaylistCoverArtwork
import com.example.ui.components.PlaylistDetailsEditorDialog
import com.example.ui.components.PlaylistFolderNameDialog
import com.example.ui.components.SwipeableTrackRow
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
    onStartSongRadio: (AudioTrack) -> Unit = {},
    recentHistory: List<ListeningEventEntity> = emptyList(),
    playlistFoldersState: PlaylistFoldersState = PlaylistFoldersState(),
    onUpdatePlaylistDetails: (Long, String, String?, Uri?, Boolean) -> Unit = { _, _, _, _, _ -> },
    onCreatePlaylistFolder: (String, Long?) -> Unit = { _, _ -> },
    onRenamePlaylistFolder: (String, String) -> Unit = { _, _ -> },
    onDeletePlaylistFolder: (String, String) -> Unit = { _, _ -> },
    onMovePlaylistToFolder: (Long, String?, String) -> Unit = { _, _, _ -> },
    onCreatePlaylist: (String) -> Unit = {},
    onOpenSoundCapsule: () -> Unit = {},
    onOpenTrackOptions: ((AudioTrack) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    var playlistPickerTarget by remember { mutableStateOf<AudioTrack?>(null) }
    var editPlaylistTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var movePlaylistTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var deletePlaylistTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var createPlaylistNameDraft by remember { mutableStateOf("") }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var pendingAssignPlaylistId by remember { mutableStateOf<Long?>(null) }
    var renameFolderTarget by remember { mutableStateOf<PlaylistFolder?>(null) }
    var deleteFolderTarget by remember { mutableStateOf<PlaylistFolder?>(null) }
    var openedFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    var showPlaylistsOnly by rememberSaveable { mutableStateOf(false) }
    var showFoldersOnly by rememberSaveable { mutableStateOf(false) }
    val likedSongsCount = remember(allSongs) { allSongs.count { it.isFavorite } }

    val searchQuery = libraryState.searchQuery.trim()
    val filteredPlaylists = remember(playlists, searchQuery) {
        if (searchQuery.isBlank()) playlists
        else playlists.filter { it.playlist.name.contains(searchQuery, ignoreCase = true) }
    }
    val filteredFolders = remember(playlistFoldersState.folders, searchQuery) {
        if (searchQuery.isBlank()) playlistFoldersState.folders
        else playlistFoldersState.folders.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }
    val activeOpenedFolder = remember(openedFolderId, playlistFoldersState.folders) {
        openedFolderId?.let { id -> playlistFoldersState.folders.firstOrNull { it.id == id } }
    }
    val rootUnfolderedPlaylists = remember(filteredPlaylists, playlistFoldersState, searchQuery) {
        if (searchQuery.isNotBlank()) filteredPlaylists
        else filteredPlaylists.filter { playlistFoldersState.folderForPlaylist(it.playlist.playlistId) == null }
    }
    val filteredDownloadedPlaylists = remember(downloadedPlaylists, searchQuery) {
        if (searchQuery.isBlank()) downloadedPlaylists
        else downloadedPlaylists.filter { it.playlist.name.contains(searchQuery, ignoreCase = true) }
    }
    val songsById = remember(allSongs, visibleSongs) {
        buildMap(allSongs.size + visibleSongs.size) {
            allSongs.forEach { put(it.mediaId, it) }
            visibleSongs.forEach { put(it.mediaId, it) }
        }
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

    editPlaylistTarget?.let { target ->
        PlaylistDetailsEditorDialog(
            playlist = target.playlist,
            collageArtworkUris = emptyList(),
            onDismiss = { editPlaylistTarget = null },
            onSave = { newName, newDescription, newCoverUri, resetToCollage ->
                onUpdatePlaylistDetails(
                    target.playlist.playlistId,
                    newName,
                    newDescription,
                    newCoverUri,
                    resetToCollage,
                )
                onRenamePlaylist(target.playlist.playlistId, newName)
                editPlaylistTarget = null
            },
        )
    }

    movePlaylistTarget?.let { target ->
        MovePlaylistToFolderDialog(
            playlistName = target.playlist.name,
            folders = playlistFoldersState.folders,
            currentFolderId = playlistFoldersState.folderForPlaylist(target.playlist.playlistId)?.id,
            onDismiss = { movePlaylistTarget = null },
            onSelectFolder = { folderId ->
                onMovePlaylistToFolder(target.playlist.playlistId, folderId, target.playlist.name)
                movePlaylistTarget = null
            },
            onCreateNewFolder = {
                pendingAssignPlaylistId = target.playlist.playlistId
                movePlaylistTarget = null
                showCreateFolderDialog = true
            },
        )
    }

    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            containerColor = com.example.ui.theme.SpotifySurfaceCard,
            title = { Text(stringResource(R.string.library_action_create_playlist), color = Color.White) },
            text = {
                OutlinedTextField(
                    value = createPlaylistNameDraft,
                    onValueChange = { createPlaylistNameDraft = it },
                    placeholder = { Text("Late Night Drive, Gym Mix…") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("library_create_playlist_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (createPlaylistNameDraft.isNotBlank()) {
                            onCreatePlaylist(createPlaylistNameDraft.trim())
                            createPlaylistNameDraft = ""
                            showCreatePlaylistDialog = false
                        }
                    },
                    modifier = Modifier.testTag("library_confirm_create_playlist_button"),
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

    if (showCreateFolderDialog) {
        PlaylistFolderNameDialog(
            title = stringResource(R.string.action_new_playlist_folder),
            confirmLabel = "Create",
            onDismiss = {
                showCreateFolderDialog = false
                pendingAssignPlaylistId = null
            },
            onConfirm = { folderName ->
                onCreatePlaylistFolder(folderName, pendingAssignPlaylistId)
                showCreateFolderDialog = false
                pendingAssignPlaylistId = null
            },
        )
    }

    renameFolderTarget?.let { folder ->
        PlaylistFolderNameDialog(
            title = stringResource(R.string.action_rename_folder),
            initialName = folder.name,
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = { renameFolderTarget = null },
            onConfirm = { newName ->
                onRenamePlaylistFolder(folder.id, newName)
                renameFolderTarget = null
            },
        )
    }

    deleteFolderTarget?.let { folder ->
        AlertDialog(
            onDismissRequest = { deleteFolderTarget = null },
            title = { Text("Delete Folder?") },
            text = {
                Text("Delete folder \"${folder.name}\"? Playlists inside will remain safely in Your Library.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (openedFolderId == folder.id) openedFolderId = null
                        onDeletePlaylistFolder(folder.id, folder.name)
                        deleteFolderTarget = null
                    },
                    modifier = Modifier.testTag("confirm_delete_folder_button"),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteFolderTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    deletePlaylistTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deletePlaylistTarget = null },
            title = { Text("Delete Playlist?") },
            text = {
                Text("Remove \"${target.playlist.name}\" (${target.songCount} tracks)? Downloaded songs will stay in your library.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeletePlaylist(target.playlist.playlistId, target.playlist.name)
                        deletePlaylistTarget = null
                    },
                    modifier = Modifier.testTag("confirm_delete_playlist_button"),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletePlaylistTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    val shownInlineFolders = remember(libraryState.selectedSegment, searchQuery, filteredFolders) {
        if (libraryState.selectedSegment == LibrarySegment.ALL_SONGS && searchQuery.isBlank()) {
            filteredFolders.take(3)
        } else {
            emptyList()
        }
    }

    val shownPlaylists = remember(libraryState.selectedSegment, searchQuery, rootUnfolderedPlaylists, filteredDownloadedPlaylists) {
        when {
            libraryState.selectedSegment == LibrarySegment.DOWNLOADED -> filteredDownloadedPlaylists
            libraryState.selectedSegment == LibrarySegment.ALL_SONGS && searchQuery.isBlank() -> rootUnfolderedPlaylists.take(4)
            libraryState.selectedSegment == LibrarySegment.ALL_SONGS && searchQuery.isNotBlank() -> rootUnfolderedPlaylists
            else -> emptyList()
        }
    }

    val showPinnedCards = !showPlaylistsOnly &&
        !showFoldersOnly &&
        libraryState.selectedSegment == LibrarySegment.ALL_SONGS &&
        !libraryState.favoritesOnly &&
        searchQuery.isBlank()

    val showAlphabetScroller = !showPlaylistsOnly &&
        !showFoldersOnly &&
        libraryState.selectedSegment != LibrarySegment.CORRUPT &&
        (libraryState.sortOrder == LocalSortOrder.TITLE_ASC || libraryState.sortOrder == LocalSortOrder.ARTIST_ASC) &&
        visibleSongs.size >= 8

    val letterIndexMap = remember(visibleSongs, libraryState.sortOrder, showAlphabetScroller) {
        if (!showAlphabetScroller) {
            emptyMap()
        } else {
            val map = linkedMapOf<Char, Int>()
            visibleSongs.forEachIndexed { idx, song ->
                val raw = if (libraryState.sortOrder == LocalSortOrder.ARTIST_ASC) song.artist else song.title
                val first = raw.trim().firstOrNull()?.uppercaseChar() ?: '#'
                val key = if (first in 'A'..'Z') first else '#'
                if (!map.containsKey(key)) map[key] = idx
            }
            map
        }
    }

    val songListHeaderOffset = remember(
        showSearchBar,
        libraryState.searchQuery,
        showPinnedCards,
        shownInlineFolders.size,
        shownPlaylists.size,
        libraryState.hasAudioPermission,
        libraryState.selectedSegment,
        visibleSongs.isNotEmpty(),
    ) {
        var offset = 3 // library_header + library_action_pills + library_pills
        if (showSearchBar || libraryState.searchQuery.isNotEmpty()) offset += 1
        if (showPinnedCards) offset += 1
        offset += shownInlineFolders.size
        offset += shownPlaylists.size
        offset += 1 // library_sort_and_play
        if (!libraryState.hasAudioPermission && libraryState.selectedSegment == LibrarySegment.ON_DEVICE) offset += 1
        if (libraryState.selectedSegment == LibrarySegment.CACHED && visibleSongs.isNotEmpty()) offset += 1
        offset
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .background(com.example.ui.theme.SpotifyTopCanvasBrush),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .testTag("local_library_list"),
            contentPadding = PaddingValues(top = 14.dp, bottom = 128.dp),
        ) {
        // 1. Clean Spotify Library Header ("Your Library" + Search toggle)
        item(key = "library_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.nav_your_library),
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )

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

        // 1b. Action Pills Row: Create Playlist (#1DB954), New Folder (#282828), Import (#282828)
        item(key = "library_action_pills") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = com.example.ui.theme.SpotifyGreen,
                    shape = CircleShape,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { showCreatePlaylistDialog = true }
                        .testTag("library_action_create_playlist"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = stringResource(R.string.library_action_create_playlist),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.Black,
                        )
                    }
                }

                Surface(
                    color = com.example.ui.theme.SpotifySurfaceHover,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            pendingAssignPlaylistId = null
                            showCreateFolderDialog = true
                        }
                        .testTag("library_action_new_folder"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = stringResource(R.string.library_action_new_folder),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }

                Surface(
                    color = com.example.ui.theme.SpotifySurfaceHover,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onOpenCreateSheet)
                        .testTag("library_action_import"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileUpload,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = stringResource(R.string.library_action_import),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }
            }
        }

        // Optional inline dark pill search input (#242424)
        if (showSearchBar || libraryState.searchQuery.isNotEmpty()) {
            item(key = "library_search_bar") {
                Surface(
                    color = com.example.ui.theme.SpotifySurfaceElevated,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .height(44.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = com.example.ui.theme.SpotifyTextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (libraryState.searchQuery.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.search_local_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = com.example.ui.theme.SpotifyTextSecondary,
                                )
                            }
                            BasicTextField(
                                value = libraryState.searchQuery,
                                onValueChange = onSearchQueryChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                                cursorBrush = SolidColor(com.example.ui.theme.SpotifyGreen),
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
                                    tint = com.example.ui.theme.SpotifyTextSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Filter Pills Row: All, Playlists, Folders (+ Offline/Cached/Recents segments)
        item(key = "library_pills") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryPillChip(
                    label = "All",
                    selected = !showPlaylistsOnly && !showFoldersOnly && libraryState.selectedSegment == LibrarySegment.ALL_SONGS && !libraryState.favoritesOnly,
                    onClick = {
                        showPlaylistsOnly = false
                        showFoldersOnly = false
                        openedFolderId = null
                        if (libraryState.favoritesOnly) onToggleFavoritesOnly()
                        onSelectSegment(LibrarySegment.ALL_SONGS)
                    },
                    testTag = "library_pill_all",
                )
                LibraryPillChip(
                    label = if (playlists.isNotEmpty()) "Playlists (${playlists.size})" else "Playlists",
                    selected = showPlaylistsOnly && !showFoldersOnly,
                    onClick = {
                        showFoldersOnly = false
                        showPlaylistsOnly = !showPlaylistsOnly
                        if (!showPlaylistsOnly) openedFolderId = null
                    },
                    testTag = "library_pill_playlists",
                )
                LibraryPillChip(
                    label = if (playlistFoldersState.folders.isNotEmpty()) {
                        "${stringResource(R.string.library_filter_folders)} (${playlistFoldersState.folders.size})"
                    } else {
                        stringResource(R.string.library_filter_folders)
                    },
                    selected = showFoldersOnly,
                    onClick = {
                        showPlaylistsOnly = false
                        showFoldersOnly = !showFoldersOnly
                        if (!showFoldersOnly) openedFolderId = null
                    },
                    testTag = "library_pill_folders",
                )

                LibrarySegment.entries
                    .filter { it != LibrarySegment.ALL_SONGS }
                    .forEach { seg ->
                        val count = when (seg) {
                            LibrarySegment.RECENTS -> recentHistory.size
                            LibrarySegment.DOWNLOADED -> storageOverview.downloadedCount
                            LibrarySegment.CACHED -> storageOverview.cachedCount
                            LibrarySegment.CORRUPT -> storageOverview.corruptCount
                            else -> null
                        }
                        val label = if (count != null && count > 0) "${seg.label} ($count)" else seg.label
                        LibraryPillChip(
                            label = label,
                            selected = !showPlaylistsOnly && !showFoldersOnly && libraryState.selectedSegment == seg,
                            onClick = {
                                showPlaylistsOnly = false
                                showFoldersOnly = false
                                openedFolderId = null
                                onSelectSegment(seg)
                            },
                            testTag = "library_segment_${seg.name.lowercase()}",
                        )
                    }
            }
        }

        // 2b. 3 Pinned Cards (12dp radius, 56dp icon tile: Liked Songs indigo->emerald, Recents, Sound Capsule)
        if (showPinnedCards) {
            item(key = "library_pinned_cards") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LibraryPinnedCard(
                        title = stringResource(R.string.library_pinned_liked),
                        subtitle = "$likedSongsCount ${if (likedSongsCount == 1) "song" else "songs"} • Pinned",
                        icon = Icons.Rounded.Favorite,
                        tileBrush = Brush.linearGradient(
                            colors = listOf(Color(0xFF4F46E5), Color(0xFF10B981)),
                        ),
                        onClick = {
                            showPlaylistsOnly = false
                            showFoldersOnly = false
                            onSelectSegment(LibrarySegment.ALL_SONGS)
                            if (!libraryState.favoritesOnly) onToggleFavoritesOnly()
                        },
                        testTag = "library_pinned_liked_songs",
                    )
                    LibraryPinnedCard(
                        title = stringResource(R.string.library_recents_label),
                        subtitle = "${recentHistory.size} played • Listening history",
                        icon = Icons.Rounded.Schedule,
                        tileBrush = Brush.linearGradient(
                            colors = listOf(Color(0xFF334155), Color(0xFF7C3AED)),
                        ),
                        onClick = {
                            showPlaylistsOnly = false
                            showFoldersOnly = false
                            onSelectSegment(LibrarySegment.RECENTS)
                        },
                        testTag = "library_pinned_recents",
                    )
                    LibraryPinnedCard(
                        title = stringResource(R.string.sound_capsule_title),
                        subtitle = "Monthly listening trends & top 5",
                        icon = Icons.Rounded.AutoGraph,
                        tileBrush = Brush.linearGradient(
                            colors = listOf(com.example.ui.theme.SpotifyGreen, Color(0xFF0F766E)),
                        ),
                        onClick = onOpenSoundCapsule,
                        testTag = "library_pinned_sound_capsule",
                    )
                }
            }
        }

        // 3. Playlists & Playlist Folders View
        if (showPlaylistsOnly || showFoldersOnly) {
            if (activeOpenedFolder != null) {
                val folderPlaylistIds = playlistFoldersState.playlistIdsInFolder(activeOpenedFolder.id)
                val folderPlaylists = filteredPlaylists.filter { it.playlist.playlistId in folderPlaylistIds }

                item(key = "folder_breadcrumb_header") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("library_opened_folder_header"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                IconButton(
                                    onClick = { openedFolderId = null },
                                    modifier = Modifier.testTag("library_folder_back_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Back to Playlists",
                                        tint = Color.White,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Column {
                                    Text(
                                        text = activeOpenedFolder.name,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Folder • ${folderPlaylists.size} playlists",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            TextButton(onClick = { renameFolderTarget = activeOpenedFolder }) {
                                Text("Rename")
                            }
                        }
                    }
                }

                if (folderPlaylists.isEmpty()) {
                    item(key = "empty_folder_playlists") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "This folder is empty",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                            )
                            Text(
                                text = "Tap ⋮ on any playlist and choose \"Move to folder\" to organize it here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(folderPlaylists, key = { "folder_pl_${it.playlist.playlistId}" }) { item ->
                        PlaylistLibraryRow(
                            item = item,
                            onOpen = { onOpenPlaylistDetail(item.playlist.playlistId, item.playlist.name) },
                            onPlay = { onPlayPlaylist(item.playlist.playlistId) },
                            onEditDetails = { editPlaylistTarget = item },
                            onMoveToFolder = { movePlaylistTarget = item },
                            onDelete = { deletePlaylistTarget = item },
                        )
                    }
                }
            } else {
                // New Folder Action Row
                item(key = "playlists_folder_action_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (filteredFolders.isNotEmpty()) {
                                "${filteredFolders.size} Folders • ${filteredPlaylists.size} Playlists"
                            } else {
                                "${filteredPlaylists.size} Playlists"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = {
                                pendingAssignPlaylistId = null
                                showCreateFolderDialog = true
                            },
                            modifier = Modifier.testTag("library_new_folder_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_new_playlist_folder))
                        }
                    }
                }

                if (filteredFolders.isNotEmpty()) {
                    items(filteredFolders, key = { "folder_row_${it.id}" }) { folder ->
                        val count = playlistFoldersState.playlistIdsInFolder(folder.id)
                            .count { pid -> playlists.any { it.playlist.playlistId == pid } }
                        PlaylistFolderRow(
                            folder = folder,
                            playlistCount = count,
                            onOpen = { openedFolderId = folder.id },
                            onRename = { renameFolderTarget = folder },
                            onDelete = { deleteFolderTarget = folder },
                        )
                    }
                }

                if (showFoldersOnly) {
                    if (filteredFolders.isEmpty()) {
                        item(key = "empty_folders_only") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 40.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "No playlist folders yet",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                                Text(
                                    text = stringResource(R.string.no_folders_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = com.example.ui.theme.SpotifyTextSecondary,
                                )
                            }
                        }
                    }
                } else if (rootUnfolderedPlaylists.isEmpty() && filteredFolders.isEmpty()) {
                    item(key = "empty_playlists") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (searchQuery.isNotBlank()) "No matching playlists" else "No playlists yet",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                            )
                            Text(
                                text = if (searchQuery.isNotBlank()) {
                                    "Try a different search term or clear your filter."
                                } else {
                                    "Tap Create Playlist above to start your first collection."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = com.example.ui.theme.SpotifyTextSecondary,
                            )
                        }
                    }
                } else {
                    items(rootUnfolderedPlaylists, key = { "pl_row_${it.playlist.playlistId}" }) { item ->
                        PlaylistLibraryRow(
                            item = item,
                            onOpen = { onOpenPlaylistDetail(item.playlist.playlistId, item.playlist.name) },
                            onPlay = { onPlayPlaylist(item.playlist.playlistId) },
                            onEditDetails = { editPlaylistTarget = item },
                            onMoveToFolder = { movePlaylistTarget = item },
                            onDelete = { deletePlaylistTarget = item },
                        )
                    }
                }
            }
        } else if (libraryState.selectedSegment == LibrarySegment.RECENTS) {
            // Spotify-style Recents Listening History view
            val filteredRecents = if (searchQuery.isBlank()) {
                recentHistory
            } else {
                recentHistory.filter { ev ->
                    ev.title.contains(searchQuery, ignoreCase = true) ||
                        ev.artistName.contains(searchQuery, ignoreCase = true)
                }
            }
            if (filteredRecents.isEmpty()) {
                item(key = "empty_recents") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 40.dp)
                            .testTag("recents_empty_state"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp),
                        )
                        Text(
                            text = stringResource(R.string.recents_empty_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        Text(
                            text = stringResource(R.string.recents_empty_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(
                    items = filteredRecents,
                    key = { "recent_${it.eventId}_${it.mediaId}" },
                ) { event ->
                    val matchedSong = songsById[event.mediaId]
                    val resolvedSong = matchedSong ?: SongEntity(
                        mediaId = event.mediaId,
                        uri = "https://music.youtube.com/watch?v=${event.mediaId}",
                        title = event.title,
                        artist = event.artistName,
                        album = "Recently Played",
                        durationMs = event.listenedDurationMs,
                        source = "QUICK_PICKS",
                    )
                    val audioTrack = resolvedSong.toAudioTrack()
                    SwipeableTrackRow(
                        isFavorite = resolvedSong.isFavorite,
                        onAddToQueue = { onAddToQueue(audioTrack) },
                        onToggleFavorite = { onToggleFavorite(resolvedSong.mediaId) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .clickable { onTrackClick(resolvedSong) }
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .testTag("recent_history_row_${event.eventId}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            TrackArtwork(
                                artworkUri = audioTrack.artworkUri,
                                modifier = Modifier.size(48.dp),
                                shape = RoundedCornerShape(6.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = resolvedSong.title,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (resolvedSong.mediaId == activeMediaId) MaterialTheme.colorScheme.primary else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${resolvedSong.artist} • ${formatRelativeListeningTime(event.playedAtMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onToggleFavorite(resolvedSong.mediaId) },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = if (resolvedSong.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = stringResource(R.string.cd_favorite),
                                    tint = if (resolvedSong.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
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
                    val titleText = matchedSong?.title?.takeIf { it.isNotBlank() } ?: corrupt.mediaId
                    val subtitleText = buildString {
                        matchedSong?.artist?.takeIf { it.isNotBlank() }?.let { artistName ->
                            append(artistName)
                            append(" • ")
                        }
                        append(corrupt.errorMessage ?: "Integrity check failed")
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = titleText,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { onRedownloadCorrupt(corrupt.mediaId) }) { Text("Retry") }
                        TextButton(onClick = { onDeleteCorrupt(corrupt.mediaId) }) { Text("Clean Up") }
                    }
                }
            }
        } else {
            if (shownInlineFolders.isNotEmpty()) {
                items(shownInlineFolders, key = { "inline_folder_${it.id}" }) { folder ->
                    val count = playlistFoldersState.playlistIdsInFolder(folder.id)
                        .count { pid -> playlists.any { it.playlist.playlistId == pid } }
                    PlaylistFolderRow(
                        folder = folder,
                        playlistCount = count,
                        onOpen = {
                            showPlaylistsOnly = true
                            openedFolderId = folder.id
                        },
                        onRename = { renameFolderTarget = folder },
                        onDelete = { deleteFolderTarget = folder },
                    )
                }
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
                        onEditDetails = { editPlaylistTarget = pl },
                        onMoveToFolder = { movePlaylistTarget = pl },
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
                    val isResolving = song.mediaId == resolvingMediaId
                    val audioTrack = song.toAudioTrack()
                    val dlState = resolveTrackDownloadState(song.mediaId, activeDownloads, downloadEntries)
                    val isCachedTrack = cachedMediaIds.contains(song.mediaId)
                    SwipeableTrackRow(
                        isFavorite = song.isFavorite,
                        onAddToQueue = { onAddToQueue(audioTrack) },
                        onToggleFavorite = { onToggleFavorite(song.mediaId) },
                    ) {
                        BorderlessLibrarySongRow(
                            song = song,
                            resolvedArtworkUri = audioTrack.artworkUri,
                            isActive = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            isResolving = isResolving,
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
                            onStartSongRadio = { onStartSongRadio(audioTrack) },
                            onViewArtist = { onViewArtist(song.artist, audioTrack.artworkUri) },
                            onViewAlbum = { onViewAlbum(song.album, song.artist, audioTrack.artworkUri) },
                            onOpenTrackOptions = onOpenTrackOptions?.let { opener ->
                                { opener(audioTrack) }
                            },
                        )
                    }
                }
            }
        }
        }

        if (showAlphabetScroller && letterIndexMap.isNotEmpty()) {
            AlphabetIndexScroller(
                availableLetters = letterIndexMap.keys.toList(),
                onSelectLetter = { letter ->
                    val songIdx = letterIndexMap[letter] ?: return@AlphabetIndexScroller
                    coroutineScope.launch {
                        listState.animateScrollToItem((songListHeaderOffset + songIdx).coerceAtLeast(0))
                    }
                },
                modifier = Modifier.padding(top = 56.dp, bottom = 128.dp, end = 4.dp),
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
private fun LibraryPinnedCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tileBrush: Brush,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        color = com.example.ui.theme.SpotifySurfaceCard,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(tileBrush),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(26.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = com.example.ui.theme.SpotifyTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = com.example.ui.theme.SpotifyTextMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PlaylistFolderRow(
    folder: PlaylistFolder,
    playlistCount: Int,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember(folder.id) { mutableStateOf(false) }

    Surface(
        color = com.example.ui.theme.SpotifySurfaceCard,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onOpen)
            .testTag("library_folder_${folder.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(com.example.ui.theme.SpotifySurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = com.example.ui.theme.SpotifyGreen,
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Folder • $playlistCount ${if (playlistCount == 1) "playlist" else "playlists"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = com.example.ui.theme.SpotifyTextSecondary,
                    maxLines = 1,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = com.example.ui.theme.SpotifyTextMuted,
                modifier = Modifier.size(20.dp),
            )
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("folder_menu_${folder.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Folder options",
                        tint = com.example.ui.theme.SpotifyTextSecondary,
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_rename_folder)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete_folder)) },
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
}

@Composable
private fun PlaylistLibraryRow(
    item: PlaylistWithCount,
    subtitleOverride: String? = null,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onEditDetails: () -> Unit,
    onMoveToFolder: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember(item.playlist.playlistId) { mutableStateOf(false) }
    val descPreview = item.playlist.description?.trim()?.takeIf { it.isNotEmpty() }

    Surface(
        color = com.example.ui.theme.SpotifySurfaceCard,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, com.example.ui.theme.SpotifyHairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onOpen)
            .testTag("library_playlist_${item.playlist.playlistId}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlaylistCoverArtwork(
                customArtworkUri = item.playlist.artworkPath,
                modifier = Modifier.size(56.dp),
                shape = RoundedCornerShape(6.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.playlist.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitleOverride ?: buildString {
                        append("Playlist • ${item.songCount} tracks")
                        if (descPreview != null) {
                            append(" • ")
                            append(descPreview)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = com.example.ui.theme.SpotifyTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("playlist_menu_${item.playlist.playlistId}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Playlist options",
                        tint = com.example.ui.theme.SpotifyTextSecondary,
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
                        text = { Text(stringResource(R.string.action_edit_details)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onEditDetails()
                        },
                        modifier = Modifier.testTag("playlist_menu_edit_${item.playlist.playlistId}"),
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_move_to_folder)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onMoveToFolder()
                        },
                        modifier = Modifier.testTag("playlist_menu_move_folder_${item.playlist.playlistId}"),
                    )
                    DropdownMenuItem(
                        text = { Text("Delete Playlist") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                        modifier = Modifier.testTag("playlist_menu_delete_${item.playlist.playlistId}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun BorderlessLibrarySongRow(
    song: SongEntity,
    resolvedArtworkUri: String?,
    isActive: Boolean,
    isPlaying: Boolean,
    isResolving: Boolean = false,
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
    onStartSongRadio: () -> Unit = {},
    onViewArtist: () -> Unit,
    onViewAlbum: () -> Unit,
    onOpenTrackOptions: (() -> Unit)? = null,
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
            if (isResolving || isActive) {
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
                onClick = {
                    if (onOpenTrackOptions != null) {
                        onOpenTrackOptions()
                    } else {
                        menuExpanded = true
                    }
                },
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
                    text = { Text(stringResource(R.string.action_go_to_song_radio)) },
                    leadingIcon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onStartSongRadio()
                    },
                    modifier = Modifier.testTag("track_song_radio_${song.mediaId}"),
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

private fun formatRelativeListeningTime(playedAtMs: Long): String {
    val elapsedMs = (System.currentTimeMillis() - playedAtMs).coerceAtLeast(0L)
    val mins = elapsedMs / 60_000L
    return when {
        mins < 1L -> "Just now"
        mins < 60L -> "${mins}m ago"
        mins < 24L * 60L -> "${mins / 60L}h ago"
        mins < 48L * 60L -> "Yesterday"
        else -> "${mins / (24L * 60L)}d ago"
    }
}

