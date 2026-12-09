package com.dataspace.syncds.monitor.core.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.Locale

@HiltWorker
class UpdateDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val updater: AppUpdater,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val version = inputData.getString(KEY_VERSION) ?: "latest"

        runCatching {
            ensureChannel()
            setForeground(createForegroundInfo(0f, 0L, 0L))
        }

        return runCatching {
            updater.reportError(null)
            var lastNotifyMs = 0L
            var lastNotifyPct = -2
            val apk = updater.downloadResumableApk(url, version) { pct, done, total ->
                val now = System.currentTimeMillis()
                val pctInt = (pct * 100f).toInt()
                if (now - lastNotifyMs >= 250L || pctInt - lastNotifyPct >= 2 || pctInt >= 100) {
                    lastNotifyMs = now
                    lastNotifyPct = pctInt
                    runCatching { setForegroundAsync(createForegroundInfo(pct, done, total)) }
                }
            }
            val started = updater.launchInstall(apk)
            if (!started) {
                runCatching { postReadyNotification(apk) }
            }
            Result.success()
        }.getOrElse { ex ->
            updater.reportError(ex.localizedMessage ?: "تعذر إكمال تنزيل التحديث")
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    private fun ensureChannel() {
        val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID,
            "تحديثات Sync DS Monitor",
            NotificationManager.IMPORTANCE_LOW,
        )
        mgr.createNotificationChannel(ch)
    }

    private fun createForegroundInfo(pct: Float, done: Long, total: Long): ForegroundInfo {
        val percentInt = (pct * 100).toInt().coerceIn(0, 100)
        val mbDone = String.format(Locale.US, "%.1f MB", done / 1_048_576.0)
        val mbTotal = if (total > 0) String.format(Locale.US, " / %.1f MB", total / 1_048_576.0) else ""
        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("تنزيل تحديث Sync DS Monitor")
            .setContentText("$percentInt% ($mbDone$mbTotal)")
            .setProgress(100, percentInt, total <= 0)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_ID, notif)
        }
    }

    private fun postReadyNotification(apkFile: java.io.File) {
        val uri = FileProvider.getUriForFile(
            applicationContext,
            "${applicationContext.packageName}.fileprovider",
            apkFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            101,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("التحديث جاهز للتثبيت")
            .setContentText("اضغط لتثبيت Sync DS Monitor")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        mgr.notify(NOTIF_ID + 1, notif)
    }

    companion object {
        private const val CHANNEL_ID = "syncds_updates"
        private const val NOTIF_ID = 9001
        private const val WORK_NAME = "syncds_apk_update"
        private const val KEY_URL = "apk_url"
        private const val KEY_VERSION = "version_tag"

        fun enqueue(context: Context, apkUrl: String, versionTag: String) {
            val req = OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                )
                .setInputData(workDataOf(KEY_URL to apkUrl, KEY_VERSION to versionTag))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }
    }
}
