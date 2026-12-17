package com.kiyori.data.preferences

private val RETIRED_AUTOMATION_TOOL_IDS = setOf(
    "toolbox.auto_glm_tool",
    "toolbox.auto_glm_one_click",
)

internal fun mergeToolboxEntryPreferences(value: ToolboxDisplayPreferences) =
    mergeImageEditorToolPreferences(mergeAutomationToolPreferences(mergeBilibiliToolPreferences(value)))

/**
 * 手机自动化工具箱入口已彻底退役并收敛至 AI 对话。
 * 清理历史偏好中的退役 ID，保留用户其余自定义收藏、抽屉快捷、分组、排序与配色，确保重复导入幂等。
 */
internal fun mergeAutomationToolPreferences(value: ToolboxDisplayPreferences): ToolboxDisplayPreferences {
    fun filterIds(list: List<String>) = list.filterNot { it in RETIRED_AUTOMATION_TOOL_IDS }.distinct()
    fun filterMap(values: Map<String, String>): Map<String, String> =
        values.filterKeys { it !in RETIRED_AUTOMATION_TOOL_IDS }
    return value.copy(
        favorites = filterIds(value.favorites),
        aiDrawerShortcuts = filterIds(value.aiDrawerShortcuts),
        categoryOrders = value.categoryOrders.mapValues { filterIds(it.value) },
        colors = filterMap(value.colors),
        layout = value.layout.copy(assignments = filterMap(value.layout.assignments)),
    )
}
