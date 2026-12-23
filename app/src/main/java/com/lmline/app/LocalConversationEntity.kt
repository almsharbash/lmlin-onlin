package com.lmline.app

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "local_conversations", indices = [Index("ownerScopeId")])
data class LocalConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val type: String = "DIRECT",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val ownerScopeId: String = LocalDataScope.DEVICE_LOCAL
)
