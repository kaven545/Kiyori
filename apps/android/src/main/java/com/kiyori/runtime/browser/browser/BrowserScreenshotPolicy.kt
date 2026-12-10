package com.kiyori.runtime.browser.browser

import android.graphics.Rect

internal data class BrowserScreenshotTile(
    val x: Int, val y: Int, val scrollX: Int, val scrollY: Int, val source: Rect,
)

/** PixelCopy 会静默裁边并缩放；先验证几何，避免把缺失区域伪装为正确尺寸。 */
internal object BrowserScreenshotPolicy {
    const val MAX_PIXELS = 16_000_000L
    const val MAX_TILES = 64

    fun checkSize(width: Int, height: Int) {
        require(width > 0 && height > 0 && width.toLong() * height <= MAX_PIXELS) {
            "Screenshot dimensions must be positive and at most 16 million pixels"
        }
    }

    fun sourceRect(width: Int, height: Int, region: Rect?, locationX: Int, locationY: Int, visible: Rect): Rect {
        val crop = region?.let(::Rect) ?: Rect(0, 0, width, height)
        require(crop.intersect(0, 0, width, height) && !crop.isEmpty) { "Screenshot target has no visible area" }
        val source = Rect(crop).apply { offset(locationX, locationY) }
        require(visible.contains(source)) { "Screenshot target is clipped or outside its visible window; resize the browser viewport" }
        checkSize(source.width(), source.height())
        return source
    }

    fun tiles(width: Int, height: Int, viewportWidth: Int, viewportHeight: Int): List<BrowserScreenshotTile> {
        checkSize(width, height)
        require(viewportWidth > 0 && viewportHeight > 0) { "Browser viewport is empty" }
        val columns = (width.toLong() + viewportWidth - 1) / viewportWidth
        val rows = (height.toLong() + viewportHeight - 1) / viewportHeight
        require(columns * rows <= MAX_TILES) { "Full-page screenshot exceeds 64 viewport tiles" }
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
