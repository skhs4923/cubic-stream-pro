package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.backup.CubicBackupManager
import com.example.playback.YouTubeIFrameHiddenHost
import com.example.ui.CubicMusicViewModel
import com.example.ui.DiscoverPaneMode
import com.example.ui.DiscoverViewModel
import com.example.ui.ExtensionsViewModel
import com.example.ui.components.CommentsOverlaySheet
import com.example.ui.components.CreateActionSheet
import com.example.ui.components.FloatingCsvImportBubble
import com.example.ui.components.LyricsOverlaySheet
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.NowPlayingOverlay
import com.example.ui.components.QueueOverlaySheet
import com.example.ui.components.SettingsAssistantOverlay
import com.example.ui.components.SettingsOverlayScreen
import com.example.ui.components.ShazamRecognitionDialog
import com.example.ui.components.SleepTimerOverlaySheet
import com.example.ui.components.ThemeSelectorDialog
import com.example.ui.screens.AudioEngineDspScreen
import com.example.ui.screens.CubicDetailScreen
import com.example.ui.screens.CubicRewindOverlay
import com.example.ui.screens.CubicTvConsoleScreen
import com.example.ui.screens.DetailDestination
import com.example.ui.screens.DiscoverSearchScreen
import com.example.ui.screens.HomeDiscoverScreen
import com.example.ui.screens.LocalLibraryScreen
import com.example.ui.screens.isAndroidTvDevice
import com.example.ui.theme.ArtworkPaletteColors
import com.example.ui.theme.ArtworkPaletteExtractor
import com.example.ui.theme.CubicMusicTheme
import com.example.ui.theme.CubicThemePaletteMode

private enum class CubicTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
) {
    HOME(R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_tab_home"),
    SEARCH(R.string.nav_search, Icons.Rounded.Search, Icons.Rounded.Search, "nav_tab_search"),
    LIBRARY(R.string.nav_your_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic, "nav_tab_library"),
    CREATE(R.string.nav_create, Icons.Rounded.Add, Icons.Rounded.Add, "nav_tab_create"),
}

class MainActivity : ComponentActivity() {

    private val viewModel: CubicMusicViewModel by viewModels()
    private val discoverViewModel: DiscoverViewModel by viewModels()
    private val extensionsViewModel: ExtensionsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingAudioIntent(intent)

        setContent {
            val themeSettings by viewModel.themeSettings.collectAsStateWithLifecycle()
            val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
            var activeArtworkPalette by remember { mutableStateOf<ArtworkPaletteColors?>(null) }

            // Always extract palette from the currently playing track for Mini-Player, Now Playing & Lyrics Peek Card
            LaunchedEffect(playbackState.currentTrack?.artworkUri) {
                activeArtworkPalette = ArtworkPaletteExtractor.extract(
                    context = applicationContext,
                    artworkUri = playbackState.currentTrack?.artworkUri,
                )
            }

            CubicMusicTheme(
                themeSettings = themeSettings,
                artworkPalette = if (themeSettings.paletteMode == CubicThemePaletteMode.ARTWORK_DYNAMIC) {
                    activeArtworkPalette
                } else {
                    null
                },
            ) {
                CubicMusicRoot(
                    viewModel = viewModel,
                    discoverViewModel = discoverViewModel,
                    extensionsViewModel = extensionsViewModel,
                    activeArtworkPalette = activeArtworkPalette,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingAudioIntent(intent)
    }

    private fun handleIncomingAudioIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                viewModel.importAudioUris(listOf(uri), autoPlayFirst = true)
            }
        }
    }
}

