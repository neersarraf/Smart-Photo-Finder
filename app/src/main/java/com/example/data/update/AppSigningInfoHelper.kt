package com.example.data.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest
import java.util.Locale

/**
 * Reads the currently installed APK's signing certificate SHA-256 fingerprint using Android's
 * standard PackageManager APIs (no extra permissions required) so SmartPhoto Finder can verify
 * before download whether a new GitHub Release APK can install directly over the current build.
 */
object AppSigningInfoHelper {

    fun getInstalledSigningCertSha256(context: Context): String? {
        return runCatching {
            val pm = context.packageManager
            val pkg = context.packageName
            val rawSignatureBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        pkg,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                val signingInfo = info.signingInfo
                val sigs = when {
                    signingInfo == null -> null
                    signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                    else -> signingInfo.signingCertificateHistory
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.firstOrNull()?.toByteArray()
            }

            if (rawSignatureBytes == null || rawSignatureBytes.isEmpty()) {
                null
            } else {
                val digest = MessageDigest.getInstance("SHA-256").digest(rawSignatureBytes)
                digest.joinToString(separator = "") { b ->
                    String.format(Locale.US, "%02X", b)
                }
            }
        }.getOrNull()
    }

    fun normalizeSha256(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val hex = raw.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            .uppercase(Locale.US)
        return if (hex.length == 64) hex else ""
    }

    fun formatShortFingerprint(raw: String?): String {
        val clean = normalizeSha256(raw)
        if (clean.isEmpty()) return "Unavailable"
        return "${clean.take(8)}…${clean.takeLast(8)}"
    }
}
