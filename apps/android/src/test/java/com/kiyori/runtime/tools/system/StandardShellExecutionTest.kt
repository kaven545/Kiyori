package com.kiyori.runtime.tools.system

import com.kiyori.runtime.tools.system.shell.StandardShellProcess
import com.kiyori.runtime.tools.system.shell.executeStandardShellCommand
import com.kiyori.runtime.tools.system.shell.standardShellArguments
import com.kiyori.runtime.tools.system.shell.shellLines
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StandardShellExecutionTest {
    @get:Rule val temporary = TemporaryFolder()

    // 宿主验证真实 Shell/进程管道；Android 使用的固定 argv 另行断言，不冒充设备实测。
    private fun shell(): String {
        if (File("/bin/sh").isFile) return "/bin/sh"
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.asSequence().map { File(it, "../bin/bash.exe").canonicalFile }
            .first { it.isFile }.absolutePath
    }

    private fun start(command: String): Process {
        // Git Bash 在 Windows 上会再次转换 -c 参数的双引号，-s 避免测试宿主重写源码。
        // Android 的真实 -c argv 在下方单独断言；这里验证同一脚本的执行与管道行为。
        return ProcessBuilder(shell(), "-s").start().also {
            it.outputStream.write((command + "\n").toByteArray(Charsets.UTF_8))
            it.outputStream.flush()
        }
    }
    private fun quote(value: String) = "'" + value.replace("'", "'\"'\"'") + "'"

    @Test fun `quotes assignments and metacharacters are interpreted once`() = runBlocking {
        val directory = File(temporary.root, "目录 space ' quote ; dollar$ & literal").absolutePath.replace('\\', '/')
        val command = "mkdir -p ${quote(directory)} && LC_ALL=C printf '%s|%s' ${quote(directory)} ''"
        assertArrayEquals(arrayOf("/system/bin/sh", "-c", command), standardShellArguments(command))
        val result = executeStandardShellCommand(command, startProcess = ::start)
        assertTrue(result.stderr, result.success)
        assertTrue(File(directory).isDirectory)
        assertEquals("$directory|", result.stdout)
    }

    @Test fun `large stdout and stderr drain before process exit`() = runBlocking {
        val result = executeStandardShellCommand(
            "i=0; while [ \"\$i\" -lt 5000 ]; do printf 'output-%s\\n' \"\$i\"; printf 'error-%s\\n' \"\$i\" >&2; i=\$((i+1)); done",
            startProcess = ::start,
        )
        assertTrue(result.stderr.take(100), result.success)
        assertEquals(5000, result.stdout.lineSequence().count { it.isNotBlank() })
        assertEquals(5000, result.stderr.lineSequence().count { it.isNotBlank() })
    }

    @Test fun `stdin EOF and nonzero grep-looking commands retain process truth`() = runBlocking {
        val eof = executeStandardShellCommand("cat; printf eof", startProcess = ::start)
        assertEquals("eof", eof.stdout)
        val failed = executeStandardShellCommand("printf grep; exit 1", startProcess = ::start)
        assertFalse(failed.success)
        assertEquals(1, failed.exitCode)
    }

    @Test fun `timeout and cancellation destroy the child and cancellation propagates`() = runBlocking {
        val timedProcess = AtomicReference<Process>()
        val timeout = withTimeout(10_000) {
            executeStandardShellCommand("exec sleep 30", timeoutMs = 100) { start(it).also(timedProcess::set) }
        }
        assertFalse(timeout.success)
        assertFalse(timedProcess.get().isAlive)
        val cancelledProcess = AtomicReference<Process>()
        val task = launch {
            executeStandardShellCommand("exec sleep 30") { start(it).also(cancelledProcess::set) }
            fail("Cancellation must not become a ToolResult")
        }
        withTimeout(10_000) { while (cancelledProcess.get() == null) delay(10) }
        withTimeout(10_000) { task.cancelAndJoin() }
        assertFalse(cancelledProcess.get().isAlive)
    }

    @Test fun `streaming retains every line for a slow consumer after child exit`() = runBlocking {
        val process = StandardShellProcess(start("i=0; while [ \"\$i\" -lt 300 ]; do echo \"\$i\"; i=\$((i+1)); done"))
        try {
            val lines = async { process.stdout.onEach { delay(1) }.toList() }
            val errors = async { process.stderr.toList() }
            assertEquals(0, process.waitFor())
            assertEquals((0 until 300).map(Int::toString), lines.await())
            assertTrue(errors.await().isEmpty())
        } finally {
            process.destroy()
        }
    }

    @Test fun `streaming preserves split UTF8 CRLF blank lines and final partial line`() = runBlocking {
        val stream = object : ByteArrayInputStream("中文\r\n\n第三\r尾行".toByteArray(Charsets.UTF_8)) {
            override fun available() = minOf(3, super.available())
        }
        assertEquals(listOf("中文", "", "第三", "尾行"), shellLines(stream) { false }.toList())
    }

    @Test fun `idle streaming cancellation closes pipe without a blocking read`() = runBlocking {
        val observed = CompletableDeferred<Unit>()
        val closed = AtomicBoolean()
        val stream = object : InputStream() {
            override fun available() = 0
            override fun read(): Int = error("No bytes available; must not block in read")
            override fun close() { closed.set(true) }
        }
        val task = launch {
            shellLines(stream) { observed.complete(Unit); true }.toList()
        }
        withTimeout(10_000) { observed.await(); task.cancelAndJoin() }
        assertTrue(closed.get())
    }

    @Test fun `cancellation racing available or read remains cancellation without fatal exception`() = runBlocking {
        for (failInRead in listOf(false, true)) {
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val fatal = AtomicReference<Throwable>()
            val closed = AtomicBoolean()
            fun failDuringIo(): Int {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                throw IOException("Stream Closed")
            }
            val stream = object : InputStream() {
                override fun available() = if (failInRead) 1 else failDuringIo()
                override fun read() = failDuringIo()
                override fun close() { closed.set(true) }
            }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> fatal.set(e) })
            val task = scope.launch { shellLines(stream) { true }.toList() }
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                task.cancel()
                release.countDown()
                withTimeout(5_000) { task.join() }
                assertNull("Cancelled I/O must not reach the uncaught exception handler", fatal.get())
                assertTrue(closed.get())
            } finally {
                release.countDown()
                scope.cancel()
            }
        }
    }

    @Test fun `active streaming IO failure is not reported as successful EOF`() = runBlocking {
        for (failInRead in listOf(false, true)) {
            val expected = IOException("broken pipe")
            val stream = object : InputStream() {
                override fun available(): Int = if (failInRead) 1 else throw expected
                override fun read(): Int = throw expected
            }
            try {
                shellLines(stream) { false }.toList()
                fail("I/O failure must not become normal completion even after process exit")
            } catch (actual: IOException) {
                assertEquals(expected.message, actual.message)
            }
        }
    }
}
