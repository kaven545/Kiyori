package com.kiyori.feature.toolbox

import android.content.Context
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.*

class ToolboxRouteRegistryTest {
    @Test fun imageToolsShareTheToolboxPresentationWithoutChangingTheirRouteIdentity() {
        for ((screen, id) in listOf(Screen.ImageStitch to "native.image_stitch",
            Screen.ImageCompress to "native.image_compress", Screen.ImageUpscale to "native.image_upscale")) {
            assertEquals(com.kiyori.ui.common.NavItem.Toolbox, screen.navItem)
            assertEquals(id, ScreenRouteRegistry.routeIdOf(screen))
        }
    }
    @Test fun redundantDirectoryEntriesDisappearButExistingRoutesStillResolve() {
        val context = mock<Context>()
        whenever(context.getString(any())).thenReturn("工具")
        val ids = ScreenRouteRegistry.toolboxEntries(context).map { it.entryId }
        assertEquals(19, ids.size)
        assertTrue(ids.containsAll(listOf("toolbox.image_stitch", "toolbox.image_compress", "toolbox.image_upscale")))
        assertTrue(ids.contains("toolbox.auto_glm_tool"))
        listOf("toolbox.default_assistant_guide", "toolbox.shell_executor", "toolbox.auto_glm_one_click")
            .forEach { assertFalse(it, it in ids) }
        for (screen in listOf(Screen.DefaultAssistantGuide, Screen.ShellExecutor, Screen.AutoGlmOneClick)) {
            assertEquals(screen, ScreenRouteRegistry.buildScreen(ScreenRouteRegistry.routeIdOf(screen), emptyMap()))
        }
    }
}
