package com.kiyori.data.preferences

/** 更名保留稳定 ID、常用、颜色与快捷项；只迁移旧 AI 归属，保留用户的自定义分组。 */
internal fun migrateToolboxImageGroup(value: ToolboxDisplayPreferences): ToolboxDisplayPreferences {
    val id = "toolbox.anima_local_generation"
    val assigned = value.layout.assignments[id]
    if (assigned != null && assigned != "AI") return value
    if (assigned == null && id !in value.categoryOrders["AI"].orEmpty()) return value
    val orders = value.categoryOrders.mapValues { (_, ids) -> ids.filter { it != id } }
    return value.copy(layout = value.layout.copy(assignments = value.layout.assignments + (id to "IMAGE")),
        categoryOrders = orders + ("IMAGE" to (listOf(id) + orders["IMAGE"].orEmpty()).distinct()))
}
