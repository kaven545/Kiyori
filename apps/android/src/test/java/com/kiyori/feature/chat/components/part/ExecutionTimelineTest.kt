package com.kiyori.feature.chat.components.part

import com.kiyori.data.preferences.ToolCollapseMode
import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import com.kiyori.ui.common.markdown.MarkdownGroupedItem
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionTimelineTest {
    private fun xml(content: String) = MarkdownNodeStable(
        type = MarkdownProcessorType.XML_BLOCK,
        content = content,
        children = emptyList(),
    )

    private fun tool(id: Int, name: String = "read_file") =
        xml("""<tool name="$name" provider_call_id="$id"><param name="path">/data/private/$id.kt</param></tool>""")

    private fun result(id: Int, status: String = "ok", value: String = "done") =
        xml("""<tool_result name="read_file" provider_call_id="$id" status="$status"><content>$value</content></tool_result>""")

    private fun trace(
        nodes: List<MarkdownNodeStable>,
        streaming: Boolean = false,
        showThinking: Boolean = true,
    ) = ToolCallPairingResolver.TraceIndex(0).timeline(TraceInput(nodes, null, streaming, showThinking))

    @Test
    fun liveGroupKeepsItsIdentityBetweenSubstreamsAndThoughts() {
        val group = ThinkToolsXmlNodeGrouper(showThinkingProcess = true, streaming = true)
        val nodes = listOf(
            tool(1), result(1), xml("<think>next</think>"), xml("<meta>metadata</meta>"),
            xml("  ").copy(type = MarkdownProcessorType.PLAIN_TEXT), tool(2), result(2),
        )
        for (n in 1..nodes.size) {
            assertEquals(
                MarkdownGroupedItem.Group(0, n - 1, "tools-only-0"),
                group.group(nodes.take(n), "stream").single(),
            )
        }
        assertEquals(
            group.group(nodes, "stream"),
            ThinkToolsXmlNodeGrouper(true).group(nodes, "static"),
        )
    }

    @Test
    fun onlyTheMessageAndManualChoiceControlExpansion() {
        repeat(100) {
            assertTrue(traceExpanded(streaming = true, manual = null))
            assertFalse(traceExpanded(streaming = true, manual = false))
        }
        assertFalse(traceExpanded(streaming = false, manual = null))
        assertTrue(traceExpanded(streaming = false, manual = true))
        assertFalse(traceExpanded(streaming = false, manual = false))
    }

    @Test
    fun userInteractedSingleToolKeepsItsReaderThroughHandover() {
        val session = TraceReaderSession("chat:7:1")
        val single = listOf(tool(1), result(1))
        val live = ThinkToolsXmlNodeGrouper(true, streaming = true, session = session)
        val part = live.group(single, "stream").single() as MarkdownGroupedItem.Group
        session.interacted += part.stableKey
        assertEquals(part, ThinkToolsXmlNodeGrouper(true, session = session).group(single, "static").single())
        assertEquals(2, ThinkToolsXmlNodeGrouper(true).group(single, "other").size)
    }

    @Test
    fun readOnlyPreferenceAndStatusAndProseStayOutsideTheReader() {
        val group = ThinkToolsXmlNodeGrouper(true, toolCollapseMode = ToolCollapseMode.READ_ONLY, streaming = true)
        val prose = xml("answer").copy(type = MarkdownProcessorType.PLAIN_TEXT)
        val nodes = listOf(tool(1), xml("<status>permission</status>"), tool(2, "write_file"), prose, tool(3))
        assertEquals(
            listOf(
                MarkdownGroupedItem.Group(0, 0, "tools-only-0"),
                MarkdownGroupedItem.Single(1),
                MarkdownGroupedItem.Single(2),
                MarkdownGroupedItem.Single(3),
                MarkdownGroupedItem.Group(4, 4, "tools-only-4"),
            ),
            group.group(nodes, "stream"),
        )
    }

    @Test
    fun hiddenThoughtsNeverBecomeVisibleStepsOrBreakPairing() {
        val nodes = listOf(tool(1), xml("<think>private</think>"), result(1), tool(2))
        assertEquals(1, ThinkToolsXmlNodeGrouper(false).group(nodes, "static").size)
        val timeline = trace(nodes, showThinking = false)
        assertEquals(2, timeline.entries.size)
        assertEquals(1, timeline.successCount)
        assertFalse(timeline.summary.hasThinking)
        assertFalse(timeline.entries.any { it is ExecutionTraceEntry.ThinkingStep })
        assertFalse(timeline.preview.toString().contains("private"))
        assertEquals(3, trace(nodes).entries.size)
    }

    @Test
    fun sameLengthMiddleRevisionInvalidatesSnapshotAndReplaysPairing() {
        val index = ToolCallPairingResolver.TraceIndex(0)
        val old = listOf(tool(1), result(1, "error", "AAAA"), tool(2), result(2))
        val revised = old.toMutableList().apply { this[1] = old[1].copy(content = old[1].content.replace("AAAA", "BBBB")) }
        val first = TraceInput(old, null, true, true)
        assertEquals(first, TraceInput(old.toList(), null, true, true))
        val next = TraceInput(revised, null, true, true)
        assertNotEquals(first, next)
        assertNotEquals(first, TraceInput(old, 2, true, true))
        assertNotEquals(first, TraceInput(old, null, false, true))
        assertNotEquals(first, TraceInput(old, null, true, false))
        val original = index.timeline(first)
        assertEquals("BBBB", index.timeline(next).failures.single().resultContent)
        assertEquals("AAAA", original.failures.single().resultContent)
    }

    @Test
    fun closingWithUnfinishedCallsDoesNotInventSuccessOrMutateTheIndex() {
        val index = ToolCallPairingResolver.TraceIndex(0)
        val nodes = listOf(tool(1), tool(2), result(2))
        val active = index.timeline(TraceInput(nodes, null, true, true))
        val stopped = index.timeline(TraceInput(nodes, null, false, true))
        assertEquals(1, active.summary.runningCount)
        assertEquals(0, stopped.summary.runningCount)
        assertEquals(1, stopped.summary.unknownCount)
        assertEquals(1, stopped.successCount)
        assertEquals(ToolStepStatus.UNKNOWN, stopped.preview.first().status)
        assertEquals(ToolStepStatus.RUNNING, active.preview.first().status)
        assertEquals(2, index.timeline(TraceInput(nodes + result(1), null, false, true)).successCount)
    }

    @Test
    fun longTraceKeepsCompleteOrderedRowsAndOnlyThreePreviewSlots() {
        val inputs = (1..303).flatMap { listOf(tool(it), result(it, if (it % 10 == 0) "error" else "ok")) }
        val index = ToolCallPairingResolver.TraceIndex(0)
        val first = index.timeline(TraceInput(inputs, null, true, true))
        assertEquals(303, first.rows(false).size)
        assertEquals(303, first.entries.map { it.stableKey }.distinct().size)
        assertEquals(273, first.successCount)
        assertEquals(30, first.rows(true).size)
        assertEquals((10..300 step 10).map(Int::toString), first.failures.map { it.callId })
        assertEquals(listOf(301, 302, 303), first.preview.map { it.ordinal })
        val updated = index.timeline(TraceInput(inputs + tool(304), null, true, true))
        assertSame(first.entries[15], updated.entries[15])
        assertEquals(listOf(302, 303, 304), updated.preview.map { it.ordinal })
        assertEquals("304.kt", updated.preview.last().fileName)
        assertEquals(3, first.preview.size)
    }

    @Test
    fun previewContainsNeitherRawResultsNorCommandsOrMemoryBodies() {
        val secret = "example-private-body"
        val rows = listOf(
            xml("""<tool name="terminal"><param name="command">$secret</param></tool>"""),
            xml("""<tool name="create_memory"><param name="content">$secret</param></tool>"""),
            xml("""<tool name="read_file"><param name="path">/root/file?token=$secret</param></tool>"""),
            xml("""<tool_result name="read_file" status="ok"><content>$secret</content></tool_result>"""),
        )
        val timeline = trace(rows)
        assertFalse(timeline.preview.toString().contains(secret))
        assertTrue(timeline.preview.all { it.fileName == null })
        assertEquals(secret, (timeline.entries.last() as ExecutionTraceEntry.PairedToolStep).resultContent)
    }

    @Test
    fun smokeFailureAndTransportFailureAreBothFilterableAndNotSuccesses() {
        val smoke = xml(
            """<tool_result name="code_runner:webapp_smoke" status="ok"><content>{"success":true,"data":{"mode":"canvas-simulation","framesRun":1,"ok":false,"missing":["x"],"crashes":[]}}</content></tool_result>""",
        )
        val timeline = trace(listOf(smoke, tool(1), result(1, "error"), result(2)))
        assertEquals(2, timeline.failures.size)
        assertEquals(1, timeline.successCount)
        assertEquals(1, timeline.summary.checkFailures)
        assertEquals(2, timeline.summary.orphanResultCount)
        assertEquals(ToolStepStatus.FAILED, timeline.preview.first().status)
        assertTrue(trace(listOf(tool(1), result(1))).rows(true).isEmpty())
    }

    @Test
    fun cancellationDoesNotPublishOrCorruptAnIncompletePrefix() {
        val index = ToolCallPairingResolver.TraceIndex(0)
        val input = TraceInput((1..20).flatMap { listOf(tool(it), result(it)) }, null, true, true)
        var checks = 0
        assertThrows(CancellationException::class.java) {
            index.timeline(input) { if (++checks == 13) throw CancellationException() }
        }
        assertEquals(20, index.timeline(input).successCount)
    }

    @Test
    fun ordinalsPreserveOriginalStepIndicesInFailedFilterView() {
        val inputs = (1..30).flatMap { listOf(tool(it), result(it, if (it % 10 == 0) "error" else "ok")) }
        val timeline = trace(inputs)
        assertEquals(listOf(10, 20, 30), timeline.failures.map { timeline.ordinalOf(it) })
        assertEquals(1, timeline.ordinalOf(timeline.entries.first()))
        assertEquals(30, timeline.ordinalOf(timeline.entries.last()))
    }

    @Test
    fun pendingCountDoesNotDoubleCountConflictingUnknownSteps() {
        val duplicate = listOf(
            tool(1),
            tool(1),
            xml("""<tool_result name="read_file" provider_call_id="1"><content>ambiguous</content></tool_result>"""),
        )
        val timeline = trace(duplicate, streaming = false)
        assertEquals(3, timeline.entries.size)
        // All three entries have indicator == UNKNOWN (two conflicted calls + one conflicted orphan without status),
        // and each must be counted exactly once rather than adding unknownCount + reviewCount.
        assertEquals(3, timeline.pendingCount)
    }

    @Test
    fun sessionCachesIndexAndTimelineAcrossStreamToStaticHandover() {
        val session = TraceReaderSession("chat:42:0")
        val nodes = listOf(tool(1, "apply_file"), result(1, "ok"), tool(2, "DELETE_FILE"), result(2, "ok"))
        val index1 = session.indexFor("chat:42:0:tools-only-0", 0)
        val live = index1.timeline(TraceInput(nodes, null, streaming = true, showThinking = true))
        session.cacheTimeline("chat:42:0:tools-only-0", live)

        val index2 = session.indexFor("chat:42:0:tools-only-0", 0)
        assertSame(index1, index2)
        assertSame(live, session.cachedTimeline("chat:42:0:tools-only-0"))
        assertEquals(listOf("1.kt", "2.kt"), live.preview.map { it.fileName })
    }
}
