package com.ai.assistance.operit.ui.features.toolbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.ToolboxPreferences
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer
import com.kiyori.design.theme.KiyoriAccentTheme
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.random.Random

/** 设置入口与首页标题共用编辑器，不维护第二份常用列表。 */
@Composable
internal fun ToolboxFavoritesEditor(tools: List<ToolboxItem>, preferences: ToolboxPreferenceState, onDismiss: () -> Unit) {
    val seed = rememberSaveable { Random.nextInt() }
    val palette = rememberToolboxPalette(tools, preferences.value?.favorites.orEmpty(), seed)
    ToolboxGroupEditor(tools, preferences, TOOLBOX_FAVORITES_GROUP, palette, onDismiss)
}

@Composable
internal fun ToolboxGroupEditor(
    tools: List<ToolboxItem>,
    preferences: ToolboxPreferenceState,
    group: String,
    palette: Map<String, Int>,
    onDismiss: () -> Unit,
) = KiyoriAccentTheme {
    val isFavorites = group == TOOLBOX_FAVORITES_GROUP
    val category = ToolboxCategory.entries.firstOrNull { it.name == group }
    val title = if (isFavorites) "常用工具" else category?.title ?: return@KiyoriAccentTheme
    val storedItems = if (isFavorites) orderedToolboxFavorites(tools, preferences.value?.favorites.orEmpty())
        else orderedToolboxCategory(tools, category!!, preferences.value?.categoryOrders?.get(group).orEmpty())
    val storedIds = storedItems.map { it.id }
    var draft by remember(group) { mutableStateOf<List<String>?>(null) }
    var dragging by remember(group) { mutableStateOf(false) }
    var committing by remember(group) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val busy = preferences.saving || committing || dragging
    val enabled = preferences.value != null && !busy
    // 动态扩展卸载后只隐藏不可用项；保存时仍从持久层合并，保留它们的位置。
    val ordered = draft?.let { orderedToolboxFavorites(storedItems, it) } ?: storedItems
    val latestIds by rememberUpdatedState(storedIds)

    fun saveChange(block: suspend ToolboxPreferences.() -> Unit) {
        if (preferences.value == null || preferences.saving || committing) return
        committing = true
        scope.launch {
            try { preferences.save(block) }
            finally { draft = null; committing = false }
        }
    }

    fun saveOrder(ids: List<String>) {
        val visible = ids.filter { it in latestIds }
        if (visible == latestIds) { draft = null; return }
        saveChange {
            if (isFavorites) updateFavorites { mergeToolboxVisibleOrder(it, visible) }
            else updateCategoryOrder(group) { mergeToolboxVisibleOrder(it, visible) }
        }
    }

    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val ids = draft ?: latestIds
        val moved = moveToolboxItem(ids, from.key as? String ?: return@rememberReorderableLazyListState,
            to.key as? String ?: return@rememberReorderableLazyListState)
        if (moved != ids) {
            draft = moved
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !preferences.saving && !committing && !dragging }) { dismiss ->
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (committing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                TextButton(onClick = dismiss, enabled = !busy) { Text("完成") }
            }
            Text(if (isFavorites) "长按工具拖动排序，点减号移出常用。" else "长按工具拖动排序，松手后自动保存。",
                Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ToolboxPreferenceNotice(preferences)
            LazyColumn(state = listState, modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (ordered.isEmpty() && preferences.value != null) item("empty") {
                    Text(if (isFavorites) "还没有常用工具，从下方添加。" else "此分组暂无可用工具。",
                        Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(ordered, key = { it.id }) { tool ->
                    val index = ordered.indexOf(tool)
                    ReorderableItem(reorderState, key = tool.id) { isDragging ->
                        Surface(shape = MaterialTheme.shapes.medium,
                            color = if (isDragging) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            shadowElevation = if (isDragging) 4.dp else 0.dp) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .longPressDraggableHandle(
                                    enabled = preferences.value != null && !preferences.saving && !committing && ordered.size > 1,
                                    onDragStarted = {
                                        draft = storedIds
                                        dragging = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragStopped = {
                                        dragging = false
                                        draft?.let(::saveOrder)
                                    })
                                .semantics(mergeDescendants = true) {
                                    stateDescription = "第 ${index + 1} 项，共 ${ordered.size} 项"
                                    // TalkBack 不能依赖拖拽手势；保留等价的顺序操作但不增加可见按钮。
                                    customActions = if (!enabled) emptyList() else buildList {
                                        if (index > 0) add(CustomAccessibilityAction("上移") {
                                            saveOrder(moveToolboxItem(storedIds, tool.id, ordered[index - 1].id)); true
                                        })
                                        if (index < ordered.lastIndex) add(CustomAccessibilityAction("下移") {
                                            saveOrder(moveToolboxItem(storedIds, tool.id, ordered[index + 1].id)); true
                                        })
                                    }
                                }.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ToolboxToolIcon(tool, palette, compact = true)
                                Text(tool.title, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                                Icon(Icons.Outlined.DragHandle, "长按拖动排序", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                if (isFavorites) IconButton(enabled = enabled,
                                    onClick = { saveChange { updateFavorites { it - tool.id } } },
                                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                                    Icon(Icons.Outlined.RemoveCircleOutline, "移出常用：${tool.title}", Modifier.size(20.dp))
                                } else Spacer(Modifier.width(6.dp))
                            }
                        }
                    }
                }
                if (isFavorites) {
                    val available = tools.filter { it.id !in preferences.value?.favorites.orEmpty() }
                    item("add-heading") {
                        HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 8.dp))
                        Text("添加工具 · ${available.size}", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleSmall)
                    }
                    if (available.isEmpty() && preferences.value != null) item("all-added") {
                        Text("所有可用工具都已添加。", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(available, key = { "add:${it.id}" }) { tool ->
                        Surface(shape = MaterialTheme.shapes.medium) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable(enabled = enabled, role = Role.Button, onClickLabel = "添加到常用") {
                                    saveChange { updateFavorites { it + tool.id } }
                                }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ToolboxToolIcon(tool, palette, compact = true)
                                Text(tool.title, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                                Icon(Icons.Outlined.AddCircleOutline, null, Modifier.padding(horizontal = 12.dp).size(20.dp),
                                    tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
