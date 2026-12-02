package com.kiyori.app.ai.shell

import com.kiyori.app.shell.*
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.data.preferences.defaultMinusOneQuickToolIds
import org.junit.Assert.*
import org.junit.Test

class MinusOneQuickToolsNavigationTest {
    private val source = KiyoriShellState(softwareHomePage = SoftwareHomePage.MINUS_ONE)

    @Test fun `all manager is a saveable child with hidden bottom bar and exact back source`() {
        val manager = source.openChild(KiyoriShellChild.MINUS_ONE_QUICK_TOOLS)
        assertFalse(manager.showsBottomBar)
        assertTrue(shouldAnimateKiyoriShellChildOverlay(manager))
        val restored = restoreKiyoriShellState(manager.toKiyoriShellSaveableValues())
        assertEquals(manager, restored)
        assertEquals(source, restored.handleBack().state)
        assertEquals(PrimaryDestination.SOFTWARE_HOME, source.openExternalChild(KiyoriShellChild.MINUS_ONE_QUICK_TOOLS).primaryDestination)
    }

    @Test fun `direct settings shortcuts return to minus one without inserting settings home`() {
        for (route in listOf(KiyoriSettingsRoute.SCANNER, KiyoriSettingsRoute.SEARCH, KiyoriSettingsRoute.NETWORK_PROXY,
            KiyoriSettingsRoute.AD_BLOCK_OVERVIEW, KiyoriSettingsRoute.PERMISSIONS)) {
            val settings = source.openSettings(KiyoriSettingsOrigin.MINUS_ONE_PAGE, route)
            assertEquals(KiyoriSettingsPresentation.SOURCE_OVERLAY, settings.settingsNavigation!!.presentation)
            assertEquals(source, settings.handleBack().state)
            assertEquals(settings, restoreKiyoriShellState(settings.toKiyoriShellSaveableValues()))
        }
    }

    @Test fun `deeper settings routes pop individually then close to minus one`() {
        val settings = source.openSettings(KiyoriSettingsOrigin.MINUS_ONE_PAGE, KiyoriSettingsRoute.SEARCH)
        val deeper = settings.openSettingsRoute(KiyoriSettingsRoute.NETWORK_PROXY).openSettingsRoute(KiyoriSettingsRoute.PERMISSIONS)
        assertEquals(settings.openSettingsRoute(KiyoriSettingsRoute.NETWORK_PROXY), deeper.closeSettingsRoute())
        assertEquals(settings, deeper.closeSettingsRoute().closeSettingsRoute())
        assertEquals(source, deeper.closeSettingsRoute().closeSettingsRoute().closeSettingsRoute())
    }

    @Test fun `browser workspace suspension and restoration retain minus one origin and stack`() {
        val settings = source.openSettings(KiyoriSettingsOrigin.MINUS_ONE_PAGE, KiyoriSettingsRoute.NETWORK_PROXY)
        val suspended = settings.suspendSettingsForBrowserWorkspace()
        assertEquals(PrimaryDestination.BROWSER_HOME, suspended.primaryDestination)
        assertEquals(KiyoriBrowserReturnTarget.MINUS_ONE_PAGE, suspended.browserReturnTarget)
        assertEquals(KiyoriSettingsPresentation.SUSPENDED_FOR_BROWSER_WORKSPACE, suspended.settingsNavigation!!.presentation)
        assertEquals(settings, suspended.restoreSettingsFromBrowserWorkspace())
        assertEquals(source, suspended.restoreSettingsFromBrowserWorkspace().handleBack().state)
    }

    @Test fun `router settings roots restore source without changing the legacy bottom navigation contract`() {
        val detail = source.openSettings(KiyoriSettingsOrigin.MINUS_ONE_PAGE).showSettingsOperitRoute()
        assertEquals(source, detail.restoreSettingsAfterOperitRoute())
        val fromSearch = source.openSettings(KiyoriSettingsOrigin.MINUS_ONE_PAGE, KiyoriSettingsRoute.SEARCH)
        assertEquals(fromSearch, fromSearch.showSettingsOperitRoute().restoreSettingsAfterOperitRoute())
        val legacy = KiyoriShellState().openSettings(KiyoriSettingsOrigin.BOTTOM_NAVIGATION).showSettingsOperitRoute()
        assertEquals(PrimaryDestination.SETTINGS_HOME, legacy.restoreSettingsAfterOperitRoute().primaryDestination)
    }

    @Test fun `catalog retains legacy defaults and all extra builtins with unique stable ids`() {
        assertEquals(defaultMinusOneQuickToolIds, kiyoriMinusOneQuickTools.map { it.id })
        assertEquals(13, kiyoriMinusOneExtraBuiltinQuickTools.size)
        assertTrue(kiyoriMinusOneExtraBuiltinQuickTools.all { it.source == KiyoriMinusOneQuickToolSource.EXTRA_BUILTIN && it.action != KiyoriMinusOneQuickToolAction.NONE })
        val dynamic = kiyoriMinusOneExtraBuiltinQuickTools.first().copy(id = "toolbox:example", source = KiyoriMinusOneQuickToolSource.TOOLBOX)
        val catalog = buildMinusOneQuickToolCatalog(listOf(dynamic, dynamic, kiyoriMinusOneQuickTools.first()))
        assertEquals(22, catalog.size)
        assertEquals(catalog.size, catalog.distinctBy { it.id }.size)
    }
}
