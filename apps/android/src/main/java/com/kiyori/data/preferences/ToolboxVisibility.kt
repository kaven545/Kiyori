package com.kiyori.data.preferences

/** 只更新当前请求命中的 ID，卸载的扩展和其他界面同时修改的无关项保持不变。 */
internal fun updatedHiddenTools(
    current: Set<String>,
    ids: Set<String>,
    visible: Boolean,
): Set<String> {
    require(ids.isNotEmpty() && ids.none(String::isBlank))
    return if (visible) current - ids else current + ids
}

/** Records the committed delta, including concurrent edits observed inside DataStore.edit. */
internal data class ToolboxVisibilityChange(val affected: Set<String>, val shown: Boolean) {
    fun undo(current: Set<String>): Set<String> =
        if (shown) current + affected else current - affected

    companion object {
        fun between(before: Set<String>, after: Set<String>, shown: Boolean) =
            ToolboxVisibilityChange(if (shown) before - after else after - before, shown)
    }
}
