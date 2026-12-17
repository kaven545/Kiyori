package com.kiyori.feature.toolbox

import android.content.Context
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.*

class ToolboxRouteRegistryTest {
    @Test fun imageEditorAndLegacyCompatibilityRoutesPreserveStableIdentity() {
        for ((screen, id) in listOf(
            Screen.ImageEditor to "native.image_editor",
            Screen.ImageStitch to "native.image_stitch",
            Screen.ImageCompress to "native.image_compress",
            Screen.ImageUpscale to "native.image_upscale",
        )) {
            assertEquals(com.kiyori.ui.common.NavItem.Toolbox, screen.navItem)
            assertEquals(id, ScreenRouteRegistry.routeIdOf(screen))
            assertEquals(screen, ScreenRouteRegistry.buildScreen(id, emptyMap()))
        }
    }

    @Test fun redundantAndRetiredDirectoryEntriesDisappear() {
        val context = mock<Context>()
        whenever(context.getString(any())).thenReturn("工具")
        val ids = ScreenRouteRegistry.toolboxEntries(context).map { it.entryId }
        assertEquals(18, ids.size)
        assertFalse(ids.contains("main.projects"))
        assertTrue(ids.contains("toolbox.image_editor"))
        assertTrue(ids.contains("toolbox.ui_debugger"))
        listOf(
            "toolbox.image_stitch",
            "toolbox.image_compress",
            "toolbox.image_upscale",
            "toolbox.default_assistant_guide",
            "toolbox.shell_executor",
            "toolbox.auto_glm_one_click",
            "toolbox.auto_glm_tool",
        ).forEach { assertFalse(it, it in ids) }
        assertNull(ScreenRouteRegistry.buildScreen("native.auto_glm_tool", emptyMap()))
        assertNull(ScreenRouteRegistry.buildScreen("native.auto_glm_one_click", emptyMap()))
        for (screen in listOf(
            Screen.ImageStitch,
            Screen.ImageCompress,
            Screen.ImageUpscale,
            Screen.DefaultAssistantGuide,
            Screen.ShellExecutor,
        )) {
            assertEquals(screen, ScreenRouteRegistry.buildScreen(ScreenRouteRegistry.routeIdOf(screen), emptyMap()))
        }
    }

    @Test fun networkProxyIsVisibleInTheDirectoryAndResolvesToTheSharedSettingsPage() {
        val context = mock<Context>()
        whenever(context.getString(any())).thenReturn("工具")
        val entry = ScreenRouteRegistry.toolboxEntries(context).single { it.entryId == "toolbox.network_proxy" }
        assertEquals("native.network_proxy", entry.routeId)
        assertEquals(Screen.NetworkProxy, ScreenRouteRegistry.buildScreen(entry.routeId, emptyMap()))
    }
}
