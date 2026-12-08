package com.dataspace.syncds.monitor.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [ServerProfileEntity::class, AlertHistoryEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class MonitorDatabase : RoomDatabase() {
    abstract fun serverProfileDao(): ServerProfileDao
    abstract fun alertHistoryDao(): AlertHistoryDao
}
