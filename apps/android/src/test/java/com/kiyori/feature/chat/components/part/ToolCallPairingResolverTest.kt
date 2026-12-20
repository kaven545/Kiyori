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

    @Test fun collapsedMemoryTraceDoesNotExposeNoteContentsOrCallAWritingOperationASearch() {
        val node = xmlNode("1", """<tool name="create_memory"><param name="content">private diary text</param><param name="title">testing</param></tool>""")
        val entry = ToolCallPairingResolver.pairExecutionTrace(listOf(node), 0) { false }
            .single() as ExecutionTraceEntry.PairedToolStep
        assertFalse(entry.conciseParamSummary.contains("private diary text"))
        assertTrue(entry.conciseParamSummary.contains("testing"))
        assertEquals(com.ai.assistance.operit.R.string.library_new_memory, entry.memoryTitleResource())
    }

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

    @Test
    fun conflictingExplicitIdCannotStealAnOpenCall() {
        val nodes = listOf(
            xmlNode("1", """<tool name="read_file" provider_call_id="A"><param name="path">A.txt</param></tool>"""),
            xmlNode("2", """<tool_result name="read_file" provider_call_id="B" provider_result_terminal="true" status="success"><content>B only</content></tool_result>"""),
        )
        val entries = ToolCallPairingResolver.pairExecutionTrace(nodes, startOffset = 50) { false }
        val steps = entries.filterIsInstance<ExecutionTraceEntry.PairedToolStep>()
        val open = steps.single { it.callId == "A" }
        assertEquals(ToolStepStatus.RUNNING, open.status)
        assertTrue(open.resultContent == null)
        assertEquals(50, open.toolNodeIndex)
        val unmatched = steps.single { it.callId == "B" }
        assertTrue(unmatched.isOrphanResult)
        assertEquals("B only", unmatched.resultContent)
        val summary = ToolCallPairingResolver.summarize(entries)
        assertEquals(1, summary.toolCallCount)
        assertEquals(1, summary.runningCount)
        assertEquals(1, summary.orphanResultCount)
    }

    @Test
    fun lateProgressCannotReopenTerminalResults() {
        val nodes = listOf(
            xmlNode("1", """<tool name="read_file" provider_call_id="A"><param name="path">A.txt</param></tool>"""),
            xmlNode("2", """<tool_result name="read_file" provider_call_id="A" provider_result_terminal="true" status="success"><content>done</content></tool_result>"""),
            xmlNode("3", """<tool_result name="read_file" provider_call_id="A" provider_result_terminal="false" status="success"><content>late progress</content></tool_result>"""),
        )
        val entries = ToolCallPairingResolver.pairExecutionTrace(nodes, startOffset = 50) { false }
        val step = entries.filterIsInstance<ExecutionTraceEntry.PairedToolStep>().single()
        assertEquals(ToolStepStatus.SUCCESS, step.status)
        assertEquals("done", step.resultContent)
        assertEquals(51, step.resultNodeIndex)
        assertEquals(0, ToolCallPairingResolver.summarize(entries).runningCount)
    }

    private fun pair(vararg xml: String) =
        ToolCallPairingResolver.pairExecutionTrace(xml.mapIndexed { i, s -> xmlNode(i.toString(), s) }, 0) { false }
            .filterIsInstance<ExecutionTraceEntry.PairedToolStep>()

    @Test
    fun orphanProgressClosesOnceAndConflictingTerminalRemainsInspectable() {
        val progress = """<tool_result name="x" provider_call_id="A" provider_result_terminal="false">wait</tool_result>"""
        val done = """<tool_result name="x" provider_call_id="A" status="completed">done</tool_result>"""
        val steps = pair(progress, done, done, done.replace("done", "other"))
        assertEquals(listOf("done", "other"), steps.map { it.resultContent })
        assertTrue(steps.all { it.hasConflict && it.isOrphanResult })
        assertEquals(0, ToolCallPairingResolver.summarize(steps).runningCount)
    }

    @Test
    fun duplicateCallIdsAndAmbiguousNamesNeverGuess() {
        val call = """<tool name="x" provider_call_id="A"></tool>"""
        val result = """<tool_result name="x" status="ok">body</tool_result>"""
        val duplicate = pair(call, call, result.replace("status", """provider_call_id="A" status"""))
        assertTrue(duplicate.all { it.hasConflict })
        assertTrue(duplicate.last().isOrphanResult)
        assertTrue(pair(call, call.replace("A", "B"), result).last().isOrphanResult)
        assertTrue(pair(call, result).single().linkedByName)
        val legacy = """<tool name="x"></tool>"""
        assertEquals(listOf("body", "next"), pair(legacy, legacy, result, result.replace("body", "next")).map { it.resultContent })
    }

    @Test
    fun quotedAttributesDoNotInjectIdsOrHideProgress() {
        val steps = pair(
            """<tool name="x" provider_call_id="A"></tool>""",
            """<tool_result name="x" note="x > y provider_call_id='B'" provider_call_id="A" provider_result_terminal='false' status="ok">waiting</tool_result>""",
        )
        assertEquals(ToolStepStatus.RUNNING, steps.single().status)
        assertEquals("waiting", steps.single().resultContent)
    }

    @Test
    fun successfulTransportDoesNotMaskFailedChecks() {
        val steps = pair(
            """<tool_result name="code_runner:webapp_smoke" status="ok"><content>{"success":true,"data":{"mode":"canvas-simulation","framesRun":1,"ok":false,"missing":["x"],"crashes":[]}}</content></tool_result>""",
        )
        val summary = ToolCallPairingResolver.summarize(steps)
        assertEquals(0, summary.failedCount)
        assertEquals(1, summary.checkFailures)
    }

    @Test
    fun incrementalTraceReusesCompletedStepsAndReplaysOnlyTheLiveResult() {
        val renderer = ToolCallPairingResolver.TraceIndex(7)
        val nodes = ArrayList<MarkdownNodeStable>()
        val content = "记忆".repeat(1_120)
        var parsed = 0
        repeat(303) { n ->
            nodes += xmlNode((2 * n).toString(), """<tool name="query_memory" provider_call_id="id$n"></tool>""")
            nodes += xmlNode((2 * n + 1).toString(),
                """<tool_result name="query_memory" provider_call_id="id$n" status="success"><content>$content</content></tool_result>""")
            val current = renderer.resolve(nodes, null) { parsed++ }
            assertEquals(n + 1, current.size)
        }
        assertEquals(606, parsed)
        val stable = renderer.resolve(nodes, null) { parsed++ }
        assertEquals(606, parsed)
        assertEquals(ToolCallPairingResolver.pairExecutionTrace(nodes, 7) { false }, stable)
        assertEquals(303, ToolCallPairingResolver.summarize(stable).toolCallCount)
        assertTrue(nodes.sumOf { it.content.length } > 728_479)
    }

    @Test
    fun provisionalConflictRollbackAndEqualLengthEditMatchFullReplay() {
        val index = ToolCallPairingResolver.TraceIndex(3)
        val a = xmlNode("1", """<tool name="query_memory" provider_call_id="A"/>""")
        val b = xmlNode("2", """<tool name="query_memory" provider_call_id="B"/>""")
        val result = xmlNode("3", """<tool_result name="query_memory" provider_call_id="A" status="success"><content>A</content></tool_result>""")
        fun verify(nodes: List<MarkdownNodeStable>, live: Int?) {
            val expected = ToolCallPairingResolver.pairExecutionTrace(nodes, 3) { it == live }
            assertEquals(expected, index.resolve(nodes, live))
        }
        verify(listOf(a), null)
        verify(listOf(a, a), 4)
        verify(listOf(a, b), 4)
        verify(listOf(a, b, result), 5)
        val changed = result.copy(content = result.content.replace("\"A\"", "\"B\""))
        verify(listOf(a, b, changed), 5)
        verify(listOf(a, b, changed), null)
        verify(listOf(a, b, result), null)
        verify(listOf(a, b), null)
        verify(emptyList(), null)
    }

    @Test
    fun olderTracePagesStayAnchoredAsResultsArriveAndCoverEveryEntry() {
        val seen = mutableListOf<Int>()
        var window = traceWindow(303, null)
        assertEquals(303, window.end)
        while (true) {
            assertTrue(window.end - window.start <= TRACE_PAGE_SIZE)
            seen.addAll(window.start until window.end)
            if (window.start == 0) break
            window = traceWindow(303, window.start)
        }
        assertEquals((0 until 303).toList(), seen.sorted())
        assertEquals(15, traceWindow(310, window.newerEnd).end)
        assertEquals(311, traceWindow(311, null).end)
        assertFalse(traceWindow(303, null, showAll = true).paginated)
        assertEquals(TraceWindow(0, 0, 0), traceWindow(0, 10))
    }

    @Test
    fun durationAttributeIsParsedAndAggregatedInTraceSummary() {
        val entries =
            pair(
                """<tool name="query_memory" provider_call_id="c1"><param name="query">x</param></tool>""",
                """<tool_result name="query_memory" provider_call_id="c1" status="success" duration_ms="145"><content>ok</content></tool_result>""",
                """<tool name="create_memory" provider_call_id="c2"><param name="title">t</param></tool>""",
                """<tool_result name="create_memory" provider_call_id="c2" status="error" duration_ms="1255"><content>err</content></tool_result>""",
            )
        val steps = entries.filterIsInstance<ExecutionTraceEntry.PairedToolStep>()
        assertEquals(2, steps.size)
        assertEquals(145L, steps[0].durationMs)
        assertEquals(1255L, steps[1].durationMs)

        val summary = ToolCallPairingResolver.summarize(entries)
        assertEquals(1400L, summary.totalDurationMs)
        assertEquals("<1ms", formatToolDuration(0L))
        assertEquals("145ms", formatToolDuration(145L))
        assertEquals("1.4s", formatToolDuration(1400L))
        assertEquals("1m 5s", formatToolDuration(65_000L))
        assertEquals("420 chars", formatPayloadSize(420))
        assertEquals("2.5K", formatPayloadSize(2500))
    }
}
