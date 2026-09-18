package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentListPolicyTest {
    private val rows = listOf(
        RecentDocument("Budget.XLSX", "/same", "android", 0, favorite = true),
        RecentDocument("notes.md", "/same", "linux", 0),
        RecentDocument("a.docx", "/word", null, 0),
        RecentDocument("script.py", "/code", null, 0),
        RecentDocument("book.epub", "/book", null, 0),
        RecentDocument("slides.pptx", "/slides", null, 0),
        RecentDocument("paper.pdf", "/pdf", null, 0),
    )

    @Test fun `recent order is preserved and search trims whitespace ignoring case`() {
        assertEquals(rows, projectDocumentRecords(rows, "  ", false, DocumentListFilter.ALL, DocumentListSort.RECENT))
        assertEquals(listOf(rows.first()), projectDocumentRecords(rows, " BUDGET ", true, DocumentListFilter.SHEET, DocumentListSort.RECENT))
        assertTrue(projectDocumentRecords(rows, "notes", true, DocumentListFilter.TEXT, DocumentListSort.RECENT).isEmpty())
    }

    @Test fun `all supported kinds have an explicit filter and unknown is only in all`() {
        DocumentKind.entries.forEach { kind -> assertEquals(1, DocumentListFilter.entries.count { it != DocumentListFilter.ALL && it.matches(kind) }) }
        assertEquals(listOf(DocumentListFilter.ALL), DocumentListFilter.entries.filter { it.matches(null) })
    }

    @Test fun `sorting is a projection and identical paths in different environments stay distinct`() {
        val sorted = projectDocumentRecords(rows, "", false, DocumentListFilter.ALL, DocumentListSort.NAME)
        assertEquals("a.docx", sorted.first().name)
        assertEquals("Budget.XLSX", rows.first().name)
        assertEquals(rows.size, sorted.map { it.recordKey() }.toSet().size)
        assertNotEquals(rows[0].recordKey(), rows[1].recordKey())
        assertEquals("Linux 文件", rows[1].sourceLabel())
    }
}
