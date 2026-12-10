package com.kiyori.runtime.tools.system

import com.kiyori.runtime.tools.system.action.monitorShellCommand
import com.kiyori.runtime.tools.system.shell.ShellExecutor
import com.kiyori.runtime.tools.system.shell.ShellProcess
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.*

class DebuggerShellMonitoringTest {
    @Test fun `unexpected process exit reports failure and destroys the process`() = runBlocking {
        val process: ShellProcess = mock()
        whenever(process.stdout).thenReturn(emptyFlow())
        whenever(process.stderr).thenReturn(emptyFlow())
        whenever(process.waitFor()).thenReturn(7)
        val executor: ShellExecutor = mock()
        whenever(executor.startProcess("monitor")).thenReturn(process)
        try {
            monitorShellCommand(executor, "monitor", {}, {})
            fail("A stopped persistent monitor must not leave a half-running session")
        } catch (error: IOException) {
            assertTrue(error.message.orEmpty().contains("code 7"))
        }
        verify(process).destroy()
    }

    @Test fun `stop waits for both readers before destroying the process`() = runBlocking {
        val readers = AtomicInteger()
        val ready = CompletableDeferred<Unit>()
        val destroyed = AtomicInteger()
        fun pipe() = flow<String> {
            if (readers.incrementAndGet() == 2) ready.complete(Unit)
            try { awaitCancellation() } finally { readers.decrementAndGet() }
        }
        val process: ShellProcess = mock()
        whenever(process.stdout).thenReturn(pipe())
        whenever(process.stderr).thenReturn(pipe())
        doAnswer { assertEquals(0, readers.get()); destroyed.incrementAndGet(); null }.whenever(process).destroy()
        val executor: ShellExecutor = mock()
        whenever(executor.startProcess("monitor")).thenReturn(process)
        val job = launch { monitorShellCommand(executor, "monitor", {}, {}) }
        withTimeout(5_000) { ready.await(); job.cancelAndJoin() }
        assertEquals(1, destroyed.get())
    }

    @Test fun `reader failure propagates locally after sibling and process cleanup`() = runBlocking {
        val stdoutReady = CompletableDeferred<Unit>()
        var stdoutClosed = false
        val failure = IOException("Stream Closed")
        val process: ShellProcess = mock()
        whenever(process.stdout).thenReturn(flow {
            stdoutReady.complete(Unit)
            try { awaitCancellation() } finally { stdoutClosed = true }
        })
        whenever(process.stderr).thenReturn(flow { stdoutReady.await(); throw failure })
        val executor: ShellExecutor = mock()
        whenever(executor.startProcess("monitor")).thenReturn(process)
        try {
            withTimeout(5_000) { monitorShellCommand(executor, "monitor", {}, {}) }
            fail("Expected a failed monitoring session")
        } catch (actual: IOException) {
            assertEquals(failure.message, actual.message)
        }
        assertTrue(stdoutClosed)
        verify(process).destroy()
    }

    @Test fun `process arriving after stop is destroyed without starting readers`() = runBlocking {
        val starting = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val process: ShellProcess = mock()
        val executor: ShellExecutor = mock()
        whenever(executor.startProcess("monitor")).thenAnswer {
            process
        }
        // 非可取消启动代表同步 Binder 调用；返回时 owner 仍须清理进程。
        val delayed = object : ShellExecutor by executor {
            override suspend fun startProcess(command: String): ShellProcess {
                withContext(NonCancellable) { starting.complete(Unit); release.await() }
                return process
            }
        }
        val job = launch { monitorShellCommand(delayed, "monitor", {}, {}) }
        withTimeout(5_000) { starting.await() }
        job.cancel()
        release.complete(Unit)
        withTimeout(5_000) { job.join() }
        verify(process).destroy()
        verify(process, never()).stdout
        verify(process, never()).stderr
        Unit
    }
}
