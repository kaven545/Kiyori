package com.kiyori.runtime.api.chat.enhance

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolInvocation
import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ToolExecutionManagerTest {
    @Test
    fun sameCallIdInDifferentResponsesRemainsTwoDistinctInvocations() {
        val first = ToolInvocation(tool = AITool(name = "calculate"), rawText = "", responseLocation = IntRange.EMPTY,
            providerName = "OPENAI_RESPONSES", providerCallId = "call", providerResponseId = "response-1")
        val second = first.copy(providerResponseId = "response-2")
        assertEquals(listOf(first, second), ToolExecutionManager.normalizeProviderInvocations(listOf(first, first, second)))
    }
    @Test
    fun runtimeChatContextSurvivesDispatcherChangesAndDoesNotLeakBetweenCalls() = kotlinx.coroutines.runBlocking {
        val contexts = (1..12).map { ToolExecutionManager.ToolRuntimeContext(callerChatId = "chat-$it") }
        kotlinx.coroutines.coroutineScope {
            val jobs = contexts.map { context ->
                launch {
                    ToolExecutionManager.withToolRuntimeContext(context) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            kotlinx.coroutines.delay(5)
                            assertEquals(context.callerChatId, ToolExecutionManager.currentToolRuntimeContext()?.callerChatId)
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
