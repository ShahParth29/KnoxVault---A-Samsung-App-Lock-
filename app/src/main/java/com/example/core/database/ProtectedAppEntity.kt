package com.example.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "protected_apps")
data class ProtectedAppEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val protectionStatus: String,
    val environmentType: String,
    val addedAtMillis: Long,
    val lastLaunchedAtMillis: Long? = null
)
