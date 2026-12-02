package com.kiyori.feature.documents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog

@Composable
internal fun DocumentPageOutputsDialog(workspace: DocumentWorkspace, onSave: (String, String) -> Unit,
    onOfficeCopies: () -> Unit, onDismiss: () -> Unit) {
    var deleting by remember { mutableStateOf<DocumentPageOutput?>(null) }
    LaunchedEffect(workspace) { workspace.refreshPageOutputs() }
    KiyoriAlertDialog(onDismissRequest = { if (!workspace.busy) onDismiss() }, title = { Text("私有页面输出") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("这里保留未完成交付的 PDF / PNG，可能来自其他文档或旧修订。请核对外部目标后处理。另存成功并回读核验后会释放对应私有副本。")
            if (workspace.document?.kind?.office == true) TextButton(onClick = onOfficeCopies, enabled = !workspace.busy) { Text("管理 Office 原格式副本") }
            if (workspace.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            workspace.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!workspace.busy && workspace.pageOutputs.isEmpty()) Text("没有保留的页面输出")
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(workspace.pageOutputs, key = { it.name }) { output ->
                    Column {
                        Text("${output.name.takeLast(12)} · ${documentByteLabel(output.bytes)}", style = MaterialTheme.typography.titleSmall)
                        Row {
                            TextButton(enabled = !workspace.busy, onClick = {
                                workspace.prepareRetainedPageOutput(output.name) { name -> onDismiss(); onSave(name, output.name.substringAfterLast('.')) }
                            }) { Text("另存到新目标") }
                            TextButton(enabled = !workspace.busy, onClick = { deleting = output }) { Text("删除私有副本") }
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss, enabled = !workspace.busy) { Text("关闭") } })
    deleting?.let { output ->
        KiyoriAlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除保留输出？") },
            text = { Text("将永久删除 ${output.name}，不改动原文档或外部目标。若先前交付结果未知，请先检查所选目标。") },
            confirmButton = { TextButton(enabled = !workspace.busy, onClick = { deleting = null; workspace.discardPageOutput(output.name) }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
}
