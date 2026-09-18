package com.ai.assistance.operit.services.floating

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FloatingWindowBoundsTest {
    @Test fun compactWindowsHaveAnOrderedRange() {
        assertEquals(160f, FloatingWindowBounds.dimension(300f, 200f, 200f), 0f)
        assertEquals(200f, FloatingWindowBounds.dimension(1f, 400f, 200f), 0f)
        assertEquals(320f, FloatingWindowBounds.dimension(1000f, 400f, 200f), 0f)
    }

    @Test fun nonFiniteStateIsRejectedBeforeLayoutOrPersistence() {
        listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY).forEach { value ->
            assertThrows(IllegalArgumentException::class.java) { FloatingWindowBounds.dimension(value, 400f, 200f) }
            assertThrows(IllegalArgumentException::class.java) { FloatingWindowBounds.scale(value) }
        }
        assertThrows(IllegalArgumentException::class.java) { FloatingWindowBounds.dimension(300f, 0f, 200f) }
        assertThrows(IllegalArgumentException::class.java) { FloatingWindowBounds.dimension(-1f, 400f, 200f) }
    }
}
