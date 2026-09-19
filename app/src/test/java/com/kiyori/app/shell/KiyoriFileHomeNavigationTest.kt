package com.kiyori.app.shell

import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.*
import org.junit.Test

class KiyoriFileHomeNavigationTest {
    @Test fun `home subpages own fullscreen back and process restoration`() {
        listOf("search", "types", "quick", "storage", "files:downloads", "quick-files:app:org.example").forEach { page ->
            val home = KiyoriShellState().selectPrimary(PrimaryDestination.FILE_MANAGEMENT_HOME)
            val state = home.copy(fileHomePage = page)
            assertFalse(state.showsBottomBar)
            assertEquals(if (page.startsWith("quick-files:")) home.copy(fileHomePage = "quick") else home, state.handleBack().state)
            assertEquals(state, restoreKiyoriShellState(state.toKiyoriShellSaveableValues()))
            assertNull(state.selectPrimary(PrimaryDestination.SETTINGS_HOME).fileHomePage)
        }
    }

    @Test fun `file settings and directory children return to the search source`() {
        val search = KiyoriShellState().selectPrimary(PrimaryDestination.FILE_MANAGEMENT_HOME).copy(fileHomePage = "search")
        val settings = search.openSettings(KiyoriSettingsOrigin.FILE_MANAGEMENT_HOME, KiyoriSettingsRoute.FILE_MANAGER)
        assertEquals(search, settings.closeSettingsRoute())
        val directory = search.openFileManager("/storage/emulated/0/Download", null)
        assertEquals("search", directory.closeChild().fileHomePage)
        assertEquals(PrimaryDestination.FILE_MANAGEMENT_HOME, directory.closeChild().primaryDestination)
    }

    @Test fun `old saved shell payload remains readable`() {
        val home = KiyoriShellState()
        assertNull(restoreKiyoriShellState(home.toKiyoriShellSaveableValues().take(22)).fileHomePage)
    }

    @Test fun `search toolbox browser returns to fullscreen search`() {
        val search = KiyoriShellState().selectPrimary(PrimaryDestination.FILE_MANAGEMENT_HOME).copy(fileHomePage = "search")
        val browser = search.openBrowser(returnTarget = KiyoriBrowserReturnTarget.FILE_MANAGEMENT_HOME)
        assertEquals("search", browser.fileHomePage)
        assertEquals(search, browser.exitBrowser())
        assertFalse(browser.exitBrowser().showsBottomBar)
    }
}
