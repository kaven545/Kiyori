package com.kiyori.runtime.tools

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import com.ai.assistance.operit.data.model.ToolValidationResult
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.mockito.kotlin.verify

class ToolExecutorTest {
    private val tool = AITool("test", emptyList())

    @Test
    fun `default streaming invocation is cold`() = runBlocking {
        var invocations = 0
        val executor = object : ToolExecutor {
            override fun invoke(tool: AITool): ToolResult {
                invocations += 1
                return ToolResult(tool.name, true, StringResultData("ok"))
            }
        }

        val stream = executor.invokeAndStream(tool)
        assertEquals(0, invocations)
        stream.collect { result -> assertEquals("ok", (result.result as StringResultData).value) }
        assertEquals(1, invocations)
    }

    @Test
    fun `cancelling before collection prevents default invocation`() = runBlocking {
        var invocations = 0
        val executor = object : ToolExecutor {
            override fun invoke(tool: AITool): ToolResult {
                invocations += 1
                return ToolResult(tool.name, true, StringResultData("ok"))
            }
        }

        val stream = executor.invokeAndStream(tool)
        val collection = launch(start = CoroutineStart.LAZY) { stream.collect() }
        collection.cancel()
        collection.join()
        assertEquals(0, invocations)
    }

    @Test
    fun `default streaming propagates invocation failure during collection`() {
        val failure = IllegalStateException("invoke failed")
        val executor = object : ToolExecutor {
            override fun invoke(tool: AITool): ToolResult = throw failure
        }

        assertThrows(IllegalStateException::class.java) {
            runBlocking { executor.invokeAndStream(tool).collect() }
        }
    }

    @Test
    fun `suspend stream is cold and runs once per collection`() = runBlocking {
        var invocations = 0
        val executor = SuspendToolExecutor {
            invocations++
            ToolResult(it.name, true, StringResultData("fixture"))
        }
        val stream = executor.invokeAndStream(tool)
        assertEquals(0, invocations)
        assertEquals(executor.invoke(tool), stream.first())
        stream.first()
        assertEquals(3, invocations)
        val cancelled = launch(start = CoroutineStart.LAZY) { stream.collect() }
        cancelled.cancelAndJoin()
        assertEquals(3, invocations)
    }

    @Test
    fun `cancelling suspend collector reaches action finally without emitting`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        val executor = SuspendToolExecutor {
            entered.complete(Unit)
            try {
                // Bound a broken blocking bridge as well: it must not hold cancelAndJoin until timeout.
                withTimeout(5_000) { awaitCancellation() }
            } finally {
                finished.complete(Unit)
            }
        }
        var emitted = false
        withTimeout(2_000) {
            val collector = launch { executor.invokeAndStream(tool).collect { emitted = true } }
            entered.await()
            collector.cancelAndJoin()
            finished.await()
        }
        assertFalse(emitted)
    }

    @Test
    fun `sync and stream use configured dispatcher and preserve caller context`() = runBlocking {
        val worker = AtomicReference<Thread>()
        Executors.newSingleThreadExecutor { task -> Thread(task, "tool-dispatcher").also(worker::set) }.asCoroutineDispatcher().use { dispatcher ->
            val caller = ToolExecutionManager.ToolRuntimeContext(callerChatId = "chat-fixture")
            val executor = SuspendToolExecutor(dispatcher) {
                assertSame(worker.get(), Thread.currentThread())
                assertSame(caller, ToolExecutionManager.currentToolRuntimeContext())
                ToolResult(it.name, true, StringResultData("ok"))
            }
            ToolExecutionManager.withToolRuntimeContext(caller) {
                assertEquals("ok", (executor.invoke(tool).result as StringResultData).value)
                assertEquals(executor.invoke(tool), executor.invokeAndStream(tool).first())
            }
        }
    }

    @Test
    fun `suspend executor propagates original exception from both entries`() {
        val failure = IllegalStateException("suspend failed")
        val executor = SuspendToolExecutor { throw failure }
        val syncFailure = assertThrows(IllegalStateException::class.java) { executor.invoke(tool) }
        val streamFailure = assertThrows(IllegalStateException::class.java) {
            runBlocking { executor.invokeAndStream(tool).collect() }
        }
        // Coroutine debug stack recovery may copy exceptions; it must retain the original cause.
        for (actual in listOf(syncFailure, streamFailure)) {
            assertEquals(failure.message, actual.message)
            assertSame(failure, generateSequence<Throwable>(actual) { it.cause }.last())
        }
    }

    @Test
    fun `custom validator is used and default validator accepts parameters`() {
        val invalid = ToolValidationResult(false, "parameter rejected")
        val executor = SuspendToolExecutor(validator = { assertSame(tool, it); invalid }) {
            error("validation should prevent execution")
        }
        assertSame(invalid, executor.validateParameters(tool))
        assertTrue(SuspendToolExecutor { error("not executed") }.validateParameters(tool).valid)
    }

    @Test
    fun `handler registers suspend action and description without eager execution`() = runBlocking {
        ToolRegistrationTestFixture().use { fixture ->
            var invocations = 0
            val description: (AITool) -> String = { "description of ${it.name}" }
            fixture.handler.registerSuspendTool(tool.name, description, Dispatchers.Unconfined) {
                invocations++
                ToolResult(it.name, true, StringResultData("registered"))
            }
            assertEquals(listOf(tool.name), fixture.handler.getAllToolNames())
            assertTrue(fixture.handler.getToolExecutor(tool.name) is SuspendToolExecutor)
            verify(fixture.permissions).registerOperationDescription(tool.name, description)
            val stream = fixture.handler.executeToolAndStream(tool)
            assertEquals(0, invocations)
            assertEquals(fixture.handler.executeTool(tool), stream.first())
            assertEquals(2, invocations)
        }
    }

    @Test
    fun `handler stream cancellation reaches registered suspend action`() = runBlocking {
        ToolRegistrationTestFixture().use { fixture ->
            val entered = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            fixture.handler.registerSuspendTool(tool.name) {
                entered.complete(Unit)
                try { withTimeout(5_000) { awaitCancellation() } }
                finally { finished.complete(Unit) }
            }
            withTimeout(2_000) {
                val collector = launch { fixture.handler.executeToolAndStream(tool).collect() }
                entered.await()
                collector.cancelAndJoin()
                finished.await()
            }
        }
    }

    @Test
    fun `handler honors custom suspend validator on sync and stream entries`() = runBlocking {
        ToolRegistrationTestFixture().use { fixture ->
            var invocations = 0
            fixture.handler.registerTool(tool.name, executor = SuspendToolExecutor(
                validator = { ToolValidationResult(false, "parameter rejected") }
            ) {
                invocations++
                ToolResult(it.name, true, StringResultData("unexpected"))
            })
            val expected = ToolResult(tool.name, false, StringResultData(""), "parameter rejected")
            assertEquals(expected, fixture.handler.executeTool(tool))
            assertEquals(expected, fixture.handler.executeToolAndStream(tool).first())
            assertEquals(0, invocations)
        }
    }
}
