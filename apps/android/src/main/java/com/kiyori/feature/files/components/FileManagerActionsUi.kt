package com.kiyori.feature.files.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileManagerActionKind
import com.kiyori.feature.files.models.FileManagerActionState
import com.kiyori.feature.files.models.FileManagerCopyRequest
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.FileManagerTransferDraft
import com.kiyori.feature.files.models.FileManagerTransferOutcome
import com.kiyori.feature.files.models.fileManagerBatchRenameError
import com.kiyori.feature.files.models.fileManagerBatchRenameName
import com.kiyori.feature.files.models.fileManagerJoinPath
import com.kiyori.feature.files.models.fileManagerLocationLabel
import com.kiyori.feature.files.models.fileManagerNameError
import com.kiyori.feature.files.models.fileManagerTransferError
import com.kiyori.feature.files.utils.formatFileSize
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.text.SimpleDateFormat
import java.util.Date

@Composable
internal fun FileManagerLocationCard(label: String, location: FileManagerLocation) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = KiyoriUiShapes.control) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer {
                Text(fileManagerLocationLabel(location), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun FileManagerDestinationDialog(draft: FileManagerTransferDraft?, onBrowse: () -> Unit, onOther: () -> Unit, onDismiss: () -> Unit) {
    if (draft == null) return
    val verb = if (draft.move) "移动" else "复制"
    val otherError = fileManagerTransferError(FileManagerCopyRequest(draft.files, draft.source, draft.other, draft.move))
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("$verb · 选择目标") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("已选 ${draft.files.size} 项：${draft.files.take(3).joinToString("、") { it.displayName } + if (draft.files.size > 3) " 等" else ""}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FileManagerLocationCard("来源", draft.source)
            OutlinedButton(onClick = onOther, enabled = otherError == null, modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) {
                Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("另一栏目录", style = MaterialTheme.typography.labelLarge)
                    Text(fileManagerLocationLabel(draft.other), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            otherError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { Button(onClick = onBrowse) { Text("浏览目录") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
fun FileManagerActionDialog(
    state: FileManagerActionState?, canWrite: Boolean, onDismiss: () -> Unit,
    onNameChange: (String) -> Unit, onConfirm: () -> Unit, onInspect: (Boolean) -> Unit,
    onStop: () -> Unit, onOpenRecycleBin: () -> Unit,
    onPermanentDeleteChange: (Boolean) -> Unit = {},
    archiveOptions: (@Composable (FileManagerActionState) -> Unit)? = null, onCopyText: (String) -> Unit,
) {
    if (state == null) return
    val linuxDelete = state.kind == FileManagerActionKind.DELETE && state.location.environment == "linux"
    val purge = state.kind == FileManagerActionKind.PURGE || linuxDelete || (state.kind == FileManagerActionKind.DELETE && state.permanentDelete)
    val write = state.kind !in setOf(FileManagerActionKind.PROPERTIES, FileManagerActionKind.TOOLS)
    val hasResults = state.results.isNotEmpty()
    val finished = hasResults && !state.running
    val title = when (state.kind) {
        FileManagerActionKind.DELETE -> if (purge) "永久删除" else "删除"
        FileManagerActionKind.RESTORE -> "恢复"
        FileManagerActionKind.PURGE -> "永久删除"
        FileManagerActionKind.RENAME -> if (state.files.size > 1) "批量重命名" else "重命名"
        FileManagerActionKind.ZIP -> if (state.shareAfter) "压缩并分享" else "压缩为 ZIP"
        FileManagerActionKind.EXTRACT -> "解压"
        FileManagerActionKind.PROPERTIES -> "属性"
        FileManagerActionKind.TOOLS -> "文件信息"
    }
    val nameInput = state.kind in setOf(FileManagerActionKind.RENAME, FileManagerActionKind.ZIP, FileManagerActionKind.EXTRACT) &&
        !(state.kind == FileManagerActionKind.EXTRACT && (state.files.size > 1 || state.archiveIntoDirectory))
    val nameError = if (!nameInput) null else if (state.kind == FileManagerActionKind.RENAME)
        fileManagerBatchRenameError(state.files, state.outputName) else fileManagerNameError(state.outputName)
            ?: if (state.kind == FileManagerActionKind.ZIP && !state.outputName.endsWith(".zip", true)) "需以 .zip 结尾" else null
    val completedCount = state.results.count { it.outcome == FileManagerTransferOutcome.COMPLETED }
    val resultTitle = when {
        state.completed -> "已完成"
        state.unknown -> "部分需检查"
        state.stopRequested -> "已停止"
        completedCount > 0 -> "部分完成"
        else -> "未完成"
    }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = !state.running, dismissOnClickOutside = !write || finished,
            securePolicy = if (state.kind in setOf(FileManagerActionKind.ZIP, FileManagerActionKind.EXTRACT)) androidx.compose.ui.window.SecureFlagPolicy.SecureOn
                else androidx.compose.ui.window.SecureFlagPolicy.Inherit),
        icon = { KiyoriFolderIcon(when {
            state.completed -> Icons.Rounded.CheckCircleOutline
            finished -> Icons.Rounded.Info
            purge -> Icons.Rounded.DeleteForever
            state.kind == FileManagerActionKind.DELETE -> Icons.Rounded.DeleteOutline
            state.kind == FileManagerActionKind.RESTORE -> Icons.Rounded.Restore
            else -> Icons.Rounded.FolderOpen
        }, null, tint = if (purge) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) },
        title = { Text(if (finished) resultTitle else title) },
        text = { LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (finished) "$title · $completedCount/${if (state.kind == FileManagerActionKind.ZIP) 1 else state.files.size} 项" else "${state.files.size} 项" +
                        if (state.inspections.isNotEmpty()) " · ${formatFileSize(state.inspections.values.sumOf { it.bytes })}" else "",
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    if (state.loading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("正在读取信息…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (state.running) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("进度 ${state.results.size}/${if (state.kind == FileManagerActionKind.ZIP) 1 else state.files.size} · ${state.currentName.orEmpty()}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.stopRequested) Text("等待当前项完成后停止", style = MaterialTheme.typography.bodySmall)
                        if (state.files.size > 1 && state.kind != FileManagerActionKind.ZIP)
                            TextButton(onClick = onStop, enabled = !state.stopRequested) { Text("停止后续项") }
                    }
                    if (!finished && !hasResults) {
                        if (state.kind == FileManagerActionKind.DELETE && !linuxDelete) {
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = if (state.permanentDelete) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = if (state.permanentDelete) BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)) else null,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .toggleable(
                                            value = state.permanentDelete,
                                            enabled = !state.running && !state.unknown,
                                            role = Role.Checkbox,
                                            onValueChange = onPermanentDeleteChange,
                                        )
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Checkbox(
                                        checked = state.permanentDelete,
                                        onCheckedChange = null,
                                        enabled = !state.running && !state.unknown,
                                        colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.error),
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            "永久删除",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = if (state.permanentDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            "直接彻底删除，不移入回收站",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (state.permanentDelete) MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        val explanation = when (state.kind) {
                            FileManagerActionKind.DELETE -> if (purge) "将直接彻底删除，无法恢复。" else "将移至回收站。恢复时需要原目录可用，且不能有同名项目。"
                            FileManagerActionKind.PURGE -> "将彻底删除，无法恢复。"
                            FileManagerActionKind.RESTORE -> "恢复到原目录，不覆盖同名文件。"
                            else -> null
                        }
                        explanation?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                            color = if (purge) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    state.error?.let { error ->
                        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = KiyoriUiShapes.control) {
                            SelectionContainer { Text(error, Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer) }
                        }
                        if (!hasResults && !state.running && !state.loading && !state.unknown)
                            TextButton(onClick = { onInspect(false) }) { Text("重新检查") }
                    }
                    if (state.unknown) Text("请核对目录或回收站中的实际文件。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    if (finished && state.kind == FileManagerActionKind.DELETE && !purge && completedCount > 0)
                        OutlinedButton(onClick = onOpenRecycleBin, modifier = Modifier.fillMaxWidth()) { Text("查看回收站") }
                }
            }
            if (!finished) {
                item { FileManagerLocationCard("目录", state.location) }
                items(state.files, key = { it.name }) { file ->
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = KiyoriUiShapes.control) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(file.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            // FILE-11: 所有回收站条目（含彻底删除 PURGE）均展示原路径，便于辨别不同目录的同名文件。
                            if (!write || file.recycledOriginalPath != null || file.name != file.displayName) SelectionContainer {
                                Text(file.recycledOriginalPath ?: fileManagerJoinPath(state.location.path, file.name),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            state.inspections[file.name]?.let { info ->
                                Text("${if (info.directory) "文件夹" else "文件"} · ${formatFileSize(info.bytes)}" +
                                    if (info.directory) " · ${info.files} 文件，${(info.directories - 1).coerceAtLeast(0)} 子文件夹" else "",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (!write) {
                                    Text("修改：${SimpleDateFormat("yyyy-MM-dd HH:mm", androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(Date(info.modified))}",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("权限：${if (info.readable) "可读" else "不可读"} / ${if (info.writable) "可写" else "只读"}",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (!info.directory && state.files.size == 1 && info.sha256 == null)
                                        OutlinedButton(onClick = { onInspect(true) }, enabled = !state.loading, modifier = Modifier.padding(top = 4.dp)) { Text("计算 SHA-256") }
                                    info.sha256?.let { hash ->
                                        SelectionContainer { Text(hash, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                        TextButton(onClick = { onCopyText(hash) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text("复制 SHA-256") }
                                    }
                                }
                            }
                        }
                    }
                }
                if (nameInput && !hasResults) item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        KiyoriOutlinedTextField(state.outputName, onNameChange, modifier = Modifier.fillMaxWidth(),
                            label = { Text(when (state.kind) { FileManagerActionKind.RENAME -> "名称模板"; FileManagerActionKind.EXTRACT -> "目标文件夹"; else -> "压缩包名称" }) },
                            singleLine = true, enabled = !state.running && !state.unknown, isError = nameError != null,
                            supportingText = nameError?.let { err -> { Text(err) } })
                        if (state.kind == FileManagerActionKind.RENAME) {
                            Text("{name} 原名 · {ext} 扩展名 · {n} 序号", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (nameError == null) {
                                val renamedCount = state.files.withIndex().count { (idx, f) ->
                                    fileManagerBatchRenameName(f, idx, state.outputName) != f.name.substringAfterLast('/')
                                }
                                val unchangedCount = state.files.size - renamedCount
                                if (unchangedCount > 0) {
                                    Text(
                                        "将重命名 $renamedCount 项 · 无需更改 $unchangedCount 项（自动跳过）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                state.files.take(5).forEachIndexed { index, file ->
                                    val nextName = fileManagerBatchRenameName(file, index, state.outputName)
                                    val unchanged = nextName == file.name.substringAfterLast('/')
                                    Text(
                                        if (unchanged) "${file.displayName}（保持不变）" else "${file.displayName} → $nextName",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (state.kind in setOf(FileManagerActionKind.ZIP, FileManagerActionKind.EXTRACT)) item { archiveOptions?.invoke(state) }
            }
            items(state.results) { result ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = KiyoriUiShapes.control) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(result.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(when (result.outcome) {
                                FileManagerTransferOutcome.COMPLETED -> "完成"
                                FileManagerTransferOutcome.UNKNOWN -> "需检查"
                                FileManagerTransferOutcome.NOT_STARTED -> "未执行"
                                FileManagerTransferOutcome.SKIPPED -> "已跳过"
                                else -> "失败"
                            }, style = MaterialTheme.typography.labelSmall,
                                color = if (result.outcome == FileManagerTransferOutcome.FAILED || result.outcome == FileManagerTransferOutcome.UNKNOWN) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        }
                        SelectionContainer { Column {
                            result.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            result.destination?.let { Text("目标：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            result.stagingPath?.let { Text("暂存：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                        } }
                    }
                }
            }
            if (finished || state.error != null || state.kind == FileManagerActionKind.TOOLS) item {
                TextButton(onClick = { onCopyText(buildString {
                    appendLine(title); appendLine(fileManagerLocationLabel(state.location))
                    state.files.forEach { appendLine(it.recycledOriginalPath ?: fileManagerJoinPath(state.location.path, it.name)); it.fullPath?.let { path -> appendLine(path) } }
                    state.error?.let { appendLine(it) }
                    state.results.forEach { appendLine("${it.name}: ${it.outcome} ${it.message.orEmpty()}"); it.stagingPath?.let { path -> appendLine(path) } }
                }) }) { Text(if (finished || state.error != null) "复制详情" else "复制路径") }
            }
        } },
        confirmButton = {
            if (write && !finished) Button(onClick = onConfirm,
                enabled = canWrite && !state.loading && !state.running && !state.unknown && !hasResults && state.inspections.size == state.files.size && state.error == null && nameError == null &&
                    state.archivePassword.length <= com.kiyori.data.preferences.ArchivePasswordVault.MAX_PASSWORD_LENGTH &&
                    state.archivePasswordConfirmation.length <= com.kiyori.data.preferences.ArchivePasswordVault.MAX_PASSWORD_LENGTH &&
                    (state.kind != FileManagerActionKind.ZIP || state.archivePassword == state.archivePasswordConfirmation),
                colors = if (purge) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors()) {
                Text(if (state.running) "执行中…" else when (state.kind) {
                    FileManagerActionKind.DELETE -> if (purge) "永久删除" else "移至回收站"
                    FileManagerActionKind.PURGE -> "永久删除"
                    FileManagerActionKind.RESTORE -> "恢复"
                    FileManagerActionKind.RENAME -> "重命名"
                    FileManagerActionKind.EXTRACT -> "解压"
                    else -> "压缩"
                })
            } else TextButton(onClick = onDismiss) { Text(if (state.completed) "完成" else "关闭") }
        },
        dismissButton = { if (write && !finished) TextButton(onClick = onDismiss, enabled = !state.running) { Text("取消") } },
    )
}
