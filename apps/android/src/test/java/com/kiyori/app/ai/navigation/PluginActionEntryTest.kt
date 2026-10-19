package com.kiyori.app.ai.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import org.junit.Assert.*
import org.junit.Test

class PluginActionEntryTest {
    private fun entry(model: AppNavigationModel) = model.pluginActionEntry(
        "office_console", setOf("office_suite", "com.kiyori.office_suite"),
        "document.office_actions", "文档操作", Icons.Outlined.Description)

    @Test fun internalActionUsesRegisteredPluginRouteWithoutAddingDirectoryEntries() {
        val route = RouteSpec("plugin.office", RouteRuntime.TOOLPKG_COMPOSE_DSL,
            ownerPackageName = "office_suite", toolPkgUiModuleId = "office_console")
        val model = AppNavigationModel(listOf(route), emptyList())
        val action = requireNotNull(entry(model))
        assertEquals(route.routeId, action.routeId)
        assertEquals(route.ownerPackageName, action.ownerPackageName)
        assertEquals(NavigationEntryKind.PLUGIN, action.kind)
        assertTrue(action.routeArgs.isEmpty())
        assertTrue(model.navigationEntries.isEmpty())
        assertTrue(model.navigationEntriesById.isEmpty())
    }

    @Test fun disabledForeignOrNativeRouteCannotBecomeOfficeAction() {
        assertNull(entry(AppNavigationModel(emptyList(), emptyList())))
        for (route in listOf(
            RouteSpec("foreign", RouteRuntime.TOOLPKG_COMPOSE_DSL,
                ownerPackageName = "other", toolPkgUiModuleId = "office_console"),
            RouteSpec("native", RouteRuntime.NATIVE,
                ownerPackageName = "office_suite", toolPkgUiModuleId = "office_console"),
            RouteSpec("otherModule", RouteRuntime.TOOLPKG_COMPOSE_DSL,
                ownerPackageName = "office_suite", toolPkgUiModuleId = "other"),
        )) assertNull(entry(AppNavigationModel(listOf(route), emptyList())))
    }
}
