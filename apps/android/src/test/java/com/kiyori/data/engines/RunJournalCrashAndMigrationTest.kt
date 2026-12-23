package com.kiyori.data.engines

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.MessageEntity
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.WorkspaceArtifactAction
import com.kiyori.capability.engines.WorkspaceArtifactReceipt
import com.kiyori.platform.accounts.secure.RegistrationCipher
import com.kiyori.platform.engines.LocalEngineLinkStore
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * J01, J02, J06, F01–F04, S06, S07, S16:
 * - Room 35 -> 36 real SQLite migration verification (`MIGRATION_35_36`)
 * - Two-phase RunJournal commit + conflict protection + terminal lock
 * - RunDeliveryCoordinator atomic idempotent writeback & manual edit protection
 * - ArtifactReceiptRepository cold-restart persistence, dedup & restoreGeneration isolation
 */
@RunWith(RobolectricTestRunner::class)
class RunJournalCrashAndMigrationTest {

    private class FakeXorCipher : RegistrationCipher {
        override fun encrypt(aad: ByteArray, plaintext: ByteArray): ByteArray {
            val out = ByteArray(plaintext.size)
            for (i in plaintext.indices) out[i] = (plaintext[i].toInt() xor 0x5A).toByte()
            return out
        }

        override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray = encrypt(aad, ciphertext)
    }

