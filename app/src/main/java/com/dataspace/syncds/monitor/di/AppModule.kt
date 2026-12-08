package com.dataspace.syncds.monitor.di

import android.content.Context
import androidx.room.Room
import com.dataspace.syncds.monitor.data.local.AlertHistoryDao
import com.dataspace.syncds.monitor.data.local.MonitorDatabase
import com.dataspace.syncds.monitor.data.local.ServerProfileDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    @Provides
    @Singleton
    fun provideMonitorDatabase(@ApplicationContext context: Context): MonitorDatabase =
        Room.databaseBuilder(context, MonitorDatabase::class.java, "syncds_monitor.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideServerProfileDao(db: MonitorDatabase): ServerProfileDao = db.serverProfileDao()

    @Provides
    fun provideAlertHistoryDao(db: MonitorDatabase): AlertHistoryDao = db.alertHistoryDao()
}
