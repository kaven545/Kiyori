package com.ai.assistance.operit.core.tools.defaultTool.standard

import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalStagedTextWriteTest {
    @get:Rule val directory = TemporaryFolder()

    @Test fun writesUnicodeAcrossEncodingBoundariesAndCanEmptyExistingFile() {
        val file = directory.newFile("existing.txt").apply { writeText("old") }
        val content = "a".repeat(8191) + "🙂中文".repeat(5000)
        writeLocalTextStaged(file, content)
        assertEquals(content, file.readText())
        writeLocalTextStaged(file, "")
        assertEquals(0, file.length())
        assertEquals(listOf("existing.txt"), directory.root.list()!!.toList())
    }

    @Test fun cancellationAndCommitFailureRetainOriginalAndRemoveOnlyStaging() {
        val file = directory.newFile("original.txt").apply { writeText("valuable original") }
        val cancelled = CancellationException("stop")
        assertSame(cancelled, runCatching {
            writeLocalTextStaged(file, "new", checkActive = { throw cancelled })
        }.exceptionOrNull())
        val failure = IOException("commit denied")
        assertSame(failure, runCatching {
            writeLocalTextStaged(file, "new", commit = { _, _ -> throw failure })
        }.exceptionOrNull())
        assertEquals("valuable original", file.readText())
        assertEquals(listOf("original.txt"), directory.root.list()!!.toList())
    }

    @Test fun detectsConcurrentEditBeforeCommit() {
        val file = directory.newFile("original.txt").apply { writeText("old") }
        var modified = false
        assertTrue(runCatching {
            writeLocalTextStaged(file, "replacement", checkActive = {
                if (!modified) { file.writeText("another editor's longer content"); modified = true }
            })
        }.isFailure)
        assertEquals("another editor's longer content", file.readText())
    }

    @Test fun directoryIsRejectedWithoutModification() {
        val folder = directory.newFolder("folder")
        assertTrue(runCatching { writeLocalTextStaged(folder, "new") }.isFailure)
        assertTrue(Files.isDirectory(folder.toPath()))
    }

    @Test fun malformedUnicodeDoesNotReplaceOriginal() {
        val file = directory.newFile("original.txt").apply { writeText("original") }
        assertTrue(runCatching { writeLocalTextStaged(file, "incomplete\uD83D") }.isFailure)
        assertEquals("original", file.readText())
        assertEquals(listOf("original.txt"), directory.root.list()!!.toList())
    }

    @Test fun editDuringDiffIsRejectedByExpectedContent() {
        val file = directory.newFile("original.txt").apply { writeText("other editor") }
        assertTrue(runCatching { writeLocalTextStaged(file, "new", expectedContent = "original") }.isFailure)
        assertEquals("other editor", file.readText())
    }

    @Test fun createNeverReplacesFileThatAppearedAfterExistenceCheck() {
        val file = directory.newFile("created.txt").apply { writeText("other creator") }
        assertTrue(runCatching { writeLocalTextStaged(file, "new", createOnly = true) }.isFailure)
        assertEquals("other creator", file.readText())
    }
}
