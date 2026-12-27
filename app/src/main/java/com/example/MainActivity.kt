package com.example

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.cubicmusic.innertube.SearchFilter
import com.example.data.AudioTrack
import com.example.data.PlaylistShareAndImportManager
import com.example.data.backup.CubicBackupManager
import com.example.playback.YouTubeIFrameHiddenHost
import com.example.ui.BackNavigationAction
import com.example.ui.BackNavigationSnapshot
import com.example.ui.CubicMusicViewModel
import com.example.ui.DiscoverPaneMode
import com.example.ui.DiscoverViewModel
import com.example.ui.ExtensionsViewModel
import com.example.ui.LibrarySegment
import com.example.ui.RootTab
import com.example.ui.resolveBackNavigation
import com.example.widget.CubicMusicWidgetProvider
import com.example.widget.WidgetLaunchCommand
import com.example.widget.WidgetStyleAndTiles
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.example.ui.components.AddToPlaylistPickerDialog
import com.example.ui.components.AudioOutputSwitcherSheet
import com.example.ui.components.CommentsOverlaySheet
import com.example.ui.components.CreateActionSheet
import com.example.ui.components.FloatingCsvImportBubble
import com.example.ui.components.LyricsOverlaySheet
import com.example.ui.components.WinterYetiOverlay
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.MusicStreamProTopBar
import com.example.ui.components.NowPlayingOverlay
import com.example.ui.components.ProfileSignInDialog
import com.example.ui.components.QueueOverlaySheet
import com.example.ui.components.SettingsAssistantOverlay
import com.example.ui.components.SettingsOverlayScreen
import com.example.ui.components.ShazamRecognitionDialog
import com.example.ui.components.SleepTimerOverlaySheet
import com.example.ui.components.LanguageOnboardingDialog
import com.example.ui.components.SpotifyBottomNavBar
import com.example.ui.components.SpotifyNavDestination
import com.example.ui.components.StartupSplashScreen
import com.example.system.GitHubReleaseChecker
import com.example.ui.components.ThemeSelectorDialog
import com.example.ui.components.TrackOptionsBottomSheet
import com.example.ui.components.TrackOptionsRequest
import com.example.ui.components.UpdateAvailableDialog
import com.example.ui.screens.AudioEngineDspScreen
import com.example.ui.screens.CubicDetailScreen
import com.example.ui.screens.CubicRewindOverlay
import com.example.ui.screens.CubicTvConsoleScreen
import com.example.ui.screens.DetailDestination
import com.example.ui.screens.DiscoverSearchScreen
import com.example.ui.screens.HomeDiscoverScreen
import com.example.ui.screens.LocalLibraryScreen
import com.example.ui.screens.SoundCapsuleContent
import com.example.ui.screens.SoundCapsuleOverlay
import com.example.ui.screens.isAndroidTvDevice
import com.example.ui.theme.ArtworkPaletteColors
import com.example.ui.theme.ArtworkPaletteExtractor
import com.example.ui.theme.CubicMusicTheme
import com.example.ui.theme.CubicThemePaletteMode
import com.example.ui.theme.SpotifyCanvas
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.SpotifyTextSecondary

private enum class CubicTab(
    val rootTab: RootTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
) {
    HOME(RootTab.HOME, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_tab_home"),
    SEARCH(RootTab.SEARCH, R.string.nav_search, Icons.Rounded.Search, Icons.Rounded.Search, "nav_tab_search"),
    LIBRARY(RootTab.LIBRARY, R.string.nav_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic, "nav_tab_library"),
    CAPSULE(RootTab.CAPSULE, R.string.nav_capsule, Icons.Rounded.AutoGraph, Icons.Outlined.AutoGraph, "nav_tab_capsule"),
    SETTINGS(RootTab.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_tab_settings"),
}

class MainActivity : ComponentActivity() {

    private val viewModel: CubicMusicViewModel by viewModels()
    private val discoverViewModel: DiscoverViewModel by viewModels()
    private val extensionsViewModel: ExtensionsViewModel by viewModels()
    private val _pendingWidgetCommand = MutableStateFlow<WidgetLaunchCommand?>(null)
    private val _openUpdateDialogFromNotification = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingAudioIntent(intent)
        viewModel.checkPendingCloudAuthResult(this)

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
                var showStartupSplash by rememberSaveable { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    if (showStartupSplash) {
                        delay(1600L)
                        showStartupSplash = false
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    CubicMusicRoot(
                        viewModel = viewModel,
                        discoverViewModel = discoverViewModel,
                        extensionsViewModel = extensionsViewModel,
                        activeArtworkPalette = activeArtworkPalette,
                        pendingWidgetCommandFlow = _pendingWidgetCommand.asStateFlow(),
                        onWidgetCommandConsumed = { _pendingWidgetCommand.value = null },
                        openUpdateDialogFromNotificationFlow = _openUpdateDialogFromNotification.asStateFlow(),
                        onUpdateDialogNotificationConsumed = { _openUpdateDialogFromNotification.value = false },
                        isSplashVisible = showStartupSplash,
                    )
                    if (!showStartupSplash) {
                        WinterYetiOverlay(
                            isPlaying = playbackState.isPlaying,
                            currentTrackId = playbackState.currentTrack?.mediaId,
                        )
                    }
                    StartupSplashScreen(visible = showStartupSplash)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.checkPendingCloudAuthResult(this)
    }

    override fun onStop() {
        viewModel.persistPlaybackSnapshot()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingAudioIntent(intent)
    }

    private fun handleIncomingAudioIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                viewModel.importAudioUris(listOf(uri), autoPlayFirst = true)
            }
        }
        WidgetStyleAndTiles.parseLaunchCommand(intent)?.let { cmd ->
            _pendingWidgetCommand.value = cmd
        }
        if (intent?.getBooleanExtra(GitHubReleaseChecker.EXTRA_OPEN_UPDATE_DIALOG, false) == true) {
            _openUpdateDialogFromNotification.value = true
            intent.removeExtra(GitHubReleaseChecker.EXTRA_OPEN_UPDATE_DIALOG)
        }
    }
}

