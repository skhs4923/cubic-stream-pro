package com.example.data.cloud

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * Holds the initialized FirebaseApp, FirebaseAuth, and named Cloud Firestore handles targeting
 * Music Stream Pro Web's Firebase project (`tranquil-site-6k4jk`) and Enterprise named database
 * (`ai-studio-b8a27c2d-a579-46aa-bc75-ce34b88703a9`).
 */
data class CloudFirebaseHandles(
    val firebaseApp: FirebaseApp,
    val auth: FirebaseAuth,
    val firestore: FirebaseFirestore,
)

enum class FirestoreOperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

object CloudFirebaseBootstrap {
    const val NAMED_APP_ID = "music-stream-pro-web-sync"
    const val PROJECT_ID = "tranquil-site-6k4jk"
    const val APPLICATION_ID = "1:180554954946:web:6eaa09b56bd15560cf235b"
    const val GCM_SENDER_ID = "180554954946"
    const val STORAGE_BUCKET = "tranquil-site-6k4jk.firebasestorage.app"
    const val FIRESTORE_DATABASE_ID = "ai-studio-b8a27c2d-a579-46aa-bc75-ce34b88703a9"
    const val WEB_SERVER_CLIENT_ID =
        "180554954946-q3k2c26692t1u9d7hn5fm189cbjhb4be.apps.googleusercontent.com"

    private const val PLACEHOLDER_API_KEY = "MY_FIREBASE_API_KEY"

    @Volatile
    private var cachedHandles: CloudFirebaseHandles? = null

    fun resolveConfiguredApiKey(context: Context): String? {
        val fromBuildConfig = BuildConfig.FIREBASE_API_KEY.trim()
        if (fromBuildConfig.isNotEmpty() && fromBuildConfig != PLACEHOLDER_API_KEY) {
            return fromBuildConfig
        }
        val resId = context.resources.getIdentifier("google_api_key", "string", context.packageName)
        if (resId != 0) {
            val fromRes = runCatching { context.getString(resId).trim() }.getOrNull().orEmpty()
            if (fromRes.isNotEmpty() && fromRes != PLACEHOLDER_API_KEY) {
                return fromRes
            }
        }
        return null
    }

    fun resolveServerClientId(context: Context): String {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId != 0) {
            val fromRes = runCatching { context.getString(resId).trim() }.getOrNull().orEmpty()
            if (fromRes.isNotEmpty()) {
                return fromRes
            }
        }
        return WEB_SERVER_CLIENT_ID
    }

    /**
     * Initializes or reuses the named [FirebaseApp] targeting `tranquil-site-6k4jk` and binds
     * [FirebaseFirestore.getInstance] exclusively to the named database
     * `ai-studio-b8a27c2d-a579-46aa-bc75-ce34b88703a9` (never the `(default)` database).
     *
     * Returns `null` cleanly if `google-services.json` is absent AND `FIREBASE_API_KEY` has not
     * been configured in AI Studio Secrets yet so app startup and local unit tests never crash.
     */
    fun initialize(context: Context): CloudFirebaseHandles? {
        cachedHandles?.let { return it }

        val appContext = context.applicationContext
        val existingApps = runCatching { FirebaseApp.getApps(appContext) }.getOrDefault(emptyList())

        // 1. Prefer an already-initialized named app
        val existingNamed = existingApps.firstOrNull { it.name == NAMED_APP_ID }
        // 2. Or a default app from google-services.json that already targets tranquil-site-6k4jk
        val existingMatchingDefault = existingApps.firstOrNull { app ->
            app.options.projectId == PROJECT_ID && app.options.apiKey.isNotBlank()
        }

        val firebaseApp: FirebaseApp = existingNamed
            ?: existingMatchingDefault
            ?: run {
                val apiKey = resolveConfiguredApiKey(appContext)
                if (apiKey.isNullOrBlank()) {
                    Timber.w(
                        "CloudSync: FIREBASE_API_KEY not configured yet and no google-services.json for %s",
                        PROJECT_ID,
                    )
                    return null
                }
                val options = FirebaseOptions.Builder()
                    .setProjectId(PROJECT_ID)
                    .setApplicationId(APPLICATION_ID)
                    .setGcmSenderId(GCM_SENDER_ID)
                    .setStorageBucket(STORAGE_BUCKET)
                    .setApiKey(apiKey)
                    .build()
                runCatching {
                    FirebaseApp.initializeApp(appContext, options, NAMED_APP_ID)
                }.onFailure { err ->
                    Timber.e(err, "CloudSync: Failed to initialize named FirebaseApp %s", NAMED_APP_ID)
                }.getOrNull() ?: return null
            }

        return runCatching {
            val auth = FirebaseAuth.getInstance(firebaseApp)
            val firestore = FirebaseFirestore.getInstance(firebaseApp, FIRESTORE_DATABASE_ID)
            CloudFirebaseHandles(
                firebaseApp = firebaseApp,
                auth = auth,
                firestore = firestore,
            ).also { cachedHandles = it }
        }.onFailure { err ->
            Timber.e(err, "CloudSync: Failed to bind FirebaseAuth / named Firestore %s", FIRESTORE_DATABASE_ID)
        }.getOrNull()
    }

    /**
     * Structured JSON Firestore error logger for diagnostics and rule debugging.
     */
    fun handleFirestoreError(
        exception: Throwable,
        operationType: FirestoreOperationType,
        path: String?,
        auth: FirebaseAuth? = cachedHandles?.auth,
    ): String {
        val causes = generateSequence(exception) { it.cause }
        val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
            ?: causes.firstOrNull { it !is CancellationException }
            ?: exception

        val currentUser = runCatching { auth?.currentUser }.getOrNull()
        val providerInfoList = currentUser?.providerData?.map { provider ->
            JSONObject().apply {
                put("providerId", provider.providerId)
                put("email", provider.email)
            }
        } ?: emptyList()

        val authInfoJson = JSONObject().apply {
            put("userId", currentUser?.uid)
            put("email", currentUser?.email)
            put("emailVerified", currentUser?.isEmailVerified)
            put("tenantId", currentUser?.tenantId)
            put("providerInfo", JSONArray(providerInfoList))
        }

        val errorInfoJson = JSONObject().apply {
            put("error", rootError.message ?: rootError.toString())
            put("operationType", operationType.value)
            put("path", path)
            put("authInfo", authInfoJson)
        }

        val jsonString = errorInfoJson.toString()
        Log.e("FirestoreError", "Firestore Error: $jsonString")
        return jsonString
    }
}

