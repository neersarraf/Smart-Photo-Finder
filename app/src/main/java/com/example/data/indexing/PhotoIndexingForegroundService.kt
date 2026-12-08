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

class PhotoIndexingForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel(this)
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val indexed = intent.getIntExtra(EXTRA_INDEXED, 0)
                val total = intent.getIntExtra(EXTRA_TOTAL, 0)
                val fileName = intent.getStringExtra(EXTRA_FILE_NAME).orEmpty()
                val notification = buildNotification(this, indexed, total, fileName)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, notification)
            }
            else -> {
                val notification = buildNotification(this, 0, 0, "Preparing offline scan…")
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, notification)
                    }
                } catch (_: Throwable) {
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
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

        fun start(context: Context) {
            try {
                val intent = Intent(context, PhotoIndexingForegroundService::class.java).apply {
                    action = ACTION_START
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Throwable) {
                // App may be background-restricted; indexing still runs in-process safely
            }
        }

        fun updateNotification(context: Context, indexed: Int, total: Int, fileName: String) {
            try {
                ensureNotificationChannel(context)
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, buildNotification(context, indexed, total, fileName))
            } catch (_: Throwable) {
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, PhotoIndexingForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            } catch (_: Throwable) {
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
                "Scanning photo library locally…"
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
