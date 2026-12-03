package com.kiyori.feature.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeMobileLayoutTest {
    @Test fun `long flow pages need visible detail at default scale while paged overviews keep their threshold`() {
        val page = documentOfficeWholePageRequest(1, 1, 0, 0, 0, 5400, 1_000_000, 1080)
        assertTrue(page.pixelWidth < 100)
        assertTrue(documentOfficeNeedsDetailTiles(true, .2, .2))
        assertTrue(documentOfficeNeedsDetailTiles(true, .1, .2))
        assertFalse(documentOfficeNeedsDetailTiles(false, .2, .2))
        assertFalse(documentOfficeNeedsDetailTiles(false, .256, .2))
        assertTrue(documentOfficeNeedsDetailTiles(false, .26, .2))
    }

    @Test fun `viewport uses density and accessibility font scale without changing document fonts`() {
        assertEquals(DocumentOfficeMobileViewport(5400, 10800), documentOfficeMobileViewport(1080, 2160, 3f, 1f))
        assertEquals(DocumentOfficeMobileViewport(3600, 7200), documentOfficeMobileViewport(1080, 2160, 3f, 1.5f))
        assertEquals(DocumentOfficeArgument.IntegerNumber(3600), documentOfficeMobileViewport(1080, 2160, 3f, 1.5f)!!.arguments()["WidthTwips"])
    }

    @Test fun `unmeasured small or nonfinite viewports cannot request native layout`() {
        assertNull(documentOfficeMobileViewport(0, 2160, 3f, 1f))
        assertNull(documentOfficeMobileViewport(100, 2160, 3f, 1f))
        assertNull(documentOfficeMobileViewport(1080, 10, 3f, 1f))
        assertNull(documentOfficeMobileViewport(1080, 2160, Float.NaN, 1f))
        assertNull(documentOfficeMobileViewport(1080, 2160, 3f, Float.POSITIVE_INFINITY))
        assertNull(documentOfficeMobileViewport(Int.MAX_VALUE, 2160, 3f, 1f))
        assertNull(documentOfficeMobileViewport(1080, 2160, 0f, 1f))
    }
}
