package com.dataspace.syncds.monitor

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import java.io.File
import javax.inject.Inject

@HiltAndroidApp
class SyncDsMonitorApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val msg = Log.getStackTraceString(throwable).take(4000)
                File(filesDir, "crash_last.txt").writeText("${thread.name}: $msg")
            }
            prev?.uncaughtException(thread, throwable)
        }
        runCatching { com.dataspace.syncds.monitor.core.worker.AlertsCheckWorker.schedule(this) }
    }
}
