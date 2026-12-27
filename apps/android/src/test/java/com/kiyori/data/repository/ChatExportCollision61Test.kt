package com.kiyori.data.repository

import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatExportCollision61Test {
    @get:Rule val folder = TemporaryFolder()

    @Test fun sameSecondWritersKeepTheOldBackupAndOwnDifferentFiles() = runBlocking {
        val stem = "chat_backup_2026-12-26_10-00-00"
        val original = byteArrayOf(0, 1, -1)
        for (extension in listOf("json", "zip", "html", "txt")) {
            val requested = folder.newFile("$stem.$extension").apply { writeBytes(original) }
            // 固定同一个目标并保持第一份文件打开，避免靠调度速度碰撞时间戳。
            val finish = CompletableDeferred<Unit>()
            val first = async(start = CoroutineStart.UNDISPATCHED) {
                writeChatExportFile(requested) { output ->
                    output.write(10)
                    finish.await()
                    output.write(11)
                }
            }
            val second = try {
                writeChatExportFile(requested) { it.write(20) }
            } finally {
                finish.complete(Unit)
            }
            val completed = first.await()
            assertEquals("${stem}_1.$extension", completed.name)
            assertEquals("${stem}_2.$extension", second.name)
            assertArrayEquals(byteArrayOf(10, 11), completed.readBytes())
            assertArrayEquals(byteArrayOf(20), second.readBytes())
            assertArrayEquals(original, requested.readBytes())
        }
    }

    @Test fun sameSizeReplacementAtTheSamePathIsNeitherDeletedNorReportedAsTheExport() = runBlocking {
        val target = File(folder.root, "chat_backup_fixed.txt")
        val previous = folder.newFile("previous.txt").apply { writeText("keep") }
        var replaced = false
        try {
            writeChatExportFile(target, attributes = { file ->
                val key = if (replaced) "replacement" else "initial"
                object : BasicFileAttributes by Files.readAttributes(file.toPath(), BasicFileAttributes::class.java) {
                    override fun fileKey(): Any = key
                }
            }) { output ->
                output.write("mine".toByteArray())
                output.close()
                Files.move(target.toPath(), File(folder.root, "moved.txt").toPath())
                Files.move(previous.toPath(), target.toPath())
                replaced = true
            }
            fail("reported another file as the completed export")
        } catch (expected: IllegalStateException) {
            assertEquals("Chat export target was replaced", expected.message)
        }
        assertEquals("keep", target.readText())
    }

    @Test fun initialNonemptyReplacementIsRejectedBeforeWritingAndRetained() = runBlocking {
        val target = File(folder.root, "replaced.txt")
        var inspected = false
        try {
            writeChatExportFile(target, attributes = { file ->
                if (!inspected) {
                    inspected = true
                    file.writeText("external")
                }
                Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
            }) { fail("writer must not run") }
            fail("reported an unexpected file as an export")
        } catch (expected: IllegalStateException) {
            assertEquals("Chat export target was replaced", expected.message)
        }
        assertEquals("external", target.readText())
    }

    @Test fun noFileKeyAllowsCompletionButCannotAuthorizeDeletingEvenASameSizeReplacement() = runBlocking {
        fun unkeyed(file: File) = object : BasicFileAttributes by
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java) {
            override fun fileKey(): Any? = null
        }
        val completed = writeChatExportFile(File(folder.root, "good.txt"), ::unkeyed) { it.write(10) }
        assertArrayEquals(byteArrayOf(10), completed.readBytes())
        val target = File(folder.root, "cancelled.txt")
        val cancellation = CancellationException("cancelled")
        try {
            writeChatExportFile(target, ::unkeyed) { output ->
                output.write(10)
                output.close()
                Files.move(target.toPath(), File(folder.root, "partial.txt").toPath())
                target.writeBytes(byteArrayOf(11))
                throw cancellation
            }
            fail("cancellation swallowed")
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
            assertTrue(actual.suppressed.any { it.message.orEmpty().contains("incomplete file") })
        }
        assertArrayEquals(byteArrayOf(11), target.readBytes())
    }

    @Test fun failedCleanupInspectionIsAttachedToTheOriginalWriteError() = runBlocking {
        val target = File(folder.root, "unreadable.txt")
        val failure = IOException("write failed")
        val cleanup = IOException("cannot inspect")
        var writing = false
        try {
            writeChatExportFile(target, attributes = { file ->
                if (writing) throw cleanup
                Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
            }) {
                writing = true
                it.write(42)
                throw failure
            }
            fail("write failure swallowed")
        } catch (actual: IOException) {
            assertSame(failure, actual)
            assertSame(cleanup, actual.suppressed.single().cause)
        }
        assertArrayEquals(byteArrayOf(42), target.readBytes())
    }

    @Test fun interruptedWriterNeverDeletesOldOrSuccessfulFilesOrReplaysTheCallback() = runBlocking {
        val requested = folder.newFile("chat_backup_fixed.json").apply { writeText("old") }
        val completed = writeChatExportFile(requested) { it.write(42) }
        val partial = File(folder.root, "chat_backup_fixed_2.json")
        for (failure in listOf(IOException("write"), CancellationException("cancel"), FileAlreadyExistsException("inside"))) {
            var calls = 0
            try {
                writeChatExportFile(requested, attributes = { file ->
                    // 固定此目录内未替换的同一测试件身份，与上面的无键用例相互独立。
                    object : BasicFileAttributes by Files.readAttributes(file.toPath(), BasicFileAttributes::class.java) {
                        override fun fileKey(): Any = "owned"
                    }
                }) {
                    calls++
                    assertEquals(1, calls)
                    it.write(1)
                    assertTrue(partial.isFile)
                    throw failure
                }
                fail("failure swallowed")
            } catch (actual: Exception) {
                assertSame(failure, actual)
            }
            assertEquals(setOf(requested.name, completed.name), folder.root.list()?.toSet())
            assertEquals("old", requested.readText())
            assertArrayEquals(byteArrayOf(42), completed.readBytes())
        }
    }
}
