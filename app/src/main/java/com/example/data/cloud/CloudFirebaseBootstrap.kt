package com.example.data.cloud

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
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

    internal const val PLACEHOLDER_API_KEY = "MY_FIREBASE_API_KEY"

    @Volatile
    private var cachedHandles: CloudFirebaseHandles? = null

    @Volatile
    var lastInitFailureReason: String? = null
        private set

    /**
     * Picks the first non-blank, non-placeholder Firebase API key from candidate sources.
     * Prevents initializing `FirebaseOptions.Builder()` with an empty or placeholder key.
     */
    fun selectValidApiKey(vararg candidates: String?): String? {
        for (raw in candidates) {
            val cleaned = raw?.trim().orEmpty()
            if (
                cleaned.isNotEmpty() &&
                cleaned != PLACEHOLDER_API_KEY &&
                !cleaned.equals("null", ignoreCase = true) &&
                !cleaned.startsWith("MY_", ignoreCase = true)
            ) {
                return cleaned
            }
        }
        return null
    }

    fun resolveConfiguredApiKey(context: Context): String? {
        val fromSecretsPlugin = BuildConfig.FIREBASE_API_KEY
        val fromProcessEnv = BuildConfig.FIREBASE_API_KEY_ENV
        val fromGoogleServicesRes = runCatching {
            val resId = context.resources.getIdentifier("google_api_key", "string", context.packageName)
            if (resId != 0) context.getString(resId) else null
        }.getOrNull()
        return selectValidApiKey(fromSecretsPlugin, fromProcessEnv, fromGoogleServicesRes)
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
     * Never passes an empty/placeholder API key into `FirebaseOptions.Builder()`. Returns `null`
     * cleanly with [lastInitFailureReason] populated when `FIREBASE_API_KEY` is missing.
     */
    fun initialize(context: Context): CloudFirebaseHandles? {
        cachedHandles?.let { return it }

        val appContext = context.applicationContext
        val existingApps = runCatching { FirebaseApp.getApps(appContext) }.getOrDefault(emptyList())

        // 1. Prefer an already-initialized named app that has a valid non-empty API key
        val existingNamed = existingApps.firstOrNull { app ->
            app.name == NAMED_APP_ID && selectValidApiKey(app.options.apiKey) != null
        }
        // 2. Or a default app from google-services.json that already targets tranquil-site-6k4jk
        val existingMatchingDefault = existingApps.firstOrNull { app ->
            app.options.projectId == PROJECT_ID && selectValidApiKey(app.options.apiKey) != null
        }

        val firebaseApp: FirebaseApp = existingNamed
            ?: existingMatchingDefault
            ?: run {
                val apiKey = resolveConfiguredApiKey(appContext)
                if (apiKey.isNullOrBlank()) {
                    val reason =
                        "Firebase API key missing: set FIREBASE_API_KEY in AI Studio Secrets (or add app/google-services.json) for project $PROJECT_ID and rebuild."
                    lastInitFailureReason = reason
                    Log.w("CloudSync", reason)
                    Timber.w("CloudSync: %s", reason)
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
                    lastInitFailureReason =
                        "FirebaseApp initialization failed (${err.javaClass.simpleName}): ${err.localizedMessage ?: err.message}"
                    Log.e("CloudSync", lastInitFailureReason, err)
                    Timber.e(err, "CloudSync: Failed to initialize named FirebaseApp %s", NAMED_APP_ID)
                }.getOrNull() ?: return null
            }

        return runCatching {
            val auth = FirebaseAuth.getInstance(firebaseApp)
            val firestore = FirebaseFirestore.getInstance(firebaseApp, FIRESTORE_DATABASE_ID)
            lastInitFailureReason = null
            CloudFirebaseHandles(
                firebaseApp = firebaseApp,
                auth = auth,
                firestore = firestore,
            ).also { cachedHandles = it }
        }.onFailure { err ->
            lastInitFailureReason =
                "Failed to bind FirebaseAuth / Firestore (${err.javaClass.simpleName}): ${err.localizedMessage ?: err.message}"
            Log.e("CloudSync", lastInitFailureReason, err)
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
 * Pure testable outcome of the two-step Credential Manager Google ID token flow.
 */
sealed interface GoogleIdTokenFlowOutcome {
    data class TokenAcquired(val idToken: String, val usedFallback: Boolean) : GoogleIdTokenFlowOutcome
    data class Cancelled(val diagnosticMessage: String?) : GoogleIdTokenFlowOutcome
    data class Failed(val errorMessage: String, val exceptionType: String, val fallbackAttempted: Boolean) :
        GoogleIdTokenFlowOutcome
}

/**
 * Jetpack Credential Manager Google Sign-In + FirebaseAuth credential exchange.
 *
 * Interactive flow:
 * 1. Unwraps the host `Activity` via recursive `Context?.findActivity()` and passes that `Activity`
 *    context (never `Application` context) to `CredentialManager.create(activity)` and
 *    `credentialManager.getCredential(activity, request)`.
 * 2. Primary request: `GetGoogleIdOption` with `setFilterByAuthorizedAccounts(false)` and
 *    `setAutoSelectEnabled(false)` (one option per request).
 * 3. Fallback request: on any non-cancellation `GetCredentialException` (including
 *    `NoCredentialException`), falls back to `GetSignInWithGoogleOption.Builder(webClientId).build()`.
 * 4. Always logs and returns a clear user-facing diagnostic error containing the exact exception
 *    type / error code / message on failure rather than failing silently.
 */
object CloudAuthManager {

    tailrec fun Context?.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    internal fun buildPrimaryGoogleIdRequest(serverClientId: String): GetCredentialRequest {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .setServerClientId(serverClientId)
            .build()
        return GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
    }

    internal fun buildFallbackSignInButtonRequest(serverClientId: String): GetCredentialRequest {
        val option = GetSignInWithGoogleOption.Builder(serverClientId = serverClientId).build()
        return GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
    }

    /**
     * Pure testable two-step Credential Manager token acquisition flow:
     * tries primary (`GetGoogleIdOption`, unfiltered, autoSelect=false) and falls back to
     * `GetSignInWithGoogleOption` when a `GetCredentialException` occurs.
     */
    internal suspend fun executeGoogleIdTokenFlow(
        packageName: String,
        primaryAttempt: suspend () -> String,
        fallbackAttempt: suspend () -> String,
        logWarning: (String, Throwable?) -> Unit = { msg, err -> Log.w("Auth", msg, err) },
        logError: (String, Throwable?) -> Unit = { msg, err -> Log.e("Auth", msg, err) },
    ): GoogleIdTokenFlowOutcome {
        return try {
            val token = primaryAttempt()
            if (token.isBlank()) {
                GoogleIdTokenFlowOutcome.Failed(
                    errorMessage = "Google Sign-In returned an empty ID token.",
                    exceptionType = "EmptyIdToken",
                    fallbackAttempted = false,
                )
            } else {
                GoogleIdTokenFlowOutcome.TokenAcquired(idToken = token, usedFallback = false)
            }
        } catch (cancel: GetCredentialCancellationException) {
            logWarning("Primary Google Sign-In cancelled or dismissed: ${cancel.message}", cancel)
            GoogleIdTokenFlowOutcome.Cancelled(cancel.message)
        } catch (e: CancellationException) {
            throw e
        } catch (primaryErr: GetCredentialException) {
            logWarning(
                "Primary GetGoogleIdOption failed (${primaryErr.javaClass.simpleName}: ${primaryErr.message}); falling back to GetSignInWithGoogleOption",
                primaryErr,
            )
            try {
                val fallbackToken = fallbackAttempt()
                if (fallbackToken.isBlank()) {
                    GoogleIdTokenFlowOutcome.Failed(
                        errorMessage = "Google Sign-In fallback returned an empty ID token.",
                        exceptionType = "EmptyIdToken",
                        fallbackAttempted = true,
                    )
                } else {
                    GoogleIdTokenFlowOutcome.TokenAcquired(idToken = fallbackToken, usedFallback = true)
                }
            } catch (cancel: GetCredentialCancellationException) {
                logWarning("Fallback Google Sign-In cancelled or dismissed: ${cancel.message}", cancel)
                GoogleIdTokenFlowOutcome.Cancelled(cancel.message)
            } catch (e: CancellationException) {
                throw e
            } catch (fallbackErr: Exception) {
                logError("Fallback GetSignInWithGoogleOption failed: ${fallbackErr.message}", fallbackErr)
                GoogleIdTokenFlowOutcome.Failed(
                    errorMessage = formatSignInErrorMessage(
                        throwable = fallbackErr,
                        packageName = packageName,
                        primaryError = primaryErr,
                    ),
                    exceptionType = fallbackErr.javaClass.simpleName,
                    fallbackAttempted = true,
                )
            }
        } catch (e: Exception) {
            logError("Google Sign-In failed unexpectedly: ${e.message}", e)
            GoogleIdTokenFlowOutcome.Failed(
                errorMessage = formatSignInErrorMessage(
                    throwable = e,
                    packageName = packageName,
                    primaryError = null,
                ),
                exceptionType = e.javaClass.simpleName,
                fallbackAttempted = false,
            )
        }
    }

    internal fun formatSignInErrorMessage(
        throwable: Throwable,
        packageName: String,
        primaryError: Throwable? = null,
    ): String {
        val typeName = throwable.javaClass.simpleName
        val raw = throwable.localizedMessage ?: throwable.message ?: ""
        val primaryRaw = primaryError?.localizedMessage ?: primaryError?.message ?: ""
        val combined = "$raw $primaryRaw"

        return when {
            throwable is FirebaseAuthException -> {
                val code = throwable.errorCode
                val hint = when (code) {
                    "ERROR_INVALID_API_KEY" ->
                        "Check FIREBASE_API_KEY in AI Studio Secrets for project ${CloudFirebaseBootstrap.PROJECT_ID}."
                    "ERROR_OPERATION_NOT_ALLOWED" ->
                        "Enable the Google Sign-In provider in Firebase Auth Console for ${CloudFirebaseBootstrap.PROJECT_ID}."
                    else -> ""
                }
                buildString {
                    append("Firebase Auth error [$code]: ")
                    append(raw.ifBlank { typeName })
                    if (hint.isNotEmpty()) {
                        append(" — ")
                        append(hint)
                    }
                }
            }
            combined.contains("DEVELOPER_ERROR", ignoreCase = true) ||
                combined.contains("28444", ignoreCase = true) ||
                combined.contains("status code: 10", ignoreCase = true) ||
                combined.contains("sha", ignoreCase = true) ||
                combined.contains("16:", ignoreCase = true) ->
                "Google Sign-In config error ($typeName: ${raw.ifBlank { "DEVELOPER_ERROR" }}). Ensure Android app $packageName has its debug SHA-1 registered in Firebase project ${CloudFirebaseBootstrap.PROJECT_ID}."
            throwable is NoCredentialException ->
                "No Google account available ($typeName: ${raw.ifBlank { "No credentials found" }}). Sign into a Google account in device Settings and ensure $packageName's SHA-1 is registered in Firebase project ${CloudFirebaseBootstrap.PROJECT_ID}."
            combined.contains("network", ignoreCase = true) ->
                "Network error during Google Sign-In ($typeName: ${raw.ifBlank { "Check connection" }})."
            raw.isNotBlank() ->
                "Google Sign-In failed ($typeName): $raw"
            else ->
                "Google Sign-In failed ($typeName). Check Google Play Services and Firebase Console configuration."
        }
    }

    private fun extractGoogleIdToken(credential: Credential): String {
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return GoogleIdTokenCredential.createFrom(credential.data).idToken
        }
        throw IllegalStateException("Unsupported credential type returned by Google Play Services: ${credential.type}")
    }

    suspend fun attemptSilentAutoSignIn(
        context: Context,
        auth: FirebaseAuth,
    ): FirebaseUser? {
        auth.currentUser?.let { return it }
        val activity = context.findActivity() ?: return null
        val clientId = CloudFirebaseBootstrap.resolveServerClientId(activity)
        val credentialManager = CredentialManager.create(activity)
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
            val idToken = extractGoogleIdToken(cred)
            val firebaseCred = GoogleAuthProvider.getCredential(idToken, null)
            auth.signInWithCredential(firebaseCred).await().user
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
            ?: return CloudAuthResult.Error(
                "Unable to launch Google Sign-In: Activity context not found (received ${context.javaClass.simpleName}).",
            )

        val clientId = CloudFirebaseBootstrap.resolveServerClientId(activity)
        val credentialManager = CredentialManager.create(activity)

        val tokenOutcome = executeGoogleIdTokenFlow(
            packageName = activity.packageName,
            primaryAttempt = {
                val primaryRequest = buildPrimaryGoogleIdRequest(clientId)
                val response = credentialManager.getCredential(activity, primaryRequest)
                extractGoogleIdToken(response.credential)
            },
            fallbackAttempt = {
                val fallbackRequest = buildFallbackSignInButtonRequest(clientId)
                val response = credentialManager.getCredential(activity, fallbackRequest)
                extractGoogleIdToken(response.credential)
            },
        )

        return when (tokenOutcome) {
            is GoogleIdTokenFlowOutcome.Cancelled -> CloudAuthResult.Cancelled
            is GoogleIdTokenFlowOutcome.Failed -> CloudAuthResult.Error(tokenOutcome.errorMessage)
            is GoogleIdTokenFlowOutcome.TokenAcquired -> {
                try {
                    val firebaseCredential = GoogleAuthProvider.getCredential(tokenOutcome.idToken, null)
                    val user = auth.signInWithCredential(firebaseCredential).await().user
                    if (user != null) {
                        CloudAuthResult.Success(user)
                    } else {
                        CloudAuthResult.Error("Google Sign-In succeeded, but FirebaseAuth returned a null user session.")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("Auth", "FirebaseAuth.signInWithCredential failed", e)
                    Timber.e(e, "FirebaseAuth.signInWithCredential failed")
                    CloudAuthResult.Error(
                        formatSignInErrorMessage(
                            throwable = e,
                            packageName = activity.packageName,
                        ),
                    )
                }
            }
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
                val credentialManager = CredentialManager.create(context.findActivity() ?: context)
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state on sign-out: ${e.message}")
            } finally {
                auth.signOut()
            }
        }
    }
}
