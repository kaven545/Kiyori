package com.kiyori.feature.browser

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test

class BrowserTextSelectionToolbarTest {
    @Test fun `measured menus stay inside narrow short and large font viewports`() {
        for (area in listOf(IntSize(360, 700), IntSize(240, 180), IntSize(160, 80))) {
            for (menu in listOf(IntSize(area.width - 16, 40), IntSize(area.width - 16, 64))) {
                for (anchor in listOf(IntOffset(-10, -100), IntOffset(0, 0), IntOffset(180, 400), IntOffset(1000, 9000))) {
                    val offset = browserTextSelectionToolbarOffset(area, menu, anchor, 8)
                    assertTrue(offset.x >= 0 && offset.y >= 0)
                    assertTrue(offset.x + menu.width <= area.width)
                    assertTrue(offset.y + menu.height <= area.height)
                }
            }
        }
    }
    @Test fun `toolbar sits above selection and uses below space near top`() {
        assertEquals(IntOffset(40, 252), browserTextSelectionToolbarOffset(IntSize(360, 700), IntSize(280, 40), IntOffset(180, 300), 8))
        assertEquals(IntOffset(8, 10), browserTextSelectionToolbarOffset(IntSize(360, 700), IntSize(280, 40), IntOffset(10, 2), 8))
    }
}
