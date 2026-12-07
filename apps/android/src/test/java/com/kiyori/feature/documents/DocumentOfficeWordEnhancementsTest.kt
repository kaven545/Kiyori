package com.kiyori.feature.documents

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DocumentOfficeWordEnhancementsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `blank docx generator produces valid OOXML package with styles and escaped text`() {
        val blank = File(temp.root, "blank.docx")
        writeBlankDocxPackage(blank)
        validateDocumentOfficePackage(blank, DocumentOfficeFormat.DOCX)
        val blankIndex = DocumentOfficeTextIndexer.build(blank, DocumentKind.DOCX)
        assertEquals(DocumentKind.DOCX, blankIndex.kind)
        assertEquals(0, blankIndex.stats.nonSpaceCharacters)

        val seeded = File(temp.root, "seeded.docx")
        writeBlankDocxPackage(seeded, "第一段 <A & B>\n第二段 \"引号\"")
        validateDocumentOfficePackage(seeded, DocumentOfficeFormat.DOCX)
        val seededIndex = DocumentOfficeTextIndexer.build(seeded, DocumentKind.DOCX)
        val joined = seededIndex.sections.joinToString("\n") { it.text }
        assertTrue(joined.contains("第一段 <A & B>"))
        assertTrue(joined.contains("第二段 \"引号\""))
        assertEquals(2, seededIndex.stats.paragraphs)
    }

    @Test fun `selection handle hit testing picks closest handle within radius and ignores distant taps`() {
        val start = 100f to 200f
        val end = 140f to 200f
        assertEquals(DocumentOfficeSelectionEdge.START, documentOfficeHitSelectionHandle(105f, 205f, start, end, 40f))
        assertEquals(DocumentOfficeSelectionEdge.END, documentOfficeHitSelectionHandle(138f, 202f, start, end, 40f))
        assertEquals(DocumentOfficeSelectionEdge.START, documentOfficeHitSelectionHandle(119f, 200f, start, end, 40f))
        assertNull(documentOfficeHitSelectionHandle(300f, 300f, start, end, 40f))
        assertNull(documentOfficeHitSelectionHandle(Float.NaN, 200f, start, end, 40f))
        assertNull(documentOfficeHitSelectionHandle(100f, 200f, null, null, 40f))
    }

    @Test fun `cursor scroll helper keeps cursor inside visible safe zone without unnecessary movement`() {
        assertNull(documentOfficeCursorScrollTop(currentTop = 1000.0, cursorTop = 2000.0, cursorBottom = 2240.0, viewportHeightTwips = 6000.0, marginTwips = 800.0, maxTop = 20000.0))
        val scrollDown = requireNotNull(
            documentOfficeCursorScrollTop(currentTop = 1000.0, cursorTop = 6500.0, cursorBottom = 6800.0, viewportHeightTwips = 6000.0, marginTwips = 800.0, maxTop = 20000.0),
        )
        assertEquals(1600.0, scrollDown, 0.5)
        val scrollUp = requireNotNull(
            documentOfficeCursorScrollTop(currentTop = 5000.0, cursorTop = 5200.0, cursorBottom = 5400.0, viewportHeightTwips = 6000.0, marginTwips = 800.0, maxTop = 20000.0),
        )
        assertEquals(4400.0, scrollUp, 0.5)
        val clamped = requireNotNull(
            documentOfficeCursorScrollTop(currentTop = 1000.0, cursorTop = 200.0, cursorBottom = 400.0, viewportHeightTwips = 6000.0, marginTwips = 800.0, maxTop = 20000.0),
        )
        assertEquals(0.0, clamped, 0.5)
    }

    @Test fun `canvas tint presets keep transparent original and translucent overlays`() {
        assertEquals(0L, DocumentCanvasTint.NONE.overlayArgb)
        DocumentCanvasTint.entries.filter { it != DocumentCanvasTint.NONE }.forEach { tint ->
            val alpha = (tint.overlayArgb ushr 24) and 0xFF
            assertTrue("${tint.name} should have translucent overlay", alpha in 1..128)
        }
    }
}
