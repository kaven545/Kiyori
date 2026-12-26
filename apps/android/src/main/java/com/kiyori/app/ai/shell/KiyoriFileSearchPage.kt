package com.kiyori.app.ai.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.data.preferences.FileManagerSortMode
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.design.theme.KiyoriBottomBarGeometry
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.documents.DocumentSearchCategory
import com.kiyori.feature.documents.documentSearchFiles
import com.kiyori.feature.files.CategoryCatalogItem
import com.kiyori.feature.files.CategoryDestinationPicker
import com.kiyori.feature.files.FileManagerContentHost
import com.kiyori.feature.files.GallerySourceActions
import com.kiyori.feature.files.components.*
import com.kiyori.feature.files.components.FileContextMenu
import com.kiyori.feature.files.components.FileManagerActionDialog
import com.kiyori.feature.files.components.FileManagerBrowseDrawer
import com.kiyori.feature.files.components.FileManagerCategoryBarAction
import com.kiyori.feature.files.components.FileManagerCategorySelectionBar
import com.kiyori.feature.files.components.FileManagerCategorySelectionTopBar
import com.kiyori.feature.files.components.FileManagerCategoryTheme
import com.kiyori.feature.files.components.FileManagerCopyConfirmation
import com.kiyori.feature.files.components.FileManagerCopyConflictDialog
import com.kiyori.feature.files.components.FileManagerFilterFormDrawer
import com.kiyori.feature.files.components.FileManagerHiddenDrawer
import com.kiyori.feature.files.components.FileManagerRenameDialog
import com.kiyori.feature.files.components.FileManagerSortOptions
import com.kiyori.feature.files.components.FileManagerTaskDrawer
import com.kiyori.feature.files.components.FileManagerToolboxDrawer
import com.kiyori.feature.files.components.FileManagerTransferDetails
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerActionKind
import com.kiyori.feature.files.models.FileManagerFilter
import com.kiyori.feature.files.models.FileManagerFilterDraft
import com.kiyori.feature.files.models.FileManagerOpenKind
import com.kiyori.feature.files.models.fileManagerCategoryAccessKey
import com.kiyori.feature.files.models.fileManagerCategoryCanExtract
import com.kiyori.feature.files.models.fileManagerCategoryProjection
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.platform.util.ReferentialKey
import com.kiyori.platform.window.KiyoriStatusBarAppearanceOverride
import com.kiyori.ui.components.KiyoriActionRole
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSearchTopBar
import com.kiyori.ui.components.KiyoriToolbarAction
import java.io.File
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriFileSearchPage(manager: FileManagerViewModel, active: Boolean, onBack: () -> Unit,
    onSettings: () -> Unit, onLocation: (String, String?) -> Unit, onBrowser: (String) -> Unit,
    onOpenAiDialogue: () -> Unit, onOpenBrowser: () -> Unit,
    documentSearch: Boolean = false, consumeInsets: Boolean = true, externalBusy: Boolean = false,
    onOpenFile: ((FileItem) -> Unit)? = null, notice: @Composable () -> Unit = {}) = FileManagerCategoryTheme {
    val context = LocalContext.current
    val foreground = active && (documentSearch || !com.kiyori.feature.documents.DocumentWorkspace.getInstance(context).visible)
    val catalog = manager.categoryCatalog
    val writing = manager.isWriting || externalBusy
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val settings by preferences.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(FileManagerSortMode.MODIFIED) }
    var customSort by rememberSaveable { mutableStateOf(false) }
    var descending by rememberSaveable { mutableStateOf(true) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var filterDraft by rememberSaveable(stateSaver = fileSearchStateSaver<FileManagerFilterDraft>()) { mutableStateOf(FileManagerFilterDraft()) }
    // 确认时冻结的时间边界随页面恢复，不能返回时重新计算“最近七天”。
    var filter by rememberSaveable(stateSaver = fileSearchStateSaver<FileManagerFilter>()) { mutableStateOf(FileManagerFilter()) }
    var filterOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    var openWith by remember { mutableStateOf<FileItem?>(null) }
    var showToolbox by remember { mutableStateOf(false) }
    var showHiddenDrawer by remember { mutableStateOf(false) }
    var taskPage by remember { mutableStateOf<Boolean?>(null) }
    var transfer by remember { mutableStateOf<Pair<List<FileItem>, Boolean>?>(null) }
    // 全选可能包含大量路径，不能塞进 SavedState Bundle；重建时模式与集合一起归零。
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selecting by remember { mutableStateOf(false) }
    var busyExit by remember { mutableStateOf(false) }
    var sortDraft by remember { mutableStateOf(sort) }
    var descendingDraft by remember { mutableStateOf(descending) }
    val snackbar = remember { SnackbarHostState() }
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    var focusedOnce by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(foreground, selecting) {
        if (foreground && !selecting && !focusedOnce) { requester.requestFocus(); focusedOnce = true }
    }
    LaunchedEffect(active, lifecycle, settings.showHiddenFiles, settings.showSystemHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
        if (active) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            catalog.attach(fileManagerCategoryAccessKey(context))
            try { awaitCancellation() } finally { catalog.detach() }
        }
    }
    fun leaveSelection() { selected = emptySet(); selecting = false }
    fun close() {
        focus.clearFocus()
        when {
            selecting -> leaveSelection()
            writing -> busyExit = true
            else -> onBack()
        }
    }
    BackHandler(foreground, ::close)
    val snapshot = catalog.allIndex
    // 查询代际由 key 管理：条件或索引改变立即撤下旧结果，取消尚未完成的投影。
    val results by key(ReferentialKey(snapshot), query, type, filter, sort, descending, documentSearch, customSort) {
        produceState<List<FileItem>?>(null) {
            delay(180)
            value = withContext(Dispatchers.Default) {
                val source = if (documentSearch) snapshot.copy(files = documentSearchFiles(snapshot.files,
                    type?.let(DocumentSearchCategory::valueOf)) { ensureActive() })
                else type?.let { kind -> snapshot.copy(files = snapshot.byCategory[FileManagerCategory.valueOf(kind)].orEmpty()) } ?: snapshot
                val matches = fileManagerCategoryProjection(source, null, query, sort, descending, filter) { ensureActive() }.files
                val term = query.trim()
                if (customSort || term.isEmpty()) matches else matches.sortedBy {
                    ensureActive()
                    searchMatchRank(it.displayName, term)
                }
            }
        }
    }
    val files = results.orEmpty()
    val scopeKey = Json.encodeToString(listOf(query, type.orEmpty(), Json.encodeToString(filter)))
    var previousScopeKey by rememberSaveable { mutableStateOf(scopeKey) }
    LaunchedEffect(scopeKey) {
        if (previousScopeKey != scopeKey) { leaveSelection(); previousScopeKey = scopeKey }
    }
    LaunchedEffect(results?.let(::ReferentialKey)) {
        if (results != null && fileHomeSearchSelection(results, selected) == null) {
            leaveSelection()
            snackbar.showSnackbar("结果已变化，已清除过期选择。")
        }
    }
    val listState = rememberLazyGridState()
    val requestKey = "$scopeKey|${sort.name}|$descending|$customSort"
    var previousRequestKey by rememberSaveable { mutableStateOf(requestKey) }
    LaunchedEffect(requestKey) {
        if (previousRequestKey != requestKey) { listState.scrollToItem(0); previousRequestKey = requestKey }
    }
    // 刷新期间快照尚未更新，不接受旧文件集合的操作；整个选择有效才开放批量动作。
    val selection = remember(results?.let(::ReferentialKey), selected) { fileHomeSearchSelection(results, selected) }
    val ready = results != null && !catalog.loading && catalog.error == null && previousScopeKey == scopeKey
    val canSelect = ready && !writing && files.isNotEmpty()
    val canAct = ready && !selection.isNullOrEmpty() && !writing
    val single = selection?.singleOrNull()
    fun selectAll() { if (canSelect) { selecting = true; selected = files.mapTo(linkedSetOf()) { it.name } } }
    fun toggle(file: FileItem) {
        if (!canSelect) return
        focus.clearFocus(); selecting = true
        selected = if (file.name in selected) selected - file.name else selected + file.name
    }
    fun location(file: FileItem) {
        if (!ready || writing) return
        focus.clearFocus()
        onLocation(File(file.fullPath ?: "${snapshot.root}/${file.name}").parent ?: snapshot.root, null)
    }
    fun open(file: FileItem) {
        if (!ready || writing) return
        if (onOpenFile != null) onOpenFile(file) else manager.openIndexedFile(file, acrossCategories = true)
    }
    fun typeLabel(value: String?): String = when {
        value == null -> "全部"
        documentSearch -> DocumentSearchCategory.valueOf(value).label
        else -> FileManagerCategory.valueOf(value).label
    }
    val formatLabel = fileHomeSearchFormatLabel(filter)
    val mist = kiyoriMistBackdropColors()
    var showScope by remember { mutableStateOf(false) }
    if (showScope && snapshot.unreadableCount > 0) {
        com.kiyori.ui.components.KiyoriModalBottomDrawer(onDismissRequest = { showScope = false }) { dismiss ->
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("搜索范围", style = MaterialTheme.typography.titleMedium)
                Text("内部存储中有 ${snapshot.unreadableCount} 处无法读取。结果仅包含当前可访问的文件，授权变化后可刷新索引。")
                TextButton(onClick = dismiss, modifier = Modifier.align(Alignment.End)) { Text("知道了") }
            }
        }
    }
    if (foreground) KiyoriStatusBarAppearanceOverride(darkIcons = MaterialTheme.colorScheme.background.luminance() > 0.5f)
    val topBarInsets = if (consumeInsets) {
        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    } else {
        WindowInsets(0, 0, 0, 0)
    }
    val bottomInsetsModifier = if (consumeInsets) {
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .imePadding()
    } else {
        Modifier
    }
    val shouldCaptureGlass = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
    val pageBackdrop = if (shouldCaptureGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop) else Modifier)
                .background(MaterialTheme.colorScheme.background)
                .kiyoriMistBackdrop(mist),
        )
        CompositionLocalProvider(com.kiyori.design.theme.LocalLiquidGlassBackdrop provides pageBackdrop) {
        Column(Modifier.fillMaxSize().then(bottomInsetsModifier)) {
            if (selecting) FileManagerCategorySelectionTopBar(selected.size, ::selectAll, ::leaveSelection, canSelectAll = canSelect,
                containerColor = mist.chromeFill,
                contentColor = MaterialTheme.colorScheme.onSurface,
                windowInsets = topBarInsets)
            else KiyoriFileSearchTopBar(onBack = ::close,
                backLabel = if (documentSearch) "返回文档工作台" else "返回文件管理",
                windowInsets = topBarInsets,
                trailingAction = {
                    if (catalog.loading) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else com.kiyori.ui.components.KiyoriGlassIconButton(
                        icon = Icons.Outlined.Refresh, contentDescription = "刷新文件索引",
                        enabled = !writing, onClick = { focus.clearFocus(); catalog.refresh() },
                    )
                }) {
                Row(Modifier.heightIn(min = KiyoriSearchGeometry.fieldHeight.dp).padding(start = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(query, { query = it }, Modifier.weight(1f).padding(vertical = 8.dp).focusRequester(requester)
                        .semantics { contentDescription = "搜索文件名称或路径" },
                        singleLine = true, textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }), decorationBox = { inner -> Box {
                            if (query.isEmpty()) Text(if (documentSearch) "搜索本机文档名称或路径" else "搜索文件名称或路径", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            inner()
                        } })
                    if (query.isNotEmpty()) IconButton({ query = ""; requester.requestFocus() }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, "清空搜索", Modifier.size(18.dp))
                    } else Spacer(Modifier.width(12.dp))
                }
            }
            val tabs = listOf<String?>(null) + if (documentSearch) DocumentSearchCategory.entries.map { it.name }
            else listOf(FileManagerCategory.IMAGE, FileManagerCategory.VIDEO, FileManagerCategory.DOCUMENT,
                FileManagerCategory.AUDIO, FileManagerCategory.PACKAGE, FileManagerCategory.ARCHIVE).map { it.name }
            val browsing by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 2 } }
            androidx.compose.animation.AnimatedVisibility(visible = !browsing && !selecting) {
                PrimaryScrollableTabRow(tabs.indexOf(type).coerceAtLeast(0), edgePadding = 8.dp, minTabWidth = 52.dp,
                    containerColor = androidx.compose.ui.graphics.Color.Transparent, divider = {}) {
                    tabs.forEach { value -> Tab(type == value, { type = value; focus.clearFocus() }, enabled = !writing, text = {
                        Text(typeLabel(value), maxLines = 1,
                            color = if (type == value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall, fontWeight = if (type == value) FontWeight.SemiBold else FontWeight.Normal)
                    }) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(when {
                        catalog.loading -> "扫描中 · $formatLabel"
                        results == null -> "查找中 · $formatLabel"
                        else -> listOfNotNull("${files.size} 项", type?.takeIf { browsing }?.let(::typeLabel),
                            formatLabel.takeIf { filter.formats.isNotEmpty() || filter.noExtension }).joinToString(" · ")
                    }, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (snapshot.unreadableCount > 0) {
                        IconButton({ focus.clearFocus(); showScope = true }, Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Info, "有目录无法访问，查看搜索范围", Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                KiyoriToolbarAction(Icons.Outlined.Checklist, if (selecting) "退出选择" else "选择文件", KiyoriActionRole.SELECT,
                    enabled = selecting || canSelect, selected = selecting, showSelectionBackground = false) { focus.clearFocus(); if (selecting) leaveSelection() else selecting = true }
                KiyoriToolbarAction(Icons.Outlined.Tune, "筛选文件", KiyoriActionRole.ORGANIZE, enabled = !writing,
                    selected = filter.active, badge = filter.active, showSelectionBackground = false) { focus.clearFocus(); filterOpen = true }
                KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排序文件", KiyoriActionRole.ARRANGE, enabled = !writing,
                    showSelectionBackground = false) {
                    focus.clearFocus(); sortDraft = sort; descendingDraft = descending; sortOpen = true
                }
                KiyoriToolbarAction(if (grid) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                    if (grid) "视图：切换到列表" else "视图：切换到四列图标", KiyoriActionRole.VIEW, selected = grid,
                    showSelectionBackground = false) {
                    focus.clearFocus(); grid = !grid
                }
            }
            Box(Modifier.fillMaxWidth().height(2.dp)) {
                if (catalog.loading || results == null) LinearProgressIndicator(Modifier.fillMaxSize())
                else HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            // 仅在空结果中补充范围说明，避免正常浏览时额外占用一整行。
            LazyVerticalGrid(columns = GridCells.Fixed(if (grid) 4 else 1), state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(3.dp),
                horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                item(key = "search_notice", span = { GridItemSpan(maxLineSpan) }) { notice() }
                if (files.isNotEmpty() && catalog.error != null) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(catalog.error.orEmpty(), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error)
                }
                if (files.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (catalog.error != null) Icons.Outlined.Info else Icons.Outlined.SearchOff, null,
                            Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(when {
                            catalog.loading || results == null -> "正在查找文件…"
                            catalog.error != null -> "暂时无法读取文件"
                            else -> "未找到文件"
                        }, style = MaterialTheme.typography.bodyMedium)
                        if (!catalog.loading && results != null) {
                            Text(catalog.error ?: "试试更短的关键词，或切换类型、清除筛选。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (snapshot.unreadableCount > 0) TextButton({ showScope = true }) { Text("部分目录无法访问 · 查看范围") }
                            if (catalog.error != null) TextButton({ catalog.refresh() }, enabled = !writing) { Text("重新扫描") }
                            if (filter.active) TextButton({ filterDraft = FileManagerFilterDraft(); filter = FileManagerFilter() }) { Text("清除筛选") }
                        }
                    }
                }
                items(files, key = { it.name }) { file ->
                    CategoryCatalogItem(file, grid, selecting, file.name in selected, enabled = ready && !writing, query = query,
                        onClick = { focus.clearFocus(); if (selecting) toggle(file) else open(file) },
                        onLongClick = { toggle(file) }, onLocation = { location(file) })
                }
            }
            if (selecting) FileManagerCategorySelectionBar(listOf(
                FileManagerCategoryBarAction("分享", Icons.Outlined.Share, WebSessionBrowserMenuTone.NETWORK_LOG, canAct) {
                    manager.shareIndexedFiles(selection.orEmpty(), acrossCategories = true)
                },
                FileManagerCategoryBarAction("复制", Icons.Outlined.ContentCopy, WebSessionBrowserMenuTone.ADD_BOOKMARK, canAct) { transfer = selection.orEmpty() to false },
                FileManagerCategoryBarAction("移动", Icons.AutoMirrored.Rounded.DriveFileMove, WebSessionBrowserMenuTone.BOOKMARKS, canAct) { transfer = selection.orEmpty() to true },
                FileManagerCategoryBarAction("删除", Icons.Outlined.DeleteOutline, WebSessionBrowserMenuTone.AD_MARKING, canAct) {
                    manager.beginCategoryAction(selection.orEmpty(), FileManagerActionKind.DELETE, acrossCategories = true)
                },
                FileManagerCategoryBarAction("更多", Icons.Outlined.MoreHoriz, WebSessionBrowserMenuTone.TOOLBOX, true) { moreOpen = true },
            ))
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (selecting) KiyoriBottomBarGeometry.contentHeight.dp else 0.dp))
        }
    }
    }
    if (foreground) {
        FileManagerContentHost(manager, onBrowser, imageActions = GallerySourceActions(
            settings = onSettings, tools = { showToolbox = true },
            selectAll = ::selectAll, invertSelection = { selected = files.mapTo(linkedSetOf()) { it.name } - selected },
        ))
        // ARC-06: 首页搜索页完整接线归档选项与永久删除开关，与目录页/分类页能力一致。
        if (!manager.imageViewerActive) FileManagerActionDialog(manager.actionState, !writing, manager::dismissAction,
            manager::updateActionName, manager::confirmContextAction, manager::readActionInspection,
            manager::stopActionAfterCurrent, { manager.dismissAction(); onLocation("/回收站", "recycle") },
            onPermanentDeleteChange = manager::updateActionPermanentDelete,
            archiveOptions = { com.kiyori.feature.files.components.FileManagerArchiveActionOptions(manager, it) }) { value ->
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("文件信息", value))
        }
        transfer?.let { (targets, move) -> CategoryDestinationPicker(snapshot.root, move, { transfer = null }) { destination ->
            manager.prepareCategoryTransfer(targets, destination, move, acrossCategories = true); transfer = null
        } }
        if (!manager.imageViewerActive) FileManagerCopyConfirmation(manager.pendingCopy, manager::confirmPaste, manager::dismissPaste)
        if (!manager.imageViewerActive) FileManagerTransferDetails(manager.showTransferDetails && manager.copyConflict == null, manager.transferState,
            onDismiss = { manager.showTransferDetails = false }, onStop = manager::stopTransferAfterCurrent,
            onOpenDestination = { manager.transferState.destination?.let {
                manager.showTransferDetails = false
                onLocation(it.path, it.environment)
            } })
        if (!manager.imageViewerActive) FileManagerCopyConflictDialog(manager.copyConflict, manager.transferState.destination, manager::resolveTransferConflict,
            manager::stopTransferAfterCurrent, manager.transferState.move)
        if (!manager.imageViewerActive) FileManagerRenameDialog(manager.renameState, manager::updateRenameName, manager::confirmRename, manager::dismissRename)
        if (moreOpen) FileContextMenu(
            showMenu = true, onDismissRequest = { moreOpen = false },
            contextMenuFile = selection?.firstOrNull(), fullPath = single?.fullPath ?: "当前搜索结果",
            environmentLabel = "内部存储", indexedFiles = true, indexedLabel = "搜索",
            allArchives = single?.let(::fileManagerCategoryCanExtract) == true,
            selectionCount = selection?.size ?: 0, writing = writing || !ready, localActions = true,
            onExit = { if (writing) busyExit = true else { leaveSelection(); onBack() } },
            onSettings = onSettings, onSelect = {}, onOpen = { openWith = single },
            onCopy = { transfer = selection.orEmpty() to false }, onMove = { transfer = selection.orEmpty() to true },
            onDelete = { manager.beginCategoryAction(selection.orEmpty(), FileManagerActionKind.DELETE, acrossCategories = true) },
            onProperties = { manager.beginCategoryAction(selection.orEmpty(), FileManagerActionKind.PROPERTIES, acrossCategories = true) },
            onShare = { manager.shareIndexedFiles(selection.orEmpty(), acrossCategories = true) },
            onInvertSelection = { selected = files.mapTo(linkedSetOf()) { it.name } - selected },
            allSelected = files.isNotEmpty() && selection?.size == files.size,
            canSelect = canSelect, onClearSelection = { selected = emptySet() }, onSelectAll = ::selectAll,
            onPaste = {}, canPaste = false,
            onRename = { manager.beginRenameIndexedFiles(selection.orEmpty(), acrossCategories = true) },
            onTools = { showToolbox = true }, onZip = {}, onBookmark = {}, onWorkspace = {},
            onExtract = { single?.let { manager.extractIndexedArchive(it, acrossCategories = true) } },
        )
        openWith?.let { file ->
            com.kiyori.feature.files.FileOpenWithDialog(
                file.displayName, onDismiss = { openWith = null },
                onOpen = { kind ->
                    if (onOpenFile != null && kind == com.kiyori.feature.files.models.FileManagerOpenKind.DOCUMENT) open(file)
                    else manager.openIndexedFile(file, acrossCategories = true, preferredKind = kind)
                },
                onLocate = { location(file) })
        }
        if (showToolbox) FileManagerToolboxDrawer(manager, { showToolbox = false }, onOpenAiDialogue, onOpenBrowser,
            onHiddenFiles = { showHiddenDrawer = true }, onTasks = { taskPage = it })
        if (showHiddenDrawer) FileManagerHiddenDrawer(manager) { showHiddenDrawer = false }
        taskPage?.let { recent -> FileManagerTaskDrawer(recent, manager.history.tasks, manager.transferState,
            manager.actionState, writing, manager.copyConflict != null, manager.historyError, { taskPage = null },
            { manager.showTransferDetails = true }, manager::removeTaskRecord,
            { target -> taskPage = null; onLocation(target.path, target.environment) },
            onResetCorruptHistory = manager::archiveAndResetCorruptHistory) }
        if (filterOpen) FileManagerFilterFormDrawer("筛选文件", "内部存储 · ${if (documentSearch) "文档 · " else ""}${typeLabel(type)}",
            filterDraft, true, { filterOpen = false }, { filterDraft = it; filter = it.compile() },
            if (documentSearch) type?.let { DocumentSearchCategory.valueOf(it).formats }
                ?: DocumentSearchCategory.entries.flatMap { it.formats }
            else type?.let { FileManagerCategory.valueOf(it).formats }.orEmpty())
        if (sortOpen) FileManagerBrowseDrawer("排序文件", "当前搜索结果", { sortOpen = false }, footer = { dismiss ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ dismiss() }, Modifier.weight(1f)) { Text("取消") }
                Button({ customSort = true; sort = sortDraft; descending = descendingDraft; dismiss() }, Modifier.weight(1f)) { Text("应用排序") }
            }
        }) { FileManagerSortOptions(sortDraft, descendingDraft, { sortDraft = it }, { descendingDraft = it }) }
        if (busyExit) KiyoriAlertDialog(onDismissRequest = { busyExit = false }, title = { Text("文件操作进行中") },
            text = { Text("请等待当前操作结束，或在进度窗口中停止后再退出搜索。") },
            confirmButton = { TextButton({ busyExit = false }) { Text("继续等待") } })
    }
}

