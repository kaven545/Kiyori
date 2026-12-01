package com.kiyori.runtime.tools.builtin.standard.search

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CodeSearchToolExecutorTest {
    @Test
    fun cancellingCollectorCancelsSearchBeforeAnyResultIsEmitted() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        val executor = CodeSearchToolExecutor {
            entered.complete(Unit)
            try {
                withTimeout(5_000) { awaitCancellation() }
            } finally {
                finished.complete(Unit)
            }
        }
        var emitted = false
        withTimeout(5_000) {
            val collector = launch {
                executor.invokeAndStream(AITool("grep_context")).collect { emitted = true }
            }
            entered.await()
            collector.cancelAndJoin()
            finished.await()
        }
        assertFalse(emitted)
    }

    @Test
    fun synchronousAndFlowEntryUseTheSameExecutor() = runBlocking {
        val executor = CodeSearchToolExecutor { ToolResult(it.name, true, StringResultData("fixture")) }
        val tool = AITool("grep_code")
        assertEquals(executor.invoke(tool), executor.invokeAndStream(tool).first())
    }
}
