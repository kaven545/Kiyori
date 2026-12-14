package com.kiyori.runtime.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AIMessageSummaryReviewTest {
    private val header = "\n\nDialogue review:\n"

    @Test
    fun shortReviewKeepsLegacyFormatExactly() {
        val entries = listOf("user" to "hello", "AI" to "world")
        assertEquals(
            "\n\nDialogue review:\n- user: hello\n- AI: world\n",
            buildSummaryDialogueReview(header, entries),
        )
        assertEquals("", buildSummaryDialogueReview(header, emptyList()))
    }

    @Test
    fun reviewSectionNeverExceedsBudgetAndKeepsNewestEntries() {
        val entries = (1..300).map { index -> "user" to "message-$index:" + "x".repeat(20) }
        val result = buildSummaryDialogueReview(header, entries)

        assertTrue(result.length <= MAX_SUMMARY_DIALOGUE_REVIEW_CHARS)
        assertTrue(result.startsWith(header))
        assertTrue(result.contains("- user: message-300:"))
        assertTrue(result.contains("- user: message-299:"))
        assertFalse(result.contains("- user: message-1:"))
    }

    @Test
    fun oversizedSingleEntryIsTruncatedWithinBudget() {
        val result = buildSummaryDialogueReview(header, listOf("AI" to "y".repeat(10_000)), 120)
        assertTrue(result.length <= 120)
        assertTrue(result.startsWith(header))
        assertTrue(result.contains("- AI: y"))
        assertTrue(result.trimEnd().endsWith("..."))
    }

    @Test
    fun tinyOrMissingBudgetDropsExtraReviewInsteadOfGrowingSummary() {
        val entries = listOf("user" to "hello")
        assertEquals("", buildSummaryDialogueReview(header, entries, header.length))
        assertEquals("", buildSummaryDialogueReview(header, entries, 0))
        val tiny = buildSummaryDialogueReview(header, entries, header.length + 8)
        assertTrue(tiny.length <= header.length + 8)
    }
}
