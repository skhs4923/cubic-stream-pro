package com.example.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

sealed class BugReportSendResult {
    data class SentToGitHub(val issueUrl: String, val deduplicated: Boolean) : BugReportSendResult()
    data object NotConfigured : BugReportSendResult()
    data class Failed(val reason: String) : BugReportSendResult()
}

/**
 * Automatic, secret-free crash & error reporter for Music Stream Pro Android.
 *
 * - Maintains a bounded ring buffer (80 lines) of sanitized Timber diagnostic logs
 *   (WARN/ERROR/INFO) across both debug and release builds.
 * - Captures uncaught exceptions to `filesDir/pending_crash_report.json` and uploads
 *   them automatically on the next app launch.
 * - Sends deduplicated non-fatal errors (max 5/session, 1 per fingerprint per 24h)
 *   to the Vercel server proxy (`/api/report-bug`), which holds the GitHub token
 *   exclusively on the server. Zero GitHub tokens are bundled in the APK.
 * - Also provides a 1-tap pre-filled GitHub Issue link fallback that works anytime.
 */
object BugReporter {
    private const val PREFS_NAME = "msp_bug_reporter_prefs"
    private const val KEY_AUTO_ENABLED = "auto_report_enabled"
    private const val KEY_FP_PREFIX = "fp_ts_"
    private const val PENDING_CRASH_FILE = "pending_crash_report.json"
    private const val REPORT_ENDPOINT = "https://music-stream-pro-web.vercel.app/api/report-bug"
    private const val GITHUB_NEW_ISSUE_URL = "https://github.com/skhs4923/music-stream-pro/issues/new"
    private const val MAX_LOG_LINES = 80
    private const val MAX_AUTO_REPORTS_PER_SESSION = 5
    private const val DEDUP_WINDOW_MS = 24L * 60L * 60L * 1000L
    private const val MAX_MANUAL_BODY_CHARS = 3500

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val logLock = Any()
    private val logBuffer = ArrayDeque<String>(MAX_LOG_LINES)
    private val sessionReportsSent = AtomicInteger(0)
    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var installed = false

