package com.ai.assistance.operit.ui.main.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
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
import com.ai.assistance.operit.ui.components.KiyoriActionRole
import com.ai.assistance.operit.ui.components.KiyoriToolbarAction
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.CategoryCatalogItem
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.CategoryDestinationPicker
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.FileManagerContentHost
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import com.ai.assistance.operit.ui.features.websession.browser.WebSessionBrowserMenuTone
import com.ai.assistance.operit.util.ReferentialKey
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.window.KiyoriStatusBarAppearanceOverride
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriFileSearchPage(manager: FileManagerViewModel, active: Boolean, onBack: () -> Unit,
    onSettings: () -> Unit, onLocation: (String, String?) -> Unit, onBrowser: (String) -> Unit) = FileManagerCategoryTheme {
    val context = LocalContext.current
    val catalog = manager.categoryCatalog
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val settings by preferences.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(FileManagerSortMode.NAME) }
    var descending by rememberSaveable { mutableStateOf(false) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var filterDraft by rememberSaveable(stateSaver = fileSearchStateSaver<FileManagerFilterDraft>()) { mutableStateOf(FileManagerFilterDraft()) }
    // 确认时冻结的时间边界随页面恢复，不能返回时重新计算“最近七天”。
    var filter by rememberSaveable(stateSaver = fileSearchStateSaver<FileManagerFilter>()) { mutableStateOf(FileManagerFilter()) }
    var filterOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var statusOpen by remember { mutableStateOf(false) }
    var settingsAfterStatus by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    var afterMore by remember { mutableStateOf<(() -> Unit)?>(null) }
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
    LaunchedEffect(active, selecting) {
        if (active && !selecting && !focusedOnce) { requester.requestFocus(); focusedOnce = true }
    }
    LaunchedEffect(active, lifecycle, settings.showHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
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
            manager.isWriting -> busyExit = true
            else -> onBack()
        }
    }
    BackHandler(active, ::close)
    val snapshot = catalog.allIndex
    // 查询代际由 key 管理：条件或索引改变立即撤下旧结果，取消尚未完成的投影。
    val results by key(ReferentialKey(snapshot), query, type, filter, sort, descending) {
        produceState<List<FileItem>?>(null) {
            delay(180)
            value = withContext(Dispatchers.Default) {
                val source = type?.let { kind -> snapshot.copy(files = snapshot.byCategory[FileManagerCategory.valueOf(kind)].orEmpty()) } ?: snapshot
                fileManagerCategoryProjection(source, null, query, sort, descending, filter) { ensureActive() }.files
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
    val requestKey = "$scopeKey|${sort.name}|$descending"
    var previousRequestKey by rememberSaveable { mutableStateOf(requestKey) }
    LaunchedEffect(requestKey) {
        if (previousRequestKey != requestKey) { listState.scrollToItem(0); previousRequestKey = requestKey }
    }
    // 刷新期间快照尚未更新，不接受旧文件集合的操作；整个选择有效才开放批量动作。
    val selection = remember(results?.let(::ReferentialKey), selected) { fileHomeSearchSelection(results, selected) }
    val ready = results != null && !catalog.loading && catalog.error == null && previousScopeKey == scopeKey
    val canSelect = ready && !manager.isWriting && files.isNotEmpty()
    val canAct = ready && !selection.isNullOrEmpty() && !manager.isWriting
    val single = selection?.singleOrNull()
    fun selectAll() { if (canSelect) { selecting = true; selected = files.mapTo(linkedSetOf()) { it.name } } }
    fun toggle(file: FileItem) {
        if (!canSelect) return
        focus.clearFocus(); selecting = true
        selected = if (file.name in selected) selected - file.name else selected + file.name
    }
    fun location(file: FileItem) {
        if (!ready || manager.isWriting) return
        focus.clearFocus()
        onLocation(File(file.fullPath ?: "${snapshot.root}/${file.name}").parent ?: snapshot.root, null)
    }
    val scanIssue = catalog.error != null || snapshot.unreadableCount > 0
    val formatLabel = fileHomeSearchFormatLabel(filter)
    if (active) KiyoriStatusBarAppearanceOverride(darkIcons = MaterialTheme.colorScheme.background.luminance() > 0.5f)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            if (selecting) FileManagerCategorySelectionTopBar(selected.size, ::selectAll, ::leaveSelection, canSelectAll = canSelect)
            else Row(Modifier.fillMaxWidth().heightIn(min = TopAppBarDefaults.TopAppBarExpandedHeight).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(::close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回文件管理") }
                Surface(Modifier.weight(1f), shape = KiyoriUiShapes.field, color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Row(Modifier.heightIn(min = 48.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(query, { query = it }, Modifier.weight(1f).padding(vertical = 8.dp).focusRequester(requester)
                            .semantics { contentDescription = "搜索文件名称或路径" },
                            singleLine = true, textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }), decorationBox = { inner -> Box {
                                if (query.isEmpty()) Text("搜索文件名称或路径", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                inner()
                            } })
                        if (query.isNotEmpty()) IconButton({ query = ""; requester.requestFocus() }) {
                            Icon(Icons.Outlined.Close, "清空搜索", Modifier.size(18.dp))
                        } else Spacer(Modifier.width(12.dp))
                    }
                }
                KiyoriToolbarAction(Icons.Outlined.Refresh, "刷新文件索引", KiyoriActionRole.NAVIGATE,
                    enabled = !manager.isWriting, loading = catalog.loading) { focus.clearFocus(); catalog.refresh() }
            }
            val tabs = listOf<String?>(null) + listOf(FileManagerCategory.IMAGE, FileManagerCategory.VIDEO, FileManagerCategory.DOCUMENT,
                FileManagerCategory.AUDIO, FileManagerCategory.PACKAGE, FileManagerCategory.ARCHIVE).map { it.name }
            PrimaryScrollableTabRow(tabs.indexOf(type).coerceAtLeast(0), edgePadding = 8.dp, minTabWidth = 52.dp,
                containerColor = MaterialTheme.colorScheme.background, divider = {}) {
                tabs.forEach { value -> Tab(type == value, { type = value; focus.clearFocus() }, enabled = !manager.isWriting, text = {
                    Text(value?.let { FileManagerCategory.valueOf(it).label } ?: "全部", maxLines = 1,
                        style = MaterialTheme.typography.bodySmall, fontWeight = if (type == value) FontWeight.SemiBold else FontWeight.Normal)
                }) }
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "查看搜索与扫描状态") {
                    focus.clearFocus(); statusOpen = true
                }, verticalAlignment = Alignment.CenterVertically) {
                    Text(when {
                        catalog.loading -> "扫描中 · $formatLabel"
                        results == null -> "查找中 · $formatLabel"
                        else -> "${files.size} 项 · $formatLabel"
                    }, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (scanIssue) Icon(Icons.Outlined.Info, "扫描结果不完整，点击查看详情", Modifier.padding(start = 2.dp).size(16.dp),
                        tint = MaterialTheme.colorScheme.error)
                }
                KiyoriToolbarAction(Icons.Outlined.Checklist, if (selecting) "退出选择" else "选择文件", KiyoriActionRole.ORGANIZE,
                    enabled = selecting || canSelect, selected = selecting) { focus.clearFocus(); if (selecting) leaveSelection() else selecting = true }
                KiyoriToolbarAction(Icons.Outlined.Tune, "筛选文件", KiyoriActionRole.ORGANIZE, enabled = !manager.isWriting,
                    selected = filter.active, badge = filter.active) { focus.clearFocus(); filterOpen = true }
                KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排序文件", KiyoriActionRole.ARRANGE, enabled = !manager.isWriting) {
                    focus.clearFocus(); sortDraft = sort; descendingDraft = descending; sortOpen = true
                }
                KiyoriToolbarAction(if (grid) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                    if (grid) "视图：切换到列表" else "视图：切换到四列图标", KiyoriActionRole.ARRANGE, selected = grid) {
                    focus.clearFocus(); grid = !grid
                }
            }
            Box(Modifier.fillMaxWidth().height(2.dp)) {
                if (catalog.loading || results == null) LinearProgressIndicator(Modifier.fillMaxSize())
                else HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            // 提示和空态属于结果区域；顶栏始终三行，选择动作固定在底部。
            LazyVerticalGrid(columns = GridCells.Fixed(if (grid) 4 else 1), state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(3.dp),
                horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                if (files.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (scanIssue) Icons.Outlined.Info else Icons.Outlined.SearchOff, null,
                            Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(when {
                            catalog.loading || results == null -> "正在查找文件…"
                            catalog.error != null -> "暂时无法读取文件"
                            else -> "未找到文件"
                        }, style = MaterialTheme.typography.bodyMedium)
                        if (!catalog.loading && results != null) {
                            Text(if (scanIssue) "扫描未完整完成，可查看详情、检查权限后重试。" else "试试更短的关键词，或切换类型、清除筛选。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (scanIssue) TextButton({ statusOpen = true }) { Text("查看扫描详情") }
                            if (filter.active) TextButton({ filterDraft = FileManagerFilterDraft(); filter = FileManagerFilter() }) { Text("清除筛选") }
                        }
                    }
                }
                items(files, key = { it.name }) { file ->
                    CategoryCatalogItem(file, grid, selecting, file.name in selected, enabled = ready && !manager.isWriting, query = query,
                        onClick = { focus.clearFocus(); if (selecting) toggle(file) else manager.openIndexedFile(file, acrossCategories = true) },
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
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (selecting) 76.dp else 0.dp))
    }
    if (active) {
        FileManagerContentHost(manager, onBrowser)
        FileManagerActionDialog(manager.actionState, !manager.isWriting, manager::dismissAction,
            manager::updateActionName, manager::confirmContextAction, manager::readActionInspection,
            manager::stopActionAfterCurrent, { manager.dismissAction(); onLocation("/回收站", "recycle") }) { value ->
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("文件信息", value))
        }
        transfer?.let { (targets, move) -> CategoryDestinationPicker(snapshot.root, move, { transfer = null }) { destination ->
            manager.prepareCategoryTransfer(targets, destination, move, acrossCategories = true); transfer = null
        } }
        FileManagerCopyConfirmation(manager.pendingCopy, manager::confirmPaste, manager::dismissPaste)
        FileManagerTransferDetails(manager.showTransferDetails && manager.copyConflict == null, manager.transferState,
            onDismiss = { manager.showTransferDetails = false }, onStop = manager::stopTransferAfterCurrent,
            onOpenDestination = { manager.transferState.destination?.let {
                manager.showTransferDetails = false
                onLocation(it.path, it.environment)
            } })
        FileManagerCopyConflictDialog(manager.copyConflict, manager.transferState.destination, manager::resolveTransferConflict,
            manager::stopTransferAfterCurrent, manager.transferState.move)
        FileManagerRenameDialog(manager.renameState, manager::updateRenameName, manager::confirmRename, manager::dismissRename)
        if (moreOpen) FileManagerBrowseDrawer("文件操作", "已选择 ${selected.size} 项", onDismiss = {
            moreOpen = false
            // 等抽屉退场再打开确认/目标窗口，避免两个模态争夺焦点与 Back。
            val action = afterMore; afterMore = null; action?.invoke()
        }) { dismiss ->
            fun runAfterClose(action: () -> Unit) { afterMore = action; dismiss() }
            FileManagerActionRow("全选", icon = Icons.Outlined.SelectAll, tone = KiyoriSemanticTone.BLUE, enabled = canSelect) { runAfterClose(::selectAll) }
            FileManagerActionRow("全不选", icon = Icons.Outlined.CheckBoxOutlineBlank, tone = KiyoriSemanticTone.BLUE,
                enabled = selected.isNotEmpty() && !manager.isWriting) { runAfterClose { selected = emptySet() } }
            FileManagerActionRow("反选", icon = Icons.Outlined.FlipToBack, tone = KiyoriSemanticTone.BLUE, enabled = canSelect) {
                runAfterClose { selected = files.mapTo(linkedSetOf()) { it.name } - selected }
            }
            FileManagerActionRow(if (selected.size > 1) "批量改名" else "重命名", icon = Icons.Outlined.DriveFileRenameOutline,
                tone = KiyoriSemanticTone.PURPLE, enabled = canAct) {
                runAfterClose { manager.beginRenameIndexedFiles(selection.orEmpty(), acrossCategories = true) }
            }
            FileManagerActionRow("属性", icon = Icons.Outlined.Info, tone = KiyoriSemanticTone.BLUE, enabled = canAct) {
                runAfterClose { manager.beginCategoryAction(selection.orEmpty(), FileManagerActionKind.PROPERTIES, acrossCategories = true) }
            }
            FileManagerActionRow("打开文件", icon = Icons.Outlined.OpenInBrowser, tone = KiyoriSemanticTone.GREEN, enabled = canAct && single != null) {
                runAfterClose { single?.let { manager.openIndexedFile(it, acrossCategories = true) } }
            }
            FileManagerActionRow("所在目录", icon = Icons.Outlined.FolderOpen, tone = KiyoriSemanticTone.ORANGE, enabled = canAct && single != null) {
                runAfterClose { single?.let(::location) }
            }
            if (manager.transferState.results.isNotEmpty() || manager.transferState.running)
                FileManagerActionRow("复制 / 移动进度", icon = Icons.Outlined.PendingActions, tone = KiyoriSemanticTone.BLUE) {
                    runAfterClose { manager.showTransferDetails = true }
                }
        }
        if (filterOpen) FileManagerFilterFormDrawer("筛选文件", "内部存储 · ${type?.let { FileManagerCategory.valueOf(it).label } ?: "全部文件"}",
            filterDraft, true, { filterOpen = false }, { filterDraft = it; filter = it.compile() },
            type?.let { FileManagerCategory.valueOf(it).formats }.orEmpty())
        if (sortOpen) FileManagerBrowseDrawer("排序文件", "当前搜索结果", { sortOpen = false }, footer = { dismiss ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ dismiss() }, Modifier.weight(1f)) { Text("取消") }
                Button({ sort = sortDraft; descending = descendingDraft; dismiss() }, Modifier.weight(1f)) { Text("应用排序") }
            }
        }) { FileManagerSortOptions(sortDraft, descendingDraft, { sortDraft = it }, { descendingDraft = it }) }
        if (statusOpen) FileManagerBrowseDrawer("搜索与扫描状态", "内部存储", {
            statusOpen = false
            if (settingsAfterStatus) { settingsAfterStatus = false; onSettings() }
        }) { dismiss ->
            Text("按文件名称或相对路径搜索；范围遵循文件管理器隐藏设置，不包含 Linux、网络、SAF 或文件正文。",
                style = MaterialTheme.typography.bodySmall)
            Text(when {
                catalog.loading -> "正在刷新文件索引…"
                catalog.error != null -> "读取失败：${catalog.error}"
                snapshot.unreadableCount > 0 -> "${snapshot.unreadableCount} 个位置无法读取，结果可能不完整。"
                else -> "扫描完成，当前范围未发现读取错误。"
            }, style = MaterialTheme.typography.bodyMedium, color = if (scanIssue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (filter.active) Text("当前筛选：$formatLabel；多个条件同时满足才会显示。", style = MaterialTheme.typography.bodySmall)
            TextButton({ catalog.refresh() }, enabled = !catalog.loading && !manager.isWriting) { Text("重新扫描") }
            TextButton({ settingsAfterStatus = true; dismiss() }, enabled = !manager.isWriting) { Text("设置与权限") }
        }
        if (busyExit) AlertDialog(onDismissRequest = { busyExit = false }, title = { Text("文件操作进行中") },
            text = { Text("请等待当前操作结束，或在进度窗口中停止后再退出搜索。") },
            confirmButton = { TextButton({ busyExit = false }) { Text("继续等待") } })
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

internal fun fileHomeSearchFormatLabel(filter: FileManagerFilter): String {
    val formats = filter.formats.sorted().map { it.uppercase(java.util.Locale.ROOT) } + if (filter.noExtension) listOf("无扩展名") else emptyList()
    return if (formats.isEmpty()) "全部格式" else formats.joinToString("、")
}
