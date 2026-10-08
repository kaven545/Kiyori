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
