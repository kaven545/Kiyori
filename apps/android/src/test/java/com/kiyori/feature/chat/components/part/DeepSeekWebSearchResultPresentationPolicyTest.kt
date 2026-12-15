package com.kiyori.feature.chat.components.part

import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekWebSearchResultPresentationPolicyTest {
    @Test
    fun `initial state shows the first result batch with expanded list and collapsed details`() {
        val state = DeepSeekWebSearchPresentationPolicy.initial(resultCount = 19)

        assertTrue(state.listExpanded)
        assertEquals(DeepSeekWebSearchPresentationPolicy.RESULT_BATCH_SIZE, state.visibleResultCount)
        assertTrue(state.expandedTextIndices.isEmpty())
        assertTrue(state.expandedContentIndices.isEmpty())

        val empty = DeepSeekWebSearchPresentationPolicy.initial(resultCount = 0)
        assertTrue(empty.listExpanded)
        assertEquals(0, empty.visibleResultCount)
    }

    @Test
    fun `results are revealed in deterministic batches without exceeding the result count`() {
        var state = DeepSeekWebSearchPresentationPolicy.initial(resultCount = 19)
        state = DeepSeekWebSearchPresentationPolicy.showMoreResults(state, resultCount = 19)
        assertEquals(16, state.visibleResultCount)

        state = DeepSeekWebSearchPresentationPolicy.showMoreResults(state, resultCount = 19)
        assertEquals(19, state.visibleResultCount)

        state = DeepSeekWebSearchPresentationPolicy.showMoreResults(state, resultCount = 19)
        assertEquals(19, state.visibleResultCount)

        state = DeepSeekWebSearchPresentationPolicy.showMoreResults(state, resultCount = 5)
        assertEquals(5, state.visibleResultCount)
    }

    @Test
    fun `list visibility and per result expansions toggle independently`() {
        var state = DeepSeekWebSearchPresentationPolicy.initial(resultCount = 4)
        state = DeepSeekWebSearchPresentationPolicy.toggleList(state)
        assertFalse(state.listExpanded)
        state = DeepSeekWebSearchPresentationPolicy.toggleList(state)
        assertTrue(state.listExpanded)

        state = DeepSeekWebSearchPresentationPolicy.toggleText(state, index = 1)
        state = DeepSeekWebSearchPresentationPolicy.toggleContent(state, index = 1)
        state = DeepSeekWebSearchPresentationPolicy.toggleText(state, index = 3)

        assertEquals(setOf(1, 3), state.expandedTextIndices)
        assertEquals(setOf(1), state.expandedContentIndices)

        state = DeepSeekWebSearchPresentationPolicy.toggleText(state, index = 1)
        assertEquals(setOf(3), state.expandedTextIndices)
        assertEquals(setOf(1), state.expandedContentIndices)

        state = DeepSeekWebSearchPresentationPolicy.toggleContent(state, index = 1)
        assertTrue(state.expandedContentIndices.isEmpty())
    }

    @Test
    fun `long text detection covers length and explicit line overflow`() {
        assertFalse(DeepSeekWebSearchPresentationPolicy.hasCollapsibleText("short snippet"))
        assertFalse(
            DeepSeekWebSearchPresentationPolicy.hasCollapsibleText(
                "line one\nline two\nline three",
            )
        )
        assertTrue(
            DeepSeekWebSearchPresentationPolicy.hasCollapsibleText(
                "line one\nline two\nline three\nline four",
            )
        )
        assertTrue(
            DeepSeekWebSearchPresentationPolicy.hasCollapsibleText(
                "x".repeat(DeepSeekWebSearchPresentationPolicy.COLLAPSED_TEXT_MAX_UNITS + 1),
            )
        )
        assertTrue(
            DeepSeekWebSearchPresentationPolicy.hasCollapsibleText(
                "short snippet",
                "y".repeat(DeepSeekWebSearchPresentationPolicy.COLLAPSED_TEXT_MAX_UNITS + 1),
            )
        )
        assertTrue(
            "CJK glyphs count as double width",
            DeepSeekWebSearchPresentationPolicy.hasCollapsibleText(
                "搜".repeat(DeepSeekWebSearchPresentationPolicy.COLLAPSED_TEXT_MAX_UNITS / 2 + 1),
            )
        )
    }

    @Test
    fun `only absolute http and https urls are openable`() {
        assertTrue(DeepSeekWebSearchPresentationPolicy.isHttpUrl("https://example.com/path?q=1"))
        assertTrue(DeepSeekWebSearchPresentationPolicy.isHttpUrl("http://example.com:8080/"))
        assertTrue(DeepSeekWebSearchPresentationPolicy.isHttpUrl("HTTPS://Example.com/A"))
        assertTrue(DeepSeekWebSearchPresentationPolicy.isHttpUrl("  https://example.com  "))

        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl(null))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl(""))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl("   "))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl("javascript:alert(1)"))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl("JAVASCRIPT:alert(1)"))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl("file:///etc/passwd"))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl("data:text/html,<b>x</b>"))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl("ftp://example.com/file"))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl("//example.com/path"))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl("https://"))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl("https:example.com"))
        assertFalse(DeepSeekWebSearchPresentationPolicy.isHttpUrl("https://example.com/has space"))
    }

    @Test
    fun `display host prefers the parsed host and keeps malformed urls literal`() {
        assertEquals(
            "www.example.com",
            DeepSeekWebSearchPresentationPolicy.displayHost(
                "https://www.example.com:8443/path?q=1"
            ),
        )
        assertEquals(
            "example.com",
            DeepSeekWebSearchPresentationPolicy.displayHost("https://example.com"),
        )
        assertEquals(
            "not a url",
            DeepSeekWebSearchPresentationPolicy.displayHost("not a url"),
        )
    }

    @Test
    fun `presentation key isolates renderer request and schema identities`() {
        val base =
            DeepSeekWebSearchPresentationKey(
                renderInstanceKey = "message-1",
                requestId = "dss-1",
            )

        assertNotEquals(base, base.copy(renderInstanceKey = "message-2"))
        assertNotEquals(base, base.copy(requestId = "dss-2"))
        assertNotEquals(
            base,
            base.copy(
                schemaRevision =
                    DeepSeekWebSearchContract.RESPONSE_SCHEMA_REVISION + 1
            ),
        )
    }
}
