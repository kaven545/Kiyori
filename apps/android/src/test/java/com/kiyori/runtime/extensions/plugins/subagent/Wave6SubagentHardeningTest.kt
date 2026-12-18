package com.kiyori.runtime.extensions.plugins.subagent

import android.app.Application
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentRepository
import com.kiyori.data.agent.SubagentRunStatus
import com.kiyori.data.agent.SubagentSessionEntity
import com.kiyori.data.agent.SubagentSpawnType
import com.kiyori.platform.services.ChatServiceCore
import com.kiyori.runtime.tools.ToolExecutionLimits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class Wave6SubagentHardeningTest {

    @Test
    fun safeTakeUtf16PreservesSurrogatePairsAndFitInlineBudgetPreventsEnvelopeOverflow() {
        val emoji = "\uD83D\uDE80" // rocket emoji (2 UTF-16 code units)
        val text = "ab$emoji"
        assertEquals("ab", SubagentRuntimeCoordinator.safeTakeUtf16(text, 3))
        assertEquals("ab$emoji", SubagentRuntimeCoordinator.safeTakeUtf16(text, 4))

        val hugeJson = JSONObject().apply {
            put("subagent_id", "sub-1")
            put("status", "completed")
            put("output", "A".repeat(30_000))
            put("recent_turns", JSONArray().apply {
                repeat(8) { idx ->
                    put(JSONObject().put("turn_id", idx + 1).put("summary", "S".repeat(500)))
                }
            })
        }
        val fitted = SubagentRuntimeCoordinator.fitInlineJsonBudget(hugeJson)
        assertTrue(fitted.toString().length <= ToolExecutionLimits.MAX_INLINE_TOOL_RESPONSE_CHARS)
        assertTrue(fitted.getBoolean("output_truncated"))
        assertEquals(30_000, fitted.getInt("output_total_chars"))
        assertEquals(fitted.getString("output").length, fitted.getInt("output_returned_chars"))
        assertTrue(fitted.getBoolean("recent_turns_truncated"))
        assertEquals(2, fitted.getJSONArray("recent_turns").length())
    }

    @Test
    fun maxToolCallsPreExecutionReservationBlocksExcessBatchCallsWithoutTrippingLoopBreaker() {
        val guard = SubagentTurnGuardrailState(
            policy = SubagentBudgetPolicy(maxStepsPerTurn = 6, maxToolCallsPerTurn = 2),
        )
        assertNull(guard.tryReserveToolCallSlot())
        assertNull(guard.shouldForceFinalAnswer())
        assertNull(guard.tryReserveToolCallSlot())
        assertEquals("max_tool_calls", guard.shouldForceFinalAnswer())

        // 第 3、4 次并发调用在执行前即被拦下
        val denied3 = guard.tryReserveToolCallSlot()
        val denied4 = guard.tryReserveToolCallSlot()
        assertNotNull(denied3)
        assertTrue(denied3!!.startsWith("max_tool_calls:"))
        assertNotNull(denied4)

        // 记录前 2 次成功 + 2 次预占拦截，不应触发连续失败熔断，且已执行次数为 2
        val tool = AITool("read_file", listOf(ToolParameter("path", "/tmp/a.txt")))
        assertNull(guard.recordToolOutcome(tool, true, null))
        assertNull(guard.recordToolOutcome(tool, true, null))
        assertNull(guard.recordToolOutcome(tool, false, denied3))
        assertNull(guard.recordToolOutcome(tool, false, denied4))
        assertNull(guard.trip)
        assertEquals(2, guard.toolCallsExecuted.get())
    }

    @Test
    fun approvalPauseStateFlowSuspendsWatchdogAndExcludesApprovalDuration() {
        var now = 1_000L
        val guard = SubagentTurnGuardrailState(
            policy = SubagentBudgetPolicy(maxWallClockMsPerTurn = 5_000L),
            clock = { now },
        )
        assertFalse(guard.isPausedForApproval.value)
        now = 2_000L
        assertEquals(1_000L, guard.activeElapsedMs())

        guard.onPauseForApproval()
        assertTrue(guard.isPausedForApproval.value)
        // 审批等待 60 秒不应增加活跃耗时
        now = 62_000L
        assertEquals(1_000L, guard.activeElapsedMs())
        assertEquals(60_000L, guard.approvalWaitMs())
        assertNull(guard.checkTimeout())

        guard.onResumeFromApproval()
        assertFalse(guard.isPausedForApproval.value)
        now = 66_000L
        assertEquals(5_000L, guard.activeElapsedMs())
        assertEquals("timeout", guard.checkTimeout()?.stopReason)
    }

    @Test
    fun startupReconcileBoundsDurationToLastUpdatedAtAndSkipsPostBootActiveTurns() = runBlocking {
        val context: Application = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val repo = SubagentRepository(db)
            db.chatDao().insertChat(ChatEntity(id = "root", title = "root", createdAt = 1, updatedAt = 1, subagentModeEnabled = true))
            db.chatDao().insertChat(ChatEntity(id = "stale", title = "stale", createdAt = 1, updatedAt = 1, isSubagent = true))
            db.chatDao().insertChat(ChatEntity(id = "fresh", title = "fresh", createdAt = 1, updatedAt = 1, isSubagent = true))

            // stale 会话在 t=1000 启动、t=4000 最后更新，然后进程关机 10 小时（now=36_000_000）
            repo.registerSubagent(
                SubagentSessionEntity(
                    childChatId = "stale",
                    parentChatId = "root",
                    rootChatId = "root",
                    depth = 1,
                    mode = SubagentMode.CONTINUABLE.wire,
                    spawnType = SubagentSpawnType.FRESH.wire,
                    taskLabel = "stale task",
                    status = SubagentRunStatus.RUNNING.wire,
                    settledDurationMs = 500L,
                    activeTurnStartedAt = 1_000L,
                    createdAt = 1_000L,
                    updatedAt = 4_000L,
                )
            )
            // fresh 会话在进程重启（boot=35_999_000）之后启动，不得被冷启动清理误杀
            repo.registerSubagent(
                SubagentSessionEntity(
                    childChatId = "fresh",
                    parentChatId = "root",
                    rootChatId = "root",
                    depth = 1,
                    mode = SubagentMode.CONTINUABLE.wire,
                    spawnType = SubagentSpawnType.FRESH.wire,
                    taskLabel = "fresh task",
                    status = SubagentRunStatus.RUNNING.wire,
                    settledDurationMs = 0L,
                    activeTurnStartedAt = 35_999_500L,
                    createdAt = 35_999_500L,
                    updatedAt = 35_999_500L,
                )
            )

            val cleaned = repo.reconcileStaleRunningStates(
                now = 36_000_000L,
                cutoffTimestamp = 35_999_000L,
            )
            assertEquals(1, cleaned)

            val staleAfter = repo.getSubagent("stale")!!
            assertEquals(SubagentRunStatus.CANCELLED, staleAfter.runStatus)
            assertNull(staleAfter.activeTurnStartedAt)
            // 500 + (4000 - 1000) = 3500ms，绝非 10 小时离线时长！
            assertEquals(3_500L, staleAfter.settledDurationMs)

            val freshAfter = repo.getSubagent("fresh")!!
            assertEquals(SubagentRunStatus.RUNNING, freshAfter.runStatus)
            assertEquals(35_999_500L, freshAfter.activeTurnStartedAt)
        } finally {
            db.close()
        }
    }

    @Test
    fun batchUsageRosterPriorityApprovalSingleWinAndSelfWaitGuard() = runBlocking {
        val context: Application = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val scopeJob = SupervisorJob()
        val core = mock<ChatServiceCore>()
        try {
            ApiPreferences.getInstance(context).saveSubagentMaxDepth(3)
            val repo = SubagentRepository(db)
            val coordinator = SubagentRuntimeCoordinator(
                context = context,
                coordinatorScope = CoroutineScope(scopeJob + Dispatchers.IO),
                sessionRepository = lazyOf(repo),
                mainCore = { core },
            )
            db.chatDao().insertChat(ChatEntity(id = "root", title = "root", createdAt = 1, updatedAt = 1, subagentModeEnabled = true))

            // 1. 创建 14 个子智能体：最早的第 0 个处于 AWAITING_APPROVAL，其余 13 个已完成
            for (i in 0 until 14) {
                val id = "child-$i"
                db.chatDao().insertChat(
                    ChatEntity(
                        id = id,
                        title = id,
                        createdAt = i.toLong() + 10L,
                        updatedAt = i.toLong() + 10L,
                        isSubagent = true,
                        inputTokens = (i + 1) * 100,
                        outputTokens = (i + 1) * 10,
                    )
                )
                repo.registerSubagent(
                    SubagentSessionEntity(
                        childChatId = id,
                        parentChatId = "root",
                        rootChatId = "root",
                        depth = 1,
                        mode = SubagentMode.CONTINUABLE.wire,
                        spawnType = SubagentSpawnType.FRESH.wire,
                        taskLabel = "task-$i",
                        status = if (i == 0) SubagentRunStatus.AWAITING_APPROVAL.wire else SubagentRunStatus.COMPLETED.wire,
                        activeTurnStartedAt = if (i == 0) 10L else null,
                        pendingApprovalTool = if (i == 0) "edit_file" else null,
                        createdAt = i.toLong() + 10L,
                        updatedAt = i.toLong() + 10L,
                    )
                )
            }

            // SUB-12：批量用量查询
            val batchUsage = repo.getDetailedUsageForChats(listOf("child-0", "child-5", "child-13"))
            assertEquals(3, batchUsage.size)
            assertEquals(100L, batchUsage["child-0"]?.inputTokens)
            assertEquals(600L, batchUsage["child-5"]?.inputTokens)
            assertEquals(1400L, batchUsage["child-13"]?.inputTokens)

            // SUB-11：动态花名册优先保留待审批的 child-0，并提示省略计数
            val roster = coordinator.buildDynamicRosterPrompt("root", useEnglish = true)
            assertTrue(roster.contains("id=child-0"))
            assertTrue(roster.contains("(+2 more subagent(s)"))

            // ACT-04 / ACT-05：审批先校验 DB，再发布 UI；重复点击返回 false
            val approvalJob = async(Dispatchers.IO) {
                coordinator.requestBackgroundApproval(
                    childChatId = "child-0",
                    tool = AITool("edit_file", emptyList()),
                    operationDescription = "edit main.kt",
                )
            }
            val pendingList = coordinator.pendingApprovals.first { it.isNotEmpty() }
            val reqId = pendingList.single().requestId
            assertTrue(coordinator.resolveBackgroundApproval(reqId, SubagentApprovalDecision.ALLOW))
            assertFalse(coordinator.resolveBackgroundApproval(reqId, SubagentApprovalDecision.DENY))
            assertEquals(SubagentApprovalDecision.ALLOW, approvalJob.await())

            // ACT-11：禁止自等待
            var selfWaitRejected = false
            try {
                coordinator.checkSubagent("child-0", "child-0", waitTimeoutSec = 1)
            } catch (_: IllegalArgumentException) {
                selfWaitRejected = true
            } catch (_: IllegalStateException) {
                // child-0 未开启 subagentModeEnabled 时先开启再验证自等待
                db.chatDao().updateChatSubagentMode("child-0", true)
                try {
                    coordinator.checkSubagent("child-0", "child-0", waitTimeoutSec = 1)
                } catch (_: IllegalArgumentException) {
                    selfWaitRejected = true
                }
            }
            assertTrue(selfWaitRejected)
        } finally {
            scopeJob.cancel()
            db.close()
        }
    }

    @Test
    fun `ACT-09 activeReceipt is lock-free during tryAdmit preventing AB-BA ANR deadlock`() {
        val admission = com.kiyori.platform.services.core.ChatTurnAdmissionCoordinator()
        val chatId = "deadlock-regression-chat"
        val enteredBind = java.util.concurrent.CountDownLatch(1)
        val releaseBind = java.util.concurrent.CountDownLatch(1)
        val observedReceipt = java.util.concurrent.atomic.AtomicReference<com.kiyori.platform.services.core.ChatTurnSubmissionReceipt?>()
        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val admitFuture = executor.submit<com.kiyori.platform.services.core.ChatTurnSubmissionResult> {
                admission.tryAdmit(chatId) {
                    enteredBind.countDown()
                    check(releaseBind.await(3, java.util.concurrent.TimeUnit.SECONDS)) {
                        "tryAdmit timed out waiting for reader"
                    }
                }
            }
            assertTrue(enteredBind.await(3, java.util.concurrent.TimeUnit.SECONDS))
            val readerFuture = executor.submit {
                // 在主线程仍持有 slot 锁期间并发读取 activeReceipt 必须立即无锁返回，不得阻塞成 AB-BA 死锁。
                observedReceipt.set(admission.activeReceipt(chatId))
                releaseBind.countDown()
            }
            readerFuture.get(3, java.util.concurrent.TimeUnit.SECONDS)
            val result = admitFuture.get(3, java.util.concurrent.TimeUnit.SECONDS)
            assertTrue(result is com.kiyori.platform.services.core.ChatTurnSubmissionResult.Accepted)
            val accepted = result as com.kiyori.platform.services.core.ChatTurnSubmissionResult.Accepted
            assertEquals(accepted.receipt.turnId, observedReceipt.get()?.turnId)
            admission.releaseIfMatches(
                chatId = chatId,
                turnId = accepted.receipt.turnId,
                finalState = com.ai.assistance.operit.data.model.InputProcessingState.Idle,
            )
        } finally {
            releaseBind.countDown()
            executor.shutdownNow()
        }
    }
}
