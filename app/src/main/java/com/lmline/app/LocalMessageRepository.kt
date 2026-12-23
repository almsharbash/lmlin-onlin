package com.lmline.app

import kotlinx.coroutines.flow.Flow
import java.util.UUID

interface LocalMessageRepository {
    fun observeMessages(chatId: String): Flow<List<LocalMessageEntity>>
    suspend fun saveText(chatId: String, text: String, replyToMessageId: Long? = null): Long
    suspend fun saveAttachment(chatId: String, uri: String): Long
    suspend fun forwardMessage(messageId: Long, targetChatId: String): Long
    suspend fun pendingTextMessages(chatId: String): List<LocalMessageEntity>
    suspend fun markSent(messageId: Long): Boolean
    suspend fun setPinned(messageId: Long, pinned: Boolean)
    suspend fun editText(messageId: Long, text: String)
    suspend fun deleteMessage(messageId: Long)
    suspend fun deleteConversationMessages(chatId: String)
}

class RoomLocalMessageRepository(
    private val dao: LocalMessageDao,
    private val scopeProvider: LocalDataScopeProvider = DeviceLocalDataScopeProvider
) : LocalMessageRepository {
    private val scopeId: String get() = scopeProvider.currentScopeId().also { require(it.isNotBlank()) }

    override fun observeMessages(chatId: String): Flow<List<LocalMessageEntity>> =
        dao.observeForChat(chatId, scopeId)

    override suspend fun saveText(chatId: String, text: String, replyToMessageId: Long?): Long {
        require(chatId.isNotBlank()) { "Conversation ID must not be blank" }
        val normalized = text.trim()
        require(normalized.isNotEmpty()) { "Message text must not be blank" }
        val scope = scopeId
        if (replyToMessageId != null) {
            require(dao.findById(replyToMessageId, scope)?.chatId == chatId) {
                "Reply target must belong to the same conversation"
            }
        }
        return dao.insert(LocalMessageEntity(chatId = chatId, text = normalized, replyToMessageId = replyToMessageId, ownerScopeId = scope))
    }

    override suspend fun saveAttachment(chatId: String, uri: String): Long {
        require(chatId.isNotBlank()) { "Conversation ID must not be blank" }
        require(uri.isNotBlank()) { "Attachment URI must not be blank" }
        return dao.insert(LocalMessageEntity(chatId = chatId, text = "", attachmentUri = uri, ownerScopeId = scopeId))
    }

    override suspend fun forwardMessage(messageId: Long, targetChatId: String): Long {
        require(targetChatId.isNotBlank()) { "Target conversation must not be blank" }
        val scope = scopeId
        val source = requireNotNull(dao.findById(messageId, scope)) { "Message does not exist" }
        require(targetChatId != source.chatId) { "Target conversation must differ from source" }
        return dao.insert(source.copy(id = 0, chatId = targetChatId, createdAt = System.currentTimeMillis(),
            deliveryState = "LOCAL_ONLY", clientMessageId = UUID.randomUUID().toString(),
            replyToMessageId = null, forwardedFromMessageId = source.id, isPinned = false, editedAt = null,
            ownerScopeId = scope))
    }

    override suspend fun pendingTextMessages(chatId: String): List<LocalMessageEntity> =
        dao.getPendingTextMessages(chatId, scopeId)

    override suspend fun markSent(messageId: Long): Boolean = dao.markSent(messageId, scopeId) == 1

    override suspend fun setPinned(messageId: Long, pinned: Boolean) {
        require(dao.setPinned(messageId, pinned, scopeId) == 1) { "Message does not exist" }
    }

    override suspend fun editText(messageId: Long, text: String) {
        val normalized = text.trim()
        require(normalized.isNotEmpty()) { "Message text must not be blank" }
        val scope = scopeId
        val message = requireNotNull(dao.findById(messageId, scope)) { "Message does not exist" }
        require(message.attachmentUri == null) { "Attachment messages cannot be edited as text" }
        require(message.deliveryState == "LOCAL_ONLY") { "Only local unsent messages can be edited" }
        require(dao.editText(messageId, normalized, System.currentTimeMillis(), scope) == 1)
    }

    override suspend fun deleteMessage(messageId: Long) {
        require(dao.deleteMessage(messageId, scopeId) == 1) { "Message does not exist" }
    }

    override suspend fun deleteConversationMessages(chatId: String) {
        dao.deleteForChat(chatId, scopeId)
    }
}
