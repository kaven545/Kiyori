package com.kiyori.data.preferences



internal const val BILIBILI_TOOL_ID = "toolbox.bilibili"
private val biliToolIds = listOf(BILIBILI_TOOL_ID, "toolbox.bilibili_library", "toolbox.bilibili_bangumi")

/** 合并入口只变更工具引用；冲突采用新入口、旧视频、旧番剧顺序，不动用户分组本身。 */
internal fun mergeBilibiliToolPreferences(value: ToolboxDisplayPreferences): ToolboxDisplayPreferences {
    fun ids(list: List<String>) = list.map { if (it in biliToolIds) BILIBILI_TOOL_ID else it }.distinct()
    fun merge(map: Map<String, String>): Map<String, String> {
        val selected = biliToolIds.firstNotNullOfOrNull { map[it] }
        return (map - biliToolIds.toSet()) + if (selected == null) emptyMap() else mapOf(BILIBILI_TOOL_ID to selected)
    }
    return value.copy(favorites = ids(value.favorites), categoryOrders = value.categoryOrders.mapValues { ids(it.value) },
        colors = merge(value.colors), aiDrawerShortcuts = ids(value.aiDrawerShortcuts),
        layout = value.layout.copy(assignments = merge(value.layout.assignments)))
}
