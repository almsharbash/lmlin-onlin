package com.lmline.app

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "local_conversation_members",
    primaryKeys = ["conversationId", "contactId", "ownerScopeId"],
    foreignKeys = [
        ForeignKey(entity = LocalConversationEntity::class, parentColumns = ["id"], childColumns = ["conversationId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = LocalContactEntity::class, parentColumns = ["id"], childColumns = ["contactId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("contactId"), Index("ownerScopeId")]
)
data class LocalConversationMemberEntity(
    val conversationId: String,
    val contactId: String,
    val ownerScopeId: String = LocalDataScope.DEVICE_LOCAL,
    val role: String = "MEMBER",
    val addedAt: Long = System.currentTimeMillis()
)
