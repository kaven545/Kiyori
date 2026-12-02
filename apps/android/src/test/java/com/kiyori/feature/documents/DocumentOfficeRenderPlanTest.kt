package com.kiyori.feature.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeRenderPlanTest {
    @Test fun `quantized scale groups nearby pinch values into discrete tiers`() {
        val base = 0.09
        val min = base
        val max = base * 8.0
        val a = documentOfficeQuantizedScale(base * 1.48, base, min, max)
        val b = documentOfficeQuantizedScale(base * 1.52, base, min, max)
        assertEquals(base * 1.5, a, 1e-9)
        assertEquals(a, b, 1e-9)
        assertEquals(base, documentOfficeQuantizedScale(base * 1.01, base, min, max), 1e-9)
        assertEquals(max, documentOfficeQuantizedScale(base * 9.0, base, min, max), 1e-9)
    }

    @Test fun `whole page request preserves aspect ratio and stays inside tile limits`() {
        val a4 = documentOfficeWholePageRequest(1, 2, 0, 284, 284, 11906, 16838, targetPixelWidth = 1080)
        a4.validate()
        assertEquals(1080, a4.pixelWidth)
        assertTrue(a4.pixelHeight in 1525..1530)

        val tall = documentOfficeWholePageRequest(1, 2, 0, 0, 0, 4000, 40000, targetPixelWidth = 1200)
        tall.validate()
        assertTrue(tall.pixelHeight <= DocumentOfficeEngineLimits.maxTileDimension)
        assertTrue(tall.pixelWidth.toLong() * tall.pixelHeight <= DocumentOfficeEngineLimits.maxTilePixels)
    }

    @Test fun `page render order starts at anchor and expands outward across whole document`() {
        assertEquals(listOf(0, 1, 2, 3, 4), documentOfficePageRenderOrder(0, 5))
        assertEquals(listOf(2, 3, 1, 4, 0), documentOfficePageRenderOrder(2, 5))
        assertEquals(listOf(4, 3, 2, 1, 0), documentOfficePageRenderOrder(4, 5))
        assertEquals(3, documentOfficePageRenderOrder(1, 10, maxPages = 3).size)
        assertTrue(documentOfficePageRenderOrder(0, 0).isEmpty())
    }

    @Test fun `overscan requests prioritize visible viewport tiles before deduplicated border ring`() {
        val grid = DocumentOfficeTileGrid(40000, 40000, 768, 0.1)
        val visibleOnly = grid.requests(1, 0, 0, 10000, 10000, 8000, 12000, 48)
        val withOverscan = documentOfficeOverscanRequests(grid, 1, 0, 0, 10000.0, 10000.0, 8000.0, 12000.0, 48, 32)
        assertTrue(withOverscan.size > visibleOnly.size)
        assertEquals(visibleOnly, withOverscan.take(visibleOnly.size))
        assertEquals(withOverscan.size, withOverscan.map { grid.keyOf(0, it) }.toSet().size)
    }

    @Test fun `bitmap store retains fallback across same generation revision change and clears on new generation`() {
        val store = DocumentOfficeBitmapStore<String>(wholePageMaxBytes = 100, detailTileMaxBytes = 100) { it.length }
        store.retain(1, 0)
        val key0 = DocumentOfficePageKey(0, 800, 1000)
        store.putWholePage(key0, "page0-v0")
        assertEquals("page0-v0", store.bestWholePage(0))

        // 同代际修订递增：保留旧底图作为过渡，不白屏
        store.retain(1, 1)
        assertEquals(0, store.wholePageCount)
        assertEquals("page0-v0", store.bestWholePage(0))

        // 新修订写入后自动覆盖过渡图
        store.putWholePage(key0, "page0-v1")
        assertEquals("page0-v1", store.bestWholePage(0))

        // 切换新文档代际：彻底清空过渡图
        store.retain(2, 0)
        assertNull(store.bestWholePage(0))
    }

    @Test fun `presentation layout with slide gap preserves bounds and part lookup`() {
        val layout = DocumentPresentationLayout(16000, 9000, 3, gapTwips = 500)
        assertEquals(9500.0, layout.stride, 0.0)
        assertEquals(28000.0, layout.totalHeight, 0.0)
        assertEquals(0.0, layout.slideTop(0), 0.0)
        assertEquals(9500.0, layout.slideTop(1), 0.0)
        assertEquals(19000.0, layout.slideTop(2), 0.0)
        assertEquals(0, layout.partAt(9499.0))
        assertEquals(1, layout.partAt(9500.0))
        assertEquals(2, layout.partAt(19000.0))
    }

    @Test fun `sheet axis binary search resolves visible column and row indices accurately`() {
        val axis = DocumentSheetAxis(
            listOf(
                DocumentSheetSpan(2, 1000),  // 0, 1, 2 -> offsets 0, 1000, 2000 (end 3000)
                DocumentSheetSpan(4, 0),     // 3, 4 hidden
                DocumentSheetSpan(9, 500),   // 5..9 -> offsets 3000, 3500, 4000, 4500, 5000
            ),
            count = 10,
        )
        assertEquals(0, axis.indexAtOffset(0.0))
        assertEquals(1, axis.indexAtOffset(1500.0))
        assertEquals(2, axis.indexAtOffset(2999.0))
        assertEquals(5, axis.indexAtOffset(3000.0))
        assertEquals(7, axis.indexAtOffset(4200.0))
        assertEquals(9, axis.indexAtOffset(99999.0))
        assertEquals("A", documentColumnLabel(0))
        assertEquals("Z", documentColumnLabel(25))
        assertEquals("AA", documentColumnLabel(26))
    }
}