    private val SECRET_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""AIza[0-9A-Za-z\-_]{20,}""") to "[REDACTED_API_KEY]",
        Regex("""(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{15,}""") to "[REDACTED_TOKEN]",
        Regex("""github_pat_[A-Za-z0-9_]{15,}""") to "[REDACTED_TOKEN]",
        Regex("""Bearer\s+[A-Za-z0-9\-_.~+/=]+""", RegexOption.IGNORE_CASE) to "Bearer [REDACTED]",
        Regex("""[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}""") to "[REDACTED_EMAIL]",
        Regex("""(https?://[^\s]*googlevideo\.com/videoplayback)\?[^\s"']+""", RegexOption.IGNORE_CASE) to "$1?[REDACTED_QUERY]",
        Regex("""(FIREBASE_API_KEY|GITHUB_ISSUE_TOKEN|GEMINI_API_KEY)\s*[:=]\s*[^\s,"']+""", RegexOption.IGNORE_CASE) to "$1=[REDACTED]",
    )

    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }
    }

    private class RingBufferTree : Timber.Tree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            if (priority < Log.INFO) return
            val lvl = when (priority) {
                Log.INFO -> "I"
                Log.WARN -> "W"
                Log.ERROR -> "E"
                Log.ASSERT -> "F"
                else -> "D"
            }
            val ts = timeFormat.get()?.format(Date()).orEmpty()
            val shortTag = (tag ?: "App").take(28)
            val errSuffix = if (t != null) " | ${t.javaClass.simpleName}: ${t.message.orEmpty()}" else ""
            val sanitized = sanitize("$ts $lvl/$shortTag: $message$errSuffix").take(320)
            synchronized(logLock) {
                if (logBuffer.size >= MAX_LOG_LINES) {
                    logBuffer.removeFirst()
                }
                logBuffer.addLast(sanitized)
            }
        }
    }

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        appContext = app

        // Capture sanitized WARN/ERROR/INFO logs in both debug & release builds
        Timber.plant(RingBufferTree())

        // Install uncaught crash recorder that chains cleanly to the default handler
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { persistPendingCrash(app, thread, throwable) }
            prevHandler?.uncaughtException(thread, throwable)
        }

        // Upload any crash captured during the previous session
        scope.launch {
            flushPendingCrash(app)
        }
    }

    fun isAutoReportEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_ENABLED, true)

    fun setAutoReportEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_ENABLED, enabled)
            .apply()
    }

    fun getRecentLogsSnapshot(): String = synchronized(logLock) {
        logBuffer.joinToString("\n")
    }

    fun sanitize(raw: String): String {
        var clean = raw
        for ((rx, replacement) in SECRET_PATTERNS) {
            clean = rx.replace(clean, replacement)
        }
        return clean
    }

    private fun fingerprintOf(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(12)
    }

    private fun deviceSummary(): String =
        "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}"

    private fun appVersionSummary(): String =
        "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    private fun persistPendingCrash(context: Context, thread: Thread, throwable: Throwable) {
        val trace = sanitize(Log.getStackTraceString(throwable)).take(3000)
        val seed = "crash:${throwable.javaClass.simpleName}:${throwable.stackTrace.firstOrNull()}"
        val payload = JSONObject().apply {
            put("platform", "android")
            put("category", "crash")
            put("appVersion", appVersionSummary())
            put("deviceInfo", deviceSummary())
            put("fingerprint", fingerprintOf(seed))
            put("title", "Uncaught ${throwable.javaClass.simpleName} on ${thread.name}")
            put("summary", trace)
            put("recentLogs", getRecentLogsSnapshot())
        }
        File(context.filesDir, PENDING_CRASH_FILE).writeText(payload.toString())
    }

    private suspend fun flushPendingCrash(context: Context) {
        val file = File(context.filesDir, PENDING_CRASH_FILE)
        if (!file.exists()) return
        if (!isAutoReportEnabled(context)) return
        val jsonText = runCatching { file.readText() }.getOrNull() ?: return
        val payload = runCatching { JSONObject(jsonText) }.getOrNull() ?: run {
            file.delete()
            return
        }
        when (postPayload(payload)) {
            is BugReportSendResult.SentToGitHub -> file.delete()
            else -> Unit // Leave on disk briefly if offline/unconfigured? Keep until sent or manually cleared.
        }
    }

    /**
     * Automatically sends a deduplicated non-fatal error (e.g., WebView code 5, download failure)
     * in the background if Auto-Report is enabled.
     */
    fun reportNonFatal(
        category: String,
        title: String,
        details: String,
        fingerprintSeed: String,
    ) {
        val ctx = appContext ?: return
        if (!isAutoReportEnabled(ctx)) return
        if (sessionReportsSent.get() >= MAX_AUTO_REPORTS_PER_SESSION) return

        val fp = fingerprintOf("$category:$fingerprintSeed")
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastSent = prefs.getLong("$KEY_FP_PREFIX$fp", 0L)
        val now = System.currentTimeMillis()
        if (now - lastSent < DEDUP_WINDOW_MS) return

        prefs.edit().putLong("$KEY_FP_PREFIX$fp", now).apply()
        sessionReportsSent.incrementAndGet()

        val payload = JSONObject().apply {
            put("platform", "android")
            put("category", category)
            put("appVersion", appVersionSummary())
            put("deviceInfo", deviceSummary())
            put("fingerprint", fp)
            put("title", sanitize(title).take(96))
            put("summary", sanitize(details).take(2200))
            put("recentLogs", getRecentLogsSnapshot())
        }

        scope.launch {
            val result = postPayload(payload)
            if (result !is BugReportSendResult.SentToGitHub) {
                // Allow retry later if network/server wasn't ready
                prefs.edit().remove("$KEY_FP_PREFIX$fp").apply()
            }
        }
    }

    /**
     * User-triggered diagnostic upload via the Settings "Send Diagnostics" button.
     */
    suspend fun sendManualDiagnostics(context: Context): BugReportSendResult {
        val logs = getRecentLogsSnapshot().ifBlank { "(no recent WARN/ERROR/INFO logs captured yet)" }
        val payload = JSONObject().apply {
            put("platform", "android")
            put("category", "manual-diagnostics")
            put("appVersion", appVersionSummary())
            put("deviceInfo", deviceSummary())
            put("fingerprint", fingerprintOf("manual:${appVersionSummary()}:${System.currentTimeMillis() / 3600000}"))
            put("title", "Diagnostics report (${appVersionSummary()})")
            put("summary", "User-submitted diagnostics snapshot from Settings.")
            put("recentLogs", logs)
        }
        return postPayload(payload)
    }

    private fun postPayload(payload: JSONObject): BugReportSendResult = runCatching {
        val req = Request.Builder()
            .url(REPORT_ENDPOINT)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 503) {
                return@use BugReportSendResult.NotConfigured
            }
            if (!resp.isSuccessful) {
                return@use BugReportSendResult.Failed("HTTP ${resp.code}")
            }
            val json = runCatching { JSONObject(raw) }.getOrNull()
            val url = json?.optString("issueUrl").orEmpty()
            val dedup = json?.optBoolean("deduplicated", false) ?: false
            if (url.isNotBlank()) {
                BugReportSendResult.SentToGitHub(url, dedup)
            } else {
                BugReportSendResult.Failed("Missing issueUrl in response")
            }
        }
    }.getOrElse { err ->
        BugReportSendResult.Failed(err.localizedMessage ?: "Network error")
    }

    /**
     * Fallback 1-tap GitHub Issue URL pre-filled with sanitized diagnostics (works with zero server setup).
     */
    fun openManualGitHubIssue(context: Context) {
        val title = URLEncoder.encode("[android] Bug report (${appVersionSummary()})", "UTF-8")
        val logs = getRecentLogsSnapshot().takeLast(MAX_MANUAL_BODY_CHARS - 300)
        val bodyText = buildString {
            appendLine("- **Version:** `${appVersionSummary()}`")
            appendLine("- **Device:** `${deviceSummary()}`")
            appendLine()
            appendLine("### What happened?")
            appendLine("*(describe briefly)*")
            appendLine()
            appendLine("### Recent Sanitized Logs")
            appendLine("```text")
            appendLine(logs.ifBlank { "(no recent logs captured yet)" })
            appendLine("```")
        }
        val body = URLEncoder.encode(bodyText.take(MAX_MANUAL_BODY_CHARS), "UTF-8")
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("$GITHUB_NEW_ISSUE_URL?title=$title&body=$body")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}
