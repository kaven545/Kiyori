package com.kiyori.app.shell

import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.*
import org.junit.Test

class KiyoriMiniAppSettingsNavigationTest {
    @Test fun `mini app preferences return through app settings to the original home`() {
        val home = KiyoriShellState().selectPrimary(PrimaryDestination.MINI_APP_HOME)
        val settings = home.openSettings(KiyoriSettingsOrigin.MINI_APP_HOME, KiyoriSettingsRoute.MINI_APPS)
        val document = settings.openSettingsRoute(KiyoriSettingsRoute.DOCUMENT_WORKBENCH)
        assertEquals(PrimaryDestination.MINI_APP_HOME, document.primaryDestination)
        assertEquals(KiyoriSettingsPresentation.SOURCE_OVERLAY, document.settingsNavigation?.presentation)
        assertEquals(0f, resolveKiyoriBottomBarAlpha(document, true, 0f))
        assertEquals(settings, document.handleBack().state)
        assertEquals(home, settings.handleBack().state)
        assertEquals(PrimaryDestination.SOFTWARE_HOME, home.handleBack().state.primaryDestination)
    }

    @Test fun `global settings keep their root when leaving document preferences`() {
        val home = KiyoriShellState().selectPrimary(PrimaryDestination.SETTINGS_HOME)
        val settings = home.openSettingsRoute(KiyoriSettingsRoute.MINI_APPS)
        val document = settings.openSettingsRoute(KiyoriSettingsRoute.DOCUMENT_WORKBENCH)
        assertEquals(settings, document.closeSettingsRoute())
        assertEquals(home, settings.closeSettingsRoute())
        assertTrue(isKiyoriBottomNavigationSettingsHome(home))
    }

    @Test fun `AI and browser sources keep their original settings session through mini app preferences`() {
        for (origin in listOf(KiyoriSettingsOrigin.AI_HOST, KiyoriSettingsOrigin.BROWSER_HOME)) {
            val source = if (origin == KiyoriSettingsOrigin.AI_HOST)
                KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.AI_HOME)
            else KiyoriShellState().selectPrimary(PrimaryDestination.BROWSER_HOME)
            val home = source.openSettings(origin)
            val document = home.openSettingsRoute(KiyoriSettingsRoute.MINI_APPS)
                .openSettingsRoute(KiyoriSettingsRoute.DOCUMENT_WORKBENCH)
            assertEquals(home, document.closeSettingsRoute().closeSettingsRoute())
            assertEquals(source, document.closeSettingsRoute().closeSettingsRoute().closeSettingsRoute())
        }
    }

    @Test fun `ad blocker is a settings root child and preserves browser rule subpage returns`() {
        val home = KiyoriShellState().selectPrimary(PrimaryDestination.SETTINGS_HOME)
        val adBlock = home.openSettingsRoute(KiyoriSettingsRoute.AD_BLOCK_OVERVIEW)
        val rules = adBlock.openSettingsRoute(KiyoriSettingsRoute.AD_BLOCK_SUBSCRIPTIONS)
        assertEquals(adBlock, rules.handleBack().state)
        assertEquals(home, adBlock.handleBack().state)
        assertFalse(adBlock.settingsNavigation!!.routes.contains(KiyoriSettingsRoute.BROWSER))
    }

    @Test fun `mini app settings restoration preserves origin and switching destination clears it`() {
        val settings = KiyoriShellState().selectPrimary(PrimaryDestination.MINI_APP_HOME)
            .openSettings(KiyoriSettingsOrigin.MINI_APP_HOME, KiyoriSettingsRoute.MINI_APPS)
            .openSettingsRoute(KiyoriSettingsRoute.DOCUMENT_WORKBENCH)
        assertEquals(settings, settings.showSettingsOperitRoute().restoreSettingsAfterOperitRoute())
        assertEquals(settings, settings.suspendSettingsForBrowserWorkspace().restoreSettingsFromBrowserWorkspace())
        assertNull(settings.selectPrimary(PrimaryDestination.FILE_MANAGEMENT_HOME).settingsNavigation)
    }
}
