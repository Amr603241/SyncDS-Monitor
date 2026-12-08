package com.dataspace.syncds.monitor.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dataspace.syncds.monitor.core.datastore.MonitorPreferences
import com.dataspace.syncds.monitor.data.local.AlertHistoryDao
import com.dataspace.syncds.monitor.data.local.AlertHistoryEntity
import com.dataspace.syncds.monitor.data.local.ServerProfileDao
import com.dataspace.syncds.monitor.data.remote.SyncDsApiFactory
import com.dataspace.syncds.monitor.domain.usecase.DetectedFleetAlert
import com.dataspace.syncds.monitor.domain.usecase.EvaluateFleetAlertsUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class FleetMonitorWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val serverDao: ServerProfileDao,
    private val alertDao: AlertHistoryDao,
    private val apiFactory: SyncDsApiFactory,
    private val preferences: MonitorPreferences,
    private val evaluateAlerts: EvaluateFleetAlertsUseCase,
    private val notificationHelper: NotificationHelper,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val servers = serverDao.getAllOnce()
        if (servers.isEmpty()) return Result.success()

        val settings = preferences.settings.value
        for (srv in servers) {
            runCatching {
                val api = apiFactory.create(srv.baseUrl, serverId = srv.id)
                val fleet = api.getFleetSummary()
                val health = api.getHealthScore()

                val detected = evaluateAlerts(
                    previousOfflineCount = srv.lastOfflineCount,
                    previousHealthScore = srv.lastHealthScore,
                    previousConflictCount = srv.lastConflictCount,
                    currentFleet = fleet,
                    currentHealth = health,
                ).filter { alert -> isAlertEnabled(alert, settings.notifyOfflineDevices, settings.notifyConflicts, settings.notifyHealthDrop) }

                val now = System.currentTimeMillis()
                for (alert in detected) {
                    alertDao.insert(
                        AlertHistoryEntity(
                            serverId = srv.id,
                            alertType = alert.alertType,
                            title = alert.title,
                            message = alert.message,
                            createdAtMs = now,
                        ),
                    )
                    notificationHelper.showAlert(
                        alertType = alert.alertType,
                        serverName = srv.name,
                        title = alert.title,
                        message = alert.message,
                    )
                }

                serverDao.upsert(
                    srv.copy(
                        lastHealthScore = health.score,
                        lastOfflineCount = fleet.disconnectedCount,
                        lastConflictCount = fleet.conflictCount,
                        lastSyncedAtMs = now,
                    ),
                )
            }
        }
        return Result.success()
    }

    companion object {
        fun isAlertEnabled(
            alert: DetectedFleetAlert,
            notifyOffline: Boolean,
            notifyConflicts: Boolean,
            notifyHealth: Boolean,
        ): Boolean = when (alert.alertType) {
            "OFFLINE_DEVICE" -> notifyOffline
            "NEW_CONFLICT" -> notifyConflicts
            "HEALTH_DROP" -> notifyHealth
            else -> true
        }
    }
}
