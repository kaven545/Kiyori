package com.kiyori.feature.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriOutlinedTextField

/** 仅保存插入表单；实际内容、命令代际及撤销栈仍由工作台和 Writer 持有。 */
@Composable
internal fun DocumentOfficeTableDialog(workspace: DocumentWorkspace, onDismiss: () -> Unit) {
    val palette = rememberDocumentOfficePalette()
    var rows by rememberSaveable { mutableStateOf("3") }
    var columns by rememberSaveable { mutableStateOf("3") }
    var heading by rememberSaveable { mutableStateOf(true) }
    var submitting by remember { mutableStateOf(false) }
    val rowCount = rows.toIntOrNull()
    val columnCount = columns.toIntOrNull()
    val valid = rowCount != null && rowCount in 1..50 && columnCount != null && columnCount in 1..20
    val enabled = !submitting && !workspace.busy
    val previewRows = (rowCount ?: 0).coerceIn(0, 6)
    val previewCols = (columnCount ?: 0).coerceIn(0, 6)

    KiyoriAlertDialog(onDismissRequest = { if (!submitting) onDismiss() }, title = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("插入表格", Modifier.weight(1f))
            if (valid) {
                Surface(color = palette.accentSoft, shape = KiyoriUiShapes.small) {
                    Text(
                        "$rowCount 行 × $columnCount 列",
                        Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "点选下方方格快速确定行列，或手动输入最大 50 行 × 20 列。已有选中文字将被替换，可通过撤销恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 交互式 6×6 可视化快速选格矩阵
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(KiyoriUiShapes.control)
                    .background(palette.panel)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                for (r in 1..6) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (c in 1..6) {
                            val active = r <= previewRows && c <= previewCols
                            val isHeaderCell = active && heading && r == 1
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(KiyoriUiShapes.extraSmall)
                                    .background(
                                        when {
                                            isHeaderCell -> palette.accent.copy(alpha = 0.28f)
                                            active -> palette.accent.copy(alpha = 0.14f)
                                            else -> palette.card
                                        },
                                    )
                                    .border(
                                        width = if (active) 1.2.dp else 0.8.dp,
                                        color = if (active) palette.accent else palette.border,
                                        shape = KiyoriUiShapes.extraSmall,
                                    )
                                    .semantics { contentDescription = "选择 ${r} 行 ${c} 列" }
                                    .clickable(enabled = enabled) {
                                        rows = r.toString()
                                        columns = c.toString()
                                    },
                            )
                        }
                    }
                }
            }
            // 常用尺寸快捷胶囊
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(2 to 2, 3 to 3, 4 to 4, 5 to 3).forEach { (r, c) ->
                    val selected = rowCount == r && columnCount == c
                    KiyoriCapsuleChip(
                        label = "${r}×${c}",
                        selected = selected,
                        onClick = { rows = r.toString(); columns = c.toString() },
                        enabled = enabled,
                        compact = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = { rows = ((rowCount ?: 1) - 1).coerceIn(1, 50).toString() },
                        enabled = enabled && (rowCount ?: 1) > 1,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) { Icon(Icons.Outlined.Remove, "减少行数", Modifier.size(18.dp)) }
                    KiyoriOutlinedTextField(
                        rows,
                        { if (it.length <= 2 && it.all(Char::isDigit)) rows = it },
                        Modifier.weight(1f),
                        label = { Text("行(1-50)") },
                        singleLine = true,
                        enabled = enabled,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    IconButton(
                        onClick = { rows = ((rowCount ?: 0) + 1).coerceIn(1, 50).toString() },
                        enabled = enabled && (rowCount ?: 0) < 50,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) { Icon(Icons.Outlined.Add, "增加行数", Modifier.size(18.dp)) }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = { columns = ((columnCount ?: 1) - 1).coerceIn(1, 20).toString() },
                        enabled = enabled && (columnCount ?: 1) > 1,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) { Icon(Icons.Outlined.Remove, "减少列数", Modifier.size(18.dp)) }
                    KiyoriOutlinedTextField(
                        columns,
                        { if (it.length <= 2 && it.all(Char::isDigit)) columns = it },
                        Modifier.weight(1f),
                        label = { Text("列(1-20)") },
                        singleLine = true,
                        enabled = enabled,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    IconButton(
                        onClick = { columns = ((columnCount ?: 0) + 1).coerceIn(1, 20).toString() },
                        enabled = enabled && (columnCount ?: 0) < 20,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) { Icon(Icons.Outlined.Add, "增加列数", Modifier.size(18.dp)) }
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(KiyoriUiShapes.small).clickable(enabled = enabled) { heading = !heading }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(heading, { heading = it }, enabled = enabled)
                Column {
                    Text("首行为标题行", style = MaterialTheme.typography.bodyMedium)
                    Text("跨页时自动保持边框与标题行样式", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            workspace.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = {
        KiyoriDialogConfirmButton(
            text = if (submitting) "正在插入…" else "插入",
            onClick = {
                if (submitting || workspace.busy || !valid) return@KiyoriDialogConfirmButton
                if (rowCount == null || columnCount == null) return@KiyoriDialogConfirmButton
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
            },
            enabled = enabled && valid,
            busy = submitting,
        )
    }, dismissButton = {
        KiyoriDialogDismissButton("取消", onDismiss, enabled = !submitting)
    }, properties = DialogProperties(dismissOnBackPress = !submitting, dismissOnClickOutside = !submitting))
}
