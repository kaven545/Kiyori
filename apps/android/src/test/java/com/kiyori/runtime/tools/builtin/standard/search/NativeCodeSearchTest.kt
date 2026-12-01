package com.kiyori.runtime.tools.builtin.standard.search

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeCodeSearchTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun nativeBlocksProjectToGuestWithoutCopyingHostPathsIntoResults() = runBlocking {
        val file = temp.newFile("sample [1].kt").apply { writeText("before\nneedle 中\nafter\n") }
        val target = CodeSearchTarget(file.absolutePath, "/root/sample [1].kt")
        val result = NativeCodeSearch.search(target, "needle", "*", false, 1, 10)

        assertEquals(1, result.filesSearched)
        val match = result.matches.single()
        assertEquals(target.displayPath, match.filePath)
        assertEquals(2, match.line.lineNumber)
        assertTrue(match.line.lineContent.contains("needle 中"))
        assertTrue(match.line.matchContext.orEmpty().contains("before"))
    }
}
