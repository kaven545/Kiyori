package com.ai.assistance.operit.ui.features.toolbox

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.ui.graphics.vector.ImageVector
import com.ai.assistance.operit.ui.main.navigation.NavigationEntrySpec
import com.ai.assistance.operit.ui.main.navigation.NavigationSurface

internal const val DOCUMENT_TOOL_ID = "kiyori.document_workbench"
internal const val TOOLBOX_FAVORITES_GROUP = "favorites"

internal enum class ToolboxCategory(val title: String) {
    CONTENT("内容处理"), AI("AI 助手"), DEVELOPMENT("开发调试"), DEVICE("设备管理"), EXTENSION("扩展工具")
}

internal data class ToolboxItem(
    val id: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val category: ToolboxCategory,
    val entry: NavigationEntrySpec? = null,
    val keywords: String = "",
) {
    fun matches(query: String): Boolean = query.trim().split(Regex("\\s+")).all { word ->
        listOf(title, description, keywords, entry?.title.orEmpty()).any { it.contains(word, ignoreCase = true) }
    }
}

private data class ToolPresentation(val title: String, val category: ToolboxCategory, val keywords: String = "")
private val presentations = mapOf(
    "toolbox.text_to_speech" to ToolPresentation("文本转语音", ToolboxCategory.CONTENT, "朗读 TTS"),
    "toolbox.speech_to_text" to ToolPresentation("语音转文字", ToolboxCategory.CONTENT, "转录 听写 STT"),
    "toolbox.ffmpeg_toolbox" to ToolPresentation("音视频处理", ToolboxCategory.CONTENT, "FFmpeg 视频转换 音频转换 剪辑"),
    "toolbox.html_packager" to ToolPresentation("HTML 打包", ToolboxCategory.CONTENT, "网页"),
    "toolbox.default_assistant_guide" to ToolPresentation("默认助手设置", ToolboxCategory.AI),
    "toolbox.token_config" to ToolPresentation("API 密钥", ToolboxCategory.AI, "获取密钥 模型配置"),
    "toolbox.auto_glm_one_click" to ToolPresentation("AutoGLM 配置", ToolboxCategory.AI, "手机自动化"),
    "toolbox.auto_glm_tool" to ToolPresentation("AutoGLM 执行", ToolboxCategory.AI, "手机自动化"),
    "toolbox.terminal" to ToolPresentation("命令终端", ToolboxCategory.DEVELOPMENT, "Linux Ubuntu"),
    "toolbox.shell_executor" to ToolPresentation("命令执行器", ToolboxCategory.DEVELOPMENT, "Shell"),
    "toolbox.ui_debugger" to ToolPresentation("界面调试", ToolboxCategory.DEVELOPMENT, "UI 控件"),
    "toolbox.logcat" to ToolPresentation("日志查看", ToolboxCategory.DEVELOPMENT, "Logcat"),
    "toolbox.runtime_performance" to ToolPresentation("性能诊断", ToolboxCategory.DEVELOPMENT, "CPU 内存 流量 性能"),
    "toolbox.sql_viewer" to ToolPresentation("数据库工具", ToolboxCategory.DEVELOPMENT, "SQL SQLite"),
    "toolbox.tool_tester" to ToolPresentation("工具测试", ToolboxCategory.DEVELOPMENT),
    "toolbox.app_permissions" to ToolPresentation("应用权限管理", ToolboxCategory.DEVICE),
    "toolbox.process_limit_remover" to ToolPresentation("幻象进程限制", ToolboxCategory.DEVICE),
)

/** 注册目录是可用工具的唯一来源；文档入口委托 Shell 现有 Workspace，不构造第二条运行时路由。 */
internal fun buildToolboxCatalog(entries: List<NavigationEntrySpec>): List<ToolboxItem> =
    listOf(ToolboxItem(DOCUMENT_TOOL_ID, "文档工作台", "办公预览、文本编辑与阅读", Icons.Outlined.Description,
        ToolboxCategory.CONTENT, keywords = "Word Excel PPT PDF Markdown 电子书 文档")) +
        entries.filter { it.surface == NavigationSurface.TOOLBOX && it.entryId != DOCUMENT_TOOL_ID }
            .distinctBy { it.entryId }.map { entry ->
                val presentation = presentations[entry.entryId]
                ToolboxItem(entry.entryId, presentation?.title ?: entry.title, entry.description.orEmpty(), entry.icon,
                    presentation?.category ?: ToolboxCategory.EXTENSION, entry, presentation?.keywords.orEmpty())
            }

