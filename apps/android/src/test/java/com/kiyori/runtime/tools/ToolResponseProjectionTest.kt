package com.kiyori.runtime.tools

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser
import org.junit.Assert.*
import org.junit.Test

class ToolResponseProjectionTest {
    private fun project(text: String, error: String? = null) =
        ToolResponseBudget.bound(ToolResult("probe", error == null, StringResultData(text), error)) { "/output.txt" }

    @Test fun previewIncludesEachAttachmentOnceAndNeverSplitsMarkup() {
        val input = "before<link type=image id=photo/>after" + "x".repeat(236) +
            "<link type=audio id=sound>long caption ending here</link>" + "a".repeat(25000)
        val result = project(input).result.toString()
        assertEquals(listOf("photo", "sound"), MediaLinkParser.extractAttachmentTags(result).map { it.id })
        assertEquals(2, Regex("<link ").findAll(result).count())
        assertTrue(result.contains("before"))
        assertTrue(result.contains("after"))
    }

    @Test fun hugeAttachmentListsFitCombinedBudgetWithExplicitOmissionAndOneSave() {
        val input = (1..1200).joinToString("") { "<link type=image id=img$it/>" }
        var saves = 0
        val error = "bad".repeat(600)
        val original = ToolResult("probe", false, StringResultData(input), error)
        val projected = ToolResponseBudget.bound(original) {
            assertEquals("Error: $error\n\n$input", it)
            saves++
            "/output.txt"
        }
        assertEquals(1, saves)
        val text = projected.result.toString()
        assertTrue(text.length + projected.error.orEmpty().length <= ToolExecutionLimits.MAX_INLINE_TOOL_RESPONSE_CHARS)
        val ids = MediaLinkParser.extractImageLinkIds(text)
        assertTrue(ids.isNotEmpty())
        assertEquals((1..ids.size).map { "img$it" }, ids)
        assertTrue(text.contains("attachments omitted: " + (1200 - ids.size)))
        assertFalse(projected.success)
        assertSame(projected, ToolResponseBudget.bound(projected) { error("already bounded") })
    }

    @Test fun previewAndErrorBoundariesPreserveSupplementaryCharacters() {
        val body = project("x".repeat(279) + "😀" + "a".repeat(26000)).result.toString()
        val error = project("x".repeat(26000), "x".repeat(999) + "😀").error!!
        for (value in listOf(body, error)) assertEquals(value, value.toByteArray().toString(Charsets.UTF_8))
    }

    @Test fun overlongLocationIsReportedAndNeverShownAsABrokenLink() {
        val original = ToolResult("probe", true, StringResultData("x".repeat(24001)))
        val text = ToolResponseBudget.bound(original) { "a".repeat(25000) }.result.toString()
        assertTrue(text.length <= ToolExecutionLimits.MAX_INLINE_TOOL_RESPONSE_CHARS)
        assertFalse(text.contains("]("))
        assertTrue(text.contains("saved"))
    }
}
