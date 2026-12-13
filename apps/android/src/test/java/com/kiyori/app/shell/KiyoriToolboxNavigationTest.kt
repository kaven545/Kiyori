package com.kiyori.app.shell

import com.kiyori.app.ai.navigation.AppRouterState
import com.kiyori.app.ai.navigation.RouteEntry
import com.kiyori.app.ai.navigation.RouteEntrySource
import com.kiyori.app.leaveProjectToolboxStack
import com.kiyori.app.popKiyoriToolboxRoute
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.*
import org.junit.Test

class KiyoriToolboxNavigationTest {
    @Test fun `AI shortcut closes drawer preserves source through settings and returns to AI`() {
        val home = KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.AI_HOME).openAiDrawer().openToolbox(true)
        assertFalse(home.isAiDrawerOpen)
        assertTrue(home.toolboxReturnToAi)
        assertFalse(home.showsBottomBar)
        assertEquals(PrimaryDestination.MINI_APP_HOME, home.primaryDestination)
        val settings = home.openSettings(KiyoriSettingsOrigin.MINI_APP_HOME, KiyoriSettingsRoute.MINI_APPS)
        assertEquals(home, settings.closeSettingsRoute())
        assertEquals(home, restoreKiyoriShellState(home.toKiyoriShellSaveableValues()))
        assertEquals(SoftwareHomePage.AI_HOME, home.handleBack().state.softwareHomePage)
        assertFalse(home.handleBack().state.toolboxReturnToAi)
    }

    @Test fun `explicit bottom tab selection discards AI return even when selecting toolbox again`() {
        val home = KiyoriShellState().openToolbox(true).setToolboxSearching(true)
        for (destination in PrimaryDestination.entries) assertFalse(home.selectPrimary(destination).toolboxReturnToAi)
        for (destination in PrimaryDestination.entries) assertFalse(home.selectPrimary(destination).toolboxSearching)
        assertEquals(SoftwareHomePage.HOME, home.selectPrimary(PrimaryDestination.MINI_APP_HOME).handleBack().state.softwareHomePage)
    }

    @Test fun `retained AI child cannot obscure toolbox or remove bottom navigation`() {
        val home = KiyoriShellState().openToolbox(false)
        assertFalse(shouldElevateKiyoriAiHost(false, null, home.primaryDestination))
        assertFalse(shouldPresentKiyoriPluginLoading(home, false))
        assertEquals(1f, resolveKiyoriBottomBarAlpha(home, false, 0f))
        assertTrue(shouldElevateKiyoriAiHost(false, KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL, PrimaryDestination.SETTINGS_HOME))
    }

    @Test fun `search is full screen for both origins and back restores the source chrome`() {
        for (fromAi in listOf(false, true)) {
            val home = KiyoriShellState().openToolbox(fromAi)
            val search = home.setToolboxSearching(true)
            assertFalse(search.showsBottomBar)
            assertEquals(0f, resolveKiyoriBottomBarAlpha(search, false, 0f))
            assertEquals(search, restoreKiyoriShellState(search.toKiyoriShellSaveableValues()))
            assertEquals(home, search.handleBack().state)
            assertEquals(if (fromAi) 0f else 1f, resolveKiyoriBottomBarAlpha(home, false, 0f))
            val settings = search.openSettings(KiyoriSettingsOrigin.MINI_APP_HOME, KiyoriSettingsRoute.MINI_APPS)
            assertEquals(search, settings.handleBack().state)
        }
    }

    @Test fun `old saved state defaults to a closed search and foreign pages cannot open it`() {
        val old = KiyoriShellState().openToolbox(true).toKiyoriShellSaveableValues().take(21)
        assertFalse(restoreKiyoriShellState(old).toolboxSearching)
        val home = KiyoriShellState()
        assertEquals(home, home.setToolboxSearching(true))
        val ai = home.openToolbox(true).setToolboxSearching(true).showSoftwareHomePage(SoftwareHomePage.AI_HOME)
        assertFalse(ai.toolboxSearching)
        assertFalse(ai.toolboxReturnToAi)
    }

    @Test fun `opening a project chat drops only the matching temporary toolbox subtree`() {
        val root = RouteEntry(routeId = "native.ai_chat")
        val router = AppRouterState(root)
        val child = router.navigate("prior")
        val tool = router.navigate("native.projects", source = RouteEntrySource.KIYORI_TOOLBOX)
        router.navigate("native.project_details")
        val task = router.navigate("native.task_details")
        leaveProjectToolboxStack(router, null)
        leaveProjectToolboxStack(router, child.instanceId)
        assertEquals(task, router.currentEntry)
        leaveProjectToolboxStack(router, tool.instanceId)
        assertEquals(listOf(root, child), router.backStack)
        assertEquals(child, router.currentEntry)
    }

    @Test fun `tool root returns to toolbox without discarding prior AI child stack`() {
        val root = RouteEntry(routeId = "ai")
        val router = AppRouterState(root)
        val original = router.navigate("memory")
        val shell = KiyoriShellState().openToolbox(true).setToolboxSearching(true)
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
