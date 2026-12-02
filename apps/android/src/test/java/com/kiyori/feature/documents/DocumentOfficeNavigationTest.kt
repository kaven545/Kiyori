package com.kiyori.feature.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeNavigationTest {
    private val pages = listOf(DocumentOfficePageRectangle(100, 100, 1000, 2000),
        DocumentOfficePageRectangle(100, 2300, 2000, 2000), DocumentOfficePageRectangle(100, 4500, 1000, 2000))

    @Test fun `fit uses paper width not document border and supports mixed pages`() {
        assertEquals(.5, documentOfficeFitScale(500, pages), 0.0)
        assertThrows(IllegalArgumentException::class.java) { documentOfficeFitScale(0, pages) }
        assertThrows(IllegalArgumentException::class.java) { documentOfficeFitScale(500, emptyList()) }
    }

    @Test fun `mixed papers share center line and landscape can pan to either edge`() {
        assertEquals(0.0, documentOfficePageLeft(pages[0], pages), 0.0)
        assertEquals(-500.0, documentOfficePageLeft(pages[1], pages), 0.0)
        val reduced = DocumentOfficeViewport(.25, 9999.0, 100.0).paperBounded(500, 800, 6600, pages)
        assertEquals(-500.0, reduced.left, 0.0)
        assertEquals(.25, reduced.scale, 0.0)
        val wide = DocumentOfficeViewport(.5, -9999.0, 2300.0).paperBounded(500, 800, 6600, pages)
        assertEquals(-500.0, wide.left, 0.0)
        assertEquals(500.0, wide.copy(left = 9999.0).paperBounded(500, 800, 6600, pages).left, 0.0)
    }

    @Test fun `page membership handles before after and inter page gaps`() {
        listOf(-100.0 to 0, 100.0 to 0, 2200.0 to 0, 2300.0 to 1, 4499.0 to 1, 4500.0 to 2, 99999.0 to 2).forEach { (top, page) ->
            assertEquals(page, documentOfficePageAt(top, pages))
        }
    }

    @Test fun `page slider covers endpoints and rounds to page frames`() {
        assertEquals(0, documentOfficePageFromFraction(-1f, 3))
        assertEquals(1, documentOfficePageFromFraction(.5f, 3))
        assertEquals(2, documentOfficePageFromFraction(2f, 3))
        assertEquals(0, documentOfficePageFromFraction(.9f, 1))
    }

    @Test fun `zipper round trips large coordinates and clamps outside track`() {
        val maximum = Int.MAX_VALUE.toDouble() - 800
        for (fraction in listOf(0f, .25f, .5f, 1f))
            assertEquals(fraction, documentOfficeScrollFraction(documentOfficeScrollTop(fraction, maximum), maximum), .000001f)
        assertEquals(0f, documentOfficeScrollFraction(-100.0, maximum), 0f)
        assertEquals(maximum, documentOfficeScrollTop(2f, maximum), 0.0)
        assertEquals(0f, documentOfficeScrollFraction(0.0, 0.0), 0f)
    }

    @Test fun `resistance preserves in bounds values and limits overshoot on both edges`() {
        val inside = DocumentOfficeViewport(1.0, 100.0, 200.0)
        assertEquals(inside, inside.resisted(500, 800, 2000, 3000))
        val outside = DocumentOfficeViewport(1.0, -1000.0, 99999.0).resisted(500, 800, 2000, 3000)
        assertTrue(outside.left < 0 && outside.left > -250)
        assertTrue(outside.top > 2200 && outside.top < 2600)
    }

    @Test fun `rebound reaches exact bound and is monotonic without overshooting`() {
        val from = DocumentOfficeViewport(.5, -400.0, 9000.0)
        val to = from.bounded(500, 800, 2000, 3000)
        assertEquals(from, documentOfficeRebound(from, to, 0f))
        assertEquals(to, documentOfficeRebound(from, to, 1f))
        assertEquals(to, documentOfficeRebound(from, to, 2f))
        val middle = documentOfficeRebound(from, to, .5f)
        assertTrue(middle.left in from.left..to.left)
        assertTrue(middle.top in to.top..from.top)
    }

    @Test fun `invalid floating point input never creates a viewport`() {
        assertThrows(IllegalArgumentException::class.java) { documentOfficePageAt(Double.NaN, pages) }
        assertThrows(IllegalArgumentException::class.java) { documentOfficeScrollTop(Float.NaN, 100.0) }
        assertThrows(IllegalArgumentException::class.java) { documentOfficeScrollFraction(2.0, -1.0) }
        assertThrows(IllegalArgumentException::class.java) { documentOfficeResisted(0.0, 0.0, 0.0) }
    }

    @Test fun `pdf top is based on fitted paper not container edges`() {
        val viewport = DocumentPageViewport(600f, 800f, 600f, 1200f)
        assertTrue(viewport.atTop(DocumentPageTransform()))
        assertFalse(viewport.atTop(DocumentPageTransform(2f, 0f, 0f)))
        assertTrue(viewport.atTop(DocumentPageTransform(2f, 0f, 400f)))
        assertTrue(DocumentPageViewport(600f, 800f, 1200f, 400f).atTop(DocumentPageTransform(2f)))
    }
}
