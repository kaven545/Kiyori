package com.kiyori.feature.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeMobileLayoutTest {
    @Test fun `long flow pages need visible detail at default scale while paged overviews keep their sharp threshold`() {
        val page = documentOfficeWholePageRequest(1, 1, 0, 0, 0, 5400, 1_000_000, 1080)
        assertTrue(page.pixelWidth < 100)
        assertTrue(documentOfficeNeedsDetailTiles(true, .2, .2))
        assertTrue(documentOfficeNeedsDetailTiles(true, .1, .2))
        assertFalse(documentOfficeNeedsDetailTiles(false, .2, .2))
        assertFalse(documentOfficeNeedsDetailTiles(false, .21, .2))
        assertTrue(documentOfficeNeedsDetailTiles(false, .22, .2))
        // 整页底图受预算收敛低于屏幕宽度时，即使 1.0x 也启用高清细节层保证锐利。
        assertTrue(documentOfficeNeedsDetailTiles(false, .2, .2, wholePageWidthPx = 800, contentWidthPx = 1080))
        assertFalse(documentOfficeNeedsDetailTiles(false, .2, .2, wholePageWidthPx = 1080, contentWidthPx = 1080))
    }

    @Test fun `mobile fit scale always adapts to paper width including wide tables without horizontal overflow`() {
        // 标准流式纸宽 5400 twips（1080px / 3.0 density）精确贴合屏宽。
        assertEquals(0.2, documentOfficeMobileFitScale(1080, 5400, 3f, 1f), 1e-9)
        // 含宽表格/宽图时纸宽扩大到 9000 twips，缩放比例自动收敛到 1080 / 9000 = 0.12，绝不横向溢出。
        assertEquals(0.12, documentOfficeMobileFitScale(1080, 9000, 3f, 1f), 1e-9)
        // 略宽于逻辑视口（如加了边框 5880 twips）也严格按纸宽适应屏幕。
        assertEquals(1080.0 / 5880.0, documentOfficeMobileFitScale(1080, 5880, 3f, 1f), 1e-9)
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
