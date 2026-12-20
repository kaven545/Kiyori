package com.kiyori.runtime.extensions.plugins.memory

import android.content.Context
import com.ai.assistance.operit.R
import com.kiyori.runtime.config.MemoryToolPrompts
import com.kiyori.runtime.extensions.plugins.NativeCapabilityToolboxEntry
import com.kiyori.runtime.api.chat.library.MemoryAutoSaveScheduler
import com.kiyori.runtime.extensions.plugins.NativeCapabilityPlugin
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.builtin.ToolGetter
import com.kiyori.ui.common.NavItem
import kotlinx.coroutines.CoroutineScope

/**
 * 记忆能力的唯一组合入口。ObjectBox、空间、权限和备份继续由原 owner 持有；
 * 内置能力没有 ToolPkg 卸载语义，用户档案工具仍独立属于 user.md owner。
 */
object MemoryLibraryPlugin : NativeCapabilityPlugin {
    override val id = "builtin.memory.library"
    const val TOOLBOX_ENTRY_ID = "toolbox.memory_library"
    private var scheduler: MemoryAutoSaveScheduler? = null

    override fun register() = Unit

    override fun toolboxEntries(context: Context): List<NativeCapabilityToolboxEntry> = listOf(
        NativeCapabilityToolboxEntry(
            entryId = TOOLBOX_ENTRY_ID,
            routeId = "native.memory_base",
            title = context.getString(R.string.nav_memory_base),
            description = context.getString(R.string.memory_library_plugin_description),
            icon = NavItem.MemoryBase.icon,
            category = "ai",
            order = 20,
        )
    )

    @Synchronized
    override fun onApplicationReady(context: Context, scope: CoroutineScope) {
        // 沿用首帧后初始化阶段和 Application scope，不在注册入口或首次查询时启动轮询。
        if (scheduler == null) {
            scheduler = MemoryAutoSaveScheduler(context.applicationContext, scope).also { it.start() }
        }
    }

    override fun registerTools(handler: AIToolHandler, context: Context) {
        for (name in MemoryToolPrompts.english.byName.keys) {
            handler.registerSuspendTool(
                name = name,
                descriptionGenerator = { tool -> MemoryToolPresentation.describe(context, tool) },
                executor = { tool -> ToolGetter.getMemoryQueryToolExecutor(context).invokeSuspend(tool) },
            )
        }
    }
}
