package com.ai.assistance.operit.data.preferences

import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.Serializable

internal const val TOOLBOX_UNGROUPED = "EXTENSION" // 保留旧分组 ID，旧顺序和折叠直接兼容。

@Serializable
internal data class ToolboxGroup(val id: String, val title: String)

internal val defaultToolboxGroups = listOf(
    ToolboxGroup("CONTENT", "影音阅读"), ToolboxGroup("TEXT", "文本处理"),
    ToolboxGroup("IMAGE", "图片处理"), ToolboxGroup("AI", "AI 助手"),
    ToolboxGroup("DEVELOPMENT", "开发调试"), ToolboxGroup("DEVICE", "设备管理"),
    ToolboxGroup(TOOLBOX_UNGROUPED, "未分组"),
)

@Serializable
internal data class ToolboxLayout(
    val version: Int = 1,
    val groups: List<ToolboxGroup> = emptyList(),
    val order: List<String> = emptyList(),
    val assignments: Map<String, String> = emptyMap(),
) {
    fun orderedGroups(): List<ToolboxGroup> {
        val all = defaultToolboxGroups + groups
        val byId = all.associateBy { it.id }
        // 旧布局可能保存完整系统顺序；新图片组插在文本之后，而非落到末尾。
        val effective = order.toMutableList()
        if (effective.isNotEmpty() && "IMAGE" !in effective) {
            // 旧顺序也允许只保存部分分组，先补全锚点再插入，避免图片组跑到文本前面。
            effective.addAll(all.filter { it.id !in effective && it.id != "IMAGE" }.map { it.id })
            val text = effective.indexOf("TEXT")
            val ai = effective.indexOf("AI")
            effective.add(if (text >= 0) text + 1 else if (ai >= 0) ai else effective.size, "IMAGE")
        }
        return effective.mapNotNull(byId::get) + all.filter { it.id !in effective }
    }

    fun validated(): ToolboxLayout = apply {
        require(version == 1) { "不支持的工具箱布局版本" }
        require(groups.all { it.id.startsWith("custom:") && it.id.length > 7 })
        require(groups.map { it.id }.distinct().size == groups.size)
        // 新系统分组可能与旧自定义名称相同；恢复按稳定ID保留，不把合法旧布局判损坏。
        groups.forEach { require(toolboxGroupNameError(it.title, groups.filter { group -> group.id != it.id }, includeBuiltIns = false) == null) }
        val ids = (defaultToolboxGroups + groups).map { it.id }.toSet()
        require(order.distinct().size == order.size && order.all { it in ids })
        require(assignments.all { (tool, group) -> tool.isNotBlank() && group in ids })
    }
}

internal fun normalizeToolboxGroupName(name: String): String = name.trim().replace(Regex("\\s+"), " ")

internal fun toolboxGroupNameError(name: String, groups: List<ToolboxGroup>, includeBuiltIns: Boolean = true): String? {
    val normalized = normalizeToolboxGroupName(name)
    fun key(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    return when {
        normalized.isEmpty() -> "请输入分组名称"
        normalized.length > 40 -> "分组名称不能超过 40 个字符"
        normalized.any { it.isISOControl() } -> "分组名称不能包含控制字符"
        (groups + if (includeBuiltIns) defaultToolboxGroups + ToolboxGroup("favorites", "常用工具") else emptyList())
            .any { key(it.title) == key(normalized) } -> "已存在同名分组"
        else -> null
    }
}
