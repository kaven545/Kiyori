package com.kiyori.feature.toolbox

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.ui.graphics.vector.ImageVector
import com.ai.assistance.operit.data.preferences.defaultToolboxGroups
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.navigation.NavigationSurface
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import java.util.Locale

internal const val DOCUMENT_TOOL_ID = "kiyori.document_workbench"
internal const val MUSIC_TOOL_ID = "kiyori.music"
internal const val TOOLBOX_FAVORITES_GROUP = "favorites"

internal enum class ToolboxCategory {
    CONTENT, TEXT, AI, DEVELOPMENT, DEVICE, EXTENSION;
    val title: String get() = defaultToolboxGroups.first { it.id == name }.title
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
    "toolbox.memory_library" to ToolPresentation("记忆库", ToolboxCategory.AI, "记忆 日记 知识 文档 关系图谱 memory diary knowledge"),
    "toolbox.anime" to ToolPresentation("番剧", ToolboxCategory.CONTENT, "Kazumi 动漫 番组 推荐 时间表 追番 规则 搜索 历史"),
    "toolbox.bilibili" to ToolPresentation("哔哩哔哩", ToolboxCategory.CONTENT, "哔哩番剧 哔哩视频 B站 bilibili bilibilias bangumi 推荐 热门 动漫 国创 番剧 影视 电影 电视剧 纪录片 综艺 我的 搜索 点赞 投币 收藏 历史 追番 追剧 稍后再看 投稿 视频 音频 字幕 下载"),
    "toolbox.text_to_speech" to ToolPresentation("文本转语音", ToolboxCategory.TEXT, "朗读 TTS"),
    "toolbox.speech_to_text" to ToolPresentation("语音转文字", ToolboxCategory.TEXT, "转录 听写 STT"),
    "toolbox.ffmpeg_toolbox" to ToolPresentation("音视频处理", ToolboxCategory.CONTENT, "FFmpeg 视频转换 音频转换 剪辑"),
    "toolbox.html_packager" to ToolPresentation("网页打包", ToolboxCategory.DEVELOPMENT, "HTML 网页 Android Windows 应用 导出"),
    "toolbox.default_assistant_guide" to ToolPresentation("默认助手", ToolboxCategory.DEVICE, "默认助手设置 系统 语音 手势"),
    "toolbox.token_config" to ToolPresentation("模型服务商", ToolboxCategory.AI, "API 密钥 获取密钥 模型配置 用量 充值 官网"),
    "toolbox.auto_glm_one_click" to ToolPresentation("AutoGLM 配置", ToolboxCategory.AI, "手机自动化"),
    "toolbox.auto_glm_tool" to ToolPresentation("AutoGLM 执行", ToolboxCategory.AI, "手机自动化"),
    "toolbox.terminal" to ToolPresentation("命令终端", ToolboxCategory.DEVELOPMENT, "Linux Ubuntu"),
    "toolbox.shell_executor" to ToolPresentation("命令执行器", ToolboxCategory.DEVELOPMENT, "Shell"),
    "toolbox.ui_debugger" to ToolPresentation("界面调试", ToolboxCategory.DEVELOPMENT, "UI 控件"),
    "toolbox.logcat" to ToolPresentation("应用日志", ToolboxCategory.DEVELOPMENT, "Logcat 日志查看 导出 清理"),
    "toolbox.runtime_performance" to ToolPresentation("性能诊断", ToolboxCategory.DEVELOPMENT, "CPU 内存 流量 性能"),
    "toolbox.sql_viewer" to ToolPresentation("数据库工具", ToolboxCategory.DEVELOPMENT, "SQL SQLite"),
    "toolbox.tool_tester" to ToolPresentation("工具测试", ToolboxCategory.DEVELOPMENT),
    "toolbox.app_permissions" to ToolPresentation("应用权限管理", ToolboxCategory.DEVICE),
    "toolbox.process_limit_remover" to ToolPresentation("幻象进程限制", ToolboxCategory.DEVICE),
)

/** 注册目录是可用工具的唯一来源；文档入口委托 Shell 现有 Workspace，不构造第二条运行时路由。 */
internal fun buildToolboxCatalog(entries: List<NavigationEntrySpec>): List<ToolboxItem> =
    listOf(ToolboxItem(DOCUMENT_TOOL_ID, "文档", "办公预览、文本编辑与阅读", Icons.Outlined.Description,
        ToolboxCategory.CONTENT, keywords = "Word Excel PPT PDF Markdown 电子书 文档工作台"),
        ToolboxItem(MUSIC_TOOL_ID, "音乐", "本地音乐、直链播放与队列", Icons.Outlined.MusicNote,
            ToolboxCategory.CONTENT, keywords = "音乐播放器 播放 音频 music")) +
        entries.filter { it.surface == NavigationSurface.TOOLBOX && it.entryId !in setOf(DOCUMENT_TOOL_ID, MUSIC_TOOL_ID) }
            .distinctBy { it.entryId }.map { entry ->
                val presentation = presentations[entry.entryId]
                ToolboxItem(entry.entryId, presentation?.title ?: entry.title, entry.description.orEmpty(), entry.icon,
                    presentation?.category ?: declaredToolboxCategory(entry.category), entry, presentation?.keywords.orEmpty())
            }

/** 仅接受明确的用途声明；未知标签不猜测归属，也不自动创建用户分组。 */
internal fun declaredToolboxCategory(category: String): ToolboxCategory = when (category.trim().lowercase(Locale.ROOT)) {
    "content", "内容处理", "影音阅读" -> ToolboxCategory.CONTENT
    "text", "文本处理" -> ToolboxCategory.TEXT
    "ai", "ai 助手" -> ToolboxCategory.AI
    "development", "开发调试" -> ToolboxCategory.DEVELOPMENT
    "device", "设备管理" -> ToolboxCategory.DEVICE
    else -> ToolboxCategory.EXTENSION
}

internal fun orderedToolboxFavorites(items: List<ToolboxItem>, ids: List<String>): List<ToolboxItem> {
    val byId = items.associateBy { it.id }
    return ids.distinct().mapNotNull(byId::get)
}

internal fun toolboxGroupId(tool: ToolboxItem, preferences: ToolboxDisplayPreferences): String =
    preferences.layout.assignments[tool.id] ?: tool.category.name

internal fun orderedToolboxGroup(items: List<ToolboxItem>, group: String, preferences: ToolboxDisplayPreferences,
    ids: List<String> = preferences.categoryOrders[group].orEmpty()): List<ToolboxItem> {
    val available = items.filter { toolboxGroupId(it, preferences) == group }
    val ordered = orderedToolboxFavorites(available, ids)
    val known = ids.toSet()
    return ordered + available.filter { it.id !in known }
}

internal fun searchToolboxItems(items: List<ToolboxItem>, preferences: ToolboxDisplayPreferences, query: String): List<ToolboxItem> =
    preferences.layout.orderedGroups().flatMap { orderedToolboxGroup(items, it.id, preferences) }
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
