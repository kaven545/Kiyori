package com.kiyori.feature.toolbox

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ToolboxNameError
import com.ai.assistance.operit.data.preferences.validateToolboxName
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.toolboxGroupNameError
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolboxGroupManager(tools: List<ToolboxItem>, preferences: ToolboxPreferenceState, onDismiss: () -> Unit) {
    val display = preferences.value ?: ToolboxDisplayPreferences()
    val groups = remember(display.layout) { display.layout.orderedGroups() }
    val storedGroupIds = remember(groups) { groups.map { it.id } }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var menu by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var moving by rememberSaveable { mutableStateOf(false) }
    var draftOrder by remember { mutableStateOf<List<String>?>(null) }
    val enabled = preferences.value != null && !preferences.saving && draftOrder == null
    val latestGroupIds by rememberUpdatedState(storedGroupIds)
    val orderedGroups = remember(groups, draftOrder) {
        val ids = draftOrder ?: return@remember groups
        val byId = groups.associateBy { it.id }
        ids.mapNotNull(byId::get) + groups.filter { it.id !in ids }
    }
    LaunchedEffect(storedGroupIds) {
        if (draftOrder?.toSet() != storedGroupIds.toSet()) draftOrder = null
    }
    LaunchedEffect(groups, preferences.value != null) {
        if (preferences.value != null) {
            if (deleting != null && groups.none { it.id == deleting }) deleting = null
            if (naming != null && naming != "new" && groups.none { it.id == naming }) naming = null
        }
    }
    val members = remember(tools, display.layout) { tools.groupBy { toolboxGroupId(it, display) } }
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val ids = draftOrder ?: return@rememberReorderableLazyListState
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        val moved = moveToolboxItem(ids, fromKey, toKey)
        if (moved != ids) {
            draftOrder = moved
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    fun commitGroupOrder(targetIds: List<String>) {
        if (targetIds == latestGroupIds || targetIds.toSet() != latestGroupIds.toSet()) return
        scope.launch {
            preferences.save { updateGroupOrder { targetIds } }
        }
    }

    val showMainSheet = !moving && editing == null && naming == null && deleting == null
    if (showMainSheet) KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        confirmDismiss = { !preferences.saving && draftOrder == null },
    ) { dismiss ->
        KiyoriDrawerScaffold(title = stringResource(R.string.ktm_groups), onClose = dismiss, scrollableContent = false,
            footer = {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = enabled, onClick = { naming = "new"; name = "" }) { Text(stringResource(R.string.ktm_new)) }
                    TextButton(enabled = enabled && tools.isNotEmpty(), onClick = { moving = true }) { Text(stringResource(R.string.ktm_batch)) }
                }
            }) {
            ToolboxPreferenceNotice(preferences)
            Text(
                text = stringResource(R.string.ktm_group_drag_hint),
                style = MaterialTheme.typography.bodySmall,
                color = LocalKiyoriSettingsColors.current.secondaryText,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(
                Modifier.weight(1f),
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(orderedGroups, key = { _, group -> group.id }) { index, group ->
                    val settingsColors = LocalKiyoriSettingsColors.current
                    val title = group.displayTitle()
                    val items = members[group.id].orEmpty()
                    val canSort = enabled && items.size > 1
                    val isCustom = group.id.startsWith("custom:")
                    val isCollapsed = group.id in display.collapsed
                    val position = stringResource(R.string.ktm_position, index + 1, orderedGroups.size)
                    val upLabel = stringResource(R.string.ktm_up)
                    val downLabel = stringResource(R.string.ktm_down)
                    ReorderableItem(reorderState, key = group.id) { isDragging ->
                        KiyoriGlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    stateDescription = position
                                    customActions = if (!enabled) emptyList() else buildList {
                                        if (index > 0) add(CustomAccessibilityAction(upLabel) {
                                            commitGroupOrder(moveToolboxItem(storedGroupIds, group.id, ToolboxMove.PREVIOUS))
                                            true
                                        })
                                        if (index < orderedGroups.lastIndex) add(CustomAccessibilityAction(downLabel) {
                                            commitGroupOrder(moveToolboxItem(storedGroupIds, group.id, ToolboxMove.NEXT))
                                            true
                                        })
                                    }
                                },
                            shape = KiyoriUiShapes.groupCard,
                            tier = if (isDragging) KiyoriSurfaceTier.CHROME else KiyoriSurfaceTier.CARD,
                            borderColor = if (isDragging) MaterialTheme.colorScheme.primary else null,
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 4.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (orderedGroups.size > 1) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .longPressDraggableHandle(
                                                enabled = preferences.value != null && !preferences.saving,
                                                onDragStarted = {
                                                    draftOrder = storedGroupIds
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                },
                                                onDragStopped = {
                                                    val result = draftOrder
                                                    draftOrder = null
                                                    result?.let(::commitGroupOrder)
                                                },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Outlined.DragHandle,
                                            contentDescription = stringResource(R.string.ktm_group_drag_handle),
                                            modifier = Modifier.size(20.dp),
                                            tint = if (isDragging) MaterialTheme.colorScheme.primary else settingsColors.mutedIcon,
                                        )
                                    }
                                }
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 56.dp)
                                        .clickable(
                                            enabled = canSort,
                                            onClickLabel = stringResource(R.string.ktm_arrange),
                                            onClick = { editing = group.id },
                                        )
                                        .padding(horizontal = 6.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = settingsColors.primaryText,
                                        )
                                        if (isCustom) {
                                            AssistantStatusPill(
                                                text = stringResource(R.string.ks_toolbox_badge_custom),
                                                tone = KiyoriSemanticTone.PURPLE,
                                            )
                                        }
                                        if (isCollapsed) {
                                            AssistantStatusPill(
                                                text = stringResource(R.string.ks_toolbox_badge_collapsed),
                                                tone = KiyoriSemanticTone.ORANGE,
                                            )
                                        }
                                    }
                                    Text(
                                        text = stringResource(R.string.ktm_group_size, items.size, items.count { it.id in display.hiddenToolIds }),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = settingsColors.secondaryText,
                                    )
                                }
                                Box {
                                    IconButton(enabled = enabled, onClick = { menu = group.id }) {
                                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.ktm_choose, title))
                                    }
                                    KiyoriPopupMenu(expanded = menu == group.id, onDismissRequest = { menu = null }) {
                                        KiyoriMenuItem(text = { Text(stringResource(R.string.ktm_arrange)) }, enabled = canSort,
                                            onClick = { menu = null; editing = group.id })
                                        KiyoriMenuItem(text = { Text(stringResource(
                                            if (isCollapsed) R.string.ktm_expand else R.string.ktm_collapse,
                                        )) }, onClick = {
                                            menu = null
                                            scope.launch { preferences.save { toggleCategory(group.id) } }
                                        })
                                        KiyoriMenuItem(text = { Text(stringResource(R.string.ktm_up)) }, enabled = index > 0, onClick = {
                                            menu = null; scope.launch { preferences.save {
                                                updateGroupOrder { moveToolboxItem(it, group.id, ToolboxMove.PREVIOUS) }
                                            } }
                                        })
                                        KiyoriMenuItem(text = { Text(stringResource(R.string.ktm_down)) }, enabled = index < orderedGroups.lastIndex, onClick = {
                                            menu = null; scope.launch { preferences.save {
                                                updateGroupOrder { moveToolboxItem(it, group.id, ToolboxMove.NEXT) }
                                            } }
                                        })
                                        if (isCustom) {
                                            KiyoriMenuItem(text = { Text(stringResource(R.string.ktm_rename)) }, onClick = { menu = null; naming = group.id; name = group.title })
                                            KiyoriMenuItem(text = { Text(stringResource(R.string.ktm_delete), color = MaterialTheme.colorScheme.error) },
                                                onClick = { menu = null; deleting = group.id })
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
    if (moving) {
        ToolboxMoveToolsDrawer(tools, preferences, emptySet(), onDismiss = { moving = false })
    }
    editing?.let { groupId ->
        ToolboxGroupEditor(tools, preferences, groupId, display.colors, onDismiss = { editing = null })
    }
    naming?.let { id ->
        val localized = mutableListOf(stringResource(R.string.ktm_favorites))
        for (group in groups) if (!group.id.startsWith("custom:")) localized.add(group.displayTitle())
        val error = toolboxGroupNameError(name, display.layout.groups.filter { it.id != id })
            ?: validateToolboxName(name, localized)
        val message = stringResource(when (error) {
            ToolboxNameError.EMPTY -> R.string.ktm_blank
            ToolboxNameError.CONTROL -> R.string.ktm_control
            ToolboxNameError.DUPLICATE -> R.string.ktm_duplicate
            ToolboxNameError.LONG, null -> R.string.ktm_limit
        })
        KiyoriAlertDialog(onDismissRequest = { if (!preferences.saving) naming = null },
            title = { Text(if (id == "new") stringResource(R.string.ktm_new) else stringResource(R.string.ktm_rename)) },
            text = {
                Column {
                    KiyoriCompactTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.ktm_name)) },
                        singleLine = true, enabled = enabled, isError = name.isNotEmpty() && error != null,
                        supportingText = { Text(message) })
                    preferences.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(enabled = enabled && error == null, onClick = { scope.launch {
                if (preferences.save { if (id == "new") createGroup(name) else renameGroup(id, name) }) naming = null
            } }) { Text(stringResource(R.string.ktm_save)) } },
            dismissButton = { TextButton(enabled = !preferences.saving, onClick = { naming = null }) { Text(stringResource(R.string.ktm_cancel)) } },
        )
    }
    deleting?.let { id ->
        val assigned = display.layout.assignments.count { it.value == id }
        val unavailable = (assigned - members[id].orEmpty().size).coerceAtLeast(0)
        KiyoriConfirmDialog(onDismiss = { deleting = null },
            title = stringResource(R.string.ktm_confirm_delete, groups.firstOrNull { it.id == id }?.title.orEmpty()),
            message = stringResource(R.string.ktm_impact, assigned, unavailable),
            extraContent = {
                preferences.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            },
            confirmEnabled = preferences.value != null,
            busy = preferences.saving,
            destructive = true,
            confirmText = stringResource(R.string.ktm_delete),
            onConfirm = { scope.launch {
                if (preferences.save { deleteGroup(id, display.layout) }) deleting = null
            } },
        )
    }
}
