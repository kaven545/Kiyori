package com.kiyori.feature.toolbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriStateMessage
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolboxMoveToolsDrawer(tools: List<ToolboxItem>, preferences: ToolboxPreferenceState,
    initialIds: Set<String>, onDismiss: () -> Unit) {
    val display = preferences.value ?: ToolboxDisplayPreferences()
    val groups = display.layout.orderedGroups()
    var selected by remember { mutableStateOf(initialIds) }
    var choosingGroup by remember { mutableStateOf(initialIds.isNotEmpty()) }
    var target by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberKiyoriReducedMotion()
    val availableIds = tools.map { it.id }.toSet()
    val currentSelection = selected.intersect(availableIds)
    val enabled = preferences.value != null && !preferences.saving
    LaunchedEffect(availableIds) { selected = selected.intersect(availableIds) }
    // 返回始终由窗口处理；两步选择的上一步是显式按钮，不注册 Activity BackHandler。
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !preferences.saving }) { dismiss ->
        KiyoriDrawerScaffold(title = if (choosingGroup) "移动到分组" else "选择工具", onClose = dismiss,
            scrollableContent = false, footer = {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = enabled, onClick = {
                        if (choosingGroup && initialIds.isEmpty()) choosingGroup = false else dismiss()
                    }) { Text(if (choosingGroup && initialIds.isEmpty()) "上一步" else "取消") }
                    Button(enabled = enabled && currentSelection.isNotEmpty() && (!choosingGroup || groups.any { it.id == target }),
                        onClick = {
                            if (!choosingGroup) { choosingGroup = true; return@Button }
                            val destination = target ?: return@Button
                            scope.launch { if (preferences.save {
                                moveToolsToGroup(currentSelection, destination, orderedToolboxGroup(tools, destination, display).map { it.id })
                            }) dismiss() }
                        }) { Text(if (choosingGroup) "移动 ${currentSelection.size} 项" else "下一步 · ${currentSelection.size} 项") }
                }
            }) {
            ToolboxPreferenceNotice(preferences)
            AnimatedContent(
                targetState = choosingGroup,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    KiyoriMotion.sharedHorizontalTransition(forward = targetState, reducedMotion = reducedMotion)
                },
                label = "moveToolsStep",
            ) { isChoosingGroup ->
                Column(Modifier.fillMaxSize()) {
                    if (!isChoosingGroup) KiyoriSearchField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        enabled = enabled,
                        label = { Text("搜索工具") },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }, enabled = enabled) {
                                    Icon(Icons.Outlined.Close, contentDescription = "清空搜索")
                                }
                            }
                        } else null,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                    else Text("将所选 ${currentSelection.size} 个工具移到以下分组；常用保持不变。",
                        Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                    LazyColumn(Modifier.weight(1f).then(if (isChoosingGroup) Modifier.selectableGroup() else Modifier),
                        contentPadding = PaddingValues(horizontal = 16.dp)) {
                        if (isChoosingGroup) items(groups, key = { it.id }) { group ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(selected = target == group.id,
                                enabled = enabled, role = Role.RadioButton, onClick = { target = group.id }).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(group.title, Modifier.weight(1f).padding(vertical = 8.dp))
                                RadioButton(selected = target == group.id, onClick = null, enabled = enabled)
                            }
                        } else {
                            val matches = searchToolboxItems(tools, display, query)
                            if (matches.isEmpty()) item {
                                KiyoriStateMessage(
                                    title = "未找到相关工具",
                                    description = if (query.isNotBlank()) "换个关键词试试，或清空搜索条件。" else "当前没有可移动的工具。",
                                    icon = Icons.Outlined.SearchOff,
                                    action = if (query.isNotBlank()) {
                                        { TextButton(onClick = { query = "" }) { Text("清空搜索") } }
                                    } else null,
                                )
                            }
                            items(matches, key = { it.id }) { tool ->
                                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(value = tool.id in selected,
                                    enabled = enabled, role = Role.Checkbox, onValueChange = { checked ->
                                        selected = if (checked) selected + tool.id else selected - tool.id
                                    }).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ToolboxToolIcon(tool, display.colors, compact = true)
                                    Text(tool.title, Modifier.weight(1f).padding(vertical = 8.dp))
                                    Checkbox(checked = tool.id in selected, onCheckedChange = null, enabled = enabled)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
