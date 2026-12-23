package com.lmline.app

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Device-local namespace; not an authenticated account identity. */
object LocalDataScope { const val DEVICE_LOCAL = "local:device" }

@Database(
    entities = [LocalMessageEntity::class, LocalConversationEntity::class, LocalContactEntity::class, LocalConversationMemberEntity::class, RemoteConversationBindingEntity::class],
    version = 10,
    exportSchema = false
)
abstract class LMLineDatabase : RoomDatabase() {
    abstract fun messageDao(): LocalMessageDao
    abstract fun conversationDao(): LocalConversationDao
    abstract fun contactDao(): LocalContactDao
    abstract fun remoteConversationBindingDao(): RemoteConversationBindingDao

    companion object {
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE local_messages ADD COLUMN replyToMessageId INTEGER")
                database.execSQL("ALTER TABLE local_messages ADD COLUMN forwardedFromMessageId INTEGER")
                database.execSQL("ALTER TABLE local_messages ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE local_messages ADD COLUMN editedAt INTEGER")
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Preserve existing demo conversations while moving storage away from display names.
                database.execSQL("UPDATE local_messages SET chatId = 'chat_ahmad' WHERE chatId = 'أحمد'")
                database.execSQL("UPDATE local_messages SET chatId = 'chat_family' WHERE chatId = 'العائلة'")
                database.execSQL("UPDATE local_messages SET chatId = 'chat_mohammad' WHERE chatId = 'محمد'")
                database.execSQL("UPDATE local_messages SET chatId = 'chat_work' WHERE chatId = 'فريق العمل'")
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_conversations (
                        id TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        type TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                val seeds = listOf(
                    "chat_ahmad" to "أحمد",
                    "chat_family" to "العائلة",
                    "chat_mohammad" to "محمد",
                    "chat_work" to "فريق العمل"
                )
                seeds.forEach { (id, title) ->
                    val safeTitle = title.replace("'", "''")
                    database.execSQL(
                        "INSERT OR IGNORE INTO local_conversations " +
                            "(id, title, type, createdAt, updatedAt) " +
                            "VALUES ('$id', '$safeTitle', 'DIRECT', 0, 0)"
                    )
                }
            }
        }


        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS local_contacts (id TEXT NOT NULL PRIMARY KEY, displayName TEXT NOT NULL, phoneNumber TEXT, note TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_local_contacts_displayName ON local_contacts(displayName)")
                database.execSQL("CREATE TABLE IF NOT EXISTS local_conversation_members (conversationId TEXT NOT NULL, contactId TEXT NOT NULL, role TEXT NOT NULL, addedAt INTEGER NOT NULL, PRIMARY KEY(conversationId, contactId), FOREIGN KEY(conversationId) REFERENCES local_conversations(id) ON DELETE CASCADE, FOREIGN KEY(contactId) REFERENCES local_contacts(id) ON DELETE CASCADE)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_local_conversation_members_contactId ON local_conversation_members(contactId)")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE local_messages ADD COLUMN clientMessageId TEXT NOT NULL DEFAULT ''")
                database.execSQL(
                    """
                    UPDATE local_messages
                       SET clientMessageId = lower(
                           substr(hex(randomblob(16)), 1, 8) || '-' ||
                           substr(hex(randomblob(16)), 9, 4) || '-4' ||
                           substr(hex(randomblob(16)), 14, 3) || '-8' ||
                           substr(hex(randomblob(16)), 18, 3) || '-' ||
                           substr(hex(randomblob(16)), 21, 12)
                       )
                    """.trimIndent()
                )
            }
        }


        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS remote_conversation_bindings (
                        localConversationId TEXT NOT NULL PRIMARY KEY,
                        remoteConversationId TEXT NOT NULL,
                        ownerUserId TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        FOREIGN KEY(localConversationId) REFERENCES local_conversations(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_remote_conversation_bindings_remoteConversationId ON remote_conversation_bindings(remoteConversationId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_remote_conversation_bindings_ownerUserId ON remote_conversation_bindings(ownerUserId)")
            }
        }


        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE local_conversations ADD COLUMN ownerScopeId TEXT NOT NULL DEFAULT 'local:device'")
                database.execSQL("ALTER TABLE local_contacts ADD COLUMN ownerScopeId TEXT NOT NULL DEFAULT 'local:device'")
                database.execSQL("ALTER TABLE local_conversation_members ADD COLUMN ownerScopeId TEXT NOT NULL DEFAULT 'local:device'")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_local_conversations_ownerScopeId ON local_conversations(ownerScopeId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_local_contacts_ownerScopeId ON local_contacts(ownerScopeId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_local_conversation_members_ownerScopeId ON local_conversation_members(ownerScopeId)")
            }
        }

        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE local_messages ADD COLUMN ownerScopeId TEXT NOT NULL DEFAULT 'local:device'")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_local_messages_ownerScopeId_chatId_createdAt ON local_messages(ownerScopeId, chatId, createdAt)")
            }
        }


        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE local_conversation_members_new (
                        conversationId TEXT NOT NULL,
                        contactId TEXT NOT NULL,
                        ownerScopeId TEXT NOT NULL DEFAULT 'local:device',
                        role TEXT NOT NULL,
                        addedAt INTEGER NOT NULL,
                        PRIMARY KEY(conversationId, contactId, ownerScopeId),
                        FOREIGN KEY(conversationId) REFERENCES local_conversations(id) ON DELETE CASCADE,
                        FOREIGN KEY(contactId) REFERENCES local_contacts(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "INSERT INTO local_conversation_members_new (conversationId, contactId, ownerScopeId, role, addedAt) " +
                        "SELECT conversationId, contactId, ownerScopeId, role, addedAt FROM local_conversation_members"
                )
                database.execSQL("DROP TABLE local_conversation_members")
                database.execSQL("ALTER TABLE local_conversation_members_new RENAME TO local_conversation_members")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_local_conversation_members_contactId ON local_conversation_members(contactId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_local_conversation_members_ownerScopeId ON local_conversation_members(ownerScopeId)")
            }
        }

        @Volatile private var INSTANCE: LMLineDatabase? = null

        fun getInstance(context: Context): LMLineDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LMLineDatabase::class.java,
                    "lm_line_local.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10).build().also { INSTANCE = it }
            }
    }
}
