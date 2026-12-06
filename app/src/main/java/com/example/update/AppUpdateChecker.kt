package com.example.update

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val releasePageUrl: String,
    val forceUpdate: Boolean
) {
    /**
     * Enforces the blocking Force Update gate on GitHub-built release APKs,
     * while keeping local dev/preview builds dismissible.
     */
    val isBlockingMandatory: Boolean
        get() = forceUpdate && BuildConfig.IS_GITHUB_BUILD
}

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(
        val currentVersionName: String,
        val currentVersionCode: Int
    ) : UpdateCheckState

    data class UpdateAvailable(
        val info: AppUpdateInfo,
        val dismissed: Boolean = false
    ) : UpdateCheckState

    data class Error(val message: String) : UpdateCheckState
}

object AppUpdateChecker {

    private val VERSION_CODE_REGEX = Regex("""VERSION_CODE\s*:\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val FORCE_UPDATE_REGEX = Regex("""FORCE_UPDATE\s*:\s*(true|false)""", RegexOption.IGNORE_CASE)
    private val BUILD_TAG_REGEX = Regex("""build-(\d+)""", RegexOption.IGNORE_CASE)
    private val TRAILING_NUMBER_REGEX = Regex("""(\d+)$""")

    suspend fun checkLatestRelease(): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(BuildConfig.GITHUB_RELEASES_API)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "LinkSwitch-Android/${BuildConfig.VERSION_NAME}")
            }

            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext Result.success(null)
            }
            if (code !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException("Update check failed (HTTP $code)")
                )
            }

            val bodyText = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(bodyText)

            val tagName = json.optString("tag_name", "").trim()
            val releaseName = json.optString("name", tagName).trim().ifBlank { tagName }
            val releaseBody = json.optString("body", "")
            val htmlUrl = sanitizeGitHubUrl(
                json.optString("html_url", BuildConfig.GITHUB_RELEASES_PAGE)
            ) ?: BuildConfig.GITHUB_RELEASES_PAGE

            val apkDownloadUrl = extractApkAssetUrl(json) ?: htmlUrl
            val latestCode = parseVersionCode(releaseBody, tagName)

            if (latestCode <= BuildConfig.VERSION_CODE) {
                return@withContext Result.success(null)
            }

            val forceFlag = parseForceUpdate(releaseBody)
            val cleanNotes = releaseBody
                .lines()
                .filterNot { line ->
                    val trimmed = line.trim()
                    trimmed.startsWith("VERSION_CODE:", ignoreCase = true) ||
                        trimmed.startsWith("FORCE_UPDATE:", ignoreCase = true)
                }
                .joinToString("\n")
                .trim()
                .ifBlank { "A new version of LinkSwitch is ready to download from GitHub Releases." }

            val displayVersion = if (tagName.startsWith("build-", ignoreCase = true)) {
                "v1.0.$latestCode"
            } else {
                tagName.ifBlank { "v1.0.$latestCode" }
            }

            Result.success(
                AppUpdateInfo(
                    latestVersionCode = latestCode,
                    latestVersionName = displayVersion,
                    releaseTitle = releaseName.ifBlank { "LinkSwitch $displayVersion" },
                    releaseNotes = cleanNotes,
                    downloadUrl = apkDownloadUrl,
                    releasePageUrl = htmlUrl,
                    forceUpdate = forceFlag
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    private fun extractApkAssetUrl(releaseJson: JSONObject): String? {
        val assets = releaseJson.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            val downloadUrl = asset.optString("browser_download_url", "")
            if (name.endsWith(".apk", ignoreCase = true)) {
                val safe = sanitizeGitHubUrl(downloadUrl)
                if (safe != null) return safe
            }
        }
        return null
    }

    private fun sanitizeGitHubUrl(raw: String): String? {
        val trimmed = raw.trim()
        return if (
            trimmed.startsWith("https://github.com/") ||
            trimmed.startsWith("https://objects.githubusercontent.com/")
        ) {
            trimmed
        } else {
            null
        }
    }

    private fun parseVersionCode(body: String, tagName: String): Int {
        VERSION_CODE_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        BUILD_TAG_REGEX.find(tagName)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        TRAILING_NUMBER_REGEX.find(tagName)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return 0
    }

    private fun parseForceUpdate(body: String): Boolean {
        val match = FORCE_UPDATE_REGEX.find(body)?.groupValues?.getOrNull(1)
        if (match != null) {
            return match.equals("true", ignoreCase = true)
        }
        return body.contains("[FORCE_UPDATE]", ignoreCase = true)
    }
}
