package com.kiyori.runtime.extensions.plugins.subagent

import android.app.Application
import com.ai.assistance.operit.core.tools.StringResultData
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import org.json.JSONObject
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
import com.kiyori.data.agent.SubagentRunStatus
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
import org.mockito.Mockito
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

    private fun fixture(
        clock: () -> Long = { System.nanoTime() / 1_000_000L },
        test: suspend CoroutineScope.(SubagentRuntimeCoordinator) -> Unit,
    ) = runBlocking {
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
                        permissionProfile = SubagentPermissionProfile.WORKSPACE_WRITE.wire,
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
                context, CoroutineScope(owner + Dispatchers.IO), lazyOf(repository), { core }, clock,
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
    fun strictDispatchRejectsUnavailableCapabilitiesBeforeCreatingAnyChild() = fixture { coordinator ->
        val initialIds = coordinator.repository.getDirectChildren("root").map { it.childChatId }.toSet()
        for (type in SubagentSpawnType.entries) {
            val result = coordinator.spawnOrFork(
                "root", "task", "task", SubagentMode.CONTINUABLE, type, wait = false,
                requestedPermissionProfile = SubagentPermissionProfile.FULL,
                requiredTools = listOf("calculate", "unknown_tool"),
            )
            assertEquals("required_capability_unavailable", result.getString("stop_reason"))
            assertEquals("calculate", result.getJSONArray("missing_capability").getString(0))
            assertEquals(0, result.getInt("consumed_steps"))
            val legacy = coordinator.spawnOrFork(
                "root", "task", "task", SubagentMode.CONTINUABLE, type, wait = true,
                requestedPermissionProfile = SubagentPermissionProfile.WORKSPACE_WRITE,
                readOnlyTools = true, requireRequestedProfile = true,
            )
            assertEquals("required_capability_unavailable", legacy.getString("stop_reason"))
            assertEquals("legacy_read_only", legacy.getJSONArray("restriction_reasons").getString(0))
            assertEquals("skipped_after_restriction", legacy.getString("workspace_check"))
        }
        assertEquals(initialIds, coordinator.repository.getDirectChildren("root").map { it.childChatId }.toSet())
        assertTrue(requests.tryReceive().isFailure)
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
        prefs.saveSubagentMaxTokensPerTurn(ApiPreferences.MIN_SUBAGENT_MAX_TOKENS)
        try {
            val result = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
            val receipt = requests.receive()
            coordinator.recordSubagentModelStep("a", ApiPreferences.MIN_SUBAGENT_MAX_TOKENS - 20L, 20)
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
        val followUpOutcome = followUp.await()
        assertEquals("completed", followUpOutcome.getString("status"))
        assertEquals(SubagentMode.CONTINUABLE.wire, followUpOutcome.getString("mode"))
        assertEquals(SubagentMode.CONTINUABLE, repo.getSubagent("a")?.subagentMode)
    }

    @Test
    fun queuedInterruptUnblocksItsWaiterAndLeavesTheRunningTurnAlone() = fixture { coordinator ->
        coordinator.messageSubagent("root", "a", "task", wait = false)
        val active = requests.receive()
        val queued = async { coordinator.messageSubagent("root", "b", "task", wait = true) }
        coordinator.livePhaseByChatId.first { it["b"] == SubagentLivePhase.QUEUED }
        coordinator.repository.observeSubagent("b").first { it?.runStatus == SubagentRunStatus.RUNNING }
        assertEquals(2, coordinator.checkSubagent("root", null, statusFilter = "active").getInt("count"))
        assertEquals(1, coordinator.checkSubagent("root", null, statusFilter = "running").getInt("count"))
        assertEquals(0L, coordinator.checkSubagent("root", "b").getLong("live_active_ms"))
        assertTrue(coordinator.interruptSubagent("root", "b").getBoolean("interrupted"))
        val outcome = queued.await()
        assertEquals("cancelled", outcome.getString("status"))
        assertEquals(0L, outcome.getLong("active_ms"))
        assertEquals(0L, outcome.getJSONObject("turn_usage").getLong("input_tokens"))
        assertEquals(73L, outcome.getJSONObject("session_usage").getLong("input_tokens"))
        assertEquals("cancelled", coordinator.checkSubagent("root", "b")
            .getJSONArray("recent_turns").getJSONObject(0).getString("status"))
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

    @Test
    fun approvalPauseExcludesWaitFromActiveTimeoutAndTracksApprovalWaitMs() {
        val fakeNow = java.util.concurrent.atomic.AtomicLong(10_000L)
        fixture(clock = fakeNow::get) { coordinator ->
            val turn = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
            val receipt = requests.receive()
            val resume = requireNotNull(coordinator.pauseForForegroundApproval("a"))
            // Advance past default 120s timeout while awaiting user approval.
            fakeNow.addAndGet(150_000L)
            assertEquals(null, coordinator.recordSubagentModelStep("a", 8, 2))
            resume()
            fakeNow.addAndGet(5_000L)
            assertEquals(null, coordinator.recordSubagentModelStep("a", 6, 4))
            receipt.finish()
            val outcome = turn.await()
            assertEquals("completed", outcome.getString("status"))
            assertEquals(150_000L, outcome.getLong("approval_wait_ms"))
            assertEquals(5_000L, outcome.getLong("active_ms"))
            assertEquals(14L, outcome.getJSONObject("turn_usage").getLong("input_tokens"))
            assertEquals(73L, outcome.getJSONObject("session_usage").getLong("input_tokens"))
        }
    }

    @Test
    fun interruptDuringApprovalWaitCancelsTurnAndAllowsRecoveryTurnOnSameChild() = fixture { coordinator ->
        val firstTurn = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
        val firstReceipt = requests.receive()
        val approval = async {
            coordinator.requestBackgroundApproval("a", fileTool("create_file"), "create file")
        }
        coordinator.livePhaseByChatId.first { it["a"] == SubagentLivePhase.AWAITING_APPROVAL }

        val stopResult = coordinator.interruptSubagent("root", "a")
        assertTrue(stopResult.getBoolean("interrupted"))
        assertEquals(firstReceipt.turnId, cancelled.receive())
        assertEquals("cancelled", firstTurn.await().getString("status"))
        assertEquals(SubagentApprovalDecision.DENY, approval.await())
        assertTrue(coordinator.pendingApprovals.value.isEmpty())

        // Recovery turn on the exact same child should succeed cleanly.
        val recoveryTurn = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
        requests.receive().finish()
        assertEquals("completed", recoveryTurn.await().getString("status"))
    }

    @Test
    fun checkSubagentPreservesRecentTurnHistoryAfterFollowUpRecovery() = fixture { coordinator ->
        val failedTurn = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
        val r1 = requests.receive()
        r1.completeTerminal(InputProcessingState.Error("tool_error"))
        assertEquals("failed", failedTurn.await().getString("status"))

        val okTurn = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
        requests.receive().finish()
        assertEquals("completed", okTurn.await().getString("status"))

        val snapshot = coordinator.checkSubagent("root", "a")
        assertEquals("completed", snapshot.getString("status"))
        assertTrue(snapshot.has("turn_usage"))
        assertTrue(snapshot.has("session_usage"))
        val recentTurns = snapshot.getJSONArray("recent_turns")
        assertEquals(2, recentTurns.length())
        assertEquals("failed", recentTurns.getJSONObject(0).getString("status"))
        assertEquals("completed", recentTurns.getJSONObject(1).getString("status"))
        assertEquals(2L, snapshot.getLong("turn_id"))
        assertTrue(snapshot.has("turn_duration_ms"))
        repeat(7) {
            val next = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
            val receipt = requests.receive()
            val running = coordinator.checkSubagent("root", "a")
            assertFalse(running.has("turn_usage"))
            assertFalse(running.has("turn_id"))
            receipt.finish()
            next.await()
        }
        val history = coordinator.checkSubagent("root", "a").getJSONArray("recent_turns")
        assertEquals(8, history.length())
        assertEquals(2L, history.getJSONObject(0).getLong("turn_id"))
        assertEquals(9L, history.getJSONObject(7).getLong("turn_id"))
    }

    @Test
    fun checkSubagentSupportsStatusFilterAndResumableOnFailure() = fixture { coordinator ->
        val failedTurn = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
        requests.receive().completeTerminal(InputProcessingState.Error("boom"))
        val failedOutcome = failedTurn.await()
        assertEquals("failed", failedOutcome.getString("status"))
        assertTrue(failedOutcome.getBoolean("resumable"))

        val okTurn = async { coordinator.messageSubagent("root", "b", "task", wait = true) }
        requests.receive().finish()
        assertEquals("completed", okTurn.await().getString("status"))

        val onlyFailed = coordinator.checkSubagent("root", null, statusFilter = "failed", verbose = false)
        assertEquals(1, onlyFailed.getInt("count"))
        assertEquals(2, onlyFailed.getInt("total_count"))
        val item = onlyFailed.getJSONArray("subagents").getJSONObject(0)
        assertEquals("a", item.getString("subagent_id"))
        assertTrue(item.getBoolean("resumable"))
        assertFalse(item.has("recent_turns"))
    }

    @Test
    fun followUpMessageHonorsRequestedMaxTokensOverride() = fixture { coordinator ->
        val turn = async {
            coordinator.messageSubagent("root", "a", "task", wait = true, requestedMaxTokens = 50L)
        }
        val receipt = requests.receive()
        // 先在所属回执上固定部分产出，避免与协调器异步取消争抢终态。
        receipt.publishFinalAssistantMessage(ChatMessage("ai", "partial answer text", timestamp = 3))
        val trip = coordinator.recordSubagentModelStep("a", 40L, 20L, hasMoreToolSteps = false)
        assertEquals("max_tokens", trip?.stopReason)
        val outcome = turn.await()
        assertEquals("failed", outcome.getString("status"))
        assertEquals("max_tokens", outcome.getString("stop_reason"))
        assertTrue(outcome.getBoolean("truncated"))
        assertTrue(outcome.getBoolean("resumable"))
        assertEquals("partial answer text", outcome.getString("partial_output"))
    }

    @Test
    fun toolEntryRejectsInvalidFieldsBeforeDispatch() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        ToolExecutionManager.withToolRuntimeContext(ToolExecutionManager.ToolRuntimeContext(callerChatId = "root")) {
            for ((key, value) in listOf(
                "task" to " ", "prompt" to "", "mode" to "bad", "permission_profile" to " ",
                "approval_mode" to "bad", "max_steps" to "2147483648", "max_tokens" to "0",
                "max_steps" to " ", "max_tokens" to "1.2", "history_mode" to "last",
                "allowed_tools" to "[123]", "require_requested_profile" to "maybe",
            )) {
                val args = mapOf("task" to "task", "prompt" to "prompt") + (key to value)
                val result = SubagentTools.executeSpawn(context,
                    AITool("fork_subagent", args.map { ToolParameter(it.key, it.value) }), SubagentSpawnType.FORK)
                assertFalse(result.success)
                val payload = JSONObject((result.result as StringResultData).value)
                assertEquals("invalid_parameter", payload.getString("stop_reason"))
                assertEquals(key, payload.getString("parameter"))
            }
        }
    }

    @Test
    fun failedFollowUpCannotReusePreviousOutputOrOverride() = fixture { coordinator ->
        val first = async { coordinator.messageSubagent("root", "a", "task", true, requestedMaxTokens = 50) }
        requests.receive().completeTerminal(InputProcessingState.Error("cut"), ChatMessage("ai", "x".repeat(300)))
        val result = first.await()
        assertTrue(result.getBoolean("summary_truncated"))
        assertEquals(300, result.getInt("summary_total_chars"))
        val snapshot = coordinator.checkSubagent("root", "a")
        assertEquals("x".repeat(300), snapshot.getString("partial_output"))
        assertEquals(280, snapshot.getString("summary").length)
        val second = async { coordinator.messageSubagent("root", "a", "task", true) }
        val receipt = requests.receive()
        assertEquals(null, coordinator.recordSubagentModelStep("a", 40, 20, hasMoreToolSteps = false))
        val live = coordinator.checkSubagent("root", "a")
        assertEquals(1, live.getInt("live_steps"))
        assertFalse(live.has("summary"))
        receipt.completeTerminal(InputProcessingState.Error("empty"))
        assertFalse(second.await().has("partial_output"))
        val latest = coordinator.checkSubagent("root", "a")
        assertFalse(latest.has("summary"))
        assertFalse(latest.has("partial_output"))
    }

    @Test
    fun defaultSpawnWithoutWorkspaceKeepsCreationBudgetAfterOneTurnOverride() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = AppDatabase.getDatabase(context)
        val root = "spawn-root"
        db.chatDao().insertChat(ChatEntity(id = root, title = root, createdAt = 1, updatedAt = 1, subagentModeEnabled = true))
        val owner = SupervisorJob()
        var sequence = 0L
        val core = Mockito.mock(ChatServiceCore::class.java) { call ->
            if (call.method.name == "submitUserMessage") {
                val id = call.getArgument<String>(2)
                val receipt = ChatTurnSubmissionReceipt(id, id, ++sequence)
                requests.trySend(receipt)
                CompletableDeferred<ChatTurnSubmissionResult>(ChatTurnSubmissionResult.Accepted(receipt))
            } else Mockito.RETURNS_DEFAULTS.answer(call)
        }
        try {
            val coordinator = SubagentRuntimeCoordinator(
                context, CoroutineScope(owner + Dispatchers.IO), lazyOf(SubagentRepository(db)), { core },
            )
            withTimeout(15_000) {
                val spawn = async {
                    coordinator.spawnOrFork(root, "t".repeat(121), "task", SubagentMode.ONE_SHOT,
                        SubagentSpawnType.FRESH, wait = true, requestedMaxSteps = 1)
                }
                val receipt = requests.receive()
                val child = receipt.chatId
                assertEquals(null, coordinator.recordSubagentModelStep(child, 1, 2, hasMoreToolSteps = false))
                receipt.finish()
                val result = spawn.await()
                assertEquals("read_only", result.getString("permission_profile"))
                assertTrue(result.has("effective_tools"))
                assertTrue(result.getBoolean("task_truncated"))
                assertEquals(120, result.getString("task").length)
                assertEquals("completed", result.getString("status"))

                // 默认 inheritBudget=false 不再隐式继承创建时的严苛 max_steps=1，续聊恢复全局默认预算；
                // 仅在显式 inheritBudget=true 时继承创建时的受限步数。
                for (inherit in listOf(false, true)) {
                    val next = async {
                        coordinator.messageSubagent(root, child, "task", true, inheritBudget = inherit)
                    }
                    val nextReceipt = requests.receive()
                    assertEquals(
                        null,
                        coordinator.recordSubagentModelStep(
                            chatId = child,
                            stepInputTokens = 1_000,
                            stepOutputTokens = 100,
                            hasMoreToolSteps = false,
                            stepCacheReadTokens = 800,
                            stepCacheWriteTokens = 50,
                            stepUncachedInputTokens = 150,
                        )
                    )
                    val trip = coordinator.checkSubagentStepBudgetBeforeNextStep(child)
                    assertEquals(if (inherit) "max_steps" else null, trip?.stopReason)
                    nextReceipt.finish()
                    val outcome = next.await()
                    assertEquals("continuable", outcome.getString("mode"))
                    assertEquals(if (inherit) "failed" else "completed", outcome.getString("status"))
                    val turnUsage = outcome.getJSONObject("turn_usage")
                    assertEquals(800L, turnUsage.getLong("cache_read_tokens"))
                    assertEquals(50L, turnUsage.getLong("cache_write_tokens"))
                    assertEquals(150L, turnUsage.getLong("uncached_input_tokens"))
                    assertEquals(0.8, turnUsage.getDouble("cache_hit_rate"), 0.001)
                }

                // 验证长报告自动落盘且后续短确认续聊不会覆盖主实质摘要与落盘路径
                val longReport = "# 深度分析报告\n" + "关键结论与代码实证。".repeat(450)
                val turn1 = async { coordinator.messageSubagent(root, child, "generate report", true) }
                val r1 = requests.receive()
                r1.completeTerminal(
                    InputProcessingState.Completed,
                    ChatMessage(sender = "ai", content = longReport, timestamp = 10L),
                )
                val out1 = turn1.await()
                val artifactPath = out1.getString("artifact_path")
                assertTrue(artifactPath.endsWith(".md"))
                assertEquals(longReport.length, out1.getInt("artifact_chars"))
                assertTrue(java.io.File(artifactPath).exists())
                assertEquals(longReport, java.io.File(artifactPath).readText(Charsets.UTF_8))

                val turn2 = async { coordinator.messageSubagent(root, child, "ack", true) }
                val r2 = requests.receive()
                r2.completeTerminal(
                    InputProcessingState.Completed,
                    ChatMessage(sender = "ai", content = "收到", timestamp = 20L),
                )
                turn2.await()
                val checked = coordinator.checkSubagent(root, child)
                assertEquals("收到", checked.getString("summary"))
                assertTrue(checked.getString("last_substantive_summary").contains("深度分析报告"))
                assertEquals(artifactPath, checked.getString("latest_artifact_path"))
                assertEquals(longReport.length, checked.getInt("latest_artifact_chars"))
            }
        } finally {
            owner.cancelAndJoin()
        }
    }
}
