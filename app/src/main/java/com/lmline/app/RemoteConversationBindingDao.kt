package com.lmline.app

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import java.util.UUID

@Dao
interface RemoteConversationBindingDao {
    @Query("SELECT * FROM remote_conversation_bindings WHERE localConversationId = :localConversationId LIMIT 1")
    suspend fun findByLocalConversationId(localConversationId: String): RemoteConversationBindingEntity?

    @Query("SELECT * FROM remote_conversation_bindings WHERE remoteConversationId = :remoteConversationId LIMIT 1")
    suspend fun findByRemoteConversationId(remoteConversationId: String): RemoteConversationBindingEntity?

    @Query("SELECT * FROM local_conversations WHERE id = :localConversationId LIMIT 1")
    suspend fun findLocalConversation(localConversationId: String): LocalConversationEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(binding: RemoteConversationBindingEntity): Long

    @Transaction
    suspend fun bindIfUnclaimed(binding: RemoteConversationBindingEntity): Boolean {
        val existingLocal = findByLocalConversationId(binding.localConversationId)
        if (existingLocal != null) {
            return existingLocal.remoteConversationId == binding.remoteConversationId &&
                existingLocal.ownerUserId == binding.ownerUserId
        }
        if (findByRemoteConversationId(binding.remoteConversationId) != null) return false
        return insert(binding) != -1L
    }

    @Query("SELECT * FROM remote_conversation_bindings WHERE localConversationId = :localConversationId AND ownerUserId = :ownerUserId LIMIT 1")
    suspend fun findForOwner(localConversationId: String, ownerUserId: String): RemoteConversationBindingEntity?

    @Query("DELETE FROM remote_conversation_bindings WHERE localConversationId = :localConversationId AND ownerUserId = :ownerUserId")
    suspend fun deleteForOwner(localConversationId: String, ownerUserId: String): Int
}

/**
 * Validates identity and conversation identifiers before persisting a binding.
 * No synthetic user IDs, remote IDs, or access tokens are generated here.
 */
class RoomRemoteConversationBindingRepository(
    private val dao: RemoteConversationBindingDao
) {
    private val uuidPattern = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")

    suspend fun bind(
        localConversationId: String,
        remoteConversationId: String,
        ownerUserId: String
    ): Boolean {
        require(localConversationId.isNotBlank()) { "Local conversation ID must not be blank" }
        require(uuidPattern.matches(remoteConversationId)) { "Remote conversation ID must be a UUID" }
        require(uuidPattern.matches(ownerUserId)) { "Authenticated owner ID must be a UUID" }
        require(dao.findLocalConversation(localConversationId) != null) {
            "Local conversation does not exist"
        }
        val now = System.currentTimeMillis()
        return dao.bindIfUnclaimed(
            RemoteConversationBindingEntity(
                localConversationId = localConversationId,
                remoteConversationId = UUID.fromString(remoteConversationId).toString(),
                ownerUserId = UUID.fromString(ownerUserId).toString(),
                createdAt = now,
                updatedAt = now
            )
        )
    }

    suspend fun findForOwner(
        localConversationId: String,
        ownerUserId: String
    ): RemoteConversationBindingEntity? {
        require(uuidPattern.matches(ownerUserId)) { "Authenticated owner ID must be a UUID" }
        return dao.findForOwner(localConversationId, UUID.fromString(ownerUserId).toString())
    }

    suspend fun unbind(
        localConversationId: String,
        ownerUserId: String
    ): Boolean {
        require(uuidPattern.matches(ownerUserId)) { "Authenticated owner ID must be a UUID" }
        return dao.deleteForOwner(localConversationId, UUID.fromString(ownerUserId).toString()) == 1
    }
}
