package com.kiyori.integration.ai.navigation

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import com.kiyori.app.ai.navigation.AppNavigationModel
import com.kiyori.app.ai.navigation.NavigationEntryActionSpec
import com.kiyori.app.ai.navigation.NavigationEntryKind
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.navigation.NavigationSurface
import com.kiyori.app.ai.navigation.RouteEntry
import com.kiyori.app.ai.navigation.RouteEntrySource
import com.kiyori.app.ai.navigation.RouteRuntime
import com.kiyori.app.ai.navigation.RouteSpec
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.extensions.plugins.PluginRegistry
import com.kiyori.runtime.extensions.toolpkg.TOOLPKG_NAV_SURFACE_MAIN_SIDEBAR_PLUGINS
import com.kiyori.runtime.extensions.toolpkg.TOOLPKG_NAV_SURFACE_TOOLBOX
import com.kiyori.ui.common.NavItem
import com.kiyori.ui.common.icons.MaterialIconNameResolver

object AppRouteCatalog {
    fun buildStatic(context: Context): AppNavigationModel =
        buildModel(
            context = context,
            toolPkgRoutes = emptyList(),
            toolPkgNavigationEntries = emptyList(),
        )

    fun build(
        context: Context,
        packageManager: PackageManager,
    ): AppNavigationModel {
        val toolPkgRoutes =
            packageManager.getToolPkgUiRoutes(resolveContext = context).map { route ->
                RouteSpec(
                    routeId = route.routeId,
                    runtime = RouteRuntime.TOOLPKG_COMPOSE_DSL,
                    title = route.title,
                    icon = Icons.Default.Extension,
                    ownerPackageName = route.containerPackageName,
                    toolPkgUiModuleId = route.uiModuleId,
                    keepAlive = route.keepAlive
                )
            }
        val toolPkgNavigationEntries =
            packageManager.getToolPkgNavigationEntries(resolveContext = context).mapNotNull { entry ->
                val surface =
                    when (entry.surface.trim().lowercase()) {
                        TOOLPKG_NAV_SURFACE_TOOLBOX -> NavigationSurface.TOOLBOX
                        TOOLPKG_NAV_SURFACE_MAIN_SIDEBAR_PLUGINS ->
                            NavigationSurface.MAIN_SIDEBAR_PLUGINS
                        else -> null
                    } ?: return@mapNotNull null
                NavigationEntrySpec(
                    entryId = "toolpkg:${entry.containerPackageName}:${entry.entryId}",
                    routeId = entry.routeId,
                    surface = surface,
                    title = entry.title,
                    description = entry.description,
                    icon = MaterialIconNameResolver.resolveOrDefault(entry.icon, Icons.Default.Extension),
                    order = entry.order,
                    action =
                        entry.action?.let { action ->
                            NavigationEntryActionSpec(
                                functionName = action.functionName,
                                functionSource = action.functionSource
                            )
                        },
                    kind = NavigationEntryKind.PLUGIN,
                    ownerPackageName = entry.containerPackageName,
                    category = entry.category,
                )
            }

        return buildModel(
            context = context,
            toolPkgRoutes = toolPkgRoutes,
            toolPkgNavigationEntries = toolPkgNavigationEntries,
        )
    }

    private fun buildModel(
        context: Context,
        toolPkgRoutes: List<RouteSpec>,
        toolPkgNavigationEntries: List<NavigationEntrySpec>,
    ): AppNavigationModel {
        return AppNavigationModel(
            routes = ScreenRouteRegistry.hostRouteSpecs(context) + toolPkgRoutes,
            navigationEntries =
                (
                    ScreenRouteRegistry.mainSidebarEntries(context) +
                        ScreenRouteRegistry.toolboxEntries(context) +
                        PluginRegistry.nativeToolboxEntries(context).map { entry ->
                            NavigationEntrySpec(entryId = entry.entryId, routeId = entry.routeId,
                                surface = NavigationSurface.TOOLBOX, title = entry.title,
                                description = entry.description, icon = entry.icon,
                                category = entry.category, order = entry.order)
                        } +
                        toolPkgNavigationEntries
                    )
                    .sortedWith(
                        compareBy<NavigationEntrySpec>({ it.surface.ordinal }, { it.order }, { it.title })
                    )
        )
    }

    fun resolveScreen(model: AppNavigationModel, entry: RouteEntry): Screen? {
        ScreenRouteRegistry.screenFromEntry(entry)?.let { return it }

        val spec = model.routesById[entry.routeId] ?: return null
        if (spec.runtime != RouteRuntime.TOOLPKG_COMPOSE_DSL) {
            return null
        }
        val containerPackageName = spec.ownerPackageName ?: return null
        val uiModuleId = spec.toolPkgUiModuleId ?: return null
        return Screen.ToolPkgComposeDsl(
            containerPackageName = containerPackageName,
            uiModuleId = uiModuleId,
            title = spec.title ?: uiModuleId,
            routeArgs = entry.args,
            keepAlive = spec.keepAlive
        )
    }

    fun initialEntry(navItem: NavItem): RouteEntry {
        return ScreenRouteRegistry.initialEntry(navItem)
    }

    fun toEntry(
        screen: Screen,
        source: RouteEntrySource = RouteEntrySource.DEFAULT
    ): RouteEntry {
        return ScreenRouteRegistry.toEntry(screen = screen, source = source)
    }
}
