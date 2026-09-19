package com.ai.assistance.operit.ui.features.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.components.KiyoriActionRole
import com.ai.assistance.operit.ui.components.KiyoriToolbarAction
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsSelection
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsSelectionOption
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsSelectionSheet
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentHomeScreen(workspace: DocumentWorkspace, onOpen: () -> Unit, onCreate: () -> Unit,
    onContinue: () -> Unit, onBack: () -> Unit, onSettings: () -> Unit, onSearch: () -> Unit,
    onWindows: () -> Unit, modifier: Modifier = Modifier) {
    var favorites by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(DocumentListFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(DocumentListSort.RECENT) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var afterMenu by remember { mutableStateOf<(() -> Unit)?>(null) }
    var menu by remember { mutableStateOf<RecentDocument?>(null) }
    var details by remember { mutableStateOf<RecentDocument?>(null) }
    var removal by remember { mutableStateOf<List<RecentDocument>?>(null) }
    var sheet by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    val protection = officeProtectionState(workspace)
    val operating = workspace.busy || protection.operating
    val needsRecovery = workspace.document?.needsRecovery == true || protection.requiresConfirmation
    val canOpen = workspace.settingsReady && !operating
    val records = remember(workspace.recent, favorites, filter, sort) { projectDocumentRecords(workspace.recent, "", favorites, filter, sort) }
    val listState = rememberLazyGridState()
    val projection = listOf(favorites.toString(), filter.name, sort.name)
    var previousProjection by rememberSaveable { mutableStateOf(projection) }
    // 范围变化时清空选择，不能让不可见记录参与批量移除。
    LaunchedEffect(projection) {
        selected = emptySet(); selecting = false
        // 从阅读页或设置返回时保留滚动位置；只有查询条件改变才回到列表顶部。
        if (previousProjection != projection) { listState.scrollToItem(0); previousProjection = projection }
    }
    LaunchedEffect(workspace.recent) { selected = selected.intersect(workspace.recent.map { it.recordKey() }.toSet()) }
    BackHandler(enabled = selecting) { selecting = false; selected = emptySet() }
    fun toggle(row: RecentDocument) { val key = row.recordKey(); selected = if (key in selected) selected - key else selected + key }
    fun open(row: RecentDocument) {
        if (needsRecovery && (workspace.document?.source != row.source || workspace.document?.environment != row.environment) ||
            workspace.document == null && workspace.recoveryAvailable) {
            onWindows()
            return
        }
        workspace.open(row.source, row.name, row.environment)
        // 同一文档不会触发 id 变化；其他文件成功后由 Host 的 id effect 切换，失败则留在列表。
        if (workspace.document?.source == row.source && workspace.document?.environment == row.environment) onContinue()
    }
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
    Column(Modifier.fillMaxSize()) {
        if (selecting) DocumentTopBar("已选 ${selected.size} 项", onBack = {
            if (selecting) { selecting = false; selected = emptySet() } else onBack()
        }, backEnabled = !operating || selecting, actions = {
            if (selecting) {
                KiyoriToolbarAction(Icons.Outlined.SelectAll, "全选或取消全选", KiyoriActionRole.SELECT) {
                    selected = if (selected.size == records.size) emptySet() else records.map { it.recordKey() }.toSet()
                }
                KiyoriToolbarAction(Icons.Outlined.DeleteOutline, "移除所选记录", KiyoriActionRole.ORGANIZE, enabled = selected.isNotEmpty()) {
                    removal = workspace.recent.filter { it.recordKey() in selected }
                }
            }
        })
        else DocumentLibraryTopBar(workspace.openedDocuments.size + if (workspace.document == null && workspace.recoveryAvailable) 1 else 0,
            onBack, onSearch, onSettings, onWindows, !operating)
        workspace.error?.let { DocumentFeedback(it, true, workspace::dismissError) }
        workspace.message?.let { DocumentFeedback(it, false, workspace::dismissMessage) }
        // 顶栏固定，其余内容共用一个滚动容器，横屏或输入法展开时仍能触达所有操作。
        LazyVerticalGrid(columns = GridCells.Fixed(if (workspace.gridView) 2 else 1), Modifier.fillMaxWidth().weight(1f),
            state = listState, contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "document_controls", span = { GridItemSpan(maxLineSpan) }) { Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) {
                Text("仅管理打开记录，原文件保持不变。", Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                FilterChip(!favorites, { favorites = false }, label = { Text("最近") })
                Spacer(Modifier.width(8.dp))
                FilterChip(favorites, { favorites = true }, label = { Text("收藏") })
                Spacer(Modifier.weight(1f))
                KiyoriToolbarAction(Icons.Outlined.FolderOpen, "打开文件", KiyoriActionRole.ORGANIZE, enabled = workspace.settingsReady && !operating, onClick = onOpen)
            }
        }
        if (!selecting) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${records.size} 项 · ${filter.label}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                KiyoriToolbarAction(Icons.Outlined.Checklist, "选择记录", KiyoriActionRole.SELECT, enabled = records.isNotEmpty(), showSelectionBackground = false) { selecting = true }
                KiyoriToolbarAction(Icons.Outlined.Tune, "筛选格式", KiyoriActionRole.ORGANIZE, selected = filter != DocumentListFilter.ALL, showSelectionBackground = false) {
                    sheet = KiyoriSettingsSelection("筛选格式", filter.label, DocumentListFilter.entries.map { value -> KiyoriSettingsSelectionOption(value.label, selected = filter == value) { filter = value } })
                }
                KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排列文档", KiyoriActionRole.ARRANGE, showSelectionBackground = false) {
                    sheet = KiyoriSettingsSelection("排列文档", sort.label, DocumentListSort.entries.map { value -> KiyoriSettingsSelectionOption(value.label, selected = sort == value) { sort = value } })
                }
                KiyoriToolbarAction(if (workspace.gridView) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                    if (workspace.gridView) "视图：切换到列表" else "视图：切换到双列预览", KiyoriActionRole.VIEW,
                    selected = workspace.gridView, showSelectionBackground = false) { workspace.updateGridView(!workspace.gridView) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        } }
            if (!workspace.settingsReady) item(span = { GridItemSpan(maxLineSpan) }) {
                DocumentHomeNotice("文档记录", workspace.settingsError ?: "正在读取记录与偏好…") {
                    if (workspace.settingsError != null) TextButton(onClick = workspace::retrySettings, enabled = !operating) { Text("重新读取") }
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sort.label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (filter != DocumentListFilter.ALL) TextButton(onClick = { filter = DocumentListFilter.ALL }) { Text("重置") }
                }
            }
            if (records.isEmpty() && workspace.settingsReady) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (favorites) Icons.Outlined.StarOutline else Icons.Outlined.FindInPage, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
                    Text(if (filter != DocumentListFilter.ALL) "没有匹配的文档" else if (favorites) "还没有收藏" else "从打开一份文档开始", style = MaterialTheme.typography.titleSmall)
                    Text(if (favorites) "在文档的更多操作中添加收藏。" else "支持办公文档、PDF、文本、代码和电子书。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(records, key = { it.recordKey() }) { row ->
                if (workspace.gridView) DocumentRecordCard(workspace, row, selecting, row.recordKey() in selected, canOpen || selecting,
                    onClick = { if (selecting) toggle(row) else open(row) }, onLongClick = { selecting = true; toggle(row) }, onMenu = { menu = row })
                else DocumentRecordRow(row, selecting, row.recordKey() in selected, canOpen || selecting,
                    onClick = { if (selecting) toggle(row) else open(row) }, onLongClick = { selecting = true; toggle(row) }, onMenu = { menu = row })
            }
        }
    }
    if (!selecting) Surface(onClick = onCreate, enabled = canOpen,
        modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp).size(56.dp), shape = FloatingActionButtonDefaults.shape,
        shadowElevation = 6.dp, color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = if (canOpen) 1f else .38f)) {
        Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, "新建文档", Modifier.size(32.dp)) }
    }
    }
    sheet?.let { KiyoriSettingsSelectionSheet(it, { sheet = null }, { option -> option.onSelect() }) }
    menu?.let { row ->
        KiyoriModalBottomDrawer(onDismissRequest = {
            menu = null
            // 抽屉完成退场再打开下一弹层，避免两个 Dialog 争用焦点和系统返回。
            val action = afterMenu; afterMenu = null; action?.invoke()
        }) { dismiss ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Text(row.name, Modifier.padding(vertical = 20.dp), style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                DocumentRecordAction("打开文档", Icons.AutoMirrored.Outlined.OpenInNew, canOpen) { afterMenu = { open(row) }; dismiss() }
                DocumentRecordAction(if (row.favorite) "取消收藏" else "添加收藏", Icons.Outlined.StarOutline) { afterMenu = { workspace.toggleFavorite(row) }; dismiss() }
                DocumentRecordAction("文件信息", Icons.Outlined.Info) { afterMenu = { details = row }; dismiss() }
                DocumentRecordAction("选择记录", Icons.Outlined.Checklist) { afterMenu = { selecting = true; selected = setOf(row.recordKey()) }; dismiss() }
                HorizontalDivider()
                DocumentRecordAction("移除记录", Icons.Outlined.DeleteOutline) { afterMenu = { removal = listOf(row) }; dismiss() }
                Text("仅管理工作台记录，不删除原文件。", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = dismiss, modifier = Modifier.fillMaxWidth()) { Text("取消") }
            }
        }
    }
    removal?.let { rows -> AlertDialog(onDismissRequest = { removal = null }, title = { Text("移除 ${rows.size} 条记录？") },
        text = { Text("${if (rows.any { it.favorite }) "所选收藏也将从列表移除。" else ""}原文件、当前文档、书签和草稿保持不变。") },
        confirmButton = { TextButton(onClick = { workspace.removeRecentRecords(rows); removal = null; selected = emptySet(); selecting = false }) { Text("移除记录") } },
        dismissButton = { TextButton(onClick = { removal = null }) { Text("取消") } }) }
    details?.let { row -> AlertDialog(onDismissRequest = { details = null }, title = { Text("文件信息") }, text = {
        SelectionContainer { Text("${row.name}\n\n${DocumentKind.detect(row.name)?.label ?: "文档"} · ${row.sourceLabel()}\n\n${row.source}\n\n此处保存的是打开记录。原文件移动或授权失效后，请重新选择文件。", Modifier.verticalScroll(rememberScrollState())) }
    }, confirmButton = { TextButton(onClick = { details = null }) { Text("关闭") } }) }
}

