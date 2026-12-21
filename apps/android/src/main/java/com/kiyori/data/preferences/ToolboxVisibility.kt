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
