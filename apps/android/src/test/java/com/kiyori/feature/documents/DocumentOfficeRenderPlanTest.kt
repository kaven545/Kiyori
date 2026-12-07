package com.kiyori.feature.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeRenderPlanTest {
    @Test fun `partial detail revision keeps other fallback tiles until corresponding replacements arrive`() {
        val store = DocumentOfficeBitmapStore<String>(100, 100) { it.length }
        val a = DocumentOfficeTileKey(0, 0, 0, 1000)
        val b = DocumentOfficeTileKey(0, 1, 0, 1000)
        store.retain(1, 0)
        store.putDetailTile(a, "old-a")
        store.putDetailTile(b, "old-b")
        store.retain(1, 1)
        store.putDetailTile(b, "new-b")
        assertEquals(setOf("old-a", "new-b"), store.detailSnapshot(0).toSet())
        store.retain(1, 2)
        store.putDetailTile(b, "latest-b")
        assertEquals(setOf("old-a", "latest-b"), store.detailSnapshotAtTileTwips(0, 1000).let { (other, preferred) -> (other + preferred).toSet() })
        store.putDetailTile(a, "new-a")
        assertEquals(setOf("new-a", "latest-b"), store.detailSnapshot(0).toSet())
        store.retain(2, 0)
        assertTrue(store.detailSnapshot().isEmpty())
    }
    @Test fun `partial repeated revisions preserve other pages across size changes`() {
        val store = DocumentOfficeBitmapStore<String>(100, 100) { it.length }
        store.retain(1, 0)
        store.putWholePage(DocumentOfficePageKey(0, 800, 1000), "first")
        store.putWholePage(DocumentOfficePageKey(1, 800, 1000), "second")
        store.retain(1, 1)
        store.putWholePage(DocumentOfficePageKey(1, 1080, 1500), "new-second")
        store.retain(1, 2)
        assertEquals("first", store.bestWholePage(0))
        assertEquals("new-second", store.bestWholePage(1))
        store.retain(1, 1)
        assertEquals(2L, store.renderRevision)
        store.putWholePage(DocumentOfficePageKey(0, 1080, 1500), "new-first")
        assertEquals("new-first", store.bestWholePage(0))
        assertEquals("new-second", store.bestWholePage(1))
    }

    @Test fun `oversized replacement preserves old image and retained revisions stay bounded`() {
        val store = DocumentOfficeBitmapStore<String>(10, 10) { it.length }
        store.retain(1, 0)
        store.putWholePage(DocumentOfficePageKey(0, 10, 10), "12345")
        store.retain(1, 1)
        store.putWholePage(DocumentOfficePageKey(0, 20, 20), "x".repeat(11))
        assertEquals("12345", store.bestWholePage(0))
        for (i in 1..10) {
            store.putWholePage(DocumentOfficePageKey(i, 10, 10), "12345")
            store.retain(1, i + 1L)
        }
        assertNull(store.bestWholePage(0))
        assertEquals("12345", store.bestWholePage(10))
    }

    @Test fun `quantized scale groups nearby pinch values into discrete tiers without blurry undersampling`() {
        val base = 0.09
        val min = base * 0.5
        val max = base * 8.0
        val a = documentOfficeQuantizedScale(base * 1.48, base, min, max)
        val b = documentOfficeQuantizedScale(base * 1.52, base, min, max)
        assertEquals(base * 1.5, a, 1e-9)
        assertEquals(a, b, 1e-9)
        assertEquals(base, documentOfficeQuantizedScale(base * 1.01, base, min, max), 1e-9)
        // 1.30x 不允许被压到 1.25x 欠采样，应向上命中 1.5x 高清档位。
        assertEquals(base * 1.5, documentOfficeQuantizedScale(base * 1.30, base, min, max), 1e-9)
        assertEquals(base * 2.5, documentOfficeQuantizedScale(base * 2.35, base, min, max), 1e-9)
        assertEquals(max, documentOfficeQuantizedScale(base * 9.0, base, min, max), 1e-9)
    }

    @Test fun `whole page width and pre-render budget adapt to RAM without evicting visible pages`() {
        assertEquals(128L * 1024 * 1024, documentOfficeWholePageBudgetBytes(3L * 1024 * 1024 * 1024))
        assertEquals(160L * 1024 * 1024, documentOfficeWholePageBudgetBytes(4L * 1024 * 1024 * 1024))
        assertEquals(208L * 1024 * 1024, documentOfficeWholePageBudgetBytes(6L * 1024 * 1024 * 1024))
        assertEquals(256L * 1024 * 1024, documentOfficeWholePageBudgetBytes(12L * 1024 * 1024 * 1024))

        // 常见 15 页文档在 1080px / 1440px 屏幕上保持满血物理像素清晰度。
        assertEquals(1080, documentOfficeWholePageMaxWidth(1080, 15, 256L * 1024 * 1024))
        assertEquals(1440, documentOfficeWholePageMaxWidth(1440, 15, 256L * 1024 * 1024))
        // 超长文档平滑收敛但不少于 760px，且预热页数上限绝不超过缓存容量。
        val longWidth = documentOfficeWholePageMaxWidth(1440, 120, 192L * 1024 * 1024)
        assertTrue(longWidth in 760..1440)
        val budgetPages = documentOfficePreRenderPageBudget(pageCount = 200, estimatedPageBytes = 4L * 1024 * 1024, budgetBytes = 128L * 1024 * 1024)
        assertTrue(budgetPages in 25..32)
        assertEquals(12, documentOfficePreRenderPageBudget(pageCount = 12, estimatedPageBytes = 4L * 1024 * 1024, budgetBytes = 128L * 1024 * 1024))
    }

    @Test fun `detail snapshots sort coarsest to finest and retain sharper tiles for supersampled zoom-out`() {
        val store = DocumentOfficeBitmapStore<String>(100, 100) { it.length }
        store.retain(1, 0)
        store.putDetailTile(DocumentOfficeTileKey(0, 0, 0, tileTwips = 2000), "coarse")
        store.putDetailTile(DocumentOfficeTileKey(0, 0, 0, tileTwips = 1000), "medium")
        store.putDetailTile(DocumentOfficeTileKey(0, 0, 0, tileTwips = 500), "fine")
        val (fallback, preferred) = store.detailSnapshotAtTileTwips(0, preferredTileTwips = 1000)
        assertEquals(listOf("coarse", "fine"), fallback)
        assertEquals(listOf("medium"), preferred)
        // 缩小时保留所有比整页底图（如 tileTwips=1200）更清晰的缓存瓦片，且按由粗到细排序。
        assertEquals(listOf("medium", "fine"), store.sharperDetailSnapshot(0, maxTileTwips = 1200))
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
