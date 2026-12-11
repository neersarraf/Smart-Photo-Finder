package com.example.data.indexing

import android.annotation.SuppressLint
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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.repository.SmartPhotoRepository

/**
 * Resilient Android 12–16 Foreground Service for true screen-off / app-closed background indexing
 * of massive galleries (35,000+ photos):
 * - Holds a bounded PARTIAL_WAKE_LOCK while actively scanning (released immediately on pause/stop/destroy)
 *   so locking the phone never stalls indexing in Doze sleep.
 * - Exposes live Pause / Resume and Stop action buttons directly in the notification shade.
 * - Survives app minimization and Recents swipe (`onTaskRemoved`) while scheduling a WorkManager
 *   continuation safety net if the OS or OEM battery killer terminates the process.
 * - Handles Android 15+ `dataSync` `onTimeout()` cleanly by handing off remaining work to WorkManager.
 */
class PhotoIndexingForegroundService : Service() {

    private var promotedToForeground: Boolean = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeInstance = this
        ensureNotificationChannel(this)
        val action = intent?.action

        // Always fulfill Android's startForeground() contract immediately so no timing race
        // can ever trigger ForegroundServiceDidNotStartInTimeException.
        if (!promotedToForeground) {
            val initialNotification = buildNotification(
                context = this,
                indexed = 0,
                total = 0,
                subtitle = "Scanning in background — you can close the app",
                isPaused = false
            )
            promotedToForeground = promoteToForegroundSafely(initialNotification)
        }

