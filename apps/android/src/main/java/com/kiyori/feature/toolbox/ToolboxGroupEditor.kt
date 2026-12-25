package com.kiyori.feature.toolbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.data.preferences.ToolboxPreferences
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchCapsule
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun ToolboxFavoritesEditor(
    tools: List<ToolboxItem>,
    preferences: ToolboxPreferenceState,
    onDismiss: () -> Unit,
) {
    val visible = preferences.value?.let { tools.visibleOnWorkbench(it) }.orEmpty()
    ToolboxGroupEditor(visible, preferences, TOOLBOX_FAVORITES_GROUP, preferences.value?.colors.orEmpty(), onDismiss)
}

@Composable
internal fun ToolboxAiDrawerShortcutsEditor(
    tools: List<ToolboxItem>,
    preferences: ToolboxPreferenceState,
    onDismiss: () -> Unit,
) = ToolboxGroupEditor(tools, preferences, AI_DRAWER, preferences.value?.colors.orEmpty(), onDismiss)

private const val AI_DRAWER = "ai-drawer"

/** 共用排序交互，快捷入口、常用工具和普通分组分别在自己的事务内更新。 */
@Composable
internal fun ToolboxGroupEditor(
    tools: List<ToolboxItem>,
    preferences: ToolboxPreferenceState,
    group: String,
    palette: Map<String, String>,
    onDismiss: () -> Unit,
) {
    val display = preferences.value ?: ToolboxDisplayPreferences()
    val membership = when (group) {
        TOOLBOX_FAVORITES_GROUP -> display.favorites
        AI_DRAWER -> display.aiDrawerShortcuts
        else -> null
    }
    val title = when (group) {
        TOOLBOX_FAVORITES_GROUP -> stringResource(R.string.ktm_favorites)
        AI_DRAWER -> stringResource(R.string.ktm_shortcuts)
        else -> display.layout.orderedGroups().firstOrNull { it.id == group }?.displayTitle()
    }
    if (title == null && preferences.value != null) {
        LaunchedEffect(group) { onDismiss() }
        return
    }
    val storedItems = remember(tools, group, display) {
        if (membership == null) orderedToolboxGroup(tools, group, display)
        else orderedToolboxFavorites(tools, membership)
    }
    val storedIds = remember(storedItems) { storedItems.map { it.id } }
    var draft by remember(group) { mutableStateOf<List<String>?>(null) }
    var committing by remember(group) { mutableStateOf(false) }
    var adding by rememberSaveable(group) { mutableStateOf(false) }
    var query by rememberSaveable(group) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val addState = rememberLazyListState()
    val busy = preferences.saving || committing || draft != null
    val enabled = preferences.value != null && !busy
    val ordered = remember(storedItems, draft) {
        draft?.let { orderedToolboxFavorites(storedItems, it) } ?: storedItems
    }
    val latestIds by rememberUpdatedState(storedIds)

    fun saveChange(block: suspend ToolboxPreferences.() -> Unit) {
        if (preferences.value == null || preferences.saving || committing) return
        committing = true
        scope.launch {
            try { preferences.save(block) }
            finally { committing = false }
        }
    }

    fun changeMember(id: String, add: Boolean) {
        saveChange {
            val change: (List<String>) -> List<String> = { if (add) it + id else it - id }
            when (group) {
                AI_DRAWER -> updateAiDrawerShortcuts(change)
                TOOLBOX_FAVORITES_GROUP -> updateFavorites(change)
            }
        }
    }

    fun saveOrder(ids: List<String>) {
        val visible = ids.filter { it in latestIds }
        if (visible == latestIds) return
        saveChange {
            when (group) {
                AI_DRAWER -> updateAiDrawerShortcuts { reorderToolboxMembers(it, visible) }
                TOOLBOX_FAVORITES_GROUP -> updateFavorites { reorderToolboxMembers(it, visible) }
                else -> updateCategoryOrder(group, display.layout) { mergeToolboxVisibleOrder(it, visible) }
            }
        }
    }

    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val ids = draft ?: return@rememberReorderableLazyListState
        val moved = moveToolboxItem(ids, from.key as? String ?: return@rememberReorderableLazyListState,
            to.key as? String ?: return@rememberReorderableLazyListState)
        if (moved != ids) {
            draft = moved
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    // 正在拖动的扩展停用后，手柄可能直接退出组合，不能依赖 onDragStopped 解锁。
    LaunchedEffect(storedIds) { if (draft?.toSet() != storedIds.toSet()) draft = null }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !busy }) { dismiss ->
        KiyoriDrawerScaffold(
            title = title.orEmpty(),
            onClose = dismiss,
            scrollableContent = false,
            headerAction = {
                if (committing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                TextButton(onClick = dismiss, enabled = !busy) { Text(stringResource(R.string.ktm_done)) }
            },
        ) {
            Column(Modifier.weight(1f).imePadding().padding(horizontal = 16.dp)) {
                ToolboxPreferenceNotice(preferences)
                if (membership != null) Row(
                    modifier = Modifier.padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KiyoriCapsuleChip(
                        label = stringResource(R.string.ktm_sort),
                        selected = !adding,
                        enabled = enabled,
                        onClick = { adding = false },
                        compact = true,
                    )
                    KiyoriCapsuleChip(
                        label = stringResource(R.string.ktm_add),
                        selected = adding,
                        enabled = enabled,
                        onClick = { adding = true },
                        compact = true,
                    )
                }
                if (adding && membership != null) {
                    val available = remember(tools, membership, query) {
                        val known = membership.toSet()
                        tools.filter { it.id !in known && it.matches(query) }
                    }
                    LazyColumn(
                        state = addState,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item("search") {
                            ToolboxEditorSearch(query, enabled) { query = it }
                        }
                        if (available.isEmpty()) item("empty") {
                            Text(stringResource(if (query.isBlank()) R.string.ktm_empty_add else R.string.ktm_empty),
                                Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                        items(available, key = { "add:" + it.id }) { tool ->
                            KiyoriGlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.card,
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp)
                                    .clickable(enabled = enabled, role = Role.Button,
                                        onClickLabel = stringResource(R.string.ktm_add_tool, tool.title)) {
                                        changeMember(tool.id, true)
                                    }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ToolboxToolIcon(tool, palette, compact = true)
                                    Text(tool.title, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                                    Icon(Icons.Outlined.AddCircleOutline, null, Modifier.padding(horizontal = 8.dp).size(20.dp),
                                        tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                } else LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item {
                        val hint = when (group) {
                            AI_DRAWER -> R.string.ktm_drawer_ex
                            TOOLBOX_FAVORITES_GROUP -> R.string.ktm_fav_ex
                            else -> R.string.ktm_drag_ex
                        }
                        Text(stringResource(hint), Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (ordered.isEmpty() && preferences.value != null) item {
                        Text(stringResource(if (membership != null) R.string.ktm_empty_pins else R.string.ktm_empty_group),
                            Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                    itemsIndexed(ordered, key = { _, tool -> tool.id }) { index, tool ->
                        val position = stringResource(R.string.ktm_position, index + 1, ordered.size)
                        val up = stringResource(R.string.ktm_up)
                        val down = stringResource(R.string.ktm_down)
                        ReorderableItem(reorderState, key = tool.id) { isDragging ->
                            KiyoriGlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.card,
                                tier = if (isDragging) KiyoriSurfaceTier.CHROME else KiyoriSurfaceTier.CARD,
                                borderColor = if (isDragging) MaterialTheme.colorScheme.primary else null,
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                    .longPressDraggableHandle(
                                        enabled = preferences.value != null && !preferences.saving && !committing && ordered.size > 1,
                                        onDragStarted = {
                                            draft = storedIds
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDragStopped = {
                                            val result = draft
                                            draft = null
                                            result?.let(::saveOrder)
                                        })
                                    .semantics(mergeDescendants = true) {
                                        stateDescription = position
                                        customActions = if (!enabled) emptyList() else buildList {
                                            if (index > 0) add(CustomAccessibilityAction(up) {
                                                saveOrder(moveToolboxItem(storedIds, tool.id, ToolboxMove.PREVIOUS))
                                                true
                                            })
                                            if (index < ordered.lastIndex) add(CustomAccessibilityAction(down) {
                                                saveOrder(moveToolboxItem(storedIds, tool.id, ToolboxMove.NEXT))
                                                true
                                            })
                                        }
                                    }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ToolboxToolIcon(tool, palette, compact = true)
                                    Text(tool.title, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                                    if (ordered.size > 1) Icon(Icons.Outlined.DragHandle, stringResource(R.string.ktm_drag),
                                        Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                    if (membership != null) IconButton(enabled = enabled,
                                        onClick = { changeMember(tool.id, false) },
                                        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                                        Icon(Icons.Outlined.RemoveCircleOutline, stringResource(R.string.ktm_remove_tool, tool.title), Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ToolboxEditorSearch(query: String, enabled: Boolean, onChange: (String) -> Unit) {
    KiyoriSearchCapsule(
        value = query,
        onValueChange = onChange,
        placeholder = stringResource(R.string.ktm_search),
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    )
}
