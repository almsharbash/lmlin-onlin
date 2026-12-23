package com.lmline.app

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Binds a device-local conversation to a server conversation only after
 * the authenticated server has returned its real conversation UUID.
 *
 * One local conversation has at most one binding. Deleting the local
 * conversation automatically removes this mapping.
 */
@Entity(
    tableName = "remote_conversation_bindings",
    foreignKeys = [
        ForeignKey(
            entity = LocalConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["localConversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["remoteConversationId"], unique = true),
        Index(value = ["ownerUserId"])
    ]
)
data class RemoteConversationBindingEntity(
    @PrimaryKey val localConversationId: String,
    val remoteConversationId: String,
    val ownerUserId: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
