package com.kiyori.app.shell

import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.*
import org.junit.Test

class KiyoriSettingsSearchNavigationTest {
    @Test fun `search detail returns to search before original settings root`() {
        val home = KiyoriShellState().openSettings(KiyoriSettingsOrigin.BOTTOM_NAVIGATION)
        val search = home.openSettingsRoute(KiyoriSettingsRoute.SEARCH)
        val detail = search.openSettingsRoute(KiyoriSettingsRoute.NETWORK_PROXY)
        assertEquals(search, detail.closeSettingsRoute())
        assertEquals(home, search.closeSettingsRoute())
        assertEquals(0f, resolveKiyoriBottomBarAlpha(search, true, 0f))
        assertTrue(shouldPresentKiyoriSettingsOverlay(search))
    }

    @Test fun `scanner hands browser the original settings session without retaining camera page`() {
        val home = KiyoriShellState().openSettings(KiyoriSettingsOrigin.BOTTOM_NAVIGATION)
        val scanner = home.openSettingsRoute(KiyoriSettingsRoute.SCANNER)
        val browser = scanner.closeSettingsRoute().openExternalDestination(KiyoriShellExternalDestination.BROWSER_HOME)
        assertEquals(home.settingsNavigation?.sessionId, browser.settingsNavigation?.sessionId)
        assertEquals(KiyoriSettingsRoute.HOME, browser.settingsNavigation?.currentRoute)
        assertFalse(shouldPresentKiyoriSettingsOverlay(browser))
        assertEquals(home, browser.exitBrowser())
    }

    @Test fun `new settings routes survive shell saved state`() {
        for (route in listOf(KiyoriSettingsRoute.SEARCH, KiyoriSettingsRoute.SCANNER)) {
            val state = KiyoriShellState().openSettings(KiyoriSettingsOrigin.AI_HOST).openSettingsRoute(route)
            assertEquals(state, restoreKiyoriShellState(state.toKiyoriShellSaveableValues()))
        }
    }
}
