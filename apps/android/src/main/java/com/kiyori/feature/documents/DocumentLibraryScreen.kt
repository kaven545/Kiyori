package com.kiyori.feature.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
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
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.files.components.FileManagerCategorySelectionTopBar
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.ui.components.KiyoriActionRole
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFilterStrip
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriInlineBadge
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriToolbarAction

@Immutable
private data class DocumentLibraryProjectionKey(
    val favorites: Boolean,
    val query: String,
    val filter: DocumentListFilter,
    val source: DocumentListSource,
    val sort: DocumentListSort,
    val reverse: Boolean,
)

private val documentSelectionSaver = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() },
)

private val documentQuickFilters: List<Pair<DocumentListFilter, String>> =
    DocumentListFilter.entries.map { it to it.label }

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
    var selectedKeys by rememberSaveable(stateSaver = documentSelectionSaver) { mutableStateOf(emptySet()) }
    var panel by remember { mutableStateOf<DocumentLibraryPanel?>(null) }
    var removal by remember { mutableStateOf<List<RecentDocument>?>(null) }
    var busyExit by remember { mutableStateOf(false) }
    val protection = officeProtectionState(workspace)
    val operating = workspace.busy || protection.operating || manager?.isWriting == true
    val needsRecovery = workspace.document?.needsRecovery == true || protection.requiresConfirmation
    val canOpen = workspace.settingsReady && !operating
    val (recentCount, favoriteCount) = remember(workspace.recent) {
        var recent = 0
        var fav = 0
        for (row in workspace.recent) {
            if (!row.historyRemoved) recent++
            if (row.favorite) fav++
        }
        recent to fav
    }
    val records = remember(workspace.recent, favorites, query, filter, source, sort, reverse) {
        projectDocumentRecords(workspace.recent, query, favorites, filter, sort, source, reverse)
    }
    val displayItems = remember(records) { projectDocumentDisplayItems(records) }
    // 同步取交集并记忆化，既消除每帧重复计算，又避免 effect 尚未运行的一帧内误操作已隐藏的记录。
    val selected = remember(selectedKeys, records) { visibleDocumentSelection(selectedKeys, records) }
    val chosen = remember(records, selected) {
        if (selected.isEmpty()) emptyList() else records.filter { it.recordKey() in selected }
    }
    val listState = rememberLazyGridState()
    val projection = remember(favorites, query, filter, source, sort, reverse) {
        DocumentLibraryProjectionKey(favorites, query, filter, source, sort, reverse)
    }
    var previousProjection by remember { mutableStateOf(projection) }
    LaunchedEffect(projection) {
        if (previousProjection != projection) {
            selectedKeys = emptySet(); selecting = false
            listState.scrollToItem(0); previousProjection = projection
        }
    }
    LaunchedEffect(records) {
        if (selectedKeys.isNotEmpty()) {
            val pruned = visibleDocumentSelection(selectedKeys, records)
            if (pruned != selectedKeys) selectedKeys = pruned
        }
    }
    fun finishSelection() { selecting = false; selectedKeys = emptySet() }
    BackHandler(enabled = selecting) { finishSelection() }
    BackHandler(enabled = manager?.isWriting == true) { busyExit = true }
    fun select(keys: Collection<String>) { selectedKeys = keys.toSet(); selecting = true }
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
    val firstUse = workspace.settingsReady && recentCount == 0 && favoriteCount == 0
    var chooseScope by remember { mutableStateOf(false) }
    LaunchedEffect(firstUse) {
        if (firstUse) {
            favorites = false
            query = ""
            filter = DocumentListFilter.ALL
            source = DocumentListSource.ALL
            selecting = false
            selectedKeys = emptySet()
        }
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
                onBack, { if (firstUse) onSearch() else chooseScope = true }, onWindows, !operating)
            if (!firstUse) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KiyoriSegmentedPill(
                    segments = listOf(
                        false to "最近 $recentCount",
                        true to "收藏 $favoriteCount",
                    ),
                    selected = favorites,
                    enabled = true,
                    onSelect = { favorites = it },
                    modifier = Modifier.weight(1f),
                )
                KiyoriToolbarAction(Icons.Outlined.FolderOpen, "打开文件", KiyoriActionRole.ORGANIZE, enabled = canOpen, onClick = onOpen)
            }
            if (workspace.settingsReady && (recentCount > 0 || favoriteCount > 0 || query.isNotEmpty())) {
                KiyoriFilterStrip(
                    items = documentQuickFilters,
                    selected = filter,
                    onSelect = { filter = it },
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    compact = true,
                )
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
            }
            workspace.error?.let { DocumentFeedback(it, true, workspace::dismissError) }
            workspace.message?.let { DocumentFeedback(it, false, workspace::dismissMessage) }
            LazyVerticalGrid(GridCells.Fixed(if (workspace.gridView) 2 else 1), Modifier.fillMaxWidth().weight(1f), state = listState,
                contentPadding = PaddingValues(start = if (workspace.gridView) 8.dp else 0.dp, end = if (workspace.gridView) 8.dp else 0.dp,
                    bottom = if (selecting) 12.dp else 96.dp)) {
                if (filtered) item(key = "summary", span = { GridItemSpan(maxLineSpan) }, contentType = "filter_summary") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(listOfNotNull(query.takeIf { it.isNotEmpty() }?.let { "名称：$it" },
                                filter.takeIf { it != DocumentListFilter.ALL }?.label, source.takeIf { it != DocumentListSource.ALL }?.label).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton({ query = ""; filter = DocumentListFilter.ALL; source = DocumentListSource.ALL }) { Text("重置") }
                    }
                }
                if (!workspace.settingsReady) item(key = "loading", span = { GridItemSpan(maxLineSpan) }, contentType = "loading_state") {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(workspace.settingsError ?: "正在读取文档记录…")
                        if (workspace.settingsError != null) OutlinedButton(workspace::retrySettings, enabled = !operating) { Text("重新读取") }
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                if (displayItems.isEmpty() && workspace.settingsReady) item(key = "empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty_state") {
                    if (firstUse) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DocumentEmptyState(Icons.Outlined.FindInPage, "打开你的第一份文档", "支持办公文档、PDF、文本、代码和电子书。")
                            Button(onClick = onOpen, enabled = canOpen, modifier = Modifier.heightIn(min = 48.dp)) { Text("打开文档") }
                            TextButton(onClick = onCreate, enabled = canOpen, modifier = Modifier.heightIn(min = 48.dp)) { Text("新建文档") }
                        }
                    } else DocumentEmptyState(if (favorites) Icons.Outlined.StarOutline else Icons.Outlined.FindInPage,
                        if (filtered) "没有匹配的文档" else if (favorites) "还没有收藏" else "从打开一份文档开始",
                        if (filtered) "调整名称、格式或来源，查看更多记录。" else if (favorites) "点击文档右侧的星标添加收藏。" else "支持办公文档、PDF、文本、代码和电子书。")
                }
                items(
                    items = displayItems,
                    key = { it.recordKey },
                    contentType = { if (workspace.gridView) "document_grid_card" else "document_list_row" },
                ) { item ->
                    val row = item.row
                    val isChecked = item.recordKey in selected
                    if (workspace.gridView) DocumentRecordCard(workspace, item, selecting, isChecked, canOpen,
                        { if (selecting) toggle(row) else open(row) }, { toggle(row) }, { workspace.toggleFavorite(row) }, { locate(row) })
                    else DocumentRecordRow(item, selecting, isChecked, canOpen,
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
        if (!selecting && !firstUse && workspace.settingsReady) {
            val createInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = onCreate,
                enabled = canOpen,
                interactionSource = createInteraction,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(20.dp)
                    .size(56.dp)
                    .kiyoriPressScale(createInteraction),
                shape = KiyoriUiShapes.groupCard,
                shadowElevation = 2.dp,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = if (canOpen) 1f else .38f),
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, "新建文档", Modifier.size(26.dp)) }
            }
        }
    }
    }
    if (chooseScope) {
        // 等抽屉完成退场再切换窗口，避免两个模态层同时消费返回键。
        var afterDismiss by remember { mutableStateOf<(() -> Unit)?>(null) }
        com.kiyori.ui.components.KiyoriModalBottomDrawer(onDismissRequest = {
            chooseScope = false
            if (!operating) afterDismiss?.invoke()
        }) { close ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("搜索范围", style = MaterialTheme.typography.titleMedium)
                TextButton({
                    afterDismiss = { panel = DocumentLibraryPanel.FILTER }
                    close()
                }, Modifier.fillMaxWidth(), enabled = !operating && afterDismiss == null) {
                    Text(if (favorites) "在收藏记录中筛选" else "在最近记录中筛选")
                }
                TextButton({
                    afterDismiss = onSearch
                    close()
                }, Modifier.fillMaxWidth(), enabled = !operating && afterDismiss == null) {
                    Text("搜索本机文档")
                }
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
    val item = remember(row) { projectDocumentDisplayItems(listOf(row)).first() }
    DocumentRecordRow(item, selecting, checked, canOpen, onClick, onLongClick, onFavorite, onLocation)
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun DocumentRecordRow(item: DocumentLibraryDisplayItem, selecting: Boolean, checked: Boolean, canOpen: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onFavorite: () -> Unit, onLocation: () -> Unit) {
    val row = item.row
    val mist = kiyoriMistBackdropColors()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .kiyoriGlassCardEdge(14.dp, mist)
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
            if (selecting) Checkbox(checked, null) else DocumentFormatIcon(item.kind)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(row.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        "${item.kindLabel} · ${item.sourceLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    item.progressBadge?.let { badge ->
                        KiyoriInlineBadge(text = badge, tone = KiyoriSemanticTone.BLUE)
                    }
                }
                Text(item.parentLocation ?: row.source, style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!selecting) {
                DocumentFavoriteButton(row, canOpen, onFavorite)
                DocumentLocationButton(row, item.parentLocation != null, canOpen, onLocation)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentRecordCard(workspace: DocumentWorkspace, item: DocumentLibraryDisplayItem, selecting: Boolean, checked: Boolean,
    canOpen: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onFavorite: () -> Unit, onLocation: () -> Unit) {
    val row = item.row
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
                item.progressBadge?.let { badge ->
                    KiyoriInlineBadge(
                        text = badge,
                        tone = KiyoriSemanticTone.BLUE,
                        modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                    )
                }
                if (selecting) Checkbox(checked, null, Modifier.align(Alignment.TopEnd))
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(item.sourceLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!selecting) {
                    DocumentFavoriteButton(row, canOpen, onFavorite)
                    DocumentLocationButton(row, item.parentLocation != null, canOpen, onLocation)
                } else Spacer(Modifier.width(12.dp))
            }
        }
    }
}

@Composable
private fun DocumentFavoriteButton(row: RecentDocument, enabled: Boolean, onClick: () -> Unit) {
    val color = if (row.favorite) KiyoriSemanticTone.ORANGE.resolveColors().icon else MaterialTheme.colorScheme.onSurfaceVariant
    IconToggleButton(checked = row.favorite, onCheckedChange = { onClick() }, enabled = enabled,
        colors = IconButtonDefaults.iconToggleButtonColors(contentColor = color, checkedContentColor = color)) {
        Icon(if (row.favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline,
            if (row.favorite) "取消收藏${row.name}" else "收藏${row.name}", Modifier.size(22.dp))
    }
}

@Composable
private fun DocumentLocationButton(row: RecentDocument, hasParent: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled && hasParent) {
        KiyoriFolderIcon(Icons.Outlined.FolderOpen, "打开${row.name}所在目录", Modifier.size(20.dp))
    }
}
