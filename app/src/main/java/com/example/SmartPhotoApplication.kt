package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import java.io.File

class SmartPhotoApplication : Application(), ImageLoaderFactory {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        ensureMlKitAccelerationStore(base)
    }

    override fun onCreate() {
        super.onCreate()
        ensureMlKitAccelerationStore(this)
        runCatching {
            if (com.example.data.permissions.PermissionManager.snapshot(this).canScanGallery) {
                com.example.data.indexing.BackgroundIndexingScheduler.schedulePeriodicCatchUp(this)
            }
        }
    }

    /**
     * Configures a single process-wide Coil ImageLoader + DiskCache safely once per process,
     * preventing duplicate DiskCache journal lock crashes across Activity recreations.
     */
    override fun newImageLoader(): ImageLoader {
        val appContext = applicationContext
        return ImageLoader.Builder(appContext)
            .memoryCache {
                MemoryCache.Builder(appContext)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(appContext.cacheDir.resolve("smart_photo_thumb_cache"))
                    .maxSizeBytes(150L * 1024L * 1024L)
                    .build()
            }
            .bitmapConfig(Bitmap.Config.RGB_565)
            .respectCacheHeaders(false)
            .build()
    }

    companion object {
        private const val MLKIT_ACCELERATION_DIR = "com.google.mlkit.acceleration"
        private const val MLKIT_ANALYTICS_STORAGE_FILE =
            "com.google.perception.acceleration_analytics_storage_v2."

        /**
         * Pre-creates ML Kit's native perception acceleration analytics store as an empty
         * (valid 0-byte protobuf) file before MlKitInitProvider or any ML Kit client runs,
         * preventing `proto_data_store.cc` from logging a missing-file native error on fresh installs.
         */
        fun ensureMlKitAccelerationStore(context: Context) {
            runCatching {
                val filesDir = context.filesDir ?: return
                val accelDir = File(filesDir, MLKIT_ACCELERATION_DIR)
                if (!accelDir.exists()) {
                    accelDir.mkdirs()
                }
                if (accelDir.isDirectory) {
                    val analyticsFile = File(accelDir, MLKIT_ANALYTICS_STORAGE_FILE)
                    if (!analyticsFile.exists()) {
                        analyticsFile.createNewFile()
                    }
                }
            }
        }
    }
}
