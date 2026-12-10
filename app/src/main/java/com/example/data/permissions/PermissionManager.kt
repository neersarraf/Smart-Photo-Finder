package com.example.data.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

enum class PhotoAccessLevel {
    FULL,
    LIMITED,
    NONE
}

data class PermissionSnapshot(
    val apiLevel: Int = Build.VERSION.SDK_INT,
    val photoAccess: PhotoAccessLevel = PhotoAccessLevel.NONE,
    val hasMediaLocation: Boolean = false,
    val hasCoarseLocation: Boolean = false,
    val hasCamera: Boolean = false,
    val hasContacts: Boolean = false,
    val hasNotifications: Boolean = true
) {
    val canScanGallery: Boolean
        get() = photoAccess != PhotoAccessLevel.NONE
}

object PermissionManager {

    fun snapshot(context: Context): PermissionSnapshot {
        val sdk = Build.VERSION.SDK_INT
        val photoAccess = when {
            sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                val full = isGranted(context, Manifest.permission.READ_MEDIA_IMAGES)
                val partial = isGranted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                when {
                    full -> PhotoAccessLevel.FULL
                    partial -> PhotoAccessLevel.LIMITED
                    else -> PhotoAccessLevel.NONE
                }
            }
            sdk >= Build.VERSION_CODES.TIRAMISU -> {
                if (isGranted(context, Manifest.permission.READ_MEDIA_IMAGES)) {
                    PhotoAccessLevel.FULL
                } else {
                    PhotoAccessLevel.NONE
                }
            }
            else -> {
                if (isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)) {
                    PhotoAccessLevel.FULL
                } else {
                    PhotoAccessLevel.NONE
                }
            }
        }

        val hasMediaLoc = if (sdk >= Build.VERSION_CODES.Q) {
            isGranted(context, Manifest.permission.ACCESS_MEDIA_LOCATION)
        } else {
            true
        }

        val hasNotifications = if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }

        return PermissionSnapshot(
            apiLevel = sdk,
            photoAccess = photoAccess,
            hasMediaLocation = hasMediaLoc,
            hasCoarseLocation = isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION),
            hasCamera = isGranted(context, Manifest.permission.CAMERA),
            hasContacts = isGranted(context, Manifest.permission.READ_CONTACTS),
            hasNotifications = hasNotifications
        )
    }

    fun photoPermissionsForCurrentApi(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES
        )
        else -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
    }

    fun locationPermissionsForCurrentApi(): Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
    }.toTypedArray()

    fun notificationPermissionIfNeeded(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.POST_NOTIFICATIONS
        } else {
            null
        }

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val opened = runCatching {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!opened) {
            openAppSettings(context)
        }
    }

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
