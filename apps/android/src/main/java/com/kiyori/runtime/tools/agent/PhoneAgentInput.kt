package com.kiyori.runtime.tools.agent

/** 与脚本包一致：省略使用默认值，显式无效值必须拒绝，不能悄悄改成20步。 */
internal fun parsePhoneAgentMaxSteps(raw: String?): Int {
    if (raw == null) return 20
    val value = raw.trim()
    require(value.matches(Regex("[0-9]+"))) { "max_steps must be a positive integer" }
    return requireNotNull(value.toIntOrNull()?.takeIf { it > 0 }) { "max_steps must be a positive integer" }
}
