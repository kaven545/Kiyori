package com.kiyori.runtime.extensions.plugins

import com.kiyori.runtime.extensions.plugins.toolbox.ToolboxPlugin
import com.kiyori.runtime.extensions.plugins.toolpkg.ToolPkgCommonBridgePlugin
import com.kiyori.runtime.extensions.plugins.workflow.WorkflowLifecyclePlugin
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

interface OperitPlugin {
    val id: String

    fun register()
}

object PluginRegistry {
    private val plugins = CopyOnWriteArrayList<OperitPlugin>()
    private val installedPluginIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var builtinsInitialized = false

    @Synchronized
    fun register(plugin: OperitPlugin) {
        plugins.removeAll { it.id == plugin.id }
        plugins.add(plugin)
    }

    @Synchronized
    fun initializeBuiltins() {
        if (builtinsInitialized) return
        builtinsInitialized = true

        register(ToolboxPlugin)
        register(ToolPkgCommonBridgePlugin)
        register(WorkflowLifecyclePlugin)
        installAll()
    }

    @Synchronized
    fun installAll() {
        for (plugin in plugins) {
            if (installedPluginIds.add(plugin.id)) {
                plugin.register()
            }
        }
    }
}