    @Test
    fun `Room MIGRATION_35_36 preserves engine_runs rows and adds engine_artifacts with unique index`() {
        val tempDir = createTempDirectory("kiyori-mig35-36-").toFile()
        val dbFile = File(tempDir, "test_v35.db")
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            // Create Room v35 schema for engine_bindings and engine_runs
            rawDb.execSQL(
                """
                CREATE TABLE `engine_bindings` (
                    `chatId` TEXT NOT NULL,
                    `bindingId` TEXT NOT NULL,
                    `engineId` TEXT NOT NULL,
                    `fundingKind` TEXT NOT NULL,
                    `modelLabel` TEXT NOT NULL,
                    `revision` INTEGER NOT NULL,
                    `parentChatId` TEXT,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`chatId`)
                )
                """.trimIndent(),
            )
            rawDb.execSQL("CREATE UNIQUE INDEX `index_engine_bindings_bindingId` ON `engine_bindings` (`bindingId`)")
            rawDb.execSQL(
                """
                CREATE TABLE `engine_runs` (
                    `runId` TEXT NOT NULL,
                    `bindingId` TEXT NOT NULL,
                    `turnId` INTEGER NOT NULL,
                    `messageTimestamp` INTEGER,
                    `phase` TEXT NOT NULL,
                    `hostEpoch` INTEGER NOT NULL,
                    `errorCode` TEXT,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`runId`),
                    FOREIGN KEY(`bindingId`) REFERENCES `engine_bindings`(`bindingId`) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            rawDb.execSQL(
                "INSERT INTO engine_bindings VALUES ('chat-1','bind-1','codex','chatgpt_plan','gpt-5.4',1,NULL,1000)",
            )
            rawDb.execSQL(
                "INSERT INTO engine_runs VALUES ('run-1','bind-1',1,5555,'COMPLETED',2,NULL,1000,2000)",
            )
            rawDb.version = 35
        } finally {
            rawDb.close()
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(
                ApplicationProvider.getApplicationContext(),
            )
                .name(dbFile.absolutePath)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(36) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        assertEquals(35, oldVersion)
                        assertEquals(36, newVersion)
                        AppDatabase.MIGRATION_35_36.migrate(db)
                    }
                })
                .build(),
        )
        try {
            val migrated = helper.writableDatabase
            migrated.query("SELECT runId, localCommitId, projectionRevision, deliveryState FROM engine_runs WHERE runId = 'run-1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("run-1", c.getString(0))
                assertTrue(c.isNull(1))
                assertEquals(0L, c.getLong(2))
                assertEquals("LEGACY_UNKNOWN", c.getString(3))
            }
            // Verify engine_artifacts table and unique (runId, actionKey, ordinal) index exist
            migrated.execSQL(
                """
                INSERT INTO engine_artifacts (
                    opaqueArtifactId, runId, chatId, messageTimestamp, variantIndex,
                    actionKey, ordinal, actionType, verifyState, fileName, sizeBytes,
                    payloadRef, createdAt, updatedAt
                ) VALUES ('art-1','run-1','chat-1',5555,0,'call-1',0,'CREATED','VERIFIED','out.txt',42,'art-1',1000,1000)
                """.trimIndent(),
            )
            // Duplicate (runId, actionKey, ordinal) MUST violate unique index
            var uniqueTriggered = false
            try {
                migrated.execSQL(
                    """
                    INSERT INTO engine_artifacts (
                        opaqueArtifactId, runId, chatId, messageTimestamp, variantIndex,
                        actionKey, ordinal, actionType, verifyState, fileName, sizeBytes,
                        payloadRef, createdAt, updatedAt
                    ) VALUES ('art-2','run-1','chat-1',5555,0,'call-1',0,'CREATED','VERIFIED','out.txt',42,'art-2',1000,1000)
                    """.trimIndent(),
                )
            } catch (_: android.database.sqlite.SQLiteConstraintException) {
                uniqueTriggered = true
            }
            assertTrue("Unique (runId, actionKey, ordinal) index must reject duplicates", uniqueTriggered)
        } finally {
            helper.close()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `J01 J02 J06 RunJournal preserves T1 on conflicting T2 and locks definitive terminals`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val tempDir = createTempDirectory("kiyori-journal-").toFile()
        try {
            val linkStore = LocalEngineLinkStore(tempDir, "com.kiyori.test", FakeXorCipher())
            val runRepo = EngineRunRepository(db, linkStore)
            val journal = RunJournal(runRepo, linkStore)

            db.chatDao().insertChat(ChatEntity(id = "chat-j", title = "Journal"))
            db.engineDao().insertBinding(
                EngineBindingEntity(
                    chatId = "chat-j",
                    bindingId = "bind-j",
                    engineId = "codex",
                    fundingKind = "chatgpt_plan",
                    modelLabel = "gpt-5.4",
                    revision = 1L,
                    parentChatId = null,
                    updatedAt = 100L,
                ),
            )
            val runId = RunId("run-j1")
            db.engineDao().insertRunIgnoring(
                EngineRunEntity(
                    runId = runId.value,
                    bindingId = "bind-j",
                    bindingRevision = 1L,
                    messageTimestamp = 1001L,
                    variantIndex = 0,
                    phase = EngineRunPhase.PREPARED.name,
                    terminalCode = null,
                    createdAt = 100L,
                    updatedAt = 100L,
                ),
            )
            assertEquals(
                RunJournalTransition.Applied,
                journal.recordStartIntent(
                    runId = runId,
                    bindingId = BindingId("bind-j"),
                    hostEpoch = 10L,
                    remoteThreadId = null,
                    inputDigest = "sha256:prompt1",
                    policyRevision = 2L,
                    sessionInstanceId = "sess-A",
                ),
            )
            // First promotion with T1 succeeds
            assertEquals(
                RunJournalTransition.Applied,
                journal.markRunningVerified(
                    runId = runId,
                    bindingId = BindingId("bind-j"),
                    remoteThreadId = "thr-1",
                    remoteTurnId = "turn-T1",
                    hostEpoch = 10L,
                ),
            )
            // Replay with identical T1 is idempotent
            assertEquals(
                RunJournalTransition.IdempotentMatch,
                journal.markRunningVerified(
                    runId = runId,
                    bindingId = BindingId("bind-j"),
                    remoteThreadId = "thr-1",
                    remoteTurnId = "turn-T1",
                    hostEpoch = 10L,
                ),
            )
            // Conflicting T2 MUST be rejected and T1 MUST remain intact in LocalEngineLinkStore!
            val conflictRes = journal.markRunningVerified(
                runId = runId,
                bindingId = BindingId("bind-j"),
                remoteThreadId = "thr-1",
                remoteTurnId = "turn-T2-CONFLICT",
                hostEpoch = 10L,
            )
            assertTrue(conflictRes is RunJournalTransition.Conflict)
            assertEquals("turn-T1", linkStore.readRunLink(runId)?.remoteTurnId)

            // Transition to UNCERTAIN, then upgrade ONCE to COMPLETED
            assertEquals(
                RunJournalTransition.Applied,
                journal.settleTerminal(runId, EngineRunPhase.RUNNING, EngineRunPhase.UNCERTAIN, terminalCode = "CONN_LOST"),
            )
            // Without allowUncertainUpgrade, overwriting UNCERTAIN is rejected
            assertTrue(
                journal.settleTerminal(
                    runId,
                    EngineRunPhase.UNCERTAIN,
                    EngineRunPhase.COMPLETED,
                    terminalCode = null,
                    allowUncertainUpgrade = false,
                ) is RunJournalTransition.Conflict,
            )
            // With allowUncertainUpgrade=true, UNCERTAIN -> COMPLETED succeeds once
            assertEquals(
                RunJournalTransition.Applied,
                journal.settleTerminal(
                    runId,
                    EngineRunPhase.UNCERTAIN,
                    EngineRunPhase.COMPLETED,
                    terminalCode = null,
                    allowUncertainUpgrade = true,
                ),
            )
            // Definitive COMPLETED is now permanently locked against FAILED / INTERRUPTED
            assertTrue(
                journal.settleTerminal(
                    runId,
                    EngineRunPhase.COMPLETED,
                    EngineRunPhase.FAILED,
                    terminalCode = "LATE_ERR",
                    allowUncertainUpgrade = true,
                ) is RunJournalTransition.Conflict,
            )
            assertEquals(EngineRunPhase.COMPLETED.name, db.engineDao().getRun(runId.value)?.phase)
        } finally {
            db.close()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `S07 RunDeliveryCoordinator delivers reconciled output atomically and protects manual edits`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val coordinator = RunDeliveryCoordinator(db)
            db.chatDao().insertChat(ChatEntity(id = "chat-d", title = "Delivery"))
            db.messageDao().insertMessage(
                MessageEntity(chatId = "chat-d", sender = "ai", content = "Hello ", timestamp = 5000L, orderIndex = 0),
            )
            db.engineDao().insertBinding(
                EngineBindingEntity("chat-d", "bind-d", "codex", "chatgpt_plan", "gpt-5.4", 1L, null, 1L),
            )
            db.engineDao().insertRunIgnoring(
                EngineRunEntity(
                    runId = "run-d1",
                    bindingId = "bind-d",
                    bindingRevision = 1L,
                    messageTimestamp = 5000L,
                    variantIndex = 0,
                    phase = EngineRunPhase.COMPLETED.name,
                    terminalCode = null,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )

            // First delivery updates original message in place
            val out1 = coordinator.deliverReconciledOutput(
                runId = RunId("run-d1"),
                expectedChatId = "chat-d",
                expectedBindingId = "bind-d",
                confirmedFinalText = "Hello world!",
                terminalPhase = EngineRunPhase.COMPLETED,
            )
            assertEquals(RunDeliveryOutcome.Delivered, out1)
            assertEquals("Hello world!", db.messageDao().getMessageByTimestamp("chat-d", 5000L)?.content)
            assertEquals(RunDeliveryState.DELIVERED.name, db.engineDao().getRun("run-d1")?.deliveryState)

            // Second delivery is idempotent
            val out2 = coordinator.deliverReconciledOutput(
                runId = RunId("run-d1"),
                expectedChatId = "chat-d",
                expectedBindingId = "bind-d",
                confirmedFinalText = "Hello world!",
                terminalPhase = EngineRunPhase.COMPLETED,
            )
            assertEquals(RunDeliveryOutcome.AlreadyDelivered, out2)

            // Manual edit conflict test on run-d2
            db.messageDao().insertMessage(
                MessageEntity(chatId = "chat-d", sender = "ai", content = "User manually edited text", timestamp = 6000L, orderIndex = 1),
            )
            db.engineDao().insertRunIgnoring(
                EngineRunEntity(
                    runId = "run-d2",
                    bindingId = "bind-d",
                    bindingRevision = 1L,
                    messageTimestamp = 6000L,
                    variantIndex = 0,
                    phase = EngineRunPhase.COMPLETED.name,
                    terminalCode = null,
                    createdAt = 2L,
                    updatedAt = 2L,
                ),
            )
            val conflict = coordinator.deliverReconciledOutput(
                runId = RunId("run-d2"),
                expectedChatId = "chat-d",
                expectedBindingId = "bind-d",
                confirmedFinalText = "Completely different remote text",
                terminalPhase = EngineRunPhase.COMPLETED,
            )
            assertEquals(RunDeliveryOutcome.Skipped("MESSAGE_EDITED_CONFLICT"), conflict)
            assertEquals("User manually edited text", db.messageDao().getMessageByTimestamp("chat-d", 6000L)?.content)
            assertEquals(RunDeliveryState.CONFLICT_SKIPPED.name, db.engineDao().getRun("run-d2")?.deliveryState)
        } finally {
            db.close()
        }
    }

    @Test
    fun `F01 F04 S16 ArtifactReceiptRepository survives restart, deduplicates retries, and handles restoreGeneration`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val tempDir = createTempDirectory("kiyori-artifacts-").toFile()
        try {
            db.chatDao().insertChat(ChatEntity(id = "chat-a", title = "Artifacts"))
            db.engineDao().insertBinding(
                EngineBindingEntity("chat-a", "bind-a", "codex", "chatgpt_plan", "gpt-5.4", 1L, null, 1L),
            )
            db.engineDao().insertRunIgnoring(
                EngineRunEntity(
                    runId = "run-a1",
                    bindingId = "bind-a",
                    bindingRevision = 1L,
                    messageTimestamp = 9000L,
                    variantIndex = 0,
                    phase = EngineRunPhase.COMPLETED.name,
                    terminalCode = null,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )

            var currentRestoreGen = "gen-device-1"
            val repo1 = ArtifactReceiptRepository(
                database = db,
                detailRootDir = File(tempDir, "v2_artifacts"),
                packageName = "com.kiyori.test",
                cipher = FakeXorCipher(),
                restoreGenerationProvider = { currentRestoreGen },
            )
            val receipt = WorkspaceArtifactReceipt(
                receiptId = "rcpt-1",
                chatId = "chat-a",
                runId = RunId("run-a1"),
                callId = "call-write-1",
                rootKey = "root-ws",
                rootAlias = "MyWorkspace",
                environmentKey = "android",
                relativePath = "reports/summary.md",
                fileName = "summary.md",
                action = WorkspaceArtifactAction.CREATED,
                digest = "sha256:abc",
                sizeBytes = 1234L,
                timestampMillis = 9001L,
                isCreate = true,
                verifiedReadback = true,
            )
            assertTrue(repo1.recordReceipt(receipt, messageTimestamp = 9000L, variantIndex = 0, actionKey = "call-write-1"))
            // Duplicate retry MUST NOT create a second row
            assertFalse(repo1.recordReceipt(receipt, messageTimestamp = 9000L, variantIndex = 0, actionKey = "call-write-1"))

            // Simulate cold restart with a fresh repository instance
            val repo2 = ArtifactReceiptRepository(
                database = db,
                detailRootDir = File(tempDir, "v2_artifacts"),
                packageName = "com.kiyori.test",
                cipher = FakeXorCipher(),
                restoreGenerationProvider = { currentRestoreGen },
            )
            val persisted = repo2.observeReceiptsForMessage("chat-a", 9000L, 0).first()
            assertEquals(1, persisted.size)
            assertEquals("summary.md", persisted.single().fileName)
            assertEquals("reports/summary.md", persisted.single().relativePath)
            assertTrue(persisted.single().verifiedReadback)

            // Simulate backup restore onto a new device (restoreGeneration changes)
            currentRestoreGen = "gen-device-2"
            val restored = repo2.observeReceiptsForMessage("chat-a", 9000L, 0).first()
            assertEquals(1, restored.size)
            assertEquals("summary.md", restored.single().fileName)
            assertFalse("Restored receipt without local workspace grant must NOT claim verifiedReadback", restored.single().verifiedReadback)
            assertEquals("", restored.single().rootKey)

            // Chat deletion cleans up both Room rows and encrypted detail files
            repo2.onChatDeleted("chat-a")
            assertTrue(repo2.getReceiptsForChat("chat-a").isEmpty())
            assertTrue(File(tempDir, "v2_artifacts").listFiles().orEmpty().isEmpty())
        } finally {
            db.close()
            tempDir.deleteRecursively()
        }
    }
}
