package com.dataspace.syncds.monitor

import com.dataspace.syncds.monitor.data.remote.FleetDeviceDto
import com.dataspace.syncds.monitor.data.remote.FleetSummaryDto
import com.dataspace.syncds.monitor.data.remote.HealthScoreDto
import com.dataspace.syncds.monitor.data.remote.HealthWarningDto
import com.dataspace.syncds.monitor.domain.usecase.EvaluateFleetAlertsUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EvaluateFleetAlertsUseCaseTest {

    private val useCase = EvaluateFleetAlertsUseCase()

    @Test
    fun `detects offline device and health score drop`() {
        val fleet = FleetSummaryDto(
            disconnectedCount = 1,
            conflictCount = 1,
            devices = listOf(
                FleetDeviceDto(deviceID = "DEV-1", name = "Office-PC", connected = false, paused = false),
            ),
        )
        val health = HealthScoreDto(
            score = 62,
            warnings = listOf(HealthWarningDto(title = "Peer disconnected")),
        )

        val alerts = useCase(
            previousOfflineCount = 0,
            previousHealthScore = 95,
            previousConflictCount = 0,
            currentFleet = fleet,
            currentHealth = health,
        )

        assertEquals(3, alerts.size)
        assertTrue(alerts.any { it.alertType == "OFFLINE_DEVICE" && it.message.contains("Office-PC") })
        assertTrue(alerts.any { it.alertType == "HEALTH_DROP" })
        assertTrue(alerts.any { it.alertType == "NEW_CONFLICT" })
    }

    @Test
    fun `emits no alerts when counts do not worsen`() {
        val fleet = FleetSummaryDto(disconnectedCount = 1, conflictCount = 0)
        val health = HealthScoreDto(score = 92)

        val alerts = useCase(
            previousOfflineCount = 1,
            previousHealthScore = 90,
            previousConflictCount = 0,
            currentFleet = fleet,
            currentHealth = health,
        )

        assertTrue(alerts.isEmpty())
    }
}
