package com.ai.assistance.operit.ui.features.toolbox

import android.content.Context
import com.ai.assistance.operit.ui.main.screens.Screen
import com.ai.assistance.operit.ui.main.screens.ScreenRouteRegistry
import com.ai.assistance.operit.ui.features.toolbox.bilibili.BiliTab
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class BiliHubNavigationTest {
    @Test fun catalogExposesOnlyUnifiedEntryAndLegacyRoutesStillResolve() {
        val context = Mockito.mock(Context::class.java)
        Mockito.`when`(context.getString(Mockito.anyInt())).thenReturn("fixture")
        val entries = ScreenRouteRegistry.toolboxEntries(context).filter { it.entryId.startsWith("toolbox.bilibili") }
        assertEquals(listOf("toolbox.bilibili"), entries.map { it.entryId })
        assertEquals("native.bilibili", entries.single().routeId)
        assertSame(Screen.Bilibili, ScreenRouteRegistry.buildScreen("native.bilibili", emptyMap()))
        assertSame(Screen.BilibiliBangumi, ScreenRouteRegistry.buildScreen("native.bilibili_bangumi", emptyMap()))
        assertSame(Screen.BilibiliLibrary, ScreenRouteRegistry.buildScreen("native.bilibili_library", emptyMap()))
        assertEquals(listOf("推荐", "热门", "番剧", "影视", "我的"), BiliTab.entries.map { it.label })
    }
}
