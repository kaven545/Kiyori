package com.kiyori.feature.chat.components

import com.ai.assistance.operit.data.model.ChatHistory
import com.kiyori.data.model.DEFAULT_AI_HISTORY_GROUP
import com.kiyori.data.model.FLOATING_QUESTION_HISTORY_GROUP
import com.kiyori.data.model.chatHistoryDisplayGroup
import com.kiyori.data.repository.ChatGroupScope
import com.kiyori.data.repository.ChatOrderMove
import com.kiyori.data.repository.ChatPositionSnapshot
import com.kiyori.feature.chat.viewmodel.ChatHistoryDisplayMode

internal sealed interface HistoryListItem {
    data class CharacterHeader(
        val key: String,
        val name: String,
        val characterCardName: String? = null,
        val characterGroupId: String? = null,
    ) : HistoryListItem
    data class Header(
        val key: String,
        val name: String,
        val groupValue: String?,
        val scope: ChatGroupScope? = ChatGroupScope.All,
        val empty: Boolean = false,
    ) : HistoryListItem
    data class Item(val history: ChatHistory) : HistoryListItem
}

/** 分组头与实际聊天共用同一扁平序列，保证 LazyColumn 与拖拽索引一致。 */
internal fun historyFolderItems(
    histories: List<ChatHistory>,
    binding: String?,
    scope: ChatGroupScope?,
    collapsed: Set<String>,
    query: String,
): List<HistoryListItem> {
    val groups = histories.groupBy { chatHistoryDisplayGroup(it.group) }
    val names = buildList {
        val showEmptyDefaultFolder = binding == null && query.isBlank()
        if (showEmptyDefaultFolder || DEFAULT_AI_HISTORY_GROUP in groups) add(DEFAULT_AI_HISTORY_GROUP)
        // 专用来源分类按当前可见历史出现，删除最后一条或筛选无结果后不保留空文件夹。
        if (FLOATING_QUESTION_HISTORY_GROUP in groups) add(FLOATING_QUESTION_HISTORY_GROUP)
        addAll(groups.keys.filter { it != DEFAULT_AI_HISTORY_GROUP && it != FLOATING_QUESTION_HISTORY_GROUP })
    }
    return names.flatMap { name ->
        val members = groups[name].orEmpty()
        val key = historyGroupKey(binding, name)
        val header = HistoryListItem.Header(key, name, name, scope, empty = members.isEmpty())
        listOf(header) + if (isHistorySectionExpanded(key, collapsed, query)) {
            members.map { HistoryListItem.Item(it) }
        } else emptyList()
    }
}

/** 同一显示分组内重排不得顺带把旧 null 记录改写成新分组名。 */
internal fun historyGroupAfterMove(original: String?, target: String?): String? =
    if (chatHistoryDisplayGroup(original) == target) original else target

internal enum class HistoryMenuMove { BOTTOM, UP, DOWN }

/** 长度前缀区分 null、用户命名的 ungrouped 和名称中的分隔符，避免 LazyColumn 重复键。 */
internal fun historyGroupKey(binding: String?, group: String?): String {
    fun part(value: String?) = value?.let { "${it.length}:$it" } ?: "-:"
    return "group::${part(binding)}${part(group)}"
}

internal fun isHistorySectionExpanded(key: String, collapsed: Set<String>, query: String): Boolean =
    query.isNotBlank() || key !in collapsed

internal fun sameHistorySortSection(a: ChatHistory, b: ChatHistory, mode: ChatHistoryDisplayMode): Boolean {
    fun binding(chat: ChatHistory): Pair<String?, String?> {
        val group = chat.characterGroupId?.trim()?.takeIf(String::isNotBlank)
        return if (group != null) null to group
        else chat.characterCardName?.takeIf(String::isNotBlank) to null
    }
    return chatHistoryDisplayGroup(a.group) == chatHistoryDisplayGroup(b.group) &&
        (mode != ChatHistoryDisplayMode.BY_CHARACTER_CARD || binding(a) == binding(b))
}

/** 拖拽草稿必须仍能被 pinned DESC 的真实列表表示，否则松手后必然跳回。 */
internal fun isHistoryDragPositionValid(
    ordered: List<ChatHistory>, movedId: String, mode: ChatHistoryDisplayMode,
): Boolean {
    val target = ordered.firstOrNull { it.id == movedId } ?: return false
    var seenUnpinned = false
    return ordered.filter { sameHistorySortSection(it, target, mode) }.all {
        if (!it.pinned) seenUnpinned = true
        !it.pinned || !seenUnpinned
    }
}

/** 菜单只排序当前显示桶；拖拽才是显式改变分组/绑定的入口。 */
internal fun historyMenuMove(
    target: ChatHistory,
    visible: List<ChatHistory>,
    complete: List<ChatHistory>,
    mode: ChatHistoryDisplayMode,
    direction: HistoryMenuMove,
): ChatOrderMove? {
    val candidates = (if (direction == HistoryMenuMove.BOTTOM) complete else visible).filter {
        it.pinned == target.pinned && sameHistorySortSection(it, target, mode)
    }
    val index = candidates.indexOfFirst { it.id == target.id }
    if (index < 0) return null
    val anchor = when (direction) {
        HistoryMenuMove.UP -> candidates.getOrNull(index - 1)
        HistoryMenuMove.DOWN -> candidates.getOrNull(index + 1)
        HistoryMenuMove.BOTTOM -> candidates.lastOrNull()?.takeIf { it.id != target.id }
    } ?: return null
    return ChatOrderMove(
        original = ChatPositionSnapshot.from(target),
        anchor = ChatPositionSnapshot.from(anchor),
        beforeAnchor = direction == HistoryMenuMove.UP,
        targetGroup = target.group,
        targetCardName = target.characterCardName,
        targetCharacterGroupId = target.characterGroupId,
    )
}