@Composable
private fun CubicMusicRoot(
    viewModel: CubicMusicViewModel,
    discoverViewModel: DiscoverViewModel,
    extensionsViewModel: ExtensionsViewModel,
    activeArtworkPalette: ArtworkPaletteColors?,
    pendingWidgetCommandFlow: StateFlow<WidgetLaunchCommand?>,
    onWidgetCommandConsumed: () -> Unit,
    openUpdateDialogFromNotificationFlow: StateFlow<Boolean>,
    onUpdateDialogNotificationConsumed: () -> Unit,
    isSplashVisible: Boolean = false,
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
    val allHistory by viewModel.allHistory.collectAsStateWithLifecycle()
    val playlistFoldersState by viewModel.playlistFoldersState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val resolvingMediaId by viewModel.resolvingMediaId.collectAsStateWithLifecycle()
    val favoriteMediaIds by viewModel.favoriteMediaIds.collectAsStateWithLifecycle()
    val hiddenPlaylistTracks by viewModel.hiddenPlaylistTracks.collectAsStateWithLifecycle()
    val excludedTasteMediaIds by viewModel.excludedTasteMediaIds.collectAsStateWithLifecycle()
    val bulkLikeProgress by viewModel.bulkLikeProgress.collectAsStateWithLifecycle()
    val discoverState by discoverViewModel.uiState.collectAsStateWithLifecycle()
    val followedArtistIds = discoverState.followedArtistIds
    val searchHistory by discoverViewModel.searchHistory.collectAsStateWithLifecycle()
    val lyricsState by extensionsViewModel.lyricsState.collectAsStateWithLifecycle()
    val activeCanvas by extensionsViewModel.activeCanvas.collectAsStateWithLifecycle()
    val commentsState by extensionsViewModel.commentsState.collectAsStateWithLifecycle()
    val csvBubbleState by extensionsViewModel.csvBubbleState.collectAsStateWithLifecycle()
    val shazamState by extensionsViewModel.shazamState.collectAsStateWithLifecycle()
    val extensionBanner by extensionsViewModel.extensionStatusBanner.collectAsStateWithLifecycle()
    val discordConnectionState by extensionsViewModel.discordConnectionState.collectAsStateWithLifecycle()
    val cloudSyncState by viewModel.cloudSyncState.collectAsStateWithLifecycle()

    val uiPrefs = remember(context) {
        context.getSharedPreferences("cubic_ui_prefs", Context.MODE_PRIVATE)
    }
    var welcomeCardDismissed by rememberSaveable {
        mutableStateOf(uiPrefs.getBoolean("welcome_card_dismissed", false))
    }
    var userDisplayName by rememberSaveable {
        mutableStateOf(uiPrefs.getString("profile_display_name", null))
    }
    var profileDialogVisible by rememberSaveable { mutableStateOf(false) }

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
    var audioOutputSheetVisible by rememberSaveable { mutableStateOf(false) }
    var sleepTimerSheetVisible by rememberSaveable { mutableStateOf(false) }
    var lyricsSheetVisible by rememberSaveable { mutableStateOf(false) }
    var commentsSheetVisible by rememberSaveable { mutableStateOf(false) }
    var rewindOverlayVisible by rememberSaveable { mutableStateOf(false) }
    var soundCapsuleOverlayVisible by rememberSaveable { mutableStateOf(false) }
    var settingsAssistantVisible by rememberSaveable { mutableStateOf(false) }
    var themeDialogVisible by rememberSaveable { mutableStateOf(false) }
    var pendingArtworkMediaId by rememberSaveable { mutableStateOf<String?>(null) }
    var activeTrackOptions by remember { mutableStateOf<TrackOptionsRequest?>(null) }
    var pendingAddToPlaylistTrack by remember { mutableStateOf<AudioTrack?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val currentTrackIsFavorite = remember(allSongs, playbackState.currentTrack?.mediaId) {
        val id = playbackState.currentTrack?.mediaId ?: return@remember false
        allSongs.any { it.mediaId == id && it.isFavorite }
    }

    val pendingWidgetCommand by pendingWidgetCommandFlow.collectAsStateWithLifecycle()

    LaunchedEffect(pendingWidgetCommand) {
        val cmd = pendingWidgetCommand ?: return@LaunchedEffect
        settingsOverlayVisible = false
        queueSheetVisible = false
        lyricsSheetVisible = false
        when (cmd) {
            WidgetLaunchCommand.PlayLikedSongs -> {
                activeDetail = null
                selectedTab = CubicTab.LIBRARY
                viewModel.playFavoriteSongs()
            }
            WidgetLaunchCommand.PlaySongRadio -> {
                activeDetail = null
                viewModel.startSongRadioFromActiveOrRecent()
            }
            is WidgetLaunchCommand.PlayPlaylist -> {
                selectedTab = CubicTab.LIBRARY
                activeDetail = DetailDestination.PlaylistDetail(
                    playlistId = cmd.playlistId,
                    playlistName = cmd.playlistName,
                )
                viewModel.playPlaylist(cmd.playlistId)
            }
            is WidgetLaunchCommand.PlayAlbum -> {
                selectedTab = CubicTab.LIBRARY
                activeDetail = DetailDestination.AlbumDetail(
                    albumName = cmd.albumName,
                    artistName = cmd.artistName,
                    artworkUri = cmd.artworkUri,
                )
                viewModel.playAlbum(cmd.albumName)
            }
            WidgetLaunchCommand.OpenQuickPicks -> {
                activeDetail = null
                selectedTab = CubicTab.HOME
                val quickPicks = discoverState.homeFeed.quickPicks
                if (quickPicks.isNotEmpty()) {
                    discoverViewModel.playOnlineTrackList(quickPicks, startIndex = 0)
                }
            }
            WidgetLaunchCommand.OpenLibrary -> {
                activeDetail = null
                selectedTab = CubicTab.LIBRARY
            }
        }
        onWidgetCommandConsumed()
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

    val importPlaylistFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            activeDetail = null
            selectedTab = CubicTab.LIBRARY
            viewModel.importPlaylistFromFileUri(uri)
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

    val postNotificationsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* User decision recorded; foreground notification will render when granted */ }

    var updateDialogVisible by rememberSaveable { mutableStateOf(false) }
    var postedUpdateNotificationTag by rememberSaveable { mutableStateOf<String?>(null) }
    var shownUpdateDialogTag by rememberSaveable { mutableStateOf<String?>(null) }
    val openUpdateFromNotif by openUpdateDialogFromNotificationFlow.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionStatusChanged(granted)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            postNotificationsPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.checkForAppUpdates(silentOnFailure = true)
    }

    LaunchedEffect(
        isSplashVisible,
        releaseCheckState.isUpdateAvailable,
        releaseCheckState.latestTag,
        discoverState.showLanguageOnboarding,
        openUpdateFromNotif,
    ) {
        if (isSplashVisible) return@LaunchedEffect
        val tag = releaseCheckState.latestTag
        if (releaseCheckState.isUpdateAvailable && !tag.isNullOrBlank()) {
            if (postedUpdateNotificationTag != tag) {
                postedUpdateNotificationTag = tag
                GitHubReleaseChecker.postUpdateNotification(context, releaseCheckState)
            }
            if (!discoverState.showLanguageOnboarding &&
                (shownUpdateDialogTag != tag || openUpdateFromNotif)
            ) {
                shownUpdateDialogTag = tag
                updateDialogVisible = true
                if (openUpdateFromNotif) onUpdateDialogNotificationConsumed()
            }
        } else if (openUpdateFromNotif) {
            onUpdateDialogNotificationConsumed()
            settingsOverlayVisible = true
        }
    }

    LaunchedEffect(playbackState.currentTrack?.mediaId) {
        extensionsViewModel.onActiveTrackChanged(playbackState.currentTrack)
    }

    LaunchedEffect(playbackState.currentTrack?.mediaId, playbackState.durationMs) {
        extensionsViewModel.onTrackDurationUpdated(playbackState.currentTrack?.mediaId, playbackState.durationMs)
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

    var signInDiagnosticDialogMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(cloudSyncState.errorMessage, cloudSyncState.lastErrorTimestampMs) {
        val message = cloudSyncState.errorMessage ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        if (!profileDialogVisible) {
            signInDiagnosticDialogMessage = message
        }
        snackbarHostState.showSnackbar(
            message = message,
            duration = SnackbarDuration.Long,
        )
    }

    val pendingBackAction = resolveBackNavigation(
        BackNavigationSnapshot(
            activeTab = selectedTab.rootTab,
            isTvPreviewMode = tvPreviewMode,
            isHardwareTv = isHardwareTv,
            isProfileDialogOpen = profileDialogVisible,
            isThemeDialogOpen = themeDialogVisible,
            isAddToPlaylistDialogOpen = pendingAddToPlaylistTrack != null,
            isShazamDialogOpen = shazamState.isDialogVisible,
            isTrackOptionsSheetOpen = activeTrackOptions != null,
            isSettingsAssistantOpen = settingsAssistantVisible,
            isAudioOutputSheetOpen = audioOutputSheetVisible,
            isSleepTimerSheetOpen = sleepTimerSheetVisible,
            isCommentsSheetOpen = commentsSheetVisible && themeSettings.commentsEnabled,
            isLyricsSheetOpen = lyricsSheetVisible,
            isQueueSheetOpen = queueSheetVisible,
            isSoundCapsuleOverlayOpen = soundCapsuleOverlayVisible,
            isRewindOverlayOpen = rewindOverlayVisible,
            isCreateSheetOpen = createSheetVisible,
            isSettingsOverlayOpen = settingsOverlayVisible,
            isNowPlayingExpanded = nowPlayingExpanded,
            hasOnlineCollectionOpen = discoverState.browsingCollection != null,
            hasActiveDetailOpen = activeDetail != null,
        ),
    )

    BackHandler(enabled = pendingBackAction != BackNavigationAction.AllowSystemExit) {
        when (pendingBackAction) {
            BackNavigationAction.ExitTvPreview -> tvPreviewMode = false
            BackNavigationAction.DismissProfileDialog -> profileDialogVisible = false
            BackNavigationAction.DismissThemeDialog -> themeDialogVisible = false
            BackNavigationAction.DismissAddToPlaylistDialog -> pendingAddToPlaylistTrack = null
            BackNavigationAction.DismissShazamDialog -> extensionsViewModel.closeShazamDialog()
            BackNavigationAction.DismissTrackOptionsSheet -> activeTrackOptions = null
            BackNavigationAction.DismissSettingsAssistant -> settingsAssistantVisible = false
            BackNavigationAction.DismissAudioOutputSheet -> audioOutputSheetVisible = false
            BackNavigationAction.DismissSleepTimerSheet -> sleepTimerSheetVisible = false
            BackNavigationAction.DismissCommentsSheet -> commentsSheetVisible = false
            BackNavigationAction.DismissLyricsSheet -> lyricsSheetVisible = false
            BackNavigationAction.DismissQueueSheet -> queueSheetVisible = false
            BackNavigationAction.DismissSoundCapsuleOverlay -> soundCapsuleOverlayVisible = false
            BackNavigationAction.DismissRewindOverlay -> rewindOverlayVisible = false
            BackNavigationAction.DismissCreateSheet -> createSheetVisible = false
            BackNavigationAction.DismissSettingsOverlay -> settingsOverlayVisible = false
            BackNavigationAction.CollapseNowPlaying -> nowPlayingExpanded = false
            BackNavigationAction.CloseOnlineCollection -> discoverViewModel.closeOnlineCollection()
            BackNavigationAction.CloseDetailScreen -> activeDetail = null
            BackNavigationAction.NavigateToHome -> {
                activeDetail = null
                if (discoverState.browsingCollection != null) {
                    discoverViewModel.closeOnlineCollection()
                }
                selectedTab = CubicTab.HOME
            }
            BackNavigationAction.AllowSystemExit -> Unit
        }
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
        activeDetail = null
        if (tab != selectedTab && discoverState.browsingCollection != null) {
            discoverViewModel.closeOnlineCollection()
        }
        selectedTab = tab
    }

    val openArtistDestination: (String, String?) -> Unit = { artist, art ->
        val hasLocal = allSongs.any { it.artist.equals(artist, ignoreCase = true) }
        if (hasLocal) {
            activeDetail = DetailDestination.ArtistDetail(artist, art)
        } else {
            activeDetail = null
            selectedTab = CubicTab.SEARCH
            discoverViewModel.selectFilter(SearchFilter.ARTISTS)
            discoverViewModel.executeSearch(queryOverride = artist)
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
            val showTopBar = activeDetail == null && discoverState.browsingCollection == null
            val navDestinations = CubicTab.entries.map { tab ->
                SpotifyNavDestination(
                    id = tab.name,
                    label = stringResource(tab.labelRes),
                    selectedIcon = tab.selectedIcon,
                    unselectedIcon = tab.unselectedIcon,
                    testTag = tab.tag,
                )
            }

            Scaffold(
                containerColor = SpotifyCanvas,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    if (showTopBar) {
                        MusicStreamProTopBar(
                            userDisplayName = userDisplayName,
                            cloudSyncState = cloudSyncState,
                            onBrandClick = { handleTabClick(CubicTab.HOME) },
                            onProfilePillClick = { profileDialogVisible = true },
                        )
                    }
                },
                bottomBar = {
                    Column(
                        modifier = if (useNavigationRail) Modifier.navigationBarsPadding() else Modifier,
                    ) {
                        // Floating Spotify Mini-Player docked directly above the 5-tab bottom bar
                        MiniPlayerBar(
                            playbackState = playbackState,
                            artworkPalette = activeArtworkPalette,
                            isFavorite = currentTrackIsFavorite,
                            activeDownloads = activeDownloads,
                            downloadEntries = downloadEntriesById,
                            onExpand = { nowPlayingExpanded = true },
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onOpenDsp = { handleTabClick(CubicTab.SETTINGS) },
                            onOpenAudioOutput = { audioOutputSheetVisible = true },
                            onDownloadTrack = viewModel::downloadTrack,
                            onRemoveDownload = viewModel::deleteDownload,
                            onCancelDownload = { mediaId -> viewModel.cancelDownloads(listOf(mediaId)) },
                            onRetry = viewModel::retryPlayback,
                        )
                        if (!useNavigationRail) {
                            SpotifyBottomNavBar(
                                destinations = navDestinations,
                                selectedId = if (activeDetail == null) selectedTab.name else "",
                                onSelect = { id ->
                                    CubicTab.entries.firstOrNull { it.name == id }?.let(handleTabClick)
                                },
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .then(if (!showTopBar) Modifier.statusBarsPadding() else Modifier),
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = SpotifyCanvas,
                            modifier = Modifier.fillMaxHeight(),
                        ) {
                            CubicTab.entries.forEach { tab ->
                                val isSelected = selectedTab == tab && activeDetail == null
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
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = SpotifyGreen,
                                        selectedTextColor = Color.White,
                                        unselectedIconColor = SpotifyTextSecondary,
                                        unselectedTextColor = SpotifyTextSecondary,
                                        indicatorColor = SpotifyGreen.copy(alpha = 0.14f),
                                    ),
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
                                followedArtistIds = followedArtistIds,
                                onToggleFollowArtist = discoverViewModel::toggleFollowArtist,
                                favoriteMediaIds = favoriteMediaIds,
                                bulkLikeProgress = bulkLikeProgress,
                                onBulkLikeTracks = viewModel::bulkLikeTracks,
                                onStartSongRadio = viewModel::startSongRadioForTrack,
                                onAddToQueue = viewModel::addToQueue,
                                onExportPlaylistM3u = { id, name ->
                                    viewModel.exportPlaylistAsM3u(id, name) { payload ->
                                        PlaylistShareAndImportManager.sharePlaylistText(context, name, payload, "M3U")
                                    }
                                },
                                onExportPlaylistJson = { id, name ->
                                    viewModel.exportPlaylistAsJson(id, name) { payload ->
                                        PlaylistShareAndImportManager.sharePlaylistText(context, name, payload, "JSON")
                                    }
                                },
                                hiddenMediaIds = (detail as? DetailDestination.PlaylistDetail)
                                    ?.let { hiddenPlaylistTracks[it.playlistId] }
                                    .orEmpty(),
                                playlistEntity = (detail as? DetailDestination.PlaylistDetail)
                                    ?.let { pd -> playlists.firstOrNull { it.playlist.playlistId == pd.playlistId }?.playlist },
                                onUpdatePlaylistDetails = { id, newName, newDesc, newCoverUri, resetToCollage ->
                                    viewModel.updatePlaylistDetails(
                                        playlistId = id,
                                        newName = newName,
                                        newDescription = newDesc,
                                        newCoverImageUri = newCoverUri,
                                        resetCoverToCollage = resetToCollage,
                                    )
                                    activeDetail = DetailDestination.PlaylistDetail(id, newName)
                                },
                                onPlayPlaylistTrack = viewModel::playPlaylistFromIndex,
                                onOpenTrackOptions = { req -> activeTrackOptions = req },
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
                                    onOpenSettings = { selectedTab = CubicTab.SETTINGS },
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
                                    dailyStreak = listeningStats.currentDailyStreak,
                                    themeSettings = themeSettings,
                                    showWelcomeCard = !welcomeCardDismissed,
                                    onDismissWelcomeCard = {
                                        welcomeCardDismissed = true
                                        uiPrefs.edit().putBoolean("welcome_card_dismissed", true).apply()
                                    },
                                    onOpenThemeDialog = { themeDialogVisible = true },
                                    onQuickResume = viewModel::togglePlayPause,
                                    onOpenRewind = { rewindOverlayVisible = true },
                                    onOpenSoundCapsule = { selectedTab = CubicTab.CAPSULE },
                                    onOpenDownloadedLibrary = {
                                        viewModel.selectLibrarySegment(LibrarySegment.DOWNLOADED)
                                        selectedTab = CubicTab.LIBRARY
                                    },
                                    followedArtistIds = followedArtistIds,
                                    onToggleFollowArtist = discoverViewModel::toggleFollowArtist,
                                    favoriteMediaIds = favoriteMediaIds,
                                    bulkLikeProgress = bulkLikeProgress,
                                    onBulkLikeTracks = viewModel::bulkLikeTracks,
                                    recentHistory = recentHistory,
                                    dataSaverEnabled = storageSettings.dataSaverEnabled,
                                    excludedTasteMediaIds = excludedTasteMediaIds,
                                    onOpenTrackOptions = { track ->
                                        activeTrackOptions = TrackOptionsRequest(track = track)
                                    },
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
                                    onDeleteHistoryItem = discoverViewModel::deleteHistoryItem,
                                    onClearAllHistory = discoverViewModel::clearAllHistory,
                                    onIdentifySong = triggerShazamRecognition,
                                    followedArtistIds = followedArtistIds,
                                    onToggleFollowArtist = discoverViewModel::toggleFollowArtist,
                                    favoriteMediaIds = favoriteMediaIds,
                                    bulkLikeProgress = bulkLikeProgress,
                                    onBulkLikeTracks = viewModel::bulkLikeTracks,
                                    excludedTasteMediaIds = excludedTasteMediaIds,
                                    onOpenTrackOptions = { track ->
                                        activeTrackOptions = TrackOptionsRequest(track = track)
                                    },
                                )
                                CubicTab.LIBRARY -> LocalLibraryScreen(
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
                                    onOpenSettings = { selectedTab = CubicTab.SETTINGS },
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
                                    onStartSongRadio = viewModel::startSongRadioForTrack,
                                    recentHistory = recentHistory,
                                    playlistFoldersState = playlistFoldersState,
                                    onUpdatePlaylistDetails = { id, newName, newDesc, newCoverUri, resetToCollage ->
                                        viewModel.updatePlaylistDetails(
                                            playlistId = id,
                                            newName = newName,
                                            newDescription = newDesc,
                                            newCoverImageUri = newCoverUri,
                                            resetCoverToCollage = resetToCollage,
                                        )
                                    },
                                    onCreatePlaylistFolder = viewModel::createPlaylistFolder,
                                    onRenamePlaylistFolder = viewModel::renamePlaylistFolder,
                                    onDeletePlaylistFolder = viewModel::deletePlaylistFolder,
                                    onMovePlaylistToFolder = viewModel::movePlaylistToFolder,
                                    onOpenTrackOptions = { track ->
                                        activeTrackOptions = TrackOptionsRequest(track = track)
                                    },
                                    onCreatePlaylist = viewModel::createPlaylist,
                                    onOpenSoundCapsule = { selectedTab = CubicTab.CAPSULE },
                                )
                                CubicTab.CAPSULE -> SoundCapsuleContent(
                                    allHistory = allHistory,
                                    allSongs = allSongs,
                                    excludedTasteMediaIds = excludedTasteMediaIds,
                                    showBackButton = false,
                                    onPlayTracks = { tracks, idx ->
                                        viewModel.playTrackFromList(tracks, startIndex = idx)
                                    },
                                    onOpenArtist = openArtistDestination,
                                )
                                CubicTab.SETTINGS -> AudioEngineDspScreen(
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
                                    onOpenSoundCapsule = { selectedTab = CubicTab.CAPSULE },
                                    onEnterTvMode = { tvPreviewMode = true },
                                    onCheckUpdates = viewModel::checkForAppUpdates,
                                    onDownloadUpdate = { viewModel.downloadUpdate(context) },
                                    onInstallUpdate = { viewModel.installDownloadedUpdate(context) },
                                    onOpenReleaseUrl = { url ->
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    },
                                    discordConnectionState = discordConnectionState,
                                    onConnectDiscord = { token, appId ->
                                        extensionsViewModel.connectDiscordRpc(token, appId)
                                    },
                                    onDisconnectDiscord = extensionsViewModel::disconnectDiscordRpc,
                                    cloudSyncState = cloudSyncState,
                                    onGoogleSignIn = { viewModel.signInWithGoogle(context) },
                                    onGoogleBrowserSignIn = { viewModel.signInWithGoogleBrowser(context) },
                                    onCloudSignOut = { viewModel.signOutCloud(context) },
                                    onCloudSyncNow = viewModel::syncCloudNow,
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
                onOpenSoundCapsule = {
                    settingsOverlayVisible = false
                    soundCapsuleOverlayVisible = true
                },
                onEnterTvMode = {
                    settingsOverlayVisible = false
                    tvPreviewMode = true
                },
                onCheckUpdates = viewModel::checkForAppUpdates,
                onDownloadUpdate = { viewModel.downloadUpdate(context) },
                onInstallUpdate = { viewModel.installDownloadedUpdate(context) },
                onOpenReleaseUrl = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                discordConnectionState = discordConnectionState,
                onConnectDiscord = { token, appId ->
                    extensionsViewModel.connectDiscordRpc(token, appId)
                },
                onDisconnectDiscord = extensionsViewModel::disconnectDiscordRpc,
                cloudSyncState = cloudSyncState,
                onGoogleSignIn = { viewModel.signInWithGoogle(context) },
                onGoogleBrowserSignIn = { viewModel.signInWithGoogleBrowser(context) },
                onCloudSignOut = { viewModel.signOutCloud(context) },
                onCloudSyncNow = viewModel::syncCloudNow,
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
            onCreatePlaylistFolder = { name ->
                viewModel.createPlaylistFolder(name)
                selectedTab = CubicTab.LIBRARY
            },
            onImportCsv = {
                importCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
            },
            onImportSpotifyPlaylist = extensionsViewModel::importSpotifyPlaylist,
            onImportPlaylistFile = {
                importPlaylistFileLauncher.launch(
                    arrayOf("audio/x-mpegurl", "application/vnd.apple.mpegurl", "application/json", "text/plain", "*/*"),
                )
            },
            onImportLocalAudio = {
                safAudioPicker.launch(arrayOf("audio/*"))
            },
            onOpenRewind = { rewindOverlayVisible = true },
            onOpenSoundCapsule = { soundCapsuleOverlayVisible = true },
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
            activeCanvas = if (storageSettings.dataSaverEnabled) null else activeCanvas,
            activeDownloads = activeDownloads,
            downloadEntries = downloadEntriesById,
            onDismiss = { nowPlayingExpanded = false },
            onTogglePlayPause = viewModel::togglePlayPause,
            onSkipNext = viewModel::skipToNext,
            onSkipPrevious = viewModel::skipToPrevious,
            onSeekTo = viewModel::seekTo,
            onSeekBy = viewModel::seekBy,
            onSetPlaybackSpeed = viewModel::setPlaybackSpeed,
            onToggleShuffle = viewModel::toggleShuffle,
            onCycleRepeat = viewModel::cycleRepeatMode,
            onToggleFavorite = viewModel::toggleFavorite,
            onRetry = viewModel::retryPlayback,
            onOpenDsp = {
                nowPlayingExpanded = false
                activeDetail = null
                selectedTab = CubicTab.SETTINGS
            },
            onOpenAudioOutput = { audioOutputSheetVisible = true },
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
            onStartSongRadio = viewModel::startSongRadioForTrack,
            onViewArtist = openArtistDestination,
            onViewAlbum = { album, artist, art ->
                val hasLocal = allSongs.any { it.album.equals(album, ignoreCase = true) }
                if (hasLocal) {
                    activeDetail = DetailDestination.AlbumDetail(album, artist, art)
                } else {
                    activeDetail = null
                    selectedTab = CubicTab.SEARCH
                    val query = listOf(album, artist)
                        .filter { it.isNotBlank() && !it.equals("YouTube Music", ignoreCase = true) && !it.equals("Single", ignoreCase = true) }
                        .joinToString(" ")
                        .ifBlank { artist }
                    discoverViewModel.selectFilter(SearchFilter.ALBUMS)
                    discoverViewModel.executeSearch(queryOverride = query)
                }
            },
            onOpenTrackOptions = { track ->
                activeTrackOptions = TrackOptionsRequest(
                    track = track,
                    openedFromNowPlaying = true,
                )
            },
            isExcludedFromTasteProfile = playbackState.currentTrack?.mediaId?.let {
                excludedTasteMediaIds.contains(it)
            } == true,
            onToggleExcludeTasteProfile = viewModel::toggleExcludeTrackFromTasteProfile,
            followedArtistIds = followedArtistIds,
            onToggleFollowArtist = discoverViewModel::toggleFollowArtist,
            onToggleRomanizeLyrics = extensionsViewModel::toggleRomanization,
            onRetryLyrics = { track -> extensionsViewModel.retryOrSearchLyrics(track) },
            onJumpToQueueIndex = viewModel::jumpToQueueIndex,
            onRemoveFromQueue = viewModel::removeFromQueue,
            onToggleAutoplay = viewModel::toggleAutoplay,
            onUpdateDsp = viewModel::updateDspSettings,
        )

        // Queue Modal Sheet
        QueueOverlaySheet(
            visible = queueSheetVisible,
            playbackState = playbackState,
            resolvingMediaId = resolvingMediaId,
            favoriteMediaIds = favoriteMediaIds,
            bulkLikeProgress = bulkLikeProgress,
            onBulkLikeTracks = viewModel::bulkLikeTracks,
            onToggleAutoplay = viewModel::toggleAutoplay,
            onDismiss = { queueSheetVisible = false },
            onJumpToIndex = viewModel::jumpToQueueIndex,
            onMoveItem = viewModel::moveQueueItem,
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

        // Audio Output / Bluetooth / Cast Device Switcher Bottom Sheet
        AudioOutputSwitcherSheet(
            visible = audioOutputSheetVisible,
            onDismiss = { audioOutputSheetVisible = false },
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
            onRetryOrSearchLyrics = extensionsViewModel::retryOrSearchLyrics,
            onAdjustSyncOffset = { track, deltaMs -> extensionsViewModel.adjustSyncOffset(track.mediaId, deltaMs) },
            onResetSyncOffset = { track -> extensionsViewModel.resetSyncOffset(track.mediaId) },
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
            excludedTasteMediaIds = excludedTasteMediaIds,
            onDismiss = { rewindOverlayVisible = false },
            onPlayTopMix = { topTracks ->
                viewModel.playTrackFromList(topTracks, startIndex = 0)
            },
            onOpenSoundCapsule = { soundCapsuleOverlayVisible = true },
        )

        // Monthly Sound Capsule Analytics Overlay
        SoundCapsuleOverlay(
            visible = soundCapsuleOverlayVisible,
            allHistory = allHistory,
            allSongs = allSongs,
            excludedTasteMediaIds = excludedTasteMediaIds,
            onDismiss = { soundCapsuleOverlayVisible = false },
            onPlayTracks = { tracks, idx ->
                viewModel.playTrackFromList(tracks, startIndex = idx)
            },
            onOpenArtist = { artist, art ->
                val hasLocal = allSongs.any { it.artist.equals(artist, ignoreCase = true) }
                if (hasLocal) {
                    activeDetail = DetailDestination.ArtistDetail(artist, art)
                } else {
                    activeDetail = null
                    selectedTab = CubicTab.SEARCH
                    discoverViewModel.selectFilter(SearchFilter.ARTISTS)
                    discoverViewModel.executeSearch(queryOverride = artist)
                }
            },
        )

        // Unified Spotify-style Track Options Bottom Sheet
        val currentOptionsReq = activeTrackOptions
        TrackOptionsBottomSheet(
            request = currentOptionsReq,
            playbackState = playbackState,
            isFavorite = currentOptionsReq != null && (
                favoriteMediaIds.contains(currentOptionsReq.track.mediaId) ||
                    allSongs.any { it.mediaId == currentOptionsReq.track.mediaId && it.isFavorite }
                ),
            isHiddenInPlaylist = currentOptionsReq?.playlistId?.let { plId ->
                hiddenPlaylistTracks[plId]?.contains(currentOptionsReq.track.mediaId) == true
            } ?: false,
            isExcludedFromTasteProfile = currentOptionsReq != null &&
                excludedTasteMediaIds.contains(currentOptionsReq.track.mediaId),
            activeDownloads = activeDownloads,
            downloadEntries = downloadEntriesById,
            onDismiss = { activeTrackOptions = null },
            onOpenLyrics = { targetTrack ->
                if (targetTrack.mediaId != playbackState.currentTrack?.mediaId) {
                    extensionsViewModel.onActiveTrackChanged(targetTrack)
                }
                lyricsSheetVisible = true
            },
            onToggleFavorite = viewModel::toggleFavoriteTrack,
            onAddToPlaylist = { targetTrack -> pendingAddToPlaylistTrack = targetTrack },
            onToggleHideInPlaylist = viewModel::toggleHideTrackInPlaylist,
            onAddToQueue = viewModel::addToQueue,
            onPlayNext = viewModel::playNext,
            onGoToQueue = { queueSheetVisible = true },
            onGoToAlbum = { targetTrack ->
                nowPlayingExpanded = false
                val hasLocal = allSongs.any { it.album.equals(targetTrack.album, ignoreCase = true) }
                if (hasLocal) {
                    activeDetail = DetailDestination.AlbumDetail(
                        albumName = targetTrack.album,
                        artistName = targetTrack.artist,
                        artworkUri = targetTrack.artworkUri,
                    )
                } else {
                    activeDetail = null
                    selectedTab = CubicTab.SEARCH
                    val query = listOf(targetTrack.album, targetTrack.artist)
                        .filter {
                            it.isNotBlank() &&
                                !it.equals("YouTube Music", ignoreCase = true) &&
                                !it.equals("Single", ignoreCase = true) &&
                                !it.equals("Unknown Album", ignoreCase = true)
                        }
                        .joinToString(" ")
                        .ifBlank { targetTrack.artist }
                    discoverViewModel.selectFilter(SearchFilter.ALBUMS)
                    discoverViewModel.executeSearch(queryOverride = query)
                }
            },
            onGoToArtists = { targetTrack ->
                nowPlayingExpanded = false
                val hasLocal = allSongs.any { it.artist.equals(targetTrack.artist, ignoreCase = true) }
                if (hasLocal) {
                    activeDetail = DetailDestination.ArtistDetail(
                        artistName = targetTrack.artist,
                        artworkUri = targetTrack.artworkUri,
                    )
                } else {
                    activeDetail = null
                    selectedTab = CubicTab.SEARCH
                    discoverViewModel.selectFilter(SearchFilter.ARTISTS)
                    discoverViewModel.executeSearch(queryOverride = targetTrack.artist)
                }
            },
            onToggleExcludeTasteProfile = viewModel::toggleExcludeTrackFromTasteProfile,
            onOpenSleepTimer = { sleepTimerSheetVisible = true },
            onGoToSongRadio = viewModel::startSongRadioForTrack,
            onDownloadTrack = viewModel::downloadTrack,
            onRemoveDownload = viewModel::deleteDownload,
            onCancelDownload = { mediaId -> viewModel.cancelDownloads(listOf(mediaId)) },
            onRemoveFromPlaylist = viewModel::removeSongFromPlaylist,
            onOpenDsp = {
                nowPlayingExpanded = false
                settingsOverlayVisible = true
            },
        )

        // Add to Playlist Picker Dialog (triggered from TrackOptionsBottomSheet)
        AddToPlaylistPickerDialog(
            track = pendingAddToPlaylistTrack,
            playlists = playlists,
            onDismiss = { pendingAddToPlaylistTrack = null },
            onSelectPlaylist = { playlistId, track ->
                val name = playlists.firstOrNull { it.playlist.playlistId == playlistId }?.playlist?.name ?: "Playlist"
                viewModel.addSongToPlaylist(playlistId, name, track)
            },
            onCreatePlaylistAndAdd = { name, track ->
                viewModel.createPlaylistAndAddTrack(name, track)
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

        // First-launch preferred music language picker (shown once after splash exits)
        LanguageOnboardingDialog(
            visible = !isSplashVisible && discoverState.showLanguageOnboarding,
            initialSelected = discoverState.preferredLanguages,
            onConfirm = discoverViewModel::savePreferredLanguages,
            onSkip = discoverViewModel::skipLanguageOnboarding,
        )

        // Update available prompt (shown after splash exits when a newer GitHub Release exists)
        UpdateAvailableDialog(
            visible = !isSplashVisible && updateDialogVisible,
            releaseCheckState = releaseCheckState,
            onDismiss = { updateDialogVisible = false },
            onDownload = { viewModel.downloadUpdate(context) },
            onInstall = { viewModel.installDownloadedUpdate(context) },
            onOpenGitHub = { url ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            },
        )

        if (profileDialogVisible) {
            ProfileSignInDialog(
                currentName = userDisplayName,
                cloudSyncState = cloudSyncState,
                onDismiss = { profileDialogVisible = false },
                onGoogleSignIn = { viewModel.signInWithGoogle(context) },
                onGoogleBrowserSignIn = { viewModel.signInWithGoogleBrowser(context) },
                onCloudSignOut = { viewModel.signOutCloud(context) },
                onCloudSyncNow = viewModel::syncCloudNow,
                onSaveFirebaseApiKey = { viewModel.saveFirebaseApiKey(it) },
                onSaveProfileName = { name ->
                    userDisplayName = name
                    if (name.isNullOrBlank()) {
                        uiPrefs.edit().remove("profile_display_name").apply()
                    } else {
                        uiPrefs.edit().putString("profile_display_name", name).apply()
                    }
                },
                onOpenSettingsTab = { handleTabClick(CubicTab.SETTINGS) },
            )
        }

        signInDiagnosticDialogMessage?.let { errMsg ->
            AlertDialog(
                onDismissRequest = { signInDiagnosticDialogMessage = null },
                title = { Text("Google Sign-In Diagnostic") },
                text = { Text(errMsg) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            signInDiagnosticDialogMessage = null
                            viewModel.signInWithGoogleBrowser(context)
                        },
                        modifier = Modifier.testTag("sign_in_diagnostic_browser_button"),
                    ) {
                        Text(stringResource(R.string.cloud_sync_continue_google_browser))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { signInDiagnosticDialogMessage = null },
                        modifier = Modifier.testTag("sign_in_diagnostic_dismiss_button"),
                    ) {
                        Text(stringResource(R.string.action_close))
                    }
                },
            )
        }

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
            onPinHomeWidget = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val appWidgetManager = AppWidgetManager.getInstance(context)
                    if (appWidgetManager.isRequestPinAppWidgetSupported) {
                        val provider = ComponentName(context, CubicMusicWidgetProvider::class.java)
                        appWidgetManager.requestPinAppWidget(provider, null, null)
                    } else {
                        Toast.makeText(
                            context,
                            "Add the Music Stream Pro widget from your launcher's widget picker",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                } else {
                    Toast.makeText(
                        context,
                        "Add the Music Stream Pro widget from your launcher's widget picker",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onOpenLibrary = {
                settingsOverlayVisible = false
                activeDetail = null
                selectedTab = CubicTab.LIBRARY
            },
        )

        // Persistent floating CSV conversion bubble across all screens & overlays
        FloatingCsvImportBubble(
            state = csvBubbleState,
            onToggleCollapse = extensionsViewModel::toggleCsvBubbleCollapsed,
            onDismissCompleted = extensionsViewModel::dismissCsvBubbleIfCompleted,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp),
        )

        // Hidden official YouTube IFrame Player API container (active only for YouTube videoId fallback)
        YouTubeIFrameHiddenHost()
    }
}
