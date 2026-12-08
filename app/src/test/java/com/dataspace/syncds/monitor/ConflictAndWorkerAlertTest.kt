package com.dataspace.syncds.monitor

import com.dataspace.syncds.monitor.core.network.OkHttpClientFactory
import com.dataspace.syncds.monitor.data.remote.ConflictResolveRequestDto
import com.dataspace.syncds.monitor.data.remote.SyncDsApiService
import com.dataspace.syncds.monitor.domain.usecase.DetectedFleetAlert
import com.dataspace.syncds.monitor.worker.FleetMonitorWorker
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class ConflictAndWorkerAlertTest {

    private lateinit var server: MockWebServer
    private lateinit var api: SyncDsApiService

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val client = OkHttpClientFactory().create(
            apiKeyProvider = { "test-api-key" },
            pinnedFingerprintProvider = { null },
        )
        api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(SyncDsApiService::class.java)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `postResolveConflict sends folderID, conflictPath, and strategy`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        api.postResolveConflict(
            ConflictResolveRequestDto(
                folderID = "docs-vault",
                conflictPath = "report.sync-conflict-20261208.pdf",
                strategy = "keep_original",
            ),
        )

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/rest/system/conflicts/resolve", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("docs-vault"))
        assertTrue(body.contains("keep_original"))
    }

    @Test
    fun `isAlertEnabled respects user notification preferences`() {
        val offlineAlert = DetectedFleetAlert("OFFLINE_DEVICE", "Offline", "Peer down")
        val conflictAlert = DetectedFleetAlert("NEW_CONFLICT", "Conflict", "1 file")
        val healthAlert = DetectedFleetAlert("HEALTH_DROP", "Health", "65%")

        assertFalse(FleetMonitorWorker.isAlertEnabled(offlineAlert, notifyOffline = false, notifyConflicts = true, notifyHealth = true))
        assertTrue(FleetMonitorWorker.isAlertEnabled(offlineAlert, notifyOffline = true, notifyConflicts = false, notifyHealth = false))
        assertFalse(FleetMonitorWorker.isAlertEnabled(conflictAlert, notifyOffline = true, notifyConflicts = false, notifyHealth = true))
        assertFalse(FleetMonitorWorker.isAlertEnabled(healthAlert, notifyOffline = true, notifyConflicts = true, notifyHealth = false))
    }
}
