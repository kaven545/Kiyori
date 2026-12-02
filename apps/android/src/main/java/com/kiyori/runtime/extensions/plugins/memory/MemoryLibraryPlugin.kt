package com.kiyori.runtime.extensions.plugins.memory

import android.content.Context
import com.ai.assistance.operit.R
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
        fun s(resId: Int, vararg args: Any): String = context.getString(resId, *args)
        // 注册记忆库查询工具
        handler.registerSuspendTool(
                name = "query_memory",
                descriptionGenerator = { tool ->
                    val query = tool.parameters.find { it.name == "query" }?.value ?: ""
                    s(R.string.toolreg_query_memory_desc, query)
                },
                executor = { tool ->
                    val problemLibraryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                    problemLibraryTool.invokeSuspend(tool)
                }
        )

        // 注册根据标题获取单个记忆工具
        handler.registerSuspendTool(
                name = "get_memory_by_title",
                descriptionGenerator = { tool ->
                    val title = tool.parameters.find { it.name == "title" }?.value ?: ""
                    s(R.string.toolreg_get_memory_by_title_desc, title)
                },
                executor = { tool ->
                    val memoryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                    memoryTool.invokeSuspend(tool)
                }
        )

        // 注册创建记忆工具
        handler.registerSuspendTool(
                name = "create_memory",
                descriptionGenerator = { tool ->
                    val title = tool.parameters.find { it.name == "title" }?.value ?: ""
                    s(R.string.toolreg_create_memory_desc, title)
                },
                executor = { tool ->
                    val memoryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                    memoryTool.invokeSuspend(tool)
                }
        )

        // 注册更新记忆工具
        handler.registerSuspendTool(
                name = "update_memory",
                descriptionGenerator = { tool ->
                    val oldTitle = tool.parameters.find { it.name == "old_title" }?.value ?: ""
                    val newTitle = tool.parameters.find { it.name == "new_title" }?.value ?: oldTitle
                    s(R.string.toolreg_update_memory_desc, oldTitle, newTitle)
                },
                executor = { tool ->
                    val memoryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                    memoryTool.invokeSuspend(tool)
                }
        )

        // 注册删除记忆工具
        handler.registerSuspendTool(
                name = "delete_memory",
                descriptionGenerator = { tool ->
                    val title = tool.parameters.find { it.name == "title" }?.value ?: ""
                    s(R.string.toolreg_delete_memory_desc, title)
                },
                executor = { tool ->
                    val memoryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                    memoryTool.invokeSuspend(tool)
                }
        )

        // 日记续写只追加一节，和 update_memory 的“覆盖正文”是不同的写入语义，因此单独注册。
        handler.registerSuspendTool(
            name = "append_diary",
            descriptionGenerator = { tool ->
                s(
                    R.string.toolreg_append_diary_desc,
                    tool.parameters.find { it.name == "title" }?.value
                        ?: tool.parameters.find { it.name == "uuid" }?.value
                        ?: ""
                )
            },
            executor = { tool -> ToolGetter.getMemoryQueryToolExecutor(context).invokeSuspend(tool) },
        )

        handler.registerSuspendTool(
            name = "memory_folders",
            descriptionGenerator = { tool -> s(R.string.toolreg_memory_folders_desc, tool.parameters.find { it.name == "action" }?.value ?: "list") },
            executor = { tool -> ToolGetter.getMemoryQueryToolExecutor(context).invokeSuspend(tool) },
        )

        // 注册批量移动记忆工具
        handler.registerSuspendTool(
                name = "move_memory",
                descriptionGenerator = { tool ->
                    val sourceFolder = tool.parameters.find { it.name == "source_folder_path" }?.value
                    val targetFolder = tool.parameters.find { it.name == "target_folder_path" }?.value ?: ""
                    val titles = tool.parameters.find { it.name == "titles" }?.value
                    when {
                        !titles.isNullOrBlank() && !sourceFolder.isNullOrBlank() ->
                            "Move selected memories from '$sourceFolder' to '$targetFolder'"
                        !titles.isNullOrBlank() ->
                            "Move selected memories to '$targetFolder'"
                        !sourceFolder.isNullOrBlank() ->
                            "Move memories from '$sourceFolder' to '$targetFolder'"
                        else -> "Move memories to '$targetFolder'"
                    }
                },
                executor = { tool ->
                    val memoryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                    memoryTool.invokeSuspend(tool)
                }
        )

        // 注册链接记忆工具
        handler.registerSuspendTool(
                name = "link_memories",
                descriptionGenerator = { tool ->
                    val sourceTitle = tool.parameters.find { it.name == "source_title" }?.value ?: ""
                    val targetTitle = tool.parameters.find { it.name == "target_title" }?.value ?: ""
                    val linkType = tool.parameters.find { it.name == "link_type" }?.value ?: "related"
                    s(R.string.toolreg_link_memories_desc, sourceTitle, targetTitle, linkType)
                },
                executor = { tool ->
                    val memoryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                    memoryTool.invokeSuspend(tool)
                }
        )

        // 注册查询记忆链接工具
        handler.registerSuspendTool(
                name = "query_memory_links",
                descriptionGenerator = { tool ->
                    val linkId = tool.parameters.find { it.name == "link_id" }?.value
                    val sourceTitle = tool.parameters.find { it.name == "source_title" }?.value
                    val targetTitle = tool.parameters.find { it.name == "target_title" }?.value
                    val linkType = tool.parameters.find { it.name == "link_type" }?.value
                    val locator = when {
                        !linkId.isNullOrBlank() -> "link_id=$linkId"
                        !sourceTitle.isNullOrBlank() || !targetTitle.isNullOrBlank() -> "${sourceTitle ?: "*"} -> ${targetTitle ?: "*"}"
                        else -> "all links"
                    }
                    "Query memory links: $locator${if (!linkType.isNullOrBlank()) ", type=$linkType" else ""}"
                },
                executor = { tool ->
                    val memoryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                    memoryTool.invokeSuspend(tool)
                }
        )

        // 注册更新记忆链接工具
        handler.registerSuspendTool(
                name = "update_memory_link",
                descriptionGenerator = { tool ->
                    val linkId = tool.parameters.find { it.name == "link_id" }?.value
                    val sourceTitle = tool.parameters.find { it.name == "source_title" }?.value
                    val targetTitle = tool.parameters.find { it.name == "target_title" }?.value
                    val locator = when {
                        !linkId.isNullOrBlank() -> "link_id=$linkId"
                        !sourceTitle.isNullOrBlank() && !targetTitle.isNullOrBlank() -> "$sourceTitle -> $targetTitle"
                        else -> "unknown link"
                    }
                    "Update memory link: $locator"
                },
                executor = { tool ->
                    val memoryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                    memoryTool.invokeSuspend(tool)
                }
        )

        // 注册删除记忆链接工具
        handler.registerSuspendTool(
                name = "delete_memory_link",
                descriptionGenerator = { tool ->
                    val linkId = tool.parameters.find { it.name == "link_id" }?.value
                    val sourceTitle = tool.parameters.find { it.name == "source_title" }?.value
                    val targetTitle = tool.parameters.find { it.name == "target_title" }?.value
                    val locator = when {
                        !linkId.isNullOrBlank() -> "link_id=$linkId"
                        !sourceTitle.isNullOrBlank() && !targetTitle.isNullOrBlank() -> "$sourceTitle -> $targetTitle"
                        else -> "unknown link"
                    }
                    "Delete memory link: $locator"
                },
                executor = { tool ->
                    val memoryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                    memoryTool.invokeSuspend(tool)
                }
        )
    }
}
