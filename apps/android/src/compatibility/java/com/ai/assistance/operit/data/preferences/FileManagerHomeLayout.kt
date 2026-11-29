package com.ai.assistance.operit.data.preferences

import kotlinx.serialization.Serializable

@Serializable
data class FileManagerHomeLayout(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet()) {
    fun ordered(ids: List<String>): List<String> = (order.filter { it in ids } + ids).distinct()
    fun visible(ids: List<String>, limit: Int = Int.MAX_VALUE): List<String> =
        ordered(ids).filterNot { it in hidden }.take(limit)

    fun move(ids: List<String>, id: String, offset: Int): FileManagerHomeLayout {
        val result = ordered(ids).toMutableList()
        val from = result.indexOf(id)
        if (from < 0) return this
        val to = (from + offset).coerceIn(0, result.lastIndex)
        result.add(to, result.removeAt(from))
        return copy(order = result)
    }

    /** 首页长按排序在可见条目之间移动，跳过中间的隐藏项，确保每次前移/后移/置顶/置底立即可见。 */
    fun moveVisible(ids: List<String>, id: String, offset: Int): FileManagerHomeLayout {
        val full = ordered(ids)
        val visibleIds = full.filterNot { it in hidden }
        val from = visibleIds.indexOf(id)
        if (from < 0 || offset == 0) return this
        val to = (from + offset).coerceIn(0, visibleIds.lastIndex)
        if (from == to) return this
        val reorderedVisible = visibleIds.toMutableList().apply { add(to, removeAt(from)) }
        return mergeVisibleOrder(full, reorderedVisible)
    }

    /** 首页长按置顶/置底：仅重排可见条目，不改变隐藏条目的相对位置。 */
    fun moveVisibleToEdge(ids: List<String>, id: String, first: Boolean): FileManagerHomeLayout {
        val full = ordered(ids)
        val visibleIds = full.filterNot { it in hidden }
        val from = visibleIds.indexOf(id)
        if (from < 0) return this
        val target = if (first) 0 else visibleIds.lastIndex
        if (from == target) return this
        val reorderedVisible = visibleIds.toMutableList().apply { add(target, removeAt(from)) }
        return mergeVisibleOrder(full, reorderedVisible)
    }

    private fun mergeVisibleOrder(full: List<String>, reorderedVisible: List<String>): FileManagerHomeLayout {
        val visibleIterator = reorderedVisible.iterator()
        val merged = full.map { itemId ->
            if (itemId in hidden) itemId else visibleIterator.next()
        }
        return copy(order = merged)
    }

    /** 按身份而非 LazyColumn 索引移动，提示行/添加按钮不属于排序数据。 */
    fun moveTo(ids: List<String>, id: String, target: String): FileManagerHomeLayout {
        val ordered = ordered(ids)
        val from = ordered.indexOf(id)
        val to = ordered.indexOf(target)
        if (from < 0 || to < 0 || from == to) return this
        return move(ids, id, to - from)
    }

    /** 松手提交排序只覆盖 order，期间入口变化时去除失效身份并保留新入口。 */
    fun withOrder(ids: List<String>, draft: List<String>): FileManagerHomeLayout =
        copy(order = (draft.filter { it in ids } + ordered(ids)).distinct())
}

/** 稳定身份与目标分离；改名/排序不影响入口指向。目录和应用不执行任意 URI 或 shell 命令。 */
@Serializable
data class FileManagerHomeShortcut(val id: String, val title: String, val target: String, val application: Boolean = false,
    val directories: List<String> = emptyList())

fun FileManagerSettings.homeLayout(group: String): FileManagerHomeLayout = homeLayouts[group] ?: FileManagerHomeLayout()

fun FileManagerSettings.withHomeLayout(group: String, transform: (FileManagerHomeLayout) -> FileManagerHomeLayout): FileManagerSettings =
    copy(homeLayouts = homeLayouts + (group to transform(homeLayout(group))))

fun fileHomeColorKey(group: String, id: String): String = "$group:$id"

fun FileManagerSettings.homeItemColor(group: String, id: String): String? = homeColors[fileHomeColorKey(group, id)]

fun FileManagerSettings.withHomeItemColor(group: String, id: String, colorName: String?): FileManagerSettings {
    val key = fileHomeColorKey(group, id)
    return copy(homeColors = if (colorName.isNullOrBlank()) homeColors - key else homeColors + (key to colorName))
}

fun FileManagerSettings.clearHomeGroupColors(group: String): FileManagerSettings {
    val prefix = "$group:"
    return copy(homeColors = homeColors.filterKeys { !it.startsWith(prefix) })
}
