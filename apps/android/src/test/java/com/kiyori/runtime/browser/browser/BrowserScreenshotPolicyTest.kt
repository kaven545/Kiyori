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
    @Test fun anchorPanChangesOnlyWindowCoordinatesAndDetachingInvalidatesTheLease() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val anchor = BrowserBackgroundAnchor(app)
        // Robolectric 没有 Chromium 的测量与 setFrame 实现。边界由真实 FrameLayout 指定。
        val view = object : android.webkit.WebView(app) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                setMeasuredDimension(
                    android.view.View.MeasureSpec.getSize(widthMeasureSpec),
                    android.view.View.MeasureSpec.getSize(heightMeasureSpec),
                )
            }
        }
        try {
            anchor.setViewportSize(390, 844)
            assertTrue(anchor.ensureAttached(0, 0))
            anchor.setActiveWebView(view)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val root = view.rootView
            fun exact(size: Int) = android.view.View.MeasureSpec.makeMeasureSpec(size, android.view.View.MeasureSpec.EXACTLY)
            root.measure(exact(300), exact(400))
            root.layout(0, 0, 300, 400)
            // WebView.setFrame 在公开 SDK 中隐藏，按父容器的测量结果布置左上角对齐的子视图。
            view.right = view.measuredWidth
            view.bottom = view.measuredHeight
            assertEquals(390, view.width)
            assertEquals(844, view.height)
            val lease = anchor.beginCapture(view)
            val last = BrowserScreenshotPolicy.surfaceTiles(Rect(0, 0, view.width, view.height), lease.aperture).last()
            lease.position(last)
            lease.validate()
            val location = IntArray(2).also(view::getLocationInWindow)
            val visible = Rect()
            assertTrue(view.getGlobalVisibleRect(visible))
            val source = BrowserScreenshotPolicy.sourceRect(view.width, view.height, last.source, location[0], location[1], visible)
            assertTrue(visible.contains(source))
            assertEquals(0, view.scrollX)
            assertEquals(0, view.scrollY)
            assertTrue(root.scrollY > 0)
            anchor.detachActiveWebView()
            assertEquals(0, root.scrollX)
            assertEquals(0, root.scrollY)
            assertThrows(IllegalStateException::class.java) { lease.position(last) }
            lease.close()
        } finally {
            anchor.destroy()
            view.destroy()
        }
    }

    @Test fun tallCanvasRetainsItsEntireViewportAtPhysicalDensity() {
        val target = Rect(0, 0, 1170, 2532)
        val window = Rect(0, 0, 1170, 1950)
        val tiles = BrowserScreenshotPolicy.surfaceTiles(target, window)
        assertEquals(listOf(
            BrowserSurfaceTile(Rect(0, 0, 1170, 1950), 0, 0),
            BrowserSurfaceTile(Rect(0, 1950, 1170, 2532), 0, 582),
        ), tiles)
        assertEquals(Rect(0, 1368, 1170, 1950),
            BrowserScreenshotPolicy.sourceRect(1170, 2532, tiles.last().source, 0, -582, window))
    }

    @Test fun twoDimensionalHostTilesRespectElementOffsetsAndRtlAndCoverExactlyOnce() {
        val crop = Rect(11, 17, 102, 117)
        for (window in listOf(Rect(0, 0, 31, 23), Rect(79, 0, 110, 23), Rect(0, 0, 110, 150))) {
            val counts = IntArray(crop.width() * crop.height())
            for ((source, panX, panY) in BrowserScreenshotPolicy.surfaceTiles(crop, window)) {
                assertTrue(crop.contains(source))
                assertTrue(window.contains(Rect(source).apply { offset(-panX, -panY) }))
                for (y in source.top until source.bottom) for (x in source.left until source.right) {
                    counts[(y - crop.top) * crop.width() + x - crop.left]++
                }
            }
            assertTrue(counts.all { it == 1 })
        }
    }

    @Test fun offWindowSmallSelectorNeedsOnlyOneCopyWithoutResizing() {
        val selector = Rect(300, 750, 350, 800)
        assertEquals(listOf(BrowserSurfaceTile(selector, 0, 150)),
            BrowserScreenshotPolicy.surfaceTiles(selector, Rect(0, 0, 390, 650)))
        assertEquals(listOf(BrowserSurfaceTile(selector, 0, 0)), BrowserScreenshotPolicy.surfaceTiles(selector, null))
    }

    @Test fun pageAndHostShareOneFrameBudgetBeforeAllocation() {
        val pages = BrowserScreenshotPolicy.tiles(320, 200, 100, 100)
        assertEquals(8, BrowserScreenshotPolicy.planSurfaces(pages, null).size)
        assertEquals(26, BrowserScreenshotPolicy.planSurfaces(pages, Rect(0, 0, 25, 100)).sumOf { it.size })
        assertThrows(IllegalArgumentException::class.java) {
            BrowserScreenshotPolicy.planSurfaces(pages, Rect(0, 0, 25, 25))
        }
    }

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
