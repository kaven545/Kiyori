package com.kiyori.platform.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KiyoriNativeSearchTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun productionEntryPreservesResultsAndFailuresAcrossRealJni() = runBlocking {
        val path = temp.newFile("sample.txt").apply { writeText("before\n中😀needle\nafter\n") }.absolutePath
        withContext(Dispatchers.IO) {
            val expected = KiyoriNativeSearch.searchJson(path, arrayOf("needle"), "*", false, true, 1, 10)
            assertTrue(expected.contains("\"firstMatchLine\":2"))
            assertEquals(expected, KiyoriNativeSearch.search(path, arrayOf("needle"), "*", false, true, 1, 10))
            val badPattern = KiyoriNativeSearch.search(path, arrayOf("["), "*", false, false, 1, 10)
            assertTrue(badPattern.contains("\"success\":false"))
            assertTrue(badPattern.contains("invalid regex"))
        }
    }

    @Test
    fun cancelledCallerPublishesNoResultAndLeavesLaterSearchUsable() = runBlocking {
        val path = temp.newFile("sample.txt").apply { writeText("needle\n") }.absolutePath
        val cancelled = async(Dispatchers.IO, start = CoroutineStart.LAZY) {
            KiyoriNativeSearch.search(path, arrayOf("needle"), "*", false, true, 0, 10)
        }
        cancelled.cancel()
        assertTrue(runCatching { cancelled.await() }.exceptionOrNull() is CancellationException)
        val result = withContext(Dispatchers.IO) {
            KiyoriNativeSearch.search(path, arrayOf("needle"), "*", false, true, 0, 10)
        }
        assertTrue(result.contains("\"matchCount\":1"))
    }
}
