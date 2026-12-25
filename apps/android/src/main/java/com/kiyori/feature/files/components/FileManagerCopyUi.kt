package com.kiyori.feature.files.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.core.tools.FileInspectionData
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileManagerConflictAction
import com.kiyori.feature.files.models.FileManagerConflictDecision
import com.kiyori.feature.files.models.FileManagerCopyConflict
import com.kiyori.feature.files.models.FileManagerCopyRequest
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.FileManagerTransferOutcome
import com.kiyori.feature.files.models.FileManagerTransferState
import com.kiyori.feature.files.models.fileManagerLocationLabel
import com.kiyori.feature.files.models.fileManagerTransferError
import com.kiyori.feature.files.utils.formatFileSize
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.text.DateFormat
import java.util.Date

private fun locationLabel(location: FileManagerLocation): String = fileManagerLocationLabel(location)

@Composable
fun FileManagerClipboardBar(count: Int, move: Boolean, canPaste: Boolean, writing: Boolean,
    onPaste: () -> Unit, onClear: () -> Unit) {
    if (count == 0) return
    val mist = kiyoriMistBackdropColors()
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
        Surface(color = mist.chromeFill, contentColor = MaterialTheme.colorScheme.onSurface) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("待${if (move) "移动" else "复制"} $count 项", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = onPaste, enabled = canPaste, shape = KiyoriUiShapes.control) { Text("粘贴到此处") }
                IconButton(onClick = onClear, enabled = !writing) { Icon(Icons.Rounded.Close, "取消待粘贴项目", Modifier.size(20.dp)) }
            }
        }
    }
}

