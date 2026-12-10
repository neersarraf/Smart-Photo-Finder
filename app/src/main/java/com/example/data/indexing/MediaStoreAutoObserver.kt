package com.example.data.indexing

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Watches Android MediaStore for newly captured camera photos, screenshots, or WhatsApp downloads
 * and triggers a debounced incremental sync for ONLY the new files.
 */
class MediaStoreAutoObserver(
    private val context: Context,
    private val scope: CoroutineScope,
    private val debounceMillis: Long = 2500L,
    private val onMediaStoreChanged: () -> Unit
) {
    private var debounceJob: Job? = null
    private var isRegistered = false

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scheduleIncrementalSync()
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            scheduleIncrementalSync()
        }
    }

    private fun scheduleIncrementalSync() {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(debounceMillis)
            onMediaStoreChanged()
        }
    }

    fun register() {
        if (isRegistered) return
        runCatching {
            context.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            isRegistered = true
        }
    }

    fun unregister() {
        debounceJob?.cancel()
        debounceJob = null
        if (!isRegistered) return
        runCatching {
            context.contentResolver.unregisterContentObserver(observer)
        }
        isRegistered = false
    }
}
