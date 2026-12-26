package com.kiyori.feature.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem
import com.kiyori.ui.components.KiyoriEmptyState
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriStatusChip

@Composable
internal fun DocumentWindowsScreen(workspace: DocumentWorkspace, onBack: () -> Unit, onContinue: () -> Unit,
    onCreate: () -> Unit, modifier: Modifier = Modifier) {
    var closed by rememberSaveable { mutableStateOf(false) }
    var closing by remember { mutableStateOf<WorkspaceDocument?>(null) }
    var clearHistory by remember { mutableStateOf(false) }
    var closeAll by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<RecentDocument?>(null) }
    var discardDraft by remember { mutableStateOf(false) }
    val opened = workspace.openedDocuments
    val history = workspace.recentlyClosed
    val protection = officeProtectionState(workspace)
    val operating = workspace.busy || protection.operating
    val needsRecovery = workspace.document?.needsRecovery == true || protection.requiresConfirmation
    val recovery = workspace.document == null && workspace.recoveryAvailable
    // 两个范围分别保存滚动位置，关闭卡片不会把另一个页签的列表顶走。
    val openedScroll = rememberLazyGridState()
    val closedScroll = rememberLazyGridState()
    val mist = kiyoriMistBackdropColors()
    BackHandler(onBack = onBack)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    com.kiyori.design.theme.KiyoriLiquidGlassBackdropBox(
        modifier = modifier.fillMaxSize(),
        content = {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).kiyoriMistBackdrop(mist)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    KiyoriSegmentedPill(
                        segments = listOf(
                            false to "已打开 ${opened.size + if (recovery) 1 else 0}",
                            true to "最近关闭 ${history.size}",
                        ),
                        selected = closed,
                        enabled = true,
                        onSelect = { closed = it },
                    )
                }
                workspace.error?.let { DocumentFeedback(it, true, workspace::dismissError) }
                workspace.message?.let { DocumentFeedback(it, false, workspace::dismissMessage) }
                if (needsRecovery) {
                    KiyoriInlineNotice(
                        title = "存在未保存或待确认修改",
                        message = "带未保存或待确认状态的文档仍保留在已打开中。切换前请先处理修改。",
                        icon = Icons.Outlined.Info,
                        tone = KiyoriSemanticTone.ORANGE,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                LazyVerticalGrid(
                    GridCells.Adaptive(150.dp),
                    Modifier.weight(1f).fillMaxWidth(),
                    state = if (closed) closedScroll else openedScroll,
                    contentPadding = PaddingValues(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!closed && recovery) item(span = { GridItemSpan(maxLineSpan) }) {
                        KiyoriInlineNotice(
                            title = "待恢复的未保存文档",
                            message = "上次会话留下了私有草稿，请先恢复或明确丢弃。",
                            icon = Icons.Outlined.RestorePage,
                            tone = KiyoriSemanticTone.ORANGE,
                            actionLabel = "恢复草稿",
                            onAction = if (!operating) workspace::restoreDraft else null,
                            onDismiss = if (!operating) { { discardDraft = true } } else null,
                        )
                    }
                    if ((!closed && opened.isEmpty() && !recovery) || (closed && history.isEmpty())) item(span = { GridItemSpan(maxLineSpan) }) {
                        DocumentEmptyState(if (closed) Icons.Outlined.History else Icons.Outlined.Description,
                            if (closed) "暂无最近关闭的文档" else "暂无已打开的文档",
                            if (closed) "关闭记录可重新读取源文件，不恢复已丢弃修改。" else "返回工作台搜索、打开或新建文档。")
                    }
                    if (closed) itemsIndexed(history, key = { _, row -> row.recordKey() }) { index, row ->
                        WindowCard(workspace, row, null, index + 1, false, "重新打开", enabled = !operating && workspace.settingsReady, onClick = {
                            workspace.open(row.source, row.name, row.environment)
                            if (workspace.document?.source == row.source && workspace.document?.environment == row.environment) onContinue()
                        }, onClose = { removing = row }, closeLabel = "移除 ${row.name} 的关闭记录")
                    } else itemsIndexed(opened, key = { _, document -> document.id }) { index, document ->
                        val active = workspace.document?.id == document.id
                        val label = when {
                            document.saveUnknown || active && protection.uncertain -> "保存结果待确认"
                            document.dirty || active && protection.requiresConfirmation -> "未保存修改"
                            active && workspace.officeOpenError != null -> "打开失败 · 查看原因"
                            active -> "当前文档"
                            else -> "已打开"
                        }
                        WindowCard(workspace, RecentDocument(document.name, document.source, document.environment, document.section), document,
                            index + 1, active, label, !operating, onClick = {
                                if (active) onContinue() else workspace.open(document.source, document.name, document.environment)
                            }, onClose = {
                                if (active && needsRecovery) closing = document else workspace.closeOpened(document.id)
                            })
                    }
                }
            }
        },
        overlay = {
            KiyoriFloatingCapsuleBottomBar(
                modifier = Modifier.align(Alignment.BottomCenter),
                windowInsets = WindowInsets(0, 0, 0, 0),
            ) {
                WindowBottomAction("返回工作台", "返回", Icons.AutoMirrored.Outlined.ArrowBack, true, onBack)
                WindowBottomAction("新建文档", "新建文档", Icons.Outlined.Add, !operating && !needsRecovery && !recovery && workspace.settingsReady, onCreate, prominent = true)
                WindowBottomAction(
                    if (closed) "清空最近关闭" else "关闭全部窗口",
                    if (closed) "清空记录" else "关闭全部",
                    Icons.Outlined.DeleteSweep,
                    (if (closed) history.isNotEmpty() else opened.isNotEmpty()) && !operating && workspace.settingsReady,
                    { if (closed) clearHistory = true else closeAll = true },
                    destructive = true,
                )
            }
        },
    )
    }
    if (closeAll) KiyoriAlertDialog(onDismissRequest = { closeAll = false }, title = { Text("关闭全部 ${opened.size} 个窗口？") },
        text = { Text(if (needsRecovery) "当前文档有未保存修改或待确认操作。放弃并关闭会丢弃这些修改；最近关闭只能重新读取原文件。" else
            "关闭后可以从最近关闭重新打开源文件，原文件和收藏保持不变。") },
        confirmButton = { TextButton({ workspace.clearDocument(discard = needsRecovery, closeAll = true); closeAll = false }, enabled = !operating) {
            Text(if (needsRecovery) "放弃并关闭全部" else "关闭全部", color = MaterialTheme.colorScheme.error)
        } }, dismissButton = { Row {
            if (needsRecovery) TextButton({ closeAll = false; onContinue() }) { Text("继续处理") }
            TextButton({ closeAll = false }) { Text("取消") }
        } })
    removing?.let { row -> KiyoriAlertDialog(onDismissRequest = { removing = null }, title = { Text("移除关闭记录？") },
        text = { Text("${row.name}\n仅移除此关闭记录，原文件、最近打开和收藏保持不变。") },
        confirmButton = { TextButton({ workspace.removeRecentlyClosed(row); removing = null }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("移除记录") } },
        dismissButton = { TextButton({ removing = null }) { Text("取消") } }) }
    closing?.let { document ->
        KiyoriAlertDialog(onDismissRequest = { closing = null }, title = { Text("关闭 ${document.name}？") },
            text = { Text("此文档有未保存修改或待确认操作。关闭将放弃当前会话；原文件保持不变，最近关闭只能重新读取源文件。") },
            confirmButton = { TextButton(onClick = { workspace.clearDocument(true); closing = null }, enabled = !operating) { Text("放弃并关闭") } },
            dismissButton = { Row {
                TextButton(onClick = { closing = null; onContinue() }) { Text("继续处理") }
                TextButton(onClick = { closing = null }) { Text("取消") }
            } })
    }
    if (clearHistory) KiyoriAlertDialog(onDismissRequest = { clearHistory = false }, title = { Text("清空最近关闭？") },
        text = { Text("只移除关闭记录，原文件、最近打开和收藏保持不变。") },
        confirmButton = { TextButton(onClick = { workspace.clearRecentlyClosed(); clearHistory = false }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("清空记录") } },
        dismissButton = { TextButton(onClick = { clearHistory = false }) { Text("取消") } })
    if (discardDraft) KiyoriAlertDialog(onDismissRequest = { discardDraft = false }, title = { Text("丢弃未保存草稿？") },
        text = { Text("草稿中的修改将无法恢复，原文件保持不变。") },
        confirmButton = { TextButton(onClick = { workspace.clearDocument(true); discardDraft = false }, enabled = !operating) { Text("丢弃草稿") } },
        dismissButton = { TextButton(onClick = { discardDraft = false }) { Text("取消") } })
}

