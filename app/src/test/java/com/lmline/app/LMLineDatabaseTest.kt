package com.lmline.app

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LMLineDatabaseTest {
    private lateinit var database: LMLineDatabase
    private lateinit var dao: LocalMessageDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(
            context,
            LMLineDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = database.messageDao()
    }

    @After
    fun tearDown() {
        database.close()
    }


    @Test
    fun migrationOneToTwoPreservesExistingMessagesAndAddsDefaultMetadata() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE local_messages (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            chatId TEXT NOT NULL,
                            text TEXT NOT NULL,
                            attachmentUri TEXT,
                            createdAt INTEGER NOT NULL,
                            deliveryState TEXT NOT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX index_local_messages_chatId_createdAt ON local_messages(chatId, createdAt)"
                    )
                    db.execSQL(
                        "INSERT INTO local_messages (id, chatId, text, attachmentUri, createdAt, deliveryState) " +
                            "VALUES (41, 'legacy-chat', 'رسالة قديمة', NULL, 123456, 'LOCAL_ONLY')"
                    )
                }

                override fun onUpgrade(
                    db: androidx.sqlite.db.SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)

        try {
            val db = helper.writableDatabase
            LMLineDatabase.MIGRATION_1_2.migrate(db)

            db.query(
                "SELECT id, chatId, text, createdAt, deliveryState, replyToMessageId, " +
                    "forwardedFromMessageId, isPinned, editedAt FROM local_messages WHERE id = 41"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(41L, cursor.getLong(0))
                assertEquals("legacy-chat", cursor.getString(1))
                assertEquals("رسالة قديمة", cursor.getString(2))
                assertEquals(123456L, cursor.getLong(3))
                assertEquals("LOCAL_ONLY", cursor.getString(4))
                assertTrue(cursor.isNull(5))
                assertTrue(cursor.isNull(6))
                assertFalse(cursor.getInt(7) != 0)
                assertTrue(cursor.isNull(8))
                assertFalse(cursor.moveToNext())
            }
        } finally {
            helper.close()
        }
    }

    @Test
    fun migrationTwoToThreeRekeysKnownChatsAndPreservesUnknownChats() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE local_messages (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            chatId TEXT NOT NULL,
                            text TEXT NOT NULL,
                            attachmentUri TEXT,
                            createdAt INTEGER NOT NULL,
                            deliveryState TEXT NOT NULL,
                            replyToMessageId INTEGER,
                            forwardedFromMessageId INTEGER,
                            isPinned INTEGER NOT NULL DEFAULT 0,
                            editedAt INTEGER
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX index_local_messages_chatId_createdAt ON local_messages(chatId, createdAt)"
                    )
                    val legacyChats = listOf("أحمد", "العائلة", "محمد", "فريق العمل", "custom-chat")
                    legacyChats.forEachIndexed { index, chatId ->
                        db.execSQL(
                            "INSERT INTO local_messages (id, chatId, text, createdAt, deliveryState) " +
                                "VALUES ($index, '$chatId', 'message-$index', $index, 'LOCAL_ONLY')"
                        )
                    }
                }

                override fun onUpgrade(
                    db: androidx.sqlite.db.SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)

        try {
            val db = helper.writableDatabase
            LMLineDatabase.MIGRATION_2_3.migrate(db)
            val expected = listOf(
                "chat_ahmad",
                "chat_family",
                "chat_mohammad",
                "chat_work",
                "custom-chat"
            )
            db.query("SELECT chatId FROM local_messages ORDER BY id").use { cursor ->
                val actual = mutableListOf<String>()
                while (cursor.moveToNext()) actual += cursor.getString(0)
                assertEquals(expected, actual)
            }
        } finally {
            helper.close()
        }
    }

    @Test
    fun migrationThreeToFourCreatesConversationRegistryAndPreservesLegacyMessageIds() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE local_messages (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            chatId TEXT NOT NULL,
                            text TEXT NOT NULL,
                            attachmentUri TEXT,
                            createdAt INTEGER NOT NULL,
                            deliveryState TEXT NOT NULL,
                            replyToMessageId INTEGER,
                            forwardedFromMessageId INTEGER,
                            isPinned INTEGER NOT NULL DEFAULT 0,
                            editedAt INTEGER
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX index_local_messages_chatId_createdAt ON local_messages(chatId, createdAt)"
                    )
                    db.execSQL(
                        "INSERT INTO local_messages (id, chatId, text, createdAt, deliveryState) " +
                            "VALUES (77, 'chat_ahmad', 'رسالة محفوظة', 1234, 'LOCAL_ONLY')"
                    )
                }

                override fun onUpgrade(
                    db: androidx.sqlite.db.SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)

        try {
            val db = helper.writableDatabase
            LMLineDatabase.MIGRATION_3_4.migrate(db)

            db.query(
                "SELECT id, title, type FROM local_conversations ORDER BY id"
            ).use { cursor ->
                val conversations = mutableListOf<Triple<String, String, String>>()
                while (cursor.moveToNext()) {
                    conversations += Triple(cursor.getString(0), cursor.getString(1), cursor.getString(2))
                }
                assertEquals(
                    listOf(
                        Triple("chat_ahmad", "أحمد", "DIRECT"),
                        Triple("chat_family", "العائلة", "DIRECT"),
                        Triple("chat_mohammad", "محمد", "DIRECT"),
                        Triple("chat_work", "فريق العمل", "DIRECT")
                    ),
                    conversations
                )
            }
            db.query("SELECT chatId, text FROM local_messages WHERE id = 77").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("chat_ahmad", cursor.getString(0))
                assertEquals("رسالة محفوظة", cursor.getString(1))
            }
        } finally {
            helper.close()
        }
    }

    @Test
    fun insertedMessagesArePersistedAndOrderedPerChat() = runBlocking {
        dao.insert(LocalMessageEntity(chatId = "chat-a", text = "second", createdAt = 200))
        dao.insert(LocalMessageEntity(chatId = "chat-a", text = "first", createdAt = 100))
        dao.insert(LocalMessageEntity(chatId = "chat-b", text = "other", createdAt = 150))

        val messages = dao.observeForChat("chat-a").first()

        assertEquals(listOf("first", "second"), messages.map { it.text })
        assertTrue(messages.all { it.chatId == "chat-a" })
        assertTrue(messages.all { it.deliveryState == "LOCAL_ONLY" })
    }

    @Test
    fun deletingChatMessagesDoesNotDeleteOtherChats() = runBlocking {
        dao.insert(LocalMessageEntity(chatId = "chat-a", text = "remove me"))
        dao.insert(LocalMessageEntity(chatId = "chat-b", text = "keep me"))

        dao.deleteForChat("chat-a")

        assertTrue(dao.observeForChat("chat-a").first().isEmpty())
        assertEquals(
            listOf("keep me"),
            dao.observeForChat("chat-b").first().map { it.text }
        )
    }
    @Test
    fun deletingConversationAtomicallyRemovesOnlyItsMessagesAndRegistryEntry() = runBlocking {
        val conversations = database.conversationDao()
        val messages = database.messageDao()
        conversations.insert(LocalConversationEntity(id = "chat-delete", title = "Remove"))
        conversations.insert(LocalConversationEntity(id = "chat-keep", title = "Keep"))
        messages.insert(LocalMessageEntity(chatId = "chat-delete", text = "remove"))
        messages.insert(LocalMessageEntity(chatId = "chat-keep", text = "preserve"))

        assertEquals(1, conversations.deleteConversation("chat-delete"))

        assertEquals(null, conversations.findById("chat-delete"))
        assertNotNull(conversations.findById("chat-keep"))
        assertTrue(messages.observeForChat("chat-delete").first().isEmpty())
        assertEquals(
            listOf("preserve"),
            messages.observeForChat("chat-keep").first().map { it.text }
        )
    }


    @Test
    fun groupCreationPersistsOnlyExistingSelectedContactsAndMembers() = runBlocking {
        val contactDao = database.contactDao()
        val conversationDao = database.conversationDao()
        val firstId = "contact-one"
        val secondId = "contact-two"
        contactDao.insert(LocalContactEntity(id = firstId, displayName = "ليلى"))
        contactDao.insert(LocalContactEntity(id = secondId, displayName = "سامي"))
        val repository = RoomLocalConversationRepository(conversationDao)

        val groupId = repository.createGroup("فريق الأصدقاء", listOf(firstId, secondId))

        assertEquals("GROUP", conversationDao.findById(groupId)?.type)
        val memberNames = conversationDao.observeGroupContacts(groupId).first().map { it.displayName }
        assertEquals(2, memberNames.size)
        assertEquals(setOf("ليلى", "سامي"), memberNames.toSet())
    }

    @Test
    fun groupCreationWithMissingContactDoesNotLeaveAnOrphanConversation() = runBlocking {
        val conversationDao = database.conversationDao()
        val repository = RoomLocalConversationRepository(conversationDao)

        val result = runCatching {
            repository.createGroup("مجموعة غير صالحة", listOf("missing-contact"))
        }

        assertTrue(result.isFailure)
        assertTrue(conversationDao.observeAll().first().isEmpty())
    }


    @Test
    fun groupMembersCanBeAddedAndRemovedWithoutChangingOtherMemberships() = runBlocking {
        val contactDao = database.contactDao()
        val conversationDao = database.conversationDao()
        contactDao.insert(LocalContactEntity(id = "member-a", displayName = "آدم"))
        contactDao.insert(LocalContactEntity(id = "member-b", displayName = "باسم"))
        contactDao.insert(LocalContactEntity(id = "member-c", displayName = "جمال"))
        val repository = RoomLocalConversationRepository(conversationDao)
        val groupId = repository.createGroup("فريق", listOf("member-a", "member-b"))

        repository.addGroupMember(groupId, "member-c")
        assertEquals(3, conversationDao.observeGroupContacts(groupId).first().size)

        repository.removeGroupMember(groupId, "member-b")
        val remaining = conversationDao.observeGroupContacts(groupId).first().map { it.id }.toSet()
        assertEquals(setOf("member-a", "member-c"), remaining)
    }

    @Test
    fun groupMemberOperationsRejectMissingContactsAndDirectConversations() = runBlocking {
        val contactDao = database.contactDao()
        val conversationDao = database.conversationDao()
        contactDao.insert(LocalContactEntity(id = "member-a", displayName = "آدم"))
        val repository = RoomLocalConversationRepository(conversationDao)
        val groupId = repository.createGroup("فريق", listOf("member-a"))
        val directId = repository.createConversation("محادثة مباشرة")

        assertTrue(runCatching { repository.addGroupMember(groupId, "missing") }.isFailure)
        assertTrue(runCatching { repository.addGroupMember(directId, "member-a") }.isFailure)
        assertTrue(runCatching { repository.removeGroupMember(directId, "member-a") }.isFailure)
        assertEquals(listOf("member-a"), conversationDao.observeGroupContacts(groupId).first().map { it.id })
    }

    @Test
    fun openingSameContactReusesItsDirectConversationWithoutMergingDifferentContacts() = runBlocking {
        val contactDao = database.contactDao()
        val conversationDao = database.conversationDao()
        contactDao.insert(LocalContactEntity(id = "contact-a", displayName = "سامي"))
        contactDao.insert(LocalContactEntity(id = "contact-b", displayName = "سامي"))
        val repository = RoomLocalConversationRepository(conversationDao)

        val firstOpen = repository.openDirectConversation("contact-a", "سامي")
        val secondOpen = repository.openDirectConversation("contact-a", "سامي")
        val otherContactOpen = repository.openDirectConversation("contact-b", "سامي")

        assertEquals(firstOpen, secondOpen)
        assertTrue(firstOpen != otherContactOpen)
        assertEquals(2, conversationDao.observeAll().first().size)
        assertEquals("DIRECT", conversationDao.findById(firstOpen)?.type)
    }

    @Test
    fun deletingContactRemovesItsGroupMembershipButKeepsGroupAndOtherMembers() = runBlocking {
        val contactDao = database.contactDao()
        val conversationDao = database.conversationDao()
        contactDao.insert(LocalContactEntity(id = "contact-a", displayName = "أ"))
        contactDao.insert(LocalContactEntity(id = "contact-b", displayName = "ب"))
        val groupId = RoomLocalConversationRepository(conversationDao)
            .createGroup("مجموعة", listOf("contact-a", "contact-b"))

        contactDao.delete("contact-a")

        assertEquals(
            listOf("ب"),
            conversationDao.observeGroupContacts(groupId).first().map { it.displayName }
        )
        assertEquals("مجموعة", conversationDao.findById(groupId)?.title)
    }

    @Test
    fun migrationEightToNinePreservesMessagesAndAssignsDeviceLocalScope() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(8) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE local_messages (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            chatId TEXT NOT NULL,
                            text TEXT NOT NULL,
                            attachmentUri TEXT,
                            createdAt INTEGER NOT NULL,
                            deliveryState TEXT NOT NULL,
                            clientMessageId TEXT NOT NULL DEFAULT '',
                            replyToMessageId INTEGER,
                            forwardedFromMessageId INTEGER,
                            isPinned INTEGER NOT NULL DEFAULT 0,
                            editedAt INTEGER
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX index_local_messages_chatId_createdAt ON local_messages(chatId, createdAt)"
                    )
                    db.execSQL(
                        "INSERT INTO local_messages (id, chatId, text, createdAt, deliveryState, clientMessageId) " +
                            "VALUES (88, 'legacy-chat', 'رسالة قبل الترحيل', 9876, 'LOCAL_ONLY', 'legacy-client-id')"
                    )
                }

                override fun onUpgrade(
                    db: androidx.sqlite.db.SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)

        try {
            val db = helper.writableDatabase
            LMLineDatabase.MIGRATION_8_9.migrate(db)

            db.query(
                "SELECT id, chatId, text, createdAt, deliveryState, clientMessageId, ownerScopeId " +
                    "FROM local_messages WHERE id = 88"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(88L, cursor.getLong(0))
                assertEquals("legacy-chat", cursor.getString(1))
                assertEquals("رسالة قبل الترحيل", cursor.getString(2))
                assertEquals(9876L, cursor.getLong(3))
                assertEquals("LOCAL_ONLY", cursor.getString(4))
                assertEquals("legacy-client-id", cursor.getString(5))
                assertEquals(LocalDataScope.DEVICE_LOCAL, cursor.getString(6))
                assertFalse(cursor.moveToNext())
            }

            db.execSQL(
                "INSERT INTO local_messages (chatId, text, createdAt, deliveryState, clientMessageId) " +
                    "VALUES ('new-chat', 'رسالة جديدة', 9999, 'LOCAL_ONLY', 'new-client-id')"
            )
            db.query(
                "SELECT ownerScopeId FROM local_messages WHERE chatId = 'new-chat'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(LocalDataScope.DEVICE_LOCAL, cursor.getString(0))
            }

            db.query("PRAGMA index_info('index_local_messages_ownerScopeId_chatId_createdAt')").use { cursor ->
                val columns = mutableListOf<String>()
                while (cursor.moveToNext()) columns += cursor.getString(2)
                assertEquals(listOf("ownerScopeId", "chatId", "createdAt"), columns)
            }
        } finally {
            helper.close()
        }
    }

    @Test
    fun messageQueriesAndMutationsCannotAccessAnotherScope() = runBlocking {
        val localId = dao.insert(
            LocalMessageEntity(chatId = "scope-chat", text = "local", ownerScopeId = LocalDataScope.DEVICE_LOCAL)
        )
        val foreignId = dao.insert(
            LocalMessageEntity(chatId = "scope-chat", text = "foreign", ownerScopeId = "account:another-user")
        )

        assertEquals(listOf("local"), dao.observeForChat("scope-chat").first().map { it.text })
        assertNotNull(dao.findById(localId))
        assertEquals(null, dao.findById(foreignId))
        assertEquals(0, dao.editText(foreignId, "tampered", 123L))
        assertEquals(0, dao.setPinned(foreignId, true))
        assertEquals(0, dao.deleteMessage(foreignId))
        assertEquals("foreign", database.openHelper.writableDatabase.query(
            "SELECT text FROM local_messages WHERE id = $foreignId"
        ).use { cursor -> cursor.moveToFirst(); cursor.getString(0) })
    }

    @Test
    fun conversationQueriesAndMutationsCannotAccessAnotherScope() = runBlocking {
        val conversations = database.conversationDao()
        conversations.insert(
            LocalConversationEntity(id = "scope-local", title = "محلية", ownerScopeId = LocalDataScope.DEVICE_LOCAL)
        )
        conversations.insert(
            LocalConversationEntity(id = "scope-foreign", title = "خاصة بحساب آخر", ownerScopeId = "account:another-user")
        )

        assertEquals(listOf("scope-local"), conversations.observeAll().first().map { it.id })
        assertNotNull(conversations.findById("scope-local"))
        assertEquals(null, conversations.findById("scope-foreign"))
        assertEquals(0, conversations.rename("scope-foreign", "تغيير غير مسموح", 500L))
        assertEquals(0, conversations.deleteConversation("scope-foreign"))
        assertEquals("خاصة بحساب آخر", database.openHelper.writableDatabase.query(
            "SELECT title FROM local_conversations WHERE id = 'scope-foreign'"
        ).use { cursor -> cursor.moveToFirst(); cursor.getString(0) })
    }

    @Test
    fun contactQueriesAndMutationsCannotAccessAnotherScope() = runBlocking {
        val contacts = database.contactDao()
        contacts.insert(
            LocalContactEntity(id = "contact-local-scope", displayName = "محلي", ownerScopeId = LocalDataScope.DEVICE_LOCAL)
        )
        contacts.insert(
            LocalContactEntity(id = "contact-foreign-scope", displayName = "حساب آخر", ownerScopeId = "account:another-user")
        )

        assertEquals(listOf("contact-local-scope"), contacts.observeAll().first().map { it.id })
        assertNotNull(contacts.findById("contact-local-scope"))
        assertEquals(null, contacts.findById("contact-foreign-scope"))
        assertEquals(0, contacts.update("contact-foreign-scope", "تغيير", null, null, 600L))
        assertEquals(0, contacts.delete("contact-foreign-scope"))
        assertEquals("حساب آخر", database.openHelper.writableDatabase.query(
            "SELECT displayName FROM local_contacts WHERE id = 'contact-foreign-scope'"
        ).use { cursor -> cursor.moveToFirst(); cursor.getString(0) })
    }


    @Test
    fun repositoriesUseInjectedScopeAndKeepDeviceDataSeparate() = runBlocking {
        val accountScope = LocalDataScopeProvider { "account:test-user" }
        val accountContacts = RoomLocalContactRepository(database.contactDao(), accountScope)
        val accountConversations = RoomLocalConversationRepository(database.conversationDao(), accountScope)
        val accountMessages = RoomLocalMessageRepository(database.messageDao(), accountScope)

        val contactId = accountContacts.createContact("حساب تجريبي")
        val groupId = accountConversations.createGroup("مجموعة الحساب", listOf(contactId))
        accountMessages.saveText(groupId, "رسالة ضمن النطاق")

        assertEquals(listOf("حساب تجريبي"), accountContacts.observeContacts().first().map { it.displayName })
        assertEquals(listOf(groupId), accountConversations.observeConversations().first().map { it.id })
        assertEquals(listOf("رسالة ضمن النطاق"), accountMessages.observeMessages(groupId).first().map { it.text })
        assertEquals(listOf("حساب تجريبي"), accountConversations.observeGroupContacts(groupId).first().map { it.displayName })

        val deviceContacts = RoomLocalContactRepository(database.contactDao())
        val deviceConversations = RoomLocalConversationRepository(database.conversationDao())
        val deviceMessages = RoomLocalMessageRepository(database.messageDao())
        assertTrue(deviceContacts.observeContacts().first().isEmpty())
        assertTrue(deviceConversations.observeConversations().first().isEmpty())
        assertTrue(deviceMessages.observeMessages(groupId).first().isEmpty())
    }


    @Test
    fun migrationNineToTenPreservesMembersAndAddsScopeToCompositePrimaryKey() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(9) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE local_conversations (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, type TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, ownerScopeId TEXT NOT NULL DEFAULT 'local:device')")
                    db.execSQL("CREATE TABLE local_contacts (id TEXT NOT NULL PRIMARY KEY, displayName TEXT NOT NULL, phoneNumber TEXT, note TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, ownerScopeId TEXT NOT NULL DEFAULT 'local:device')")
                    db.execSQL("CREATE TABLE local_conversation_members (conversationId TEXT NOT NULL, contactId TEXT NOT NULL, role TEXT NOT NULL, addedAt INTEGER NOT NULL, ownerScopeId TEXT NOT NULL DEFAULT 'local:device', PRIMARY KEY(conversationId, contactId), FOREIGN KEY(conversationId) REFERENCES local_conversations(id) ON DELETE CASCADE, FOREIGN KEY(contactId) REFERENCES local_contacts(id) ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX index_local_conversation_members_contactId ON local_conversation_members(contactId)")
                    db.execSQL("CREATE INDEX index_local_conversation_members_ownerScopeId ON local_conversation_members(ownerScopeId)")
                    db.execSQL("INSERT INTO local_conversations (id, title, type, createdAt, updatedAt) VALUES ('chat-legacy', 'مجموعة قديمة', 'GROUP', 10, 20)")
                    db.execSQL("INSERT INTO local_contacts (id, displayName, createdAt, updatedAt) VALUES ('contact-legacy', 'عضو قديم', 10, 20)")
                    db.execSQL("INSERT INTO local_conversation_members (conversationId, contactId, role, addedAt) VALUES ('chat-legacy', 'contact-legacy', 'ADMIN', 30)")
                }
                override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        try {
            val db = helper.writableDatabase
            LMLineDatabase.MIGRATION_9_10.migrate(db)
            db.query("SELECT conversationId, contactId, ownerScopeId, role, addedAt FROM local_conversation_members").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("chat-legacy", cursor.getString(0))
                assertEquals("contact-legacy", cursor.getString(1))
                assertEquals(LocalDataScope.DEVICE_LOCAL, cursor.getString(2))
                assertEquals("ADMIN", cursor.getString(3))
                assertEquals(30L, cursor.getLong(4))
                assertFalse(cursor.moveToNext())
            }
            db.query("PRAGMA table_info('local_conversation_members')").use { cursor ->
                val primaryKeyColumns = mutableListOf<Pair<Int, String>>()
                while (cursor.moveToNext()) {
                    val position = cursor.getInt(5)
                    if (position > 0) primaryKeyColumns += position to cursor.getString(1)
                }
                assertEquals(listOf("conversationId", "contactId", "ownerScopeId"), primaryKeyColumns.sortedBy { it.first }.map { it.second })
            }
            db.query("PRAGMA index_info('index_local_conversation_members_contactId')").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("contactId", cursor.getString(2))
            }
        } finally {
            helper.close()
        }
    }

}
