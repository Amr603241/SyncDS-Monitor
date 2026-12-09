package com.dataspace.syncds.monitor.di

import android.content.Context
import androidx.room.Room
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
        isLenient = true
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): MonitorDatabase =
        Room.databaseBuilder(context, MonitorDatabase::class.java, "syncds_monitor_v2.db")
            .addMigrations(
                MonitorDatabase.MIGRATION_1_2,
                MonitorDatabase.MIGRATION_2_3,
                MonitorDatabase.MIGRATION_3_4,
                MonitorDatabase.MIGRATION_4_5,
            )
            .build()

    @Provides
    fun provideServerDao(db: MonitorDatabase): ServerProfileDao = db.serverDao()
}
