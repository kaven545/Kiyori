package com.kiyori.feature.settings.screens

import com.ai.assistance.operit.data.model.ChatHistory
import java.io.File

internal enum class ChatHistoryFilterMode {
    ALL,
    UNBOUND_CHARACTER,
    MISSING_CHARACTER,
    HAS_WORKSPACE,
}

internal data class ChatHistoryPartition(
    val primaryChats: List<ChatHistory>,
    val subagentCount: Int,
    val allBoundWorkspaceCanonicalPaths: Set<String>,
)

internal data class ChatSelectionSummary(
    val validSelectedIds: Set<String>,
    val visibleSelectedIds: Set<String>,
    val hiddenSelectedCount: Int,
)

/**
 * 隔离主会话与子智能体子会话：
 * - 统计与批量治理仅操作主会话（!isSubagent），保护子会话谱系不被误删或误改归属；
 * - 无绑定工作区扫描则覆盖全部会话（含子会话），确保任何子会话正在使用的目录不会被误判为无绑定目录。
 */
internal fun partitionPrimaryAndSubagentChats(
    allHistories: List<ChatHistory>,
    canonicalizePath: (String) -> String? = { raw -> runCatching { File(raw).canonicalPath }.getOrNull() },
): ChatHistoryPartition {
    val primary = ArrayList<ChatHistory>(allHistories.size)
    var subagentCount = 0
    val boundPaths = LinkedHashSet<String>()
    allHistories.forEach { history ->
        if (history.isSubagent) {
            subagentCount++
        } else {
            primary.add(history)
        }
        history.workspace?.takeIf { it.isNotBlank() }?.let { raw ->
            canonicalizePath(raw)?.let(boundPaths::add)
        }
    }
    return ChatHistoryPartition(
        primaryChats = primary,
        subagentCount = subagentCount,
        allBoundWorkspaceCanonicalPaths = boundPaths,
    )
}

internal fun isChatMissingCharacterBinding(
    history: ChatHistory,
    knownCharacterNames: Set<String>,
    knownGroupIds: Set<String>,
): Boolean {
    val groupId = history.characterGroupId?.trim()
    if (!groupId.isNullOrBlank()) {
        return groupId !in knownGroupIds
    }
    val cardName = history.characterCardName?.trim()
    return !cardName.isNullOrBlank() && cardName !in knownCharacterNames
}

internal fun isChatUnboundCharacter(history: ChatHistory): Boolean =
    history.characterGroupId.isNullOrBlank() && history.characterCardName.isNullOrBlank()

internal fun filterAndSortPrimaryChats(
    primaryChats: List<ChatHistory>,
    filterMode: ChatHistoryFilterMode,
    query: String,
    knownCharacterNames: Set<String>,
    characterGroupNameById: Map<String, String>,
): List<ChatHistory> {
    val normalizedQuery = query.trim()
    val knownGroupIds = characterGroupNameById.keys
    val filtered = primaryChats.filter { history ->
        val matchesMode = when (filterMode) {
            ChatHistoryFilterMode.ALL -> true
            ChatHistoryFilterMode.UNBOUND_CHARACTER -> isChatUnboundCharacter(history)
            ChatHistoryFilterMode.MISSING_CHARACTER ->
                isChatMissingCharacterBinding(history, knownCharacterNames, knownGroupIds)
            ChatHistoryFilterMode.HAS_WORKSPACE -> !history.workspace.isNullOrBlank()
        }
        if (!matchesMode) return@filter false
        if (normalizedQuery.isBlank()) return@filter true
        val groupName = history.characterGroupId?.let { characterGroupNameById[it] }
        history.title.contains(normalizedQuery, ignoreCase = true) ||
            (history.group?.contains(normalizedQuery, ignoreCase = true) == true) ||
            (history.characterCardName?.contains(normalizedQuery, ignoreCase = true) == true) ||
            (groupName?.contains(normalizedQuery, ignoreCase = true) == true)
    }
    return filtered.sortedWith(
        compareBy<ChatHistory> { it.characterGroupId.isNullOrBlank() }
            .thenBy { characterGroupNameById[it.characterGroupId] ?: "" }
            .thenBy { it.characterCardName.isNullOrBlank() }
            .thenBy { it.characterCardName ?: "" }
            .thenBy { it.group.isNullOrBlank() }
            .thenBy { it.group ?: "" }
            .thenByDescending { it.updatedAt },
    )
}

/**
 * 校验批量选择的稳定 ID：
 * - 自动剔除已不存在或非主会话的失效 ID；
 * - 区分「当前筛选可见的已选 ID」与「被当前筛选隐藏的已选 ID」，避免切换搜索/筛选后误操作不可见项。
 */
internal fun reconcileChatSelection(
    selectedIds: Set<String>,
    validPrimaryIds: Set<String>,
    visibleFilteredIds: Set<String>,
): ChatSelectionSummary {
    val valid = selectedIds.intersect(validPrimaryIds)
    val visible = valid.intersect(visibleFilteredIds)
    return ChatSelectionSummary(
        validSelectedIds = valid,
        visibleSelectedIds = visible,
        hiddenSelectedCount = (valid.size - visible.size).coerceAtLeast(0),
    )
}
