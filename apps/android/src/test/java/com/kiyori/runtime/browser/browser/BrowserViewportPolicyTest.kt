package com.kiyori.runtime.browser.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserViewportPolicyTest {
    @Test
    fun fixedCanvasCanExpandInnerWithoutChangingLayout() {
        val requested = BrowserViewportSize(360, 600)
        val actual = BrowserViewportMetrics(390, 650, 360, 600, 390, 650)
        assertTrue(BrowserViewportPolicy.matches(actual, requested))
        assertTrue(actual.describe().contains("360x600 client / 390x650 inner"))
        assertFalse(BrowserViewportPolicy.matches(actual.copy(clientWidth = 390), requested))
        assertFalse(BrowserViewportPolicy.matches(actual.copy(innerHeight = 0), requested))
        assertFalse(BrowserViewportPolicy.matches(actual.copy(innerWidth = 360, clientHeight = 603), requested))
    }

    @Test
    fun visualViewportDimensionsAreRoundedToIntegerCssPixelsByTheSharedOwner() {
        val metrics = BrowserViewportPolicy.viewportMetrics(
            innerWidth = 390,
            innerHeight = 650,
            clientWidth = 360,
            clientHeight = 600,
            visualWidth = 390.6,
            visualHeight = 649.4,
        )
        assertEquals(BrowserViewportMetrics(390, 650, 360, 600, 391, 649), metrics)
        assertEquals("360x600 client / 390x650 inner / 391x649 visual", metrics.describe())
        assertTrue(BrowserViewportPolicy.matches(metrics, BrowserViewportSize(360, 600)))
        assertEquals(391, BrowserViewportPolicy.viewportMetrics(390, 650, 360, 600, 390.5, 650.5).visualWidth)
        // 后台锚点窗口被显示高度裁小时，visualViewport 真实小于布局视口；保留独立取值，不能复制 client/inner。
        val clipped = BrowserViewportPolicy.viewportMetrics(390, 844, 390, 844, 390.1333, 827.7333)
        assertEquals(BrowserViewportMetrics(390, 844, 390, 844, 390, 828), clipped)
        assertEquals("390x844 client / 390x844 inner / 390x828 visual", clipped.describe())
        assertTrue(BrowserViewportPolicy.matches(clipped, BrowserViewportSize(390, 844)))
        for (unavailable in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.0, -1.0, 0.4)) {
            val missing = BrowserViewportPolicy.viewportMetrics(390, 650, 360, 600, unavailable, unavailable)
            assertNull(missing.visualWidth)
            assertNull(missing.visualHeight)
            assertEquals("360x600 client / 390x650 inner", missing.describe())
        }
    }

    @Test
    fun viewportMatchingRetainsClientToleranceBoundaryAndIgnoresInnerVisualDifferences() {
        val requested = BrowserViewportSize(900, 600)
        val boundary = BrowserViewportMetrics(
            innerWidth = 1,
            innerHeight = 9999,
            clientWidth = 902,
            clientHeight = 598,
            visualWidth = 450,
            visualHeight = 300,
        )
        assertTrue(BrowserViewportPolicy.matches(boundary, requested))
        assertTrue(BrowserViewportPolicy.matches(boundary, requested, tolerancePx = 2))
        assertFalse(BrowserViewportPolicy.matches(boundary.copy(clientWidth = 903), requested))
        assertFalse(BrowserViewportPolicy.matches(boundary.copy(clientHeight = 597), requested))
        val exact = boundary.copy(clientWidth = 900, clientHeight = 600)
        assertTrue(BrowserViewportPolicy.matches(exact, requested, tolerancePx = 0))
        assertFalse(BrowserViewportPolicy.matches(exact.copy(clientWidth = 901), requested, tolerancePx = 0))
    }

    @Test
    fun physicalLayoutMustFitAndroidMeasureResultBeforeMutatingTheSession() {
        assertEquals(BrowserViewportSize(1170, 2532), BrowserViewportPolicy.checkedLayout(BrowserViewportSize(390, 844), 3f))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            BrowserViewportPolicy.checkedLayout(BrowserViewportSize(Int.MAX_VALUE, 600), 3f)
        }
    }

    @Test
    fun `requested CSS viewport remains exact without dp minimums`() {
        assertEquals(
            BrowserViewportSize(width = 900, height = 600),
            BrowserViewportPolicy.requestedSize(width = 900, height = 600),
        )
    }

    @Test
    fun `host uses display size only when no explicit viewport exists`() {
        assertEquals(
            BrowserViewportSize(width = 1080, height = 2400),
            BrowserViewportPolicy.hostSize(
                requestedWidth = null,
                requestedHeight = null,
                defaultWidth = 1080,
                defaultHeight = 2400,
            ),
        )
    }

    @Test
    fun `requested CSS viewport converts to physical host pixels by density`() {
        assertEquals(
            BrowserViewportSize(width = 3150, height = 2100),
            BrowserViewportPolicy.hostLayoutSize(
                requested = BrowserViewportSize(width = 900, height = 600),
                density = 3.5f,
            ),
        )
    }

    @Test
    fun `viewport metrics accept only positive dimensions close to the request`() {
        val requested = BrowserViewportSize(width = 900, height = 600)

        assertTrue(
            BrowserViewportPolicy.matches(
                metrics =
                    BrowserViewportMetrics(
                        innerWidth = 900,
                        innerHeight = 600,
                        clientWidth = 899,
                        clientHeight = 601,
                    ),
                requested = requested,
            ),
        )
        assertFalse(
            BrowserViewportPolicy.matches(
                metrics =
                    BrowserViewportMetrics(
                        innerWidth = 1,
                        innerHeight = 1,
                        clientWidth = 0,
                        clientHeight = 0,
                    ),
                requested = requested,
            ),
        )
        assertFalse(
            BrowserViewportPolicy.matches(
                metrics =
                    BrowserViewportMetrics(
                        innerWidth = 900,
                        innerHeight = 1120,
                        clientWidth = 900,
                        clientHeight = 1120,
                    ),
                requested = requested,
            ),
        )
    }

    @Test
    fun `css coordinates map proportionally into the real WebView`() {
        assertEquals(
            450,
            BrowserViewportPolicy.mapCssCoordinate(
                cssCoordinate = 225.0,
                cssExtent = 450.0,
                viewExtent = 900,
            ),
        )
        assertEquals(
            600,
            BrowserViewportPolicy.mapCssCoordinate(
                cssCoordinate = 700.0,
                cssExtent = 600.0,
                viewExtent = 600,
            ),
        )
    }
}
