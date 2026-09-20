package com.ai.assistance.operit.ui.features.documents

import com.ai.assistance.operit.ui.components.kiyoriIconColor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.ai.assistance.operit.ui.components.KiyoriActionRole
import com.ai.assistance.operit.ui.components.KiyoriToolbarAction
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentHomeScreen(workspace: DocumentWorkspace, onOpen: () -> Unit, onCreate: () -> Unit,
    onContinue: () -> Unit, onBack: () -> Unit, onSearch: () -> Unit,
    onWindows: () -> Unit, onFileLocation: (String, String?) -> Unit, modifier: Modifier = Modifier) {
    var favorites by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(DocumentListFilter.ALL) }
    var source by rememberSaveable { mutableStateOf(DocumentListSource.ALL) }
    var sort by rememberSaveable { mutableStateOf(DocumentListSort.RECENT) }
    var reverse by rememberSaveable { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectedKeys by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var panel by remember { mutableStateOf<DocumentLibraryPanel?>(null) }
    var menu by remember { mutableStateOf<RecentDocument?>(null) }
    var details by remember { mutableStateOf<RecentDocument?>(null) }
    var removal by remember { mutableStateOf<List<RecentDocument>?>(null) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val protection = officeProtectionState(workspace)
    val operating = workspace.busy || protection.operating
    val needsRecovery = workspace.document?.needsRecovery == true || protection.requiresConfirmation
    val canOpen = workspace.settingsReady && !operating
    val records = remember(workspace.recent, favorites, query, filter, source, sort, reverse) {
        projectDocumentRecords(workspace.recent, query, favorites, filter, sort, source, reverse)
    }
    // 同步取交集，避免 effect 尚未运行的一帧内误操作已隐藏的记录。
    val selected = visibleDocumentSelection(selectedKeys.toSet(), records)
    val chosen = records.filter { it.recordKey() in selected }
    val listState = rememberLazyGridState()
    val projection = listOf(favorites.toString(), query, filter.name, source.name, sort.name, reverse.toString())
    var previousProjection by rememberSaveable { mutableStateOf(projection) }
    LaunchedEffect(projection) {
        if (previousProjection != projection) {
            selectedKeys = arrayListOf(); selecting = false
            listState.scrollToItem(0); previousProjection = projection
        }
    }
    LaunchedEffect(records) { selectedKeys = ArrayList(visibleDocumentSelection(selectedKeys.toSet(), records)) }
    fun finishSelection() { selecting = false; selectedKeys = arrayListOf() }
    BackHandler(enabled = selecting) { finishSelection() }
    fun select(keys: Collection<String>) { selectedKeys = ArrayList(keys); selecting = true }
    fun toggle(row: RecentDocument) {
        val key = row.recordKey()
        select(if (key in selected) selected - key else selected + key)
    }
    fun copySource(row: RecentDocument) {
        scope.launch { clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("文档来源", row.source))) }
    }
    fun open(row: RecentDocument) {
        if (needsRecovery && (workspace.document?.source != row.source || workspace.document?.environment != row.environment) ||
            workspace.document == null && workspace.recoveryAvailable) { onWindows(); return }
        workspace.open(row.source, row.name, row.environment)
        if (workspace.document?.source == row.source && workspace.document?.environment == row.environment) onContinue()
    }
    fun locate(row: RecentDocument) {
        val parent = row.parentLocation() ?: return
        if (workspace.operationInProgress) return
        if (workspace.needsRecovery || workspace.document == null && workspace.recoveryAvailable) { onWindows(); return }
        workspace.hide()
        if (!workspace.visible) onFileLocation(parent, row.environment)
    }
    val filtered = query.isNotEmpty() || filter != DocumentListFilter.ALL || source != DocumentListSource.ALL
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxSize()) {
            if (selecting) DocumentTopBar("已选 ${selected.size} 项", ::finishSelection, subtitle = "当前显示 ${records.size} 项", actions = {
                TextButton({ select(if (selected.size == records.size) emptySet() else records.map { it.recordKey() }) }, enabled = records.isNotEmpty()) {
                    Text(if (selected.size == records.size) "取消全选" else "全选")
                }
            }) else DocumentLibraryTopBar(workspace.openedDocuments.size + if (workspace.document == null && workspace.recoveryAvailable) 1 else 0,
                onBack, onSearch, onWindows, !operating)
            Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // 页签只通过文字和下划线表示选择，背景与按压层均不覆盖页面底色。
                CompositionLocalProvider(LocalRippleConfiguration provides null) {
                    PrimaryScrollableTabRow(if (favorites) 1 else 0, modifier = Modifier.weight(1f), edgePadding = 8.dp, minTabWidth = 52.dp,
                        containerColor = Color.Transparent, divider = {}) {
                        listOf(false, true).forEach { favoriteTab ->
                            Tab(favorites == favoriteTab, { favorites = favoriteTab }, text = {
                                Text(if (favoriteTab) "收藏 ${workspace.recent.count { it.favorite }}" else "最近 ${workspace.recent.size}",
                                    maxLines = 1, style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (favorites == favoriteTab) FontWeight.SemiBold else FontWeight.Normal)
                            })
                        }
                    }
                }
                KiyoriToolbarAction(Icons.Outlined.FolderOpen, "打开文件", KiyoriActionRole.ORGANIZE, enabled = canOpen, onClick = onOpen)
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${records.size} 项 · ${filter.label}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                KiyoriToolbarAction(Icons.Outlined.Checklist, "选择文档", KiyoriActionRole.SELECT,
                    selected = selecting, enabled = records.isNotEmpty(), showSelectionBackground = false) { panel = DocumentLibraryPanel.SELECT }
                KiyoriToolbarAction(Icons.Outlined.Tune, "筛选文档", KiyoriActionRole.ORGANIZE,
                    selected = filtered, badge = filtered, enabled = workspace.settingsReady, showSelectionBackground = false) { panel = DocumentLibraryPanel.FILTER }
                KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排序文档", KiyoriActionRole.ARRANGE,
                    selected = sort != DocumentListSort.RECENT || reverse, enabled = workspace.settingsReady,
                    showSelectionBackground = false) { panel = DocumentLibraryPanel.SORT }
                KiyoriToolbarAction(if (workspace.gridView) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                    "文档视图", KiyoriActionRole.VIEW, selected = workspace.gridView, enabled = workspace.settingsReady,
                    showSelectionBackground = false) { panel = DocumentLibraryPanel.VIEW }
            }
            Box(Modifier.fillMaxWidth().height(2.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            workspace.error?.let { DocumentFeedback(it, true, workspace::dismissError) }
            workspace.message?.let { DocumentFeedback(it, false, workspace::dismissMessage) }
            LazyVerticalGrid(GridCells.Fixed(if (workspace.gridView) 2 else 1), Modifier.fillMaxWidth().weight(1f), state = listState,
                contentPadding = PaddingValues(start = if (workspace.gridView) 8.dp else 0.dp, end = if (workspace.gridView) 8.dp else 0.dp,
                    bottom = if (selecting) 12.dp else 96.dp)) {
                if (filtered) item(key = "summary", span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(listOfNotNull(query.takeIf { it.isNotEmpty() }?.let { "名称：$it" },
                                filter.takeIf { it != DocumentListFilter.ALL }?.label, source.takeIf { it != DocumentListSource.ALL }?.label).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton({ query = ""; filter = DocumentListFilter.ALL; source = DocumentListSource.ALL }) { Text("重置") }
                    }
                }
                if (!workspace.settingsReady) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(workspace.settingsError ?: "正在读取文档记录…")
                        if (workspace.settingsError != null) OutlinedButton(workspace::retrySettings, enabled = !operating) { Text("重新读取") }
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                if (records.isEmpty() && workspace.settingsReady) item(span = { GridItemSpan(maxLineSpan) }) {
                    DocumentEmptyState(if (favorites) Icons.Outlined.StarOutline else Icons.Outlined.FindInPage,
                        if (filtered) "没有匹配的文档" else if (favorites) "还没有收藏" else "从打开一份文档开始",
                        if (filtered) "调整名称、格式或来源，查看更多记录。" else if (favorites) "在文档的更多操作中添加收藏。" else "支持办公文档、PDF、文本、代码和电子书。")
                }
                items(records, key = { it.recordKey() }) { row ->
                    if (workspace.gridView) DocumentRecordCard(workspace, row, selecting, row.recordKey() in selected, canOpen || selecting,
                        { if (selecting) toggle(row) else open(row) }, { toggle(row) }, { menu = row })
                    else DocumentRecordRow(row, selecting, row.recordKey() in selected, canOpen || selecting,
                        { if (selecting) toggle(row) else open(row) }, { toggle(row) }, { menu = row })
                }
            }
            if (selecting) {
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                    DocumentLibraryTool(if (chosen.isNotEmpty() && chosen.all { it.favorite }) "取消收藏" else "收藏", Icons.Outlined.StarOutline,
                        false, chosen.isNotEmpty(), Modifier.weight(1f)) { workspace.setRecordsFavorite(chosen, !chosen.all { it.favorite }) }
                    DocumentLibraryTool("移除记录", Icons.Outlined.DeleteOutline, false, chosen.isNotEmpty(), Modifier.weight(1f)) { removal = chosen }
                    DocumentLibraryTool("完成", Icons.Outlined.Done, false, true, Modifier.weight(1f), onClick = ::finishSelection)
                }
            }
        }
        if (!selecting) Surface(onClick = onCreate, enabled = canOpen,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp).size(56.dp), shape = FloatingActionButtonDefaults.shape,
            shadowElevation = 6.dp, color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = if (canOpen) 1f else .38f)) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, "新建文档", Modifier.size(28.dp)) }
        }
    }
    when (panel) {
        DocumentLibraryPanel.SELECT -> DocumentSelectionDrawer(records.size, selected.size, selecting, { panel = null },
            { selecting = true }, { select(records.map { it.recordKey() }) }, { select(records.map { it.recordKey() }.toSet() - selected) },
            { select(emptySet()) }, ::finishSelection)
        DocumentLibraryPanel.FILTER -> DocumentFilterDrawer(query, filter, source, workspace.recent, favorites, { panel = null }) { name, kind, location ->
            query = name; filter = kind; source = location
        }
        DocumentLibraryPanel.SORT -> DocumentSortDrawer(sort, reverse, { panel = null }) { mode, direction -> sort = mode; reverse = direction }
        DocumentLibraryPanel.VIEW -> DocumentViewDrawer(workspace.gridView, { panel = null }, workspace::updateGridView)
        null -> Unit
    }
    menu?.let { row -> DocumentRecordMenu(row, canOpen, canOpen, { menu = null }, { open(row) },
        { workspace.toggleFavorite(row) }, { details = row }, { select(setOf(row.recordKey())) }, { locate(row) }, { copySource(row) }, { removal = listOf(row) }) }
    details?.let { row -> DocumentRecordDetails(row, { details = null }, { copySource(row) }) }
    removal?.let { rows -> AlertDialog(onDismissRequest = { removal = null }, icon = { Icon(Icons.Outlined.DeleteOutline, null) },
        title = { Text("移除 ${rows.size} 条记录？") },
        text = { Text("${if (rows.any { it.favorite }) "所选收藏也将从列表移除。" else ""}原文件、当前文档、书签和草稿保持不变。") },
        confirmButton = { TextButton({ workspace.removeRecentRecords(rows); removal = null; finishSelection() }) { Text("移除记录", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ removal = null }) { Text("取消") } }) }
}

