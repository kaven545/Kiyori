package com.kiyori.runtime.chat

import com.kiyori.data.audit.ConversationAuditHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationToolResultPrunerTest {
    @Test
    fun shortResultsReleaseUnusedBudgetToLongResultsRegardlessOfOrder() {
        fun wrap(text: String) = "<tool_result><content>$text</content></tool_result>"
        val input = List(99) { wrap("OK") } + wrap("x".repeat(9000))
        val (forward, report) = ConversationToolResultPruner.pruneMessagesWithBudget(input, 5000)
        val (backward, reversedReport) = ConversationToolResultPruner.pruneMessagesWithBudget(input.reversed(), 5000)
        assertEquals(forward, backward.reversed())
        assertEquals(report, reversedReport)
        assertEquals(1, report.prunedResultCount)
        assertTrue(report.projectedPayloadChars in 4900L..5000L)
        assertEquals(input.first(), forward.first())
        assertTrue(forward.last().contains("tool_result_pruned"))
    }

    @Test
    fun smallToolResultKeepsItsOriginalMarkupAndIsNotPruned() {
        val content =
            """<tool_result_A1 name="shell" provider_call_id="call_1" status="success"><content>ok</content></tool_result_A1>"""

        val result = ConversationToolResultPruner.pruneContent(content)

        assertEquals(content, result.content)
        assertEquals(1, result.report.inspectedResultCount)
        assertEquals(0, result.report.prunedResultCount)
        assertEquals(2L, result.report.originalPayloadChars)
        assertEquals(2L, result.report.projectedPayloadChars)
    }

    @Test
    fun largeToolResultUsesDeterministicHeadMiddleTailProjection() {
        val payload =
            "HEAD".repeat(3_000) +
                "MIDDLE".repeat(2_000) +
                "TAIL".repeat(2_000)
        val content =
            """<tool_result_A1 name="shell" provider_call_id="call_1" status="success"><content>$payload</content></tool_result_A1>"""

        val result = ConversationToolResultPruner.pruneContent(content)
        val digest = ConversationAuditHasher.sha256(payload)

        assertTrue(result.content.contains("""name="shell""""))
        assertTrue(result.content.contains("""provider_call_id="call_1""""))
        assertTrue(result.content.contains("[tool_result_pruned"))
        assertTrue(result.content.contains("sha256=$digest"))
        assertTrue(result.content.contains(payload.take(8_192)))
        assertTrue(result.content.contains(payload.takeLast(4_096)))
        assertFalse(result.content.contains(payload))
        assertEquals(1, result.report.inspectedResultCount)
        assertEquals(1, result.report.prunedResultCount)
        assertEquals(payload.length.toLong(), result.report.originalPayloadChars)
        assertEquals(
            result.report.originalPayloadChars - result.report.omittedPayloadChars,
            result.report.projectedPayloadChars,
        )
    }

    @Test
    fun multipleToolResultsAggregateWithoutChangingUnrelatedText() {
        val first = "a".repeat(ConversationToolResultPruner.MAX_PAYLOAD_CHARS + 1)
        val second = "b".repeat(ConversationToolResultPruner.MAX_PAYLOAD_CHARS + 1)
        val content =
            "prefix " +
                """<tool_result_A1 name="first" status="success"><content>$first</content></tool_result_A1>""" +
                " middle " +
                """<tool_result_A2 name="second" status="success"><content>$second</content></tool_result_A2>""" +
                " suffix"

        val result = ConversationToolResultPruner.pruneContent(content)

        assertTrue(result.content.startsWith("prefix "))
        assertTrue(result.content.endsWith(" suffix"))
        assertEquals(2, result.report.inspectedResultCount)
        assertEquals(2, result.report.prunedResultCount)
        assertTrue(result.report.omittedPayloadChars > 0L)
        assertTrue(
            result.report.projectedPayloadChars < result.report.originalPayloadChars
        )
    }

    @Test
    fun pruneMessagesWithBudgetTightensPerResultLimitForManyLargeResults() {
        val resultCount = 50
        val singlePayload = "X".repeat(20_000)
        val giantAssistantMessage =
            buildString {
                repeat(resultCount) { idx ->
                    append(
                        """<tool_result_R$idx name="search" status="success"><content>$singlePayload</content></tool_result_R$idx>"""
                    )
                }
            }

        val (prunedMessages, report) =
            ConversationToolResultPruner.pruneMessagesWithBudget(
                contents = listOf("user question", giantAssistantMessage),
                maxTotalToolResultChars = 100_000,
            )

        assertEquals(2, prunedMessages.size)
        assertEquals("user question", prunedMessages[0])
        assertEquals(resultCount, report.inspectedResultCount)
        assertEquals(resultCount, report.prunedResultCount)
        assertEquals(resultCount * 20_000L, report.originalPayloadChars)
        assertTrue(report.projectedPayloadChars <= 100_000L)
        assertTrue(report.projectedPayloadChars < report.originalPayloadChars)
        assertEquals(
            report.originalPayloadChars - report.omittedPayloadChars,
            report.projectedPayloadChars,
        )
    }

    @Test
    fun hardBudgetIncludesMarkersEvenWhenResultsOutnumberAvailableCharacters() {
        val payload = "😀".repeat(600)
        val messages = List(150) { "<tool_result><error>$payload</error></tool_result>" }
        for (budget in listOf(120_000, 20_000, 1_000, 10, 0)) {
            val (projected, report) = ConversationToolResultPruner.pruneMessagesWithBudget(messages, budget)
            val excerpts = projected.map { it.substringAfter("<error>").substringBefore("</error>") }
            assertEquals(150, report.prunedResultCount)
            assertEquals(excerpts.sumOf { it.length.toLong() }, report.projectedPayloadChars)
            assertTrue(report.projectedPayloadChars <= budget)
            assertTrue(excerpts.all { it == it.encodeToByteArray().decodeToString() })
        }
    }
}