@Composable
private fun DocumentHomeNotice(title: String, description: String, actions: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            actions()
        }
    }
}

@Composable
private fun DocumentRecordAction(title: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = KiyoriUiShapes.control) {
        Icon(icon, null, Modifier.size(22.dp)); Spacer(Modifier.width(16.dp)); Text(title, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DocumentRecordRow(row: RecentDocument, selecting: Boolean, checked: Boolean, canOpen: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onMenu: () -> Unit) {
    val kind = DocumentKind.detect(row.name)
    val tone = when (kind) {
        DocumentKind.XLSX -> KiyoriSemanticTone.GREEN
        DocumentKind.PPTX -> KiyoriSemanticTone.ORANGE
        DocumentKind.PDF -> KiyoriSemanticTone.RED
        DocumentKind.EPUB -> KiyoriSemanticTone.PURPLE
        DocumentKind.CODE -> KiyoriSemanticTone.CYAN
        else -> KiyoriSemanticTone.BLUE
    }.resolveColors()
    Row(Modifier.fillMaxWidth().background(if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
        .semantics { selected = checked }
        .combinedClickable(role = Role.Button, onClick = { if (canOpen) onClick() }, onLongClick = onLongClick)
        .padding(start = 20.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selecting) Checkbox(checked, onCheckedChange = { onClick() })
        else Surface(Modifier.size(44.dp), color = tone.container, shape = KiyoriUiShapes.control) {
            Box(contentAlignment = Alignment.Center) { Icon(documentIcon(kind), null, Modifier.size(26.dp), tint = tone.icon) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(row.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${kind?.label ?: "文档"} · ${row.sourceLabel()}", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!selecting) {
            if (row.favorite) Icon(Icons.Outlined.Star, "已收藏", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            DocumentIconButton("${row.name} 的更多操作", Icons.Outlined.MoreVert, onClick = onMenu)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentRecordCard(workspace: DocumentWorkspace, row: RecentDocument, selecting: Boolean, checked: Boolean,
    canOpen: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onMenu: () -> Unit) {
    Surface(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).semantics { selected = checked },
        shape = KiyoriUiShapes.card, color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.combinedClickable(role = Role.Button, onClick = { if (canOpen) onClick() }, onLongClick = onLongClick)) {
            Box {
                DocumentFirstPage(workspace, row)
                if (selecting) Checkbox(checked, { onClick() }, Modifier.align(Alignment.TopEnd))
                else if (row.favorite) Icon(Icons.Outlined.Star, "已收藏", Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp),
                    tint = MaterialTheme.colorScheme.primary)
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(row.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                if (!selecting) DocumentIconButton("${row.name} 的更多操作", Icons.Outlined.MoreVert, onClick = onMenu)
                else Spacer(Modifier.width(12.dp))
            }
        }
    }
}
