package com.kiyori.data.engines

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.MessageVariantEntity
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.RunId
import com.kiyori.platform.accounts.secure.RegistrationCipher
import com.kiyori.platform.engines.LocalEngineLinkStore
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * B01-05 .. B01-11 & F10 / F11:
 * - Room 36 -> 37 migration preserves existing rows and creates all 5 runtime support tables + contentRevision
 * - Duplicate timestamp messages are rejected as AMBIGUOUS_MESSAGE_TIMESTAMP on legacy fallback
 * - Updating variant 2 after user switched display to variant 0 updates ONLY variant 2 without hijacking selection
 * - Materializing base message to variant 0 re-anchors active TurnTarget cleanly
 * - Manual user edit with identical prefix still bumps contentRevision and blocks late delivery (CONFLICT_SKIPPED)
 * - DeliveryRecovery independently delivers COMPLETED + deliveryState=PENDING runs without inference
 */
@RunWith(RobolectricTestRunner::class)
class MessageTargetOwnershipTest {

    private class FakeXorCipher : RegistrationCipher {
        override fun encrypt(aad: ByteArray, plaintext: ByteArray): ByteArray {
            val out = ByteArray(plaintext.size)
            for (i in plaintext.indices) out[i] = (plaintext[i].toInt() xor 0x3C).toByte()
            return out
        }

        override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray = encrypt(aad, ciphertext)
    }

