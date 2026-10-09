package com.kiyori.runtime.api.chat.enhance

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolInvocation
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.tools.ToolExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ToolExecutionCancellationTest {
    @Test fun executorCancellationCannotBecomeNormalTerminalFailure() = runBlocking {
        val invocation = ToolInvocation(AITool(name = "test_tool"), "", IntRange.EMPTY)
        val results = mutableListOf<ToolResult>()
        val executor = object : ToolExecutor {
            override fun invoke(tool: AITool): ToolResult = error("Streaming method must be used")
            override fun invokeAndStream(tool: AITool): Flow<ToolResult> = flow {
                emit(ToolResult(toolName = tool.name, success = true, result = StringResultData("partial")))
                throw CancellationException("executor cancelled")
            }
        }
        try {
            ToolExecutionManager.executeToolSafely(invocation, executor).toList(results)
            fail("Cancellation must reach lifecycle settlement")
        } catch (cancelled: CancellationException) {
            assertEquals("executor cancelled", cancelled.message)
        }
        assertEquals(1, results.size)
        assertTrue(results.single().success)
        assertEquals("partial", results.single().result.toString())
    }
}
