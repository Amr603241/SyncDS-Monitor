package com.dataspace.syncds.monitor

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.dataspace.syncds.monitor.core.datastore.MonitorPreferences
import com.dataspace.syncds.monitor.worker.MonitorWorkScheduler
import com.dataspace.syncds.monitor.worker.NotificationHelper
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class SyncDsMonitorApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var notificationHelper: NotificationHelper
    @Inject lateinit var workScheduler: MonitorWorkScheduler
    @Inject lateinit var preferences: MonitorPreferences

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        runCatching { notificationHelper.ensureChannels() }
        runCatching { workScheduler.schedule(preferences.settings.value.pollIntervalMinutes) }
    }
}
