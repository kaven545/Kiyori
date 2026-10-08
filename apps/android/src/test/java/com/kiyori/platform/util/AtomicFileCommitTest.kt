package com.kiyori.platform.util

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AtomicFileCommitTest {
    // 仅用于主机端验证委托、冲突和保留语义；生产绑定 JNI 原子 rename，不采用此两步夹具。
    private fun hostCommitWithoutReplacement(source: Path, target: Path) {
        Files.createLink(target, source)
        Files.delete(source)
    }

    @Test
    fun sameDirectoryCommitMovesOneCompleteFileWithoutReplacement() {
        val root = Files.createTempDirectory("atomic-file-commit").toFile()
        try {
            val staged = root.resolve(".output.partial.mp4").apply { writeText("complete") }
            val target = root.resolve("output.mp4")

            commitFileAtomicallyWithoutReplacement(staged, target, ::hostCommitWithoutReplacement)

            assertFalse(staged.exists())
            assertTrue(target.isFile)
            assertEquals("complete", target.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun existingTargetIsNeverReplaced() {
        val root = Files.createTempDirectory("atomic-file-no-replace").toFile()
        try {
            val staged = root.resolve(".output.partial.mp4").apply { writeText("new") }
            val target = root.resolve("output.mp4").apply { writeText("existing") }

            assertThrows(IllegalArgumentException::class.java) {
                commitFileAtomicallyWithoutReplacement(staged, target, ::hostCommitWithoutReplacement)
            }

            assertTrue(staged.isFile)
            assertEquals("existing", target.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun concurrentSameProcessCommitsProduceExactlyOneTarget() {
        val root = Files.createTempDirectory("atomic-file-concurrent").toFile()
        val executor = Executors.newFixedThreadPool(2)
        try {
            val stagedFiles =
                listOf(
                    root.resolve(".first.partial.mp4").apply { writeText("first") },
                    root.resolve(".second.partial.mp4").apply { writeText("second") },
                )
            val target = root.resolve("output.mp4")
            val ready = CountDownLatch(stagedFiles.size)
            val start = CountDownLatch(1)
            val successes = AtomicInteger(0)
            val failures = AtomicInteger(0)

            stagedFiles.forEach { staged ->
                executor.execute {
                    ready.countDown()
                    start.await()
                    runCatching {
                        commitFileAtomicallyWithoutReplacement(staged, target, ::hostCommitWithoutReplacement)
                    }.onSuccess {
                        successes.incrementAndGet()
                    }.onFailure {
                        failures.incrementAndGet()
                    }
                }
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            executor.shutdown()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
            assertEquals(1, successes.get())
            assertEquals(1, failures.get())
            assertTrue(target.isFile)
            assertTrue(target.readText() in setOf("first", "second"))
            assertEquals(1, stagedFiles.count(File::isFile))
        } finally {
            executor.shutdownNow()
            root.deleteRecursively()
        }
    }

    @Test
    fun targetCreatedAfterPrecheckIsPreservedWithStagedSource() {
        val root = Files.createTempDirectory("atomic-file-external-race").toFile()
        try {
            val staged = root.resolve(".output.partial.mp4").apply { writeText("complete") }
            val target = root.resolve("output.mp4")

            assertThrows(FileAlreadyExistsException::class.java) {
                commitFileAtomicallyWithoutReplacement(staged, target) { source, destination ->
                    Files.writeString(destination, "external winner")
                    hostCommitWithoutReplacement(source, destination)
                }
            }

            assertEquals("external winner", target.readText())
            assertEquals("complete", staged.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun danglingTargetLinkIsRejectedBeforeCallingCommit() {
        val root = Files.createTempDirectory("atomic-file-dangling-link").toFile()
        val target = root.resolve("output.mp4")
        try {
            val staged = root.resolve(".output.partial.mp4").apply { writeText("complete") }
            Files.createSymbolicLink(target.toPath(), root.resolve("missing.mp4").toPath())

            assertThrows(IllegalArgumentException::class.java) {
                commitFileAtomicallyWithoutReplacement(staged, target) { _, _ ->
                    error("An occupied target must not reach the commit primitive")
                }
            }

            assertTrue(Files.isSymbolicLink(target.toPath()))
            assertEquals("complete", staged.readText())
            assertFalse(root.resolve("missing.mp4").exists())
        } finally {
            Files.deleteIfExists(target.toPath())
            root.deleteRecursively()
        }
    }

    @Test
    fun unsupportedAtomicCommitFailsWithoutPublishingOrRemovingSource() {
        val root = Files.createTempDirectory("atomic-file-unsupported").toFile()
        try {
            val staged = root.resolve(".output.partial.mp4").apply { writeText("complete") }
            val target = root.resolve("output.mp4")
            val unsupported = AtomicMoveNotSupportedException(staged.path, target.path, "unsupported")

            val failure = assertThrows(AtomicMoveNotSupportedException::class.java) {
                commitFileAtomicallyWithoutReplacement(staged, target) { _, _ -> throw unsupported }
            }

            assertSame(unsupported, failure)
            assertEquals("complete", staged.readText())
            assertFalse(target.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun missingEmptyAndDifferentDirectorySourcesNeverReachCommit() {
        val root = Files.createTempDirectory("atomic-file-invalid").toFile()
        try {
            val target = root.resolve("output.mp4")
            val empty = root.resolve("empty.mp4").apply { createNewFile() }
            val other = root.resolve("other").apply { mkdir() }
                .resolve("complete.mp4").apply { writeText("complete") }
            for (staged in listOf(root.resolve("missing.mp4"), empty, other)) {
                assertThrows(IllegalArgumentException::class.java) {
                    commitFileAtomicallyWithoutReplacement(staged, target) { _, _ ->
                        error("Invalid input must not reach the commit primitive")
                    }
                }
            }

            assertTrue(empty.isFile)
            assertEquals("complete", other.readText())
            assertFalse(target.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun stagedLinkIsRejectedWithoutMovingItsExternalContent() {
        val root = Files.createTempDirectory("atomic-file-staged-link").toFile()
        val staged = root.resolve(".output.partial.mp4")
        try {
            val source = root.resolve("source.mp4").apply { writeText("complete") }
            Files.createSymbolicLink(staged.toPath(), source.toPath())

            assertThrows(IllegalArgumentException::class.java) {
                commitFileAtomicallyWithoutReplacement(staged, root.resolve("output.mp4")) { _, _ ->
                    error("A staged symbolic link must not reach the commit primitive")
                }
            }

            assertEquals("complete", source.readText())
            assertTrue(Files.isSymbolicLink(staged.toPath()))
        } finally {
            Files.deleteIfExists(staged.toPath())
            root.deleteRecursively()
        }
    }
}
