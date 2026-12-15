package com.example.ui

/**
 * Top-level bottom navigation tabs in Music Stream Pro.
 */
enum class RootTab {
    HOME,
    SEARCH,
    LIBRARY,
    CAPSULE,
    SETTINGS,
}

/**
 * Immutable snapshot of open overlays, modal sheets, dialogs, detail screens, and the current tab
 * used to determine deterministic Android system Back button behavior.
 */
data class BackNavigationSnapshot(
    val activeTab: RootTab = RootTab.HOME,
    val isTvPreviewMode: Boolean = false,
    val isHardwareTv: Boolean = false,
    val isProfileDialogOpen: Boolean = false,
    val isThemeDialogOpen: Boolean = false,
    val isAddToPlaylistDialogOpen: Boolean = false,
    val isShazamDialogOpen: Boolean = false,
    val isTrackOptionsSheetOpen: Boolean = false,
    val isSettingsAssistantOpen: Boolean = false,
    val isAudioOutputSheetOpen: Boolean = false,
    val isSleepTimerSheetOpen: Boolean = false,
    val isCommentsSheetOpen: Boolean = false,
    val isLyricsSheetOpen: Boolean = false,
    val isQueueSheetOpen: Boolean = false,
    val isSoundCapsuleOverlayOpen: Boolean = false,
    val isRewindOverlayOpen: Boolean = false,
    val isCreateSheetOpen: Boolean = false,
    val isSettingsOverlayOpen: Boolean = false,
    val isNowPlayingExpanded: Boolean = false,
    val hasOnlineCollectionOpen: Boolean = false,
    val hasActiveDetailOpen: Boolean = false,
)

/**
 * Deterministic action to execute when the Android system Back button is pressed.
 */
sealed interface BackNavigationAction {
    data object ExitTvPreview : BackNavigationAction
    data object DismissProfileDialog : BackNavigationAction
    data object DismissThemeDialog : BackNavigationAction
    data object DismissAddToPlaylistDialog : BackNavigationAction
    data object DismissShazamDialog : BackNavigationAction
    data object DismissTrackOptionsSheet : BackNavigationAction
    data object DismissSettingsAssistant : BackNavigationAction
    data object DismissAudioOutputSheet : BackNavigationAction
    data object DismissSleepTimerSheet : BackNavigationAction
    data object DismissCommentsSheet : BackNavigationAction
    data object DismissLyricsSheet : BackNavigationAction
    data object DismissQueueSheet : BackNavigationAction
    data object DismissSoundCapsuleOverlay : BackNavigationAction
    data object DismissRewindOverlay : BackNavigationAction
    data object DismissCreateSheet : BackNavigationAction
    data object DismissSettingsOverlay : BackNavigationAction
    data object CollapseNowPlaying : BackNavigationAction
    data object CloseOnlineCollection : BackNavigationAction
    data object CloseDetailScreen : BackNavigationAction
    data object NavigateToHome : BackNavigationAction
    data object AllowSystemExit : BackNavigationAction
}

/**
 * Resolves the highest-priority Back action:
 * 1. Top-most modal dialog / sheet / overlay / Now Playing / Detail screen closes first.
 * 2. Else if on any non-Home tab (Search, Library, Capsule, Settings), return to Home.
 * 3. Only allow system Back to exit/minimize when on Home with nothing open.
 */
fun resolveBackNavigation(snapshot: BackNavigationSnapshot): BackNavigationAction = when {
    snapshot.isTvPreviewMode && !snapshot.isHardwareTv -> BackNavigationAction.ExitTvPreview
    snapshot.isProfileDialogOpen -> BackNavigationAction.DismissProfileDialog
    snapshot.isThemeDialogOpen -> BackNavigationAction.DismissThemeDialog
    snapshot.isAddToPlaylistDialogOpen -> BackNavigationAction.DismissAddToPlaylistDialog
    snapshot.isShazamDialogOpen -> BackNavigationAction.DismissShazamDialog
    snapshot.isTrackOptionsSheetOpen -> BackNavigationAction.DismissTrackOptionsSheet
    snapshot.isSettingsAssistantOpen -> BackNavigationAction.DismissSettingsAssistant
    snapshot.isAudioOutputSheetOpen -> BackNavigationAction.DismissAudioOutputSheet
    snapshot.isSleepTimerSheetOpen -> BackNavigationAction.DismissSleepTimerSheet
    snapshot.isCommentsSheetOpen -> BackNavigationAction.DismissCommentsSheet
    snapshot.isLyricsSheetOpen -> BackNavigationAction.DismissLyricsSheet
    snapshot.isQueueSheetOpen -> BackNavigationAction.DismissQueueSheet
    snapshot.isSoundCapsuleOverlayOpen -> BackNavigationAction.DismissSoundCapsuleOverlay
    snapshot.isRewindOverlayOpen -> BackNavigationAction.DismissRewindOverlay
    snapshot.isCreateSheetOpen -> BackNavigationAction.DismissCreateSheet
    snapshot.isSettingsOverlayOpen -> BackNavigationAction.DismissSettingsOverlay
    snapshot.isNowPlayingExpanded -> BackNavigationAction.CollapseNowPlaying
    snapshot.hasOnlineCollectionOpen -> BackNavigationAction.CloseOnlineCollection
    snapshot.hasActiveDetailOpen -> BackNavigationAction.CloseDetailScreen
    snapshot.activeTab != RootTab.HOME -> BackNavigationAction.NavigateToHome
    else -> BackNavigationAction.AllowSystemExit
}
