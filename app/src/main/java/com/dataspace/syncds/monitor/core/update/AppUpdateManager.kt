package com.dataspace.syncds.monitor.core.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.dataspace.syncds.monitor.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

@Serializable
data class GithubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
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
    val downloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val updateAvailable: Boolean = false,
    val latestVersion: String = "",
    val releaseNotes: String = "",
    val apkDownloadUrl: String = "",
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

    private val _state = MutableStateFlow(AppUpdateState())
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    suspend fun checkForUpdates() = withContext(Dispatchers.IO) {
        _state.value = _state.value.copy(checking = true, error = null)
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/Amr603241/SyncDS-Monitor/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val rel = json.decodeFromString<GithubReleaseDto>(body)
                val apkAsset = rel.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                val newer = isNewerVersion(rel.tagName, BuildConfig.VERSION_NAME) && apkAsset != null
                _state.value = _state.value.copy(
                    checking = false,
                    updateAvailable = newer,
                    latestVersion = rel.tagName,
                    releaseNotes = rel.body,
                    apkDownloadUrl = apkAsset?.downloadUrl.orEmpty(),
                )
            }
        }.onFailure { err ->
            _state.value = _state.value.copy(checking = false, error = err.message)
        }
    }

    suspend fun downloadAndInstall() = withContext(Dispatchers.IO) {
        val url = _state.value.apkDownloadUrl
        if (url.isBlank()) return@withContext
        _state.value = _state.value.copy(downloading = true, downloadProgress = 0f, error = null)
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(updatesDir, "syncds-monitor-update.apk")
            val req = Request.Builder().url(url).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Download failed: HTTP ${resp.code}")
                val body = resp.body ?: error("Empty APK body")
                val total = body.contentLength().coerceAtLeast(1L)
                body.byteStream().use { input ->
                    apkFile.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            copied += read
                            _state.value = _state.value.copy(
                                downloadProgress = (copied.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                            )
                        }
                    }
                }
            }
            _state.value = _state.value.copy(downloading = false, downloadProgress = 1f)
            val uri = FileProvider.getUriForFile(
                context,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                apkFile,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        }.onFailure { err ->
            _state.value = _state.value.copy(downloading = false, error = err.message)
        }
    }

    companion object {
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