@Composable
fun FileManagerCopyConfirmation(request: FileManagerCopyRequest?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    if (request == null) return
    val verb = if (request.moveRequested) "移动" else "复制"
    val requestError = fileManagerTransferError(request)
    val batchPlan = remember(request) { planFileManagerTransfer(request) }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$verb ${request.files.size} 项") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FileManagerLocationCard("来源", request.source)
                FileManagerLocationCard("目标", request.destination)
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = KiyoriUiShapes.control) {
                    Text(
                        request.files.take(5).joinToString("\n") { it.name } +
                            if (request.files.size > 5) "\n另有 ${request.files.size - 5} 项" else "",
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (batchPlan.duplicateDestinationNames.isNotEmpty()) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f), shape = KiyoriUiShapes.control) {
                        Text(
                            "本批次包含 ${batchPlan.duplicateDestinationNames.size} 个跨目录同名目标，执行时不会覆盖前序成果，遇重名时请选“保留两份”或“跳过”。",
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                if (batchPlan.targetOccupiedBySelectedSources.isNotEmpty()) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f), shape = KiyoriUiShapes.control) {
                        Text(
                            "有 ${batchPlan.targetOccupiedBySelectedSources.size} 个目标路径本身也在本次选中来源中，系统将禁止替换为该路径，防止覆盖尚未处理的源文件。",
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
                Text(
                    if (request.moveRequested) "移动后将移除源文件，遇同名项时询问。" else "复制并保留源文件，遇同名项时询问。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                requestError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { Button(onClick = onConfirm, enabled = requestError == null) { Text("开始$verb") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (requestError == null) "取消" else "重新选择") } },
    )
}

@Composable
fun FileManagerCopyConflictDialog(
    conflict: FileManagerCopyConflict?,
    destination: FileManagerLocation?,
    onResolve: (Long, FileManagerConflictDecision) -> Unit,
    onStop: () -> Unit,
    move: Boolean = false,
) {
    if (conflict == null) return
    var applyToFollowing by rememberSaveable(conflict.id) { mutableStateOf(false) }
    var submitted by remember(conflict.id) { mutableStateOf(false) }
    val verb = if (move) "移动" else "复制"
    fun choose(action: FileManagerConflictAction) {
        if (submitted) return
        submitted = true
        onResolve(conflict.id, FileManagerConflictDecision(action, applyToFollowing))
    }
    KiyoriAlertDialog(
        // Back 明确停止未执行项；外部触摸不意外终止整个批次。
        onDismissRequest = onStop,
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = { Icon(Icons.Rounded.FileCopy, null) },
        title = { Text("${if (conflict.directory) "文件夹" else "文件"}已存在") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("第 ${conflict.index} / ${conflict.total} 项", style = MaterialTheme.typography.labelMedium)
                SelectionContainer { Text(conflict.destinationName, style = MaterialTheme.typography.titleMedium) }
                destination?.let { FileManagerLocationCard("目标目录", it) }
                ConflictMetadata("来自（待写入项）", conflict.source, conflict.loading, path = conflict.sourceDisplayPath)
                ConflictMetadata(
                    "将替换（已存在项）",
                    conflict.existing,
                    conflict.loading,
                    path = destination?.let { fileManagerJoinPath(it.path, conflict.destinationName) },
                )
                if (conflict.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                val explanation = when {
                    conflict.targetIsSelectedSource -> "该目标路径也是本次选中的待处理源文件，已禁止替换，请选择“保留两份”或“跳过”。"
                    conflict.batchPublishedTarget -> "该目标已由本批次前序项目写入，为避免覆盖前序成果已禁止替换，请选择“保留两份”或“跳过”。"
                    conflict.sameLocation -> "来源和目标相同，可跳过或保留两份。"
                    conflict.error != null -> "${conflict.error}，可跳过或保留两份。"
                    conflict.source != null && conflict.existing != null && conflict.source.directory != conflict.existing.directory -> "类型不同，无法替换。"
                    conflict.directory -> "替换将清空目标文件夹原有内容。"
                    else -> "替换将覆盖现有文件，保留两份会自动编号。"
                }
                Text(explanation, style = MaterialTheme.typography.bodySmall,
                    color = if (conflict.directory || conflict.error != null || conflict.batchPublishedTarget || conflict.targetIsSelectedSource) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { choose(FileManagerConflictAction.REPLACE) },
                    enabled = conflict.canReplace && !submitted, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text("${verb}并替换")
                }
                OutlinedButton(onClick = { choose(FileManagerConflictAction.SKIP) }, enabled = !submitted,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) { Text("跳过") }
                Button(onClick = { choose(FileManagerConflictAction.KEEP_BOTH) }, enabled = !submitted,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) { Text("保留两份") }
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).toggleable(value = applyToFollowing, enabled = !submitted,
                    role = Role.Checkbox, onValueChange = { applyToFollowing = it }), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = applyToFollowing, onCheckedChange = null)
                    Text(
                        "对其余${if (conflict.directory) "文件夹" else "文件"}冲突应用相同操作（不覆盖本批已写入内容）",
                        Modifier.padding(start = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onStop) { Text("停止任务") } },
    )
}

@Composable
private fun ConflictMetadata(label: String, info: FileInspectionData?, loading: Boolean, path: String? = null) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = KiyoriUiShapes.control) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!path.isNullOrBlank()) {
                SelectionContainer {
                    Text(path, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(if (info == null) { if (loading) "读取中…" else "不可用" } else {
                val time = if (info.modified > 0) DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(info.modified)) else "时间未知"
                "$time · ${formatFileSize(info.bytes)} · ${if (info.directory) "文件夹" else "文件"}"
            }, style = MaterialTheme.typography.bodySmall)
            if (info?.directory == true) Text("${info.files} 文件 · ${(info.directories - 1).coerceAtLeast(0)} 子文件夹", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileManagerTransferDetails(
    visible: Boolean,
    state: FileManagerTransferState,
    onDismiss: () -> Unit,
    onStop: () -> Unit,
    onOpenDestination: () -> Unit,
) {
    if (!visible || state.total == 0) return
    val mist = kiyoriMistBackdropColors()
    val title = if (state.running) (if (state.move) "正在移动" else "正在复制") else (if (state.move) "移动结果" else "复制结果")
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = title,
            onClose = dismissDrawer,
            scrollableContent = false,
            footer = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!state.running && state.results.any { it.outcome in setOf(FileManagerTransferOutcome.COMPLETED, FileManagerTransferOutcome.COPIED_SOURCE_RETAINED) }) {
                        OutlinedButton(onClick = onOpenDestination, shape = KiyoriUiShapes.control, modifier = Modifier.fillMaxWidth()) {
                            Text("查看目标目录")
                        }
                    }
                    TextButton(onClick = dismissDrawer, shape = KiyoriUiShapes.control, modifier = Modifier.align(Alignment.End)) {
                        Text(if (state.running) "继续浏览" else "关闭")
                    }
                }
            },
        ) {
            Column(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.destination?.let {
                    Text(locationLabel(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (state.running) {
                    LinearProgressIndicator(progress = { state.results.size.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
                    Text(if (state.stopRequested) "正在等待当前项目完成，随后停止" else
                        "已处理 ${state.results.size}/${state.total} · ${state.currentName ?: "准备中"}")
                    TextButton(onClick = onStop, enabled = !state.stopRequested, shape = KiyoriUiShapes.control) { Text("完成当前项后停止") }
                } else {
                    // FILE-05: 携带未清理暂存路径的条目计入需检查，不再隐藏在已完成计数中。
                    val completed = state.results.count { it.outcome == FileManagerTransferOutcome.COMPLETED && it.stagingPath == null }
                    val skipped = state.results.count { it.outcome == FileManagerTransferOutcome.SKIPPED && it.stagingPath == null }
                    val notStarted = state.results.count { it.outcome == FileManagerTransferOutcome.NOT_STARTED }
                    val attention = state.results.size - completed - skipped - notStarted
                    Text("完成 $completed · 跳过 $skipped · 未执行 $notStarted · 需检查 $attention", style = MaterialTheme.typography.bodyMedium)
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.results.indices.toList(), key = { index -> "$index:${state.results[index].name}" }) { index ->
                        val item = state.results[index]
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleSmall)
                            val label = when {
                                item.outcome == FileManagerTransferOutcome.COMPLETED && item.stagingPath != null -> "已写入目标，暂存清理待检查"
                                item.outcome == FileManagerTransferOutcome.COMPLETED -> "已完成"
                                item.outcome == FileManagerTransferOutcome.FAILED -> "失败"
                                item.outcome == FileManagerTransferOutcome.COPIED_SOURCE_RETAINED && item.stagingPath != null -> "目标已写入，来源清理未完成"
                                item.outcome == FileManagerTransferOutcome.COPIED_SOURCE_RETAINED -> "已复制，源仍保留"
                                item.outcome == FileManagerTransferOutcome.SKIPPED -> "已跳过"
                                item.outcome == FileManagerTransferOutcome.NOT_STARTED -> "未执行"
                                else -> "结果未确认"
                            }
                            Text(label + (item.message?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
                            SelectionContainer {
                                Column {
                                    item.destination?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                    item.stagingPath?.let { Text("需检查暂存/隔离位置：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                                }
                            }
                            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                        }
                    }
                }
            }
        }
    }
}
