package com.example.data.ai

import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.example.data.local.LocationCacheEntity
import com.example.data.local.SmartPhotoDao
import com.example.data.permissions.PermissionManager
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToLong

data class ExifMetadataResult(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val hasExifCamera: Boolean = false,
    val cameraMakeModel: String? = null
)

data class ResolvedPlace(
    val city: String? = null,
    val state: String? = null,
    val country: String? = null
)

class LocationExifService(
    private val context: Context,
    private val dao: SmartPhotoDao
) {

    fun extractExif(
        uri: Uri,
        formatTag: String = "",
        folderName: String = "",
        fastMode: Boolean = false
    ): ExifMetadataResult {
        if (formatTag.equals("PNG", ignoreCase = true) ||
            formatTag.equals("WEBP", ignoreCase = true) ||
            formatTag.equals("GIF", ignoreCase = true)
        ) {
            return ExifMetadataResult()
        }
        val lowerFolder = folderName.lowercase(Locale.US)
        if (lowerFolder.isNotEmpty() && NON_EXIF_FOLDER_HINTS.any { lowerFolder.contains(it) }) {
            return ExifMetadataResult()
        }

        val isLikelyCameraFolder = lowerFolder.contains("camera") ||
            lowerFolder.contains("dcim") ||
            lowerFolder.contains("100andro") ||
            lowerFolder.contains("100media") ||
            lowerFolder.contains("gcam") ||
            lowerFolder.contains("opencamera")

        val hasMediaLoc = PermissionManager.snapshot(context).hasMediaLocation

        // On Android 10+, without ACCESS_MEDIA_LOCATION Android redacts GPS EXIF tags anyway.
        // In fastMode (large libraries), skip opening thousands of FUSE streams and infer camera status directly.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hasMediaLoc && (fastMode || isLikelyCameraFolder)) {
            return ExifMetadataResult(hasExifCamera = isLikelyCameraFolder)
        }

        // For massive libraries, only read full EXIF headers on actual Camera/DCIM folders
        if (fastMode && !isLikelyCameraFolder) {
            return ExifMetadataResult()
        }

        val targetUri = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            hasMediaLoc &&
            uri.authority == MediaStore.AUTHORITY
        ) {
            try {
                MediaStore.setRequireOriginal(uri)
            } catch (_: Throwable) {
                uri
            }
        } else {
            uri
        }

        return try {
            context.contentResolver.openInputStream(targetUri)?.use { stream ->
                val exif = ExifInterface(stream)
                val latLong = exif.latLong
                val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
                val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
                val hasCamera = isLikelyCameraFolder || make.isNotEmpty() || model.isNotEmpty()
                val cameraLabel = listOf(make, model)
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString(" ")
                    .ifEmpty { null }

                ExifMetadataResult(
                    latitude = latLong?.getOrNull(0),
                    longitude = latLong?.getOrNull(1),
                    hasExifCamera = hasCamera,
                    cameraMakeModel = cameraLabel
                )
            } ?: ExifMetadataResult(hasExifCamera = isLikelyCameraFolder)
        } catch (_: Throwable) {
            ExifMetadataResult(hasExifCamera = isLikelyCameraFolder)
        }
    }

    private val memoryGridCache = java.util.concurrent.ConcurrentHashMap<String, ResolvedPlace>()
    private val consecutiveGeocodeMisses = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile
    private var geocodeBackoffUntilMs: Long = 0L

    /**
     * Groups GPS coordinates into ~2 km spatial grid buckets and caches resolved city/state/country
     * in memory + SQLite with a strict 450ms Geocoder timeout and automatic offline backoff.
     */
    suspend fun resolvePlaceWithGridCache(latitude: Double, longitude: Double): ResolvedPlace {
        val gridKey = toSpatialGridKey(latitude, longitude)
        memoryGridCache[gridKey]?.let { return it }

        dao.getLocationCache(gridKey)?.let { cached ->
            val place = ResolvedPlace(cached.city, cached.state, cached.country)
            memoryGridCache[gridKey] = place
            return place
        }

        val now = System.currentTimeMillis()
        if (now < geocodeBackoffUntilMs) {
            return ResolvedPlace()
        }

        val resolved = kotlinx.coroutines.withTimeoutOrNull(450L) {
            withContext(Dispatchers.IO) {
                reverseGeocodeSafely(latitude, longitude)
            }
        } ?: ResolvedPlace()

        if (resolved.city != null || resolved.country != null) {
            consecutiveGeocodeMisses.set(0)
            memoryGridCache[gridKey] = resolved
            dao.upsertLocationCache(
                LocationCacheEntity(
                    gridKey = gridKey,
                    locality = resolved.city,
                    city = resolved.city,
                    state = resolved.state,
                    country = resolved.country
                )
            )
        } else {
            val misses = consecutiveGeocodeMisses.incrementAndGet()
            if (misses >= 3) {
                geocodeBackoffUntilMs = System.currentTimeMillis() + 60_000L
                consecutiveGeocodeMisses.set(0)
            }
        }
        return resolved
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentDeviceLocation(): Pair<Double, Double>? {
        if (!PermissionManager.snapshot(context).hasCoarseLocation) return null
        return try {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val loc = client.lastLocation.await()
            if (loc != null) loc.latitude to loc.longitude else null
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun reverseGeocodeSafely(lat: Double, lng: Double): ResolvedPlace {
        if (!Geocoder.isPresent()) return ResolvedPlace()
        val geocoder = Geocoder(context, Locale.getDefault())
        return try {
            val addresses: List<Address> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(lat, lng, 1) { list ->
                        if (cont.isActive) cont.resume(list)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(lat, lng, 1).orEmpty()
            }
            val addr = addresses.firstOrNull() ?: return ResolvedPlace()
            val city = addr.locality ?: addr.subAdminArea ?: addr.adminArea
            ResolvedPlace(
                city = city?.trim()?.takeIf { it.isNotEmpty() },
                state = addr.adminArea?.trim()?.takeIf { it.isNotEmpty() },
                country = addr.countryName?.trim()?.takeIf { it.isNotEmpty() }
            )
        } catch (_: Throwable) {
            ResolvedPlace()
        }
    }

    companion object {
        // ~0.018 degrees latitude ≈ 2.0 km spatial bucket
        private const val GRID_STEP_DEG = 0.018

        private val NON_EXIF_FOLDER_HINTS = listOf(
            "whatsapp",
            "screenshot",
            "download",
            "instagram",
            "telegram",
            "facebook",
            "messenger",
            "snapchat",
            "pinterest",
            "twitter",
            "reddit",
            "sticker",
            "meme",
            "status",
            "saved",
            "received",
            "share"
        )

        fun toSpatialGridKey(lat: Double, lng: Double): String {
            val latBucket = (lat / GRID_STEP_DEG).roundToLong()
            val lngBucket = (lng / GRID_STEP_DEG).roundToLong()
            return "${latBucket}_${lngBucket}"
        }
    }
}
