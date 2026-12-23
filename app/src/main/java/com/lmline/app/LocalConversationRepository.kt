package com.lmline.app

import kotlinx.coroutines.flow.Flow
import java.util.UUID

interface LocalConversationRepository {
    fun observeConversations(): Flow<List<LocalConversationEntity>>
    suspend fun createConversation(title: String, type: String = "DIRECT"): String
    suspend fun openDirectConversation(contactId: String, title: String): String
    suspend fun renameConversation(conversationId: String, title: String)
    suspend fun createGroup(title: String, contactIds: List<String>): String
    fun observeGroupContacts(conversationId: String): Flow<List<LocalContactEntity>>
    suspend fun addGroupMember(conversationId: String, contactId: String)
    suspend fun removeGroupMember(conversationId: String, contactId: String)
    suspend fun deleteConversation(conversationId: String)
}

class RoomLocalConversationRepository(
    private val dao: LocalConversationDao,
    private val scopeProvider: LocalDataScopeProvider = DeviceLocalDataScopeProvider
) : LocalConversationRepository {
    private val scopeId: String get() = scopeProvider.currentScopeId().also { require(it.isNotBlank()) }

    override fun observeConversations(): Flow<List<LocalConversationEntity>> = dao.observeAll(scopeId)

    override suspend fun createConversation(title: String, type: String): String {
        val normalizedTitle = title.trim()
        require(normalizedTitle.isNotEmpty()) { "Conversation title must not be blank" }
        require(normalizedTitle.length <= 60) { "Conversation title is too long" }
        val normalizedType = type.trim().uppercase()
        require(normalizedType == "DIRECT" || normalizedType == "GROUP") { "Conversation type must be DIRECT or GROUP" }
        val now = System.currentTimeMillis()
        val id = "chat_${UUID.randomUUID()}"
        check(dao.insert(LocalConversationEntity(id, normalizedTitle, normalizedType, now, now, scopeId)) != -1L) {
            "Could not create conversation"
        }
        return id
    }

    override suspend fun openDirectConversation(contactId: String, title: String): String {
        require(contactId.isNotBlank()) { "Contact ID must not be blank" }
        val normalizedTitle = title.trim()
        require(normalizedTitle.isNotEmpty()) { "Conversation title must not be blank" }
        require(normalizedTitle.length <= 60) { "Conversation title is too long" }
        val now = System.currentTimeMillis()
        val id = "chat_${UUID.randomUUID()}"
        val scope = scopeId
        val conversation = LocalConversationEntity(id, normalizedTitle, "DIRECT", now, now, scope)
        val member = LocalConversationMemberEntity(id, contactId, ownerScopeId = scope, addedAt = now)
        return dao.getOrCreateDirectConversation(conversation, member, scope)
            ?: error("Contact does not exist or direct conversation could not be created")
    }

    override fun observeGroupContacts(conversationId: String): Flow<List<LocalContactEntity>> =
        dao.observeGroupContacts(conversationId, scopeId)

    override suspend fun addGroupMember(conversationId: String, contactId: String) {
        require(conversationId.isNotBlank() && contactId.isNotBlank())
        check(dao.addGroupMember(conversationId, contactId, System.currentTimeMillis(), scopeId)) {
            "Conversation is not a group, contact is missing, or contact is already a member"
        }
    }

    override suspend fun removeGroupMember(conversationId: String, contactId: String) {
        require(conversationId.isNotBlank() && contactId.isNotBlank())
        check(dao.removeGroupMember(conversationId, contactId, scopeId)) {
            "Conversation is not a group or member does not exist"
        }
    }

    override suspend fun createGroup(title: String, contactIds: List<String>): String {
        val normalizedTitle = title.trim()
        require(normalizedTitle.isNotEmpty()) { "Group title must not be blank" }
        require(normalizedTitle.length <= 60) { "Group title is too long" }
        val ids = contactIds.distinct()
        require(ids.isNotEmpty() && ids.all { it.isNotBlank() }) { "Select valid contacts" }
        val now = System.currentTimeMillis()
        val id = "chat_${UUID.randomUUID()}"
        val scope = scopeId
        val members = ids.map { LocalConversationMemberEntity(id, it, ownerScopeId = scope, addedAt = now) }
        val created = dao.createGroup(LocalConversationEntity(id, normalizedTitle, "GROUP", now, now, scope), members, scope)
        check(created) { "One or more selected contacts no longer exist in this data scope" }
        return id
    }

    override suspend fun deleteConversation(conversationId: String) {
        require(conversationId.isNotBlank())
        check(dao.deleteConversation(conversationId, scopeId) == 1) { "Conversation does not exist" }
    }

    override suspend fun renameConversation(conversationId: String, title: String) {
        require(conversationId.isNotBlank())
        val normalizedTitle = title.trim()
        require(normalizedTitle.isNotEmpty() && normalizedTitle.length <= 60)
        check(dao.rename(conversationId, normalizedTitle, System.currentTimeMillis(), scopeId) == 1) {
            "Conversation does not exist"
        }
    }
}
