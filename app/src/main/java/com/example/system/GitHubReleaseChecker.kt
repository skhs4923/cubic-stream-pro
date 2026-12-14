package com.example.system

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit

data class ReleaseCheckState(
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val isChecking: Boolean = false,
    val latestTag: String? = null,
    val releaseName: String? = null,
    val releaseNotes: String? = null,
    val releaseUrl: String = DEFAULT_RELEASES_URL,
    val isUpdateAvailable: Boolean = false,
    val statusMessage: String = "Installed v${BuildConfig.VERSION_NAME} • Tap Check for Updates",
) {
    companion object {
        const val DEFAULT_RELEASES_URL = "https://github.com/CubicMusic/Cubic-Music/releases"
    }
}

/**
 * Play-Policy-compliant GitHub Releases version checker.
 *
 * Strictly reads public release metadata via HTTPS JSON API and opens the official GitHub
 * release webpage via the user's browser — never downloads APKs, never requests
 * `REQUEST_INSTALL_PACKAGES`, and performs zero Dynamic Code Loading.
 */
object GitHubReleaseChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/CubicMusic/Cubic-Music/releases/latest"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    suspend fun checkLatestRelease(): ReleaseCheckState = withContext(Dispatchers.IO) {
        val installed = BuildConfig.VERSION_NAME
        try {
            val request = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "CubicMusic/$installed (Android)")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ReleaseCheckState(
                        currentVersion = installed,
                        isChecking = false,
                        releaseUrl = ReleaseCheckState.DEFAULT_RELEASES_URL,
                        statusMessage = if (response.code == 404) {
                            "Releases endpoint unavailable (HTTP 404) — installed v$installed"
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

                val newer = isRemoteVersionNewer(installed = installed, remote = tag)
                ReleaseCheckState(
                    currentVersion = installed,
                    isChecking = false,
                    latestTag = tag,
                    releaseName = name,
                    releaseNotes = notes.ifBlank { null },
                    releaseUrl = htmlUrl,
                    isUpdateAvailable = newer,
                    statusMessage = if (newer) {
                        "Update available: $tag (installed v$installed)"
                    } else {
                        "Up to date — v$installed matches latest release ($tag)"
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
        return cleaned.split('.').mapNotNull { it.toIntOrNull() }
    }
}
