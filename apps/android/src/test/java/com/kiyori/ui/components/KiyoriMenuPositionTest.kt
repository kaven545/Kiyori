package com.kiyori.ui.components

import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriMenuPositionTest {
    private val provider = KiyoriMenuPosition(gap = 4, margin = 8)
    private val menu = IntSize(156, 156)
    private val window = IntSize(320, 640)

    @Test fun alignEndAndFlipAboveBottomControls() {
        val origins = mutableListOf<TransformOrigin>()
        val tracked = KiyoriMenuPosition(gap = 4, margin = 8) { origins += it }
        assertEquals(IntOffset(156, 68), tracked.calculatePosition(
            IntRect(264, 16, 312, 64), window, LayoutDirection.Ltr, menu))
        assertEquals(IntOffset(8, 68), tracked.calculatePosition(
            IntRect(8, 16, 56, 64), window, LayoutDirection.Rtl, menu))
        assertEquals(IntOffset(156, 400), tracked.calculatePosition(
            IntRect(264, 560, 312, 608), window, LayoutDirection.Ltr, menu))
        assertEquals(3, origins.size)
        assertTrue(origins[0].pivotFractionX > 0.7f && origins[0].pivotFractionY == 0f)
        assertTrue(origins[1].pivotFractionX < 0.3f && origins[1].pivotFractionY == 0f)
        assertTrue(origins[2].pivotFractionX > 0.7f && origins[2].pivotFractionY == 1f)
    }

    @Test fun clippedAnchorsAndShortWindowsKeepContentReachable() {
        val short = IntSize(240, 162)
        for (x in listOf(-40, 0, 120, 236)) for (y in listOf(-10, 28, 132, 162)) {
            for (direction in LayoutDirection.entries) {
                val origin = provider.calculatePosition(IntRect(x, y, x + 48, y + 48), short, direction, menu)
                assertTrue(origin.x in 8..76)
                assertTrue(origin.y in 0..6)
            }
        }
    }
}
