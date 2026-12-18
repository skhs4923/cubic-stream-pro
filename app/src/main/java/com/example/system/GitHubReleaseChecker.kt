package com.example.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ReleaseCheckState(
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val isChecking: Boolean = false,
    val latestTag: String? = null,
    val releaseName: String? = null,
    val releaseNotes: String? = null,
    val releaseUrl: String = DEFAULT_RELEASES_URL,
    val apkDownloadUrl: String? = null,
    val apkFileName: String? = null,
    val isUpdateAvailable: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Int = 0,
    val statusMessage: String = "Installed v${BuildConfig.VERSION_NAME} • Tap Check for Updates",
) {
    companion object {
        const val DEFAULT_RELEASES_URL = "https://github.com/skhs4923/cubic-stream-pro/releases"
    }
}

/**
 * Checks GitHub Releases for `skhs4923/cubic-stream-pro`, downloads `.apk` release assets
 * inside the app, and launches the Android package installer via [FileProvider].
 */
object GitHubReleaseChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/skhs4923/cubic-stream-pro/releases/latest"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun checkLatestRelease(): ReleaseCheckState = withContext(Dispatchers.IO) {
        val installed = BuildConfig.VERSION_NAME
        try {
            val request = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "MusicStreamPro/$installed (Android)")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ReleaseCheckState(
                        currentVersion = installed,
                        isChecking = false,
                        releaseUrl = ReleaseCheckState.DEFAULT_RELEASES_URL,
                        statusMessage = if (response.code == 404) {
                            "No releases published yet — installed v$installed"
                        } else {
                            "GitHub returned HTTP ${response.code} — v$installed installed"
                        },
                    )
                }

                val raw = response.body?.string().orEmpty()
                val json = JSONObject(raw)
                val tag = json.optString("tag_name").trim().ifBlank { installed }
                val name = json.optString("name").trim().ifBlank { tag }
                val htmlUrl = json.optString("html_url").trim()
                    .takeIf { it.startsWith("https://github.com/") }
                    ?: ReleaseCheckState.DEFAULT_RELEASES_URL
                val notes = json.optString("body").trim().take(360)

                var apkUrl: String? = null
                var apkName: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val candidateName = asset.optString("name").trim()
                        val candidateUrl = asset.optString("browser_download_url").trim()
                        if (
                            candidateName.endsWith(".apk", ignoreCase = true) &&
                            candidateUrl.startsWith("https://")
                        ) {
                            apkUrl = candidateUrl
                            apkName = candidateName
                            break
                        }
                    }
                }

                val newer = isRemoteVersionNewer(installed = installed, remote = tag)
                ReleaseCheckState(
                    currentVersion = installed,
                    isChecking = false,
                    latestTag = tag,
                    releaseName = name,
                    releaseNotes = notes.ifBlank { null },
                    releaseUrl = htmlUrl,
                    apkDownloadUrl = apkUrl,
                    apkFileName = apkName,
                    isUpdateAvailable = newer,
                    statusMessage = when {
                        newer && apkUrl != null -> "Update available: $tag — ready to download in-app"
                        newer -> "Update available: $tag (installed v$installed)"
                        else -> "Up to date — v$installed matches latest release ($tag)"
                    },
                )
            }
        } catch (t: Throwable) {
            Timber.d(t, "GitHub release check failed")
            ReleaseCheckState(
                currentVersion = installed,
                isChecking = false,
                releaseUrl = ReleaseCheckState.DEFAULT_RELEASES_URL,
                statusMessage = "Offline or unreachable — installed v$installed",
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        fileName: String,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean up any older downloaded APKs
        updatesDir.listFiles()?.forEach { old -> runCatching { old.delete() } }

        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "MusicStreamPro-update.apk" }
        val targetFile = File(updatesDir, safeName)

        val request = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "MusicStreamPro/${BuildConfig.VERSION_NAME} (Android)")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Download failed (HTTP ${response.code})")
            }
            val body = response.body ?: error("Empty APK response body")
            val totalBytes = body.contentLength()
            var downloadedBytes = 0L
            var lastReported = -1

            body.byteStream().use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0L) {
                            val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastReported) {
                                lastReported = pct
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            }
        }
        onProgress(100)
        targetFile
    }

    /**
     * Launches Android's system package installer for [apkFile].
     * Returns `false` if the user still needs to grant "Install unknown apps" permission first.
     */
    fun installApk(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
            return false
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }

    internal fun isRemoteVersionNewer(installed: String, remote: String): Boolean {
        val localParts = parseSemVer(installed)
        val remoteParts = parseSemVer(remote)
        val maxLen = maxOf(localParts.size, remoteParts.size)
        for (i in 0 until maxLen) {
            val l = localParts.getOrElse(i) { 0 }
            val r = remoteParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun parseSemVer(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        return cleaned.split(".")
            .mapNotNull { it.trim().toIntOrNull() }
            .ifEmpty { listOf(0) }
    }
}
