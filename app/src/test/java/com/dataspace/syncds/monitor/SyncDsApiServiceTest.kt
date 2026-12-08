package com.dataspace.syncds.monitor

import com.dataspace.syncds.monitor.core.network.OkHttpClientFactory
import com.dataspace.syncds.monitor.data.remote.SyncDsApiService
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

class SyncDsApiServiceTest {

    private lateinit var server: MockWebServer
    private lateinit var api: SyncDsApiService

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val client = OkHttpClientFactory().create(
            apiKeyProvider = { "secret-syncds-key" },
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
    fun `getFleetSummary sends X-API-Key and parses offline devices`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "lanCount": 1,
                  "wanCount": 0,
                  "relayCount": 1,
                  "disconnectedCount": 1,
                  "conflictCount": 2,
                  "overallCompletionPct": 88.5,
                  "devices": [
                    { "deviceID": "AAA111", "name": "NAS-01", "connected": true, "linkClass": "lan", "completionPct": 100.0 },
                    { "deviceID": "BBB222", "name": "Laptop-Work", "connected": false, "linkClass": "disconnected", "completionPct": 65.0 }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val fleet = api.getFleetSummary()
        val recorded = server.takeRequest()
        assertEquals("secret-syncds-key", recorded.getHeader("X-API-Key"))
        assertEquals(1, fleet.disconnectedCount)
        assertEquals(2, fleet.conflictCount)
        assertEquals(2, fleet.devices.size)
        assertTrue(fleet.devices[0].connected)
        assertFalse(fleet.devices[1].connected)
    }

    @Test
    fun `getHealthScore parses warnings and autoFixableCount`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "score": 68,
                  "autoFixableCount": 2,
                  "warnings": [
                    { "id": "w1", "category": "connectivity", "severity": "warning", "title": "Relay active", "autoFixable": true }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val health = api.getHealthScore()
        assertEquals(68, health.score)
        assertEquals(2, health.autoFixableCount)
        assertEquals("Relay active", health.warnings.first().title)
    }

    @Test
    fun `normalizeBaseUrl adds http for LAN IPs and https for domains`() {
        assertEquals(
            "http://192.168.1.50:8384",
            com.dataspace.syncds.monitor.data.remote.SyncDsApiFactory.normalizeBaseUrl("192.168.1.50"),
        )
        assertEquals(
            "http://10.0.0.5:8384",
            com.dataspace.syncds.monitor.data.remote.SyncDsApiFactory.normalizeBaseUrl("10.0.0.5:8384"),
        )
        assertEquals(
            "https://sync.example.com",
            com.dataspace.syncds.monitor.data.remote.SyncDsApiFactory.normalizeBaseUrl("sync.example.com/"),
        )
    }

    @Test
    fun `app update version comparison detects newer semver releases`() {
        val cls = com.dataspace.syncds.monitor.core.update.AppUpdateManager
        assertEquals(true, cls.isNewerVersion("v1.1.0", "1.0.0"))
        assertEquals(false, cls.isNewerVersion("v1.1.0", "1.1.0"))
        assertEquals(false, cls.isNewerVersion("v1.0.9", "1.1.0"))
    }

    @Test
    fun `postSendNote and postDiagnosticsAutoFix hit expected endpoints`() = kotlinx.coroutines.runBlocking {
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"ok":true}"""))
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"ok":true}"""))

        api.postSendNote(
            com.dataspace.syncds.monitor.data.remote.SendNoteRequestDto(
                deviceID = "DEV-123",
                message = "Urgent sync ping",
                urgent = true,
            ),
        )
        val req1 = server.takeRequest()
        assertEquals("/rest/syncds/notes/send", req1.path)

        api.postDiagnosticsAutoFix()
        val req2 = server.takeRequest()
        assertEquals("/rest/syncds/diagnostics/auto-fix", req2.path)
    }

    @Test
    fun `postMonitorPair exchanges 6-digit PIN for full pairing bundle`() = kotlinx.coroutines.runBlocking {
        server.enqueue(
            okhttp3.mockwebserver.MockResponse().setBody(
                """{"lanUrl":"https://192.168.1.10:8384","wanUrl":"https://sync.example.com","apiKey":"secret-key-123","tlsCertSha256":"AABBCC","deviceName":"MyPC","deviceID":"DEV-ABC"}""",
            ),
        )
        val resp = api.postMonitorPair(com.dataspace.syncds.monitor.data.remote.MonitorPairRequestDto(pin = "138820"))
        assertEquals("https://192.168.1.10:8384", resp.lanUrl)
        assertEquals("https://sync.example.com", resp.wanUrl)
        assertEquals("secret-key-123", resp.apiKey)
        assertEquals("AABBCC", resp.tlsCertSha256)
        assertEquals("MyPC", resp.deviceName)
        val req = server.takeRequest()
        assertEquals("/rest/noauth/monitor/pair", req.path)
    }

    @Test
    fun `selectApkAsset prefers signed non-empty APK`() {
        val assets = listOf(
            com.dataspace.syncds.monitor.core.update.GithubAssetDto("app-unsigned.apk", "https://ex/u.apk", 1024L),
            com.dataspace.syncds.monitor.core.update.GithubAssetDto("Sync-DS-Monitor-v1.1.1.apk", "https://ex/s.apk", 5_000_000L),
        )
        val picked = com.dataspace.syncds.monitor.core.update.AppUpdateManager.selectApkAsset(assets)
        assertEquals("Sync-DS-Monitor-v1.1.1.apk", picked?.name)
    }

    @Test
    fun `browse, share link, pause folder, and restart endpoints work`() = kotlinx.coroutines.runBlocking {
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""[{"name":"docs","type":"directory","size":0}]"""))
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"token":"abc","urlPath":"/rest/noauth/share/abc","passwordProtected":true}"""))
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{}"""))
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{}"""))

        val entries = api.getDbBrowse("default", "", 1)
        assertEquals(1, entries.size)
        assertEquals("directory", entries.first().type)
        assertEquals("/rest/db/browse?folder=default&prefix=&levels=1", server.takeRequest().path)

        val share = api.postCreateShareLink(
            com.dataspace.syncds.monitor.data.remote.ShareLinkRequestDto("default", "a.txt", 30, "pw"),
        )
        assertEquals(true, share.passwordProtected)
        assertEquals("/rest/syncds/share/link", server.takeRequest().path)

        api.patchFolderPaused("default", mapOf("paused" to true))
        assertEquals("/rest/config/folders/default", server.takeRequest().path)

        api.postSystemRestart()
        assertEquals("/rest/system/restart", server.takeRequest().path)
    }

    @Test
    fun `parseInvitePayload decodes STINV1 and syncds deep links with LAN and WAN`() {
        val rawJson = """{"lanUrl":"http://192.168.1.5:8384","wanUrl":"https://node.trycloudflare.com","apiKey":"k123","tlsCertSha256":"AABB","deviceName":"PC1"}"""
        val b64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(rawJson.toByteArray(Charsets.UTF_8))
        val stinv = com.dataspace.syncds.monitor.ui.screens.onboarding.ServerSetupViewModel.parseInvitePayload("STINV1:$b64")
        assertEquals("http://192.168.1.5:8384", stinv?.lanUrl)
        assertEquals("https://node.trycloudflare.com", stinv?.wanUrl)
        assertEquals("k123", stinv?.apiKey)
        assertEquals("AABB", stinv?.certSha256)
        assertEquals("PC1", stinv?.name)

        val deep = com.dataspace.syncds.monitor.ui.screens.onboarding.ServerSetupViewModel.parseInvitePayload(
            "syncds://pair?url=http%3A%2F%2F192.168.1.5%3A8384&fallback=https%3A%2F%2Fnode.trycloudflare.com&key=k123&name=PC1",
        )
        assertEquals("http://192.168.1.5:8384", deep?.lanUrl)
        assertEquals("https://node.trycloudflare.com", deep?.wanUrl)
        assertEquals("k123", deep?.apiKey)

        val qrJson = com.dataspace.syncds.monitor.ui.screens.onboarding.ServerSetupViewModel.parseInvitePayload(
            """{"url":"https://10.0.0.2:8384","fallbackUrl":"https://wan.ex","apiKey":"k999","tlsCertSha256":"DEAD","name":"NAS"}""",
        )
        assertEquals("https://10.0.0.2:8384", qrJson?.lanUrl)
        assertEquals("https://wan.ex", qrJson?.wanUrl)
        assertEquals("k999", qrJson?.apiKey)
        assertEquals("DEAD", qrJson?.certSha256)
    }
}