@Composable
internal fun DocumentLibraryTool(label: String, icon: ImageVector, active: Boolean, enabled: Boolean, modifier: Modifier = Modifier,
    role: KiyoriActionRole = KiyoriActionRole.SELECT, onClick: () -> Unit) {
    val ink = if (role == KiyoriActionRole.ERROR) MaterialTheme.colorScheme.error else kiyoriIconColor(icon)
    Surface(onClick, modifier = modifier.semantics { selected = active }, enabled = enabled, shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .38f)) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp).heightIn(min = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BadgedBox(badge = { if (active) Badge(containerColor = ink) }) {
                Icon(icon, null, Modifier.size(22.dp), tint = ink.copy(alpha = if (enabled) 1f else .38f))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun DocumentFormatIcon(kind: DocumentKind?, modifier: Modifier = Modifier) {
    val colors = com.ai.assistance.operit.ui.components.kiyoriIconColors(documentIcon(kind))
    Surface(modifier.size(44.dp), color = colors.container, shape = KiyoriUiShapes.control) {
        Box(contentAlignment = Alignment.Center) { Icon(documentIcon(kind), null, Modifier.size(26.dp), tint = colors.icon) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DocumentRecordRow(row: RecentDocument, selecting: Boolean, checked: Boolean, canOpen: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onMenu: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().background(if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .semantics { selected = checked }.combinedClickable(role = Role.Button, enabled = canOpen, onClick = onClick, onLongClick = onLongClick)
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) Checkbox(checked, null) else DocumentFormatIcon(DocumentKind.detect(row.name))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(row.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${DocumentKind.detect(row.name)?.label ?: "文档"} · ${row.sourceLabel()}", style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(row.parentLocation() ?: row.source, style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!selecting) {
                if (row.favorite) Icon(Icons.Outlined.Star, "已收藏", Modifier.size(16.dp), tint = kiyoriIconColor(Icons.Outlined.Star))
                DocumentIconButton("${row.name} 的更多操作", Icons.Outlined.MoreVert, onClick = onMenu)
            }
        }
        HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentRecordCard(workspace: DocumentWorkspace, row: RecentDocument, selecting: Boolean, checked: Boolean,
    canOpen: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onMenu: () -> Unit) {
    Surface(Modifier.padding(horizontal = 6.dp, vertical = 6.dp).semantics { selected = checked }, shape = KiyoriUiShapes.card,
        color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (checked) 2.dp else 1.dp, if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.combinedClickable(role = Role.Button, enabled = canOpen, onClick = onClick, onLongClick = onLongClick)) {
            Box {
                DocumentFirstPage(workspace, row)
                if (selecting) Checkbox(checked, null, Modifier.align(Alignment.TopEnd))
                else if (row.favorite) Surface(Modifier.align(Alignment.TopEnd).padding(6.dp), shape = KiyoriUiShapes.control) {
                    Icon(Icons.Outlined.Star, "已收藏", Modifier.padding(6.dp).size(18.dp), tint = kiyoriIconColor(Icons.Outlined.Star))
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(row.sourceLabel(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!selecting) DocumentIconButton("${row.name} 的更多操作", Icons.Outlined.MoreVert, onClick = onMenu) else Spacer(Modifier.width(12.dp))
            }
        }
    }
}
