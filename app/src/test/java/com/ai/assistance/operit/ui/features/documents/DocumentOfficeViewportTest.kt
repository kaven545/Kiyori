package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeViewportTest {
    @Test fun `zoom keeps document point under gesture focus and pan moves content`() {
        val before = DocumentOfficeViewport(.2, 1200.0, 2300.0)
        val after = before.transform(2.0, 0.0, 0.0, 400.0, 500.0, .01, 3.0)
        assertEquals(before.left + 400 / before.scale, after.left + 400 / after.scale, 0.000001)
        assertEquals(before.top + 500 / before.scale, after.top + 500 / after.scale, 0.000001)
        val panned = before.transform(1.0, 40.0, -20.0, 0.0, 0.0, .01, 3.0)
        assertEquals(1000.0, panned.left, 0.0)
        assertEquals(2400.0, panned.top, 0.0)
    }

    @Test fun `viewport bounds handle small pages and maximum Calc canvas`() {
        assertEquals(DocumentOfficeViewport(.1), DocumentOfficeViewport(.1, -100.0, 3000.0).bounded(1000, 1000, 100, 100))
        val bounded = DocumentOfficeViewport(.5, Int.MAX_VALUE.toDouble(), Int.MAX_VALUE.toDouble())
            .bounded(1000, 2000, Int.MAX_VALUE, Int.MAX_VALUE)
        assertEquals(Int.MAX_VALUE - 2000.0, bounded.left, 0.0)
        assertEquals(Int.MAX_VALUE - 4000.0, bounded.top, 0.0)
    }

    @Test fun `zoom limits are finite and applied before focus conversion`() {
        val zoomed = DocumentOfficeViewport(.5).transform(100.0, 0.0, 0.0, 100.0, 100.0, .1, 2.0)
        assertEquals(2.0, zoomed.scale, 0.0)
        assertEquals(150.0, zoomed.left, 0.0)
        assertThrows(IllegalArgumentException::class.java) { DocumentOfficeViewport(Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { DocumentOfficeViewport(1.0).transform(Double.POSITIVE_INFINITY, 0.0, 0.0, 0.0, 0.0, .1, 2.0) }
    }

    @Test fun `BGRA conversion preserves premultiplied alpha and never mutates native bytes`() {
        val original = byteArrayOf(10, 30, 60, 80, 0, 0, 0, 0)
        val request = DocumentOfficeTileRequest(1, 2, 0, 0, 0, 100, 100, 2, 1)
        val converted = DocumentOfficeTile(request, original, DocumentOfficePixelFormat.BGRA8888).androidRgba()
        assertArrayEquals(byteArrayOf(60, 30, 10, 80, 0, 0, 0, 0), converted)
        assertArrayEquals(byteArrayOf(10, 30, 60, 80, 0, 0, 0, 0), original)
        val rgba = DocumentOfficeTile(request, original, DocumentOfficePixelFormat.RGBA8888).androidRgba()
        assertArrayEquals(original, rgba)
        assertNotSame(original, rgba)
    }
}
