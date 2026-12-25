package com.kiyori.feature.toolbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.data.preferences.movedToolIds
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.launch

private val selectionSaver = listSaver<Set<String>, String>(
    save = { it.toList() }, restore = { it.toSet() },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolboxMoveToolsDrawer(
    tools: List<ToolboxItem>,
    preferences: ToolboxPreferenceState,
    initialIds: Set<String>,
    onDismiss: () -> Unit,
) {
    val display = preferences.value ?: ToolboxDisplayPreferences()
    val groups = remember(display.layout) { display.layout.orderedGroups().associateBy { it.id } }
    val groupList = remember(groups) { groups.values.toList() }
    var selected by rememberSaveable(stateSaver = selectionSaver) { mutableStateOf(initialIds) }
    var choosingGroup by rememberSaveable { mutableStateOf(initialIds.isNotEmpty()) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val toolsState = rememberLazyListState()
    val destinationState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberKiyoriReducedMotion()
    val membership = remember(tools, display.layout) { tools.associate { it.id to toolboxGroupId(it, display) } }
    val matches = remember(tools, display, query) { searchToolboxItems(tools, display, query) }
    val matchIds = remember(matches) { matches.mapTo(linkedSetOf()) { it.id } }
    val current = remember(selected, membership) { selected.intersect(membership.keys) }
    val moving = remember(target, groups, current, membership) {
        target?.takeIf { it in groups }?.let { movedToolIds(current, membership, it) }.orEmpty()
    }
    val enabled = preferences.value != null && !preferences.saving
    LaunchedEffect(membership) {
        selected = selected.intersect(membership.keys)
        if (selected.isEmpty() && initialIds.isEmpty()) choosingGroup = false
    }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !preferences.saving }) { dismiss ->
        KiyoriDrawerScaffold(
            title = stringResource(if (choosingGroup) R.string.ktm_move else R.string.ktm_select),
            onClose = dismiss, scrollableContent = false,
            footer = {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val previous = choosingGroup && initialIds.isEmpty()
                    TextButton(enabled = !preferences.saving, onClick = {
                        if (previous) choosingGroup = false else dismiss()
                    }) { Text(stringResource(if (previous) R.string.ktm_previous else R.string.ktm_cancel)) }
                    Button(
                        enabled = enabled && if (choosingGroup) moving.isNotEmpty() else current.isNotEmpty(),
                        onClick = {
                            if (!choosingGroup) { choosingGroup = true; return@Button }
                            val destination = target ?: return@Button
                            scope.launch {
                                if (preferences.save {
                                    val existing = orderedToolboxGroup(tools, destination, display).map { it.id }
                                    moveToolsToGroup(moving, destination, existing, display.layout)
                                }) dismiss()
                            }
                        },
                    ) {
                        Text(if (choosingGroup) stringResource(R.string.ktm_commit_move, moving.size)
                            else stringResource(R.string.ktm_next, current.size))
                    }
                }
            },
        ) {
            ToolboxPreferenceNotice(preferences)
            AnimatedContent(
                targetState = choosingGroup,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    KiyoriMotion.sharedHorizontalTransition(forward = this.targetState, reducedMotion = reducedMotion)
                },
                label = "moveToolsStep",
            ) { destinations ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize().then(if (destinations) Modifier.selectableGroup() else Modifier),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    state = if (destinations) destinationState else toolsState,
                ) {
                    if (destinations) {
                        item {
                            Text(stringResource(R.string.ktm_where), Modifier.padding(8.dp),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        items(groupList, key = { it.id }) { group ->
                            val count = current.count { membership[it] != group.id }
                            val canMove = enabled && count > 0
                            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .selectable(selected = target == group.id, enabled = canMove,
                                    role = Role.RadioButton, onClick = { target = group.id })
                                .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                    Text(group.displayTitle())
                                    Text(if (count > 0) stringResource(R.string.ktm_move_count, count)
                                        else stringResource(R.string.ktm_already),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                RadioButton(selected = target == group.id, onClick = null, enabled = canMove)
                            }
                        }
                    } else {
                        item { ToolboxEditorSearch(query, enabled) { query = it } }
                        if (matches.isEmpty()) item { Text(stringResource(R.string.ktm_empty)) }
                        else item {
                            val all = selected.containsAll(matchIds)
                            TextButton(enabled = enabled, onClick = {
                                selected = if (all) selected - matchIds else selected + matchIds
                            }) { Text(stringResource(if (all) R.string.ktm_unpick_matches else R.string.ktm_pick_matches)) }
                        }
                        items(matches, key = { it.id }) { tool ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(
                                    value = tool.id in selected, enabled = enabled, role = Role.Checkbox,
                                    onValueChange = { checked ->
                                        selected = if (checked) selected + tool.id else selected - tool.id
                                    },
                                ).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ToolboxToolIcon(tool, display.colors, compact = true)
                                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                    Text(tool.title)
                                    groups[toolboxGroupId(tool, display)]?.let {
                                        Text(it.displayTitle(), style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Checkbox(checked = tool.id in selected, onCheckedChange = null, enabled = enabled)
                            }
                        }
                    }
                }
            }
        }
    }
}
