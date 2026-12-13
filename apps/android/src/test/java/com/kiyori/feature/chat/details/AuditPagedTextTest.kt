package com.kiyori.feature.chat.details

import org.junit.Assert.*
import org.junit.Test

class AuditPagedTextTest {
    @Test fun searchReflowsSplitMatchesWithoutLosingSurrogatesOrDuplicatingContent() {
        val term = "核对😀访谈"
        for (start in listOf(AUDIT_TEXT_PAGE_SIZE - term.length, AUDIT_TEXT_PAGE_SIZE - 3,
            AUDIT_TEXT_PAGE_SIZE, 2 * AUDIT_TEXT_PAGE_SIZE - 1)) {
            val text = "甲".repeat(start) + term + "乙".repeat(AUDIT_TEXT_PAGE_SIZE)
            val offset = auditPageOffset(start, term.length)
            val pages = (0..4).map { auditTextPage(text, it, offset) }
            assertTrue(pages[(start + offset) / AUDIT_TEXT_PAGE_SIZE].contains(term))
            assertEquals(text, pages.joinToString(""))
            assertTrue(pages.all { it.length <= AUDIT_TEXT_PAGE_SIZE + 1 })
            assertFalse(pages.any { it.firstOrNull()?.isLowSurrogate() == true || it.lastOrNull()?.isHighSurrogate() == true })
        }
        assertEquals(0, auditPageOffset(1, AUDIT_TEXT_PAGE_SIZE + 1))
        assertEquals(0, auditPageOffset(AUDIT_TEXT_PAGE_SIZE - term.length, term.length))
    }

    @Test fun pagesPreserveTextAndUnicodeAtBoundaries() {
        val text = "x".repeat(AUDIT_TEXT_PAGE_SIZE - 1) + "😀" + "y".repeat(AUDIT_TEXT_PAGE_SIZE) + "尾"
        val pages = (0..2).map { auditTextPage(text, it) }
        assertEquals(text, pages.joinToString(""))
        assertTrue(pages.all { it.length <= AUDIT_TEXT_PAGE_SIZE + 1 })
        assertFalse(pages.any { it.firstOrNull()?.isLowSurrogate() == true || it.lastOrNull()?.isHighSurrogate() == true })
    }
    @Test fun emptyAndExactBoundaryTextRemainReadable() {
        assertEquals("", auditTextPage("", 0))
        val text = "a".repeat(AUDIT_TEXT_PAGE_SIZE)
        assertEquals(text, auditTextPage(text, 0))
        assertEquals("", auditTextPage(text, 1))
    }
}
