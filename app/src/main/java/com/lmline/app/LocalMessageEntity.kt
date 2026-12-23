package com.lmline.app

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "local_messages",
    indices = [Index(value = ["chatId", "createdAt"]), Index(value = ["ownerScopeId", "chatId", "createdAt"])]
)
data class LocalMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatId: String,
    val text: String,
    val attachmentUri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val deliveryState: String = "LOCAL_ONLY",
    @ColumnInfo(defaultValue = "''") val clientMessageId: String = UUID.randomUUID().toString(),
    val replyToMessageId: Long? = null,
    val forwardedFromMessageId: Long? = null,
    val isPinned: Boolean = false,
    val editedAt: Long? = null,
    val ownerScopeId: String = LocalDataScope.DEVICE_LOCAL
)
