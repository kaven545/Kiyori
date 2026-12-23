package com.kiyori.ui.engines

import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.RunId
import com.kiyori.integration.ai.engines.ToolConfirmation
import com.kiyori.platform.services.core.EngineActivityItemSnapshot
import com.kiyori.platform.services.core.EngineActivitySnapshot
import com.kiyori.runtime.engines.codex.HostBudgetPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CH01-CH04: Single status strip projection, completed tool non-selection, monotonic stall clock,
 * and legacy progress suppression.
 */
class ConversationStatusProjectionTest {

    @Test fun launchFailuresExplainWhatToCheckInsteadOfShowingInternalCodes() {
        for (code in listOf("PROCESS_LAUNCH_FAILED", "ANTIGRAVITY_OPEN_FAILED", "ANTIGRAVITY_PIPE_FAILED",
            "ANTIGRAVITY_WORKSPACE_FAILED", "ANTIGRAVITY_RELAY_FAILED", "ANTIGRAVITY_HANDSHAKE_INVALID",
            "IDENTITY_EPOCH_MISMATCH", "ANTIGRAVITY_BIND_FAILED", "BINARY_NOT_BUNDLED")) {
            val text = ConversationStatusProjection.defaultErrorText(code)
            assertFalse(text.contains(code))
            assertFalse(text.contains("Codex"))
            assertTrue(text.contains("Antigravity"))
        }
    }

    private fun baseRun(
        phase: EngineRunPhase = EngineRunPhase.RUNNING,
        items: List<EngineActivityItemSnapshot> = emptyList(),
        lastSavedFileName: String? = null,
        hasAgentTextDelta: Boolean = false,
        queued: Boolean = false,
        stopping: Boolean = false,
        pendingApproval: PendingRequestRef? = null,
        budgetPhase: HostBudgetPhase = HostBudgetPhase.NORMAL,
        lastProgressAt: Long = 10_000L,
    ) = EngineActivitySnapshot(
        chatId = "chat-1",
        runId = RunId("run-1"),
        engineId = "codex",
        phase = phase,
        items = items,
        lastSavedFileName = lastSavedFileName,
        hasAgentTextDelta = hasAgentTextDelta,
        queued = queued,
        stopping = stopping,
        pendingApproval = pendingApproval,
        budgetPhase = budgetPhase.name,
        lastMeaningfulProgressAtMillis = lastProgressAt,
    )

    @Test fun antigravityProgressKeepsPriorContextOutOfCurrentTurn() {
        val run = baseRun().copy(engineId = "antigravity", streamedCharacters = 88,
            usage = com.kiyori.capability.engines.EngineUsageReport(
                contextUsedTokens = 24300, lastTokens = 48522, isTurnUsage = true))
        fun secondary(value: EngineActivitySnapshot) =
            ConversationStatusProjection.project(value, null, 0, true, 10001L, true).strip?.secondaryText
        assertEquals("输出 88 字符", secondary(run))
        assertEquals("上下文 24300 · 本轮 48522 token · 输出 88 字符",
            secondary(run.copy(contextObservedThisTurn = true, usageObservedThisTurn = true)))
        assertEquals(listOf("人工审查", "自动审查", "无限制"),
            listOf("ask", "auto_review", "full_access").map {
                antigravityPermissionTitle(com.kiyori.capability.engines.CodexPermissionPreset.parse(it))
            })
    }

    @Test
    fun `idle timeout remains uncertain and routes through the status resolver`() {
        val code = "CODEX_IDLE_STALL_TIMEOUT"
        val projection = ConversationStatusProjection.project(
            run = baseRun(phase = EngineRunPhase.UNCERTAIN).copy(errorCode = code),
            hostConfirmation = null,
            pendingPatchCount = 0,
            showInputProcessingStatus = true,
            nowMonotonicMillis = 120_000L,
            isForeground = true,
        )
        val strip = requireNotNull(projection.strip)
        assertEquals("运行时长时间无响应 · 请先核对执行结果", strip.primaryText)
        assertTrue(strip.isError)
        assertFalse(strip.showDismissAction)
    }

    @Test
    fun `completed file write tool is never shown as active and transitions to waiting next step`() {
        val completedWrite = EngineActivityItemSnapshot(
            itemId = "call-1",
            kind = EngineItemKind.DYNAMIC_TOOL,
            state = "COMPLETED",
            summary = "kiyori_fs_write",
            toolName = "kiyori_fs_write",
        )
        val res = ConversationStatusProjection.project(
            run = baseRun(
                items = listOf(completedWrite),
                lastSavedFileName = "evidence.json",
                lastProgressAt = 10_000L,
            ),
            hostConfirmation = null,
            pendingPatchCount = 0,
            showInputProcessingStatus = true,
            nowMonotonicMillis = 26_000L,
            isForeground = true,
        )
        assertNotNull(res.strip)
        assertEquals("evidence.json 已保存 · 等待 Codex 继续", res.strip!!.primaryText)
        assertEquals("上次进展 16 秒前", res.strip!!.secondaryText)
        assertTrue(res.ownsExternalProgress)
        assertFalse("Legacy Kiyori progress bar must be suppressed while external runtime owns status", res.showLegacyProgress)
    }

