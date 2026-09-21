package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeTileGridTest {
    @org.junit.Test fun `resized Calc allowance cannot reuse clipped edge tile with different extent`() {
        val small = DocumentOfficeTileGrid(700, 700, 512, 1.0)
        val large = DocumentOfficeTileGrid(900, 900, 512, 1.0)
        val a = small.requests(1, 1, 0, 520, 520, 100, 100, 1).single()
        val b = large.requests(1, 1, 0, 520, 520, 100, 100, 1).single()
        org.junit.Assert.assertNotEquals(small.keyOf(0, a), large.keyOf(0, b))
    }

    // 12000 x 37000 twips 近似两页 A4 的 Writer 画布；256 像素瓦片按 1 像素/40 twips 显示。
    private fun grid(pixelsPerTwip: Double = 1.0 / 40.0, tilePixels: Int = 256) =
        DocumentOfficeTileGrid(12000, 37000, tilePixels, pixelsPerTwip)

    private fun rejected(block: () -> Unit) {
        try { block(); fail("Expected rejection") } catch (_: IllegalArgumentException) { }
    }

    @Test fun `grid covers the whole canvas and derives tile twips from the zoom`() {
        val grid = grid()
        assertEquals(10240, grid.tileTwips)
        assertEquals(2, grid.columns)
        assertEquals(4, grid.rows)
        // 放大一倍后每块覆盖的 twips 减半，输出像素不变，因此缩放档位彼此独立。
        assertEquals(5120, grid(pixelsPerTwip = 1.0 / 20.0).tileTwips)
    }

    @Test fun `edge tiles are clipped to the canvas instead of painting outside it`() {
        val grid = grid()
        val requests = grid.requests(1, 0, 0, 0, 0, 12000, 37000, maxTiles = 64)
        assertEquals(8, requests.size)
        for (request in requests) {
            request.validate()
            assertTrue(request.leftTwips + request.widthTwips <= grid.documentWidthTwips)
            assertTrue(request.topTwips + request.heightTwips <= grid.documentHeightTwips)
        }
        // 右下角块只剩 1760 x 6280 twips，像素数同比缩小，内容不会被拉伸。
        val corner = requests.single { it.leftTwips == 10240 && it.topTwips == 30720 }
        assertEquals(1760, corner.widthTwips)
        assertEquals(6280, corner.heightTwips)
        assertEquals(44, corner.pixelWidth)
        assertEquals(157, corner.pixelHeight)
    }

    @Test fun `only visible tiles are requested and the budget bounds a long scroll`() {
        val grid = grid()
        val visible = grid.requests(1, 0, 0, 0, 0, 12000, 9000, maxTiles = 64)
        assertEquals(setOf(0), visible.map { it.topTwips / grid.tileTwips }.toSet())
        assertEquals(2, visible.size)
        assertEquals(3, grid.requests(1, 0, 0, 0, 0, 12000, 37000, maxTiles = 3).size)
        // 视口整体落在画布之外时不产生任何请求。
        assertTrue(grid.requests(1, 0, 0, 20000, 40000, 100, 100, maxTiles = 8).isEmpty())
    }

    @Test fun `requests start at the viewport centre so the user sees the watched area first`() {
        val grid = grid()
        val requests = grid.requests(1, 0, 0, 0, 20000, 12000, 10000, maxTiles = 4)
        val first = requests.first()
        assertEquals(2, first.topTwips / grid.tileTwips)
        // 同一视口重复调度必须产生一致顺序，否则队列会来回抖动。
        assertEquals(requests, grid.requests(1, 0, 0, 0, 20000, 12000, 10000, maxTiles = 4))
    }

    @Test fun `invalid canvases zoom tile sizes and viewports are rejected`() {
        rejected { DocumentOfficeTileGrid(0, 100, 256, 1.0) }
        rejected { DocumentOfficeTileGrid(100, 100, 8, 1.0) }
        rejected { DocumentOfficeTileGrid(100, 100, 4096, 1.0) }
        rejected { DocumentOfficeTileGrid(100, 100, 256, 0.0) }
        rejected { DocumentOfficeTileGrid(100, 100, 256, Double.NaN) }
        rejected { grid().requests(1, 0, 0, -1, 0, 100, 100, maxTiles = 8) }
        rejected { grid().requests(1, 0, 0, 0, 0, 0, 100, maxTiles = 8) }
        rejected { grid().requests(1, 0, 0, 0, 0, 100, 100, maxTiles = 0) }
        rejected { grid().requests(1, 0, 0, 0, 0, 100, 100, maxTiles = 257) }
    }

    @Test fun `extreme zoom keeps at least one twip per tile instead of an unbounded grid`() {
        val grid = DocumentOfficeTileGrid(12000, 37000, 256, 4096.0)
        assertEquals(1, grid.tileTwips)
        assertEquals(12000, grid.columns)
        grid.requests(1, 0, 0, 0, 0, 4, 4, maxTiles = 16).forEach { it.validate() }
    }

    @Test(timeout = 3000) fun `huge visible grid allocates only a bounded frontier`() {
        val grid = DocumentOfficeTileGrid(Int.MAX_VALUE, Int.MAX_VALUE, 256, 256.0)
        val requests = grid.requests(1, 0, 0, 0, 0, Int.MAX_VALUE, Int.MAX_VALUE, 256)
        assertEquals(256, requests.size)
        assertEquals(256, requests.map { it.leftTwips to it.topTwips }.toSet().size)
        requests.forEach { it.validate() }
    }

    @Test fun `bounded traversal matches exhaustive distance ordering across viewport edges and ties`() {
        val random = java.util.Random(431)
        repeat(300) {
            val grid = DocumentOfficeTileGrid(1 + random.nextInt(500), 1 + random.nextInt(500), 16, 1.0)
            val left = random.nextInt(600); val top = random.nextInt(600)
            val width = 1 + random.nextInt(600); val height = 1 + random.nextInt(600)
            val budget = 1 + random.nextInt(40)
            val centerX = left + width / 2.0; val centerY = top + height / 2.0
            val expected = (0 until grid.rows).flatMap { row -> (0 until grid.columns).map { col -> row to col } }
                .filter { (row, col) ->
                    col * 16 < left + width && (col + 1) * 16 > left &&
                        row * 16 < top + height && (row + 1) * 16 > top &&
                        left < grid.documentWidthTwips && top < grid.documentHeightTwips
                }.sortedWith(compareBy<Pair<Int, Int>>({ (row, col) ->
                    val dx = col * 16 + 8 - centerX; val dy = row * 16 + 8 - centerY
                    dx * dx + dy * dy
                }, { it.first }, { it.second })).take(budget)
            val actual = grid.requests(1, 0, 0, left, top, width, height, budget)
                .map { it.topTwips / 16 to it.leftTwips / 16 }
            assertEquals("viewport $left,$top,$width,$height", expected, actual)
        }
        val grid = DocumentOfficeTileGrid(64, 64, 16, 1.0)
        assertEquals(listOf(1 to 1, 1 to 2, 2 to 1, 2 to 2),
            grid.requests(1, 0, 0, 0, 0, 64, 64, 4).map { it.topTwips / 16 to it.leftTwips / 16 })
    }

    @Test fun `cache evicts least recently used tiles within its byte budget`() {
        val cache = DocumentOfficeTileCache<String>(maxBytes = 30) { it.length }
        cache.retain(1, 0)
        val a = DocumentOfficeTileKey(0, 0, 0, 10)
        val b = DocumentOfficeTileKey(0, 1, 0, 10)
        val c = DocumentOfficeTileKey(0, 2, 0, 10)
        assertTrue(cache.put(a, "a".repeat(10)).isEmpty())
        assertTrue(cache.put(b, "b".repeat(10)).isEmpty())
        assertNotNull(cache.get(a))
        // a 刚被读取，超预算时应淘汰 b 而不是 a。
        assertEquals(listOf("b".repeat(10)), cache.put(c, "c".repeat(15)))
        assertNull(cache.get(b))
        assertNotNull(cache.get(a))
        assertEquals(25, cache.bytes)
    }

    @Test fun `oversized tiles are handed back instead of emptying the cache`() {
        val cache = DocumentOfficeTileCache<String>(maxBytes = 10) { it.length }
        cache.retain(1, 0)
        cache.put(DocumentOfficeTileKey(0, 0, 0, 10), "keep")
        assertEquals(listOf("far too large"), cache.put(DocumentOfficeTileKey(0, 1, 0, 10), "far too large"))
        assertEquals(1, cache.size)
        assertEquals(4, cache.bytes)
    }

    @Test fun `a new generation or render revision discards every cached tile`() {
        val cache = DocumentOfficeTileCache<String>(maxBytes = 100) { it.length }
        cache.retain(1, 0)
        val key = DocumentOfficeTileKey(0, 0, 0, 10)
        cache.put(key, "page")
        assertTrue(cache.retain(1, 0).isEmpty())
        assertNotNull(cache.get(key))
        // 内容失效后，几何相同的旧瓦片就是陈旧内容，必须整批交回释放。
        assertEquals(listOf("page"), cache.retain(1, 1))
        assertNull(cache.get(key))
        assertEquals(0, cache.bytes)
        cache.put(key, "page")
        assertEquals(listOf("page"), cache.retain(2, 1))
        assertEquals(0, cache.size)
    }
}
