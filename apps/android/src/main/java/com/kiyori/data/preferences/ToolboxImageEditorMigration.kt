package com.kiyori.data.preferences

internal const val IMAGE_EDITOR_TOOL_ID = "toolbox.image_editor"
internal const val LEGACY_IMAGE_STITCH_TOOL_ID = "toolbox.image_stitch"
internal const val LEGACY_IMAGE_COMPRESS_TOOL_ID = "toolbox.image_compress"
internal const val LEGACY_IMAGE_UPSCALE_TOOL_ID = "toolbox.image_upscale"

/** 固定优先级：新入口显式偏好优先，其余按 stitch -> compress -> upscale 确定性继承。 */
private val imageEditorPriorityIds = listOf(
    IMAGE_EDITOR_TOOL_ID,
    LEGACY_IMAGE_STITCH_TOOL_ID,
    LEGACY_IMAGE_COMPRESS_TOOL_ID,
    LEGACY_IMAGE_UPSCALE_TOOL_ID,
)

private val legacyImageEditorToolIds = setOf(
    LEGACY_IMAGE_STITCH_TOOL_ID,
    LEGACY_IMAGE_COMPRESS_TOOL_ID,
    LEGACY_IMAGE_UPSCALE_TOOL_ID,
)

private val allImageEditorToolIds = imageEditorPriorityIds.toSet()

/**
 * 纯函数、幂等合并旧三个图片工具（拼接/缩小/放大）到统一入口 `toolbox.image_editor`。
 * - 收藏与 AI 抽屉快捷项按原顺序映射去重；显式空列表保持为空。
 * - 颜色与分组归属采用显式新 ID 优先，其次按 stitch -> compress -> upscale 继承。
 * - 分类顺序统一并去重，同时清理非最终归属组的跨组幽灵占位。
 * - 保留用户自定义分组、分组顺序、折叠状态与展示模式。
 */
internal fun mergeImageEditorToolPreferences(value: ToolboxDisplayPreferences): ToolboxDisplayPreferences {
    val hasLegacyInFavorites = value.favorites.any { it in legacyImageEditorToolIds }
    val hasLegacyInShortcuts = value.aiDrawerShortcuts.any { it in legacyImageEditorToolIds }
    val hasLegacyInColors = value.colors.keys.any { it in legacyImageEditorToolIds }
    val hasLegacyInAssignments = value.layout.assignments.keys.any { it in legacyImageEditorToolIds }
    val finalGroup = imageEditorPriorityIds.firstNotNullOfOrNull { value.layout.assignments[it] } ?: "IMAGE"
    val hasLegacyOrGhostInOrders = value.categoryOrders.any { (groupId, ids) ->
        ids.any { it in legacyImageEditorToolIds } || (groupId != finalGroup && IMAGE_EDITOR_TOOL_ID in ids)
    }
    if (!hasLegacyInFavorites && !hasLegacyInShortcuts && !hasLegacyInColors && !hasLegacyInAssignments && !hasLegacyOrGhostInOrders) {
        return value
    }

    fun remapIds(list: List<String>): List<String> =
        list.map { if (it in legacyImageEditorToolIds) IMAGE_EDITOR_TOOL_ID else it }.distinct()

    fun mergeMap(map: Map<String, String>): Map<String, String> {
        val selected = imageEditorPriorityIds.firstNotNullOfOrNull { map[it] }
        return (map - allImageEditorToolIds) + if (selected == null) emptyMap() else mapOf(IMAGE_EDITOR_TOOL_ID to selected)
    }

    val mergedAssignments = mergeMap(value.layout.assignments)
    val resolvedGroup = mergedAssignments[IMAGE_EDITOR_TOOL_ID] ?: "IMAGE"
    val mergedOrders = value.categoryOrders.mapValues { (groupId, ids) ->
        if (groupId == resolvedGroup) {
            remapIds(ids)
        } else {
            ids.filter { it !in allImageEditorToolIds }.distinct()
        }
    }

    return value.copy(
        favorites = remapIds(value.favorites),
        aiDrawerShortcuts = remapIds(value.aiDrawerShortcuts),
        categoryOrders = mergedOrders,
        colors = mergeMap(value.colors),
        layout = value.layout.copy(assignments = mergedAssignments),
    )
}
