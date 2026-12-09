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
        assertTrue(AppUpdater.isNewerVersion("v2.3.0", "2.2.0"))
        assertTrue(AppUpdater.isNewerVersion("v2.0.1", "2.0.0"))
        assertFalse(AppUpdater.isNewerVersion("v2.3.0", "2.3.0"))
        assertFalse(AppUpdater.isNewerVersion("v1.2.4", "2.3.0"))
    }

    @Test
    fun `isValidApkFile checks ZIP magic bytes and minimum size`() {
        val dir = kotlin.io.path.createTempDirectory("apktest").toFile()
        try {
            val bad = java.io.File(dir, "bad.apk").apply { writeBytes(ByteArray(128) { 0x00 }) }
            assertFalse(AppUpdater.isValidApkFile(bad, minBytes = 64))

            val good = java.io.File(dir, "good.apk").apply {
                val bytes = ByteArray(128) { 0x11 }
                bytes[0] = 0x50
                bytes[1] = 0x4B
                bytes[2] = 0x03
                bytes[3] = 0x04
                writeBytes(bytes)
            }
            assertTrue(AppUpdater.isValidApkFile(good, minBytes = 64))
        } finally {
            dir.deleteRecursively()
        }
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

    @Test
    fun `resumes partial download using HTTP Range 206`() = runTest {
        val dir = kotlin.io.path.createTempDirectory("resumetest").toFile()
        val server = MockWebServer()
        try {
            val partFile = java.io.File(dir, "Sync-DS-Monitor-v2.5.0.apk.part")
            val firstHalf = ByteArray(40) { 0x11 }.apply {
                this[0] = 0x50
                this[1] = 0x4B
                this[2] = 0x03
                this[3] = 0x04
            }
            partFile.writeBytes(firstHalf)

            val secondHalf = ByteArray(40) { 0x22 }
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setBody(okio.Buffer().write(secondHalf)),
            )
            server.start()

            val updater = AppUpdater.forTest(Json { ignoreUnknownKeys = true })
            val finalApk = updater.downloadResumableApk(
                apkUrl = server.url("/Sync-DS-Monitor-v2.5.0.apk").toString(),
                versionTag = "v2.5.0",
                updatesDir = dir,
                minBytes = 64L,
            )

            val req = server.takeRequest()
            assertEquals("bytes=40-", req.getHeader("Range"))
            assertEquals(80L, finalApk.length())
            assertTrue(AppUpdater.isValidApkFile(finalApk, minBytes = 64L))
        } finally {
            server.shutdown()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `launchInstall, openReleaseInBrowser, and reportError are crash-safe without context`() {
        val dir = kotlin.io.path.createTempDirectory("updater-safe").toFile()
        try {
            val updater = AppUpdater.forTest(Json { ignoreUnknownKeys = true })
            val apk = java.io.File(dir, "Sync-DS-Monitor-v3.2.0.apk").apply { writeText("dummy") }

            assertFalse(updater.launchInstall(apk))
            assertFalse(updater.openReleaseInBrowser("https://github.com/Amr603241/SyncDS-Monitor/releases"))

            updater.reportError("Update failed safely")
            assertEquals("Update failed safely", updater.lastErrorFlow.value)
        } finally {
            dir.deleteRecursively()
        }
    }
}
