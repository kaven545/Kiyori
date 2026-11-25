package com.kiyori.data.preferences

private const val AUTOMATION = "toolbox.auto_glm_tool"
private const val CONFIGURATION = "toolbox.auto_glm_one_click"

internal fun mergeToolboxEntryPreferences(value: ToolboxDisplayPreferences) =
    mergeImageEditorToolPreferences(mergeAutomationToolPreferences(mergeBilibiliToolPreferences(value)))

/** 合并只移动工具引用；新入口的显式偏好优先，其余停用工具配置仍保留。 */
internal fun mergeAutomationToolPreferences(value: ToolboxDisplayPreferences): ToolboxDisplayPreferences {
    fun ids(list: List<String>) = list.map { if (it == CONFIGURATION) AUTOMATION else it }.distinct()
    fun map(values: Map<String, String>): Map<String, String> {
        val selected = values[AUTOMATION] ?: values[CONFIGURATION]
        return (values - CONFIGURATION) + if (selected == null) emptyMap() else mapOf(AUTOMATION to selected)
    }
    return value.copy(favorites = ids(value.favorites), aiDrawerShortcuts = ids(value.aiDrawerShortcuts),
        categoryOrders = value.categoryOrders.mapValues { ids(it.value) }, colors = map(value.colors),
        layout = value.layout.copy(assignments = map(value.layout.assignments)))
}
