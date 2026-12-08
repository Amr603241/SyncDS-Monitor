package com.dataspace.syncds.monitor.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerProfileDao {
    @Query("SELECT * FROM server_profiles ORDER BY isActive DESC, name ASC")
    fun observeAll(): Flow<List<ServerProfileEntity>>

    @Query("SELECT * FROM server_profiles WHERE isActive = 1 LIMIT 1")
    suspend fun getActive(): ServerProfileEntity?

    @Query("SELECT * FROM server_profiles")
    suspend fun getAllOnce(): List<ServerProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ServerProfileEntity)

    @Query("UPDATE server_profiles SET isActive = (id = :activeId)")
    suspend fun setActive(activeId: String)

    @Query("DELETE FROM server_profiles WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AlertHistoryDao {
    @Query("SELECT * FROM alert_history ORDER BY createdAtMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<AlertHistoryEntity>>

    @Insert
    suspend fun insert(entity: AlertHistoryEntity)

    @Query("UPDATE alert_history SET acknowledged = 1")
    suspend fun acknowledgeAll()
}
