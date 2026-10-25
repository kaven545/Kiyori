package com.kiyori.platform.logging

import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KiyoriLogFileOperationsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `snapshot follows queued writes and remains unchanged by later writes`() = runBlocking {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val source = temporary.newFile("application.log")
            val snapshot = temporary.newFile("snapshot")
            executor.submit { source.appendText("before\n") }
            assertTrue(awaitLogFileOperation(executor) { copyApplicationLogFile(source, snapshot) })
            executor.submit { source.appendText("after\n") }.get()
            assertEquals("before\n", snapshot.readText())
            assertEquals("before\nafter\n", source.readText())
        } finally { executor.shutdownNow() }
    }

    @Test fun `clearing affects only the current regular file and missing file is already clear`() {
        val source = temporary.newFile("application.log").apply { writeText("old") }
        val separate = temporary.newFile("package.log").apply { writeText("keep") }
        clearApplicationLogFile(source)
        clearApplicationLogFile(source)
        assertFalse(source.exists())
        assertEquals("keep", separate.readText())
        val directory = temporary.newFolder("not-a-log")
        assertThrows(IllegalArgumentException::class.java) { clearApplicationLogFile(directory) }
        assertTrue(directory.isDirectory)
    }

    @Test fun `bounded tail drops partial UTF8 lines without changing file`() {
        val file = temporary.newFile("tail.log").apply { writeText("中文中文\nlatest\n", Charsets.UTF_8) }
        assertEquals("latest\n", readApplicationLogTailFile(file, 12))
        assertEquals("latest\n", readApplicationLogTailFile(file, 7))
        assertEquals("中文中文\nlatest\n", readApplicationLogTailFile(file, 100))
        assertEquals("中文中文\nlatest\n", file.readText())
        assertEquals("", readApplicationLogTailFile(File(temporary.root, "missing"), 100))
        assertThrows(IllegalArgumentException::class.java) { readApplicationLogTailFile(file, 0) }
        assertThrows(IllegalArgumentException::class.java) { readApplicationLogTailFile(temporary.root, 100) }
    }

    @Test fun `queue preserves the actual operation failure instead of a future wrapper`() = runBlocking {
        val executor = Executors.newSingleThreadExecutor()
        val failure = IOException("denied")
        try {
            val error = runCatching { awaitLogFileOperation<Unit>(executor) { throw failure } }.exceptionOrNull()
            // 协程栈恢复可能复制IOException，但实际类型、消息和原始原因必须保留。
            assertTrue(error is IOException)
            assertEquals("denied", error?.message)
            assertTrue(generateSequence(error) { it.cause }.any { it === failure })
        } finally { executor.shutdownNow() }
    }

    @Test fun `anima clear preserves unrelated bytes and permits subsequent writes`() {
        val source = temporary.newFile("anima.log")
        val keep = "2026-10-25 20:00:00.000 I/Other: 中文\r\n" + "long".repeat(20_000) + "\npartial"
        val remove = "2026-10-25 20:00:00.001 I/AnimaDiagnostic: {\"event\":\"phase\"}\n" +
            "2026-10-25 20:00:00.002 I/AnimaTiming: " + "x".repeat(100_000) + "\n"
        source.writeText(remove + keep)
        withApplicationLogLock(source) { clearAnimaDiagnosticLogFile(source) }
        assertEquals(keep, source.readText())
        withApplicationLogLock(source) { source.appendText("\n2026-10-25 20:00:00.003 I/AnimaDiagnostic: new") }
        withApplicationLogLock(source) { clearAnimaDiagnosticLogFile(source) }
        assertEquals("$keep\n", source.readText())
        assertTrue(temporary.root.listFiles()!!.none { it.extension == "tmp" })
    }

    @Test fun `concurrent appends and anima clear preserve every unrelated event`() {
        val source = temporary.newFile("shared.log")
        val executor = Executors.newFixedThreadPool(3)
        val start = java.util.concurrent.CountDownLatch(1)
        val normal = (0 until 100).joinToString("") { "2026-10-25 20:00:00.000 I/Other: $it 中文\n" }
        try {
            val writers = listOf(
                executor.submit { start.await(); repeat(100) { index -> withApplicationLogLock(source) {
                    source.appendText("2026-10-25 20:00:00.000 I/Other: $index 中文\n") } } },
                executor.submit { start.await(); repeat(100) { index -> withApplicationLogLock(source) {
                    source.appendText("2026-10-25 20:00:00.000 I/AnimaDiagnostic: $index\n") } } },
                executor.submit { start.await(); repeat(25) { withApplicationLogLock(source) {
                    clearAnimaDiagnosticLogFile(source) } } },
            )
            start.countDown()
            writers.forEach { it.get(10, java.util.concurrent.TimeUnit.SECONDS) }
            withApplicationLogLock(source) { clearAnimaDiagnosticLogFile(source) }
            assertEquals(normal, source.readText())
            assertTrue(temporary.root.listFiles()!!.none { it.extension == "tmp" })
        } finally { executor.shutdownNow() }
    }
}
