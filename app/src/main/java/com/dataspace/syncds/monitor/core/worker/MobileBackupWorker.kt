package com.dataspace.syncds.monitor.core.worker

import android.content.Context
import android.os.Environment
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.dataspace.syncds.monitor.data.repository.MonitorRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.util.concurrent.TimeUnit

@HiltWorker
class MobileBackupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: MonitorRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val sourceRaw = inputData.getString(KEY_SOURCE_DIR) ?: "DCIM/Camera"
        val sourceDirs = sourceRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("DCIM/Camera") }
        val targetFolderId = inputData.getString(KEY_TARGET_FOLDER) ?: return Result.failure()
        val cleanupAfterUpload = inputData.getBoolean(KEY_CLEANUP_AFTER_UPLOAD, false)
        val treeUris = inputData.getString(KEY_TREE_URI).orEmpty()
            .split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val prefs = applicationContext.getSharedPreferences("mobile_backup_uploaded", Context.MODE_PRIVATE)
        var uploadedCount = 0

        for (treeUriStr in treeUris) {
            val treeUri = runCatching { android.net.Uri.parse(treeUriStr) }.getOrNull() ?: continue
            val dir = androidx.documentfile.provider.DocumentFile.fromTreeUri(applicationContext, treeUri) ?: continue
            if (!dir.isDirectory) continue
            val sorted = dir.listFiles()
                .filter { it.isFile && !(it.name ?: "").startsWith(".") }
                .sortedBy { it.lastModified() }
                .take(50)
            for (doc in sorted) {
                val name = doc.name ?: continue
                val stamp = "${doc.length()}_${doc.lastModified()}"
                val key = "${targetFolderId}_saf_$name"
                if (prefs.getString(key, null) == stamp) continue
                val ok = repository.uploadFromUri(targetFolderId, "MobileBackup/$name", doc.uri).isSuccess
                if (ok) {
                    prefs.edit().putString(key, stamp).apply()
                    uploadedCount++
                    if (cleanupAfterUpload) {
                        val confirmed = runCatching { repository.remoteFileExists(targetFolderId, "MobileBackup/$name") }.getOrDefault(false)
                        if (confirmed) {
                            runCatching { doc.delete() }
                        }
                    }
                }
            }
        }
        if (treeUris.isNotEmpty()) {
            prefs.edit().putLong("last_run_ms", System.currentTimeMillis()).putInt("last_run_count", uploadedCount).apply()
            return Result.success()
        }

        val root = Environment.getExternalStorageDirectory()
        for (sourceKey in sourceDirs) {
            val srcDir = File(root, sourceKey)
            if (!srcDir.exists() || !srcDir.isDirectory) continue
            val files = srcDir.walkTopDown()
                .filter { it.isFile && !it.name.startsWith(".") }
                .sortedBy { it.lastModified() }
                .take(50)
                .toList()

            for (file in files) {
                val rel = file.relativeTo(srcDir).invariantSeparatorsPath
                val stamp = "${file.length()}_${file.lastModified()}"
                val key = "${targetFolderId}_$sourceKey/$rel"
                if (prefs.getString(key, null) == stamp) continue
                val ok = runCatching {
                    repository.uploadLocalFile(targetFolderId, "MobileBackup/$sourceKey/$rel", file)
                }.isSuccess
                if (ok) {
                    prefs.edit().putString(key, stamp).apply()
                    uploadedCount++
                    if (cleanupAfterUpload) {
                        val confirmed = runCatching { repository.remoteFileExists(targetFolderId, "MobileBackup/$sourceKey/$rel") }.getOrDefault(false)
                        if (confirmed) {
                            runCatching { file.delete() }
                        }
                    }
                }
            }
        }
        prefs.edit().putLong("last_run_ms", System.currentTimeMillis()).putInt("last_run_count", uploadedCount).apply()
        return Result.success()
    }

    companion object {
        const val KEY_SOURCE_DIR = "source_dir"
        const val KEY_TARGET_FOLDER = "target_folder"
        const val KEY_TREE_URI = "tree_uri"
        const val KEY_CLEANUP_AFTER_UPLOAD = "cleanup_after_upload"
        private const val WORK_NAME = "syncds_mobile_backup"

        fun schedule(
            context: Context,
            sourceDir: String,
            targetFolderId: String,
            wifiOnly: Boolean,
            treeUri: String = "",
            cleanupAfterUpload: Boolean = false,
        ) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val req = PeriodicWorkRequestBuilder<MobileBackupWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInputData(
                    workDataOf(
                        KEY_SOURCE_DIR to sourceDir,
                        KEY_TARGET_FOLDER to targetFolderId,
                        KEY_TREE_URI to treeUri,
                        KEY_CLEANUP_AFTER_UPLOAD to cleanupAfterUpload,
                    ),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
