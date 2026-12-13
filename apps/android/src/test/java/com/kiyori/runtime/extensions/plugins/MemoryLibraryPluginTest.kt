package com.kiyori.runtime.extensions.plugins

import android.content.Context
import com.kiyori.app.ai.navigation.NavigationSurface
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.integration.ai.navigation.AppRouteCatalog
import com.kiyori.runtime.extensions.plugins.memory.MemoryLibraryPlugin
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.data.preferences.defaultAiDrawerShortcuts
import com.kiyori.feature.toolbox.aiDrawerShortcutTools
import com.kiyori.feature.toolbox.buildToolboxCatalog
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

class MemoryLibraryPluginTest {
    @Test fun memoryPluginHasOneDeclarationProjectedToBothToolboxAndDefaultDrawerShortcut() {
        val context = mock(Context::class.java)
        `when`(context.getString(anyInt())).thenReturn("Localized title")
        val model = AppRouteCatalog.buildStatic(context)
        val route = ScreenRouteRegistry.routeIdOf(Screen.MemoryBase)
        val entries = model.navigationEntries.filter { it.routeId == route }
        assertEquals(1, entries.size)
        assertEquals(NavigationSurface.TOOLBOX, entries.single().surface)
        assertEquals(MemoryLibraryPlugin.TOOLBOX_ENTRY_ID, entries.single().entryId)
        val catalog = buildToolboxCatalog(model.navigationEntries)
        val shortcuts = aiDrawerShortcutTools(catalog, defaultAiDrawerShortcuts)
        assertEquals(listOf(MemoryLibraryPlugin.TOOLBOX_ENTRY_ID), shortcuts.map { it.id })
        assertEquals(route, shortcuts.single().entry?.routeId)
        val projectsTool = catalog.single { it.id == "main.projects" }
        assertEquals("native.projects", projectsTool.entry?.routeId)
        assertEquals(1, model.navigationEntries.count { it.routeId == "native.projects" })
        assertEquals(com.kiyori.feature.toolbox.ToolboxCategory.AI, projectsTool.category)
        assertTrue(projectsTool.matches("项目与任务"))
        assertEquals(Screen.MemoryBase, ScreenRouteRegistry.buildScreen(route, emptyMap()))
    }

    @Test fun memoryToolsAreRegisteredByCapabilityWithOriginalNamesAndPermissions() {
        val handler = mock(AIToolHandler::class.java)
        val context = mock(Context::class.java)
        MemoryLibraryPlugin.registerTools(handler, context)
        val names = mockingDetails(handler).invocations.filter { it.method.name == "registerSuspendTool" }
            .map { it.arguments[0] as String }
        assertEquals(setOf("query_memory", "get_memory_by_title", "create_memory", "update_memory", "delete_memory",
            "append_diary", "memory_folders", "move_memory", "link_memories", "query_memory_links",
            "update_memory_link", "delete_memory_link"), names.toSet())
        assertEquals(names.toSet().size, names.size)
        assertFalse(names.contains("update_user_profile"))
    }
}
