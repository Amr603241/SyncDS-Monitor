package com.dataspace.syncds.monitor.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.dataspace.syncds.monitor.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val body: String = "",
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
data class GitHubAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
    val size: Long = 0,
)

data class AppUpdateInfo(
    val latestVersion: String,
    val currentVersion: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val releaseNotes: String,
    val releasePageUrl: String,
)

@Singleton
class AppUpdater private constructor(
    private val context: Context?,
    private val json: Json,
    @Suppress("unused") private val testOnly: Boolean,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        json: Json,
    ) : this(context as Context?, json, false)
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun checkLatestUpdate(
        releasesApiUrl: String = RELEASES_LATEST_URL,
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): AppUpdateInfo? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(releasesApiUrl)
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("GitHub API returned ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val release = json.decodeFromString<GitHubReleaseDto>(body)
            val apkAsset = release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                ?: return@withContext null
            if (!isNewerVersion(release.tagName, currentVersion)) {
                return@withContext null
            }
            AppUpdateInfo(
                latestVersion = release.tagName.removePrefix("v"),
                currentVersion = currentVersion,
                apkUrl = apkAsset.downloadUrl,
                apkSizeBytes = apkAsset.size,
                releaseNotes = release.body,
                releasePageUrl = release.htmlUrl,
            )
        }
    }

    suspend fun downloadAndPrepareApk(
        apkUrl: String,
        onProgress: (Float) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        val ctx = requireNotNull(context) { "Android Context required for APK download" }
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val tmpFile = File(dir, "Sync-DS-Monitor-update.apk.tmp")
        val finalFile = File(dir, "Sync-DS-Monitor-update.apk")

        val req = Request.Builder().url(apkUrl).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("APK download failed (${resp.code})")
            val body = resp.body ?: throw IOException("Empty APK response")
            val total = body.contentLength()
            body.byteStream().use { input ->
                tmpFile.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        if (total > 0) {
                            onProgress((downloaded.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                    output.flush()
                }
            }
        }
        if (finalFile.exists()) finalFile.delete()
        if (!tmpFile.renameTo(finalFile)) {
            throw IOException("Failed to finalize downloaded APK")
        }
        if (!isValidApkFile(finalFile, minBytes = 64_000L)) {
            finalFile.delete()
            throw IOException("حزمة التحديث غير صالحة أو غير مكتملة")
        }
        onProgress(1f)
        finalFile
    }

    fun openReleaseInBrowser(releasePageUrl: String) {
        val ctx = requireNotNull(context) { "Android Context required to open browser" }
        val url = releasePageUrl.ifBlank { "https://github.com/Amr603241/SyncDS-Monitor/releases/latest" }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    }

    fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context?.packageManager?.canRequestPackageInstalls() == true
        } else {
            true
        }

    fun launchInstall(apkFile: File): Boolean {
        val ctx = requireNotNull(context) { "Android Context required for APK install" }
        if (!canInstallPackages()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${ctx.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
            }
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(intent)
        return true
    }

    companion object {
        const val RELEASES_LATEST_URL = "https://api.github.com/repos/Amr603241/SyncDS-Monitor/releases/latest"

        fun forTest(json: Json): AppUpdater = AppUpdater(context = null, json = json, testOnly = true)

        fun isValidApkFile(file: File, minBytes: Long = 64_000L): Boolean {
            if (!file.exists() || file.length() < minBytes) return false
            return runCatching {
                file.inputStream().use { input ->
                    val hdr = ByteArray(4)
                    val read = input.read(hdr)
                    read == 4 && hdr[0] == 0x50.toByte() && hdr[1] == 0x4B.toByte() &&
                        hdr[2] == 0x03.toByte() && hdr[3] == 0x04.toByte()
                }
            }.getOrDefault(false)
        }

        fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
            val latest = parseParts(latestTag)
            val current = parseParts(currentVersion)
            val max = maxOf(latest.size, current.size)
            for (i in 0 until max) {
                val l = latest.getOrElse(i) { 0 }
                val c = current.getOrElse(i) { 0 }
                if (l != c) return l > c
            }
            return false
        }

        private fun parseParts(tag: String): List<Int> =
            tag.trim().removePrefix("v").substringBefore("-")
                .split(".")
                .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }
}