    @Test
    fun `B01-05 Room MIGRATION_36_37 adds contentRevision and all 5 runtime support tables cleanly`() {
        val tempDir = createTempDirectory("kiyori-mig36-37-").toFile()
        val dbFile = File(tempDir, "test_v36.db")
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            rawDb.execSQL(
                "CREATE TABLE `chats` (`id` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
            )
            rawDb.execSQL(
                "CREATE TABLE `messages` (`messageId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `chatId` TEXT NOT NULL, `sender` TEXT NOT NULL, `content` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `orderIndex` INTEGER NOT NULL)",
            )
            rawDb.execSQL(
                "CREATE TABLE `message_variants` (`variantId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `chatId` TEXT NOT NULL, `messageTimestamp` INTEGER NOT NULL, `variantIndex` INTEGER NOT NULL, `content` TEXT NOT NULL)",
            )
            rawDb.execSQL("INSERT INTO chats VALUES ('c1','Chat 1',100,100)")
            rawDb.execSQL("INSERT INTO messages (chatId,sender,content,timestamp,orderIndex) VALUES ('c1','ai','old reply',500,0)")
            rawDb.execSQL("INSERT INTO message_variants (chatId,messageTimestamp,variantIndex,content) VALUES ('c1',500,0,'old reply')")
            rawDb.version = 36
        } finally {
            rawDb.close()
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(
                ApplicationProvider.getApplicationContext(),
            )
                .name(dbFile.absolutePath)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(37) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        assertEquals(36, oldVersion)
                        assertEquals(37, newVersion)
                        AppDatabase.MIGRATION_36_37.migrate(db)
                    }
                })
                .build(),
        )
        try {
            val db = helper.writableDatabase
            db.query("SELECT content, contentRevision FROM messages WHERE chatId='c1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("old reply", c.getString(0))
                assertEquals(0L, c.getLong(1))
            }
            db.query("SELECT content, contentRevision FROM message_variants WHERE chatId='c1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("old reply", c.getString(0))
                assertEquals(0L, c.getLong(1))
            }
            for (table in listOf("workspace_roots", "turn_targets", "artifact_objects", "artifact_links", "runtime_operations")) {
                db.query("SELECT COUNT(*) FROM `$table`").use { c ->
                    assertTrue("Table $table must exist", c.moveToFirst())
                    assertEquals(0, c.getInt(0))
                }
            }
            db.query("PRAGMA foreign_key_check").use { c ->
                assertTrue("No foreign key violations expected", !c.moveToFirst())
            }
        } finally {
            helper.close()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `B01-06 legacy delivery rejects ambiguous duplicate timestamps instead of guessing`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val coordinator = RunDeliveryCoordinator(db)
            db.chatDao().insertChat(ChatEntity(id = "c-dup", title = "DupTs"))
            db.messageDao().insertMessage(MessageEntity(chatId = "c-dup", sender = "ai", content = "", timestamp = 7777L, orderIndex = 0))
            db.messageDao().insertMessage(MessageEntity(chatId = "c-dup", sender = "ai", content = "", timestamp = 7777L, orderIndex = 1))
            db.engineDao().insertBinding(EngineBindingEntity("c-dup", "b-dup", "codex", "codex_managed", "gpt-5.4", 1L, null, 1L))
            db.engineDao().insertRunIgnoring(
                EngineRunEntity("r-dup", "b-dup", 1L, 7777L, 0, EngineRunPhase.COMPLETED.name, 0, null, 1L, 1L, null, 0L, RunDeliveryState.PENDING.name),
            )
            val outcome = coordinator.deliverReconciledOutput(
                runId = RunId("r-dup"),
                expectedChatId = "c-dup",
                expectedBindingId = "b-dup",
                confirmedFinalText = "Resolved answer",
                terminalPhase = EngineRunPhase.COMPLETED,
            )
            assertEquals(RunDeliveryOutcome.Skipped("AMBIGUOUS_MESSAGE_TIMESTAMP"), outcome)
            assertEquals(RunDeliveryState.CONFLICT_SKIPPED.name, db.engineDao().getRun("r-dup")?.deliveryState)
        } finally {
            db.close()
        }
    }

    @Test
    fun `B01-09 updating variant 2 after switching display to variant 0 updates only variant 2`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val coordinator = RunDeliveryCoordinator(db)
            db.chatDao().insertChat(ChatEntity(id = "c-var", title = "Variants"))
            val msgId = db.messageDao().insertMessage(
                MessageEntity(chatId = "c-var", sender = "ai", content = "Variant 0 display", timestamp = 8000L, orderIndex = 0, selectedVariantIndex = 2),
            )
            val var0Id = db.messageVariantDao().insertVariant(
                MessageVariantEntity(chatId = "c-var", messageTimestamp = 8000L, variantIndex = 0, content = "Variant 0 display"),
            )
            val var2Id = db.messageVariantDao().insertVariant(
                MessageVariantEntity(chatId = "c-var", messageTimestamp = 8000L, variantIndex = 2, content = ""),
            )
            assertTrue(var0Id > 0L && var2Id > 0L)

            db.engineDao().insertBinding(EngineBindingEntity("c-var", "b-var", "codex", "codex_managed", "gpt-5.4", 1L, null, 1L))
            db.engineDao().insertRunIgnoring(
                EngineRunEntity("r-var2", "b-var", 1L, 8000L, 2, EngineRunPhase.COMPLETED.name, 0, null, 1L, 1L, null, 0L, RunDeliveryState.PENDING.name),
            )
            coordinator.registerTurnTarget(
                chatId = "c-var",
                messageId = msgId,
                messageTimestamp = 8000L,
                variantIndexAtStart = 2,
                hostedRunId = "r-var2",
                variantId = var2Id,
            )

            // User switches displayed variant back to 0 while variant 2 is completing
            db.messageDao().updateSelectedVariantIndex("c-var", 8000L, 0)

            val outcome = coordinator.deliverReconciledOutput(
                runId = RunId("r-var2"),
                expectedChatId = "c-var",
                expectedBindingId = "b-var",
                confirmedFinalText = "Final text for variant 2",
                terminalPhase = EngineRunPhase.COMPLETED,
            )
            assertEquals(RunDeliveryOutcome.Delivered, outcome)
            assertEquals("Final text for variant 2", db.messageVariantDao().getVariantById(var2Id)?.content)
            // Currently selected variant 0 and base message display remain untouched!
            val baseAfter = db.messageDao().getMessageById(msgId)
            assertNotNull(baseAfter)
            assertEquals(0, baseAfter!!.selectedVariantIndex)
            assertEquals("Variant 0 display", baseAfter.content)
        } finally {
            db.close()
        }
    }

    @Test
    fun `B01-11 manual edit with identical prefix still bumps contentRevision and blocks late delivery`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val coordinator = RunDeliveryCoordinator(db)
            db.chatDao().insertChat(ChatEntity(id = "c-edit", title = "Edit"))
            val msgId = db.messageDao().insertMessage(
                MessageEntity(chatId = "c-edit", sender = "ai", content = "Hello", timestamp = 9000L, orderIndex = 0),
            )
            db.engineDao().insertBinding(EngineBindingEntity("c-edit", "b-edit", "codex", "codex_managed", "gpt-5.4", 1L, null, 1L))
            db.engineDao().insertRunIgnoring(
                EngineRunEntity("r-edit", "b-edit", 1L, 9000L, 0, EngineRunPhase.COMPLETED.name, 0, null, 1L, 1L, null, 0L, RunDeliveryState.PENDING.name),
            )
            coordinator.registerTurnTarget(
                chatId = "c-edit",
                messageId = msgId,
                messageTimestamp = 9000L,
                variantIndexAtStart = 0,
                hostedRunId = "r-edit",
            )

            // User manually edits the message to "Hello" (exact prefix of "Hello world!")
            db.messageDao().updateMessageContent(msgId, "Hello")
            assertEquals(1L, db.messageDao().getMessageById(msgId)?.contentRevision)

            val outcome = coordinator.deliverReconciledOutput(
                runId = RunId("r-edit"),
                expectedChatId = "c-edit",
                expectedBindingId = "b-edit",
                confirmedFinalText = "Hello world!",
                terminalPhase = EngineRunPhase.COMPLETED,
            )
            assertEquals(RunDeliveryOutcome.Skipped("MESSAGE_REVISION_CONFLICT"), outcome)
            assertEquals("Hello", db.messageDao().getMessageById(msgId)?.content)
            assertEquals(RunDeliveryState.CONFLICT_SKIPPED.name, db.engineDao().getRun("r-edit")?.deliveryState)
        } finally {
            db.close()
        }
    }

    @Test
    fun `B09-13 DeliveryRecovery independently delivers COMPLETED + PENDING runs without inference`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val tempDir = createTempDirectory("kiyori-rec-").toFile()
        try {
            val linkStore = LocalEngineLinkStore(tempDir, "com.kiyori.test", FakeXorCipher())
            val runRepo = EngineRunRepository(db, linkStore)
            val journal = RunJournal(runRepo, linkStore)
            val delivery = RunDeliveryCoordinator(db)
            val recovery = DeliveryRecovery(db, journal, delivery)

            db.chatDao().insertChat(ChatEntity(id = "c-rec", title = "Rec"))
            val msgId = db.messageDao().insertMessage(
                MessageEntity(chatId = "c-rec", sender = "ai", content = "", timestamp = 9500L, orderIndex = 0),
            )
            db.engineDao().insertBinding(EngineBindingEntity("c-rec", "b-rec", "codex", "codex_managed", "gpt-5.4", 1L, null, 1L))
            db.engineDao().insertRunIgnoring(
                EngineRunEntity("r-rec", "b-rec", 1L, 9500L, 0, EngineRunPhase.COMPLETED.name, 0, null, 1L, 1L, null, 0L, RunDeliveryState.PENDING.name),
            )
            delivery.registerTurnTarget("c-rec", msgId, 9500L, 0, hostedRunId = "r-rec")

            val report = recovery.recoverPendingTerminalDeliveries { "Recovered cached answer" }
            assertEquals(1, report.terminalPendingDeliveryCount)
            assertEquals(1, report.deliveredCount)
            assertEquals("Recovered cached answer", db.messageDao().getMessageById(msgId)?.content)
            assertEquals(RunDeliveryState.DELIVERED.name, db.engineDao().getRun("r-rec")?.deliveryState)
        } finally {
            db.close()
            tempDir.deleteRecursively()
        }
    }
}
