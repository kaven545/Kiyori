package com.kiyori.feature.files.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileManagerSearchRecord
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileManagerTaskRecord
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileManagerActionState
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.FileManagerTransferOutcome
import com.kiyori.feature.files.models.FileManagerTransferState
import com.kiyori.feature.files.models.fileManagerLocationLabel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSegmentedOption
import com.kiyori.ui.components.KiyoriSegmentedPill
import java.text.DateFormat
import java.util.Date

@Composable
fun FileManagerSearchHistoryDrawer(records: List<FileManagerSearchRecord>, error: String?, onDismiss: () -> Unit,
    onOpen: (FileManagerSearchRecord) -> Unit, onDelete: (String?) -> Unit,
) {
    var selected by remember { mutableStateOf<FileManagerSearchRecord?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    FileManagerBrowseDrawer("最近搜索", "", { onDismiss(); selected?.let(onOpen) }) { dismiss ->
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (records.isEmpty()) Text("暂无搜索记录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("${records.size} 条记录", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ confirmClear = true }) { Text("清空") }
        }
        val mist = kiyoriMistBackdropColors()
        records.forEach { record ->
            Surface(
                shape = KiyoriUiShapes.card,
                color = mist.cardFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.clickable { selected = record; dismiss() }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(record.query.ifBlank { "高级搜索" }, style = MaterialTheme.typography.bodyMedium)
                        Text(fileManagerLocationLabel(record.location), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${historyTime(record.time)} · ${record.status} · ${record.total} 项", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton({ onDelete(record.id) }) { Text("删除") }
                }
            }
        }
    }
    if (confirmClear) KiyoriAlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("清空搜索记录？") },
        text = { Text("仅清空历史记录，不影响文件。") },
        confirmButton = { TextButton({ onDelete(null); confirmClear = false }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("清空") } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("取消") } })
}