    @Test
    fun `stall clock pauses while queued, waiting approval, or in background`() {
        val bgRes = ConversationStatusProjection.project(
            run = baseRun(lastProgressAt = 1_000L),
            hostConfirmation = null,
            pendingPatchCount = 0,
            showInputProcessingStatus = true,
            nowMonotonicMillis = 60_000L,
            isForeground = false,
        )
        assertFalse(bgRes.shouldTickStallClock)
        assertEquals(0, bgRes.elapsedSeconds)
        assertFalse(bgRes.strip!!.showCheckStatus)

        val approvalRes = ConversationStatusProjection.project(
            run = baseRun(phase = EngineRunPhase.WAITING_APPROVAL, lastProgressAt = 1_000L),
            hostConfirmation = ToolConfirmation(
                id = "c1",
                chatId = "chat-1",
                name = "kiyori_fs_write",
                title = "写入文件",
                category = "files",
                preview = "a.txt",
            ),
            pendingPatchCount = 0,
            showInputProcessingStatus = false,
            nowMonotonicMillis = 120_000L,
            isForeground = true,
        )
        assertFalse(approvalRes.shouldTickStallClock)
        assertTrue(approvalRes.ownsExternalProgress)
        assertFalse(approvalRes.showLegacyProgress)
    }

    @Test
    fun `budget exhausted takes priority over generic waiting and check status appears at 45s`() {
        val res = ConversationStatusProjection.project(
            run = baseRun(budgetPhase = HostBudgetPhase.EXHAUSTED_0, lastProgressAt = 1_000L),
            hostConfirmation = null,
            pendingPatchCount = 0,
            showInputProcessingStatus = true,
            nowMonotonicMillis = 95_000L,
            isForeground = true,
        )
        assertNotNull(res.strip)
        assertTrue(res.strip!!.primaryText.contains("宿主调用次数已用完"))
        assertTrue(res.strip!!.showCheckStatus)
        assertTrue(res.strip!!.showStopAction)
    }

    @Test
    fun `idle external chat allows legacy Kiyori progress when no external run owns status`() {
        val res = ConversationStatusProjection.project(
            run = null,
            hostConfirmation = null,
            pendingPatchCount = 0,
            showInputProcessingStatus = true,
            nowMonotonicMillis = 1_000L,
            isForeground = true,
        )
        assertNull(res.strip)
        assertFalse(res.ownsExternalProgress)
        assertTrue(res.showLegacyProgress)
    }

    @Test
    fun `S11 C05 monotonic elapsed clock ignores wall clock jumps`() {
        val run = baseRun(
            lastProgressAt = 1_800_000_000_000L, // huge wall clock timestamp
        ).copy(
            lastMeaningfulProgressElapsedMs = 10_000L, // monotonic baseline
        )
        val res = ConversationStatusProjection.project(
            run = run,
            hostConfirmation = null,
            pendingPatchCount = 0,
            showInputProcessingStatus = true,
            nowMonotonicMillis = 26_000L,
            isForeground = true,
        )
        assertEquals(16, res.elapsedSeconds)
        assertEquals("上次进展 16 秒前", res.strip?.secondaryText)
    }

    @Test
    fun `S11 C05 stall clock accumulator pauses across 90s background and resumes accurately`() {
        val clock = StallClockAccumulator()
        // t=0: progress marker=100, foreground ticking starts
        assertEquals(0L, clock.sample(progressMarker = 100L, nowMonoMillis = 10_000L, ticking = true))
        // foreground for 10s
        assertEquals(10_000L, clock.sample(progressMarker = 100L, nowMonoMillis = 20_000L, ticking = true))
        // enters background at t=20s
        assertEquals(10_000L, clock.sample(progressMarker = 100L, nowMonoMillis = 20_000L, ticking = false))
        // stays in background for 90s (t=110s)
        assertEquals(10_000L, clock.sample(progressMarker = 100L, nowMonoMillis = 110_000L, ticking = false))
        // resumes foreground at t=110s -> still 10s!
        assertEquals(10_000L, clock.sample(progressMarker = 100L, nowMonoMillis = 110_000L, ticking = true))
        // runs 5 more seconds in foreground -> 15s total (NOT 105s!)
        assertEquals(15_000L, clock.sample(progressMarker = 100L, nowMonoMillis = 115_000L, ticking = true))
        // new meaningful progress resets accumulated time to 0
        assertEquals(0L, clock.sample(progressMarker = 115_000L, nowMonoMillis = 115_000L, ticking = true))
    }
}
