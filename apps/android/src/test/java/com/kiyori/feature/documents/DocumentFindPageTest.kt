package com.kiyori.feature.documents

import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class DocumentFindPageTest {
    private val original = WorkspaceDocument(
        "id", "demo.txt", "/demo.txt", null, DocumentKind.TEXT, File("unopened"),
        DocumentContent(listOf(DocumentSection("正文", "cat cat")), "cat cat"),
    )

    @Test fun firstNavigationDoesNotSkipAMatch() {
        assertEquals(-1, nextDocumentMatch(-1, 0, true))
        assertEquals(0, nextDocumentMatch(-1, 3, true))
        assertEquals(2, nextDocumentMatch(-1, 3, false))
        assertEquals(0, nextDocumentMatch(2, 3, true))
        assertEquals(2, nextDocumentMatch(0, 3, false))
        assertEquals(0, nextDocumentMatch(15, 1, false))
    }

    @Test fun matchCountDoesNotClaimAnUnselectedFirstResult() {
        assertEquals("共 200+ 处", documentMatchLabel(-1, 200, true))
        assertEquals("1/3", documentMatchLabel(0, 3, false))
        assertEquals("共 0 处", documentMatchLabel(-1, 0, false))
    }

    @Test fun pageIsBoundToIdentityRevisionAndBuffer() {
        val page = DocumentFindPage.scan(original, original.content.sections, DocumentSearch("cat"))
        assertTrue(page.belongsTo(original.copy(section = 2)))
        assertFalse(page.belongsTo(original.copy(id = "other")))
        assertFalse(page.belongsTo(original.copy(revision = 1)))
        assertFalse(page.belongsTo(original.copy(text = "cat dog")))
        assertThrows(IllegalArgumentException::class.java) { page.plan(original.copy(id = "other"), null, "z") {} }
    }

    @Test fun staleProjectionCannotSupplyAReadingTarget() {
        val page = DocumentFindPage.scan(original, listOf(DocumentSection("上一版", "cat")), DocumentSearch("cat"))
        assertFalse(page.canNavigateReading())
        assertEquals(DocumentMatch(4, 7), page.editorMatch(1))
    }

    @Test fun currentReplacementUsesExactlyTheSelectedOccurrence() {
        val page = DocumentFindPage.scan(original, original.content.sections, DocumentSearch("cat"))
        val batch = page.plan(original, 1, "dog") {}
        assertEquals("cat dog", batch.apply(original.text, false) {})
        assertEquals(DocumentMatch(4, 7), page.editorMatch(1))
        assertThrows(IllegalArgumentException::class.java) { page.plan(original, 2, "invalid") {} }
    }

    @Test fun truncatedPageAllowsIndividualReplacementsOnly() {
        val full = original.copy(text = "a".repeat(5001))
        val page = DocumentFindPage.scan(full, emptyList(), DocumentSearch("a"))
        assertEquals(DOCUMENT_MATCH_LIMIT, page.count)
        assertTrue(page.truncated)
        assertThrows(IllegalArgumentException::class.java) { page.plan(full, null, "b") {} }
        assertEquals(1, page.plan(full, 4999, "b") {}.count())
    }

    @Test fun readOnlySearchIncludesLaterFragmentsAndClipsHighlightAtBothEnds() {
        val parts = listOf(
            DocumentSection("第一章", "abc"), DocumentSection("续", "d", chapterStart = false),
            DocumentSection("续", "efg", chapterStart = false), DocumentSection("第二章", "cdf"),
        )
        val book = original.copy(content = DocumentContent(parts, readOnlyText = true), text = "")
        val page = DocumentFindPage.scan(book, parts, DocumentSearch("cdef"))
        assertEquals(1, page.count)
        assertEquals(0, page.location(0).section)
        assertEquals(2, page.location(0).offset)
        assertEquals(listOf(DocumentMatch(2, 3)), page.highlights.inSection(0))
        assertEquals(listOf(DocumentMatch(0, 1)), page.highlights.inSection(1))
        assertEquals(listOf(DocumentMatch(0, 2)), page.highlights.inSection(2))
        assertTrue(page.highlights.inSection(3).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { page.plan(book, null, "x") {} }
    }

    @Test fun directoryPreviewSpansThreeSlicesAndUsesLocalEndCoordinates() {
        val parts = listOf(
            DocumentSection("章", "甲前"), DocumentSection("续", "中", chapterStart = false),
            DocumentSection("续", "后乙", chapterStart = false),
        )
        val hit = searchDocumentBook(parts, DocumentSearch("前中后")).matches.single()
        assertEquals(0, hit.section)
        assertEquals(1, hit.start)
        assertEquals(2, hit.endSection)
        assertEquals(1, hit.end)
        assertEquals("甲前中后乙", hit.preview)
    }

    @Test fun trueChapterBreakAndImageAreSearchBoundaries() {
        val a = DocumentSection("甲", "a")
        val b = DocumentSection("乙", "b")
        val image = DocumentSection("图", "", image = DocumentNovelImage(File("unopened"), "img", "图"), chapterStart = false)
        assertTrue(searchDocumentBook(listOf(a, b), DocumentSearch("ab")).matches.isEmpty())
        assertTrue(searchDocumentBook(listOf(a, image, b.copy(chapterStart = false)), DocumentSearch("ab")).matches.isEmpty())
    }

    @Test fun wholeWordSearchCannotUseArtificialPhysicalBoundary() {
        val parts = listOf(DocumentSection("章", "cat"), DocumentSection("续", "s cat", chapterStart = false))
        val hit = searchDocumentBook(parts, DocumentSearch("cat", wholeWord = true)).matches.single()
        assertEquals(1, hit.section)
        assertEquals(2, hit.start)
    }

    @Test fun cancellationInterruptsOneLongSection() {
        val text = "x".repeat(500000)
        var checks = 0
        assertThrows(CancellationException::class.java) {
            DocumentFindPage.scan(original.copy(text = text), emptyList(), DocumentSearch("absent")) {
                if (++checks == 5) throw CancellationException()
            }
        }
    }

    @Test fun officeCardLimitAndExtractionTruncationAreIndependent() {
        fun page(count: Int): DocumentFindState {
            val text = "x".repeat(count)
            val index = DocumentOfficeTextIndex(
                DocumentKind.DOCX, listOf(DocumentSection("段", text)), emptyList(),
                listOf(DocumentOfficeSearchEntry(text, "第一段", 0, readingOffset = 0)),
                DocumentOfficeStats(count, count, 1),
            )
            return index.findPage(DocumentSearch("x")) {}
        }
        assertFalse(page(200).officeMore)
        val overflow = page(201)
        assertTrue(overflow.officeMore)
        assertEquals(200, overflow.office.size)
        assertEquals(199, overflow.office.last().readingLocation!!.character)
        assertEquals(200, overflow.highlights!!.inSection(0).size)
    }

    @Test fun officeHighlightsAndSnippetBoundariesPreserveEmoji() {
        val text = "😀" + "a".repeat(19) + "目标" + "b".repeat(35) + "😀"
        val index = DocumentOfficeTextIndex(
            DocumentKind.DOCX, listOf(DocumentSection("段一", text.take(22)), DocumentSection("段二", text.drop(22))),
            emptyList(), listOf(DocumentOfficeSearchEntry(text, "一", 0, readingOffset = 0)),
            DocumentOfficeStats(text.length, text.length, 1),
        )
        val page = index.findPage(DocumentSearch("目标")) {}
        val hit = page.office.single()
        assertEquals(text, hit.snippet)
        assertEquals(21, hit.matchStartInSnippet)
        assertEquals(listOf(DocumentMatch(21, 22)), page.highlights!!.inSection(0))
        assertEquals(listOf(DocumentMatch(0, 1)), page.highlights!!.inSection(1))
    }
}
