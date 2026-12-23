package com.kiyori.app

import com.kiyori.app.ai.navigation.AppRouterState
import com.kiyori.app.ai.navigation.RouteEntry
import com.kiyori.app.ai.navigation.RouteEntrySource
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.shell.KiyoriSettingsOrigin
import com.kiyori.app.shell.KiyoriSettingsPresentation
import com.kiyori.app.shell.KiyoriShellState
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class KiyoriAccountCenterNavigationTest {
    @Test
    fun accountCenterSearchDetailsResolveToRealDestinations() {
        assertSame(Screen.KiyoriAccountDetail, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.KIYORI_ACCOUNT_DETAIL))
        assertSame(Screen.KiyoriAccountAccess, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.KIYORI_ACCOUNT_ACCESS))
        assertSame(Screen.KiyoriAccountSecurity, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY))
        assertSame(Screen.CodexAccounts, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.CODEX_ACCOUNTS))
        assertEquals(Screen.WebAccounts("CHATGPT"), resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.CHATGPT_WEB))
        assertEquals(Screen.WebAccounts("GEMINI"), resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.GEMINI_WEB))
        assertEquals(Screen.WebAccounts("DEEPSEEK_CHAT"), resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.DEEPSEEK_WEB))
        assertSame(Screen.GoogleAccount, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.GOOGLE_ACCOUNT_DETAIL))
        assertSame(Screen.ChatGptAccount, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.CHATGPT_ACCOUNT_DETAIL))
        assertSame(Screen.DeepSeekAccount, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.DEEPSEEK_ACCOUNT_DETAIL))
        assertSame(Screen.EngineManagement, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.ENGINE_MANAGEMENT))
        assertSame(Screen.GitHubAccount, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.GITHUB_ACCOUNT_DETAIL))
        assertSame(Screen.BilibiliAccount, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.BILIBILI_ACCOUNT_DETAIL))
        assertSame(Screen.DoubaoAccount, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.DOUBAO_ACCOUNT_DETAIL))
        assertSame(Screen.BangumiAccount, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.BANGUMI_ACCOUNT_DETAIL))
        assertSame(Screen.AccountConnectionsSettings, resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.ACCOUNT_CONNECTIONS_SETTINGS))
    }

    @Test
    fun nestedAccountRoutesKeepSettingsDetailUntilLeavingTheAccountBranch() {
        val shell = KiyoriShellState()
            .openSettings(KiyoriSettingsOrigin.AI_HOST)
            .showSettingsOperitRoute()
        val sessionId = checkNotNull(shell.settingsNavigation).sessionId
        val aiRoot = RouteEntry(routeId = "native.ai_chat")
        val root = settingsEntry("native.account_connections_settings", sessionId)
        val detail = settingsEntry("native.kiyori_account_detail", sessionId)
        val access = settingsEntry("native.kiyori_account_access", sessionId)
        val router = AppRouterState(aiRoot)
        router.restoreStack(listOf(aiRoot, root, detail, access))

        var state = popKiyoriRouterBackStack(router, shell)
        assertEquals(KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL, state.settingsNavigation?.presentation)
        assertEquals(detail, router.currentEntry)

        state = popKiyoriRouterBackStack(router, state)
        assertEquals(KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL, state.settingsNavigation?.presentation)
        assertEquals(root, router.currentEntry)

        state = popKiyoriRouterBackStack(router, state)
        assertEquals(KiyoriSettingsPresentation.SOURCE_OVERLAY, state.settingsNavigation?.presentation)
        assertEquals(aiRoot, router.currentEntry)
    }

    @Test
    fun endingSettingsSessionRemovesAllNestedAccountRoutes() {
        val aiRoot = RouteEntry(routeId = "native.ai_chat")
        val router = AppRouterState(aiRoot)
        router.restoreStack(
            listOf(
                aiRoot,
                settingsEntry("native.account_connections_settings", "session"),
                settingsEntry("native.kiyori_account_detail", "session"),
                settingsEntry("native.kiyori_account_access", "session"),
                settingsEntry("native.kiyori_account_security", "session"),
                settingsEntry("native.bilibili_account", "session"),
            ),
        )

        removeInactiveKiyoriSettingsRoutes(router, null, aiRoot)

        assertEquals(listOf(aiRoot), router.backStack)
    }

    private fun settingsEntry(routeId: String, sessionId: String) = RouteEntry(
        routeId = routeId,
        source = RouteEntrySource.KIYORI_SETTINGS,
        navigationContextId = sessionId,
    )
}
