package com.dataspace.syncds.monitor

import com.dataspace.syncds.monitor.core.update.AppUpdater
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun `semver comparison detects newer releases accurately`() {
        assertTrue(AppUpdater.isNewerVersion("v2.0.0", "1.2.4"))
        assertTrue(AppUpdater.isNewerVersion("v2.0.1", "2.0.0"))
        assertFalse(AppUpdater.isNewerVersion("v2.0.0", "2.0.0"))
        assertFalse(AppUpdater.isNewerVersion("v1.2.4", "2.0.0"))
    }

    @Test
    fun `checks GitHub release API and extracts APK asset`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v2.0.0",
                      "html_url": "https://github.com/Amr603241/SyncDS-Monitor/releases/tag/v2.0.0",
                      "body": "Clean rewrite v2.0.0",
                      "assets": [
                        {
                          "name": "Sync-DS-Monitor-v2.0.0.apk",
                          "browser_download_url": "https://example.com/Sync-DS-Monitor-v2.0.0.apk",
                          "size": 123456
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
        )
        server.start()
        try {
            val updater = AppUpdater.forTest(Json { ignoreUnknownKeys = true })

            val newer = updater.checkLatestUpdate(
                releasesApiUrl = server.url("/releases/latest").toString(),
                currentVersion = "1.2.4",
            )
            assertNotNull(newer)
            assertEquals("2.0.0", newer!!.latestVersion)
            assertEquals("https://example.com/Sync-DS-Monitor-v2.0.0.apk", newer.apkUrl)

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"tag_name":"v2.0.0","assets":[{"name":"Sync-DS-Monitor-v2.0.0.apk","browser_download_url":"https://example.com/a.apk","size":10}]}"""),
            )
            val same = updater.checkLatestUpdate(
                releasesApiUrl = server.url("/releases/latest").toString(),
                currentVersion = "2.0.0",
            )
            assertNull(same)
        } finally {
            server.shutdown()
        }
    }
}