@Composable
internal fun DocumentScopeTab(title: String, count: Int, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.selectable(selected, role = Role.Tab, onClick = onClick).heightIn(min = 48.dp).padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(count.toString(), style = MaterialTheme.typography.labelSmall, color = tint)
        }
        Box(Modifier.width(48.dp).height(if (selected) 3.dp else 2.dp).background(tint.copy(alpha = if (selected) 1f else .32f), CircleShape))
    }
}

@Composable
private fun WindowCard(workspace: DocumentWorkspace, row: RecentDocument, document: WorkspaceDocument?, number: Int, active: Boolean,
    label: String, enabled: Boolean, onClick: () -> Unit, onClose: () -> Unit, closeLabel: String = "关闭 ${row.name}") {
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .kiyoriGlassCardEdge(20.dp, mistColors)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = KiyoriUiShapes.groupCard,
        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .42f) else mistColors.cardFill,
        border = if (active) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column {
            Box {
                DocumentFirstPage(workspace, row, opened = document)
                Surface(Modifier.align(Alignment.TopStart).padding(8.dp).size(28.dp), shape = CircleShape,
                    color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
                    Box(contentAlignment = Alignment.Center) { Text(number.toString(), style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium), fontWeight = FontWeight.Bold) }
                }
                Surface(Modifier.align(Alignment.TopEnd).padding(4.dp).size(48.dp), shape = CircleShape,
                    color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = .9f), contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
                    IconButton(onClose, enabled = enabled) { Icon(Icons.Outlined.Close, closeLabel, Modifier.size(20.dp)) }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                KiyoriStatusChip(
                    text = label,
                    tone = when {
                        document?.needsRecovery == true -> KiyoriSemanticTone.RED
                        active -> KiyoriSemanticTone.BLUE
                        else -> null
                    },
                )
                Text(row.sourceLabel(), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun DocumentEmptyState(icon: ImageVector, title: String, description: String) {
    KiyoriEmptyState(
        title = title,
        icon = icon,
        tone = KiyoriSemanticTone.BLUE,
        message = description,
    )
}

@Composable
private fun RowScope.WindowBottomAction(
    contentDescription: String,
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    prominent: Boolean = false,
    destructive: Boolean = false,
) {
    val tint = when {
        destructive -> MaterialTheme.colorScheme.error
        prominent -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    KiyoriFloatingCapsuleBottomBarItem(
        contentDescription = contentDescription,
        label = label,
        onClick = onClick,
        enabled = enabled,
        selected = prominent && enabled,
        contentColor = tint,
        iconSize = 20.dp,
    ) { modifier ->
        Icon(icon, null, modifier)
    }
}
