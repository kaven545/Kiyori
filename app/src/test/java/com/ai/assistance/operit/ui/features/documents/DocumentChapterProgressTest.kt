package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DocumentChapterProgressTest {
    @Test fun `multiple chapter anchors in one spine seek within chapter only`() {
        val source = listOf(DocumentSection("spine", "x".repeat(1000)))
        val progress = DocumentChapterProgress(source, listOf(DocumentOutlineEntry("a", 0, 0),
            DocumentOutlineEntry("b", 0, 200), DocumentOutlineEntry("c", 0, 600)))
        assertEquals(.5f, progress.fraction(1, 0, 400), .00001f)
        assertEquals(0 to 400, progress.seek(progress.chapterRange(1), .5f))
        assertEquals(0 to 599, progress.seek(progress.chapterRange(1), 1f))
    }

    @Test fun `empty image fragments and final boundary do not select empty items`() {
        val sections = listOf(DocumentSection("a", "1234"), DocumentSection("image", ""), DocumentSection("b", "5678"))
        val progress = DocumentChapterProgress(sections, listOf(DocumentOutlineEntry("a", 0), DocumentOutlineEntry("b", 2)))
        assertEquals(2 to 0, progress.seek(progress.chapterRange(1), 0f))
        assertEquals(2 to 3, progress.seek(progress.chapterRange(1), 1f))
        assertEquals(0 to 3, progress.seek(progress.chapterRange(0), 1f))
    }

    @Test fun `large total positions use long without reading any source`() {
        val sections = List(4) { DocumentSection("part", "", stored = DocumentStoredText(File("never-open"), 0L, 1_000_000_000)) }
        val progress = DocumentChapterProgress(sections, listOf(DocumentOutlineEntry("a", 0), DocumentOutlineEntry("b", 2)))
        assertEquals(3_000_000_000L, progress.position(3, 0))
        assertEquals(.5f, progress.fraction(1, 3, 0), .00001f)
        assertEquals(3 to 0, progress.seek(progress.chapterRange(1), .5f))
    }

    @Test fun `empty books and invalid fractions have no seek destination`() {
        val empty = DocumentChapterProgress(emptyList(), emptyList())
        assertNull(empty.seek(empty.chapterRange(0), .5f))
        val progress = DocumentChapterProgress(listOf(DocumentSection("a", "abc")), emptyList())
        assertNull(progress.seek(progress.chapterRange(0), Float.NaN))
    }

    @Test fun `novel defaults match reference units without changing general editor preferences`() {
        val general = DocumentEditorPreferences()
        assertEquals(1.65f, general.lineSpacing, .00001f)
        assertTrue(general.justify)
        val novel = general.novel
        assertEquals(24, novel.textSize)
        assertEquals(4, novel.titleSize)
        assertEquals(11, novel.lineSpacing)
        assertEquals(2, novel.paragraphSpacing)
        assertEquals(22, novel.left)
        assertEquals(22, novel.right)
        assertEquals(8, novel.top)
        assertEquals(8, novel.bottom)
        assertEquals(0xFFC0EDC6, novel.colors().background)
        assertEquals(0xFF000000, novel.copy(night = true).colors().background)
    }
}
