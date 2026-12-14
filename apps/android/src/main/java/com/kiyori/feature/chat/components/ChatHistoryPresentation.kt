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

/** 按持久化的自定义顺序排列分组名，未收录的新分组按默认顺序追加在末尾。 */
internal fun applyHistoryGroupOrder(
    defaultNames: List<String>,
    savedOrder: List<String>,
): List<String> {
    if (savedOrder.isEmpty() || defaultNames.size <= 1) return defaultNames
    val present = defaultNames.toSet()
    val ordered = savedOrder.filter { it in present }
    val remaining = defaultNames.filterNot { it in ordered.toSet() }
    return (ordered + remaining).distinct()
}

/** 在指定分组名列表中移动单个条目，并返回可用于持久化合并的完整顺序。 */
internal fun reorderNamesByMove(
    visibleNames: List<String>,
    savedOrder: List<String>,
    targetName: String,
    move: HistoryMenuMove,
): List<String>? {
    val idx = visibleNames.indexOf(targetName)
    if (idx < 0 || visibleNames.size <= 1) return null
    val targetIdx = when (move) {
        HistoryMenuMove.UP -> (idx - 1).takeIf { it >= 0 } ?: return null
        HistoryMenuMove.DOWN -> (idx + 1).takeIf { it <= visibleNames.lastIndex } ?: return null
        HistoryMenuMove.BOTTOM -> visibleNames.lastIndex.takeIf { it > idx } ?: return null
    }
    val nextVisible = visibleNames.toMutableList().apply { add(targetIdx, removeAt(idx)) }
    return mergeVisibleOrderWithSaved(nextVisible, savedOrder)
}

/** 将可见顺序合并回完整持久化顺序（保留当前不可见但已保存的分组位置，避免搜索或切换角色卡时丢弃其他分组顺序）。 */
internal fun mergeVisibleOrderWithSaved(
    reorderedVisible: List<String>,
    savedOrder: List<String>,
): List<String> {
    val visibleSet = reorderedVisible.toSet()
    val hiddenSaved = savedOrder.filterNot { it in visibleSet }
    return (reorderedVisible + hiddenSaved).distinct()
}

/** 分组头与实际聊天共用同一扁平序列，保证 LazyColumn 与拖拽索引一致。 */
internal fun historyFolderItems(
    histories: List<ChatHistory>,
    binding: String?,
    scope: ChatGroupScope?,
    collapsed: Set<String>,
    query: String,
    groupOrder: List<String> = emptyList(),
): List<HistoryListItem> {
    val groups = histories.groupBy { chatHistoryDisplayGroup(it.group) }
    val defaultNames = buildList {
        val showEmptyDefaultFolder = binding == null && query.isBlank()
        if (showEmptyDefaultFolder || DEFAULT_AI_HISTORY_GROUP in groups) add(DEFAULT_AI_HISTORY_GROUP)
        // 专用来源分类按当前可见历史出现，删除最后一条或筛选无结果后不保留空文件夹。
        if (FLOATING_QUESTION_HISTORY_GROUP in groups) add(FLOATING_QUESTION_HISTORY_GROUP)
        addAll(groups.keys.filter { it != DEFAULT_AI_HISTORY_GROUP && it != FLOATING_QUESTION_HISTORY_GROUP })
    }
    val names = applyHistoryGroupOrder(defaultNames, groupOrder)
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
