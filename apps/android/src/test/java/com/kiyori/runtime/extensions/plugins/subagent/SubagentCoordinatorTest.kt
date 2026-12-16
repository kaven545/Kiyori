package com.kiyori.runtime.extensions.plugins.subagent

import android.app.Application
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentApprovalMode
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.data.audit.ConversationAuditEventRequest
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.data.agent.SubagentBusyReason
import com.kiyori.data.agent.SubagentLivePhase
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentOnBusyPolicy
import com.kiyori.data.agent.SubagentRepository
import com.kiyori.data.agent.SubagentSessionEntity
import com.kiyori.data.agent.SubagentSpawnType
import com.kiyori.platform.services.ChatServiceCore
import com.kiyori.platform.services.core.ChatTurnSubmissionReceipt
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 运行真实调度器和 Room，只替换远程请求所在的服务边界。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class SubagentCoordinatorTest {
    private val requests = Channel<ChatTurnSubmissionReceipt>(Channel.UNLIMITED)
    private val cancelled = Channel<Long>(Channel.UNLIMITED)

    private fun fixture(test: suspend CoroutineScope.(SubagentRuntimeCoordinator) -> Unit) = runBlocking {
        val context: Application = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val owner = SupervisorJob()
        val core = mock<ChatServiceCore>()
        val repository = SubagentRepository(db)
        try {
            ApiPreferences.getInstance(context).saveSubagentMaxConcurrent(1)
            db.chatDao().insertChat(
                ChatEntity(id = "root", title = "root", createdAt = 1, updatedAt = 1, subagentModeEnabled = true)
            )
            for (id in listOf("a", "b")) {
                db.chatDao().insertChat(
                    ChatEntity(id = id, title = id, createdAt = 1, updatedAt = 1, isSubagent = true,
                        workspace = "/sdcard/project", inputTokens = 73, outputTokens = 12)
                )
                repository.registerSubagent(
                    SubagentSessionEntity(
                        childChatId = id, parentChatId = "root", rootChatId = "root", depth = 1,
                        mode = SubagentMode.CONTINUABLE.wire, spawnType = SubagentSpawnType.FRESH.wire,
                        taskLabel = id, createdAt = 1, updatedAt = 1,
                    )
                )
                var sequence = 0L
                whenever(core.submitUserMessage(
                    chatIdOverride = id, messageTextOverride = "task", allowBackgroundSummary = true,
                )).thenAnswer {
                    val receipt = ChatTurnSubmissionReceipt(id, id, ++sequence)
                    doAnswer {
                        cancelled.trySend(receipt.turnId)
                        receipt.completeTerminal(InputProcessingState.Idle)
                        Unit
                    }.whenever(core).cancelMessage(id, receipt.turnId)
                    requests.trySend(receipt)
                    CompletableDeferred<ChatTurnSubmissionResult>(ChatTurnSubmissionResult.Accepted(receipt))
                }
            }
            val coordinator = SubagentRuntimeCoordinator(
                context, CoroutineScope(owner + Dispatchers.IO), lazyOf(repository), { core },
            )
            withTimeout(15_000) { test(coordinator) }
        } finally {
            owner.cancelAndJoin()
            db.close()
        }
    }

    private fun fileTool(name: String, path: String = "/sdcard/project/note.txt") =
        AITool(name, listOf(ToolParameter("path", path)))

    @Test
    fun missingWorkspaceFailsBeforeDispatchAndBoundChildChecksRealTargets() = fixture { coordinator ->
        val result = coordinator.spawnOrFork("root", "task", "task", SubagentMode.ONE_SHOT,
            SubagentSpawnType.FRESH, wait = true, requestedPermissionProfile = SubagentPermissionProfile.WORKSPACE_WRITE)
        assertEquals("missing_workspace", result.getString("stop_reason"))
        assertTrue(requests.tryReceive().isFailure)
        assertEquals(null, coordinator.evaluateToolAccess("a", fileTool("create_file")))
        assertTrue(coordinator.evaluateToolAccess("a", fileTool("create_file", "/sdcard/project/../other"))
            .orEmpty().startsWith("sandbox_violation:"))
        assertTrue(coordinator.evaluateToolAccess("a", "spawn_subagent") != null)
        assertTrue(coordinator.evaluateToolAccess("a", "execute_shell") != null)
    }

    @Test
    fun askOverrideRequiresExplicitLocalExemption() = fixture { coordinator ->
        val prefs = ApiPreferences.getInstance(RuntimeEnvironment.getApplication())
        val read = fileTool("read_file")
        val repo = coordinator.repository
        val profile = SubagentPermissionProfile.WORKSPACE_WRITE
        repo.updatePermissionPolicy("a", profile, SubagentApprovalMode.ASK_WRITES_ONLY)
        assertEquals(null, coordinator.evaluateApprovalOverride("a", read))
        prefs.saveSubagentAskWritesOnlyReadExempt(true)
        try {
            assertEquals(true, coordinator.evaluateApprovalOverride("a", read))
            assertEquals(null, coordinator.evaluateApprovalOverride("a", AITool("visit_web")))
            assertEquals(null, coordinator.evaluateApprovalOverride("a", fileTool("create_file")))
            repo.updatePermissionPolicy("a", profile, SubagentApprovalMode.AUTO_ALLOW)
            assertEquals(null, coordinator.evaluateApprovalOverride("a", read))
        } finally {
            prefs.saveSubagentAskWritesOnlyReadExempt(false)
        }
    }

    @Test
    fun followUpReadsConfiguredBudgetAndCancelsOnlyItsReceipt() = fixture { coordinator ->
        val prefs = ApiPreferences.getInstance(RuntimeEnvironment.getApplication())
        prefs.saveSubagentMaxTokensPerTurn(100)
        try {
            val result = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
            val receipt = requests.receive()
            coordinator.recordSubagentModelStep("a", 80, 20)
            val outcome = result.await()
            assertEquals("failed", outcome.getString("status"))
            assertEquals("max_tokens", outcome.getString("stop_reason"))
            assertEquals(1, outcome.getInt("consumed_steps"))
            assertEquals(receipt.turnId, cancelled.receive())
        } finally {
            prefs.saveSubagentMaxTokensPerTurn(ApiPreferences.DEFAULT_SUBAGENT_MAX_TOKENS)
        }
    }

    @Test
    fun accessChecksRespectProfilesListsAndGlobalSwitch() = fixture { coordinator ->
        val repo = coordinator.repository
        val prefs = ApiPreferences.getInstance(RuntimeEnvironment.getApplication())
        val tools = listOf("read_file", "write_file", "open_app")
        for ((profile, count) in listOf(
            SubagentPermissionProfile.NO_TOOLS to 0,
            SubagentPermissionProfile.READ_ONLY to 1,
            SubagentPermissionProfile.WORKSPACE_WRITE to 2,
            SubagentPermissionProfile.FULL to 3,
        )) {
            assertTrue(repo.updatePermissionPolicy("a", profile))
            assertEquals(profile.wire, tools.take(count), tools.filter { coordinator.evaluateToolAccess("a", fileTool(it)) == null })
        }
        prefs.saveEnableTools(false)
        try {
            assertTrue(tools.all { coordinator.evaluateToolAccess("a", fileTool(it)) != null })
        } finally {
            prefs.saveEnableTools(true)
        }
        assertTrue(repo.updatePermissionPolicy("a", SubagentPermissionProfile.FULL,
            allowedTools = listOf("read_file", "write_file"), deniedTools = listOf("write_file")))
        assertEquals(listOf("read_file"), tools.filter { coordinator.evaluateToolAccess("a", fileTool(it)) == null })
        assertEquals(null, coordinator.evaluateToolAccess("root", "open_app"))
    }

    @Test
    fun nestedPolicyRechecksParentsAfterEditsAndDeniesDisjointLists() = fixture { coordinator ->
        val repo = coordinator.repository
        repo.registerSubagent(requireNotNull(repo.getSubagent("b")).copy(
            parentChatId = "a", depth = 2, permissionProfile = SubagentPermissionProfile.FULL.wire,
            approvalMode = SubagentApprovalMode.AUTO_ALLOW.wire,
        ))
        assertEquals(null, coordinator.evaluateToolAccess("b", fileTool("write_file")))
        assertTrue(repo.updatePermissionPolicy("a", SubagentPermissionProfile.READ_ONLY,
            allowedTools = listOf("read_file")))
        assertTrue(coordinator.evaluateToolAccess("b", fileTool("write_file")) != null)
        assertEquals(SubagentApprovalMode.INHERIT, coordinator.getEffectivePolicy("b")?.approvalMode)
        assertTrue(repo.updatePermissionPolicy("b", SubagentPermissionProfile.FULL,
            allowedTools = listOf("list_files")))
        assertTrue(listOf("read_file", "list_files").all { coordinator.evaluateToolAccess("b", it) != null })
    }

    @Test
    fun concurrentCreationAuditReconstructionAndCleanupPreserveEveryEvent() = runBlocking {
        val context: Application = RuntimeEnvironment.getApplication()
        val db = AppDatabase.getDatabase(context)
        val history = ChatHistoryManager.getInstance(context)
        val audit = ConversationAuditRepository.from(context)
        val root = "stress-root"
        db.chatDao().insertChat(ChatEntity(id = root, title = root, createdAt = 1, updatedAt = 1))
        val request = ConversationAuditEventRequest(root, "SESSION", "TEST_APPEND", "KIYORI", "stress")
        // 先建立现代审计，重建检查应直通，避免依赖设备签名密钥。
        audit.appendEvent(request)
        val children = withTimeout(30_000) {
            val start = CompletableDeferred<Unit>()
            val creators = List(12) { index ->
                async(Dispatchers.IO) {
                    start.await()
                    val child = history.createSubagentChat(root, root, 1, "task-$index")
                    assertEquals(1L, audit.reconstructLegacyAuditIfNeeded(child.childChatId).eventCount)
                    child.childChatId
                }
            }
            repeat(4) {
                launch(Dispatchers.IO) {
                    start.await()
                    repeat(8) {
                        audit.appendEvent(request)
                        audit.reconstructLegacyAuditIfNeeded(root)
                    }
                }
            }
            launch(Dispatchers.IO) {
                start.await()
                repeat(8) { audit.cleanupUnreferencedPayloads() }
            }
            start.complete(Unit)
            creators.awaitAll()
        }
        assertEquals(children.toSet(), SubagentRepository(db).getDirectChildren(root).map { it.childChatId }.toSet())
        val events = audit.getRecentEventsForChats(children + root)
        assertEquals((1L..33L).toList(), events.filter { it.chatId == root }.map { it.sequenceNumber }.sorted())
        assertEquals(12, events.count { it.eventType == "SUBAGENT_CREATED" && it.sourceChatId == root })
    }

    private fun ChatTurnSubmissionReceipt.finish() =
        completeTerminal(InputProcessingState.Completed, ChatMessage("ai", "answer", timestamp = 2))

    @Test
    fun synchronousCompletionAllowsImmediateFollowUpAndPreservesSettledResult() = fixture { coordinator ->
        repeat(2) {
            val result = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
            requests.receive().finish()
            val outcome = result.await()
            assertEquals("completed", outcome.getString("status"))
            assertEquals(73L, outcome.getJSONObject("usage").getLong("input_tokens"))
            assertEquals(SubagentLivePhase.IDLE, coordinator.getLivePhase("a"))
            val stopped = coordinator.interruptSubagent("root", "a")
            assertFalse(stopped.getBoolean("interrupted"))
            assertEquals("completed", stopped.getString("status"))
        }
        assertTrue(cancelled.tryReceive().isFailure)
    }

    @Test
    fun busyRejectionPreservesOneShotUntilAcceptedFollowUp() = fixture { coordinator ->
        val repo = coordinator.repository
        repo.registerSubagent(requireNotNull(repo.getSubagent("a")).copy(mode = SubagentMode.ONE_SHOT.wire))
        coordinator.messageSubagent("root", "a", "task", wait = false)
        val first = requests.receive()
        val rejected = runCatching { coordinator.messageSubagent("root", "a", "task", true) }.exceptionOrNull()
        assertTrue(rejected is SubagentBusyException)
        assertEquals(SubagentMode.ONE_SHOT, repo.getSubagent("a")?.subagentMode)
        first.finish()
        repo.observeSubagent("a").first { it?.runStatus?.isTerminal == true }
        val followUp = async { coordinator.messageSubagent("root", "a", "task", true) }
        requests.receive().finish()
        assertEquals("completed", followUp.await().getString("status"))
        assertEquals(SubagentMode.CONTINUABLE, repo.getSubagent("a")?.subagentMode)
    }

    @Test
    fun queuedInterruptUnblocksItsWaiterAndLeavesTheRunningTurnAlone() = fixture { coordinator ->
        coordinator.messageSubagent("root", "a", "task", wait = false)
        val active = requests.receive()
        val queued = async { coordinator.messageSubagent("root", "b", "task", wait = true) }
        coordinator.livePhaseByChatId.first { it["b"] == SubagentLivePhase.QUEUED }
        assertTrue(coordinator.interruptSubagent("root", "b").getBoolean("interrupted"))
        assertEquals("cancelled", queued.await().getString("status"))
        assertFalse(active.terminalStateDeferred.isCompleted)
        assertTrue(cancelled.tryReceive().isFailure)
        assertTrue(requests.tryReceive().isFailure)
        active.finish()
        val snapshot = coordinator.checkSubagent("root", null, waitTimeoutSec = 3)
        assertEquals(0, snapshot.getInt("running_count"))
        assertEquals(0, snapshot.getInt("queued_count"))
    }

    @Test
    fun backgroundTerminalCanBeCollectedAndFollowedUpWithoutDelay() = fixture { coordinator ->
        coordinator.messageSubagent("root", "a", "task", wait = false)
        requests.receive().finish()
        coordinator.repository.observeSubagent("a").first { it?.runStatus?.isTerminal == true }
        val children = coordinator.checkSubagent("root", null).getJSONArray("subagents")
        val child = (0 until children.length()).map { children.getJSONObject(it) }
            .single { it.getString("subagent_id") == "a" }
        assertEquals("completed", child.getString("status"))
        assertEquals(12L, child.getJSONObject("usage").getLong("output_tokens"))
        val next = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
        requests.receive().finish()
        assertEquals("completed", next.await().getString("status"))
    }

    @Test
    fun busyPoliciesRejectWaitAndInterruptOnlyTheOwnedTurn() = fixture { coordinator ->
        coordinator.messageSubagent("root", "a", "task", wait = false)
        val first = requests.receive()
        val rejection = runCatching { coordinator.messageSubagent("root", "a", "task", true) }.exceptionOrNull()
        assertEquals(SubagentBusyReason.RUNNING, (rejection as SubagentBusyException).busyReason)
        val wait = async {
            coordinator.messageSubagent("root", "a", "task", true, SubagentOnBusyPolicy.WAIT)
        }
        kotlinx.coroutines.yield()
        assertTrue(requests.tryReceive().isFailure)
        first.finish()
        val second = requests.receive()
        val replacement = async {
            coordinator.messageSubagent("root", "a", "task", true, SubagentOnBusyPolicy.INTERRUPT_AND_SEND)
        }
        assertEquals(second.turnId, cancelled.receive())
        assertEquals("cancelled", wait.await().getString("status"))
        requests.receive().finish()
        assertEquals("completed", replacement.await().getString("status"))
    }
}
