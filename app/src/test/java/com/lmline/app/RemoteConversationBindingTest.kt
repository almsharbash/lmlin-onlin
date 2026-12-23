package com.lmline.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RemoteConversationBindingTest {
    private lateinit var database: LMLineDatabase
    private lateinit var repository: RoomRemoteConversationBindingRepository

    private val ownerA = "11111111-1111-4111-8111-111111111111"
    private val ownerB = "22222222-2222-4222-8222-222222222222"
    private val remoteA = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val remoteB = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LMLineDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomRemoteConversationBindingRepository(database.remoteConversationBindingDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun bindingIsPersistedAndExactRetryIsIdempotent() = runBlocking {
        database.conversationDao().insert(LocalConversationEntity("chat-one", "One"))
        assertTrue(repository.bind("chat-one", remoteA, ownerA))
        assertTrue(repository.bind("chat-one", remoteA, ownerA))
        assertEquals(remoteA, repository.findForOwner("chat-one", ownerA)?.remoteConversationId)
    }

    @Test
    fun localConversationCannotBeReboundToAnotherOwnerOrRemoteConversation() = runBlocking {
        database.conversationDao().insert(LocalConversationEntity("chat-one", "One"))
        assertTrue(repository.bind("chat-one", remoteA, ownerA))
        assertFalse(repository.bind("chat-one", remoteA, ownerB))
        assertFalse(repository.bind("chat-one", remoteB, ownerA))
        assertNull(repository.findForOwner("chat-one", ownerB))
        assertEquals(remoteA, repository.findForOwner("chat-one", ownerA)?.remoteConversationId)
    }

    @Test
    fun remoteConversationCannotBeClaimedByAnotherLocalConversation() = runBlocking {
        database.conversationDao().insert(LocalConversationEntity("chat-one", "One"))
        database.conversationDao().insert(LocalConversationEntity("chat-two", "Two"))
        assertTrue(repository.bind("chat-one", remoteA, ownerA))
        assertFalse(repository.bind("chat-two", remoteA, ownerA))
        assertNull(repository.findForOwner("chat-two", ownerA))
    }

    @Test
    fun invalidIdentityAndRemoteIdentifiersAreRejected() = runBlocking {
        database.conversationDao().insert(LocalConversationEntity("chat-one", "One"))
        assertTrue(runCatching { repository.bind("chat-one", "not-a-uuid", ownerA) }.isFailure)
        assertTrue(runCatching { repository.bind("chat-one", remoteA, "not-a-user-uuid") }.isFailure)
        assertTrue(runCatching { repository.bind("missing-chat", remoteA, ownerA) }.isFailure)
    }

    @Test
    fun deletingConversationCascadesItsRemoteBinding() = runBlocking {
        database.conversationDao().insert(LocalConversationEntity("chat-one", "One"))
        repository.bind("chat-one", remoteA, ownerA)
        assertNotNull(repository.findForOwner("chat-one", ownerA))
        database.conversationDao().deleteConversation("chat-one")
        assertNull(repository.findForOwner("chat-one", ownerA))
    }

    @Test
    fun unbindRequiresTheOwningAccount() = runBlocking {
        database.conversationDao().insert(LocalConversationEntity("chat-one", "One"))
        repository.bind("chat-one", remoteA, ownerA)
        assertFalse(repository.unbind("chat-one", ownerB))
        assertNotNull(repository.findForOwner("chat-one", ownerA))
        assertTrue(repository.unbind("chat-one", ownerA))
        assertNull(repository.findForOwner("chat-one", ownerA))
    }
}
