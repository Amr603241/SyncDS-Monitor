package com.dataspace.syncds.monitor

import com.dataspace.syncds.monitor.core.network.ConnectionResolver
import com.dataspace.syncds.monitor.core.network.PathKind
import com.dataspace.syncds.monitor.core.security.VaultStorage
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionResolverTest {

    @Test
    fun `raceConnect fails over to reachable endpoint and sends X-API-Key`() = runTest {
        val wanServer = MockWebServer()
        wanServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"myID":"NODE-ABC","uptime":42}"""),
        )
        wanServer.start()
        try {
            val resolver = ConnectionResolver(VaultStorage.inMemoryForTest(), Json { ignoreUnknownKeys = true })
            val res = resolver.raceConnect(
                lanUrl = "http://0.0.0.0:8384",
                wanUrl = wanServer.url("/").toString().trimEnd('/'),
                apiKey = "my-secret-key",
                pinnedFingerprint = null,
            ) { svc, _ -> svc.getSystemStatus() }

            assertEquals("NODE-ABC", res.value.myID)
            assertEquals(PathKind.WAN, res.pathKind)
            val recorded = wanServer.takeRequest()
            assertEquals("my-secret-key", recorded.getHeader("X-API-Key"))
        } finally {
            wanServer.shutdown()
        }
    }
}
