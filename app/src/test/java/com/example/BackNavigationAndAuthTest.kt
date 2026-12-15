package com.example

import android.app.Activity
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCustomException
import androidx.credentials.exceptions.NoCredentialException
import androidx.test.core.app.ApplicationProvider
import com.example.data.cloud.CloudAuthManager
import com.example.data.cloud.CloudAuthManager.findActivity
import com.example.data.cloud.CloudFirebaseBootstrap
import com.example.data.cloud.GoogleIdTokenFlowOutcome
import com.example.ui.BackNavigationAction
import com.example.ui.BackNavigationSnapshot
import com.example.ui.RootTab
import com.example.ui.resolveBackNavigation
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackNavigationAndAuthTest {

    // ── BackHandler / Tab Navigation Priority Tests ──────────────────────────

    @Test
    fun backPressOnNonHomeTabsNavigatesBackToHomeInsteadOfExiting() {
        val nonHomeTabs = listOf(
            RootTab.SEARCH,
            RootTab.LIBRARY,
            RootTab.CAPSULE,
            RootTab.SETTINGS,
        )
        for (tab in nonHomeTabs) {
            val action = resolveBackNavigation(BackNavigationSnapshot(activeTab = tab))
            assertEquals(
                "Expected Back on $tab to navigate to HOME",
                BackNavigationAction.NavigateToHome,
                action,
            )
        }
    }

    @Test
    fun backPressOnHomeWithNoOverlaysAllowsSystemExit() {
        val action = resolveBackNavigation(BackNavigationSnapshot(activeTab = RootTab.HOME))
        assertEquals(BackNavigationAction.AllowSystemExit, action)
    }

    @Test
    fun backPressClosesModalsSheetsNowPlayingAndDetailsBeforeSwitchingTabs() {
        // Profile dialog beats Track Options, Now Playing, Detail, and non-Home tab
        assertEquals(
            BackNavigationAction.DismissProfileDialog,
            resolveBackNavigation(
                BackNavigationSnapshot(
                    activeTab = RootTab.LIBRARY,
                    isProfileDialogOpen = true,
                    isTrackOptionsSheetOpen = true,
                    isNowPlayingExpanded = true,
                    hasActiveDetailOpen = true,
                ),
            ),
        )

        // Track Options sheet closes before Now Playing or Detail
        assertEquals(
            BackNavigationAction.DismissTrackOptionsSheet,
            resolveBackNavigation(
                BackNavigationSnapshot(
                    activeTab = RootTab.SEARCH,
                    isTrackOptionsSheetOpen = true,
                    isLyricsSheetOpen = true,
                    isNowPlayingExpanded = true,
                    hasOnlineCollectionOpen = true,
                ),
            ),
        )

        // Lyrics / Queue / SleepTimer / AudioOutput sheets close before Now Playing collapses
        assertEquals(
            BackNavigationAction.DismissLyricsSheet,
            resolveBackNavigation(
                BackNavigationSnapshot(
                    activeTab = RootTab.HOME,
                    isLyricsSheetOpen = true,
                    isQueueSheetOpen = true,
                    isNowPlayingExpanded = true,
                ),
            ),
        )
        assertEquals(
            BackNavigationAction.DismissQueueSheet,
            resolveBackNavigation(
                BackNavigationSnapshot(
                    activeTab = RootTab.SETTINGS,
                    isQueueSheetOpen = true,
                    isNowPlayingExpanded = true,
                ),
            ),
        )

        // Full-Screen Now Playing collapses before closing Detail or returning to Home
        assertEquals(
            BackNavigationAction.CollapseNowPlaying,
            resolveBackNavigation(
                BackNavigationSnapshot(
                    activeTab = RootTab.CAPSULE,
                    isNowPlayingExpanded = true,
                    hasOnlineCollectionOpen = true,
                    hasActiveDetailOpen = true,
                ),
            ),
        )

        // Online collection and Playlist/Album/Artist detail close before returning to Home
        assertEquals(
            BackNavigationAction.CloseOnlineCollection,
            resolveBackNavigation(
                BackNavigationSnapshot(
                    activeTab = RootTab.SEARCH,
                    hasOnlineCollectionOpen = true,
                    hasActiveDetailOpen = true,
                ),
            ),
        )
        assertEquals(
            BackNavigationAction.CloseDetailScreen,
            resolveBackNavigation(
                BackNavigationSnapshot(
                    activeTab = RootTab.LIBRARY,
                    hasActiveDetailOpen = true,
                ),
            ),
        )
    }

    @Test
    fun tvPreviewExitsOnBackOnlyWhenNotHardwareTv() {
        assertEquals(
            BackNavigationAction.ExitTvPreview,
            resolveBackNavigation(
                BackNavigationSnapshot(
                    activeTab = RootTab.SETTINGS,
                    isTvPreviewMode = true,
                    isHardwareTv = false,
                ),
            ),
        )
        assertEquals(
            BackNavigationAction.NavigateToHome,
            resolveBackNavigation(
                BackNavigationSnapshot(
                    activeTab = RootTab.SETTINGS,
                    isTvPreviewMode = true,
                    isHardwareTv = true,
                ),
            ),
        )
    }

    // ── Firebase API Key Selection Tests ─────────────────────────────────────

    @Test
    fun selectValidApiKeySkipsBlanksAndPlaceholdersAndPicksFirstRealKey() {
        assertNull(
            CloudFirebaseBootstrap.selectValidApiKey(
                null,
                "",
                "   ",
                "MY_FIREBASE_API_KEY",
                "MY_OTHER_PLACEHOLDER",
                "null",
            ),
        )
        assertEquals(
            "AIzaSyValidFromEnv12345",
            CloudFirebaseBootstrap.selectValidApiKey(
                "",
                "MY_FIREBASE_API_KEY",
                "  AIzaSyValidFromEnv12345  ",
                "AIzaSySecondaryFallback",
            ),
        )
        assertEquals(
            "AIzaSyPrimaryKey",
            CloudFirebaseBootstrap.selectValidApiKey(
                "AIzaSyPrimaryKey",
                "AIzaSySecondaryKey",
            ),
        )
    }

    // ── Credential Manager Request Builder & Activity Unwrapping Tests ───────

    @Test
    fun primaryAndFallbackCredentialRequestsUseExpectedGoogleIdOptions() {
        val clientId = CloudFirebaseBootstrap.WEB_SERVER_CLIENT_ID

        val primaryReq = CloudAuthManager.buildPrimaryGoogleIdRequest(clientId)
        assertEquals(1, primaryReq.credentialOptions.size)
        val primaryOpt = primaryReq.credentialOptions.single() as GetGoogleIdOption
        assertEquals(clientId, primaryOpt.serverClientId)
        assertFalse(primaryOpt.filterByAuthorizedAccounts)
        assertFalse(primaryOpt.autoSelectEnabled)

        val fallbackReq = CloudAuthManager.buildFallbackSignInButtonRequest(clientId)
        assertEquals(1, fallbackReq.credentialOptions.size)
        val fallbackOpt = fallbackReq.credentialOptions.single() as GetSignInWithGoogleOption
        assertEquals(clientId, fallbackOpt.serverClientId)
    }

    @Test
    fun firebaseBootstrapUsesRegisteredAndroidApplicationId() {
        assertEquals(
            "1:180554954946:android:306b71880d964942cf235b",
            CloudFirebaseBootstrap.APPLICATION_ID,
        )
    }

    @Test
    fun findActivityUnwrapsNestedContextWrappersToComponentActivityOnly() {
        val componentActivity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        val wrappedComponent = ContextWrapper(ContextWrapper(componentActivity))
        assertSame(componentActivity, wrappedComponent.findActivity())
        assertNull(componentActivity.applicationContext.findActivity())

        val plainActivity = Robolectric.buildActivity(Activity::class.java).create().get()
        assertNull(plainActivity.findActivity())
    }

    // ── Credential Manager Two-Step Fallback & Error Handling Tests ──────────

    @Test
    fun primarySuccessReturnsTokenWithoutInvokingFallback() = runBlocking {
        var fallbackCalled = false
        val outcome = CloudAuthManager.executeGoogleIdTokenFlow(
            packageName = "com.aistudio.cubicmusic.v7k2mp",
            primaryAttempt = { "id_token_primary" },
            fallbackAttempt = {
                fallbackCalled = true
                "id_token_fallback"
            },
            logWarning = { _, _ -> },
            logError = { _, _ -> },
        )
        assertEquals(
            GoogleIdTokenFlowOutcome.TokenAcquired(idToken = "id_token_primary", usedFallback = false),
            outcome,
        )
        assertFalse(fallbackCalled)
    }

    @Test
    fun primaryNoCredentialExceptionFallsBackToSignInWithGoogleOption() = runBlocking {
        var fallbackCalled = false
        val outcome = CloudAuthManager.executeGoogleIdTokenFlow(
            packageName = "com.aistudio.cubicmusic.v7k2mp",
            primaryAttempt = { throw NoCredentialException("No credentials available") },
            fallbackAttempt = {
                fallbackCalled = true
                "id_token_from_button_flow"
            },
            logWarning = { _, _ -> },
            logError = { _, _ -> },
        )
        assertTrue(fallbackCalled)
        assertEquals(
            GoogleIdTokenFlowOutcome.TokenAcquired(idToken = "id_token_from_button_flow", usedFallback = true),
            outcome,
        )
    }

    @Test
    fun primaryAndFallbackFailuresReturnDiagnosticErrorMessage() = runBlocking {
        val outcome = CloudAuthManager.executeGoogleIdTokenFlow(
            packageName = "com.aistudio.cubicmusic.v7k2mp",
            primaryAttempt = { throw NoCredentialException("No saved credentials") },
            fallbackAttempt = {
                throw GetCredentialCustomException(
                    type = "com.google.android.gms.common.api.ApiException",
                    errorMessage = "16: DEVELOPER_ERROR [28444]",
                )
            },
            logWarning = { _, _ -> },
            logError = { _, _ -> },
        )
        assertTrue(outcome is GoogleIdTokenFlowOutcome.Failed)
        val failed = outcome as GoogleIdTokenFlowOutcome.Failed
        assertTrue(failed.fallbackAttempted)
        assertTrue(failed.errorMessage.contains("SHA-1"))
        assertTrue(failed.errorMessage.contains("com.aistudio.cubicmusic.v7k2mp"))
        assertTrue(failed.errorMessage.contains(CloudFirebaseBootstrap.PROJECT_ID))
    }

    @Test
    fun userCancellationReturnsExactExceptionDiagnosticWithoutRunningFallback() = runBlocking {
        var fallbackCalled = false
        val outcome = CloudAuthManager.executeGoogleIdTokenFlow(
            packageName = "com.aistudio.cubicmusic.v7k2mp",
            primaryAttempt = { throw GetCredentialCancellationException("User cancelled") },
            fallbackAttempt = {
                fallbackCalled = true
                "should_not_run"
            },
            logWarning = { _, _ -> },
            logError = { _, _ -> },
        )
        assertTrue(outcome is GoogleIdTokenFlowOutcome.Cancelled)
        val cancelled = outcome as GoogleIdTokenFlowOutcome.Cancelled
        assertTrue(cancelled.diagnosticMessage.contains("GetCredentialCancellationException"))
        assertTrue(cancelled.diagnosticMessage.contains("User cancelled"))
        assertFalse(fallbackCalled)
    }

    @Test
    fun recoverablePlayServicesCancellationFallsBackToSignInWithGoogleOption() = runBlocking {
        var fallbackCalled = false
        val outcome = CloudAuthManager.executeGoogleIdTokenFlow(
            packageName = "com.aistudio.cubicmusic.v7k2mp",
            primaryAttempt = {
                throw GetCredentialCancellationException(
                    "[28436] Caller has been temporarily blocked due to too many canceled sign-in prompts",
                )
            },
            fallbackAttempt = {
                fallbackCalled = true
                "id_token_after_cooldown_fallback"
            },
            logWarning = { _, _ -> },
            logError = { _, _ -> },
        )
        assertTrue(fallbackCalled)
        assertEquals(
            GoogleIdTokenFlowOutcome.TokenAcquired(
                idToken = "id_token_after_cooldown_fallback",
                usedFallback = true,
            ),
            outcome,
        )
    }

    @Test
    fun coroutineCancellationIsRethrownCleanly() = runBlocking {
        var caught = false
        try {
            CloudAuthManager.executeGoogleIdTokenFlow(
                packageName = "com.aistudio.cubicmusic.v7k2mp",
                primaryAttempt = { throw CancellationException("scope cancelled") },
                fallbackAttempt = { "unused" },
                logWarning = { _, _ -> },
                logError = { _, _ -> },
            )
        } catch (_: CancellationException) {
            caught = true
        }
        assertTrue(caught)
    }

    @Test
    fun formatSignInErrorMessageProducesClearMessagesForAuthNoCredAndNetworkErrors() {
        val invalidKeyMsg = CloudAuthManager.formatSignInErrorMessage(
            throwable = FirebaseAuthException("ERROR_INVALID_API_KEY", "API key not valid."),
            packageName = "com.aistudio.cubicmusic.v7k2mp",
        )
        assertTrue(invalidKeyMsg.contains("ERROR_INVALID_API_KEY"))
        assertTrue(invalidKeyMsg.contains("FIREBASE_API_KEY"))

        val noCredMsg = CloudAuthManager.formatSignInErrorMessage(
            throwable = NoCredentialException("Cannot find matching credential"),
            packageName = "com.aistudio.cubicmusic.v7k2mp",
        )
        assertTrue(noCredMsg.contains("NoCredentialException"))
        assertTrue(noCredMsg.contains("SHA-1"))

        val networkMsg = CloudAuthManager.formatSignInErrorMessage(
            throwable = IllegalStateException("Network connection lost"),
            packageName = "com.aistudio.cubicmusic.v7k2mp",
        )
        assertTrue(networkMsg.contains("Network error"))
        assertTrue(networkMsg.contains("IllegalStateException"))
    }

    @Test
    fun googleOAuthProviderTargetsGoogleComForBrowserCustomTabFallback() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val testAppName = "oauth-provider-unit-test"
        val firebaseApp = FirebaseApp.getApps(ctx).firstOrNull { it.name == testAppName }
            ?: FirebaseApp.initializeApp(
                ctx,
                FirebaseOptions.Builder()
                    .setProjectId(CloudFirebaseBootstrap.PROJECT_ID)
                    .setApplicationId(CloudFirebaseBootstrap.APPLICATION_ID)
                    .setApiKey("AIzaSyUnitTestPlaceholderKey12345")
                    .build(),
                testAppName,
            )
        val auth = FirebaseAuth.getInstance(firebaseApp)
        val provider = CloudAuthManager.buildGoogleOAuthProvider(auth)
        assertEquals("google.com", provider.providerId)
        assertEquals(
            "180554954946-q3k2c26692t1u9d7hn5fm189cbjhb4be.apps.googleusercontent.com",
            CloudFirebaseBootstrap.WEB_SERVER_CLIENT_ID,
        )
    }
}
