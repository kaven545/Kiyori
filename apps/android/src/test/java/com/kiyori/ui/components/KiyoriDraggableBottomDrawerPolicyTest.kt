package com.kiyori.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class KiyoriDraggableBottomDrawerPolicyTest {
    @Test fun `release direction respects a fast reversal and slow drag distance`() {
        assertEquals(1, kiyoriBottomDrawerDragDirection(-100f, 1200f))
        assertEquals(-1, kiyoriBottomDrawerDragDirection(100f, -1200f))
        assertEquals(-1, kiyoriBottomDrawerDragDirection(-100f, 200f))
        assertEquals(1, kiyoriBottomDrawerDragDirection(100f, -200f))
        assertEquals(0, kiyoriBottomDrawerDragDirection(0f, 0f))
    }
    @Test
    fun `content viewport follows the exposed drawer height`() {
        assertEquals(
            972f,
            resolveKiyoriBottomDrawerContentViewportHeight(
                drawerHeightDp = 1000f,
                offsetFraction = 0f,
            ),
            0f,
        )
        assertEquals(
            612f,
            resolveKiyoriBottomDrawerContentViewportHeight(
                drawerHeightDp = 1000f,
                offsetFraction = 0.36f,
            ),
            0.001f,
        )
        assertEquals(
            0f,
            resolveKiyoriBottomDrawerContentViewportHeight(
                drawerHeightDp = 1000f,
                offsetFraction = 1f,
            ),
            0f,
        )
    }

    @Test
    fun `modal drawers share the browser partial-height policy`() {
        assertEquals(0.64f, resolveKiyoriBottomDrawerPartialFraction(390f, 844f), 0f)
        assertEquals(0.72f, resolveKiyoriBottomDrawerPartialFraction(844f, 400f), 0f)
        assertEquals(0.78f, resolveKiyoriBottomDrawerPartialFraction(560f, 420f), 0f)
        assertEquals(0.68f, resolveKiyoriBottomDrawerPartialFraction(700f, 1000f), 0f)
        assertEquals(0.72f, resolveKiyoriBottomDrawerPartialFraction(1000f, 700f), 0f)
    }

    @Test
    fun `short windows and large type leave room for fixed drawer controls`() {
        assertEquals(1f, resolveKiyoriBottomDrawerPartialFraction(844f, 390f), 0f)
        assertEquals(1f, resolveKiyoriBottomDrawerPartialFraction(390f, 619f, fontScale = 1.8f), 0f)
        assertEquals(0.64f, resolveKiyoriBottomDrawerPartialFraction(390f, 620f, fontScale = 1.8f), 0f)
        assertEquals(0.64f, resolveKiyoriBottomDrawerPartialFraction(390f, 619f, fontScale = 1.79f), 0f)
    }
}
