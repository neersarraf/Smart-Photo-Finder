package com.example.data.update

import com.example.BuildConfig
import com.example.domain.model.GitHubReleaseInfo
import com.example.domain.model.UpdateCheckState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

@Serializable
private data class GitHubReleaseAssetDto(
    @SerialName("name") val name: String = "",
    @SerialName("size") val size: Long = 0L,
    @SerialName("browser_download_url") val browserDownloadUrl: String = ""
)

@Serializable
private data class GitHubLatestReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("body") val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("published_at") val publishedAt: String = "",
    @SerialName("draft") val draft: Boolean = false,
    @SerialName("prerelease") val prerelease: Boolean = false,
    @SerialName("assets") val assets: List<GitHubReleaseAssetDto> = emptyList()
)

/**
 * Privacy-safe, Play-policy-compliant GitHub Releases update checker.
 *
 * - Strictly validates `owner/repo` input against an allowlist regex before making any call.
 * - Connects exclusively to `https://api.github.com/repos/{owner}/{repo}/releases/latest`.
 * - Verifies all release & APK links stay on `https://github.com/` so the user opens the official
 *   GitHub download link in Android's browser (no REQUEST_INSTALL_PACKAGES or dynamic APK execution).
 */
class GitHubUpdateChecker {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun checkLatestRelease(
        rawRepoSlug: String,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): UpdateCheckState = withContext(Dispatchers.IO) {
        val normalizedSlug = normalizeRepoSlug(rawRepoSlug)
            ?: return@withContext UpdateCheckState.Error(
                "Enter a valid public GitHub repo (example: username/smartphoto-finder)"
            )

        val endpoint = "https://api.github.com/repos/$normalizedSlug/releases/latest"
        val parsedEndpoint = runCatching { URI(endpoint) }.getOrNull()
        if (parsedEndpoint == null ||
            !parsedEndpoint.scheme.equals("https", ignoreCase = true) ||
            !parsedEndpoint.host.equals("api.github.com", ignoreCase = true)
        ) {
            return@withContext UpdateCheckState.Error("Invalid GitHub API endpoint")
        }

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "SmartPhotoFinder-Android/${BuildConfig.VERSION_NAME}")
            }

            val code = connection.responseCode
            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    val bodyText = connection.inputStream.bufferedReader().use { it.readText() }
                    val dto = json.decodeFromString(GitHubLatestReleaseDto.serializer(), bodyText)
                    if (dto.tagName.isBlank()) {
                        return@withContext UpdateCheckState.Error("No release version found in GitHub response")
                    }

                    val allReleasesPage = "https://github.com/$normalizedSlug/releases"
                    val safeReleaseUrl = verifyGitHubWebUrl(dto.htmlUrl) ?: allReleasesPage
                    val apkAsset = dto.assets.firstOrNull { asset ->
                        asset.name.endsWith(".apk", ignoreCase = true) &&
                            verifyGitHubWebUrl(asset.browserDownloadUrl) != null
                    }
                    val verifiedApkUrl = apkAsset?.let { verifyGitHubWebUrl(it.browserDownloadUrl) }

                    val releaseInfo = GitHubReleaseInfo(
                        tagName = dto.tagName.trim(),
                        releaseName = dto.name.trim().ifEmpty { "SmartPhoto Finder ${dto.tagName.trim()}" },
                        releaseNotes = dto.body.trim().take(1200),
                        releasePageUrl = safeReleaseUrl,
                        allReleasesUrl = allReleasesPage,
                        apkFileName = apkAsset?.name?.trim()?.takeIf { it.isNotEmpty() },
                        apkSizeBytes = apkAsset?.size?.coerceAtLeast(0L) ?: 0L,
                        apkDownloadUrl = verifiedApkUrl,
                        publishedAt = dto.publishedAt.take(10)
                    )

                    if (isNewerVersion(remoteTag = dto.tagName, currentVersion = currentVersionName)) {
                        UpdateCheckState.UpdateAvailable(releaseInfo)
                    } else {
                        UpdateCheckState.UpToDate(
                            latestVersion = dto.tagName.trim(),
                            release = releaseInfo
                        )
                    }
                }
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    UpdateCheckState.Error("No published GitHub release found yet for $normalizedSlug")
                }
                HttpURLConnection.HTTP_FORBIDDEN, 429 -> {
                    UpdateCheckState.Error("GitHub rate limit reached. Try checking again in a few minutes.")
                }
                else -> {
                    UpdateCheckState.Error("GitHub check failed (HTTP $code)")
                }
            }
        } catch (_: IOException) {
            UpdateCheckState.Error("Unable to reach GitHub. Check your internet connection.")
        } catch (_: Throwable) {
            UpdateCheckState.Error("Could not parse GitHub release information.")
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,38}/[A-Za-z0-9][A-Za-z0-9_.-]{0,99}$")

        /**
         * Accepts either `owner/repo` or a pasted `https://github.com/owner/repo` URL,
         * and returns a sanitized `owner/repo` slug if valid, or null otherwise.
         */
        fun normalizeRepoSlug(rawInput: String): String? {
            var cleaned = rawInput.trim()
            if (cleaned.isEmpty()) return null

            if (cleaned.startsWith("https://github.com/", ignoreCase = true)) {
                cleaned = cleaned.substring("https://github.com/".length)
            } else if (cleaned.startsWith("http://github.com/", ignoreCase = true)) {
                cleaned = cleaned.substring("http://github.com/".length)
            } else if (cleaned.startsWith("github.com/", ignoreCase = true)) {
                cleaned = cleaned.substring("github.com/".length)
            }

            cleaned = cleaned
                .substringBefore('?')
                .substringBefore('#')
                .trim('/')
                .removeSuffix(".git")

            val parts = cleaned.split('/')
            if (parts.size < 2) return null
            val candidate = "${parts[0]}/${parts[1]}"
            if (candidate.contains("..")) return null
            return if (REPO_SLUG_REGEX.matches(candidate)) candidate else null
        }

        /**
         * Ensures any external link opened by the app uses HTTPS on github.com exclusively.
         */
        fun verifyGitHubWebUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return null
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            if (uri.userInfo != null || uri.port != -1) return null
            val host = uri.host ?: return null
            if (!host.equals("github.com", ignoreCase = true)) return null
            return trimmed
        }

        /**
         * Compares semantic version tags (e.g. `v1.2.0` vs `1.0`, `v1.10` vs `v1.2`).
         */
        fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
            val remoteParts = parseVersionNumbers(remoteTag)
            val currentParts = parseVersionNumbers(currentVersion)
            if (remoteParts.isEmpty()) return false
            val maxLen = maxOf(remoteParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }

        private fun parseVersionNumbers(version: String): List<Int> {
            val core = version.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
            return core.split('.')
                .mapNotNull { seg -> seg.filter { it.isDigit() }.toIntOrNull() }
        }
    }
}
