package com.lmline.app

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalMessageDao {
    @Insert
    suspend fun insert(message: LocalMessageEntity): Long

    @Query("SELECT * FROM local_messages WHERE id = :messageId AND ownerScopeId = :scopeId LIMIT 1")
    suspend fun findById(messageId: Long, scopeId: String = LocalDataScope.DEVICE_LOCAL): LocalMessageEntity?

    @Query("SELECT * FROM local_messages WHERE chatId = :chatId AND ownerScopeId = :scopeId ORDER BY createdAt ASC, id ASC")
    fun observeForChat(chatId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): Flow<List<LocalMessageEntity>>

    @Query("""
        SELECT * FROM local_messages
         WHERE chatId = :chatId AND ownerScopeId = :scopeId
           AND deliveryState = 'LOCAL_ONLY' AND attachmentUri IS NULL AND text != ''
         ORDER BY createdAt ASC, id ASC
    """)
    suspend fun getPendingTextMessages(chatId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): List<LocalMessageEntity>

    @Query("""
        UPDATE local_messages SET deliveryState = 'SENT'
         WHERE id = :messageId AND ownerScopeId = :scopeId AND deliveryState = 'LOCAL_ONLY'
    """)
    suspend fun markSent(messageId: Long, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Query("UPDATE local_messages SET isPinned = :pinned WHERE id = :messageId AND ownerScopeId = :scopeId")
    suspend fun setPinned(messageId: Long, pinned: Boolean, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Query("UPDATE local_messages SET text = :text, editedAt = :editedAt WHERE id = :messageId AND ownerScopeId = :scopeId")
    suspend fun editText(messageId: Long, text: String, editedAt: Long, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Query("DELETE FROM local_messages WHERE id = :messageId AND ownerScopeId = :scopeId")
    suspend fun deleteMessage(messageId: Long, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Query("DELETE FROM local_messages WHERE chatId = :chatId AND ownerScopeId = :scopeId")
    suspend fun deleteForChat(chatId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL)
}
