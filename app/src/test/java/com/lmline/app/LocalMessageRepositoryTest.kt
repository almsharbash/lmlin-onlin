package com.lmline.app

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMessageRepositoryTest {
    private class FakeMessageDao : LocalMessageDao {
        private val state = MutableStateFlow<List<LocalMessageEntity>>(emptyList())
        private var nextId = 1L

        override suspend fun insert(message: LocalMessageEntity): Long {
            val id = nextId++
            state.value = state.value + message.copy(id = id)
            return id
        }

        override suspend fun findById(messageId: Long, scopeId: String): LocalMessageEntity? =
            state.value.firstOrNull { it.id == messageId && it.ownerScopeId == scopeId }

        override fun observeForChat(chatId: String, scopeId: String): Flow<List<LocalMessageEntity>> =
            state.map { messages -> messages.filter { it.chatId == chatId && it.ownerScopeId == scopeId } }

        override suspend fun getPendingTextMessages(chatId: String, scopeId: String): List<LocalMessageEntity> =
            state.value.filter {
                it.chatId == chatId && it.ownerScopeId == scopeId && it.deliveryState == "LOCAL_ONLY" &&
                    it.attachmentUri == null && it.text.isNotBlank()
            }

        override suspend fun markSent(messageId: Long, scopeId: String): Int {
            if (findById(messageId, scopeId)?.deliveryState != "LOCAL_ONLY") return 0
            state.value = state.value.map {
                if (it.id == messageId) it.copy(deliveryState = "SENT") else it
            }
            return 1
        }

        override suspend fun setPinned(messageId: Long, pinned: Boolean, scopeId: String): Int {
            if (findById(messageId, scopeId) == null) return 0
            state.value = state.value.map {
                if (it.id == messageId && it.ownerScopeId == scopeId) it.copy(isPinned = pinned) else it
            }
            return 1
        }

        override suspend fun editText(messageId: Long, text: String, editedAt: Long, scopeId: String): Int {
            if (findById(messageId, scopeId) == null) return 0
            state.value = state.value.map {
                if (it.id == messageId && it.ownerScopeId == scopeId) it.copy(text = text, editedAt = editedAt) else it
            }
            return 1
        }

        override suspend fun deleteMessage(messageId: Long, scopeId: String): Int {
            val before = state.value.size
            state.value = state.value.filterNot { it.id == messageId && it.ownerScopeId == scopeId }
            return before - state.value.size
        }

        override suspend fun deleteForChat(chatId: String, scopeId: String) {
            state.value = state.value.filterNot { it.chatId == chatId && it.ownerScopeId == scopeId }
        }

        fun allMessages(): List<LocalMessageEntity> = state.value
    }

    @Test
    fun saveTextTrimsTextAndMarksMessageLocalOnly() = runBlocking {
        val dao = FakeMessageDao()
        val repository = RoomLocalMessageRepository(dao)
        val id = repository.saveText("chat-1", "  مرحباً  ")
        assertEquals(1L, id)
        assertEquals("مرحباً", dao.allMessages().single().text)
        assertEquals("LOCAL_ONLY", dao.allMessages().single().deliveryState)
    }

    @Test
    fun saveTextRejectsBlankInput() = runBlocking {
        val repository = RoomLocalMessageRepository(FakeMessageDao())
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.saveText("chat-1", "   ") }
        }
        Unit
    }

    @Test
    fun saveTextRejectsBlankConversationId() = runBlocking {
        val dao = FakeMessageDao()
        val repository = RoomLocalMessageRepository(dao)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.saveText("  ", "message") }
        }
        assertTrue(dao.allMessages().isEmpty())
    }

    @Test
    fun saveAttachmentRejectsBlankConversationId() = runBlocking {
        val dao = FakeMessageDao()
        val repository = RoomLocalMessageRepository(dao)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.saveAttachment("", "content://media/image/7") }
        }
        assertTrue(dao.allMessages().isEmpty())
    }

    @Test
    fun saveAttachmentStoresUriWithoutClaimingDelivery() = runBlocking {
        val dao = FakeMessageDao()
        val repository = RoomLocalMessageRepository(dao)
        repository.saveAttachment("chat-1", "content://media/image/7")
        val saved = dao.allMessages().single()
        assertEquals("content://media/image/7", saved.attachmentUri)
        assertEquals("LOCAL_ONLY", saved.deliveryState)
    }

    @Test
    fun replyMustTargetMessageInSameConversation() = runBlocking {
        val dao = FakeMessageDao()
        val repository = RoomLocalMessageRepository(dao)
        val original = repository.saveText("chat-1", "original")
        val reply = repository.saveText("chat-1", "reply", original)
        assertEquals(original, dao.allMessages().first { it.id == reply }.replyToMessageId)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.saveText("chat-2", "invalid reply", original) }
        }
        Unit
    }

    @Test
    fun forwardCreatesLocalCopyAndKeepsSourceReferenceWithNewClientId() = runBlocking {
        val dao = FakeMessageDao()
        val repository = RoomLocalMessageRepository(dao)
        val original = repository.saveText("chat-1", "forward me")
        val sourceClientId = dao.findById(original)!!.clientMessageId
        val forwarded = repository.forwardMessage(original, "chat-2")
        val copy = dao.allMessages().first { it.id == forwarded }
        assertEquals("chat-2", copy.chatId)
        assertEquals("forward me", copy.text)
        assertEquals(original, copy.forwardedFromMessageId)
        assertEquals("LOCAL_ONLY", copy.deliveryState)
        assertFalse(copy.isPinned)
        assertNotEquals(sourceClientId, copy.clientMessageId)
    }

    @Test
    fun forwardingToSourceConversationIsRejected() = runBlocking {
        val repository = RoomLocalMessageRepository(FakeMessageDao())
        val original = repository.saveText("chat-1", "same chat")
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.forwardMessage(original, "chat-1") }
        }
        Unit
    }

    @Test
    fun pendingQueueContainsOnlyUnsentTextMessagesForThatChat() = runBlocking {
        val dao = FakeMessageDao()
        val repository = RoomLocalMessageRepository(dao)
        val pendingId = repository.saveText("chat-1", "pending")
        repository.saveAttachment("chat-1", "content://media/1")
        repository.saveText("chat-2", "other chat")
        assertEquals(listOf(pendingId), repository.pendingTextMessages("chat-1").map { it.id })
        assertTrue(repository.markSent(pendingId))
        assertTrue(repository.pendingTextMessages("chat-1").isEmpty())
    }

    @Test
    fun pinEditAndDeleteArePersisted() = runBlocking {
        val dao = FakeMessageDao()
        val repository = RoomLocalMessageRepository(dao)
        val id = repository.saveText("chat-1", "before")
        repository.setPinned(id, true)
        repository.editText(id, " after ")
        val updated = dao.allMessages().single()
        assertTrue(updated.isPinned)
        assertEquals("after", updated.text)
        assertNotNull(updated.editedAt)
        repository.deleteMessage(id)
        assertTrue(dao.allMessages().isEmpty())
    }

    @Test
    fun deleteConversationMessagesKeepsOtherChats() = runBlocking {
        val dao = FakeMessageDao()
        val repository = RoomLocalMessageRepository(dao)
        repository.saveText("chat-1", "one")
        repository.saveText("chat-2", "two")
        repository.deleteConversationMessages("chat-1")
        assertEquals(listOf("chat-2"), dao.allMessages().map { it.chatId })
        assertNull(dao.allMessages().firstOrNull { it.chatId == "chat-1" })
    }

    @Test
    fun observeMessagesIsScopedToRequestedChat() = runBlocking {
        val dao = FakeMessageDao()
        val repository = RoomLocalMessageRepository(dao)
        repository.saveText("chat-1", "first")
        repository.saveText("chat-2", "second")
        val observed = repository.observeMessages("chat-1").first()
        assertEquals(listOf("first"), observed.map { it.text })
    }

    @Test
    fun sessionScopeSwitchKeepsAccountMessagesIsolated() = runBlocking {
        val dao = FakeMessageDao()
        val provider = SessionDataScopeProvider()
        val repository = RoomLocalMessageRepository(dao, provider)
        val accountA = "123e4567-e89b-42d3-a456-426614174000"
        val accountB = "123e4567-e89b-42d3-a456-426614174001"

        provider.activateVerifiedAccount(accountA)
        repository.saveText("chat-1", "account A")
        provider.activateVerifiedAccount(accountB)
        repository.saveText("chat-1", "account B")

        assertEquals(listOf("account B"), repository.observeMessages("chat-1").first().map { it.text })
        provider.activateVerifiedAccount(accountA)
        assertEquals(listOf("account A"), repository.observeMessages("chat-1").first().map { it.text })
        provider.activateDeviceLocal()
        assertTrue(repository.observeMessages("chat-1").first().isEmpty())
    }

    @Test
    fun sessionScopeRejectsUnverifiedOrMalformedAccountIds() {
        val provider = SessionDataScopeProvider()
        assertThrows(IllegalArgumentException::class.java) {
            provider.activateVerifiedAccount("")
        }
        assertThrows(IllegalArgumentException::class.java) {
            provider.activateVerifiedAccount("user-123")
        }
        assertEquals(LocalDataScope.DEVICE_LOCAL, provider.currentScopeId())
    }

}
