package com.kiyori.runtime.browser.browser

import android.graphics.Rect

internal data class BrowserScreenshotTile(
    val x: Int, val y: Int, val scrollX: Int, val scrollY: Int, val source: Rect,
)

/** source 始终为 WebView 内的物理像素。移动的是透明锚点的子视图显示范围，不滚动网页。 */
internal data class BrowserSurfaceTile(val source: Rect, val panX: Int, val panY: Int)

/** PixelCopy 会静默裁边并缩放；先验证几何，避免把缺失区域伪装为正确尺寸。 */
internal object BrowserScreenshotPolicy {
    const val MAX_PIXELS = 16_000_000L
    const val MAX_TILES = 64

    fun checkSize(width: Int, height: Int) {
        require(width > 0 && height > 0 && width.toLong() * height <= MAX_PIXELS) {
            "Screenshot dimensions must be positive and at most 16 million pixels"
        }
    }

    fun viewportCrop(width: Int, height: Int, region: Rect?): Rect {
        val crop = region?.let(::Rect) ?: Rect(0, 0, width, height)
        require(crop.intersect(0, 0, width, height) && !crop.isEmpty) { "Screenshot target has no visible area" }
        checkSize(crop.width(), crop.height())
        return crop
    }

    fun sourceRect(width: Int, height: Int, region: Rect?, locationX: Int, locationY: Int, visible: Rect): Rect {
        val crop = viewportCrop(width, height, region)
        val source = Rect(crop).apply { offset(locationX, locationY) }
        require(visible.contains(source)) {
            "Capture needs ${crop.width()}x${crop.height()} px within a ${width}x$height px WebView. " +
                "Visible window area in WebView pixels: ${Rect(visible).apply { offset(-locationX, -locationY) }}. " +
                "Capture a visible selector or request a smaller CSS viewport."
        }
        return source
    }

    /** 按裁剪目标规划，避免为一个小元素抓取整个视口。末块只复制剩余像素。 */
    fun surfaceTiles(crop: Rect, aperture: Rect?): List<BrowserSurfaceTile> {
        checkSize(crop.width(), crop.height())
        if (aperture == null || aperture.contains(crop)) return listOf(BrowserSurfaceTile(crop, 0, 0))
        return tiles(crop.width(), crop.height(), aperture.width(), aperture.height()).map { tile ->
            val left = crop.left + tile.x
            val top = crop.top + tile.y
            val source = Rect(left, top, left + tile.source.width(), top + tile.source.height())
            // 选择能显示整块且最接近原点的偏移，兼容 RTL 中靠右布局的超宽 WebView。
            BrowserSurfaceTile(
                source,
                0.coerceIn(source.right - aperture.right, source.left - aperture.left),
                0.coerceIn(source.bottom - aperture.bottom, source.top - aperture.top),
            )
        }
    }

    fun planSurfaces(pages: List<BrowserScreenshotTile>, aperture: Rect?): List<List<BrowserSurfaceTile>> {
        var remaining = MAX_TILES
        return pages.map { page ->
            surfaceTiles(page.source, aperture).also {
                remaining -= it.size
                require(remaining >= 0) { "Screenshot exceeds 64 frame copies across page and window tiles" }
            }
        }
    }

    fun tiles(width: Int, height: Int, viewportWidth: Int, viewportHeight: Int): List<BrowserScreenshotTile> {
        checkSize(width, height)
        require(viewportWidth > 0 && viewportHeight > 0) { "Browser viewport is empty" }
        val columns = (width.toLong() + viewportWidth - 1) / viewportWidth
        val rows = (height.toLong() + viewportHeight - 1) / viewportHeight
        require(columns * rows <= MAX_TILES) { "Screenshot exceeds 64 tiles" }
        return buildList {
            for (y in 0 until height step viewportHeight) for (x in 0 until width step viewportWidth) {
                val scrollX = x.coerceAtMost((width - viewportWidth).coerceAtLeast(0))
                val scrollY = y.coerceAtMost((height - viewportHeight).coerceAtLeast(0))
                add(BrowserScreenshotTile(x, y, scrollX, scrollY, Rect(
                    x - scrollX, y - scrollY,
                    x - scrollX + minOf(viewportWidth, width - x),
                    y - scrollY + minOf(viewportHeight, height - y),
                )))
            }
        }
    }
}
