package com.kiyori.feature.chat.components

/** 只有当前对话执行时不重复提醒，有后台活动时展示全部执行中的对话数。 */
internal fun runningConversationBadge(activeIds: Set<String>, currentId: String?): Int =
    if (activeIds.any { it != currentId }) activeIds.size else 0

/** 分页窗口边缘不代表整段对话的首尾。两段阈值之间保持上一次状态。 */
internal fun shouldCollapseChatHeader(
    offset: Int,
    limit: Int,
    hasOlder: Boolean,
    hasNewer: Boolean,
    collapsed: Boolean,
    restoreAt: Int,
    hideAt: Int,
): Boolean {
    if (limit == Int.MAX_VALUE) return collapsed
    if (limit <= 0) return false
    val distance = minOf(
        if (hasOlder) Int.MAX_VALUE else offset,
        if (hasNewer) Int.MAX_VALUE else limit - offset,
    )
    return when {
        distance <= restoreAt -> false
        distance > hideAt -> true
        else -> collapsed
    }
}
