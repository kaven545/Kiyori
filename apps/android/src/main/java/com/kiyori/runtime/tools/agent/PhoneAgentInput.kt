package com.kiyori.runtime.tools.agent

/** 仅省略时计算默认预算，显式无效值必须拒绝。 */
internal fun parsePhoneAgentMaxSteps(raw: String?, goal: String = ""): Int {
    // Keep the ordinary navigation/verification budget for explicit one-key-at-a-time tasks.
    if (raw == null) return 20 + (KeypadSequence.requested(goal)?.length ?: 0).coerceAtMost(40)
    val value = raw.trim()
    require(value.matches(Regex("[0-9]+"))) { "max_steps must be a positive integer" }
    return requireNotNull(value.toIntOrNull()?.takeIf { it > 0 }) { "max_steps must be a positive integer" }
}
