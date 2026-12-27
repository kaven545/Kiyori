package com.kiyori.data.repository

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.ai.assistance.operit.data.converter.ExportFormat
import com.ai.assistance.operit.data.dao.MessageDao
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.*
import com.kiyori.data.agent.ChatTaskDraft
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.GoalStatus
import com.kiyori.data.audit.*
import com.kiyori.platform.storage.KiyoriBackupPaths
import com.kiyori.runtime.chat.ConversationCompactionCommitDecision
import com.kiyori.runtime.chat.ConversationCompactionContract
import com.kiyori.runtime.chat.ConversationCompactionPlanResult
import com.kiyori.runtime.chat.ConversationCompactionRouteIdentity
import com.kiyori.runtime.chat.ConversationCompactionUsage
import com.kiyori.runtime.chat.ConversationToolResultPruningReport
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.lang.reflect.InvocationTargetException
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Room/磁盘和仓储均为真实对象；只在精确 IO 边界注入错误，避免预取消导致的假阳性。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class ChatHistoryManagerHardeningTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun committedSummaryPreservesProjectFoldersGoalAndAiTasks() = withManager { chats, db ->
        withContext(Dispatchers.IO) {
            val id = "chat"
            val projectPath = "/storage/emulated/0/Research"
            chats.updateChatWorkspace(id, projectPath, "android")
            val repo = ConversationWorkspaceRepository(db)
            val project = repo.projects.createProject(
                title = "Research",
                folderPaths = listOf(projectPath),
                description = "Keep attribution",
                linkChatId = id,
            )
            repo.setGoal(id, "交付分析报告", "核对原始出处", GoalStatus.ACTIVE)
            repo.replaceTasks(
                id,
                listOf(
                    ChatTaskDraft("核对来源", ChatTaskStatus.DONE),
                    ChatTaskDraft("撰写报告", ChatTaskStatus.IN_PROGRESS),
                ),
            )
            val start = System.currentTimeMillis() - 100_000
            suspend fun send(who: String, text: String, time: Long) = chats.addMessage(
                id, ChatMessage(who, text, timestamp = time, completedAt = time + 1),
            )
            send("user", "只写本地报告", start)
            val evidence = send("ai", "已核对 A，文件尚未创建", start + 10)
            repeat(16) { i ->
                val at = start + 100L + 100L * i
                send("user", "第 $i 批记录 · " + "source ".repeat(160), at)
                send("ai", "核对第 $i 批完成", at + 20)
            }
            val route = ConversationCompactionRouteIdentity(
                "fixture", 0, "OPENAI", ApiProtocol.OPENAI_CHAT_COMPLETIONS, "fixture-model",
            )
            val history = chats.loadRuntimeChatMessagesForCompaction(id)
            val range = (ConversationCompactionContract.plan(
                id, history, route, preserveLatestTurn = true,
            ) as ConversationCompactionPlanResult.Ready).plan
            assertTrue(range.sourceMessages.any { it.timestamp == evidence.timestamp })
            val result = chats.commitConversationCompaction(
                range.snapshot,
                ChatMessage("summary", "上下文已压缩", timestamp = start + 1570),
                ConversationCompactionUsage("fixture-model", 0, 0, 0),
                ConversationToolResultPruningReport(), route,
            )
            assertTrue(result.decision is ConversationCompactionCommitDecision.Allow)
            val compacted = chats.loadRuntimeChatMessagesForCompaction(id)
            assertEquals("summary", compacted.first().sender)
            assertFalse(compacted.any { it.timestamp == evidence.timestamp })
            assertEquals(history.last().timestamp, compacted.last().timestamp)

            val snapshot = repo.observeWorkspaceSnapshot(id).first()!!
            assertEquals(project.projectId, snapshot.projectWithFolders?.project?.projectId)
            assertEquals(listOf(projectPath), snapshot.projectWithFolders?.folders?.map { it.path })
            assertEquals("交付分析报告", snapshot.plan.goal?.title)
            assertEquals(listOf("核对来源", "撰写报告"), snapshot.plan.tasks.map { it.title })
            assertEquals(ChatTaskStatus.IN_PROGRESS, snapshot.plan.inProgressTask?.taskStatus)
            val promptCtx = repo.buildPromptContext(id, useEnglish = false)
            assertTrue("Research" in promptCtx && "交付分析报告" in promptCtx && "撰写报告" in promptCtx)
        }
    }

    @Test fun locatorReadsVisibleUnicodeAcrossPagesAndSkipsHiddenData() = withManager { manager, _ ->
        repeat(32) { index ->
            manager.addMessage("chat", ChatMessage("user", "记录 $index", timestamp = index + 1L))
        }
        manager.addMessage("chat", ChatMessage("user", "未公开文本", timestamp = 33L,
            displayMode = ChatMessageDisplayMode.HIDDEN_PLACEHOLDER))
        manager.addMessage("chat", ChatMessage("ai",
            "<think>" + "🌙".repeat(33000) + "未公开文本</think>末尾可见", timestamp = 34L))
        val rows = manager.loadVisibleLocatorPreviews("chat", "")
        assertEquals(34, rows.size)
        assertEquals("", rows[32].previewContent)
        assertEquals("末尾可见", rows.last().previewContent)
        assertTrue(manager.loadVisibleLocatorPreviews("chat", "未公开文本").isEmpty())
        assertEquals(33, manager.loadVisibleLocatorPreviews("chat", "末尾").single().messageIndex)
    }

    @Test fun roomQueriesAndWritesPreserveCancellationAndOrdinaryResults() = withManager { manager, database ->
        assertEquals(emptyMap<String, Int>(), manager.getMessageCountsByChatId())
        manager.addMessage("chat", ChatMessage(sender = "user", content = "真实 Room 正文", timestamp = 2L))
        assertEquals(1, manager.getMessageCountsByChatId()["chat"])
        assertEquals("真实 Room 正文", manager.loadChatMessages("chat").single().content)
        val dao = mock<MessageDao>()
        whenever(dao.getMessageCountsByChatId()).thenThrow(CancellationException("dao-cancel"))
        val field = ChatHistoryManager::class.java.getDeclaredField("messageDao").apply { isAccessible = true }
        field.set(manager, dao)
        expectCancellation { manager.getMessageCountsByChatId() }
        org.mockito.kotlin.doAnswer { throw IOException("ordinary-io") }.whenever(dao).getMessageCountsByChatId()
        assertEquals(emptyMap<String, Int>(), manager.getMessageCountsByChatId())
        whenever(dao.getMaxOrderIndex("chat")).thenThrow(CancellationException("write-cancel"))
        expectCancellation { manager.addMessage("chat", ChatMessage(sender = "user", content = "不能写入", timestamp = 3L)) }
        field.set(manager, database.messageDao())
        val contentDao = org.mockito.kotlin.spy(database.chatContentDao())
        whenever(contentDao.getMessagesForChat("chat")).thenThrow(CancellationException("query-cancel"))
        ChatHistoryManager::class.java.getDeclaredField("chatContentDao").apply { isAccessible = true; set(manager, contentDao) }
        expectCancellation { manager.loadChatMessages("chat") }
        expectCancelledJob { manager.loadChatMessages("chat") }
        expectCancelledJob { manager.addMessage("chat", ChatMessage(sender = "user", content = "不能写入", timestamp = 3L)) }
        assertEquals(1, database.messageDao().getMessageCountsByChatId().single().count)
    }

    @Test fun sameChatUsesOneMutexAndActuallySerializesContenders() = withManager { manager, _ ->
        val method = ChatHistoryManager::class.java.getDeclaredMethod("chatMutex", String::class.java).apply { isAccessible = true }
        val seen = ConcurrentLinkedQueue<Mutex>()
        var count = 0
        coroutineScope {
            (1..64).map {
                async(Dispatchers.Default) {
                    val mutex = method.invoke(manager, "contended") as Mutex
                    seen.add(mutex)
                    mutex.withLock { val previous = count; yield(); count = previous + 1 }
                }
            }.awaitAll()
        }
        assertEquals(64, count)
        assertTrue(seen.all { it === seen.first() })
        assertNotSame(seen.first(), method.invoke(manager, "other"))
    }

    @Test fun jsonExporterWritesValidArchiveAndDeletesPartialOnCancellation() = withManager { manager, _ ->
        val successful = File(temporary.root, "success.json")
        invoke(manager, "exportOperitArchiveJsonStream", successful, emptyList<ChatHistory>())
        assertEquals("operit_chat_archive", org.json.JSONObject(successful.readText()).getString("archiveType"))
        // 真实 JSON 写入已经创建文件，随后在审计读取边界注入取消。
        val audit = mock<ConversationAuditRepository>()
        whenever(audit.reconstructLegacyAuditIfNeeded("chat")).thenThrow(CancellationException("archive-cancel"))
        ChatHistoryManager::class.java.getDeclaredField("conversationAuditRepository").apply {
            isAccessible = true; set(manager, audit)
        }
        val partial = File(temporary.root, "cancel.json")
        expectCancellation { invoke(manager, "exportOperitArchiveJsonStream", partial, listOf(history())) }
        assertFailedExportDisposition(partial)
    }

    @Test fun writerFailureClosesRealHandleAndDeletesPartialTarget() = runBlocking {
        var opened: OutputStream? = null
        for (cancel in listOf(true, false)) {
            val target = File(temporary.root, "broken-$cancel.zip")
            val write: suspend (OutputStream) -> Unit = { output ->
                opened = output
                ZipOutputStream(output).use { zip ->
                    zip.putNextEntry(ZipEntry("chat.md"))
                    zip.write("实际 ZIP 正文".toByteArray())
                    assertTrue(target.exists())
                    if (cancel) throw CancellationException("zip-cancel") else throw IOException("write-failed")
                }
            }
            try {
                writeChatExportFile(target, write = write)
                fail("write failure was swallowed")
            } catch (expected: Exception) {
                if (cancel) assertTrue(expected is CancellationException) else assertEquals("write-failed", expected.message)
            }
            assertFailedExportDisposition(target)
            try { requireNotNull(opened).write(1); fail("stream is still open") }
            catch (_: IOException) { /* 底层句柄已关闭。 */ }
        }
    }

    @Test fun bothExportEntrancesReturnReadableFilesAndKeepZipEntriesDistinct() = withManager { manager, db ->
        db.chatDao().insertChat(ChatEntity(id = "one", title = "a/b"))
        db.chatDao().insertChat(ChatEntity(id = "two", title = "a:b"))
        db.chatDao().insertChat(ChatEntity(id = "member", title = "child", isSubagent = true))
        val selected = setOf("one", "two", "member")
        for (format in ExportFormat.values()) {
            val all = File(requireNotNull(manager.exportChatHistoriesToDownloads(format)))
            val original = all.readBytes()
            val result = requireNotNull(manager.exportChatHistoriesToDownloads(selected, format, null))
            val subset = File(result.filePath)
            assertEquals(2, result.chatCount)
            assertNotEquals(all, subset)
            assertArrayEquals(original, all.readBytes())
            assertTrue(original.isNotEmpty())
            when (format) {
                ExportFormat.JSON, ExportFormat.CSV -> {
                    assertEquals("json", subset.extension)
                    val chats = org.json.JSONObject(subset.readText()).getJSONArray("chats")
                    assertEquals(2, chats.length())
                    assertEquals(setOf("one", "two"), (0..1).map { chats.getJSONObject(it).getString("id") }.toSet())
                }
                ExportFormat.MARKDOWN -> ZipFile(subset).use { zip ->
                    assertEquals(2, zip.size())
                    assertEquals(setOf("a_b.md", "a_b (1).md"), zip.entries().asSequence().map { it.name }.toSet())
                }
                ExportFormat.HTML, ExportFormat.TXT -> {
                    val text = subset.readText()
                    assertTrue(text.contains("a/b"))
                    assertTrue(text.contains("a:b"))
                    assertFalse(text.contains("fixture"))
                }
            }
        }
    }

    @Test fun longTextMidWriteCancellationAndIoFailureDeletePartialFiles() = withManager { manager, _ ->
        manager.addMessage("chat", ChatMessage(sender = "user", content = "长正文".repeat(110_000), timestamp = 2L))
        for (format in listOf(ExportFormat.TXT, ExportFormat.HTML)) {
            for (cancel in listOf(true, false)) {
                val target = File(temporary.root, "$format-$cancel")
                var interrupted = false
                val callback: (ChatExportProgress) -> Unit = { progress ->
                    if (progress.processedCharacters > 0) {
                        assertTrue("must fail after creating target", target.exists())
                        interrupted = true
                        if (cancel) throw CancellationException("mid-text") else throw IOException("mid-text-io")
                    }
                }
                try {
                    invoke(manager, "exportLongTextHistories", target, format, listOf(history()), 1, 330_000L, callback)
                    fail("writer failure was swallowed")
                } catch (expected: Exception) {
                    if (cancel) assertTrue(expected is CancellationException) else assertTrue(expected is IOException)
                }
                assertTrue(interrupted)
                assertFailedExportDisposition(target)
            }
        }
    }

    @Test fun streamingImportClosesReaderAndChecksCancellationBetweenEmptyChats() = withManager { manager, _ ->
        var closed = false
        val job = Job()
        val stream = object : ByteArrayInputStream("[{},{}]".toByteArray()) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val result = super.read(buffer, offset, length)
                job.cancel(CancellationException("during-read"))
                return result
            }
            override fun close() { closed = true; super.close() }
        }
        expectCancellation {
            withContext(job) { invoke(manager, "importOperitChatHistoriesStream", stream, mutableSetOf<String>()) }
        }
        assertTrue(closed)
        job.cancel()
        val valid = """[{"id":"empty","title":"空会话","messages":[]}]"""
        val result = invoke(manager, "importOperitChatHistoriesStream", ByteArrayInputStream(valid.toByteArray()), mutableSetOf<String>()) as ChatImportResult
        assertEquals(1, result.skipped)
    }

    @Test fun alreadyCancelledCallsCannotCreateExportTargets() = withManager { manager, _ ->
        val file = File(temporary.root, "never-created.json")
        expectCancelledJob { invoke(manager, "exportOperitArchiveJsonStream", file, emptyList<ChatHistory>()) }
        assertFalse(file.exists())
    }

    @Test fun actualJobCancellationDuringLongTextRemovesTarget() = withManager { manager, _ ->
        manager.addMessage("chat", ChatMessage(sender = "user", content = "正文".repeat(160_000), timestamp = 2L))
        val target = File(temporary.root, "job-cancel.txt")
        val job = Job()
        var cancelledDuringWrite = false
        val progress: (ChatExportProgress) -> Unit = {
            if (it.processedCharacters > 0) {
                assertTrue(target.exists())
                cancelledDuringWrite = true
                job.cancel(CancellationException("actual-job-cancel"))
            }
        }
        expectCancellation {
            withContext(job) {
                invoke(manager, "exportLongTextHistories", target, ExportFormat.TXT, listOf(history()), 1, 320_000L, progress)
            }
        }
        assertTrue(cancelledDuringWrite)
        assertFailedExportDisposition(target)
    }

    @Test fun publicDownloadsExportCleansFailureAndPreservesNullVersusCancellation() = withManager { manager, database ->
        database.messageDao().insertMessage(MessageEntity(chatId = "chat", sender = "user", content = "长".repeat(4_000_000), timestamp = 2L, orderIndex = 0))
        val directory = KiyoriBackupPaths.chatDir()
        for (cancel in listOf(true, false)) {
            val originalFiles = directory.listFiles().orEmpty().map { it.name }.toSet()
            var partial: File? = null
            val callback: (ChatExportProgress) -> Unit = {
                if (it.processedCharacters > 0) {
                    partial = directory.listFiles().orEmpty().single { file -> file.name !in originalFiles }
                    if (cancel) throw CancellationException("public-export-cancel") else throw IOException("public-export-io")
                }
            }
            if (cancel) {
                expectCancellation { manager.exportChatHistoriesToDownloads(setOf("chat"), ExportFormat.TXT, callback) }
            } else {
                assertNull(manager.exportChatHistoriesToDownloads(setOf("chat"), ExportFormat.TXT, callback))
            }
            val target = requireNotNull(partial)
            assertFailedExportDisposition(target)
            val remaining = directory.listFiles().orEmpty().map { it.name }.toSet()
            assertEquals(originalFiles, remaining - target.name)
        }
    }

    private fun assertFailedExportDisposition(target: File) {
        // 同一测试文件系统若不提供文件键，不能凭名称或时间删除候选。
        val parent = requireNotNull(target.parentFile)
        if (Files.readAttributes(parent.toPath(), BasicFileAttributes::class.java).fileKey() == null) {
            assertTrue(target.isFile)
        } else {
            assertFalse(target.exists())
        }
    }

    private fun history() = ChatHistory(id = "chat", title = "fixture", messages = emptyList())

    private suspend fun expectCancellation(block: suspend () -> Unit) {
        try { block(); fail("CancellationException was swallowed") }
        catch (_: CancellationException) { }
    }

    private suspend fun expectCancelledJob(block: suspend () -> Unit) {
        val job = Job().apply { cancel() }
        expectCancellation { withContext(job) { block() } }
    }

    private suspend fun invoke(owner: Any, name: String, vararg arguments: Any?): Any? =
        suspendCoroutineUninterceptedOrReturn { continuation ->
            val method = owner.javaClass.declaredMethods.single { it.name == name && it.parameterCount == arguments.size + 1 }
                .apply { isAccessible = true }
            try { method.invoke(owner, *arguments, continuation) }
            catch (wrapped: InvocationTargetException) { throw wrapped.targetException }
        }

    private fun withManager(block: suspend (ChatHistoryManager, AppDatabase) -> Unit) = runBlocking {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val context: Application = RuntimeEnvironment.getApplication()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val crypto = TestCrypto()
        val audit = ConversationAuditRepository::class.java.getDeclaredConstructor(AppDatabase::class.java,
            ConversationAuditPayloadStore::class.java, ConversationAuditCrypto::class.java).apply { isAccessible = true }
            .newInstance(database, ConversationAuditPayloadStore(context, crypto), crypto)
        val dbField = AppDatabase::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val auditField = ConversationAuditRepository::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val oldDb = dbField.get(null)
        val oldAudit = auditField.get(null)
        dbField.set(null, database)
        auditField.set(null, audit)
        val manager = ChatHistoryManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(context)
        try {
            database.chatDao().insertChat(ChatEntity(id = "chat", title = "fixture", createdAt = 1L, updatedAt = 1L))
            block(manager, database)
        } finally {
            val scope = ChatHistoryManager::class.java.getDeclaredField("managerScope").apply { isAccessible = true }.get(manager) as CoroutineScope
            scope.coroutineContext[Job]!!.cancelAndJoin()
            dbField.set(null, oldDb)
            auditField.set(null, oldAudit)
            database.close()
        }
    }

    /** 标准 JCA 加密夹具；不依赖 Android Keystore，审计和 Room 所有权保持真实。 */
    private class TestCrypto : ConversationAuditCrypto {
        private val key = KeyGenerator.getInstance("AES").apply { init(128) }.generateKey()
        private val signing = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        override fun encrypt(plaintext: ByteArray): ConversationAuditEncryptedBytes {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            return ConversationAuditEncryptedBytes(cipher.doFinal(plaintext), Base64.getEncoder().encodeToString(cipher.iv), "AES/GCM/NoPadding", "test-only")
        }
        override fun decrypt(ciphertext: ByteArray, nonceBase64: String, keyAlias: String): ByteArray =
            Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.getDecoder().decode(nonceBase64))); doFinal(ciphertext) }
        override fun sign(value: ByteArray) = ConversationAuditSignature(
            Signature.getInstance("SHA256withECDSA").run { initSign(signing.private); update(value); Base64.getEncoder().encodeToString(sign()) },
            requireSigningPublicKeyBase64(), "SHA256withECDSA")
        override fun requireSigningPublicKeyBase64() = Base64.getEncoder().encodeToString(signing.public.encoded)
        override fun verify(value: ByteArray, signatureBase64: String, publicKeyBase64: String, algorithm: String) =
            Signature.getInstance(algorithm).run { initVerify(signing.public); update(value); verify(Base64.getDecoder().decode(signatureBase64)) }
    }
}
