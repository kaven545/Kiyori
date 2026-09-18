package com.kiyori.app.shell

import com.ai.assistance.operit.ui.main.navigation.AppRouterState
import com.ai.assistance.operit.ui.main.navigation.RouteEntry
import com.kiyori.app.popKiyoriToolboxRoute
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.*
import org.junit.Test

class KiyoriToolboxNavigationTest {
    @Test fun `AI shortcut closes drawer preserves source through settings and returns to AI`() {
        val home = KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.AI_HOME).openAiDrawer().openToolbox(true)
        assertFalse(home.isAiDrawerOpen)
        assertTrue(home.toolboxReturnToAi)
        assertEquals(PrimaryDestination.MINI_APP_HOME, home.primaryDestination)
        val settings = home.openSettings(KiyoriSettingsOrigin.MINI_APP_HOME, KiyoriSettingsRoute.MINI_APPS)
        assertEquals(home, settings.closeSettingsRoute())
        assertEquals(home, restoreKiyoriShellState(home.toKiyoriShellSaveableValues()))
        assertEquals(SoftwareHomePage.AI_HOME, home.handleBack().state.softwareHomePage)
        assertFalse(home.handleBack().state.toolboxReturnToAi)
    }

    @Test fun `explicit bottom tab selection discards AI return even when selecting toolbox again`() {
        val home = KiyoriShellState().openToolbox(true)
        for (destination in PrimaryDestination.entries) assertFalse(home.selectPrimary(destination).toolboxReturnToAi)
        assertEquals(SoftwareHomePage.HOME, home.selectPrimary(PrimaryDestination.MINI_APP_HOME).handleBack().state.softwareHomePage)
    }

    @Test fun `retained AI child cannot obscure toolbox or remove bottom navigation`() {
        val home = KiyoriShellState().openToolbox(true)
        assertFalse(shouldElevateKiyoriAiHost(false, null, home.primaryDestination))
        assertFalse(shouldPresentKiyoriPluginLoading(home, false))
        assertEquals(1f, resolveKiyoriBottomBarAlpha(home, false, 0f))
        assertTrue(shouldElevateKiyoriAiHost(false, KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL, PrimaryDestination.SETTINGS_HOME))
    }

    @Test fun `tool root returns to toolbox without discarding prior AI child stack`() {
        val root = RouteEntry(routeId = "ai")
        val router = AppRouterState(root)
        val original = router.navigate("memory")
        val shell = KiyoriShellState().openToolbox(true)
        val tool = router.navigate("terminal")
        val point = tool.instanceId to shell
        router.navigate("terminal-settings")
        assertNull(popKiyoriToolboxRoute(router, point))
        assertEquals(4, router.backStack.size)
        router.pop()
        assertEquals(shell, popKiyoriToolboxRoute(router, point))
        assertEquals(original, router.currentEntry)
        assertEquals(listOf(root, original), router.backStack)
        assertNull(popKiyoriToolboxRoute(router, point))
    }
}
