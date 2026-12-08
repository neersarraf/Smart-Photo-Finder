package com.example

import android.app.Application
import android.content.Context
import java.io.File

class SmartPhotoApplication : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        ensureMlKitAccelerationStore(base)
    }

    override fun onCreate() {
        super.onCreate()
        ensureMlKitAccelerationStore(this)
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
