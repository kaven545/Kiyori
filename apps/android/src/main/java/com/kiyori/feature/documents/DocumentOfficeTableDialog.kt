package com.kiyori.feature.documents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField

/** 仅保存插入表单；实际内容、命令代际及撤销栈仍由工作台和 Writer 持有。 */
@Composable
internal fun DocumentOfficeTableDialog(workspace: DocumentWorkspace, onDismiss: () -> Unit) {
    var rows by remember { mutableStateOf("3") }
    var columns by remember { mutableStateOf("3") }
    var heading by remember { mutableStateOf(true) }
    var submitting by remember { mutableStateOf(false) }
    val rowCount = rows.toIntOrNull()
    val columnCount = columns.toIntOrNull()
    val valid = rowCount != null && rowCount in 1..50 && columnCount != null && columnCount in 1..20
    val enabled = !submitting && !workspace.busy
    KiyoriAlertDialog(onDismissRequest = { if (!submitting) onDismiss() }, title = { Text("插入表格") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("在原生光标处插入带边框的空表格，允许跨页。已有选中文字将被替换，可通过撤销恢复。")
            KiyoriOutlinedTextField(rows, { if (it.length <= 2 && it.all(Char::isDigit)) rows = it },
                label = { Text("行数 · 1–50") }, singleLine = true, enabled = enabled,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            KiyoriOutlinedTextField(columns, { if (it.length <= 2 && it.all(Char::isDigit)) columns = it },
                label = { Text("列数 · 1–20") }, singleLine = true, enabled = enabled,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(heading, { heading = it }, enabled = enabled)
                Text("首行为标题行")
            }
            workspace.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton(enabled = enabled && valid, onClick = {
            if (submitting || workspace.busy || !valid) return@TextButton
            if (rowCount == null || columnCount == null) return@TextButton
            submitting = true
            val accepted = workspace.executeOfficeCommand(".uno:InsertTable", mapOf(
                "Columns" to DocumentOfficeArgument.ShortNumber(columnCount.toShort()),
                "Rows" to DocumentOfficeArgument.ShortNumber(rowCount.toShort()),
                "Flags" to DocumentOfficeArgument.IntegerNumber(if (heading) 11 else 9),
            )) { failure ->
                submitting = false
                if (failure == null) onDismiss()
            }
            if (!accepted) submitting = false
        }) { Text(if (submitting) "正在插入…" else "插入") }
    }, dismissButton = { TextButton(enabled = !submitting, onClick = onDismiss) { Text("取消") } })
}
