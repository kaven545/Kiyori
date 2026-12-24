package com.kiyori.app.shell

import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class KiyoriSettingsCrossHostReturnTest {
    @Test
    fun `jumping from Operit detail to shell route and popping restores Operit detail in same session`() {
        val initial = KiyoriShellState()
            .openSettings(origin = KiyoriSettingsOrigin.BOTTOM_NAVIGATION)
            .showSettingsOperitRoute()
        assertEquals(
            KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL,
            initial.settingsNavigation?.presentation,
        )

        val jumped = initial.openSettingsShellRouteFromOperitDetail(
            route = KiyoriSettingsRoute.NETWORK_PROXY,
        )
        assertEquals(
            KiyoriSettingsPresentation.PRIMARY_ROOT,
            jumped.settingsNavigation?.presentation,
        )
        assertEquals(KiyoriSettingsRoute.NETWORK_PROXY, jumped.settingsNavigation?.currentRoute)
        assertNotNull(jumped.settingsNavigation?.operitDetailReturnDepth)

        val returned = jumped.closeSettingsRoute()
        assertEquals(
            KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL,
            returned.settingsNavigation?.presentation,
        )
        assertNull(returned.settingsNavigation?.operitDetailReturnDepth)
    }

    @Test
    fun `jumping to global search preserves and consumes initial query`() {
        val initial = KiyoriShellState()
            .openSettings(origin = KiyoriSettingsOrigin.AI_HOST)
            .showSettingsOperitRoute()

        val jumped = initial.openSettingsShellRouteFromOperitDetail(
            route = KiyoriSettingsRoute.SEARCH,
            initialSearchQuery = "后台保活",
        )
        assertEquals(KiyoriSettingsRoute.SEARCH, jumped.settingsNavigation?.currentRoute)
        assertEquals("后台保活", jumped.pendingSettingsSearchQuery)

        val consumed = jumped.consumePendingSettingsSearchQuery()
        assertNull(consumed.pendingSettingsSearchQuery)

        val returned = consumed.closeSettingsRoute()
        assertEquals(
            KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL,
            returned.settingsNavigation?.presentation,
        )
    }
}
