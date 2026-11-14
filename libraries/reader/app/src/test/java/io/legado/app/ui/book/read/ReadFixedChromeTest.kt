package io.legado.app.ui.book.read

import org.junit.Assert.*
import org.junit.Test

class ReadFixedChromeTest {
    @Test fun fixedChromeIsOpaqueAndDoesNotChangeStoredConfigurationOrActions() {
        val original = ReadMenuConfig(readMenuFloatingBottomBar = true, readMenuBlurAlpha = 25,
            readBrightness = 42, readMenuIconItemsPerRow = 6, readMenuTopBarTitleCapsule = true)
        val fixed = original.fixedReaderChrome()
        assertFalse(fixed.readMenuFloatingBottomBar)
        assertEquals(0, fixed.readMenuBottomCornerRadius)
        assertEquals(100, fixed.readMenuBlurAlpha)
        assertFalse(fixed.readMenuTopBarTitleCapsule)
        assertEquals(original.bottomBarButtons, fixed.bottomBarButtons)
        assertEquals(42, fixed.readBrightness)
        assertEquals(6, fixed.readMenuIconItemsPerRow)
        assertTrue(original.readMenuFloatingBottomBar)
        assertEquals(25, original.readMenuBlurAlpha)
    }

    @Test fun closingNestedDrawerReturnsToOneMainBarWithoutDuplicatingIt() {
        val state = ReadBookUiState().withMenuRoute(ReadBookMenuRoute.ReadStyle)
            .withMenuRoute(ReadBookMenuRoute.PaddingConfig)
        assertEquals(ReadBookMenuRoute.ReadStyle, state.withMenuBack().menuState.currentRoute)
        val main = state.withMenuRoute(ReadBookMenuRoute.Main)
        assertEquals(listOf(ReadBookMenuRoute.Main), main.menuState.routeStack)
        assertTrue(main.menuVisible)
        assertFalse(main.menuState.canNavigateBack)
        assertFalse(main.withMenuBack().menuVisible)
    }
}