internal fun orderedToolboxFavorites(items: List<ToolboxItem>, ids: List<String>): List<ToolboxItem> {
    val byId = items.associateBy { it.id }
    return ids.distinct().mapNotNull(byId::get)
}

internal fun orderedToolboxCategory(items: List<ToolboxItem>, category: ToolboxCategory, ids: List<String>): List<ToolboxItem> {
    val available = items.filter { it.category == category }
    val ordered = orderedToolboxFavorites(available, ids)
    val known = ids.toSet()
    return ordered + available.filter { it.id !in known }
}

internal fun searchToolboxItems(items: List<ToolboxItem>, categoryOrders: Map<String, List<String>>, query: String): List<ToolboxItem> =
    ToolboxCategory.entries.flatMap { orderedToolboxCategory(items, it, categoryOrders[it.name].orEmpty()) }
        .filter { it.matches(query) }

/** 可见槽位按新顺序填回；停用扩展占据的隐藏槽位不被擦除，新工具追加。 */
internal fun mergeToolboxVisibleOrder(stored: List<String>, visible: List<String>): List<String> {
    val pending = ArrayDeque(visible.distinct())
    val visibleIds = visible.toSet()
    return buildList {
        stored.distinct().forEach { id -> add(if (id in visibleIds) pending.removeFirst() else id) }
        addAll(pending)
    }
}

/** 拖拽目标以稳定 ID 解析，避免列表插入说明行或扩展更新后使用过期下标。 */
internal fun moveToolboxItem(ids: List<String>, from: String, to: String): List<String> {
    val result = ids.distinct().toMutableList()
    val source = result.indexOf(from)
    val target = result.indexOf(to)
    if (source >= 0 && target >= 0) result.add(target, result.removeAt(source))
    return result
}

internal enum class ToolboxMove { FIRST, LAST, PREVIOUS, NEXT }

internal fun moveToolboxItem(ids: List<String>, id: String, move: ToolboxMove): List<String> {
    val unique = ids.distinct()
    val index = unique.indexOf(id)
    if (index < 0) return unique
    val target = when (move) {
        ToolboxMove.FIRST -> 0
        ToolboxMove.LAST -> unique.lastIndex
        ToolboxMove.PREVIOUS -> (index - 1).coerceAtLeast(0)
        ToolboxMove.NEXT -> (index + 1).coerceAtMost(unique.lastIndex)
    }
    return moveToolboxItem(unique, id, unique[target])
}

/** 分类互斥，常用是跨分类子集。先满足可无重复的常用，再为各分类分配未用色。 */
internal fun buildToolboxPaletteAssignments(
    items: List<ToolboxItem>, favoriteIds: List<String>, seed: Int, paletteSize: Int,
): Map<String, Int> {
    require(paletteSize > 0)
    val assignments = mutableMapOf<String, Int>()
    fun assign(group: String, ids: List<String>) {
        // 与显示顺序解耦：拖拽、快捷排序和注册表次序变化都不会使工具换色。
        val orderedIds = ids.distinct().sorted()
        val palette = (0 until paletteSize).shuffled(kotlin.random.Random(seed.toLong() xor group.hashCode().toLong()))
        val uses = IntArray(paletteSize)
        orderedIds.mapNotNull(assignments::get).forEach { uses[it]++ }
        orderedIds.filter { it !in assignments }.forEach { id ->
            val color = palette.minBy { uses[it] }
            assignments[id] = color
            uses[color]++
        }
    }
    val allIds = items.map { it.id }.distinct()
    if (allIds.size <= paletteSize) {
        assign("all", allIds)
    } else {
        val favorites = orderedToolboxFavorites(items, favoriteIds).map { it.id }
        if (favorites.size <= paletteSize) assign(TOOLBOX_FAVORITES_GROUP, favorites)
        ToolboxCategory.entries.forEach { category ->
            assign(category.name, items.filter { it.category == category }.map { it.id })
        }
    }
    return assignments
}
