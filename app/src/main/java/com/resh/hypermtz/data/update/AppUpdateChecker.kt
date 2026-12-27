package com.resh.hypermtz.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val latestVersion: String,
    val downloadUrl: String,
    val releaseUrl: String,
    val hasUpdate: Boolean,
)

object AppUpdateChecker {
    private const val RELEASES_API = "https://api.github.com/repos/Kinboxi/hyper-mtz/releases/latest"

    suspend fun checkLatestRelease(currentVersion: String): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "HyperMTZ/$currentVersion")
            }
            try {
                val code = conn.responseCode
                if (code == 404) {
                    return@runCatching UpdateInfo(
                        latestVersion = currentVersion,
                        downloadUrl = "https://github.com/Kinboxi/hyper-mtz/releases",
                        releaseUrl = "https://github.com/Kinboxi/hyper-mtz/releases",
                        hasUpdate = false,
                    )
                }
                if (code !in 200..299) {
                    error("GitHub API HTTP $code")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                parseReleaseJson(body, currentVersion)
            } finally {
                conn.disconnect()
            }
        }
    }

    internal fun parseReleaseJson(jsonText: String, currentVersion: String): UpdateInfo {
        val json = JSONObject(jsonText)
        val tagName = json.optString("tag_name", "").trim()
        val latest = tagName.removePrefix("v").removePrefix("V").ifBlank { currentVersion }
        val releaseUrl = json.optString("html_url", "https://github.com/Kinboxi/hyper-mtz/releases")

        var apkUrl: String? = null
        val assets = json.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "").lowercase()
                val url = asset.optString("browser_download_url", "")
                if (name.endsWith(".apk") && url.isNotBlank()) {
                    if (!name.contains("unsigned")) {
                        apkUrl = url
                        break
                    } else if (apkUrl == null) {
                        apkUrl = url
                    }
                }
            }
        }

        return UpdateInfo(
            latestVersion = latest,
            downloadUrl = apkUrl ?: releaseUrl,
            releaseUrl = releaseUrl,
            hasUpdate = isNewerVersion(latest, currentVersion),
        )
    }

    internal fun isNewerVersion(latest: String, current: String): Boolean {
        val latestParts = parseVersionParts(latest)
        val currentParts = parseVersionParts(current)
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }

    private fun parseVersionParts(version: String): List<Int> {
        return version
            .trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }
    }
}
