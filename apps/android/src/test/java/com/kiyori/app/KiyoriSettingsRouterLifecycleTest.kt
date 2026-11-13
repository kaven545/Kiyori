package com.kiyori.app

import com.kiyori.app.ai.navigation.AppRouterState
import com.kiyori.app.ai.navigation.RouteEntry
import com.kiyori.app.ai.navigation.RouteEntrySource
import com.kiyori.app.shell.*
import org.junit.Assert.*
import org.junit.Test

class KiyoriSettingsRouterLifecycleTest {
    private val aiRoot = RouteEntry(routeId = "native.ai_chat", navigationRootEntryId = "main.ai_chat")
    private fun settingsEntry(id: String? = "settings-1") = RouteEntry(
        routeId = "native.account_connections_settings",
        source = RouteEntrySource.KIYORI_SETTINGS,
        navigationContextId = id,
    )

    @Test fun closingSettingsRootReleasesRouterBeforeAnotherSystemBack() {
        val router = AppRouterState(settingsEntry())
        val settings = KiyoriShellState().openSettings(KiyoriSettingsOrigin.BOTTOM_NAVIGATION)
        val home = settings.handleBack().state
        removeInactiveKiyoriSettingsRoutes(router, home.settingsNavigation?.sessionId, aiRoot)
        assertEquals(aiRoot, router.currentEntry)
        assertFalse(router.canPop)
        assertFalse(shouldEnableKiyoriAppBackHandler(true, false, null))
        assertEquals(KiyoriShellBackResult.REQUEST_EXIT, home.handleBack().result)
    }

    @Test fun endingSessionRemovesSettingsChildrenAndPreservesOriginalAiStack() {
        val detail = RouteEntry(routeId = "native.memory_base")
        val router = AppRouterState(aiRoot)
        router.restoreStack(listOf(aiRoot, detail, settingsEntry(), settingsEntry().copy(routeId = "native.model_config")))
        removeInactiveKiyoriSettingsRoutes(router, null, aiRoot)
        assertEquals(listOf(aiRoot, detail), router.backStack)
        assertEquals(detail, router.currentEntry)
    }

    @Test fun suspendedBrowserHandoffRetainsSameSettingsSession() {
        val shell = KiyoriShellState().openSettings(KiyoriSettingsOrigin.BOTTOM_NAVIGATION).showSettingsOperitRoute()
        val entry = settingsEntry(shell.settingsNavigation!!.sessionId)
        val router = AppRouterState(entry)
        val browser = shell.openExternalDestination(KiyoriShellExternalDestination.BROWSER_HOME)
        removeInactiveKiyoriSettingsRoutes(router, browser.settingsNavigation?.sessionId, aiRoot)
        assertEquals(entry, router.currentEntry)
        assertEquals(KiyoriSettingsPresentation.SUSPENDED_FOR_BROWSER_HOME, browser.settingsNavigation?.presentation)
        val restored = browser.exitBrowser()
        removeInactiveKiyoriSettingsRoutes(router, restored.settingsNavigation?.sessionId, aiRoot)
        assertEquals(entry, router.currentEntry)
    }

    @Test fun browserHandoffThatEndsAiSettingsCannotLeaveAnOrphanRoot() {
        val shell = KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.AI_HOME)
            .openSettings(KiyoriSettingsOrigin.AI_HOST).showSettingsOperitRoute()
        val router = AppRouterState(settingsEntry(shell.settingsNavigation!!.sessionId))
        val browser = shell.openExternalDestination(KiyoriShellExternalDestination.BROWSER_HOME)
        removeInactiveKiyoriSettingsRoutes(router, browser.settingsNavigation?.sessionId, aiRoot)
        assertNull(browser.settingsNavigation)
        assertEquals(aiRoot, router.currentEntry)
        assertEquals(SoftwareHomePage.AI_HOME, browser.exitBrowser().softwareHomePage)
    }

    @Test fun replacementSessionKeepsOnlyItsOwnRoutes() {
        val current = settingsEntry("settings-2")
        val router = AppRouterState(aiRoot)
        router.restoreStack(listOf(aiRoot, settingsEntry(), current))
        removeInactiveKiyoriSettingsRoutes(router, "settings-2", aiRoot)
        assertEquals(listOf(aiRoot, current), router.backStack)
    }

    @Test fun unboundLegacySettingsRootCannotSurviveANewSession() {
        val router = AppRouterState(settingsEntry(null))
        removeInactiveKiyoriSettingsRoutes(router, "settings-2", aiRoot)
        assertEquals(aiRoot, router.currentEntry)
    }

    @Test fun explicitToolRouteSurvivesSettingsSessionClosure() {
        val tool = RouteEntry(routeId = "native.music", source = RouteEntrySource.KIYORI_TOOLBOX)
        val router = AppRouterState(aiRoot)
        router.restoreStack(listOf(aiRoot, settingsEntry(), tool))
        removeInactiveKiyoriSettingsRoutes(router, null, aiRoot)
        assertEquals(listOf(aiRoot, tool), router.backStack)
        assertEquals(tool, router.currentEntry)
    }

    @Test fun fileManagerNestedSettingsRetainsItsSuspendedParentSession() {
        val parent = KiyoriShellState().openSettings(KiyoriSettingsOrigin.BOTTOM_NAVIGATION)
            .showSettingsOperitRoute()
        val nested = parent.openFileManager().openSettings(
            KiyoriSettingsOrigin.FILE_MANAGER,
            com.kiyori.capability.settings.navigation.KiyoriSettingsRoute.FILE_MANAGER,
        )
        val parentEntry = settingsEntry(parent.settingsNavigation!!.sessionId)
        val nestedEntry = settingsEntry(nested.settingsNavigation!!.sessionId)
        val router = AppRouterState(aiRoot)
        router.restoreStack(listOf(aiRoot, parentEntry, nestedEntry))
        removeInactiveKiyoriSettingsRoutes(router, nested.settingsNavigation.sessionId, aiRoot,
            nested.fileManagerParentSettings?.sessionId)
        assertEquals(listOf(aiRoot, parentEntry, nestedEntry), router.backStack)

        val restored = nested.closeSettingsRoute()
        removeInactiveKiyoriSettingsRoutes(router, restored.settingsNavigation?.sessionId, aiRoot,
            restored.fileManagerParentSettings?.sessionId)
        assertEquals(listOf(aiRoot, parentEntry), router.backStack)
        assertEquals(parent.settingsNavigation, restored.settingsNavigation)
    }

    @Test fun leavingNestedSettingsReleasesBothSessionsEvenIfAParentSnapshotRemains() {
        val router = AppRouterState(settingsEntry("parent"))
        router.restoreStack(listOf(settingsEntry("parent"), settingsEntry("nested")))
        removeInactiveKiyoriSettingsRoutes(router, null, aiRoot, "parent")
        assertEquals(aiRoot, router.currentEntry)
        assertFalse(router.canPop)
    }
}
