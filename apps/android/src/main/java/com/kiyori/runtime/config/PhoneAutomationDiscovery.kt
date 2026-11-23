package com.kiyori.runtime.config

/** 只合并可发现入口，不改变启用状态或既有工作流调用。白名单不允许统一包时仍显示兼容包。 */
internal fun phoneAutomationDiscoveryPackages(names: List<String>, allowed: Set<String>? = null): List<String> {
    val visible = names.filter { allowed == null || it in allowed }
    return if ("automatic_ui_base" in visible) visible.filterNot { it == "automatic_ui_subagent" } else visible
}
