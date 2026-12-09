package com.example.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.domain.model.GitHubReleaseInfo
import com.example.domain.model.UpdateDownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Downloads a verified GitHub Release APK directly inside the app into `cacheDir/updates/`,
 * verifies package integrity, and hands it to Android's system Package Installer via FileProvider.
 */
class InAppApkUpdater {

    sealed interface DownloadOutcome {
        data class Ready(val apkFile: File) : DownloadOutcome
        data class Failed(val message: String) : DownloadOutcome
    }

    suspend fun downloadReleaseApk(
        context: Context,
        release: GitHubReleaseInfo,
        onProgress: (UpdateDownloadState) -> Unit
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        val initialUrl = release.apkDownloadUrl?.trim().orEmpty()
        if (initialUrl.isBlank()) {
            return@withContext DownloadOutcome.Failed("Direct APK link is not available for ${release.tagName}.")
        }
        var currentUrl = verifyAllowedGitHubApkUrl(initialUrl)
            ?: return@withContext DownloadOutcome.Failed("Blocked non-GitHub download URL.")

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean up any stale APK files to keep device cache lean
        updatesDir.listFiles()?.forEach { old ->
            runCatching { old.delete() }
        }

        val safeFileName = (release.apkFileName ?: "SmartPhotoFinder-${release.tagName}.apk")
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val tempFile = File(updatesDir, "$safeFileName.part")
        val finalFile = File(updatesDir, safeFileName)

        var conn: HttpURLConnection? = null
        try {
            // Follow up to 6 verified HTTPS redirects across GitHub CDN hosts
            var resolvedConn: HttpURLConnection? = null
            for (hop in 0 until 6) {
                currentCoroutineContext().ensureActive()
                val attempt = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "SmartPhotoFinder-Android/${BuildConfig.VERSION_NAME}")
                    setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                }
                val code = attempt.responseCode
                when {
                    code == HttpURLConnection.HTTP_OK -> {
                        resolvedConn = attempt
                        break
                    }
                    code in 300..399 -> {
                        val loc = attempt.getHeaderField("Location")?.trim().orEmpty()
                        attempt.disconnect()
                        if (loc.isBlank()) {
                            return@withContext DownloadOutcome.Failed("GitHub returned an empty redirect.")
                        }
                        val next = runCatching { URI(currentUrl).resolve(loc).toString() }.getOrNull()
                            ?: return@withContext DownloadOutcome.Failed("Invalid redirect URL.")
                        currentUrl = verifyAllowedGitHubApkUrl(next)
                            ?: return@withContext DownloadOutcome.Failed("Blocked redirect to unverified host.")
                    }
                    code == HttpURLConnection.HTTP_NOT_FOUND -> {
                        attempt.disconnect()
                        return@withContext DownloadOutcome.Failed("APK file not found on GitHub Release ${release.tagName}.")
                    }
                    else -> {
                        attempt.disconnect()
                        return@withContext DownloadOutcome.Failed("Download failed (HTTP $code).")
                    }
                }
            }

            conn = resolvedConn
                ?: return@withContext DownloadOutcome.Failed("Too many redirects while downloading update.")

            val headerLength = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                conn.contentLengthLong
            } else {
                conn.contentLength.toLong()
            }
            val totalBytes = if (headerLength > 0L) headerLength else release.apkSizeBytes.coerceAtLeast(0L)

            onProgress(
                UpdateDownloadState.Downloading(
                    tagName = release.tagName,
                    downloadedBytes = 0L,
                    totalBytes = totalBytes
                )
            )

            var downloaded = 0L
            var lastEmitTime = 0L
            val buffer = ByteArray(32 * 1024)

            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitTime >= 110L || (totalBytes > 0L && downloaded >= totalBytes)) {
                            lastEmitTime = now
                            onProgress(
                                UpdateDownloadState.Downloading(
                                    tagName = release.tagName,
                                    downloadedBytes = downloaded,
                                    totalBytes = maxOf(totalBytes, downloaded)
                                )
                            )
                        }
                    }
                    output.flush()
                }
            }

            if (downloaded < 100_000L) {
                tempFile.delete()
                return@withContext DownloadOutcome.Failed("Downloaded file is incomplete. Please retry.")
            }

            onProgress(UpdateDownloadState.Verifying(release.tagName))

            // Verify APK ZIP magic header (PK\x03\x04)
            if (!hasValidZipMagic(tempFile)) {
                tempFile.delete()
                return@withContext DownloadOutcome.Failed("Downloaded file is not a valid APK package.")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            // Verify package name matches this app so a wrong APK can never be installed
            val pkgInfo = readArchivePackageInfo(context, finalFile.absolutePath)
            if (pkgInfo == null) {
                finalFile.delete()
                return@withContext DownloadOutcome.Failed("APK package could not be parsed. Please retry.")
            }
            if (pkgInfo.packageName != context.packageName) {
                finalFile.delete()
                return@withContext DownloadOutcome.Failed("APK package ID mismatch (${pkgInfo.packageName}).")
            }

            DownloadOutcome.Ready(finalFile)
        } catch (ce: CancellationException) {
            runCatching { tempFile.delete() }
            runCatching { finalFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { tempFile.delete() }
            runCatching { finalFile.delete() }
            DownloadOutcome.Failed(t.message?.take(120) ?: "Network error while downloading APK.")
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private val ALLOWED_APK_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "github-releases.githubusercontent.com"
        )

        fun canRequestPackageInstalls(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.packageManager.canRequestPackageInstalls()
            } else {
                true
            }
        }

        fun openUnknownSourcesSettings(context: Context): Boolean {
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    true
                } else {
                    false
                }
            } catch (_: Throwable) {
                false
            }
        }

        /**
         * Launches Android's official system Package Installer for the verified cached APK.
         */
        fun launchSystemApkInstaller(context: Context, apkFile: File): Boolean {
            if (!apkFile.exists() || apkFile.length() <= 0L) return false
            return try {
                val contentUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(contentUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(installIntent)
                true
            } catch (_: Throwable) {
                false
            }
        }

        private fun verifyAllowedGitHubApkUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return null
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            if (uri.userInfo != null || uri.port != -1) return null
            val host = uri.host?.lowercase() ?: return null
            val allowed = host in ALLOWED_APK_HOSTS || host.endsWith(".githubusercontent.com")
            return if (allowed) trimmed else null
        }

        private fun hasValidZipMagic(file: File): Boolean {
            return try {
                FileInputStream(file).use { fis ->
                    val header = ByteArray(4)
                    val read = fis.read(header)
                    read == 4 &&
                        header[0] == 0x50.toByte() &&
                        header[1] == 0x4B.toByte() &&
                        header[2] == 0x03.toByte() &&
                        header[3] == 0x04.toByte()
                }
            } catch (_: Throwable) {
                false
            }
        }

        @Suppress("DEPRECATION")
        private fun readArchivePackageInfo(context: Context, apkPath: String) = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    apkPath,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                context.packageManager.getPackageArchiveInfo(apkPath, 0)
            }
        } catch (_: Throwable) {
            null
        }
    }
}
