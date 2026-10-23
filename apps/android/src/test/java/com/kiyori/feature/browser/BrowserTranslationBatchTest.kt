package com.kiyori.feature.browser

import com.kiyori.runtime.browser.browser.BrowserTranslationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BrowserTranslationBatchTest {
    @Test fun `long nodes keep surrogate pairs and only commit complete nodes`() = runBlocking {
        val original = "a".repeat(1199) + "😀" + "b".repeat(1400)
        val nodes = listOf("long" to original) + List(42) { "short-$it" to "Hello $it" }
        val pieces = browserTranslationFragments(nodes)
        assertEquals(original, pieces.filter { it.id == "long" }.joinToString("") { it.text })
        assertTrue(pieces.none { it.text.last().isHighSurrogate() || it.text.first().isLowSurrogate() })
        val applied = mutableListOf<Pair<String, String>>()
        var calls = 0
        runBrowserTranslationBatches(nodes, translate = {
            assertTrue(it.size <= 20 && it.sumOf(String::length) <= 1600)
            calls++; it
        }, apply = { applied += it }, progress = { done, total -> assertTrue(done <= total) })
        assertTrue(calls >= 3)
        assertEquals(nodes.toMap(), applied.toMap())
        assertEquals(nodes.size, applied.size)
    }

    @Test fun `later batch failure preserves committed nodes without retry or partial node commit`() = runBlocking {
        val applied = mutableListOf<Pair<String, String>>()
        var calls = 0
        try {
            runBrowserTranslationBatches(listOf("ready" to "hello", "long" to "a".repeat(2600)), translate = {
                calls++; if (calls == 2) throw BrowserTranslationException("format（RESPONSE_JSON）"); it
            }, apply = { applied += it }, progress = { _, _ -> })
            fail("Must expose failure")
        } catch (failure: BrowserTranslationException) { assertTrue(failure.message!!.contains("第 2 批")) }
        assertEquals(2, calls)
        assertEquals(listOf("ready" to "hello"), applied)
    }

    @Test fun `cancellation never applies cancelled batch or retries`() = runBlocking {
        var applied = false
        try {
            runBrowserTranslationBatches(listOf("a" to "hello"), translate = { throw CancellationException() }, apply = { applied = true }, progress = { _, _ -> })
            fail("Cancellation required")
        } catch (_: CancellationException) { }
        assertFalse(applied)
    }
}
