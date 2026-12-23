package com.kiyori.runtime.extensions.plugins

import android.content.Context
import androidx.compose.ui.graphics.vector.ImageVector
import com.kiyori.runtime.extensions.plugins.memory.MemoryLibraryPlugin
import com.kiyori.runtime.extensions.plugins.anima.AnimaGenerationPlugin
import com.kiyori.runtime.extensions.plugins.screencontrol.NativeScreenControlPlugin
import com.kiyori.runtime.tools.AIToolHandler
import kotlinx.coroutines.CoroutineScope
import com.kiyori.runtime.extensions.plugins.planmode.NativePlanModePlugin
import com.kiyori.runtime.extensions.plugins.toolbox.ToolboxPlugin
import com.kiyori.runtime.extensions.plugins.toolpkg.ToolPkgCommonBridgePlugin
import com.kiyori.runtime.extensions.plugins.workflow.WorkflowLifecyclePlugin
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

interface OperitPlugin {
    val id: String

    fun register()
}

/** 随宿主交付的原生能力；声明入口不启动后台工作，也不创建第二份数据。 */
interface NativeCapabilityPlugin : OperitPlugin {
    fun toolboxEntries(context: Context): List<NativeCapabilityToolboxEntry>
    fun registerTools(handler: AIToolHandler, context: Context)
    fun onApplicationReady(context: Context, scope: CoroutineScope)
}

/** 声明层只给出稳定路由 ID；具体 Screen 和来源返回由 integration 宿主适配。 */
data class NativeCapabilityToolboxEntry(
    val entryId: String,
    val routeId: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val category: String,
    val order: Int,
)

object PluginRegistry {
    // 静态目录也能在完整初始化之前读取；安装与工具注册分别由原宿主阶段驱动，避免递归初始化。
    private val capabilities: List<NativeCapabilityPlugin> = listOf(
        MemoryLibraryPlugin,
        AnimaGenerationPlugin,
        NativeScreenControlPlugin,
    )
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

        register(com.kiyori.integration.ai.engines.CodexConnectionPlugin)
        register(com.kiyori.integration.ai.engines.AntigravityConnectionPlugin)
        register(ToolboxPlugin)
        register(ToolPkgCommonBridgePlugin)
        register(NativePlanModePlugin)
        register(com.kiyori.runtime.extensions.plugins.subagent.NativeSubagentPlugin)
        register(com.kiyori.runtime.extensions.plugins.visualanswer.NativeVisualAnswerPlugin)
        register(WorkflowLifecyclePlugin)
        capabilities.forEach(::register)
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

    fun nativeToolboxEntries(context: Context): List<NativeCapabilityToolboxEntry> =
        capabilities.flatMap { it.toolboxEntries(context) }

    fun registerNativeTools(handler: AIToolHandler, context: Context) {
        capabilities.forEach { it.registerTools(handler, context) }
    }

    fun onApplicationReady(context: Context, scope: CoroutineScope) {
        capabilities.forEach { it.onApplicationReady(context.applicationContext, scope) }
    }
}
