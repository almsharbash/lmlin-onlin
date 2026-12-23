package com.lmline.app

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalConversationDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(conversation: LocalConversationEntity): Long

    @Query("SELECT * FROM local_conversations WHERE ownerScopeId = :scopeId ORDER BY updatedAt DESC, title COLLATE NOCASE ASC")
    fun observeAll(scopeId: String = LocalDataScope.DEVICE_LOCAL): Flow<List<LocalConversationEntity>>

    @Query("SELECT * FROM local_conversations WHERE id = :conversationId AND ownerScopeId = :scopeId LIMIT 1")
    suspend fun findById(conversationId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): LocalConversationEntity?

    @Query("SELECT COUNT(*) FROM local_contacts WHERE ownerScopeId = :scopeId AND id IN (:contactIds)")
    suspend fun countExistingContacts(contactIds: List<String>, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMembers(members: List<LocalConversationMemberEntity>)

    @Transaction
    suspend fun createGroup(conversation: LocalConversationEntity, members: List<LocalConversationMemberEntity>, scopeId: String = LocalDataScope.DEVICE_LOCAL): Boolean {
        if (members.isEmpty() || conversation.ownerScopeId != scopeId || members.any { it.ownerScopeId != scopeId }) return false
        val ids = members.map { it.contactId }.distinct()
        if (ids.size != members.size || countExistingContacts(ids, scopeId) != ids.size) return false
        if (insert(conversation) == -1L) return false
        insertMembers(members)
        return true
    }

    @Query("""
        SELECT local_contacts.* FROM local_contacts
        INNER JOIN local_conversation_members ON local_contacts.id = local_conversation_members.contactId
        WHERE local_conversation_members.conversationId = :conversationId
          AND local_conversation_members.ownerScopeId = :scopeId
          AND local_contacts.ownerScopeId = :scopeId
        ORDER BY local_contacts.displayName COLLATE NOCASE ASC
    """)
    fun observeGroupContacts(conversationId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): Flow<List<LocalContactEntity>>

    @Query("""
        SELECT local_conversations.id FROM local_conversations
        INNER JOIN local_conversation_members ON local_conversations.id = local_conversation_members.conversationId
        WHERE local_conversations.ownerScopeId = :scopeId AND local_conversation_members.ownerScopeId = :scopeId
          AND local_conversations.type = 'DIRECT' AND local_conversation_members.contactId = :contactId
        ORDER BY local_conversations.createdAt ASC LIMIT 1
    """)
    suspend fun findDirectConversationId(contactId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): String?

    @Transaction
    suspend fun getOrCreateDirectConversation(conversation: LocalConversationEntity, member: LocalConversationMemberEntity, scopeId: String = LocalDataScope.DEVICE_LOCAL): String? {
        if (conversation.ownerScopeId != scopeId || member.ownerScopeId != scopeId) return null
        if (countContact(member.contactId, scopeId) != 1) return null
        findDirectConversationId(member.contactId, scopeId)?.let { return it }
        if (conversation.type != "DIRECT" || conversation.id != member.conversationId) return null
        if (insert(conversation) == -1L) return null
        insertMember(member)
        return conversation.id
    }

    @Query("SELECT type FROM local_conversations WHERE id = :conversationId AND ownerScopeId = :scopeId LIMIT 1")
    suspend fun conversationType(conversationId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): String?

    @Query("SELECT COUNT(*) FROM local_contacts WHERE id = :contactId AND ownerScopeId = :scopeId")
    suspend fun countContact(contactId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Query("SELECT COUNT(*) FROM local_conversation_members WHERE conversationId = :conversationId AND contactId = :contactId AND ownerScopeId = :scopeId")
    suspend fun countMembership(conversationId: String, contactId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMember(member: LocalConversationMemberEntity)

    @Transaction
    suspend fun addGroupMember(conversationId: String, contactId: String, addedAt: Long, scopeId: String = LocalDataScope.DEVICE_LOCAL): Boolean {
        if (conversationType(conversationId, scopeId) != "GROUP") return false
        if (countContact(contactId, scopeId) != 1 || countMembership(conversationId, contactId, scopeId) != 0) return false
        insertMember(LocalConversationMemberEntity(conversationId, contactId, ownerScopeId = scopeId, addedAt = addedAt))
        return true
    }

    @Query("DELETE FROM local_conversation_members WHERE conversationId = :conversationId AND contactId = :contactId AND ownerScopeId = :scopeId")
    suspend fun deleteMember(conversationId: String, contactId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Transaction
    suspend fun removeGroupMember(conversationId: String, contactId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): Boolean {
        if (conversationType(conversationId, scopeId) != "GROUP") return false
        return deleteMember(conversationId, contactId, scopeId) == 1
    }

    @Query("UPDATE local_conversations SET title = :title, updatedAt = :updatedAt WHERE id = :conversationId AND ownerScopeId = :scopeId")
    suspend fun rename(conversationId: String, title: String, updatedAt: Long, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Query("DELETE FROM local_messages WHERE chatId = :conversationId AND ownerScopeId = :scopeId")
    suspend fun deleteMessagesForConversation(conversationId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Query("DELETE FROM local_conversations WHERE id = :conversationId AND ownerScopeId = :scopeId")
    suspend fun deleteById(conversationId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int

    @Transaction
    suspend fun deleteConversation(conversationId: String, scopeId: String = LocalDataScope.DEVICE_LOCAL): Int {
        deleteMessagesForConversation(conversationId, scopeId)
        return deleteById(conversationId, scopeId)
    }
}
