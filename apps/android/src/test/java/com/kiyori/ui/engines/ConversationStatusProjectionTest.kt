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
}
