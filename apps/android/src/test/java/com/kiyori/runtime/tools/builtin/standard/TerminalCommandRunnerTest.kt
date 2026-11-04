package com.kiyori.runtime.tools.builtin.standard

import com.ai.assistance.operit.terminal.CommandCancellationResult
import com.ai.assistance.operit.terminal.CommandExecutionEvent
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Test

class TerminalCommandRunnerTest {
    private class Backend : TerminalCommandBackend {
        val entered = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        var failure: Exception? = null
        var cleanupFailure: Exception? = null
        var immediate = false
        var endEarly = false
        var completed = false
        var generation = 1L
        val cancellations = mutableListOf<Pair<String, String>>()
        override fun events(sessionId: String, command: String, commandId: String): Flow<CommandExecutionEvent> = flow {
            entered.complete(Unit)
            emit(CommandExecutionEvent("other", sessionId, "wrong", false))
            emit(CommandExecutionEvent(commandId, "other", "wrong", false))
            emit(CommandExecutionEvent(commandId, sessionId, "first\n", false))
            failure?.let { throw it }
            if (endEarly) return@flow
            if (!immediate) stopped.await()
            completed = true
            emit(CommandExecutionEvent(commandId, sessionId, "", true, if (immediate) 0 else -1))
            error("Collector must stop at completion")
        }
        override suspend fun cancel(sessionId: String, commandId: String, settleTimeoutMs: Long): CommandCancellationResult {
            cancellations.add(sessionId to commandId)
            cleanupFailure?.let { throw it }
            stopped.complete(Unit)
            return CommandCancellationResult(true, true, true, false, true)
        }
        override suspend fun ensureReady(sessionId: String) = true
        override fun generation(sessionId: String) = generation
        override fun healthy(sessionId: String) = true
    }

    @Test fun `immediate completion captures ordered own output without cancellation`() = runBlocking {
        val backend = Backend().apply { immediate = true }
        val chunks = mutableListOf<String>()
        val result = TerminalCommandRunner(backend).run("session", "command", null, "op") {
            chunks.add(it.output)
        }
        assertEquals(listOf("first\n"), chunks)
        assertEquals("first\n", result.capture.output)
        assertTrue(result.capture.hasCompleted)
        assertEquals(0, result.capture.exitCode)
        assertFalse(result.timedOut)
        assertTrue(result.contextPreserved)
        assertTrue(backend.cancellations.isEmpty())
    }

    @Test fun `deadline cancels exact command and drains real completion`() = runBlocking {
        val backend = Backend()
        val result = TerminalCommandRunner(backend).run("session", "command", 20, "op")
        assertEquals(listOf("session" to "op"), backend.cancellations)
        assertTrue(result.timedOut)
        assertTrue(result.capture.hasCompleted)
        assertEquals(-1, result.capture.exitCode)
    }

    @Test fun `caller cancellation stops real command and propagates cancellation`() = runBlocking {
        val backend = Backend()
        val running = launch { TerminalCommandRunner(backend).run("session", "command", null, "op") }
        backend.entered.await()
        running.cancelAndJoin()
        assertTrue(running.isCancelled)
        assertEquals(listOf("session" to "op"), backend.cancellations)
    }

    @Test fun `already cancelled caller cannot submit a command`() = runBlocking {
        val backend = Backend()
        val cancelled = Job().apply { cancel() }
        val running = CoroutineScope(coroutineContext + cancelled).launch(start = CoroutineStart.UNDISPATCHED) {
            TerminalCommandRunner(backend).run("session", "command", null, "op")
        }
        running.join()
        assertFalse(backend.entered.isCompleted)
        assertTrue(backend.cancellations.isEmpty())
    }

    @Test fun `collector failure keeps first error and suppresses cancellation failure`() = runBlocking {
        val original = IOException("provider failure")
        val cleanup = IOException("cancellation failure")
        val backend = Backend().apply { failure = original; cleanupFailure = cleanup }
        try {
            TerminalCommandRunner(backend).run("session", "command", null, "op")
            fail("Failed backend returned success")
        } catch (error: IOException) {
            // 协程调试栈恢复可能复制 exception；验证原始因果链与清理错误，不能依赖外层引用身份。
            val chain = generateSequence<Throwable>(error) { it.cause }.toList()
            assertTrue(chain.any { it === original })
            assertEquals(original.message, error.message)
            assertTrue(chain.flatMap { it.suppressed.toList() }.any {
                it.message == cleanup.message && generateSequence(it) { cause -> cause.cause }.any { cause -> cause === cleanup }
            })
        }
        assertEquals(listOf("session" to "op"), backend.cancellations)
    }

    @Test fun `consumer failure stops command rather than leaving background execution`() = runBlocking {
        val backend = Backend()
        val original = IllegalStateException("consumer gone")
        try {
            TerminalCommandRunner(backend).run("session", "command", null, "op") { throw original }
            fail("Consumer failure returned success")
        } catch (error: IllegalStateException) {
            assertTrue(generateSequence<Throwable>(error) { it.cause }.any { it === original })
            assertEquals(original.message, error.message)
        }
        assertEquals(listOf("session" to "op"), backend.cancellations)
    }

    @Test fun `shell generation replacement invalidates context preservation`() = runBlocking {
        val backend = Backend().apply { immediate = true }
        val result = TerminalCommandRunner(backend).run("session", "command", null, "op") {
            backend.generation = 2
        }
        assertTrue(result.sessionRecovered)
        assertFalse(result.contextPreserved)
    }

    @Test fun `stream ending without completion is failure and stops exact command`() = runBlocking {
        val backend = Backend().apply { endEarly = true }
        try {
            TerminalCommandRunner(backend).run("session", "command", null, "op")
            fail("Missing completion returned success")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("before command completion"))
        }
        assertEquals(listOf("session" to "op"), backend.cancellations)
    }
}
