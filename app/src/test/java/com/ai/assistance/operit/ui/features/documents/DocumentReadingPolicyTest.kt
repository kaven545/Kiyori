package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentReadingPolicyTest {
    @Test fun `chapter fraction stays unknown until the canvas has been measured`() {
        assertNull(documentChapterFraction(0, Int.MAX_VALUE))
        assertEquals(1f, documentChapterFraction(0, 0)!!, 0f)
        assertEquals(.5f, documentChapterFraction(50, 100)!!, 1e-6f)
        assertEquals(1f, documentChapterFraction(500, 100)!!, 0f)
        assertEquals(0f, documentChapterFraction(-20, 100)!!, 0f)
    }

    @Test fun `scroll conversion is the inverse of the fraction and refuses an unmeasured range`() {
        assertEquals(0, documentChapterScroll(0f, 400))
        assertEquals(400, documentChapterScroll(1f, 400))
        assertEquals(100, documentChapterScroll(.25f, 400))
        assertEquals(400, documentChapterScroll(2f, 400))
        assertEquals(0, documentChapterScroll(Float.NaN, 400))
        assertEquals(0, documentChapterScroll(.5f, 0))
        assertThrows(IllegalArgumentException::class.java) { documentChapterScroll(.5f, Int.MAX_VALUE) }
        assertThrows(IllegalArgumentException::class.java) { documentChapterScroll(.5f, -1) }
    }

    /** 全书按字符加权：一章 20 字与一章 2000 字不能给出同样的推进量。 */
    @Test fun `book progress weighs chapters by characters rather than index`() {
        val lengths = listOf(100, 900)
        assertEquals(0, documentReadingProgress(lengths, 0, 0f).bookPercent)
        assertEquals(10, documentReadingProgress(lengths, 1, 0f).bookPercent)
        assertEquals(55, documentReadingProgress(lengths, 1, .5f).bookPercent)
        assertEquals(100, documentReadingProgress(lengths, 1, 1f).bookPercent)
        // 章序号比例在这里会报 50%，与实际读到的字数无关。
        assertNotEquals(50, documentReadingProgress(lengths, 1, 0f).bookPercent)
    }

    @Test fun `book progress never runs backwards across chapters`() {
        val lengths = listOf(400, 50, 3000, 120)
        var previous = -1f
        lengths.indices.forEach { index ->
            listOf(0f, .5f, 1f).forEach { fraction ->
                val value = documentReadingProgress(lengths, index, fraction).book
                assertTrue("$index/$fraction", value >= previous)
                previous = value
            }
        }
        assertEquals(1f, previous, 1e-6f)
    }

    @Test fun `out of range chapters and unusable fractions are coerced instead of throwing`() {
        val lengths = listOf(10, 10)
        assertEquals(100, documentReadingProgress(lengths, 9, 1f).bookPercent)
        assertEquals(0, documentReadingProgress(lengths, -3, 0f).bookPercent)
        assertEquals(0, documentReadingProgress(lengths, 0, Float.NaN).chapterPercent)
        assertEquals(100, documentReadingProgress(lengths, 0, 4f).chapterPercent)
    }

    /** 空文档没有字符可加权；全书退到与本章相同，而不是拿章序号顶替。 */
    @Test fun `a document without characters reports the chapter value for the whole book`() {
        assertEquals(DocumentReadingProgress(.4f, .4f), documentReadingProgress(listOf(0, 0), 1, .4f))
        assertEquals(DocumentReadingProgress(.4f, .4f), documentReadingProgress(emptyList(), 0, .4f))
    }

    @Test fun `negative chapter lengths are a caller defect`() {
        assertThrows(IllegalArgumentException::class.java) { documentReadingProgress(listOf(10, -1), 0, 0f) }
    }

    @Test fun `progress label names both scopes`() {
        assertEquals("本章 25% · 全书 5%", DocumentReadingProgress(.25f, .05f).label)
    }

    @Test fun `system paper follows the host dark mode and explicit paper does not`() {
        assertEquals(DocumentPaperTheme.NIGHT, documentPaperThemeFor(DocumentPaperTheme.SYSTEM, true))
        assertEquals(DocumentPaperTheme.WHITE, documentPaperThemeFor(DocumentPaperTheme.SYSTEM, false))
        listOf(DocumentPaperTheme.WHITE, DocumentPaperTheme.SEPIA, DocumentPaperTheme.GREEN, DocumentPaperTheme.NIGHT)
            .forEach { assertEquals(it, documentPaperThemeFor(it, true)) }
    }

    @Test fun `every resolved paper keeps a readable contrast and refuses the unresolved value`() {
        DocumentPaperTheme.entries.filter { it != DocumentPaperTheme.SYSTEM }.forEach { theme ->
            val colors = documentPaperColors(theme)
            assertTrue(theme.name, colors.background ushr 24 == 0xFFL)
            assertTrue(theme.name, colors.text ushr 24 == 0xFFL)
            assertTrue(theme.name, luminance(colors.background) - luminance(colors.text) > .4f ||
                luminance(colors.text) - luminance(colors.background) > .4f)
        }
        assertThrows(IllegalArgumentException::class.java) { documentPaperColors(DocumentPaperTheme.SYSTEM) }
    }

    @Test fun `stored paper names survive a round trip and unknown names fall back to system`() {
        DocumentPaperTheme.entries.forEach { assertEquals(it, documentPaperThemeOf(it.name)) }
        assertEquals(DocumentPaperTheme.SYSTEM, documentPaperThemeOf(null))
        assertEquals(DocumentPaperTheme.SYSTEM, documentPaperThemeOf(""))
        assertEquals(DocumentPaperTheme.SYSTEM, documentPaperThemeOf("PAGE_TURN"))
    }

    private fun luminance(argb: Long): Float {
        val red = ((argb shr 16) and 0xFF) / 255f
        val green = ((argb shr 8) and 0xFF) / 255f
        val blue = (argb and 0xFF) / 255f
        return .299f * red + .587f * green + .114f * blue
    }
}
