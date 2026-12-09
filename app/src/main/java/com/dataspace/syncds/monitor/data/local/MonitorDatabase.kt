package com.dataspace.syncds.monitor.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "server_profiles")
data class ServerProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val lanUrl: String,
    val wanUrl: String = "",
    val wanUrls: String = "",
    val macAddress: String = "",
    val lanNetworkKey: String = "",
    val updatedAt: Long = 0L,
    val isActive: Boolean = false,
    val backupTreeUri: String = "",
    val lastBackupMs: Long = 0L,
) {
    fun allWanUrls(): List<String> =
        (listOf(wanUrl) + wanUrls.split(","))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
}

@Dao
interface ServerProfileDao {
    @Query("SELECT * FROM server_profiles ORDER BY isActive DESC, name ASC")
    fun observeAll(): Flow<List<ServerProfileEntity>>

    @Query("SELECT * FROM server_profiles ORDER BY isActive DESC, name ASC")
    suspend fun getAll(): List<ServerProfileEntity>

    @Query("SELECT * FROM server_profiles WHERE isActive = 1 LIMIT 1")
    fun observeActive(): Flow<ServerProfileEntity?>

    @Query("SELECT * FROM server_profiles WHERE isActive = 1 LIMIT 1")
    suspend fun getActive(): ServerProfileEntity?

    @Query("SELECT * FROM server_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ServerProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ServerProfileEntity)

    @Query("UPDATE server_profiles SET isActive = 0")
    suspend fun clearActive()

    @Query("UPDATE server_profiles SET isActive = 1 WHERE id = :id")
    suspend fun markActive(id: String)

    @Transaction
    suspend fun setActive(id: String) {
        clearActive()
        markActive(id)
    }

    @Query("DELETE FROM server_profiles WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(entities = [ServerProfileEntity::class], version = 5, exportSchema = false)
abstract class MonitorDatabase : RoomDatabase() {
    abstract fun serverDao(): ServerProfileDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                runCatching { db.execSQL("ALTER TABLE server_profiles ADD COLUMN macAddress TEXT NOT NULL DEFAULT ''") }
                runCatching { db.execSQL("ALTER TABLE server_profiles ADD COLUMN lanNetworkKey TEXT NOT NULL DEFAULT ''") }
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                runCatching { db.execSQL("ALTER TABLE server_profiles ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0") }
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                runCatching { db.execSQL("ALTER TABLE server_profiles ADD COLUMN wanUrls TEXT NOT NULL DEFAULT ''") }
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE server_profiles ADD COLUMN backupTreeUri TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE server_profiles ADD COLUMN lastBackupMs INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
