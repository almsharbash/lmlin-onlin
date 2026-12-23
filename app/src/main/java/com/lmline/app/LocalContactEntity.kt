package com.lmline.app

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "local_contacts",
    indices = [Index(value = ["displayName"]), Index(value = ["ownerScopeId"])]
)
data class LocalContactEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val phoneNumber: String? = null,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val ownerScopeId: String = LocalDataScope.DEVICE_LOCAL
)
