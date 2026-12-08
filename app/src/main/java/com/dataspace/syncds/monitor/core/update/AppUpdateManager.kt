package com.dataspace.syncds.monitor.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.dataspace.syncds.monitor.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

@Serializable
data class GithubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GithubAssetDto> = emptyList(),
)

@Serializable
data class GithubAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
    val size: Long = 0L,
)

data class AppUpdateState(
    val checking: Boolean = false,
    val checkedOnce: Boolean = false,
    val downloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val updateAvailable: Boolean = false,
    val latestVersion: String = "",
    val releaseNotes: String = "",
    val apkDownloadUrl: String = "",
    val apkSizeBytes: Long = 0L,
    val downloadedApkReady: Boolean = false,
    val needsInstallPermission: Boolean = false,
    val error: String? = null,
)

@Singleton
class AppUpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val json: Json,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val opMutex = Mutex()
    private val _state = MutableStateFlow(AppUpdateState())
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private fun apkFile(): File = File(File(context.cacheDir, "updates").apply { mkdirs() }, "syncds-monitor-update.apk")

    fun canInstallPackages(): Boolean = runCatching {
        context.packageManager.canRequestPackageInstalls()
    }.getOrDefault(true)

    fun openInstallPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun installDownloadedApk() {
        val file = apkFile()
        if (!file.exists()) {
            _state.value = _state.value.copy(downloadedApkReady = false, error = "APK file not found; please re-download.")
            return
        }
        if (!canInstallPackages()) {
            _state.value = _state.value.copy(downloadedApkReady = true, needsInstallPermission = true)
            openInstallPermissionSettings()
            return
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            file,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        _state.value = _state.value.copy(needsInstallPermission = false)
        context.startActivity(installIntent)
    }

    suspend fun checkForUpdates() = opMutex.withLock {
        withContext(Dispatchers.IO) {
            _state.value = _state.value.copy(checking = true, error = null)
            runCatching {
                val req = Request.Builder()
                    .url("https://api.github.com/repos/Amr603241/SyncDS-Monitor/releases/latest")
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "SyncDS-Monitor/${BuildConfig.VERSION_NAME}")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val rel = json.decodeFromString<GithubReleaseDto>(body)
                    val apkAsset = selectApkAsset(rel.assets)
                    val newer = !rel.draft && !rel.prerelease &&
                        isNewerVersion(rel.tagName, BuildConfig.VERSION_NAME) &&
                        apkAsset != null
                    if (!newer) {
                        runCatching {
                            apkFile().delete()
                            File(apkFile().parentFile, "syncds-monitor-update.apk.tmp").delete()
                        }
                    }
                    _state.value = _state.value.copy(
                        checking = false,
                        checkedOnce = true,
                        updateAvailable = newer,
                        latestVersion = rel.tagName,
                        releaseNotes = rel.body,
                        apkDownloadUrl = apkAsset?.downloadUrl.orEmpty(),
                        apkSizeBytes = apkAsset?.size ?: 0L,
                        downloadedApkReady = newer && apkFile().exists(),
                    )
                }
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    checking = false,
                    checkedOnce = true,
                    error = err.localizedMessage ?: "Failed to check updates",
                )
            }
        }
    }

    suspend fun downloadAndInstall() = opMutex.withLock {
        if (_state.value.downloadedApkReady && apkFile().exists()) {
            installDownloadedApk()
            return@withLock
        }
        val url = _state.value.apkDownloadUrl
        if (url.isBlank()) return@withLock
        withContext(Dispatchers.IO) {
            _state.value = _state.value.copy(downloading = true, downloadProgress = 0f, error = null)
            val target = apkFile()
            val tmpFile = File(target.parentFile, "syncds-monitor-update.apk.tmp")
            runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "SyncDS-Monitor/${BuildConfig.VERSION_NAME}")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Download failed: HTTP ${resp.code}")
                    val body = resp.body ?: error("Empty APK body")
                    val contentLen = body.contentLength()
                    val total = (if (contentLen > 0L) contentLen else _state.value.apkSizeBytes).coerceAtLeast(1L)
                    body.byteStream().use { input ->
                        tmpFile.outputStream().use { out ->
                            val buf = ByteArray(16 * 1024)
                            var copied = 0L
                            var lastPct = -1
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                copied += read
                                val pctFloat = (copied.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                val pctInt = (pctFloat * 100).toInt()
                                if (pctInt != lastPct) {
                                    lastPct = pctInt
                                    _state.value = _state.value.copy(downloadProgress = pctFloat)
                                }
                            }
                        }
                    }
                }
                if (target.exists()) target.delete()
                if (!tmpFile.renameTo(target)) {
                    tmpFile.copyTo(target, overwrite = true)
                    tmpFile.delete()
                }
                _state.value = _state.value.copy(
                    downloading = false,
                    downloadProgress = 1f,
                    downloadedApkReady = true,
                )
                installDownloadedApk()
            }.onFailure { err ->
                runCatching { tmpFile.delete() }
                _state.value = _state.value.copy(
                    downloading = false,
                    error = err.localizedMessage ?: "Download failed",
                )
            }
        }
    }

    companion object {
        fun selectApkAsset(assets: List<GithubAssetDto>): GithubAssetDto? {
            val valid = assets.filter {
                it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank() && it.size > 0L
            }
            return valid.firstOrNull { !it.name.contains("unsigned", ignoreCase = true) }
                ?: assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank() }
        }

        fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
            val parse = { s: String ->
                s.trim().removePrefix("v").removePrefix("V")
                    .substringBefore("-")
                    .split(".")
                    .map { it.toIntOrNull() ?: 0 }
            }
            val a = parse(latestTag)
            val b = parse(currentVersion)
            val maxLen = maxOf(a.size, b.size)
            for (i in 0 until maxLen) {
                val av = a.getOrElse(i) { 0 }
                val bv = b.getOrElse(i) { 0 }
                if (av > bv) return true
                if (av < bv) return false
            }
            return false
        }
    }
}
