package com.kiyori.runtime.browser.browser

import android.graphics.Rect
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = android.app.Application::class)
class BrowserScreenshotPolicyTest {
    @Test fun sourceUsesWindowCoordinatesWithoutChangingPixelDimensions() {
        assertEquals(Rect(20, 75, 320, 575), BrowserScreenshotPolicy.sourceRect(300, 500, null, 20, 75, Rect(20, 75, 320, 575)))
    }

    @Test fun partialVisibilityMustNotBeSilentlyScaledToAFullViewport() {
        assertThrows(IllegalArgumentException::class.java) {
            BrowserScreenshotPolicy.sourceRect(300, 500, null, 20, 75, Rect(20, 75, 200, 400))
        }
    }

    @Test fun elementCropIntersectsViewportBeforeCopyingWindowPixels() {
        assertEquals(Rect(10, 45, 110, 85), BrowserScreenshotPolicy.sourceRect(300, 500, Rect(-20, 25, 100, 65), 10, 20, Rect(10, 20, 310, 520)))
        assertThrows(IllegalArgumentException::class.java) {
            BrowserScreenshotPolicy.sourceRect(300, 500, Rect(400, 0, 500, 20), 0, 0, Rect(0, 0, 300, 500))
        }
    }

    @Test fun edgeTilesCoverEveryPixelExactlyOnceWithoutScrollingPastTheDocument() {
        val width = 146
        val height = 163
        val counts = IntArray(width * height)
        val tiles = BrowserScreenshotPolicy.tiles(width, height, 100, 90)
        assertEquals(4, tiles.size)
        for (tile in tiles) {
            assertTrue(tile.scrollX in 0..46 && tile.scrollY in 0..73)
            assertTrue(Rect(0, 0, 100, 90).contains(tile.source))
            assertEquals(tile.x, tile.scrollX + tile.source.left)
            assertEquals(tile.y, tile.scrollY + tile.source.top)
            for (y in tile.y until tile.y + tile.source.height()) for (x in tile.x until tile.x + tile.source.width()) counts[y * width + x]++
        }
        assertTrue(counts.all { it == 1 })
    }

    @Test fun oneViewportDoesNotRequireAnArtificialLayoutOrScroll() {
        assertEquals(listOf(BrowserScreenshotTile(0, 0, 0, 0, Rect(0, 0, 300, 500))), BrowserScreenshotPolicy.tiles(300, 500, 300, 500))
    }

    @Test fun memoryAndTileLimitsFailBeforeBitmapAllocation() {
        assertThrows(IllegalArgumentException::class.java) { BrowserScreenshotPolicy.tiles(4001, 4000, 1000, 1000) }
        assertThrows(IllegalArgumentException::class.java) { BrowserScreenshotPolicy.tiles(1000, 1000, 1, 1) }
        assertThrows(IllegalArgumentException::class.java) { BrowserScreenshotPolicy.checkSize(Int.MAX_VALUE, Int.MAX_VALUE) }
        assertThrows(IllegalArgumentException::class.java) { BrowserScreenshotPolicy.tiles(100, 100, 0, 100) }
    }
}
