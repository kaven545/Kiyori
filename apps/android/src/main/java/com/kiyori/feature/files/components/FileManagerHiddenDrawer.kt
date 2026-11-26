package com.kiyori.feature.files.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.data.preferences.FileManagerHiddenEntry
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField

/** 手动隐藏只改变应用内可见性；编辑清单不会重命名、移动或删除真实文件。 */
@Composable
internal fun FileManagerHiddenDrawer(model: FileManagerViewModel, onDismiss: () -> Unit) {
    var editing by remember { mutableStateOf<FileManagerHiddenEntry?>(null) }
    var path by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("隐藏文件", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, "关闭") }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("仅在应用内隐藏，不影响真实文件。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item { HiddenSwitch("显示以 . 开头的文件", "常规隐藏文件与文件夹", model.showHiddenFiles, model::setShowDotHidden) }
            item { HiddenSwitch("显示系统隐藏媒体", "含 .nomedia 目录内的媒体", model.showSystemHiddenFiles, model::setShowSystemHidden) }
            item { HiddenSwitch("临时显示手动隐藏项", "查看清单内容，不移出清单", model.showManuallyHiddenFiles, model::setShowManuallyHidden) }
            item {
                val count = model.selectedFiles.size
                Button(onClick = { model.hideSelectedFiles(); notice = "已隐藏 $count 项" },
                    enabled = count > 0 && !model.isWriting && model.activePaneState.environment != "recycle",
                    modifier = Modifier.fillMaxWidth()) { Text(if (count > 0) "隐藏所选 $count 项" else "未选择文件") }
                notice?.let { Text(it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
            item { Text("已隐藏 · ${model.manuallyHiddenFiles.size}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            if (model.manuallyHiddenFiles.isEmpty()) item {
                Text("暂无手动隐藏项", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(model.manuallyHiddenFiles.sortedWith(compareBy({ it.environment.orEmpty() }, { it.path })), key = { "${it.environment.orEmpty().length}:${it.environment.orEmpty()}${it.path}" }) { entry ->
                Surface(Modifier.fillMaxWidth(), shape = com.kiyori.design.theme.KiyoriUiShapes.control, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.path.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(entry.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton({ editing = entry; path = entry.path; error = null }) { Icon(Icons.Outlined.Edit, "编辑路径", Modifier.size(18.dp)) }
                            IconButton({ model.removeHiddenEntry(entry) }) { Icon(Icons.Outlined.Visibility, "取消隐藏", Modifier.size(18.dp)) }
                        }
                    }
                }
            }
        }
        editing?.let { original ->
            KiyoriAlertDialog(onDismissRequest = { editing = null }, title = { Text("编辑路径") },
                properties = DialogProperties(dismissOnClickOutside = false),
                text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KiyoriOutlinedTextField(path, { path = it; error = null }, Modifier.fillMaxWidth(), label = { Text("完整路径") },
                        isError = error != null, supportingText = error?.let { err -> { Text(err) } }, minLines = 2, maxLines = 4)
                } },
                confirmButton = { TextButton({
                    try { model.editHiddenEntry(original, path); editing = null }
                    catch (failure: IllegalArgumentException) { error = failure.message }
                }) { Text("保存") } },
                dismissButton = { TextButton({ editing = null }) { Text("取消") } })
        }
    }
}

@Composable
private fun HiddenSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onCheckedChange = null)
    }
}
