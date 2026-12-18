package com.kiyori.runtime.api.chat.enhance

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolInvocation
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.runtime.chat.AssistantReplayHistoryProjector
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ToolExecutionManagerTest {
    @Test
    fun onlyTwoRealCallsReachExecutionWhenReasoningQuotesAThird() = kotlinx.coroutines.test.runTest {
        org.mockito.Mockito.mockStatic(com.kiyori.platform.logging.KiyoriLogger::class.java).use {
            val example = """<tool name="package_proxy"></tool>"""
            val first = """<tool_a name="grep_code" provider_name="DEEPSEEK" provider_call_id="a"></tool_a>"""
            val second = """<tool_b name="read_file_part" provider_name="DEEPSEEK" provider_call_id="b"></tool_b>"""
            val source = "<think>🔎 $example</think>\n$first\n$second"
            val calls = ToolExecutionManager.normalizeProviderInvocations(
                ToolExecutionManager.extractToolInvocations(source),
            )
            assertEquals(listOf("grep_code", "read_file_part"), calls.map { it.tool.name })
            assertEquals(listOf("a", "b"), calls.map { it.providerCallId })
            assertEquals(listOf(first, second), calls.map { it.rawText })
            assertEquals(listOf(first, second), calls.map { source.substring(it.responseLocation) })
            val published = mutableListOf<String>()
            val batch = ToolResultPublication(calls.size) { index, result ->
                published += ToolExecutionManager.formatToolResultForMessage(result, calls[index])
            }
            batch.complete(1, result("read_file_part"))
            assertEquals(0, published.size)
            batch.complete(0, result("grep_code"))
            assertEquals(2, batch.results().size)
            assertEquals(2, published.size)
            val transcript = source + published.joinToString("")
            assertEquals(transcript, AssistantReplayHistoryProjector.requireClosed(transcript, "parallel"))
            val nested = """<tool_result_a name="grep_code"><content>$example</content></tool_result_a>"""
            assertEquals(0, ToolExecutionManager.extractToolInvocations(nested).size)
            assertEquals(0, ToolExecutionManager.extractToolInvocations("text<think>$example").size)
        }
    }

    @Test
    fun directPackageKeepsItsDisplayNameAndIdWithAProxyProtocolName() {
        val target = "code_runner:run_python"
        val invocation = ToolInvocation(
            tool = AITool(name = target), rawText = "", responseLocation = IntRange.EMPTY,
            providerName = "DEEPSEEK", providerCallId = "p",
        )
        val xml = ToolExecutionManager.formatToolResultForMessage(result(target), invocation)
        assertEquals(target, ChatMarkupRegex.nameAttr.find(xml)?.groupValues?.get(1))
        assertEquals("package_proxy", ChatMarkupRegex.extractToolResultProtocolName(xml))
        assertEquals(true, xml.contains("provider_call_id=\"p\""))
    }

    @Test
    fun sameCallIdInDifferentResponsesRemainsTwoDistinctInvocations() {
        val first = ToolInvocation(tool = AITool(name = "calculate"), rawText = "", responseLocation = IntRange.EMPTY,
            providerName = "OPENAI_RESPONSES", providerCallId = "call", providerResponseId = "response-1")
        val second = first.copy(providerResponseId = "response-2")
        assertEquals(listOf(first, second), ToolExecutionManager.normalizeProviderInvocations(listOf(first, first, second)))
    }
    @Test
    fun runtimeChatContextSurvivesDispatcherChangesAndDoesNotLeakBetweenCalls() = kotlinx.coroutines.runBlocking {
        val contexts = (1..12).map {
            ToolExecutionManager.ToolRuntimeContext(
                callerChatId = "chat-$it",
                screenControlTurn = com.kiyori.runtime.tools.agent.ScreenControlTurn("turn-$it", "按 $it+1="),
            )
        }
        kotlinx.coroutines.coroutineScope {
            val jobs = contexts.map { context ->
                launch {
                    ToolExecutionManager.withToolRuntimeContext(context) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            kotlinx.coroutines.delay(5)
                            assertEquals(context.callerChatId, ToolExecutionManager.currentToolRuntimeContext()?.callerChatId)
                            assertEquals(context.screenControlTurn, ToolExecutionManager.currentToolRuntimeContext()?.screenControlTurn)
                        }
                    }
                    assertEquals(null, ToolExecutionManager.currentToolRuntimeContext())
                }
            }
            jobs.forEach { it.join() }
        }
    }

    @Test
    fun providerResult_usesOriginalInvocationNameInsteadOfDisplayName() {
        val invocation =
            ToolInvocation(
                tool = AITool(name = "package_proxy"),
                rawText = "",
                responseLocation = IntRange.EMPTY,
                providerCallId = "call-1",
            )
        val displayResult =
            ToolResult(
                toolName = "terminal:run",
                success = true,
                result = StringResultData("ok"),
            )

        val providerResult =
            ToolExecutionManager.providerResultForInvocation(displayResult, invocation)

        assertEquals("package_proxy", providerResult.toolName)
        assertEquals("terminal:run", displayResult.toolName)
        assertEquals(displayResult.result, providerResult.result)
    }

    @Test
    fun durableTerminalResult_preservesFailureEvidenceInAggregatedProviderOutcome() {
        val terminal =
            ToolExecutionManager.aggregateTerminalToolResult(
                displayToolName = "terminal:run",
                collectedResults =
                    listOf(
                        result("terminal:run", "first"),
                        ToolResult(
                            toolName = "terminal:run",
                            success = false,
                            result = StringResultData("partial terminal output"),
                            error = "second failed",
                        ),
                    ),
            )

        assertEquals("terminal:run", terminal.toolName)
        assertFalse(terminal.success)
        assertEquals("first\nStep error: second failed\npartial terminal output", terminal.result.toString())
        assertEquals("second failed", terminal.error)
    }

    private fun result(name: String, payload: String = name) =
        ToolResult(
            toolName = name,
            success = true,
            result = StringResultData(payload),
        )
}
