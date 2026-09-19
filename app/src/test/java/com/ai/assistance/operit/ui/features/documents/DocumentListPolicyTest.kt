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

    @Test fun `source filters are disjoint and compose with query format and favorites`() {
        val all = rows + listOf(RecentDocument("picked.pdf", "content://docs/1", null, 0),
            RecentDocument("remote.pdf", "/same", "sftp:host", 0))
        all.forEach { row -> assertEquals(1, DocumentListSource.entries.count { it != DocumentListSource.ALL && it.matches(row) }) }
        assertEquals(listOf(all[7]), projectDocumentRecords(all, "PICK", false, DocumentListFilter.PDF,
            DocumentListSort.NAME, DocumentListSource.PICKER))
        assertTrue(projectDocumentRecords(all, "", true, DocumentListFilter.ALL,
            DocumentListSort.RECENT, DocumentListSource.LINUX).isEmpty())
    }

    @Test fun `reverse order and visible selection never change underlying records or include hidden identities`() {
        assertEquals(rows.reversed(), projectDocumentRecords(rows, "", false, DocumentListFilter.ALL, DocumentListSort.RECENT, reverse = true))
        val visible = projectDocumentRecords(rows, "", false, DocumentListFilter.ALL, DocumentListSort.NAME, DocumentListSource.LINUX)
        assertEquals(setOf(rows[1].recordKey()), visibleDocumentSelection(rows.map { it.recordKey() }.toSet(), visible))
        assertTrue(visibleDocumentSelection(setOf("removed"), visible).isEmpty())
        val types = projectDocumentRecords(rows, "", false, DocumentListFilter.ALL, DocumentListSort.TYPE)
        assertEquals(listOf("a.docx", "book.epub", "notes.md", "paper.pdf", "slides.pptx", "script.py", "Budget.XLSX"), types.map { it.name })
    }

    @Test fun `file location does not invent a folder for provider uri or drafts`() {
        assertNull(RecentDocument("a.pdf", "content://provider/document/primary:Docs/a.pdf", null, 0).parentLocation())
        assertNull(RecentDocument("draft.txt", "draft:123", null, 0).parentLocation())
        assertEquals("/", rows[0].parentLocation())
        assertEquals("/home/user", RecentDocument("a.txt", "/home/user/a.txt", "linux", 0).parentLocation())
    }
}
