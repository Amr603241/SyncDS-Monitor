package com.dataspace.syncds.monitor.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "server_profiles")
data class ServerProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val fallbackUrl: String = "",
    val isActive: Boolean = false,
    val lastHealthScore: Int = 100,
    val lastOfflineCount: Int = 0,
    val lastConflictCount: Int = 0,
    val lastSyncedAtMs: Long = 0L,
)

@Entity(tableName = "alert_history")
data class AlertHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: String,
    val alertType: String, // OFFLINE_DEVICE, HEALTH_DROP, NEW_CONFLICT
    val title: String,
    val message: String,
    val createdAtMs: Long,
    val acknowledged: Boolean = false,
)
