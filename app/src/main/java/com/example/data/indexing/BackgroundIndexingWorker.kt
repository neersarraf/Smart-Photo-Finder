package com.example.data.indexing

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.permissions.PermissionManager
import com.example.data.repository.SmartPhotoRepository
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Headless WorkManager worker that guarantees large libraries (35,000+ photos) finish scanning
 * completely in the background even if the user closes the app, locks the screen, or reboots.
 */
class BackgroundIndexingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!PermissionManager.snapshot(applicationContext).canScanGallery) {
            return Result.success()
        }

        val repository = SmartPhotoRepository.getInstance(applicationContext)
        // If Foreground Service is already actively scanning in this process, never hijack its notification
        val currentProgress = repository.indexingProgress.value
        if (currentProgress.isRunning && !currentProgress.isPaused) {
            return Result.success()
        }

        val settings = runCatching { repository.settingsFlow.first() }.getOrNull()
        val hasPending = repository.indexer.hasPendingUnindexedWork()
        if (!hasPending) {
            return Result.success()
        }

        // Promote to a foreground worker using its own distinct notification ID (4104)
        runCatching {
            PhotoIndexingForegroundService.ensureNotificationChannel(applicationContext)
            val notification = PhotoIndexingForegroundService.buildNotification(
                context = applicationContext,
                indexed = repository.indexingProgress.value.indexedCount,
                total = repository.indexingProgress.value.totalCount,
                subtitle = "Continuing photo scan in background…",
                isPaused = false
            )
            val foregroundInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(
                    WORKER_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                ForegroundInfo(
                    WORKER_NOTIFICATION_ID,
                    notification
                )
            }
            setForeground(foregroundInfo)
        }

        return try {
            val completedAll = repository.indexer.runBackgroundSyncAndAwait(
                useForegroundService = false
            )
            if (completedAll) {
                Result.success()
            } else if (settings?.chargingOnlyIndexing == true) {
                Result.retry()
            } else {
                Result.retry()
            }
        } catch (_: Throwable) {
            Result.retry()
        }
    }

    companion object {
        private const val WORKER_NOTIFICATION_ID = 4104
    }
}

object BackgroundIndexingScheduler {
    private const val CONTINUATION_WORK_NAME = "smart_photo_bg_continuation"
    private const val PERIODIC_CATCHUP_WORK_NAME = "smart_photo_bg_periodic_catchup"

    /**
     * Queues a resilient background continuation job so unfinished indexing resumes automatically
     * if the app is swiped away, killed by OEM memory managers, or paused by OS limits.
     */
    fun scheduleContinuation(
        context: Context,
        chargingOnly: Boolean = false,
        initialDelaySeconds: Long = 5L
    ) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresCharging(chargingOnly)
                .build()

            val request = OneTimeWorkRequestBuilder<BackgroundIndexingWorker>()
                .setConstraints(constraints)
                .setInitialDelay(initialDelaySeconds, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                CONTINUATION_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }

    /**
     * Lightweight periodic background catch-up (every 6 hours, battery-safe) that finishes any
     * newly added or remaining unindexed photos while the user isn't actively using the app.
     */
    fun schedulePeriodicCatchUp(
        context: Context,
        chargingOnly: Boolean = false
    ) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresCharging(chargingOnly)
                .build()

            val request = PeriodicWorkRequestBuilder<BackgroundIndexingWorker>(
                6L,
                TimeUnit.HOURS,
                45L,
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_CATCHUP_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }

    fun cancelContinuation(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(CONTINUATION_WORK_NAME)
        }
    }
}
