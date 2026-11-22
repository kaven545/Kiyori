package com.kiyori.feature.toolbox

import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.toolboxGroupNameError
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolboxGroupManager(tools: List<ToolboxItem>, preferences: ToolboxPreferenceState, onDismiss: () -> Unit) {
    val display = preferences.value ?: ToolboxDisplayPreferences()
    val groups = display.layout.orderedGroups()
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf(false) }
    val enabled = preferences.value != null && !preferences.saving
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !preferences.saving }) { dismiss ->
        KiyoriDrawerScaffold(title = "管理分组", onClose = dismiss, scrollableContent = false,
            footer = {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = enabled, onClick = { naming = "new"; name = "" }) { Text("新建分组") }
                    TextButton(enabled = enabled && tools.isNotEmpty(), onClick = { moving = true }) { Text("批量移动工具") }
                }
            }) {
            Text("分组只整理工具入口，不影响插件的安装与启停。", Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ToolboxPreferenceNotice(preferences)
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp)) {
                itemsIndexed(groups, key = { _, group -> group.id }) { index, group ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp)) {
                            Text(group.title, style = MaterialTheme.typography.bodyLarge)
                            Text("${orderedToolboxGroup(tools, group.id, display).size} 个可用工具",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box {
                            IconButton(enabled = enabled, onClick = { menu = group.id }) {
                                Icon(Icons.Outlined.MoreVert, "管理${group.title}")
                            }
                            DropdownMenu(expanded = menu == group.id, onDismissRequest = { menu = null }) {
                                DropdownMenuItem(text = { Text("整理组内顺序") }, onClick = { menu = null; editing = group.id })
                                DropdownMenuItem(text = { Text("上移") }, enabled = index > 0, onClick = {
                                    menu = null; scope.launch { preferences.save {
                                        updateGroupOrder { moveToolboxItem(it, group.id, ToolboxMove.PREVIOUS) }
                                    } }
                                })
                                DropdownMenuItem(text = { Text("下移") }, enabled = index < groups.lastIndex, onClick = {
                                    menu = null; scope.launch { preferences.save {
                                        updateGroupOrder { moveToolboxItem(it, group.id, ToolboxMove.NEXT) }
                                    } }
                                })
                                if (group.id.startsWith("custom:")) {
                                    DropdownMenuItem(text = { Text("重命名") }, onClick = { menu = null; naming = group.id; name = group.title })
                                    DropdownMenuItem(text = { Text("删除分组", color = MaterialTheme.colorScheme.error) },
                                        onClick = { menu = null; deleting = group.id })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    naming?.let { id ->
        val error = toolboxGroupNameError(name, display.layout.groups.filter { it.id != id })
        KiyoriAlertDialog(onDismissRequest = { if (!preferences.saving) naming = null },
            title = { Text(if (id == "new") "新建分组" else "重命名分组") },
            text = {
                Column {
                    KiyoriCompactTextField(value = name, onValueChange = { name = it }, label = { Text("分组名称") },
                        singleLine = true, enabled = enabled, isError = name.isNotEmpty() && error != null,
                        supportingText = { Text(error ?: "最多 40 个字符") })
                    preferences.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(enabled = enabled && error == null, onClick = { scope.launch {
                if (preferences.save { if (id == "new") createGroup(name) else renameGroup(id, name) }) naming = null
            } }) { Text("保存") } },
            dismissButton = { TextButton(enabled = enabled, onClick = { naming = null }) { Text("取消") } },
        )
    }
    deleting?.let { id ->
        KiyoriConfirmDialog(onDismiss = { deleting = null },
            title = "删除${groups.firstOrNull { it.id == id }?.title.orEmpty()}？",
            message = "该组的工具（包括暂时停用的工具）会移入未分组，不会卸载插件。",
            extraContent = {
                preferences.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            },
            confirmEnabled = preferences.value != null,
            busy = preferences.saving,
            destructive = true,
            confirmText = "删除分组",
            onConfirm = { scope.launch {
                if (preferences.save { deleteGroup(id) }) deleting = null
            } },
        )
    }
    editing?.let { ToolboxGroupEditor(tools, preferences, it, display.colors, onDismiss = { editing = null }) }
    if (moving) ToolboxMoveToolsDrawer(tools, preferences, emptySet(), onDismiss = { moving = false })
}
