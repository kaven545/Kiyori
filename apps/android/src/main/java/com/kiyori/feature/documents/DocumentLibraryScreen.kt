package com.kiyori.feature.documents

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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.files.components.FileManagerCategorySelectionTopBar
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.ui.components.KiyoriActionRole
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriToolbarAction

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentHomeScreen(workspace: DocumentWorkspace, onOpen: () -> Unit, onCreate: () -> Unit,
    onContinue: () -> Unit, onBack: () -> Unit, onSearch: () -> Unit,
    onWindows: () -> Unit, onFileLocation: (String, String?) -> Unit,
    manager: FileManagerViewModel?, onSettings: () -> Unit, onOpenWebLink: (String) -> Unit,
    onOpenAiDialogue: () -> Unit, onOpenBrowser: () -> Unit, modifier: Modifier = Modifier) {
    var favorites by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(DocumentListFilter.ALL) }
    var source by rememberSaveable { mutableStateOf(DocumentListSource.ALL) }
    var sort by rememberSaveable { mutableStateOf(DocumentListSort.RECENT) }
    var reverse by rememberSaveable { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    var panel by remember { mutableStateOf<DocumentLibraryPanel?>(null) }
    var removal by remember { mutableStateOf<List<RecentDocument>?>(null) }
    var busyExit by remember { mutableStateOf(false) }
    val protection = officeProtectionState(workspace)
    val operating = workspace.busy || protection.operating || manager?.isWriting == true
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
    BackHandler(enabled = manager?.isWriting == true) { busyExit = true }
    fun select(keys: Collection<String>) { selectedKeys = ArrayList(keys); selecting = true }
    fun toggle(row: RecentDocument) {
        val key = row.recordKey()
        select(if (key in selected) selected - key else selected + key)
    }
    fun open(row: RecentDocument) {
        if (needsRecovery && (workspace.document?.source != row.source || workspace.document?.environment != row.environment) ||
            workspace.document == null && workspace.recoveryAvailable) { onWindows(); return }
        workspace.open(row.source, row.name, row.environment)
        if (workspace.document?.source == row.source && workspace.document?.environment == row.environment) onContinue()
    }
    fun leave(action: () -> Unit) {
        if (operating) return
        if (workspace.needsRecovery || workspace.document == null && workspace.recoveryAvailable) { onWindows(); return }
        workspace.hide()
        if (!workspace.visible) action()
    }
    fun locate(row: RecentDocument) {
        val parent = row.parentLocation() ?: return
        leave { onFileLocation(parent, row.environment) }
    }
    val filtered = query.isNotEmpty() || filter != DocumentListFilter.ALL || source != DocumentListSource.ALL
    val mist = kiyoriMistBackdropColors()
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    Box(modifier.fillMaxSize().kiyoriMistBackdrop(mist)) {
        Column(Modifier.fillMaxSize()) {
            if (selecting) FileManagerCategorySelectionTopBar(selected.size,
                { select(records.map { it.recordKey() }) }, ::finishSelection, canSelectAll = records.isNotEmpty() && !operating,
                containerColor = mist.chromeFill, contentColor = MaterialTheme.colorScheme.onSurface)
            else DocumentLibraryTopBar(workspace.openedDocuments.size + if (workspace.document == null && workspace.recoveryAvailable) 1 else 0,
                onBack, onSearch, onWindows, !operating)
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KiyoriSegmentedPill(
                    segments = listOf(
                        false to "最近 ${workspace.recent.count { !it.historyRemoved }}",
                        true to "收藏 ${workspace.recent.count { it.favorite }}",
                    ),
                    selected = favorites,
                    enabled = true,
                    onSelect = { favorites = it },
                    modifier = Modifier.weight(1f),
                )
                KiyoriToolbarAction(Icons.Outlined.FolderOpen, "打开文件", KiyoriActionRole.ORGANIZE, enabled = canOpen, onClick = onOpen)
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${records.size} 项 · ${filter.label}", Modifier.weight(1f), style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                KiyoriToolbarAction(Icons.Outlined.Checklist, "选择文档", KiyoriActionRole.SELECT,
                    selected = selecting, enabled = !operating && (selecting || records.isNotEmpty()), showSelectionBackground = false) {
                    if (selecting) finishSelection() else selecting = true
                }
                KiyoriToolbarAction(Icons.Outlined.Tune, "筛选文档", KiyoriActionRole.ORGANIZE,
                    selected = filtered, badge = filtered, enabled = workspace.settingsReady, showSelectionBackground = false) { panel = DocumentLibraryPanel.FILTER }
                KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排序文档", KiyoriActionRole.ARRANGE,
                    selected = sort != DocumentListSort.RECENT || reverse, enabled = workspace.settingsReady,
                    showSelectionBackground = false) { panel = DocumentLibraryPanel.SORT }
                KiyoriToolbarAction(if (workspace.gridView) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                    "文档视图", KiyoriActionRole.VIEW, selected = workspace.gridView, enabled = workspace.settingsReady,
                    showSelectionBackground = false) { workspace.updateGridView(!workspace.gridView) }
            }
            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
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
                        if (filtered) "调整名称、格式或来源，查看更多记录。" else if (favorites) "点击文档右侧的星标添加收藏。" else "支持办公文档、PDF、文本、代码和电子书。")
                }
                items(records, key = { it.recordKey() }) { row ->
                    if (workspace.gridView) DocumentRecordCard(workspace, row, selecting, row.recordKey() in selected, canOpen,
                        { if (selecting) toggle(row) else open(row) }, { toggle(row) }, { workspace.toggleFavorite(row) }, { locate(row) })
                    else DocumentRecordRow(row, selecting, row.recordKey() in selected, canOpen,
                        { if (selecting) toggle(row) else open(row) }, { toggle(row) }, { workspace.toggleFavorite(row) }, { locate(row) })
                }
            }
            DocumentLibraryFileActions(workspace, manager, selecting, chosen, records, operating,
                ::select, { removal = chosen }, ::open, ::locate,
                onExit = { if (!operating) { finishSelection(); onBack() } }, onSettings = onSettings,
                onLocation = { path, environment -> leave { onFileLocation(path, environment) } },
                onBrowser = { url -> leave { onOpenWebLink(url) } },
                onOpenAiDialogue = { leave(onOpenAiDialogue) }, onOpenBrowser = { leave(onOpenBrowser) })
        }
        if (!selecting) Surface(onClick = onCreate, enabled = canOpen,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp).size(56.dp), shape = KiyoriUiShapes.groupCard,
            shadowElevation = 2.dp, color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = if (canOpen) 1f else .38f)) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, "新建文档", Modifier.size(26.dp)) }
        }
    }
    }
    when (panel) {
        DocumentLibraryPanel.FILTER -> DocumentFilterDrawer(query, filter, source, workspace.recent, favorites, { panel = null }) { name, kind, location ->
            query = name; filter = kind; source = location
        }
        DocumentLibraryPanel.SORT -> DocumentSortDrawer(sort, reverse, { panel = null }) { mode, direction -> sort = mode; reverse = direction }
        null -> Unit
    }
    removal?.let { rows -> KiyoriAlertDialog(onDismissRequest = { removal = null }, icon = { Icon(Icons.Outlined.DeleteOutline, null) },
        title = { Text("移除 ${rows.size} 条记录？") },
        text = { Text("${if (rows.any { it.favorite }) "所选收藏也将从列表移除。" else ""}原文件、当前文档、书签和草稿保持不变。") },
        confirmButton = { TextButton({ workspace.removeRecentRecords(rows); removal = null; finishSelection() }, enabled = !operating) { Text("移除", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ removal = null }) { Text("取消") } }) }
    if (busyExit) KiyoriAlertDialog(onDismissRequest = { busyExit = false }, title = { Text("文件操作进行中") },
        text = { Text("请等待当前操作结束，或在进度窗口中停止后再退出工作台。") },
        confirmButton = { TextButton({ busyExit = false }) { Text("继续等待") } })
}

