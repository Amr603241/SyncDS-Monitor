package com.dataspace.syncds.monitor.core.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dataspace.syncds.monitor.R
import com.dataspace.syncds.monitor.data.repository.MonitorRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class AlertsCheckWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: MonitorRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val alerts = runCatching { repository.fetchAlertsFeed() }.getOrNull() ?: return Result.success()
        val critical = alerts.filter { it.severity.equals("critical", ignoreCase = true) }
        if (critical.isEmpty()) return Result.success()

        val prefs = applicationContext.getSharedPreferences("alerts_seen", Context.MODE_PRIVATE)
        val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "تنبيهات Sync DS الحرجة", NotificationManager.IMPORTANCE_HIGH)
        mgr.createNotificationChannel(ch)

        critical.forEach { alert ->
            if (prefs.getBoolean(alert.id, false)) return@forEach
            val n = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(alert.title)
                .setContentText(alert.detail)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            runCatching { mgr.notify(alert.id.hashCode(), n) }
            prefs.edit().putBoolean(alert.id, true).apply()
        }
        return Result.success()
    }

    companion object {
        private const val CHANNEL_ID = "syncds_critical_alerts"
        private const val WORK_NAME = "syncds_alerts_check"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val req = PeriodicWorkRequestBuilder<AlertsCheckWorker>(1, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }
    }
}
