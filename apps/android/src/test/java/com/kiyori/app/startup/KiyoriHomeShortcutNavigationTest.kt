package com.kiyori.app.startup

import com.kiyori.app.shell.*
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.*
import org.junit.Test

class KiyoriHomeShortcutNavigationTest {
    private val dirty = KiyoriShellState(musicVisible = true, fileHomePage = "nested",
        fileManagerCategory = FileManagerCategory.ARCHIVE, fileManagerSessionOpen = true,
        isAiDrawerOpen = true, isHistoryDrawerOpen = true, toolboxSearching = true)
        .openSettings(KiyoriSettingsOrigin.BOTTOM_NAVIGATION, KiyoriSettingsRoute.BROWSER)
    @Test fun `five shortcuts reset child navigation and select each home`() {
        assertEquals(listOf("ai", "browser", "toolbox", "files", "settings"), kiyoriHomeShortcutIds)
        val expected = listOf(PrimaryDestination.SOFTWARE_HOME, PrimaryDestination.BROWSER_HOME,
            PrimaryDestination.MINI_APP_HOME, PrimaryDestination.FILE_MANAGEMENT_HOME, PrimaryDestination.SETTINGS_HOME)
        kiyoriHomeShortcutIds.zip(expected).forEach { (id, primary) ->
            val state = requireNotNull(openKiyoriHomeShortcut(dirty, id))
            assertEquals(primary, state.primaryDestination)
            assertNull(state.child); assertNull(state.fileManagerCategory); assertNull(state.fileHomePage)
            assertFalse(state.musicVisible); assertFalse(state.isAiDrawerOpen); assertFalse(state.toolboxSearching)
            assertTrue(state.fileManagerSessionOpen)
        }
        assertEquals(SoftwareHomePage.AI_HOME, openKiyoriHomeShortcut(dirty, "ai")!!.softwareHomePage)
        assertEquals(KiyoriSettingsRoute.HOME, openKiyoriHomeShortcut(dirty, "settings")!!.settingsNavigation!!.currentRoute)
    }
    @Test fun `browser home has a valid return target and unknown home is rejected`() {
        val browser = requireNotNull(openKiyoriHomeShortcut(dirty, "browser"))
        assertEquals(KiyoriBrowserReturnTarget.SOFTWARE_HOME, browser.browserReturnTarget)
        assertEquals(PrimaryDestination.SOFTWARE_HOME, browser.exitBrowser().primaryDestination)
        assertNull(openKiyoriHomeShortcut(dirty, "unknown"))
    }
}