@Composable
internal fun DocumentFormatIcon(kind: DocumentKind?, modifier: Modifier = Modifier) {
    val colors = com.kiyori.ui.components.kiyoriIconColors(documentIcon(kind))
    Surface(modifier.size(44.dp), color = colors.container, shape = KiyoriUiShapes.control) {
        Box(contentAlignment = Alignment.Center) { Icon(documentIcon(kind), null, Modifier.size(26.dp), tint = colors.icon) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DocumentRecordRow(row: RecentDocument, selecting: Boolean, checked: Boolean, canOpen: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onFavorite: () -> Unit, onLocation: () -> Unit) {
    val mist = kiyoriMistBackdropColors()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .kiyoriGlassCardEdge(16.dp, mist)
            .semantics { selected = checked },
        shape = KiyoriUiShapes.card,
        color = if (checked) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f) else mist.cardFill,
        border = if (checked) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(role = Role.Button, enabled = canOpen, onClick = onClick, onLongClick = onLongClick)
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) Checkbox(checked, null) else DocumentFormatIcon(DocumentKind.detect(row.name))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(row.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${DocumentKind.detect(row.name)?.label ?: "文档"} · ${row.sourceLabel()}", style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(row.parentLocation() ?: row.source, style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!selecting) {
                DocumentFavoriteButton(row, canOpen, onFavorite)
                DocumentLocationButton(row, canOpen, onLocation)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentRecordCard(workspace: DocumentWorkspace, row: RecentDocument, selecting: Boolean, checked: Boolean,
    canOpen: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onFavorite: () -> Unit, onLocation: () -> Unit) {
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        Modifier
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .kiyoriGlassCardEdge(20.dp, mistColors)
            .semantics { selected = checked },
        shape = KiyoriUiShapes.groupCard,
        color = if (checked) MaterialTheme.colorScheme.secondaryContainer else mistColors.cardFill,
        border = if (checked) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(Modifier.combinedClickable(role = Role.Button, enabled = canOpen, onClick = onClick, onLongClick = onLongClick)) {
            Box {
                DocumentFirstPage(workspace, row)
                if (selecting) Checkbox(checked, null, Modifier.align(Alignment.TopEnd))
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(row.sourceLabel(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!selecting) {
                    DocumentFavoriteButton(row, canOpen, onFavorite)
                    DocumentLocationButton(row, canOpen, onLocation)
                } else Spacer(Modifier.width(12.dp))
            }
        }
    }
}

@Composable
private fun DocumentFavoriteButton(row: RecentDocument, enabled: Boolean, onClick: () -> Unit) {
    val color = if (row.favorite) com.kiyori.design.theme.KiyoriSemanticTone.ORANGE.resolveColors().icon else MaterialTheme.colorScheme.onSurfaceVariant
    IconToggleButton(checked = row.favorite, onCheckedChange = { onClick() }, enabled = enabled,
        colors = IconButtonDefaults.iconToggleButtonColors(contentColor = color, checkedContentColor = color)) {
        Icon(if (row.favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline,
            if (row.favorite) "取消收藏${row.name}" else "收藏${row.name}", Modifier.size(22.dp))
    }
}

@Composable
private fun DocumentLocationButton(row: RecentDocument, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled && row.parentLocation() != null) {
        KiyoriFolderIcon(Icons.Outlined.FolderOpen, "打开${row.name}所在目录", Modifier.size(20.dp))
    }
}
