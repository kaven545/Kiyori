package com.kiyori.feature.chat.components.part

import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallPairingResolverTest {

    private fun xmlNode(id: String, xml: String): MarkdownNodeStable =
        MarkdownNodeStable(
            type = MarkdownProcessorType.XML_BLOCK,
            content = xml,
            children = emptyList(),
            stableId = id.toLong(),
        )

    @Test
    fun pairExecutionTrace_distinguishesParallelIdenticalCallsAndNonTerminalProgress() {
        val nodes =
            listOf(
                xmlNode(
                    "1",
                    """<tool name="read_file" provider_call_id="call_A"><param name="path">README.md</param></tool>""",
                ),
                xmlNode(
                    "2",
                    """<tool name="read_file" provider_call_id="call_B"><param name="path">README.md</param></tool>""",
                ),
                // Non-terminal progress for B should NOT mark B as terminal SUCCESS or add a 3rd step
                xmlNode(
                    "3",
                    """<tool_result name="read_file" provider_call_id="call_B" provider_result_terminal="false" status="success"><content>reading 50%</content></tool_result>""",
                ),
                // Terminal error for A
                xmlNode(
                    "4",
                    """<tool_result name="read_file" provider_call_id="call_A" status="error"><content>permission denied</content></tool_result>""",
                ),
                // Terminal success for B
                xmlNode(
                    "5",
                    """<tool_result name="read_file" provider_call_id="call_B" provider_result_terminal="true" status="success"><content>file body</content></tool_result>""",
                ),
            )

        val entries = ToolCallPairingResolver.pairExecutionTrace(nodes, startOffset = 0) { false }
        assertEquals(2, entries.size)

        val stepA = entries[0] as ExecutionTraceEntry.PairedToolStep
        val stepB = entries[1] as ExecutionTraceEntry.PairedToolStep

        assertEquals("call_A", stepA.callId)
        assertEquals(ToolStepStatus.FAILED, stepA.status)
        assertEquals("permission denied", stepA.resultContent)

        assertEquals("call_B", stepB.callId)
        assertEquals(ToolStepStatus.SUCCESS, stepB.status)
        assertEquals("file body", stepB.resultContent)

        val summary = ToolCallPairingResolver.summarize(entries)
        assertEquals(2, summary.toolCallCount)
        assertEquals(0, summary.orphanResultCount)
        assertEquals(1, summary.failedCount)
        assertEquals(0, summary.runningCount)
    }

    @Test
    fun pairExecutionTrace_missingStatusDefaultsToUnknownNotSuccess() {
        val nodes =
            listOf(
                xmlNode("1", """<tool name="grep_code"><param name="pattern">foo</param></tool>"""),
                xmlNode("2", """<tool_result name="grep_code"><content>status="success" inside body</content></tool_result>"""),
            )
        val entries = ToolCallPairingResolver.pairExecutionTrace(nodes, startOffset = 0) { false }
        assertEquals(1, entries.size)
        val step = entries[0] as ExecutionTraceEntry.PairedToolStep
        assertEquals(ToolStepStatus.UNKNOWN, step.status)
    }

    @Test
    fun pairExecutionTrace_orphanToolResultCountsAsOrphanNotZeroCalls() {
        val nodes =
            listOf(
                xmlNode("1", """<tool_result name="web_search" status="success"><content>results</content></tool_result>"""),
            )
        val entries = ToolCallPairingResolver.pairExecutionTrace(nodes, startOffset = 0) { false }
        assertEquals(1, entries.size)
        val step = entries[0] as ExecutionTraceEntry.PairedToolStep
        assertTrue(step.isOrphanResult)
        assertEquals(ToolStepStatus.SUCCESS, step.status)

        val summary = ToolCallPairingResolver.summarize(entries)
        assertEquals(0, summary.toolCallCount)
        assertEquals(1, summary.orphanResultCount)
    }

    @Test
    fun pairExecutionTrace_redactsSecretsInConciseParamSummary() {
        val nodes =
            listOf(
                xmlNode(
                    "1",
                    """<tool name="visit_web"><param name="url">https://api.example.com/v1?api_key=sk-1234567890abcdef</param><param name="header">Bearer eyJhbGciOiJIUzI1NiJ9.payload</param></tool>""",
                ),
            )
        val entries = ToolCallPairingResolver.pairExecutionTrace(nodes, startOffset = 0) { false }
        val step = entries[0] as ExecutionTraceEntry.PairedToolStep
        assertFalse(step.conciseParamSummary.contains("sk-1234567890abcdef"))
        assertFalse(step.conciseParamSummary.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertTrue(step.conciseParamSummary.contains("[REDACTED]"))
    }
}
