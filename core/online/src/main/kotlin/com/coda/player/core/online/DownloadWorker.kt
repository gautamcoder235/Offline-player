package com.coda.player.core.online

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstraction for scheduling/cancelling background download jobs via WorkManager.
 */
interface DownloadWorkScheduler {
    fun enqueue(taskId: String, inputUrlOrQuery: String, downloadDirUri: String?)
    fun cancelAll()
}

@Singleton
class WorkManagerDownloadScheduler @Inject constructor(
    private val workManager: WorkManager,
) : DownloadWorkScheduler {

    override fun enqueue(taskId: String, inputUrlOrQuery: String, downloadDirUri: String?) {
        val inputData = Data.Builder()
            .putString(DownloadWorker.KEY_TASK_ID, taskId)
            .putString(DownloadWorker.KEY_QUERY_OR_URL, inputUrlOrQuery)
            .apply {
                if (!downloadDirUri.isNullOrBlank()) {
                    putString(DownloadWorker.KEY_DOWNLOAD_DIR_URI, downloadDirUri)
                }
            }
            .build()

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(inputData)
            .setConstraints(constraints)
            .addTag(WORK_TAG_DOWNLOADS)
            .addTag(taskTag(taskId))
            .build()

        workManager.enqueueUniqueWork(
            uniqueWorkName(taskId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun cancelAll() {
        workManager.cancelAllWorkByTag(WORK_TAG_DOWNLOADS)
    }

    companion object {
        const val WORK_TAG_DOWNLOADS = "coda_online_downloads"
        fun taskTag(taskId: String): String = "coda_download_$taskId"
        fun uniqueWorkName(taskId: String): String = "coda_download_work_$taskId"
    }
}

/**
 * Hilt-enabled WorkManager [CoroutineWorker] executing queued download tasks in the background.
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val downloaderRepository: DownloaderRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val label = inputData.getString(KEY_QUERY_OR_URL).orEmpty()
        return createForegroundInfo(label)
    }

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val queryOrUrl = inputData.getString(KEY_QUERY_OR_URL) ?: return Result.failure()
        val downloadDirUri = inputData.getString(KEY_DOWNLOAD_DIR_URI)

        try {
            setForeground(createForegroundInfo(queryOrUrl))
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Foreground promotion may be unavailable in tests or when restricted from background.
        }

        return try {
            downloaderRepository.executeTask(
                taskId = taskId,
                inputUrlOrQuery = queryOrUrl,
                downloadDirUri = downloadDirUri,
            )
            Result.success()
        } catch (ce: CancellationException) {
            downloaderRepository.markTaskCancelled(taskId)
            throw ce
        } catch (_: Throwable) {
            Result.failure()
        }
    }

    private fun createForegroundInfo(queryOrUrl: String): ForegroundInfo {
        ensureNotificationChannel()
        val notification = buildNotification(queryOrUrl)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Audio Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Background audio download progress"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(queryOrUrl: String): Notification {
        val contentText = queryOrUrl.ifBlank { "Downloading audio..." }
        return NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("CODA Downloads")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .build()
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_QUERY_OR_URL = "query_or_url"
        const val KEY_DOWNLOAD_DIR_URI = "download_dir_uri"
        const val NOTIFICATION_CHANNEL_ID = "coda_downloads"
        const val NOTIFICATION_ID = 4201
    }
}
