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
}

/** 稳定身份与目标分离；改名/排序不影响入口指向。目录和应用不执行任意 URI 或 shell 命令。 */
@Serializable
data class FileManagerHomeShortcut(val id: String, val title: String, val target: String, val application: Boolean = false)

fun FileManagerSettings.homeLayout(group: String): FileManagerHomeLayout = homeLayouts[group] ?: FileManagerHomeLayout()

fun FileManagerSettings.withHomeLayout(group: String, transform: (FileManagerHomeLayout) -> FileManagerHomeLayout): FileManagerSettings =
    copy(homeLayouts = homeLayouts + (group to transform(homeLayout(group))))
