package com.kiyori.feature.toolbox

/** 可见槽位按新顺序填回；停用扩展占据的隐藏槽位不被擦除，新工具追加。 */
internal fun mergeToolboxVisibleOrder(stored: List<String>, visible: List<String>): List<String> {
    val pending = ArrayDeque(visible.distinct())
    val visibleIds = visible.toSet()
    return buildList {
        stored.distinct().forEach { id -> add(if (id in visibleIds) pending.removeFirst() else id) }
        addAll(pending)
    }
}

/** 常用和快捷入口是显式成员列表。其他页面可能在拖动期间移除成员，不能把它补回。 */
internal fun reorderToolboxMembers(stored: List<String>, requested: List<String>): List<String> {
    val members = stored.toSet()
    return mergeToolboxVisibleOrder(stored, requested.filter { it in members })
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
