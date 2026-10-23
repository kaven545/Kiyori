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
            runBrowserTranslationBatches(listOf("ready" to "hello", "long" to ("a".repeat(1200) + "b".repeat(1200) + "c".repeat(200))), translate = {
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

    @Test fun `same document cache deduplicates input and resumes without another request`() = runBlocking {
        val cache = BrowserTranslationTextCache()
        val applied = mutableMapOf<String, String>()
        var calls = 0
        val translate: suspend (List<String>) -> List<String> = { texts ->
            calls++; assertEquals(texts.distinct(), texts); texts.map { "translated:$it" }
        }
        runBrowserTranslationBatches(listOf("a" to "hello", "b" to "hello"), translate, { applied.putAll(it) }, { _, _ -> }, cache = cache)
        assertEquals(1, calls)
        runBrowserTranslationBatches(listOf("c" to "hello"), translate, { applied.putAll(it) }, { _, _ -> }, cache = cache)
        assertEquals(1, calls)
        assertEquals("translated:hello", applied["c"])
        runBrowserTranslationBatches(listOf("d" to "new content"), translate, { applied.putAll(it) }, { _, _ -> }, cache = cache)
        assertEquals(2, calls)
        // 新语言/服务使用新文档缓存，不能混用旧译文。
        runBrowserTranslationBatches(listOf("e" to "hello"), translate, {}, { _, _ -> }, cache = BrowserTranslationTextCache())
        assertEquals(3, calls)
    }

    @Test fun `failed response is not cached and cache limit stops instead of evicting success`() = runBlocking {
        val cache = BrowserTranslationTextCache(10)
        cache.put("hi", "你好")
        try { cache.put("another", "更多译文"); fail("Budget must be explicit") }
        catch (_: BrowserTranslationException) { }
        assertEquals("你好", cache["hi"])
        var calls = 0
        repeat(2) {
            try {
                runBrowserTranslationBatches(listOf("a" to "hello"), { calls++; throw BrowserTranslationException("failed") }, {}, { _, _ -> }, cache = cache)
                fail("Must report failure")
            } catch (_: BrowserTranslationException) { }
        }
        assertEquals(2, calls)
        assertNull(cache["hello"])
    }
}
