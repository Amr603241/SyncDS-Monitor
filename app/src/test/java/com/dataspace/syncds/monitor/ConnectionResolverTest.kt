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
            val resolver = ConnectionResolver.forTest(VaultStorage.inMemoryForTest(), Json { ignoreUnknownKeys = true })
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

    @Test
    fun `buildWolPacket creates valid 102-byte magic packet`() {
        val pkt = ConnectionResolver.buildWolPacket("AA:BB:CC:DD:EE:FF")!!
        assertEquals(102, pkt.size)
        for (i in 0 until 6) assertEquals(0xFF.toByte(), pkt[i])
        assertEquals(0xAA.toByte(), pkt[6])
        assertEquals(0xFF.toByte(), pkt[101])
    }

    @Test
    fun `raceConnect succeeds via second WAN URL when first WAN URL fails`() = runTest {
        val deadWan = MockWebServer().apply { start() }
        val deadUrl = deadWan.url("/").toString().trimEnd('/')
        deadWan.shutdown()

        val liveWan = MockWebServer()
        liveWan.enqueue(MockResponse().setResponseCode(200).setBody("""{"myID":"NODE-CHAIN","uptime":99}"""))
        liveWan.start()
        try {
            val resolver = ConnectionResolver.forTest(VaultStorage.inMemoryForTest(), Json { ignoreUnknownKeys = true })
            val res = resolver.raceConnect(
                lanUrl = "",
                wanUrl = deadUrl,
                apiKey = "k",
                pinnedFingerprint = null,
                extraWanUrls = listOf(liveWan.url("/").toString().trimEnd('/')),
            ) { svc, _ -> svc.getSystemStatus() }
            assertEquals("NODE-CHAIN", res.value.myID)
            assertEquals(PathKind.WAN, res.pathKind)
        } finally {
            liveWan.shutdown()
        }
    }

    @Test
    fun `probeEndpoint reports reachable 401 and refused cleanly`() = runTest {
        val srv = MockWebServer()
        srv.enqueue(MockResponse().setResponseCode(200).setBody("""{"myID":"OK"}"""))
        srv.enqueue(MockResponse().setResponseCode(401))
        srv.start()
        val url = srv.url("/").toString().trimEnd('/')
        val resolver = ConnectionResolver.forTest(VaultStorage.inMemoryForTest(), Json { ignoreUnknownKeys = true })
        try {
            val okRes = resolver.probeEndpoint(url, "k")
            org.junit.Assert.assertTrue(okRes.reachable)

            val unauthRes = resolver.probeEndpoint(url, "bad")
            org.junit.Assert.assertFalse(unauthRes.reachable)
            org.junit.Assert.assertTrue(unauthRes.detail.contains("401"))
        } finally {
            srv.shutdown()
        }
    }
}
