package com.lmline.app

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageOutboxSyncTest {
    private class FakeRepository : LocalMessageRepository {
        val messages = mutableListOf<LocalMessageEntity>()
        private var nextId = 1L

        override fun observeMessages(chatId: String): Flow<List<LocalMessageEntity>> =
            flowOf(messages.filter { it.chatId == chatId })

        override suspend fun saveText(chatId: String, text: String, replyToMessageId: Long?): Long {
            val message = LocalMessageEntity(id = nextId++, chatId = chatId, text = text)
            messages += message
            return message.id
        }

        override suspend fun saveAttachment(chatId: String, uri: String): Long = error("Not used")
        override suspend fun forwardMessage(messageId: Long, targetChatId: String): Long = error("Not used")

        override suspend fun pendingTextMessages(chatId: String): List<LocalMessageEntity> =
            messages.filter {
                it.chatId == chatId && it.deliveryState == "LOCAL_ONLY" &&
                    it.attachmentUri == null && it.text.isNotBlank()
            }

        override suspend fun markSent(messageId: Long): Boolean {
            val index = messages.indexOfFirst { it.id == messageId && it.deliveryState == "LOCAL_ONLY" }
            if (index < 0) return false
            messages[index] = messages[index].copy(deliveryState = "SENT")
            return true
        }

        override suspend fun setPinned(messageId: Long, pinned: Boolean) = Unit
        override suspend fun editText(messageId: Long, text: String) = Unit
        override suspend fun deleteMessage(messageId: Long) { messages.removeAll { it.id == messageId } }
        override suspend fun deleteConversationMessages(chatId: String) { messages.removeAll { it.chatId == chatId } }
    }

    @Test
    fun successfulSendMarksAcknowledgedMessageAsSent() = runBlocking {
        val repository = FakeRepository()
        repository.saveText("local-chat", "hello")
        val sentIds = mutableListOf<String>()
        val sender = object : MessageSender {
            override fun sendMessage(conversationId: String, clientMessageId: String, body: String): RemoteMessage {
                assertEquals("00000000-0000-4000-8000-000000000001", conversationId)
                assertEquals("hello", body)
                sentIds += clientMessageId
                return RemoteMessage("remote-1", conversationId, "sender", clientMessageId, body, "now")
            }
        }

        val result = MessageOutboxSync(repository, sender).syncPendingTextMessages(
            "local-chat",
            "00000000-0000-4000-8000-000000000001"
        )

        assertEquals(1, result.sentCount)
        assertEquals(0, result.failedCount)
        assertEquals(0, result.remainingCount)
        assertEquals("SENT", repository.messages.single().deliveryState)
        assertEquals(repository.messages.single().clientMessageId, sentIds.single())
    }

    @Test
    fun failedSendRemainsLocalOnlyAndCanBeRetriedWithSameId() = runBlocking {
        val repository = FakeRepository()
        repository.saveText("local-chat", "retry me")
        val stableId = repository.messages.single().clientMessageId
        var attempts = 0
        val sender = object : MessageSender {
            override fun sendMessage(conversationId: String, clientMessageId: String, body: String): RemoteMessage {
                attempts++
                assertEquals(stableId, clientMessageId)
                if (attempts == 1) throw ApiException(0, "NETWORK_ERROR", "offline")
                return RemoteMessage("remote-1", conversationId, "sender", clientMessageId, body, "now")
            }
        }
        val sync = MessageOutboxSync(repository, sender)

        val first = sync.syncPendingTextMessages("local-chat", "00000000-0000-4000-8000-000000000001")
        assertEquals(1, first.failedCount)
        assertEquals("LOCAL_ONLY", repository.messages.single().deliveryState)
        assertEquals(stableId, repository.messages.single().clientMessageId)

        val second = sync.syncPendingTextMessages("local-chat", "00000000-0000-4000-8000-000000000001")
        assertEquals(1, second.sentCount)
        assertEquals(2, attempts)
        assertEquals("SENT", repository.messages.single().deliveryState)
    }

    @Test
    fun stopsAfterFirstFailureAndLeavesLaterMessagesQueued() = runBlocking {
        val repository = FakeRepository()
        repository.saveText("local-chat", "first")
        repository.saveText("local-chat", "second")
        val sender = object : MessageSender {
            override fun sendMessage(conversationId: String, clientMessageId: String, body: String): RemoteMessage {
                throw ApiException(401, "AUTH_REQUIRED", "missing token")
            }
        }

        val result = MessageOutboxSync(repository, sender).syncPendingTextMessages(
            "local-chat",
            "00000000-0000-4000-8000-000000000001"
        )

        assertEquals(1, result.failedCount)
        assertEquals(1, result.remainingCount)
        assertEquals("AUTH_REQUIRED", result.errorCode)
        assertTrue(repository.messages.all { it.deliveryState == "LOCAL_ONLY" })
    }

    @Test
    fun invalidRemoteConversationIsRejectedBeforeReadingQueue(): Unit = runBlocking {
        val repository = FakeRepository()
        repository.saveText("local-chat", "hello")
        val sender = object : MessageSender {
            override fun sendMessage(conversationId: String, clientMessageId: String, body: String): RemoteMessage =
                error("Must not send")
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { MessageOutboxSync(repository, sender).syncPendingTextMessages("local-chat", "not-a-uuid") }
        }
    }
    @Test
    fun mismatchedServerAcknowledgementDoesNotMarkMessageAsSent() = runBlocking {
        val repository = FakeRepository()
        repository.saveText("local-chat", "hello")
        val sender = object : MessageSender {
            override fun sendMessage(conversationId: String, clientMessageId: String, body: String): RemoteMessage =
                RemoteMessage("remote-1", conversationId, "sender", "different-client-id", body, "now")
        }

        val result = MessageOutboxSync(repository, sender).syncPendingTextMessages(
            "local-chat",
            "00000000-0000-4000-8000-000000000001"
        )

        assertEquals(0, result.sentCount)
        assertEquals(1, result.failedCount)
        assertEquals("INVALID_ACKNOWLEDGEMENT", result.errorCode)
        assertEquals("LOCAL_ONLY", repository.messages.single().deliveryState)
    }

}