        when (action) {
            ACTION_PAUSE -> {
                releaseWakeLockSafely()
                runCatching {
                    val repo = SmartPhotoRepository.getInstance(applicationContext)
                    repo.indexer.pause()
                    val p = repo.indexingProgress.value
                    notifyProgress(
                        this,
                        indexed = p.indexedCount,
                        total = p.totalCount,
                        subtitle = "Paused — tap Resume anytime",
                        isPaused = true
                    )
                }
                return START_NOT_STICKY
            }

            ACTION_RESUME -> {
                acquireOrRefreshWakeLock()
                runCatching {
                    val repo = SmartPhotoRepository.getInstance(applicationContext)
                    if (repo.indexingProgress.value.isRunning) {
                        repo.indexer.resume()
                    } else {
                        repo.indexer.startIncrementalSync(
                            forceFullReindex = false,
                            useForegroundService = true
                        )
                    }
                    val p = repo.indexingProgress.value
                    notifyProgress(
                        this,
                        indexed = p.indexedCount,
                        total = p.totalCount,
                        subtitle = "Resuming background scan…",
                        isPaused = false
                    )
                }
                return START_STICKY
            }

            ACTION_STOP -> {
                stoppedByUser = true
                releaseWakeLockSafely()
                runCatching {
                    BackgroundIndexingScheduler.cancelContinuation(applicationContext)
                    SmartPhotoRepository.getInstance(applicationContext).indexer.stop()
                }
                stopForegroundSafely()
                stopSelf(startId)
                return START_NOT_STICKY
            }

            ACTION_UPDATE -> {
                val indexed = intent.getIntExtra(EXTRA_INDEXED, 0)
                val total = intent.getIntExtra(EXTRA_TOTAL, 0)
                val subtitle = intent.getStringExtra(EXTRA_SUBTITLE).orEmpty()
                val isPaused = intent.getBooleanExtra(EXTRA_PAUSED, false)
                if (isPaused) {
                    releaseWakeLockSafely()
                } else {
                    acquireOrRefreshWakeLock()
                }
                notifyProgress(this, indexed, total, subtitle, isPaused)
            }

            else -> {
                if (!promotedToForeground) {
                    releaseWakeLockSafely()
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                acquireOrRefreshWakeLock()
                // If Android restarted this START_STICKY service after an OOM/OEM kill,
                // seamlessly resume scanning unfinished photos right away.
                runCatching {
                    val indexer = SmartPhotoRepository.getInstance(applicationContext).indexer
                    if (!indexer.progress.value.isRunning) {
                        indexer.startIncrementalSync(
                            forceFullReindex = false,
                            useForegroundService = true
                        )
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // User swiped the app away from Recents: keep scanning in this foreground service
        // and ensure WorkManager has a continuation job queued in case the OEM kills us.
        runCatching {
            val indexer = SmartPhotoRepository.getInstance(applicationContext).indexer
            if (indexer.progress.value.isRunning) {
                BackgroundIndexingScheduler.scheduleContinuation(applicationContext)
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        releaseWakeLockSafely()
        runCatching {
            BackgroundIndexingScheduler.scheduleContinuation(applicationContext)
        }
        stopForegroundSafely()
        stopSelf(startId)
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        val userStopped = stoppedByUser
        releaseWakeLockSafely()
        promotedToForeground = false
        serviceRequested = false
        if (!userStopped) {
            runCatching {
                val indexer = SmartPhotoRepository.getInstance(applicationContext).indexer
                if (indexer.progress.value.isRunning && !indexer.progress.value.isPaused) {
                    BackgroundIndexingScheduler.scheduleContinuation(
                        context = applicationContext,
                        initialDelaySeconds = 5L
                    )
                }
            }
        }
        super.onDestroy()
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireOrRefreshWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = wakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "SmartPhotoFinder::BackgroundIndexingWakeLock"
            ).apply {
                setReferenceCounted(false)
                wakeLock = this
            }
            // Bounded 15-minute acquisition refreshed on progress ticks; never leaks permanently
            wl.acquire(WAKELOCK_TIMEOUT_MS)
        }
    }

    private fun releaseWakeLockSafely() {
        runCatching {
            wakeLock?.let { wl ->
                if (wl.isHeld) wl.release()
            }
            wakeLock = null
        }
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
        const val CHANNEL_ID = "smart_photo_indexing_channel"
        const val NOTIFICATION_ID = 4102
        private const val COMPLETION_NOTIFICATION_ID = 4103
        private const val WAKELOCK_TIMEOUT_MS = 15L * 60L * 1000L

        private const val ACTION_START = "com.example.action.INDEX_START"
        private const val ACTION_UPDATE = "com.example.action.INDEX_UPDATE"
        private const val ACTION_PAUSE = "com.example.action.INDEX_PAUSE"
        private const val ACTION_RESUME = "com.example.action.INDEX_RESUME"
        private const val ACTION_STOP = "com.example.action.INDEX_STOP"
        private const val EXTRA_INDEXED = "extra_indexed"
        private const val EXTRA_TOTAL = "extra_total"
        private const val EXTRA_SUBTITLE = "extra_subtitle"
        private const val EXTRA_PAUSED = "extra_paused"

        @Volatile
        private var serviceRequested: Boolean = false

        @Volatile
        private var stoppedByUser: Boolean = false

        @Volatile
        private var activeInstance: PhotoIndexingForegroundService? = null

        @Volatile
        private var lastWakeRefreshMs: Long = 0L

        fun start(context: Context) {
            stoppedByUser = false
            if (serviceRequested) return
            try {
                val intent = Intent(context.applicationContext, PhotoIndexingForegroundService::class.java).apply {
                    action = ACTION_START
                }
                ContextCompat.startForegroundService(context.applicationContext, intent)
                serviceRequested = true
                lastWakeRefreshMs = System.currentTimeMillis()
            } catch (_: Throwable) {
                serviceRequested = false
                // Android 12+ may restrict FGS start from background; WorkManager handles continuation safely
            }
        }

        fun updateNotification(
            context: Context,
            indexed: Int,
            total: Int,
            subtitle: String,
            isPaused: Boolean = false
        ) {
            if (!serviceRequested) return
            try {
                // Refresh WakeLock safely in-process every 8 minutes (no background startService crash on Android 12+)
                val now = System.currentTimeMillis()
                if (isPaused) {
                    activeInstance?.releaseWakeLockSafely()
                } else if (now - lastWakeRefreshMs >= 8L * 60L * 1000L) {
                    lastWakeRefreshMs = now
                    activeInstance?.acquireOrRefreshWakeLock()
                }
                notifyProgress(context, indexed, total, subtitle, isPaused)
            } catch (_: Throwable) {
            }
        }

        fun showCompletedNotification(context: Context, totalPhotos: Int) {
            if (totalPhotos < 50) return
            runCatching {
                ensureNotificationChannel(context)
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    10,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_menu_gallery)
                    .setContentTitle("All $totalPhotos photos ready to search")
                    .setContentText("Background scan complete — Faces, Screenshots & Text are indexed")
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setContentIntent(pendingIntent)
                    .build()
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(COMPLETION_NOTIFICATION_ID, notification)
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

        private fun notifyProgress(
            context: Context,
            indexed: Int,
            total: Int,
            subtitle: String,
            isPaused: Boolean
        ) {
            runCatching {
                ensureNotificationChannel(context)
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(
                    NOTIFICATION_ID,
                    buildNotification(context, indexed, total, subtitle, isPaused)
                )
            }
        }

        private fun cancelNotification(context: Context) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NOTIFICATION_ID)
            }
        }

        fun ensureNotificationChannel(context: Context) {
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

        fun buildNotification(
            context: Context,
            indexed: Int,
            total: Int,
            subtitle: String,
            isPaused: Boolean
        ): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val toggleAction = if (isPaused) ACTION_RESUME else ACTION_PAUSE
            val toggleIntent = Intent(context, PhotoIndexingForegroundService::class.java).apply {
                action = toggleAction
            }
            val togglePendingIntent = PendingIntent.getService(
                context,
                if (isPaused) 2 else 1,
                toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val stopIntent = Intent(context, PhotoIndexingForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            val stopPendingIntent = PendingIntent.getService(
                context,
                3,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val pct = if (total > 0) ((indexed * 100L) / total).toInt().coerceIn(0, 100) else 0
            val contentTitle = when {
                isPaused -> "Paused ($indexed / $total photos)"
                total > 0 -> "Scanning $indexed / $total ($pct%)"
                else -> "Scanning photos in background…"
            }

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_gallery)
                .setContentTitle(contentTitle)
                .setContentText(subtitle.ifEmpty { "Runs offline — safe to lock phone" })
                .setOngoing(!isPaused)
                .setOnlyAlertOnce(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(openPendingIntent)
                .addAction(
                    if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                    if (isPaused) "Resume" else "Pause",
                    togglePendingIntent
                )
                .addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Stop",
                    stopPendingIntent
                )
                .setProgress(total.coerceAtLeast(1), indexed.coerceIn(0, total.coerceAtLeast(1)), total == 0)
                .build()
        }
    }
}