@Composable
fun FileManagerTaskDrawer(initialRecent: Boolean, records: List<FileManagerTaskRecord>, transfer: FileManagerTransferState,
    action: FileManagerActionState?, writing: Boolean, conflict: Boolean, error: String?, onDismiss: () -> Unit,
    onTransfer: () -> Unit, onDelete: (String?) -> Unit, onOpenLocation: (FileManagerLocation) -> Unit,
    onResetCorruptHistory: (() -> Unit)? = null,
) {
    var recent by remember { mutableStateOf(initialRecent) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmArchiveReset by remember { mutableStateOf(false) }
    val mist = kiyoriMistBackdropColors()
    FileManagerBrowseDrawer("文件任务", "", { onDismiss(); afterClose?.invoke() }) { dismiss ->
        KiyoriSegmentedPill(
            options = listOf(
                KiyoriSegmentedOption(value = false, label = "进行中"),
                KiyoriSegmentedOption(value = true, label = "最近任务"),
            ),
            selectedValue = recent,
            onSelect = { recent = it },
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            if (onResetCorruptHistory != null && !writing) {
                TextButton({ confirmArchiveReset = true }) { Text("归档异常历史并重建空记录") }
            }
        }
        if (!recent) {
            if (transfer.running) {
                Text(if (transfer.move) "移动 · ${transfer.total} 项" else "复制 · ${transfer.total} 项", style = MaterialTheme.typography.titleMedium)
                transfer.source?.let { Text("来源：${fileManagerLocationLabel(it)}") }
                transfer.destination?.let { Text("目标：${fileManagerLocationLabel(it)}") }
                Text(if (conflict) "需要处理同名冲突" else "已处理 ${transfer.results.size}/${transfer.total} · ${transfer.currentName.orEmpty()}")
                LinearProgressIndicator(progress = { transfer.results.size.toFloat() / transfer.total.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                Button({ afterClose = onTransfer; dismiss() }) { Text("查看进度与处理") }
            } else if (writing) {
                Text("文件操作进行中")
                action?.let { Text("${it.currentName.orEmpty()} · 已处理 ${it.results.size}/${it.files.size}") }
                Text("关闭面板可返回当前操作详情。", style = MaterialTheme.typography.bodySmall)
            } else Text("暂无进行中的任务")
        } else {
            val finished = records.filter { it.finishedAt != null }
            if (finished.isEmpty()) Text("暂无最近任务")
            else TextButton({ confirmClear = true }) { Text("清空已结束的任务记录") }
            finished.forEach { record ->
                Surface(
                    shape = KiyoriUiShapes.groupCard,
                    color = mist.cardFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${record.title} · ${record.total} 项", Modifier.fillMaxWidth().clickable { expanded = if (expanded == record.id) null else record.id }, style = MaterialTheme.typography.titleSmall)
                        Text("${historyTime(record.time)} · ${record.status}", style = MaterialTheme.typography.bodySmall)
                        Text(fileManagerLocationLabel(record.source), style = MaterialTheme.typography.bodySmall)
                        record.destination?.let { Text("→ ${fileManagerLocationLabel(it)}", style = MaterialTheme.typography.bodySmall) }
                        TextButton({ expanded = if (expanded == record.id) null else record.id }) { Text(if (expanded == record.id) "收起结果" else "查看结果") }
                        if (expanded == record.id) {
                            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(record.results) { result ->
                                    Column {
                                        Text("${result.name} · ${outcomeLabel(result.outcome, result.stagingPath)}", style = MaterialTheme.typography.bodyMedium)
                                        SelectionContainer {
                                            Column {
                                                result.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                                result.destination?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                                result.stagingPath?.let { Text("需检查暂存/隔离位置：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                                            }
                                        }
                                    }
                                }
                            }
                            if (record.results.size < record.resultCount) Text("保存 ${record.results.size}/${record.resultCount} 项详情；摘要状态按完整批次计算。")
                            if (record.status == "结果待确认") Text("请核对来源与目标；不会自动重新执行。")
                            TextButton({ afterClose = { onOpenLocation(record.source) }; dismiss() }, enabled = !writing) { Text("打开来源位置") }
                            record.destination?.let { target -> TextButton({ afterClose = { onOpenLocation(target) }; dismiss() }, enabled = !writing) { Text("打开目标位置") } }
                            TextButton({ onDelete(record.id) }) { Text("删除记录") }
                        }
                    }
                }
            }
        }
    }
    if (confirmClear) KiyoriAlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("清空任务记录？") },
        text = { Text("不删除文件、不撤销操作，也不取消进行中的任务。") },
        confirmButton = { TextButton({ onDelete(null); confirmClear = false }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("清空") } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("取消") } })
    if (confirmArchiveReset && onResetCorruptHistory != null) KiyoriAlertDialog(
        onDismissRequest = { confirmArchiveReset = false },
        title = { Text("归档异常历史并重建？") },
        text = { Text("将保留原有异常历史文件作为副本并初始化空历史记录，不影响你的普通文件。") },
        confirmButton = { TextButton({ onResetCorruptHistory(); confirmArchiveReset = false }) { Text("归档并重建") } },
        dismissButton = { TextButton({ confirmArchiveReset = false }) { Text("取消") } },
    )
}

private fun historyTime(time: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))
private fun outcomeLabel(outcome: FileManagerTransferOutcome, stagingPath: String? = null) = when {
    outcome == FileManagerTransferOutcome.COMPLETED && stagingPath != null -> "已写入，暂存待检查"
    outcome == FileManagerTransferOutcome.COMPLETED -> "完成"
    outcome == FileManagerTransferOutcome.FAILED -> "失败"
    outcome == FileManagerTransferOutcome.COPIED_SOURCE_RETAINED && stagingPath != null -> "目标已写入，来源清理未完成"
    outcome == FileManagerTransferOutcome.COPIED_SOURCE_RETAINED -> "已复制，来源保留"
    outcome == FileManagerTransferOutcome.SKIPPED -> "已跳过"
    outcome == FileManagerTransferOutcome.NOT_STARTED -> "未执行"
    else -> "结果待确认"
}
