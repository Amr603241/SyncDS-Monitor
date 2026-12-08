package com.dataspace.syncds.monitor.domain.usecase

import com.dataspace.syncds.monitor.data.remote.FleetSummaryDto
import com.dataspace.syncds.monitor.data.remote.HealthScoreDto
import javax.inject.Inject

data class DetectedFleetAlert(
    val alertType: String,
    val title: String,
    val message: String,
)

class EvaluateFleetAlertsUseCase @Inject constructor() {

    operator fun invoke(
        previousOfflineCount: Int,
        previousHealthScore: Int,
        previousConflictCount: Int,
        currentFleet: FleetSummaryDto,
        currentHealth: HealthScoreDto,
        healthThreshold: Int = 75,
    ): List<DetectedFleetAlert> {
        val alerts = mutableListOf<DetectedFleetAlert>()

        val offlineDevices = currentFleet.devices.filter { !it.connected && !it.paused }
        val currentOffline = maxOf(currentFleet.disconnectedCount, offlineDevices.size)
        if (currentOffline > previousOfflineCount && currentOffline > 0) {
            val names = offlineDevices.take(3).joinToString(", ") { it.name.ifBlank { it.deviceID.take(7) } }
            alerts += DetectedFleetAlert(
                alertType = "OFFLINE_DEVICE",
                title = "Offline Devices Detected ($currentOffline)",
                message = if (names.isNotBlank()) "Disconnected peers: $names" else "$currentOffline peer(s) went offline.",
            )
        }

        if (currentHealth.score < healthThreshold && previousHealthScore >= healthThreshold) {
            alerts += DetectedFleetAlert(
                alertType = "HEALTH_DROP",
                title = "Sync Health Dropped (${currentHealth.score}%)",
                message = currentHealth.warnings.firstOrNull()?.title ?: "Health score fell below $healthThreshold%.",
            )
        }

        if (currentFleet.conflictCount > previousConflictCount && currentFleet.conflictCount > 0) {
            alerts += DetectedFleetAlert(
                alertType = "NEW_CONFLICT",
                title = "File Conflicts Detected (${currentFleet.conflictCount})",
                message = "${currentFleet.conflictCount} unresolved .sync-conflict file(s) need review.",
            )
        }

        return alerts
    }
}
