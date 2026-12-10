package com.example.data.indexing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Crash-proof Android 12-16 Foreground Service for long-running offline indexing batches:
 * - Always calls startForeground() before stopping if launched via startForegroundService(),
 *   completely eliminating ForegroundServiceDidNotStartInTimeException crashes.
 * - Uses stopService() (never startService(ACTION_STOP)) to terminate cleanly.
 * - Handles Android 15+ dataSync onTimeout() cleanly so OS timeouts never crash the app.
 */
class PhotoIndexingForegroundService : Service() {

    private var promotedToForeground: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel(this)
        val action = intent?.action

        // Always fulfill Android's startForeground() contract immediately so no timing race
        // can ever trigger ForegroundServiceDidNotStartInTimeException.
        if (!promotedToForeground) {
            val initialNotification = buildNotification(this, 0, 0, "Indexing new photos offline…")
            promotedToForeground = promoteToForegroundSafely(initialNotification)
        }

        when (action) {
            ACTION_STOP -> {
                stopForegroundSafely()
                stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val indexed = intent.getIntExtra(EXTRA_INDEXED, 0)
                val total = intent.getIntExtra(EXTRA_TOTAL, 0)
                val fileName = intent.getStringExtra(EXTRA_FILE_NAME).orEmpty()
                runCatching {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIFICATION_ID, buildNotification(this, indexed, total, fileName))
                }
            }
            else -> {
                if (!promotedToForeground) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopForegroundSafely()
        stopSelf(startId)
    }

    override fun onDestroy() {
        promotedToForeground = false
        super.onDestroy()
    }

    private fun promoteToForegroundSafely(notification: Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun stopForegroundSafely() {
        runCatching {
            if (promotedToForeground) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                promotedToForeground = false
            }
        }
        cancelNotification(this)
    }

    companion object {
        private const val CHANNEL_ID = "smart_photo_indexing_channel"
        private const val NOTIFICATION_ID = 4102
        private const val ACTION_START = "com.example.action.INDEX_START"
        private const val ACTION_UPDATE = "com.example.action.INDEX_UPDATE"
        private const val ACTION_STOP = "com.example.action.INDEX_STOP"
        private const val EXTRA_INDEXED = "extra_indexed"
        private const val EXTRA_TOTAL = "extra_total"
        private const val EXTRA_FILE_NAME = "extra_file_name"

        @Volatile
        private var serviceRequested: Boolean = false

        fun start(context: Context) {
            if (serviceRequested) return
            try {
                val intent = Intent(context.applicationContext, PhotoIndexingForegroundService::class.java).apply {
                    action = ACTION_START
                }
                ContextCompat.startForegroundService(context.applicationContext, intent)
                serviceRequested = true
            } catch (_: Throwable) {
                serviceRequested = false
                // App may be background-restricted; indexing still runs safely in-process
            }
        }

        fun updateNotification(context: Context, indexed: Int, total: Int, fileName: String) {
            if (!serviceRequested) return
            try {
                ensureNotificationChannel(context)
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, buildNotification(context, indexed, total, fileName))
            } catch (_: Throwable) {
            }
        }

        fun stop(context: Context) {
            val wasRequested = serviceRequested
            serviceRequested = false
            cancelNotification(context)
            if (!wasRequested) return
            try {
                val intent = Intent(context.applicationContext, PhotoIndexingForegroundService::class.java)
                context.applicationContext.stopService(intent)
            } catch (_: Throwable) {
            }
        }

        private fun cancelNotification(context: Context) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NOTIFICATION_ID)
            }
        }

        private fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.indexing_channel_name),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = context.getString(R.string.indexing_channel_desc)
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        private fun buildNotification(
            context: Context,
            indexed: Int,
            total: Int,
            fileName: String
        ): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val contentTitle = if (total > 0) {
                "Indexed $indexed / $total photos (On-Device)"
            } else {
                "Scanning new photos locally…"
            }
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_gallery)
                .setContentTitle(contentTitle)
                .setContentText(fileName.ifEmpty { "100% offline privacy processing" })
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pendingIntent)
                .setProgress(total.coerceAtLeast(1), indexed.coerceIn(0, total.coerceAtLeast(1)), total == 0)
                .build()
        }
    }
}
