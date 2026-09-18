package com.ai.assistance.operit.ui.features.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes

@Composable
internal fun DocumentWindowsScreen(workspace: DocumentWorkspace, onBack: () -> Unit, onContinue: () -> Unit,
    onCreate: () -> Unit, modifier: Modifier = Modifier) {
    var closed by rememberSaveable { mutableStateOf(false) }
    var closing by remember { mutableStateOf<WorkspaceDocument?>(null) }
    var clearHistory by remember { mutableStateOf(false) }
    var discardDraft by remember { mutableStateOf(false) }
    val opened = workspace.openedDocuments
    val history = workspace.recentlyClosed
    val protection = officeProtectionState(workspace)
    val operating = workspace.busy || protection.operating
    val needsRecovery = workspace.document?.needsRecovery == true || protection.requiresConfirmation
    val recovery = workspace.document == null && workspace.recoveryAvailable
    BackHandler(onBack = onBack)
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WindowTab("已打开", opened.size + if (recovery) 1 else 0, !closed, { closed = false }, Modifier.weight(1f))
            WindowTab("最近关闭", history.size, closed, { closed = true }, Modifier.weight(1f))
        }
        workspace.error?.let { DocumentFeedback(it, true, workspace::dismissError) }
        workspace.message?.let { DocumentFeedback(it, false, workspace::dismissMessage) }
        if (needsRecovery) Text("带未保存或待确认状态的文档仍保留在已打开中。切换前请先处理修改。",
            Modifier.padding(horizontal = 18.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!closed && recovery) item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("待恢复的未保存文档", style = MaterialTheme.typography.titleSmall)
                        Text("上次会话留下了私有草稿，请先恢复或明确丢弃。", style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(onClick = workspace::restoreDraft, enabled = !operating) { Text("恢复草稿") }
                            TextButton(onClick = { discardDraft = true }, enabled = !operating) { Text("丢弃草稿") }
                        }
                    }
                }
            }
            if ((!closed && opened.isEmpty() && !recovery) || (closed && history.isEmpty())) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(if (closed) Icons.Outlined.History else Icons.Outlined.Description, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
                    Text(if (closed) "暂无最近关闭的文档" else "暂无已打开的文档", style = MaterialTheme.typography.titleMedium)
                    Text(if (closed) "关闭记录可重新读取源文件，不恢复已丢弃修改。" else "返回工作台搜索、打开或新建文档。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (closed) items(history, key = { it.recordKey() }) { row ->
                WindowCard(workspace, row, null, false, "重新打开", enabled = !operating, onClick = {
                    workspace.open(row.source, row.name, row.environment)
                    if (workspace.document?.source == row.source && workspace.document?.environment == row.environment) onContinue()
                })
            } else items(opened, key = { it.id }) { document ->
                val active = workspace.document?.id == document.id
                val label = when {
                    document.saveUnknown || active && protection.uncertain -> "保存结果待确认"
                    document.dirty || active && protection.requiresConfirmation -> "未保存修改"
                    active && workspace.officeOpenError != null -> "打开失败 · 查看原因"
                    active -> "当前文档"
                    else -> "已打开"
                }
                WindowCard(workspace, RecentDocument(document.name, document.source, document.environment, document.section), document,
                    active, label, !operating, onClick = {
                        if (active) onContinue() else workspace.open(document.source, document.name, document.environment)
                    }, onClose = {
                        if (active && needsRecovery) closing = document else workspace.closeOpened(document.id)
                    })
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text("返回工作台") }
            if (closed) DocumentIconButton("清空最近关闭", Icons.Outlined.DeleteSweep, history.isNotEmpty() && !operating) { clearHistory = true }
            else DocumentIconButton("新建文档", Icons.Outlined.Add, !operating && !needsRecovery && !recovery && workspace.settingsReady) { onCreate() }
        }
    }
    closing?.let { document ->
        AlertDialog(onDismissRequest = { closing = null }, title = { Text("关闭 ${document.name}？") },
            text = { Text("此文档有未保存修改或待确认操作。关闭将放弃当前会话；原文件保持不变，最近关闭只能重新读取源文件。") },
            confirmButton = { TextButton(onClick = { workspace.clearDocument(true); closing = null }, enabled = !operating) { Text("放弃并关闭") } },
            dismissButton = { Row {
                TextButton(onClick = { closing = null; onContinue() }) { Text("继续处理") }
                TextButton(onClick = { closing = null }) { Text("取消") }
            } })
    }
    if (clearHistory) AlertDialog(onDismissRequest = { clearHistory = false }, title = { Text("清空最近关闭？") },
        text = { Text("只移除关闭记录，原文件、最近打开和收藏保持不变。") },
        confirmButton = { TextButton(onClick = { workspace.clearRecentlyClosed(); clearHistory = false }) { Text("清空记录") } },
        dismissButton = { TextButton(onClick = { clearHistory = false }) { Text("取消") } })
    if (discardDraft) AlertDialog(onDismissRequest = { discardDraft = false }, title = { Text("丢弃未保存草稿？") },
        text = { Text("草稿中的修改将无法恢复，原文件保持不变。") },
        confirmButton = { TextButton(onClick = { workspace.clearDocument(true); discardDraft = false }, enabled = !operating) { Text("丢弃草稿") } },
        dismissButton = { TextButton(onClick = { discardDraft = false }) { Text("取消") } })
}

@Composable
private fun WindowTab(title: String, count: Int, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Surface(onClick = onClick, modifier = modifier, shape = KiyoriUiShapes.control,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text("$count 份文档", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WindowCard(workspace: DocumentWorkspace, row: RecentDocument, document: WorkspaceDocument?, active: Boolean,
    label: String, enabled: Boolean, onClick: () -> Unit, onClose: (() -> Unit)? = null) {
    Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (active) 2.dp else 1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
        Column {
            Box(Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)) {
                DocumentFirstPage(workspace, row, document)
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(vertical = 10.dp)) {
                    Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(label, style = MaterialTheme.typography.labelSmall, color = if (document?.needsRecovery == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (onClose != null) DocumentIconButton("关闭 ${row.name}", Icons.Outlined.Close, enabled, onClose)
                else Spacer(Modifier.width(12.dp))
            }
        }
    }
}
