package com.kiyori.feature.browser

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test

class BrowserTranslationPopupLayoutTest {
    @Test fun `independent language menus stay above a stationary bar and within the viewport`() {
        val window = IntSize(360, 800)
        val bar = IntSize(336, 56)
        val origin = browserTranslationBarOffset(window, bar, 76, false)
        assertEquals(IntOffset(12, 668), origin)
        val left = browserTranslationMenuOffset(window, IntSize(172, 260), bar, 76, 40, 8)
        val right = browserTranslationMenuOffset(window, IntSize(172, 260), bar, 76, 290, 8)
        assertEquals(0, left.x)
        assertEquals(188, right.x)
        assertEquals(400, left.y)
        assertEquals(origin, browserTranslationBarOffset(window, bar, 76, false))
        assertEquals(IntOffset(312, 676), browserTranslationBarOffset(window, IntSize(48, 48), 76, true))
    }

    @Test fun `keyboard and short viewport keep popups inside available space`() {
        val window = IntSize(320, 260)
        assertEquals(0, browserTranslationMenuOffset(window, IntSize(172, 200), IntSize(296, 56), 180, 30, 8).y)
        assertEquals(0, browserTranslationBarOffset(window, IntSize(336, 56), 280, false).y)
    }
}