sealed interface CloudAuthResult {
    data class Success(val user: FirebaseUser) : CloudAuthResult
    data object Cancelled : CloudAuthResult
    data class Error(val message: String) : CloudAuthResult
}

/**
 * Jetpack Credential Manager Google Sign-In + FirebaseAuth credential exchange.
 * Uses strictly one credential option per `GetCredentialRequest` for Android 16 (API 36) safety
 * and recursive `Context?.findActivity()` unwrapping so sign-in works from dialogs and sheets.
 */
object CloudAuthManager {

    tailrec fun Context?.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    suspend fun attemptSilentAutoSignIn(
        context: Context,
        auth: FirebaseAuth,
    ): FirebaseUser? {
        auth.currentUser?.let { return it }
        val activity = context.findActivity() ?: return null
        val clientId = CloudFirebaseBootstrap.resolveServerClientId(context)
        val credentialManager = CredentialManager.create(context)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        return try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val firebaseCred = GoogleAuthProvider.getCredential(idToken, null)
                auth.signInWithCredential(firebaseCred).await().user
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun signInInteractiveWithGoogle(
        context: Context,
        auth: FirebaseAuth,
    ): CloudAuthResult {
        val activity = context.findActivity()
            ?: return CloudAuthResult.Error("Unable to launch Google Sign-In without an active screen.")

        val clientId = CloudFirebaseBootstrap.resolveServerClientId(context)
        val credentialManager = CredentialManager.create(context)

        // Primary interactive option (1 option per GetCredentialRequest for API 36 responsiveness)
        val signInButtonOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val primaryRequest = GetCredentialRequest.Builder()
            .addCredentialOption(signInButtonOption)
            .build()

        return try {
            val response = try {
                credentialManager.getCredential(activity, primaryRequest)
            } catch (noCred: NoCredentialException) {
                // Fallback to unfiltered GetGoogleIdOption if device Play Services prefers One Tap sheet
                val fallbackOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(clientId)
                    .build()
                val fallbackRequest = GetCredentialRequest.Builder()
                    .addCredentialOption(fallbackOption)
                    .build()
                credentialManager.getCredential(activity, fallbackRequest)
            }

            val credential = response.credential
            if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                val firebaseCredential = GoogleAuthProvider.getCredential(idToken, null)
                val user = auth.signInWithCredential(firebaseCredential).await().user
                if (user != null) {
                    CloudAuthResult.Success(user)
                } else {
                    CloudAuthResult.Error("Google Sign-In completed, but no Firebase user session was returned.")
                }
            } else {
                CloudAuthResult.Error("Unsupported credential type returned by Google Play Services.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            CloudAuthResult.Cancelled
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            Log.w("Auth", "No Google account available or debug SHA-1 not registered: ${e.message}", e)
            CloudAuthResult.Error(
                "No Google account available for sign-in. Sign into Google Play Services on this device and ensure this debug APK's SHA-1 is registered in Firebase project ${CloudFirebaseBootstrap.PROJECT_ID}.",
            )
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            val raw = e.localizedMessage.orEmpty()
            val friendly = when {
                raw.contains("10", ignoreCase = true) || raw.contains("DEVELOPER_ERROR", ignoreCase = true) ||
                    raw.contains("sha", ignoreCase = true) ->
                    "Google Sign-In configuration mismatch: add this debug build's SHA-1 fingerprint to Android app ${context.packageName} in Firebase project ${CloudFirebaseBootstrap.PROJECT_ID}."
                raw.contains("network", ignoreCase = true) ->
                    "Network error while contacting Google Sign-In. Check your internet connection and retry."
                raw.isNotBlank() -> raw
                else -> "Google Sign-In failed. Check Google Play Services and Firebase configuration."
            }
            CloudAuthResult.Error(friendly)
        }
    }

    suspend fun signOut(
        context: Context,
        auth: FirebaseAuth,
        beforeAuthSignOut: () -> Unit,
    ) {
        withContext(NonCancellable) {
            try {
                // Detach all Firestore listeners BEFORE signing out to avoid PERMISSION_DENIED races
                beforeAuthSignOut()
                val credentialManager = CredentialManager.create(context)
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state on sign-out: ${e.message}")
            } finally {
                auth.signOut()
            }
        }
    }
}