/** 文档入口与实际输入共用几何，切换搜索时不移动返回、搜索框和右侧操作；透明融入连续晨雾画布。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriFileSearchTopBar(
    onBack: () -> Unit,
    backLabel: String,
    backEnabled: Boolean = true,
    windowInsets: WindowInsets = WindowInsets.safeDrawing.only(
        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
    ),
    trailingAction: @Composable () -> Unit,
    searchContent: @Composable () -> Unit,
) {
    KiyoriSettingsTheme {
        val mist = kiyoriMistBackdropColors()
        KiyoriSearchTopBar(
            modifier = Modifier.windowInsetsPadding(windowInsets),
            leading = {
                com.kiyori.ui.components.KiyoriGlassIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = backLabel,
                    onClick = onBack,
                    enabled = backEnabled,
                )
            },
            trailing = trailingAction,
        ) {
            Surface(
                Modifier.weight(1f),
                shape = KiyoriUiShapes.pill,
                color = mist.chromeFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
                content = searchContent,
            )
        }
    }
}

private inline fun <reified T : Any> fileSearchStateSaver(): Saver<T, String> =
    Saver(save = { Json.encodeToString(it) }, restore = { Json.decodeFromString<T>(it) })

/** null 表示结果未就绪或选择已过期；不能将一组已选文件静默缩成当前仍存在的子集。 */
internal fun fileHomeSearchSelection(results: List<FileItem>?, selected: Set<String>): List<FileItem>? {
    if (results == null) return null
    if (selected.isEmpty()) return emptyList()
    return results.filter { it.name in selected }.takeIf { it.size == selected.size }
}

internal fun searchMatchRank(name: String, query: String): Int = when {
    name.equals(query, true) -> 0
    name.startsWith(query, true) -> 1
    name.contains(query, true) -> 2
    else -> 3
}

internal fun fileHomeSearchFormatLabel(filter: FileManagerFilter): String {
    val formats = filter.formats.sorted().map { it.uppercase(java.util.Locale.ROOT) } + if (filter.noExtension) listOf("无扩展名") else emptyList()
    return if (formats.isEmpty()) "全部格式" else formats.joinToString("、")
}
