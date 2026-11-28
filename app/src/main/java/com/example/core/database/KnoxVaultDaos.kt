package com.example.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ProtectedAppDao {
    @Query("SELECT * FROM protected_apps ORDER BY addedAtMillis DESC")
    fun observeProtectedApps(): Flow<List<ProtectedAppEntity>>

    @Query("SELECT packageName FROM protected_apps")
    suspend fun getAllProtectedPackageNames(): List<String>

    @Query("SELECT packageName FROM protected_apps")
    fun getAllProtectedPackageNamesSync(): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM protected_apps WHERE packageName = :packageName)")
    suspend fun isPackageProtected(packageName: String): Boolean

    @Query("SELECT * FROM protected_apps WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackageName(packageName: String): ProtectedAppEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ProtectedAppEntity)

    @Query("UPDATE protected_apps SET lastLaunchedAtMillis = :timestamp WHERE packageName = :packageName")
    suspend fun updateLastLaunched(packageName: String, timestamp: Long)

    @Query("UPDATE protected_apps SET protectionStatus = :status, environmentType = :environmentType WHERE packageName = :packageName")
    suspend fun updateStatus(packageName: String, status: String, environmentType: String)

    @Query("DELETE FROM protected_apps WHERE packageName = :packageName")
    suspend fun deleteByPackageName(packageName: String)

    @Query("DELETE FROM protected_apps")
    suspend fun deleteAll()
}

@Dao
interface SecurityAuditDao {
    @Query("SELECT * FROM security_audit_events ORDER BY timestampMillis DESC LIMIT 100")
    fun observeRecentEvents(): Flow<List<SecurityAuditEntity>>

    @Insert
    suspend fun insertEvent(event: SecurityAuditEntity)

    @Query("DELETE FROM security_audit_events WHERE id NOT IN (SELECT id FROM security_audit_events ORDER BY timestampMillis DESC LIMIT 200)")
    suspend fun pruneOldEvents()
}
