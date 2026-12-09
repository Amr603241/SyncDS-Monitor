package com.dataspace.syncds.monitor.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import java.io.FileOutputStream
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
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _progressFlow = MutableStateFlow<Float?>(null)
    val progressFlow: StateFlow<Float?> = _progressFlow.asStateFlow()

    private val _lastErrorFlow = MutableStateFlow<String?>(null)
    val lastErrorFlow: StateFlow<String?> = _lastErrorFlow.asStateFlow()

    fun reportError(msg: String?) {
        _lastErrorFlow.value = msg
    }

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

    suspend fun downloadResumableApk(
        apkUrl: String,
        versionTag: String,
        updatesDir: File? = null,
        minBytes: Long = 64_000L,
        onProgress: (Float, Long, Long) -> Unit = { _, _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        val dir = updatesDir ?: File(
            requireNotNull(context) { "Android Context required for updates dir" }.cacheDir,
            "updates",
        )
        dir.mkdirs()
        val safeVer = versionTag.removePrefix("v").replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val partFile = File(dir, "Sync-DS-Monitor-v$safeVer.apk.part")
        val etagFile = File(dir, "Sync-DS-Monitor-v$safeVer.etag")
        val finalFile = File(dir, "Sync-DS-Monitor-v$safeVer.apk")

        val existing = if (partFile.exists()) partFile.length() else 0L
        val savedEtag = if (etagFile.exists()) etagFile.readText().trim() else ""

        val reqBuilder = Request.Builder().url(apkUrl)
        if (existing > 0L) {
            reqBuilder.header("Range", "bytes=$existing-")
            if (savedEtag.isNotBlank()) {
                reqBuilder.header("If-Range", savedEtag)
            }
        }

        _progressFlow.value = 0f
        try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                when (resp.code) {
                    206 -> {
                        val body = resp.body ?: throw IOException("Empty partial APK body")
                        val remainingLen = body.contentLength()
                        val total = if (remainingLen > 0) existing + remainingLen else -1L
                        streamToFile(body.byteStream(), partFile, append = true, startOffset = existing, total = total) { downloaded, tot ->
                            val pct = if (tot > 0) (downloaded.toFloat() / tot).coerceIn(0f, 1f) else 0f
                            _progressFlow.value = pct
                            onProgress(pct, downloaded, tot)
                        }
                    }
                    200 -> {
                        val validator = resp.header("ETag") ?: resp.header("Last-Modified") ?: ""
                        if (validator.isNotBlank()) etagFile.writeText(validator)
                        val body = resp.body ?: throw IOException("Empty APK response")
                        val total = body.contentLength()
                        streamToFile(body.byteStream(), partFile, append = false, startOffset = 0L, total = total) { downloaded, tot ->
                            val pct = if (tot > 0) (downloaded.toFloat() / tot).coerceIn(0f, 1f) else 0f
                            _progressFlow.value = pct
                            onProgress(pct, downloaded, tot)
                        }
                    }
                    416 -> {
                        // Server indicates our .part file already reaches EOF.
                    }
                    else -> throw IOException("APK download failed (${resp.code})")
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                throw IOException("Failed to finalize downloaded APK")
            }
            etagFile.delete()

            if (!isValidApkFile(finalFile, minBytes = minBytes) || !isPackageParseable(finalFile)) {
                finalFile.delete()
                throw IOException("حزمة التحديث غير صالحة أو غير مكتملة")
            }
            _progressFlow.value = 1f
            finalFile
        } finally {
            if (_progressFlow.value != 1f) {
                _progressFlow.value = null
            }
        }
    }

    private fun streamToFile(
        input: java.io.InputStream,
        target: File,
        append: Boolean,
        startOffset: Long,
        total: Long,
        onChunk: (Long, Long) -> Unit,
    ) {
        input.use { inStream ->
            FileOutputStream(target, append).use { out ->
                val buf = ByteArray(16 * 1024)
                var downloaded = startOffset
                while (true) {
                    val n = inStream.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    downloaded += n
                    onChunk(downloaded, total)
                }
                out.flush()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun isPackageParseable(file: File): Boolean {
        val ctx = context ?: return true
        return runCatching {
            ctx.packageManager.getPackageArchiveInfo(file.absolutePath, 0) != null
        }.getOrDefault(false)
    }

    fun openReleaseInBrowser(releasePageUrl: String): Boolean {
        val ctx = context ?: return false
        val url = releasePageUrl.ifBlank { "https://github.com/Amr603241/SyncDS-Monitor/releases/latest" }
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            true
        }.onFailure { err ->
            reportError(err.localizedMessage ?: "لا يوجد متصفح لفتح صفحة الإصدار")
        }.getOrDefault(false)
    }

    fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context?.packageManager?.canRequestPackageInstalls() == true }.getOrDefault(false)
        } else {
            true
        }

    fun verifyApkSignatureMatchesInstalled(ctx: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return true
        return runCatching {
            val pm = ctx.packageManager
            val installedPkg = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val apkPkg = pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
                ?: return false
            val installedSigs = installedPkg.signingInfo?.apkContentsSigners?.map {
                java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toList()
            }?.toSet().orEmpty()
            val apkSigs = apkPkg.signingInfo?.apkContentsSigners?.map {
                java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toList()
            }?.toSet().orEmpty()
            installedSigs.isNotEmpty() && apkSigs.any { it in installedSigs }
        }.getOrDefault(false)
    }

    fun launchInstall(apkFile: File): Boolean {
        val ctx = context ?: return false
        return runCatching {
            if (!verifyApkSignatureMatchesInstalled(ctx, apkFile)) {
                reportError("توقيع حزمة التحديث لا يطابق توقيع التطبيق المثبت")
                return@runCatching false
            }
            if (!canInstallPackages()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${ctx.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(intent)
                }
                return@runCatching false
            }
            val viaFileProvider = runCatching {
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.startActivity(intent)
                true
            }.getOrDefault(false)
            if (viaFileProvider) return@runCatching true
            installViaPackageSession(ctx, apkFile)
        }.onFailure { err ->
            reportError(err.localizedMessage ?: "تعذر تشغيل مثبّت الحزم")
        }.getOrDefault(false)
    }

    private fun installViaPackageSession(ctx: Context, apkFile: File): Boolean {
        val installer = ctx.packageManager.packageInstaller
        val params = android.content.pm.PackageInstaller.SessionParams(
            android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL,
        )
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apkFile.inputStream().use { input ->
                session.openWrite("base.apk", 0, apkFile.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            val callbackIntent = Intent(ctx, UpdateInstallReceiver::class.java)
            val pi = android.app.PendingIntent.getBroadcast(
                ctx,
                sessionId,
                callbackIntent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pi.intentSender)
        }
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
