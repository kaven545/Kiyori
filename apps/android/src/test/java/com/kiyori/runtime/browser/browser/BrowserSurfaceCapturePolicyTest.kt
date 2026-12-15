package com.kiyori.runtime.browser.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSurfaceCapturePolicyTest {
    @Test
    fun multiFrameBackgroundCaptureNeverReportsUniformBlankWarning() {
        assertNull(backgroundRenderWarning(backgroundAnchor = true, frameCopies = 2, uniformBlankFrame = true))
        assertNull(backgroundRenderWarning(backgroundAnchor = true, frameCopies = 64, uniformBlankFrame = true))
    }

    @Test
    fun singleFrameBackgroundCaptureKeepsUniformBlankWarning() {
        val warning = backgroundRenderWarning(backgroundAnchor = true, frameCopies = 1, uniformBlankFrame = true)
        assertTrue(warning != null && warning.contains("Uniform background frame"))
        assertNull(backgroundRenderWarning(backgroundAnchor = true, frameCopies = 1, uniformBlankFrame = false))
    }

    @Test
    fun foregroundCaptureNeverReportsBackgroundRenderWarning() {
        assertNull(backgroundRenderWarning(backgroundAnchor = false, frameCopies = 1, uniformBlankFrame = true))
        assertNull(backgroundRenderWarning(backgroundAnchor = false, frameCopies = 2, uniformBlankFrame = true))
    }

    @Test
    fun uniformFrameSamplingIsPurePixelLogic() {
        val size = 100
        assertTrue(isLikelyUniformBlankFrame(size, size) { _, _ -> 0xffffffff.toInt() })
        val x = size * 4 / 7
        val y = size * 3 / 7
        assertFalse(isLikelyUniformBlankFrame(size, size) { px, py ->
            if (px == x && py == y) 0xff000000.toInt() else 0xffffffff.toInt()
        })
        assertFalse(isLikelyUniformBlankFrame(size, size) { px, py ->
            if (px == size / 2 && py == size / 2) 0xff000000.toInt() else 0xffffffff.toInt()
        })
        // 未填充像素的退化尺寸沿用“空帧”语义。
        assertTrue(isLikelyUniformBlankFrame(0, 10) { _, _ -> 0 })
        assertTrue(isLikelyUniformBlankFrame(10, -1) { _, _ -> 0 })
    }
}