@Composable
private fun CubicMusicRoot(
    viewModel: CubicMusicViewModel,
    discoverViewModel: DiscoverViewModel,
    extensionsViewModel: ExtensionsViewModel,
    activeArtworkPalette: ArtworkPaletteColors?,
) {
    val context = LocalContext.current
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val themeSettings by viewModel.themeSettings.collectAsStateWithLifecycle()
    val allSongs by viewModel.allSongs.collectAsStateWithLifecycle()
    val visibleSongs by viewModel.visibleSongs.collectAsStateWithLifecycle()
    val downloadedMediaIds by viewModel.downloadedMediaIds.collectAsStateWithLifecycle()
    val cachedMediaIds by viewModel.cachedMediaIds.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val listeningStats by viewModel.listeningStats.collectAsStateWithLifecycle()
    val storageOverview by viewModel.storageOverview.collectAsStateWithLifecycle()
    val storageSettings by viewModel.storageSettings.collectAsStateWithLifecycle()
    val releaseCheckState by viewModel.releaseCheckState.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val isDownloadsPaused by viewModel.isDownloadsPaused.collectAsStateWithLifecycle()
    val downloadEntriesById by viewModel.downloadEntriesById.collectAsStateWithLifecycle()
    val downloadedPlaylists by viewModel.downloadedPlaylists.collectAsStateWithLifecycle()
    val corruptDownloads by viewModel.corruptDownloads.collectAsStateWithLifecycle()
    val recentHistory by viewModel.recentHistory.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val discoverState by discoverViewModel.uiState.collectAsStateWithLifecycle()
    val searchHistory by discoverViewModel.searchHistory.collectAsStateWithLifecycle()
    val lyricsState by extensionsViewModel.lyricsState.collectAsStateWithLifecycle()
    val activeCanvas by extensionsViewModel.activeCanvas.collectAsStateWithLifecycle()
    val commentsState by extensionsViewModel.commentsState.collectAsStateWithLifecycle()
    val csvBubbleState by extensionsViewModel.csvBubbleState.collectAsStateWithLifecycle()
    val shazamState by extensionsViewModel.shazamState.collectAsStateWithLifecycle()
    val extensionBanner by extensionsViewModel.extensionStatusBanner.collectAsStateWithLifecycle()
    val resolvingMediaId by viewModel.resolvingMediaId.collectAsStateWithLifecycle()
    val discordConnected by extensionsViewModel.discordConnected.collectAsStateWithLifecycle()

    val libraryListState = rememberLazyListState()

    val isHardwareTv = remember(context) { isAndroidTvDevice(context) }
    var tvPreviewMode by rememberSaveable { mutableStateOf(false) }
    val showTvUi = isHardwareTv || tvPreviewMode

    // Default start screen: Home / Discover
    var selectedTab by rememberSaveable { mutableStateOf(CubicTab.HOME) }
    var activeDetail by remember { mutableStateOf<DetailDestination?>(null) }
    var nowPlayingExpanded by rememberSaveable { mutableStateOf(false) }
    var settingsOverlayVisible by rememberSaveable { mutableStateOf(false) }
    var createSheetVisible by rememberSaveable { mutableStateOf(false) }
    var queueSheetVisible by rememberSaveable { mutableStateOf(false) }
    var sleepTimerSheetVisible by rememberSaveable { mutableStateOf(false) }
    var lyricsSheetVisible by rememberSaveable { mutableStateOf(false) }
    var commentsSheetVisible by rememberSaveable { mutableStateOf(false) }
    var rewindOverlayVisible by rememberSaveable { mutableStateOf(false) }
    var settingsAssistantVisible by rememberSaveable { mutableStateOf(false) }
    var themeDialogVisible by rememberSaveable { mutableStateOf(false) }
    var pendingArtworkMediaId by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val currentTrackIsFavorite = remember(allSongs, playbackState.currentTrack?.mediaId) {
        val id = playbackState.currentTrack?.mediaId ?: return@remember false
        allSongs.any { it.mediaId == id && it.isFavorite }
    }

    LaunchedEffect(themeSettings.commentsEnabled) {
        if (!themeSettings.commentsEnabled) {
            commentsSheetVisible = false
        }
    }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val audioGranted = grants[audioPermission] == true ||
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionStatusChanged(audioGranted)
    }

    val safAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importAudioUris(uris, autoPlayFirst = playbackState.currentTrack == null)
        }
    }

    val customCoverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val targetId = pendingArtworkMediaId
        pendingArtworkMediaId = null
        if (uri != null && targetId != null) {
            viewModel.setCustomArtwork(targetId, uri)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackup(uri)
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.restoreBackup(uri)
        }
    }

    val importCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            activeDetail = null
            selectedTab = CubicTab.LIBRARY
            extensionsViewModel.importCsvFromUri(uri)
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            extensionsViewModel.openAndStartShazam()
        }
    }

    val triggerShazamRecognition: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            extensionsViewModel.openAndStartShazam()
        } else {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionStatusChanged(granted)
    }

    LaunchedEffect(playbackState.currentTrack?.mediaId) {
        extensionsViewModel.onActiveTrackChanged(playbackState.currentTrack)
    }

    LaunchedEffect(playbackState.currentTrack?.mediaId, playbackState.isPlaying) {
        extensionsViewModel.syncDiscordPlayback(playbackState)
    }

    LaunchedEffect(libraryState.statusBanner) {
        val message = libraryState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearStatusBanner()
    }

    LaunchedEffect(discoverState.statusMessage) {
        val message = discoverState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        discoverViewModel.clearStatusMessage()
    }

    LaunchedEffect(extensionBanner) {
        val message = extensionBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        extensionsViewModel.clearExtensionBanner()
    }

    LaunchedEffect(lyricsState.statusMessage) {
        val message = lyricsState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        extensionsViewModel.clearLyricsStatusMessage()
    }

    val requestPermissionsAction: () -> Unit = {
        val toRequest = buildList {
            add(audioPermission)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(toRequest)
    }

    val handleTabClick: (CubicTab) -> Unit = { tab ->
        if (tab == CubicTab.CREATE) {
            createSheetVisible = true
        } else {
            activeDetail = null
            if (tab != selectedTab && discoverState.browsingCollection != null) {
                discoverViewModel.closeOnlineCollection()
            }
            selectedTab = tab
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (showTvUi) {
            CubicTvConsoleScreen(
                playbackState = playbackState,
                librarySongs = allSongs,
                quickPicks = discoverState.homeFeed.quickPicks,
                playlists = playlists,
                canExitTvPreview = !isHardwareTv,
                onExitTvPreview = { tvPreviewMode = false },
                onPlayLibrarySong = viewModel::playSongFromVisibleLibrary,
                onPlayOnlineTrack = discoverViewModel::playOnlineTrack,
                onPlayPlaylist = { id -> viewModel.playPlaylist(id) },
                onTogglePlayPause = viewModel::togglePlayPause,
                onSkipNext = viewModel::skipToNext,
                onSkipPrevious = viewModel::skipToPrevious,
                onOpenLyrics = { lyricsSheetVisible = true },
                onOpenRewind = { rewindOverlayVisible = true },
            )
        } else BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    Column {
                        FloatingCsvImportBubble(
                            state = csvBubbleState,
                            onToggleCollapse = extensionsViewModel::toggleCsvBubbleCollapsed,
                            onDismissCompleted = extensionsViewModel::dismissCsvBubbleIfCompleted,
                        )
                        // Floating artwork-tinted Mini-Player docked directly above the bottom bar
                        MiniPlayerBar(
                            playbackState = playbackState,
                            artworkPalette = activeArtworkPalette,
                            activeDownloads = activeDownloads,
                            downloadEntries = downloadEntriesById,
                            onExpand = { nowPlayingExpanded = true },
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onOpenDsp = { settingsOverlayVisible = true },
                            onDownloadTrack = viewModel::downloadTrack,
                            onRemoveDownload = viewModel::deleteDownload,
                            onCancelDownload = { mediaId -> viewModel.cancelDownloads(listOf(mediaId)) },
                            onRetry = viewModel::retryPlayback,
                        )
                        if (!useNavigationRail) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                thickness = 0.5.dp,
                            )
                            NavigationBar(
                                containerColor = Color(0xFF121212),
                                tonalElevation = 0.dp,
                            ) {
                                CubicTab.entries.forEach { tab ->
                                    val isSelected = tab != CubicTab.CREATE &&
                                        selectedTab == tab &&
                                        activeDetail == null
                                    NavigationBarItem(
                                        selected = isSelected,
                                        onClick = { handleTabClick(tab) },
                                        icon = {
                                            Icon(
                                                imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes),
                                                modifier = Modifier.size(23.dp),
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = stringResource(tab.labelRes),
                                                fontSize = 10.sp,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                maxLines = 1,
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = Color.White,
                                            selectedTextColor = Color.White,
                                            unselectedIconColor = Color(0xFF9E9E9E),
                                            unselectedTextColor = Color(0xFF9E9E9E),
                                            indicatorColor = Color.Transparent,
                                        ),
                                        modifier = Modifier.testTag(tab.tag),
                                    )
                                }
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = Color(0xFF121212),
                            modifier = Modifier.fillMaxHeight(),
                        ) {
                            CubicTab.entries.forEach { tab ->
                                val isSelected = tab != CubicTab.CREATE &&
                                    selectedTab == tab &&
                                    activeDetail == null
                                NavigationRailItem(
                                    selected = isSelected,
                                    onClick = { handleTabClick(tab) },
                                    icon = {
                                        Icon(
                                            imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes),
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes), maxLines = 1) },
                                    modifier = Modifier.testTag(tab.tag),
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        val detail = activeDetail
                        if (detail != null) {
                            val detailTracks = when (detail) {
                                is DetailDestination.PlaylistDetail -> {
                                    val flow = remember(detail.playlistId) {
                                        viewModel.observePlaylistSongs(detail.playlistId)
                                    }
                                    val observed by flow.collectAsStateWithLifecycle(initialValue = emptyList())
                                    observed
                                }
                                is DetailDestination.AlbumDetail -> remember(allSongs, detail.albumName) {
                                    allSongs.filter { it.album.equals(detail.albumName, ignoreCase = true) }
                                }
                                is DetailDestination.ArtistDetail -> remember(allSongs, detail.artistName) {
                                    allSongs.filter { it.artist.equals(detail.artistName, ignoreCase = true) }
                                }
                            }

                            CubicDetailScreen(
                                destination = detail,
                                tracks = detailTracks,
                                activeMediaId = playbackState.currentTrack?.mediaId,
                                activeDownloads = activeDownloads,
                                downloadEntries = downloadEntriesById,
                                isDownloadsPaused = isDownloadsPaused,
                                onBack = { activeDetail = null },
                                onPlayTracks = viewModel::playTrackFromList,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onRenamePlaylist = { id, newName ->
                                    viewModel.renamePlaylist(id, newName)
                                    activeDetail = DetailDestination.PlaylistDetail(id, newName)
                                },
                                onRemoveFromPlaylist = viewModel::removeSongFromPlaylist,
                                onOpenAlbum = { album, artist, art ->
                                    activeDetail = DetailDestination.AlbumDetail(album, artist, art)
                                },
                                onDownloadTrack = viewModel::downloadTrack,
                                onRemoveDownload = viewModel::deleteDownload,
                                onCancelDownload = { mediaId -> viewModel.cancelDownloads(listOf(mediaId)) },
                                onDownloadPlaylist = viewModel::downloadPlaylistSongs,
                                onPauseDownloads = viewModel::pauseDownloads,
                                onResumeDownloads = viewModel::resumeDownloads,
                                onCancelPlaylistDownloads = viewModel::cancelDownloads,
                                onRemoveAllPlaylistDownloads = viewModel::removeDownloads,
                            )
                        } else {
                            when (selectedTab) {
                                CubicTab.HOME -> HomeDiscoverScreen(
                                    uiState = discoverState,
                                    allSongs = allSongs,
                                    downloadedMediaIds = downloadedMediaIds,
                                    playlists = playlists,
                                    activeMediaId = playbackState.currentTrack?.mediaId,
                                    activeDownloads = activeDownloads,
                                    downloadEntries = downloadEntriesById,
                                    isDownloadsPaused = isDownloadsPaused,
                                    onOpenSettings = { settingsOverlayVisible = true },
                                    onRefreshFeed = { discoverViewModel.loadHomeFeed(forceRefreshQuickPicks = true) },
                                    onPlayOnlineTrack = discoverViewModel::playOnlineTrack,
                                    onPlayOnlineTrackList = discoverViewModel::playOnlineTrackList,
                                    onPlayLocalTracks = viewModel::playTrackFromList,
                                    onPlayNext = discoverViewModel::playOnlineNext,
                                    onStartRadio = discoverViewModel::startSongRadio,
                                    onDownloadTrack = discoverViewModel::downloadOnlineTrack,
                                    onRemoveDownload = discoverViewModel::removeDownload,
                                    onCancelDownload = { mediaId -> discoverViewModel.cancelDownloads(listOf(mediaId)) },
                                    onDownloadCollection = discoverViewModel::downloadOnlineCollection,
                                    onPauseDownloads = discoverViewModel::pauseDownloads,
                                    onResumeDownloads = discoverViewModel::resumeDownloads,
                                    onCancelCollectionDownloads = discoverViewModel::cancelDownloads,
                                    onRemoveAllCollectionDownloads = discoverViewModel::removeAllDownloads,
                                    onOpenOnlineArtist = discoverViewModel::openOnlineArtist,
                                    onOpenOnlineAlbum = discoverViewModel::openOnlineAlbum,
                                    onOpenOnlinePlaylist = discoverViewModel::openOnlinePlaylist,
                                    onCloseCollection = discoverViewModel::closeOnlineCollection,
                                    onOpenLocalPlaylist = { id, name ->
                                        activeDetail = DetailDestination.PlaylistDetail(id, name)
                                    },
                                    onOpenSearchTab = { selectedTab = CubicTab.SEARCH },
                                    onOpenDownloadedLibrary = {
                                        viewModel.selectLibrarySegment(com.example.ui.LibrarySegment.DOWNLOADED)
                                        selectedTab = CubicTab.LIBRARY
                                    },
                                    dailyStreak = listeningStats.currentDailyStreak,
                                    themeSettings = themeSettings,
                                    hasActiveTrack = playbackState.currentTrack != null,
                                    onOpenThemeDialog = { themeDialogVisible = true },
                                    onQuickResume = viewModel::togglePlayPause,
                                    onOpenRewind = { rewindOverlayVisible = true },
                                )
                                CubicTab.SEARCH -> DiscoverSearchScreen(
                                    uiState = discoverState,
                                    searchHistory = searchHistory,
                                    activeMediaId = playbackState.currentTrack?.mediaId,
                                    activeDownloads = activeDownloads,
                                    downloadEntries = downloadEntriesById,
                                    isDownloadsPaused = isDownloadsPaused,
                                    onPaneModeChange = discoverViewModel::setPaneMode,
                                    onQueryChange = discoverViewModel::updateQuery,
                                    onSubmitSearch = { q -> discoverViewModel.executeSearch(queryOverride = q) },
                                    onFilterChange = discoverViewModel::selectFilter,
                                    onRefreshQuickPicks = { discoverViewModel.loadHomeFeed(forceRefreshQuickPicks = true) },
                                    onSelectMood = discoverViewModel::openMood,
                                    onClearMood = discoverViewModel::clearMoodSelection,
                                    onPlayTrack = discoverViewModel::playOnlineTrack,
                                    onPlayTrackList = discoverViewModel::playOnlineTrackList,
                                    onPlayNext = discoverViewModel::playOnlineNext,
                                    onStartRadio = discoverViewModel::startSongRadio,
                                    onDownloadTrack = discoverViewModel::downloadOnlineTrack,
                                    onRemoveDownload = discoverViewModel::removeDownload,
                                    onCancelDownload = { mediaId -> discoverViewModel.cancelDownloads(listOf(mediaId)) },
                                    onDownloadCollection = discoverViewModel::downloadOnlineCollection,
                                    onPauseDownloads = discoverViewModel::pauseDownloads,
                                    onResumeDownloads = discoverViewModel::resumeDownloads,
                                    onCancelCollectionDownloads = discoverViewModel::cancelDownloads,
                                    onRemoveAllCollectionDownloads = discoverViewModel::removeAllDownloads,
                                    onOpenArtist = discoverViewModel::openOnlineArtist,
                                    onOpenAlbum = discoverViewModel::openOnlineAlbum,
                                    onOpenPlaylist = discoverViewModel::openOnlinePlaylist,
                                    onCloseCollection = discoverViewModel::closeOnlineCollection,
                                    onToggleFollowArtist = discoverViewModel::toggleFollowArtist,
                                    onDeleteHistoryItem = discoverViewModel::deleteHistoryItem,
                                    onClearAllHistory = discoverViewModel::clearAllHistory,
                                    onIdentifySong = triggerShazamRecognition,
                                )
                                CubicTab.LIBRARY, CubicTab.CREATE -> LocalLibraryScreen(
                                    libraryState = libraryState,
                                    listState = libraryListState,
                                    allSongsCount = allSongs.size,
                                    totalDurationMs = allSongs.sumOf { it.durationMs },
                                    dailyStreak = listeningStats.currentDailyStreak,
                                    themeSettings = themeSettings,
                                    storageOverview = storageOverview,
                                    visibleSongs = visibleSongs,
                                    allSongs = allSongs,
                                    downloadedMediaIds = downloadedMediaIds,
                                    cachedMediaIds = cachedMediaIds,
                                    activeDownloads = activeDownloads,
                                    downloadEntries = downloadEntriesById,
                                    downloadedPlaylists = downloadedPlaylists,
                                    corruptDownloads = corruptDownloads,
                                    playlists = playlists,
                                    activeMediaId = playbackState.currentTrack?.mediaId,
                                    resolvingMediaId = resolvingMediaId,
                                    isPlaying = playbackState.isPlaying,
                                    onOpenSettings = { settingsOverlayVisible = true },
                                    onOpenCreateSheet = { createSheetVisible = true },
                                    onOpenThemeDialog = { themeDialogVisible = true },
                                    onQuickResume = viewModel::togglePlayPause,
                                    onRequestAudioPermission = requestPermissionsAction,
                                    onScanDevice = viewModel::scanDeviceAudio,
                                    onImportAudioFiles = { safAudioPicker.launch(arrayOf("audio/*")) },
                                    onSearchQueryChange = viewModel::updateSearchQuery,
                                    onSortOrderChange = viewModel::updateSortOrder,
                                    onSelectSegment = viewModel::selectLibrarySegment,
                                    onToggleFavoritesOnly = viewModel::toggleFavoritesOnly,
                                    onTrackClick = viewModel::playSongFromVisibleLibrary,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onPlayAll = { viewModel.playAllVisible(shuffle = false) },
                                    onShuffleAll = { viewModel.playAllVisible(shuffle = true) },
                                    onPlayNext = viewModel::playNext,
                                    onAddToQueue = viewModel::addToQueue,
                                    onAddToPlaylist = viewModel::addSongToPlaylist,
                                    onRenamePlaylist = viewModel::renamePlaylist,
                                    onDeletePlaylist = viewModel::deletePlaylist,
                                    onPlayPlaylist = { id -> viewModel.playPlaylist(id) },
                                    onRequestCustomArtwork = { mediaId ->
                                        pendingArtworkMediaId = mediaId
                                        customCoverPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    onViewArtist = { artist, art ->
                                        activeDetail = DetailDestination.ArtistDetail(artist, art)
                                    },
                                    onViewAlbum = { album, artist, art ->
                                        activeDetail = DetailDestination.AlbumDetail(album, artist, art)
                                    },
                                    onOpenPlaylistDetail = { id, name ->
                                        activeDetail = DetailDestination.PlaylistDetail(id, name)
                                    },
                                    onDownloadTrack = viewModel::downloadTrack,
                                    onSaveCachedTrack = viewModel::saveCachedTrack,
                                    onSaveAllCached = viewModel::saveAllCachedTracks,
                                    isDownloadsPaused = isDownloadsPaused,
                                    onPauseDownloads = viewModel::pauseDownloads,
                                    onResumeDownloads = viewModel::resumeDownloads,
                                    onCancelDownloads = viewModel::cancelDownloads,
                                    onRemoveDownload = viewModel::deleteDownload,
                                    onCancelDownload = { mediaId -> viewModel.cancelDownloads(listOf(mediaId)) },
                                    onRedownloadCorrupt = viewModel::redownloadCorrupt,
                                    onDeleteCorrupt = viewModel::deleteDownload,
                                    onCleanUpCorrupt = viewModel::cleanUpCorruptDownloads,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Settings Screen Overlay (opened from top-left profile avatar or Audio/DSP button)
        SettingsOverlayScreen(
            visible = settingsOverlayVisible,
            onDismiss = { settingsOverlayVisible = false },
        ) {
            AudioEngineDspScreen(
                playbackState = playbackState,
                storageSettings = storageSettings,
                storageOverview = storageOverview,
                themeSettings = themeSettings,
                releaseCheckState = releaseCheckState,
                onOpenThemeDialog = { themeDialogVisible = true },
                onUpdateThemeSettings = viewModel::updateThemeSettings,
                onUpdateDsp = viewModel::updateDspSettings,
                onResetDsp = viewModel::resetDspDefaults,
                onSelectSleepTimer = viewModel::setSleepTimer,
                onSelectSleepTimerEndOfTrack = viewModel::setSleepTimerEndOfTrack,
                onOpenSleepTimerSheet = { sleepTimerSheetVisible = true },
                onUpdateStorageSettings = viewModel::updateStorageSettings,
                onSaveAllCached = { viewModel.saveAllCachedTracks() },
                onClearPlaybackCache = viewModel::clearPlaybackCache,
                onVerifyDownloads = viewModel::verifyAllDownloads,
                onOpenSettingsAssistant = { settingsAssistantVisible = true },
                onEnterTvMode = {
                    settingsOverlayVisible = false
                    tvPreviewMode = true
                },
                onCheckUpdates = viewModel::checkForAppUpdates,
                onOpenReleaseUrl = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                discordConnected = discordConnected,
                onConnectDiscord = { token, appId ->
                    extensionsViewModel.connectDiscordRpc(token, appId.takeIf { it.isNotBlank() })
                },
                onDisconnectDiscord = extensionsViewModel::disconnectDiscordRpc,
            )
        }

        // Create Bottom Sheet (opened from Create bottom bar tab or Library "+" icon)
        CreateActionSheet(
            visible = createSheetVisible,
            onDismiss = { createSheetVisible = false },
            onCreatePlaylist = { name ->
                viewModel.createPlaylist(name)
                selectedTab = CubicTab.LIBRARY
            },
            onImportCsv = {
                importCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
            },
            onImportLocalAudio = {
                safAudioPicker.launch(arrayOf("audio/*"))
            },
            onOpenRewind = { rewindOverlayVisible = true },
            onExportBackup = {
                exportBackupLauncher.launch(CubicBackupManager.DEFAULT_BACKUP_FILENAME)
            },
            onRestoreBackup = {
                restoreBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
            },
        )

        // Full-Screen Now Playing Surface
        NowPlayingOverlay(
            visible = nowPlayingExpanded,
            playbackState = playbackState,
            artworkPalette = activeArtworkPalette,
            lyricsState = lyricsState,
            isFavorite = currentTrackIsFavorite,
            themeSettings = themeSettings,
            activeCanvas = activeCanvas,
            activeDownloads = activeDownloads,
            downloadEntries = downloadEntriesById,
            onDismiss = { nowPlayingExpanded = false },
            onTogglePlayPause = viewModel::togglePlayPause,
            onSkipNext = viewModel::skipToNext,
            onSkipPrevious = viewModel::skipToPrevious,
            onSeekTo = viewModel::seekTo,
            onToggleShuffle = viewModel::toggleShuffle,
            onCycleRepeat = viewModel::cycleRepeatMode,
            onToggleFavorite = viewModel::toggleFavorite,
            onRetry = viewModel::retryPlayback,
            onOpenDsp = { settingsOverlayVisible = true },
            onOpenQueue = { queueSheetVisible = true },
            onOpenSleepTimer = { sleepTimerSheetVisible = true },
            onOpenLyrics = { lyricsSheetVisible = true },
            onOpenComments = {
                if (themeSettings.commentsEnabled) {
                    commentsSheetVisible = true
                    extensionsViewModel.loadCommentsForTrack(playbackState.currentTrack)
                }
            },
            onDownloadTrack = viewModel::downloadTrack,
            onRemoveDownload = viewModel::deleteDownload,
            onCancelDownload = { mediaId -> viewModel.cancelDownloads(listOf(mediaId)) },
            onUpdateThemeSettings = viewModel::updateThemeSettings,
            onChangeCustomArtwork = { mediaId ->
                pendingArtworkMediaId = mediaId
                customCoverPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onViewArtist = { artist, art ->
                val hasLocal = allSongs.any { it.artist.equals(artist, ignoreCase = true) }
                if (hasLocal) {
                    activeDetail = DetailDestination.ArtistDetail(artist, art)
                } else {
                    activeDetail = null
                    selectedTab = CubicTab.SEARCH
                    discoverViewModel.executeSearch(
                        queryOverride = artist,
                        filterOverride = com.cubicmusic.innertube.SearchFilter.ARTISTS,
                    )
                }
            },
            onViewAlbum = { album, artist, art ->
                val hasLocal = allSongs.any { it.album.equals(album, ignoreCase = true) }
                if (hasLocal) {
                    activeDetail = DetailDestination.AlbumDetail(album, artist, art)
                } else {
                    activeDetail = null
                    selectedTab = CubicTab.SEARCH
                    discoverViewModel.executeSearch(
                        queryOverride = listOf(album, artist).filter { it.isNotBlank() }.joinToString(" "),
                        filterOverride = com.cubicmusic.innertube.SearchFilter.ALBUMS,
                    )
                }
            },
        )

        // Queue Modal Sheet
        QueueOverlaySheet(
            visible = queueSheetVisible,
            playbackState = playbackState,
            resolvingMediaId = resolvingMediaId,
            onDismiss = { queueSheetVisible = false },
            onJumpToIndex = viewModel::jumpToQueueIndex,
            onMoveQueueItem = viewModel::moveQueueItem,
            onRemoveAt = viewModel::removeFromQueue,
            onClearQueue = viewModel::clearQueue,
        )

        // Sleep Timer Modal Sheet
        SleepTimerOverlaySheet(
            visible = sleepTimerSheetVisible,
            playbackState = playbackState,
            onDismiss = { sleepTimerSheetVisible = false },
            onSelectMinutes = viewModel::setSleepTimer,
            onSelectEndOfTrack = viewModel::setSleepTimerEndOfTrack,
            onExtendMinutes = viewModel::extendSleepTimer,
            onTurnOff = { viewModel.setSleepTimer(0) },
        )

        // Full-Screen Synced Lyrics & Word-by-Word Karaoke Overlay
        LyricsOverlaySheet(
            visible = lyricsSheetVisible,
            track = playbackState.currentTrack,
            positionMs = playbackState.positionMs,
            lyricsState = lyricsState,
            onDismiss = { lyricsSheetVisible = false },
            onSeekTo = viewModel::seekTo,
            onSelectProvider = extensionsViewModel::switchLyricsProvider,
            onFetchFromSimpMusic = extensionsViewModel::fetchFromSimpMusic,
            onToggleRomanize = extensionsViewModel::toggleRomanization,
            onToggleTranslate = { extensionsViewModel.toggleTranslation() },
            onSaveEditedLyrics = extensionsViewModel::saveInlineEditedLyrics,
        )

        // Track Comments Sheet
        CommentsOverlaySheet(
            visible = commentsSheetVisible && themeSettings.commentsEnabled,
            track = playbackState.currentTrack,
            commentsState = commentsState,
            onDismiss = { commentsSheetVisible = false },
            onRefresh = {
                extensionsViewModel.loadCommentsForTrack(playbackState.currentTrack, forceRefresh = true)
            },
        )

        // Cubic Rewind Story Recap Cards Screen
        CubicRewindOverlay(
            visible = rewindOverlayVisible,
            stats = listeningStats,
            allSongs = allSongs,
            playlists = playlists,
            storageOverview = storageOverview,
            recentHistory = recentHistory,
            onDismiss = { rewindOverlayVisible = false },
            onPlayTopMix = { topTracks ->
                viewModel.playTrackFromList(topTracks, startIndex = 0)
            },
        )

        // Shazam Acoustic Recognition Dialog
        ShazamRecognitionDialog(
            state = shazamState,
            onDismiss = extensionsViewModel::closeShazamDialog,
            onRetryListen = triggerShazamRecognition,
            onSearchAndPlay = { query ->
                activeDetail = null
                selectedTab = CubicTab.SEARCH
                discoverViewModel.setPaneMode(DiscoverPaneMode.DISCOVER)
                discoverViewModel.executeSearch(queryOverride = query)
            },
        )

        // Theme & Palette Engine Picker
        ThemeSelectorDialog(
            visible = themeDialogVisible,
            currentSettings = themeSettings,
            onDismiss = { themeDialogVisible = false },
            onSelectSettings = viewModel::updateThemeSettings,
        )

        // Settings Assistant Overlay
        SettingsAssistantOverlay(
            visible = settingsAssistantVisible,
            dspSettings = playbackState.dspSettings,
            storageSettings = storageSettings,
            themeSettings = themeSettings,
            onDismiss = { settingsAssistantVisible = false },
            onUpdateDsp = viewModel::updateDspSettings,
            onUpdateStorage = viewModel::updateStorageSettings,
            onUpdateTheme = viewModel::updateThemeSettings,
            onSetSleepTimer = viewModel::setSleepTimer,
            onOpenThemeDialog = { themeDialogVisible = true },
            onEnterTvMode = { tvPreviewMode = true },
            onCheckUpdates = viewModel::checkForAppUpdates,
            onExportBackup = {
                exportBackupLauncher.launch(CubicBackupManager.DEFAULT_BACKUP_FILENAME)
            },
        )

        // Hidden official YouTube IFrame Player API container (active only for YouTube videoId fallback)
        YouTubeIFrameHiddenHost()
    }
}
