package com.kiyori.app.shell

import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.*
import org.junit.Test

class KiyoriMiniAppSettingsNavigationTest {
    @Test fun `organizers restore search or toolbox exactly once`() {
        val source = KiyoriShellState().openSettings(KiyoriSettingsOrigin.AI_HOST)
        for (parent in listOf(KiyoriSettingsRoute.SEARCH, KiyoriSettingsRoute.MINI_APPS)) {
            val start = source.openSettingsRoute(parent)
            for (route in listOf(KiyoriSettingsRoute.TOOLBOX_LIBRARY, KiyoriSettingsRoute.TOOLBOX_LAYOUT,
                KiyoriSettingsRoute.TOOLBOX_GROUPS, KiyoriSettingsRoute.TOOLBOX_SHORTCUTS,
                KiyoriSettingsRoute.TOOLBOX_FAVORITES)) {
                val child = start.openSettingsRoute(route)
                val restored = restoreKiyoriShellState(child.toKiyoriShellSaveableValues())
                assertEquals(start, restored.handleBack().state)
                assertEquals(source, restored.handleBack().state.handleBack().state)
            }
        }
    }

    @Test fun `anima model settings restore and return through toolbox to original settings origin`() {
        val source = KiyoriShellState().selectPrimary(PrimaryDestination.MINI_APP_HOME)
        val toolbox = source.openSettings(KiyoriSettingsOrigin.MINI_APP_HOME, KiyoriSettingsRoute.MINI_APPS)
        val models = toolbox.openSettingsRoute(KiyoriSettingsRoute.ANIMA_MODELS)
        val restored = restoreKiyoriShellState(models.toKiyoriShellSaveableValues())
        assertEquals(models, restored)
        assertEquals(toolbox, restored.handleBack().state)
        assertEquals(source, restored.handleBack().state.handleBack().state)
    }
    @Test fun `toolbox speech details restore original session before returning to their source`() {
        for (origin in listOf(KiyoriSettingsOrigin.BOTTOM_NAVIGATION, KiyoriSettingsOrigin.MINI_APP_HOME,
            KiyoriSettingsOrigin.AI_HOST, KiyoriSettingsOrigin.BROWSER_HOME)) {
            val settings = KiyoriShellState().openSettings(origin, KiyoriSettingsRoute.MINI_APPS)
            val detail = settings.showSettingsOperitRoute()
            assertEquals(settings.settingsNavigation!!.sessionId, detail.settingsNavigation!!.sessionId)
            assertEquals(KiyoriSettingsRoute.MINI_APPS, detail.settingsNavigation.currentRoute)
            assertFalse(isKiyoriSettingsBackOwnedByShell(detail.settingsNavigation))
            assertEquals(settings, detail.restoreSettingsAfterOperitRoute())
            assertEquals(settings, restoreKiyoriShellState(detail.toKiyoriShellSaveableValues()).restoreSettingsAfterOperitRoute())
        }
    }
    @Test fun `mini app preferences return through app settings to the original home`() {
        val home = KiyoriShellState().selectPrimary(PrimaryDestination.MINI_APP_HOME)
        val settings = home.openSettings(KiyoriSettingsOrigin.MINI_APP_HOME, KiyoriSettingsRoute.MINI_APPS)
        assertEquals(PrimaryDestination.MINI_APP_HOME, settings.primaryDestination)
        assertEquals(KiyoriSettingsPresentation.SOURCE_OVERLAY, settings.settingsNavigation?.presentation)
        assertEquals(0f, resolveKiyoriBottomBarAlpha(settings, true, 0f))
        assertEquals(home, settings.handleBack().state)
        assertEquals(PrimaryDestination.SOFTWARE_HOME, home.handleBack().state.primaryDestination)
    }

    @Test fun `global settings keep their root when leaving toolbox preferences`() {
        val home = KiyoriShellState().selectPrimary(PrimaryDestination.SETTINGS_HOME)
        val settings = home.openSettingsRoute(KiyoriSettingsRoute.MINI_APPS)
        assertEquals(home, settings.closeSettingsRoute())
        assertTrue(isKiyoriBottomNavigationSettingsHome(home))
    }

    @Test fun `AI and browser sources keep their original settings session through mini app preferences`() {
        for (origin in listOf(KiyoriSettingsOrigin.AI_HOST, KiyoriSettingsOrigin.BROWSER_HOME)) {
            val source = if (origin == KiyoriSettingsOrigin.AI_HOST)
                KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.AI_HOME)
            else KiyoriShellState().selectPrimary(PrimaryDestination.BROWSER_HOME)
            val home = source.openSettings(origin)
            val toolbox = home.openSettingsRoute(KiyoriSettingsRoute.MINI_APPS)
            assertEquals(home, toolbox.closeSettingsRoute())
            assertEquals(source, toolbox.closeSettingsRoute().closeSettingsRoute())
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
        assertEquals(settings, settings.showSettingsOperitRoute().restoreSettingsAfterOperitRoute())
        assertEquals(settings, settings.suspendSettingsForBrowserWorkspace().restoreSettingsFromBrowserWorkspace())
        assertNull(settings.selectPrimary(PrimaryDestination.FILE_MANAGEMENT_HOME).settingsNavigation)
    }

    @Test fun `saved removed document route returns to toolbox without losing origin`() {
        val settings = KiyoriShellState().selectPrimary(PrimaryDestination.MINI_APP_HOME)
            .openSettings(KiyoriSettingsOrigin.MINI_APP_HOME, KiyoriSettingsRoute.MINI_APPS)
        val saved = settings.toKiyoriShellSaveableValues().toMutableList()
        val routes = saved[11] as String
        saved[11] = routes.replace("MINI_APPS", "MINI_APPS${routes.substringAfter("HOME").substringBefore("MINI_APPS")}DOCUMENT_WORKBENCH")
        assertEquals(settings, restoreKiyoriShellState(saved))
        saved[15] = saved[9]; saved[16] = saved[10]; saved[17] = saved[11]; saved[18] = saved[12]
        assertEquals(settings.settingsNavigation, restoreKiyoriShellState(saved).fileManagerParentSettings)
    }
}
