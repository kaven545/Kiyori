package com.kiyori.runtime.api.chat.enhance

import android.util.Log
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolInvocation
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.model.ToolValidationResult
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.runtime.tools.ToolExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mockStatic

/**
 * Regression coverage for issue #1059: tool round markup was appended to the assistant stream
 * without a line break, so the XML block detector - which only opens a block at a line boundary -
 * treated the tool result as plain model text.
 */
class ToolExecutionManagerMarkupTest {

    private val toolResultMarkup =
        "<tool_result_Xy9Z name=\"zhipu_draw\" status=\"success\">" +
            "<content>{\"filepath\":\"/sdcard/a.png\"}</content></tool_result_Xy9Z>"

    /** Streaming tool call: the provider closes the tool tag without a trailing newline. */
    private val streamedRound = "先画一张\n<tool_aB12 name=\"zhipu_draw\">\n</tool_aB12>"

    /** Non-streaming tool call: the provider emits the tool XML first, then the model text. */
    private val nonStreamedRound =
        "\n<tool_aB12 name=\"zhipu_draw\">\n</tool_aB12>\n画完你自己看"

    @Test
    fun ensureOwnLine_startsToolResultOnItsOwnLineAfterStreamedToolCall() {
        val round = streamedRound + ToolExecutionManager.ensureOwnLine(toolResultMarkup)

        assertToolResultOpensAtLineStart(round)
    }

    @Test
    fun ensureOwnLine_startsToolResultOnItsOwnLineAfterNonStreamedModelText() {
        // The model text ends mid-line, which is what let the raw JSON surface as model output.
        val round = nonStreamedRound + ToolExecutionManager.ensureOwnLine(toolResultMarkup)

        assertToolResultOpensAtLineStart(round)
    }

    @Test
    fun ensureOwnLine_keepsAssistantTextEmittedBeforeTheToolCallIntact() {
        val round = streamedRound + ToolExecutionManager.ensureOwnLine(toolResultMarkup)

        // The text the model produced before calling the tool must survive exactly once.
        assertEquals(1, occurrencesOf(round, "先画一张"))
        assertEquals(1, occurrencesOf(round, "<tool_result_Xy9Z"))
    }

    @Test
    fun ensureOwnLine_separatesConsecutiveToolResultsOfOneBatch() {
        val secondResult = toolResultMarkup.replace("Xy9Z", "Qw7K")
        val round =
            streamedRound +
                ToolExecutionManager.ensureOwnLine(toolResultMarkup) +
                ToolExecutionManager.ensureOwnLine(secondResult)

        assertToolResultOpensAtLineStart(round)
        assertEquals(2, ChatMarkupRegex.toolResultTag.findAll(round).count())
        assertTrue(round.contains("</tool_result_Xy9Z>\n\n<tool_result_Qw7K"))
    }

    @Test
    fun ensureOwnLine_doesNotStackRedundantBlankLines() {
        assertEquals("\ndone\n", ToolExecutionManager.ensureOwnLine("\ndone\n"))
    }

    private fun assertToolResultOpensAtLineStart(round: String) {
        val openingTagIndex = round.indexOf("<tool_result_")
        assertTrue("tool result markup missing", openingTagIndex > 0)
        assertEquals(
            "tool result markup must open a new line so it is parsed as XML, not as model text",
            '\n',
            round[openingTagIndex - 1]
        )
    }

    private fun occurrencesOf(haystack: String, needle: String): Int =
        haystack.split(needle).size - 1

    @Test
    fun executeToolSafelyIsolatesValidationAndSyncStreamCreationErrors() = runBlocking {
        mockStatic(Log::class.java).use {
            val invocation =
                ToolInvocation(
                    tool = AITool(name = "faulty_tool"),
                    rawText = "<tool name=\"faulty_tool\"/>",
                    responseLocation = 0..1,
                )

            val throwingValidator =
                object : ToolExecutor {
                    override fun validateParameters(tool: AITool): ToolValidationResult {
                        throw IllegalStateException("validator crashed")
                    }

                    override fun invoke(tool: AITool): ToolResult = error("unreachable")
                }
            val validatorResults = ToolExecutionManager.executeToolSafely(invocation, throwingValidator).toList()
            assertEquals(1, validatorResults.size)
            assertFalse(validatorResults.single().success)
            assertTrue(validatorResults.single().error.orEmpty().contains("validator crashed"))

            val throwingStreamBuilder =
                object : ToolExecutor {
                    override fun invoke(tool: AITool): ToolResult = error("unreachable")
                    override fun invokeAndStream(tool: AITool): Flow<ToolResult> {
                        throw NullPointerException()
                    }
                }
            val syncErrorResults = ToolExecutionManager.executeToolSafely(invocation, throwingStreamBuilder).toList()
            assertEquals(1, syncErrorResults.size)
            assertFalse(syncErrorResults.single().success)
            assertTrue(syncErrorResults.single().error.orEmpty().contains("NullPointerException"))
            assertFalse(syncErrorResults.single().error.orEmpty().endsWith(": null"))

            val cancellingExecutor =
                object : ToolExecutor {
                    override fun invoke(tool: AITool): ToolResult = error("unreachable")
                    override fun invokeAndStream(tool: AITool): Flow<ToolResult> = flow {
                        throw CancellationException("user stop")
                    }
                }
            var caughtCancellation = false
            try {
                ToolExecutionManager.executeToolSafely(invocation, cancellingExecutor).toList()
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
            assertTrue("CancellationException must propagate out of executeToolSafely", caughtCancellation)
        }
    }

    @Test
    fun formatToolResultIncludesDurationOnlyInMessageMarkupAndNeverInModelProjection() {
        val result = ToolResult(toolName = "query_memory", success = true, result = StringResultData("ok"))
        val messageXml =
            ConversationMarkupManager.formatToolResultForMessage(
                result = result,
                providerToolName = "query_memory",
                providerCallId = "call_1",
                providerResultTerminal = true,
                durationMs = 245L,
            )
        assertTrue(messageXml.contains("""duration_ms="245""""))

        val modelXml = ConversationMarkupManager.formatToolResultForModel(result)
        assertFalse(modelXml.contains("duration_ms"))
    }
}
