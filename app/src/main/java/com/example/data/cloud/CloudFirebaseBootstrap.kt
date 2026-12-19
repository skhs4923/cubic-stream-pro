package com.example.data.cloud

import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.activity.ComponentActivity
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
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * Holds the initialized FirebaseApp, FirebaseAuth, and named Cloud Firestore handles targeting
 * Music Stream Pro's Firebase project (`tranquil-site-6k4jk`) and Enterprise named database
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
    // Registered Android App ID for com.aistudio.cubicmusic.v7k2mp in tranquil-site-6k4jk
    const val APPLICATION_ID = "1:180554954946:android:306b71880d964942cf235b"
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

    private fun readStringResourceOrNull(context: Context, resName: String): String? =
        runCatching {
            val resId = context.resources.getIdentifier(resName, "string", context.packageName)
            if (resId != 0) context.getString(resId) else null
        }.getOrNull()

    private const val RUNTIME_CONFIG_PREFS = "cloud_firebase_config_prefs"
    private const val KEY_RUNTIME_API_KEY = "firebase_web_api_key_override"

    private fun readRuntimeApiKey(context: Context): String? =
        runCatching {
            context.getSharedPreferences(RUNTIME_CONFIG_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_RUNTIME_API_KEY, null)
        }.getOrNull()

    fun saveRuntimeApiKey(context: Context, rawKey: String): String? {
        val cleaned = rawKey.trim()
            .removePrefix("FIREBASE_API_KEY=")
            .trim('"', '\'', ' ')
        val valid = selectValidApiKey(cleaned) ?: return null
        context.applicationContext
            .getSharedPreferences(RUNTIME_CONFIG_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RUNTIME_API_KEY, valid)
            .apply()
        cachedHandles = null
        lastInitFailureReason = null
        return valid
    }

    fun resolveConfiguredApiKey(context: Context): String? {
        val fromSecretsPlugin = BuildConfig.FIREBASE_API_KEY
        val fromProcessEnv = BuildConfig.FIREBASE_API_KEY_ENV
        val fromFirebaseWebApiKeyRes = readStringResourceOrNull(context, "firebase_web_api_key")
        val fromGoogleServicesRes = readStringResourceOrNull(context, "google_api_key")
        val fromRuntimePrefs = readRuntimeApiKey(context)
        return selectValidApiKey(
            fromSecretsPlugin,
            fromProcessEnv,
            fromFirebaseWebApiKeyRes,
            fromGoogleServicesRes,
            fromRuntimePrefs,
        )
    }

    fun resolveServerClientId(context: Context): String {
        val fromRes = readStringResourceOrNull(context, "default_web_client_id")?.trim().orEmpty()
        if (fromRes.isNotEmpty()) {
            return fromRes
        }
        return WEB_SERVER_CLIENT_ID
    }

    /**
     * Initializes or reuses the named [FirebaseApp] targeting `tranquil-site-6k4jk` with the
     * registered Android `applicationId` (`1:180554954946:android:306b71880d964942cf235b`) and
     * binds [FirebaseFirestore.getInstance] exclusively to the named database
     * `ai-studio-b8a27c2d-a579-46aa-bc75-ce34b88703a9` (never the `(default)` database).
     */
    fun initialize(context: Context): CloudFirebaseHandles? {
        cachedHandles?.let { return it }

        val appContext = context.applicationContext
        val existingApps = runCatching { FirebaseApp.getApps(appContext) }.getOrDefault(emptyList())

        // 1. Prefer an already-initialized named app that matches the Android app ID and valid API key
        val existingNamed = existingApps.firstOrNull { app ->
            app.name == NAMED_APP_ID &&
                app.options.applicationId == APPLICATION_ID &&
                selectValidApiKey(app.options.apiKey) != null
        }
        // 2. Or a default app from google-services.json that already targets tranquil-site-6k4jk
        val existingMatchingDefault = existingApps.firstOrNull { app ->
            app.options.projectId == PROJECT_ID &&
                app.options.applicationId == APPLICATION_ID &&
                selectValidApiKey(app.options.apiKey) != null
        }

        val firebaseApp: FirebaseApp = existingNamed
            ?: existingMatchingDefault
            ?: run {
                val apiKey = resolveConfiguredApiKey(appContext)
                if (apiKey.isNullOrBlank()) {
                    val reason =
                        "Firebase API key missing: set FIREBASE_API_KEY in AI Studio Secrets or GitHub Actions Secrets (or add app/google-services.json) for project $PROJECT_ID and rebuild."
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
                // Ensure [DEFAULT] FirebaseApp also exists when google-services.json is absent,
                // so FirebaseAuth's Custom Tab OAuth redirect (GenericIdpActivity) can always resolve it.
                if (existingApps.none { it.name == FirebaseApp.DEFAULT_APP_NAME }) {
                    runCatching { FirebaseApp.initializeApp(appContext, options) }
                        .onFailure { err -> Log.w("CloudSync", "Default FirebaseApp init skipped: ${err.message}") }
                }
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
    data class Cancelled(val diagnosticMessage: String) : CloudAuthResult
    data class Error(val message: String) : CloudAuthResult
}

/**
 * Pure testable outcome of the two-step Credential Manager Google ID token flow.
 */
sealed interface GoogleIdTokenFlowOutcome {
    data class TokenAcquired(val idToken: String, val usedFallback: Boolean) : GoogleIdTokenFlowOutcome
    data class Cancelled(val diagnosticMessage: String, val fallbackAttempted: Boolean = false) :
        GoogleIdTokenFlowOutcome
    data class Failed(val errorMessage: String, val exceptionType: String, val fallbackAttempted: Boolean) :
        GoogleIdTokenFlowOutcome
}

/**
 * Jetpack Credential Manager Google Sign-In + FirebaseAuth credential exchange.
 *
 * Interactive flow:
 * 1. Unwraps the host `ComponentActivity` via recursive `Context?.findActivity()` and passes that
 *    `ComponentActivity` (never `Application` or a `ContextWrapper`) to
 *    `CredentialManager.create(activity).getCredential(activity, request)` on `Dispatchers.Main`.
 * 2. Primary request: `GetGoogleIdOption` with `setFilterByAuthorizedAccounts(false)` and
 *    `setAutoSelectEnabled(false)` (one option per request).
 * 3. Fallback request: if `GetGoogleIdOption` fails or throws a `GetCredentialException`
 *    (including `NoCredentialException`, `GetCredentialCustomException`, or a GMS error/cooldown
 *    wrapped in `GetCredentialCancellationException`), automatically falls back to
 *    `GetSignInWithGoogleOption.Builder(webClientId).build()`.
 * 4. Exchanges the returned `GoogleIdTokenCredential.idToken` with
 *    `FirebaseAuth.getInstance(firebaseApp).signInWithCredential(...).await()` on `Dispatchers.Main`.
 * 5. Never swallows errors or cancellations silently — always returns the exact exception class
 *    and message so any rejection is immediately visible in the UI.
 */
object CloudAuthManager {

    tailrec fun Context?.findActivity(): ComponentActivity? = when (this) {
        is ComponentActivity -> this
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
     * Play Services One-Tap (`GetGoogleIdOption`) frequently surfaces cooldowns (`28436`),
     * `reauth failed`, `Developer error`, or `16: Cannot find a matching credential` inside a
     * `GetCredentialCancellationException`. When any of those indicators appear, falling back to
     * `GetSignInWithGoogleOption` bypasses One-Tap cooldowns and completes sign-in cleanly.
     */
    internal fun shouldFallbackOnCancellation(cancel: GetCredentialCancellationException): Boolean {
        val msg = (cancel.errorMessage?.toString() ?: cancel.message).orEmpty()
        if (msg.isBlank()) return false
        val triggers = listOf(
            "28436",
            "28444",
            "blocked",
            "reauth",
            "developer",
            "error",
            "failed",
            "16:",
            "10:",
            "matching credential",
            "cannot find",
            "cannot",
            "cooldown",
            "rate",
            "timeout",
            "provider",
        )
        return triggers.any { msg.contains(it, ignoreCase = true) }
    }

    internal fun formatCancellationDiagnostic(
        cancel: GetCredentialCancellationException,
        primaryError: Throwable? = null,
    ): String {
        val raw = (cancel.errorMessage?.toString() ?: cancel.message).orEmpty().trim()
        val detail = raw.ifBlank { "Google account prompt dismissed without returning a credential" }
        val primarySuffix = primaryError?.let { err ->
            val pMsg = (err as? GetCredentialException)?.errorMessage?.toString()
                ?: err.localizedMessage
                ?: err.message
                ?: ""
            " [after primary ${err.javaClass.simpleName}: ${pMsg.ifBlank { "failed" }}]"
        }.orEmpty()
        return "${cancel.javaClass.simpleName}: $detail$primarySuffix"
    }

    /**
     * Pure testable two-step Credential Manager token acquisition flow:
     * tries primary (`GetGoogleIdOption`, unfiltered, autoSelect=false) and falls back to
     * `GetSignInWithGoogleOption` when `GetGoogleIdOption` fails or throws.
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
                logWarning("Primary GetGoogleIdOption returned empty ID token; trying GetSignInWithGoogleOption", null)
                runFallbackAttempt(
                    packageName = packageName,
                    primaryErr = IllegalStateException("Primary GetGoogleIdOption returned an empty ID token"),
                    fallbackAttempt = fallbackAttempt,
                    logWarning = logWarning,
                    logError = logError,
                )
            } else {
                GoogleIdTokenFlowOutcome.TokenAcquired(idToken = token, usedFallback = false)
            }
        } catch (cancel: GetCredentialCancellationException) {
            if (shouldFallbackOnCancellation(cancel)) {
                logWarning(
                    "Primary GetGoogleIdOption aborted with recoverable cancellation (${cancel.javaClass.simpleName}: ${cancel.message}); falling back to GetSignInWithGoogleOption",
                    cancel,
                )
                runFallbackAttempt(
                    packageName = packageName,
                    primaryErr = cancel,
                    fallbackAttempt = fallbackAttempt,
                    logWarning = logWarning,
                    logError = logError,
                )
            } else {
                val diag = formatCancellationDiagnostic(cancel)
                logWarning("Primary Google Sign-In cancelled: $diag", cancel)
                GoogleIdTokenFlowOutcome.Cancelled(
                    diagnosticMessage = diag,
                    fallbackAttempted = false,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (primaryErr: GetCredentialException) {
            logWarning(
                "Primary GetGoogleIdOption failed (${primaryErr.javaClass.simpleName}: ${primaryErr.message}); falling back to GetSignInWithGoogleOption",
                primaryErr,
            )
            runFallbackAttempt(
                packageName = packageName,
                primaryErr = primaryErr,
                fallbackAttempt = fallbackAttempt,
                logWarning = logWarning,
                logError = logError,
            )
        } catch (e: Exception) {
            logError("Primary Google Sign-In failed unexpectedly (${e.javaClass.simpleName}): ${e.message}", e)
            runFallbackAttempt(
                packageName = packageName,
                primaryErr = e,
                fallbackAttempt = fallbackAttempt,
                logWarning = logWarning,
                logError = logError,
            )
        }
    }

    private suspend fun runFallbackAttempt(
        packageName: String,
        primaryErr: Throwable,
        fallbackAttempt: suspend () -> String,
        logWarning: (String, Throwable?) -> Unit,
        logError: (String, Throwable?) -> Unit,
    ): GoogleIdTokenFlowOutcome {
        return try {
            val fallbackToken = fallbackAttempt()
            if (fallbackToken.isBlank()) {
                GoogleIdTokenFlowOutcome.Failed(
                    errorMessage = "EmptyIdToken: Google Sign-In fallback returned an empty ID token (primary: ${primaryErr.javaClass.simpleName}: ${primaryErr.message}).",
                    exceptionType = "EmptyIdToken",
                    fallbackAttempted = true,
                )
            } else {
                GoogleIdTokenFlowOutcome.TokenAcquired(idToken = fallbackToken, usedFallback = true)
            }
        } catch (cancel: GetCredentialCancellationException) {
            val diag = formatCancellationDiagnostic(cancel, primaryErr)
            logWarning("Fallback GetSignInWithGoogleOption cancelled: $diag", cancel)
            GoogleIdTokenFlowOutcome.Cancelled(
                diagnosticMessage = diag,
                fallbackAttempted = true,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (fallbackErr: Exception) {
            logError(
                "Fallback GetSignInWithGoogleOption failed (${fallbackErr.javaClass.simpleName}): ${fallbackErr.message}",
                fallbackErr,
            )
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
    }

    internal fun formatSignInErrorMessage(
        throwable: Throwable,
        packageName: String,
        primaryError: Throwable? = null,
    ): String {
        val typeName = throwable.javaClass.simpleName
        val credErrMsg = (throwable as? GetCredentialException)?.errorMessage?.toString()
        val raw = credErrMsg?.takeIf { it.isNotBlank() }
            ?: throwable.localizedMessage?.takeIf { it.isNotBlank() }
            ?: throwable.message?.takeIf { it.isNotBlank() }
            ?: ""
        val primaryCredMsg = (primaryError as? GetCredentialException)?.errorMessage?.toString()
        val primaryRaw = primaryCredMsg?.takeIf { it.isNotBlank() }
            ?: primaryError?.localizedMessage?.takeIf { it.isNotBlank() }
            ?: primaryError?.message?.takeIf { it.isNotBlank() }
            ?: ""
        val primarySuffix = if (primaryError != null) {
            " | Primary: ${primaryError.javaClass.simpleName}: ${primaryRaw.ifBlank { "failed" }}"
        } else {
            ""
        }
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
                    append("$typeName [$code]: ")
                    append(raw.ifBlank { "Authentication rejected" })
                    if (hint.isNotEmpty()) {
                        append(" — ")
                        append(hint)
                    }
                }
            }
            combined.contains("DEVELOPER_ERROR", ignoreCase = true) ||
                combined.contains("28444", ignoreCase = true) ||
                combined.contains("status code: 10", ignoreCase = true) ||
                combined.contains("reauth", ignoreCase = true) ||
                combined.contains("sha", ignoreCase = true) ||
                combined.contains("16:", ignoreCase = true) ->
                "$typeName: ${raw.ifBlank { "DEVELOPER_ERROR" }}$primarySuffix — Verify Android app $packageName SHA-1 fingerprint and Web Client ID in Firebase project ${CloudFirebaseBootstrap.PROJECT_ID}."
            throwable is NoCredentialException ->
                "$typeName: ${raw.ifBlank { "No matching Google credentials found" }}$primarySuffix — Sign into a Google account in device Settings and verify $packageName SHA-1 in Firebase project ${CloudFirebaseBootstrap.PROJECT_ID}."
            combined.contains("network", ignoreCase = true) ->
                "Network error ($typeName): ${raw.ifBlank { "Check connection" }}$primarySuffix"
            raw.isNotBlank() ->
                "$typeName: $raw$primarySuffix"
            else ->
                "$typeName: Google Sign-In failed without details$primarySuffix. Check Google Play Services and Firebase Console configuration."
        }
    }

    private fun extractGoogleIdToken(credential: Credential): String {
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return GoogleIdTokenCredential.createFrom(credential.data).idToken
        }
        throw IllegalStateException(
            "Unsupported credential type returned by Google Play Services: ${credential.javaClass.simpleName} (${credential.type})",
        )
    }

    suspend fun attemptSilentAutoSignIn(
        context: Context,
        firebaseApp: FirebaseApp,
    ): FirebaseUser? {
        val auth = FirebaseAuth.getInstance(firebaseApp)
        auth.currentUser?.let { return it }
        val activity = context.findActivity() ?: return null
        val clientId = CloudFirebaseBootstrap.resolveServerClientId(activity)
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(
                GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(true)
                    .setServerClientId(clientId)
                    .setAutoSelectEnabled(true)
                    .build(),
            )
            .build()
        return try {
            withContext(Dispatchers.Main.immediate) {
                val credentialManager = CredentialManager.create(activity)
                val cred = credentialManager.getCredential(activity, request).credential
                val idToken = extractGoogleIdToken(cred)
                val firebaseCred = GoogleAuthProvider.getCredential(idToken, null)
                auth.signInWithCredential(firebaseCred).await().user
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun signInInteractiveWithGoogle(
        context: Context,
        firebaseApp: FirebaseApp,
    ): CloudAuthResult {
        val activity: ComponentActivity = context.findActivity()
            ?: return CloudAuthResult.Error(
                "IllegalStateException: Unable to launch Google Sign-In — ComponentActivity context not found (received ${context.javaClass.simpleName}).",
            )

        val clientId = CloudFirebaseBootstrap.resolveServerClientId(activity)
        val auth = FirebaseAuth.getInstance(firebaseApp)

        return withContext(Dispatchers.Main.immediate) {
            val credentialManager = CredentialManager.create(activity)
            val tokenOutcome = executeGoogleIdTokenFlow(
                packageName = activity.packageName,
                primaryAttempt = {
                    val primaryRequest = buildPrimaryGoogleIdRequest(clientId)
                    Log.i("Auth", "Requesting Google ID token via GetGoogleIdOption (activity=${activity.javaClass.simpleName})")
                    val response = credentialManager.getCredential(activity, primaryRequest)
                    extractGoogleIdToken(response.credential)
                },
                fallbackAttempt = {
                    val fallbackRequest = buildFallbackSignInButtonRequest(clientId)
                    Log.i("Auth", "Requesting Google ID token via GetSignInWithGoogleOption fallback (activity=${activity.javaClass.simpleName})")
                    val response = credentialManager.getCredential(activity, fallbackRequest)
                    extractGoogleIdToken(response.credential)
                },
            )

            when (tokenOutcome) {
                is GoogleIdTokenFlowOutcome.Cancelled -> {
                    Log.w("Auth", "Google Sign-In cancelled: ${tokenOutcome.diagnosticMessage}")
                    CloudAuthResult.Cancelled(tokenOutcome.diagnosticMessage)
                }
                is GoogleIdTokenFlowOutcome.Failed -> {
                    Log.e("Auth", "Google Sign-In failed: ${tokenOutcome.errorMessage}")
                    CloudAuthResult.Error(tokenOutcome.errorMessage)
                }
                is GoogleIdTokenFlowOutcome.TokenAcquired -> {
                    try {
                        Log.i(
                            "Auth",
                            "Google ID token acquired (usedFallback=${tokenOutcome.usedFallback}); signing into FirebaseAuth (app=${firebaseApp.name}, appId=${firebaseApp.options.applicationId})",
                        )
                        val firebaseCredential = GoogleAuthProvider.getCredential(tokenOutcome.idToken, null)
                        val user = auth.signInWithCredential(firebaseCredential).await().user
                        if (user != null) {
                            Log.i("Auth", "FirebaseAuth sign-in succeeded for uid=${user.uid}")
                            CloudAuthResult.Success(user)
                        } else {
                            CloudAuthResult.Error(
                                "IllegalStateException: Google Sign-In returned an ID token, but FirebaseAuth returned a null user session.",
                            )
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
    }

    internal fun buildGoogleOAuthProvider(auth: FirebaseAuth): OAuthProvider =
        OAuthProvider.newBuilder("google.com", auth)
            .setScopes(listOf("email", "profile"))
            .addCustomParameter("prompt", "select_account")
            .build()

    /**
     * Rock-solid Chrome Custom Tabs Google Sign-In via Firebase Auth's
     * `startActivityForSignInWithProvider(activity, OAuthProvider("google.com"))`, bypassing
     * Google Play Services Credential Manager (`GetCredentialCancellationException`) completely.
     */
    suspend fun signInWithGoogleBrowserProvider(
        context: Context,
        firebaseApp: FirebaseApp,
    ): CloudAuthResult {
        val activity: ComponentActivity = context.findActivity()
            ?: return CloudAuthResult.Error(
                "IllegalStateException: Unable to launch Browser Google Sign-In — ComponentActivity context not found (received ${context.javaClass.simpleName}).",
            )

        val auth = FirebaseAuth.getInstance(firebaseApp)
        return withContext(Dispatchers.Main.immediate) {
            try {
                val pending = auth.pendingAuthResult
                val authResult = if (pending != null) {
                    Log.i("Auth", "Completing pending FirebaseAuth OAuth redirect result")
                    pending.await()
                } else {
                    Log.i(
                        "Auth",
                        "Launching FirebaseAuth OAuthProvider(google.com) via Custom Tabs (app=${firebaseApp.name}, appId=${firebaseApp.options.applicationId})",
                    )
                    auth.startActivityForSignInWithProvider(activity, buildGoogleOAuthProvider(auth)).await()
                }
                val user = authResult.user ?: auth.currentUser
                if (user != null) {
                    Log.i("Auth", "Browser Google Sign-In succeeded for uid=${user.uid}")
                    CloudAuthResult.Success(user)
                } else {
                    CloudAuthResult.Error(
                        "IllegalStateException: Browser Google Sign-In completed, but FirebaseAuth returned a null user session.",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Auth", "FirebaseAuth OAuthProvider(google.com) sign-in failed", e)
                Timber.e(e, "FirebaseAuth OAuthProvider(google.com) sign-in failed")
                CloudAuthResult.Error(
                    formatSignInErrorMessage(
                        throwable = e,
                        packageName = activity.packageName,
                    ),
                )
            }
        }
    }

    /**
     * Captures any completed `startActivityForSignInWithProvider` Custom Tab OAuth redirect if
     * Android recreated `MainActivity` while the browser tab was active.
     */
    suspend fun consumePendingAuthResult(firebaseApp: FirebaseApp): CloudAuthResult? {
        val auth = FirebaseAuth.getInstance(firebaseApp)
        val pending = auth.pendingAuthResult ?: return null
        return withContext(Dispatchers.Main.immediate) {
            try {
                val user = pending.await().user ?: auth.currentUser
                if (user != null) {
                    Log.i("Auth", "Recovered pending Browser Google Sign-In for uid=${user.uid}")
                    CloudAuthResult.Success(user)
                } else {
                    null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Auth", "Pending Browser Google Sign-In failed", e)
                Timber.e(e, "Pending Browser Google Sign-In failed")
                CloudAuthResult.Error(
                    formatSignInErrorMessage(
                        throwable = e,
                        packageName = firebaseApp.applicationContext.packageName,
                    ),
                )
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
                val hostContext = context.findActivity() ?: context
                val credentialManager = CredentialManager.create(hostContext)
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state on sign-out: ${e.message}")
            } finally {
                auth.signOut()
            }
        }
    }
}
