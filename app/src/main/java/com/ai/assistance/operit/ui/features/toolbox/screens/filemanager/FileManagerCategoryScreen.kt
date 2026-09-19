package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.ai.assistance.operit.ui.components.KiyoriFolderIcon
import com.ai.assistance.operit.data.preferences.categoryView
import com.ai.assistance.operit.util.ReferentialKey
import com.ai.assistance.operit.data.preferences.withCategoryView
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.utils.formatFileSize
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import com.ai.assistance.operit.ui.features.websession.browser.WebSessionBrowserMenuTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.window.KiyoriStatusBarAppearanceOverride
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileManagerCategoryScreen(manager: FileManagerViewModel, onBack: () -> Unit,
    onSettings: () -> Unit, modifier: Modifier = Modifier, onOpenAiDialogue: () -> Unit, onOpenBrowser: (() -> Unit)?) {
    val catalog = manager.categoryCatalog
    val context = LocalContext.current
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val settings by preferences.state.collectAsState()
    val category = catalog.category
    val view = settings.categoryView(category)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var searchDrawer by remember { mutableStateOf(false) }
    var filterDrawer by remember { mutableStateOf(false) }
    var sortDrawer by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var showToolbox by remember { mutableStateOf(false) }
    var showHiddenDrawer by remember { mutableStateOf(false) }
    var taskPage by remember { mutableStateOf<Boolean?>(null) }
    var openWith by remember { mutableStateOf<FileItem?>(null) }
    var folderMenu by remember { mutableStateOf<FileManagerCategoryFolder?>(null) }
    var transfer by remember { mutableStateOf<Pair<List<FileItem>, Boolean>?>(null) }
    var busyExit by remember { mutableStateOf(false) }
    val selection = catalog.selectedFiles()
    val selectionMode = catalog.selectionMode
    val canAct = selection.isNotEmpty() && !manager.isWriting

    // 快照归 ViewModel：分类页只声明可见，离开不再取消扫描，返回也不重新索引。
    LaunchedEffect(catalog, lifecycle, settings.showHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            catalog.attach(fileManagerCategoryAccessKey(context))
            try { awaitCancellation() } finally { catalog.detach() }
        }
    }
    val directory = if (view.folders) catalog.directory else null
    val scopeLabel = directory?.takeIf { it.isNotEmpty() }?.let { "内部存储 / $it" } ?: "内部存储"
    val snapshot = catalog.index
    val query = catalog.query
    // 范围变更时不显示旧范围的文件；同范围排序可以保留内容，避免选中屏幕上已过期的对象。
    val projectionState = key(category, directory, query, catalog.filter, ReferentialKey(snapshot)) {
        produceState<FileManagerCategoryProjection?>(null, view.sort, view.descending) {
            value = withContext(Dispatchers.Default) { fileManagerCategoryProjection(snapshot, directory, query,
                view.sort, view.descending, catalog.filter) { ensureActive() } }
        }
    }
    val projection by projectionState
    fun leaveSelection() { catalog.exitSelection() }
    fun back() {
        when {
            catalog.navigateBack(view.folders) -> Unit
            manager.isWriting -> busyExit = true
            else -> onBack()
        }
    }
    BackHandler(onBack = ::back)
    FileManagerCategoryTheme {
        KiyoriStatusBarAppearanceOverride(darkIcons = MaterialTheme.colorScheme.background.luminance() > 0.5f)
        Scaffold(modifier.fillMaxSize(), containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                if (selectionMode) FileManagerCategorySelectionTopBar(selection.size,
                    onSelectAll = { catalog.select(catalog.matchingFiles(directory)) }, onCancel = ::leaveSelection)
                else FileManagerCategoryBrowseTopBar(category, view.grid, catalog.query.isNotEmpty(), catalog.hasFilter,
                    onBack = ::back, onSearch = { searchDrawer = true }, onFilter = { filterDrawer = true },
                    onSort = { sortDrawer = true }, onToggleView = { preferences.update { it.withCategoryView(category, view.copy(grid = !view.grid)) } })
            },
            bottomBar = {
                if (selectionMode) FileManagerCategorySelectionBar(listOf(
                    FileManagerCategoryBarAction("分享", Icons.Outlined.Share, WebSessionBrowserMenuTone.NETWORK_LOG, canAct) { manager.shareIndexedFiles(selection) },
                    FileManagerCategoryBarAction("复制", Icons.Outlined.ContentCopy, WebSessionBrowserMenuTone.ADD_BOOKMARK, canAct) { transfer = selection to false },
                    FileManagerCategoryBarAction("移动", Icons.AutoMirrored.Rounded.DriveFileMove, WebSessionBrowserMenuTone.BOOKMARKS, canAct) { transfer = selection to true },
                    FileManagerCategoryBarAction("删除", Icons.Rounded.DeleteOutline, WebSessionBrowserMenuTone.AD_MARKING, canAct) { manager.beginCategoryAction(selection, FileManagerActionKind.DELETE) },
                    FileManagerCategoryBarAction("更多", Icons.Rounded.MoreHoriz, WebSessionBrowserMenuTone.TOOLBOX, true) { moreMenu = true },
                ))
            }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.background)) {
                FileManagerCategoryScopeTabs(category, view.folders) { folders ->
                    preferences.update { it.withCategoryView(category, view.copy(folders = folders)) }; leaveSelection()
                }
                val content = projection
                val countLabel = when {
                    content == null -> "统计中"
                    view.folders && content.folders.isNotEmpty() -> "${content.folders.size} 个文件夹 · ${content.files.size} 项"
                    else -> "${content.files.size} 项"
                }
                // 选择跨目录保留：路径跳转与进入文件夹都不清除已选，退出选择态才归零。
                FileManagerCategoryPathBar(directory.orEmpty(), countLabel) { catalog.directory = it }
                if (catalog.query.isNotEmpty() || catalog.hasFilter) Row(Modifier.fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (catalog.query.isNotEmpty()) FileManagerCategoryScopeChip("搜索：${catalog.query}") { catalog.query = ""; leaveSelection() }
                    if (catalog.hasFilter) FileManagerCategoryScopeChip("已筛选") { catalog.applyFilter(FileManagerFilterDraft()) }
                }
                catalog.error?.let { error ->
                    Text(error, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.padding(horizontal = 4.dp)) {
                        TextButton(onClick = catalog::refresh) { Text("重试") }
                        TextButton(onClick = onSettings) { Text("设置与权限") }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val scrollKey = "${view.folders}|$directory|${view.grid}|${catalog.query}|${view.sort}|${view.descending}"
                    key(scrollKey, catalog.filter) {
                        val position = remember(scrollKey) { catalog.scrollPosition(scrollKey) }
                        val gridState = rememberLazyGridState(position.index, position.offset)
                        LaunchedEffect(gridState, scrollKey) {
                            snapshotFlow { FileManagerScrollPosition(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) }
                                .collect { catalog.saveScroll(scrollKey, it) }
                        }
                        FileManagerPullRefresh(gridState, catalog.loading, true, catalog::refresh) {
                            LazyVerticalGrid(columns = GridCells.Fixed(if (view.grid) 4 else 1), state = gridState,
                                modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                items(content?.folders.orEmpty(), key = { "folder:${it.path}" }, span = { GridItemSpan(maxLineSpan) }) { folder ->
                                    Row(Modifier.fillMaxWidth().combinedClickable(onClick = { catalog.directory = folder.path },
                                        onLongClick = { folderMenu = folder }).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        FileManagerIconBadge(Icons.Rounded.Folder, com.kiyori.design.theme.KiyoriSemanticTone.ORANGE)
                                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                            Text(folder.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${folder.count} 项${category.label}（含子文件夹）", style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(Icons.Rounded.ChevronRight, "进入文件夹", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                items(content?.files.orEmpty(), key = { "file:${it.name}" }) { file ->
                                    CategoryCatalogItem(file, view.grid, selectionMode, file.name in catalog.selected,
                                        onClick = { if (selectionMode) catalog.toggle(file.name) else manager.openIndexedFile(file) },
                                        onLongClick = { catalog.toggle(file.name) },
                                        enabled = !manager.isWriting && !catalog.loading && catalog.error == null && content != null,
                                        query = catalog.query,
                                        onLocation = { manager.locateIndexedFile(file.name) })
                                }
                                if (content?.files.isNullOrEmpty() && content?.folders.isNullOrEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 96.dp), contentAlignment = Alignment.Center) {
                                        Text(when {
                                            catalog.error != null -> "未取得可用${category.label}索引"
                                            content == null || catalog.loading && !catalog.loaded -> "正在整理内部存储的${category.label}…"
                                            catalog.query.isNotBlank() || catalog.hasFilter -> "没有符合当前搜索或筛选条件的${category.label}"
                                            else -> "此范围没有可访问的${category.label}，下拉可重新扫描"
                                        }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                if (manager.transferState.running || manager.actionState?.running == true)
                    Text("文件操作进行中，请等待结果", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
                else if (manager.transferState.results.isNotEmpty()) TextButton(onClick = { manager.showTransferDetails = true },
                    modifier = Modifier.padding(start = 4.dp)) { Text("查看最近复制 / 移动结果") }
            }
        }
        folderMenu?.let { folder ->
            AlertDialog(onDismissRequest = { folderMenu = null }, title = { Text(folder.name) },
                text = { Text("此视图只展示${category.label}。选择其中${category.label}会加入当前索引中该文件夹及其子文件夹的${category.label}，并遵循当前搜索与筛选范围；其他类型文件保持原样。") },
                confirmButton = { TextButton(onClick = {
                    catalog.addAll(catalog.matchingFiles(folder.path)); folderMenu = null
                }) { Text("选择其中${category.label}") } }, dismissButton = { TextButton(enabled = !manager.isWriting, onClick = {
                    manager.locateIndexedFile(folder.path, directory = true); folderMenu = null
                }) { Text("打开实际目录") } })
        }
        transfer?.let { (files, move) ->
            CategoryDestinationPicker(manager.initialPath, move, onDismiss = { transfer = null }, onChoose = {
                manager.prepareCategoryTransfer(files, it, move); transfer = null
            })
        }
        if (busyExit) AlertDialog(onDismissRequest = { busyExit = false }, title = { Text("文件操作仍在进行") },
            text = { Text("请等待本次操作完成；复制或移动可在进度窗口选择完成当前项后停止。") },
            confirmButton = { TextButton(onClick = { busyExit = false; manager.showTransferDetails = true }) { Text("查看进度") } })
        FileManagerActionDialog(manager.actionState, !manager.isWriting, manager::dismissAction, manager::updateActionName,
            manager::confirmContextAction, manager::readActionInspection, manager::stopActionAfterCurrent,
            onOpenRecycleBin = { manager.openActionRecycleBin(); manager.showCategoryLocation() },
            onCopyText = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("${category.label}信息", it)) })
        if (searchDrawer) FileManagerCategorySearchDrawer(category, catalog.query, scopeLabel, { searchDrawer = false }) {
            catalog.query = it; catalog.exitSelection()
        }
        if (filterDrawer) FileManagerCategoryFilterDrawer(category, catalog.filterDraft, scopeLabel, { filterDrawer = false }) { draft ->
            catalog.applyFilter(draft)
        }
        if (sortDrawer) FileManagerCategorySortDrawer(category, view.sort, view.descending, { sortDrawer = false }) { mode, descending ->
            preferences.update { it.withCategoryView(category, view.copy(sort = mode, descending = descending)) }
        }
        // 完整菜单的范围统计只在展开时计算，避免浏览和选择每次重组都遍历整份索引。
        if (moreMenu) FileContextMenu(
            showMenu = moreMenu, onDismissRequest = { moreMenu = false },
            contextMenuFile = selection.firstOrNull(), fullPath = selection.singleOrNull()?.fullPath
                ?: "内部存储${directory?.takeIf { it.isNotEmpty() }?.let { " / $it" }.orEmpty()}",
            environmentLabel = "内部存储", indexedFiles = true, indexedLabel = category.label,
            allArchives = selection.singleOrNull()?.let(::fileManagerCategoryCanExtract) == true, selectionCount = selection.size,
            writing = manager.isWriting, localActions = true,
            onExit = { if (manager.isWriting) busyExit = true else { leaveSelection(); onBack() } }, onSettings = onSettings,
            onSelect = {}, onOpen = { openWith = selection.singleOrNull() },
            onCopy = { transfer = selection to false }, onMove = { transfer = selection to true },
            onDelete = { manager.beginCategoryAction(selection, FileManagerActionKind.DELETE) },
            onProperties = { manager.beginCategoryAction(selection, FileManagerActionKind.PROPERTIES) },
            onShare = { manager.shareIndexedFiles(selection) },
            onInvertSelection = { catalog.invert(catalog.matchingFiles(directory)) },
            allSelected = catalog.matchingFiles(directory).let { files ->
                files.isNotEmpty() && files.all { it.name in catalog.selected }
            },
            canSelect = catalog.matchingFiles(directory).isNotEmpty(),
            onClearSelection = catalog::clearSelection,
            onSelectAll = { catalog.select(catalog.matchingFiles(directory)) },
            onPaste = {}, canPaste = false, onRename = { manager.beginRenameIndexedFiles(selection) }, onTools = { showToolbox = true }, onZip = {},
            onBookmark = {}, onExtract = { selection.singleOrNull()?.let(manager::extractIndexedArchive) }, onWorkspace = {},
        )
        openWith?.let { file ->
            AlertDialog(onDismissRequest = { openWith = null }, title = { Text("打开方式") },
                text = { Column {
                    FileManagerActionRow("内置文件管理器", "打开该文件所在位置", Icons.Rounded.FolderOpen,
                        com.kiyori.design.theme.KiyoriSemanticTone.ORANGE, enabled = !manager.isWriting,
                        onClick = { openWith = null; manager.locateIndexedFile(file.name) })
                    FileManagerActionRow(fileManagerCategoryOpenLabel(file), file.displayName, com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.utils.getFileIcon(file),
                        fileManagerFileKind(file).iconTone(), enabled = !manager.isWriting,
                        onClick = { openWith = null; manager.openIndexedFile(file) })
                } }, confirmButton = { TextButton(onClick = { openWith = null }) { Text("取消") } })
        }
        FileManagerCopyConfirmation(manager.pendingCopy, manager::confirmPaste, manager::dismissPaste)
        FileManagerTransferDetails(manager.showTransferDetails && manager.copyConflict == null, manager.transferState,
            onDismiss = { manager.showTransferDetails = false }, onStop = manager::stopTransferAfterCurrent,
            onOpenDestination = { manager.openTransferDestination(); manager.showCategoryLocation() })
        FileManagerCopyConflictDialog(manager.copyConflict, manager.transferState.destination, manager::resolveTransferConflict,
            manager::stopTransferAfterCurrent, manager.transferState.move)
        if (showToolbox) FileManagerToolboxDrawer(manager, { showToolbox = false }, onOpenAiDialogue, onOpenBrowser,
            onHiddenFiles = { showHiddenDrawer = true }, onTasks = { taskPage = it })
        if (showHiddenDrawer) FileManagerHiddenDrawer(manager) { showHiddenDrawer = false }
        taskPage?.let { recent -> FileManagerTaskDrawer(recent, manager.history.tasks, manager.transferState,
            manager.actionState, manager.isWriting, manager.copyConflict != null, manager.historyError, { taskPage = null },
            { manager.showTransferDetails = true }, manager::removeTaskRecord,
            { location -> manager.navigateToPath(location.path, location.environment); manager.showCategoryLocation() }) }
        FileManagerRenameDialog(manager.renameState, manager::updateRenameName, manager::confirmRename, manager::dismissRename)
        FileManagerContentHost(manager)
    }
}

@Composable
private fun FileManagerCategoryScopeChip(label: String, onClear: () -> Unit) {
    AssistChip(onClick = onClear, label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Rounded.Close, "清除$label", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) })
}

@Composable
internal fun CategoryCatalogItem(file: FileItem, grid: Boolean, selectionMode: Boolean, selected: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, enabled: Boolean = true, query: String = "",
    onLocation: (() -> Unit)? = null) {
    val context = LocalContext.current
    val color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background
    val modifier = Modifier.fillMaxWidth().background(color).semantics { this.selected = selected }
        .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "选择文件")
    val highlight = MaterialTheme.colorScheme.primary
    val name = remember(file.displayName, query, highlight) { buildAnnotatedString {
        append(file.displayName)
        val term = query.trim()
        if (term.isNotEmpty()) {
            var start = file.displayName.indexOf(term, ignoreCase = true)
            while (start >= 0) {
                addStyle(SpanStyle(color = highlight), start, start + term.length)
                start = file.displayName.indexOf(term, start + term.length, ignoreCase = true)
            }
        }
    } }
    @Composable fun thumbnail(modifier: Modifier) {
        var failed by remember(file.fullPath, file.lastModified, file.size) { mutableStateOf(false) }
        Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            FileManagerFileBadge(file)
            if (fileManagerFileKind(file) == FileManagerFileKind.IMAGE && file.fullPath != null) AsyncImage(model = ImageRequest.Builder(context).data(File(file.fullPath))
                .memoryCacheKey("${file.fullPath}:${file.lastModified}:${file.size}").size(320).build(),
                onError = { failed = true }, onSuccess = { failed = false },
                contentDescription = file.displayName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (failed) Text("无法预览", style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomCenter).background(MaterialTheme.colorScheme.surface))
            // 选择态必须给未选中的项也留出可见的勾选框，否则无法判断哪些项目参与批量操作。
            if (selectionMode) CategorySelectionMark(selected, Modifier.align(Alignment.TopEnd).padding(5.dp))
        }
    }
    @Composable fun locationButton(modifier: Modifier = Modifier, corner: Boolean = false) {
        if (!selectionMode && onLocation != null) IconButton(onClick = onLocation, enabled = enabled,
            modifier = modifier.size(48.dp)) {
            KiyoriFolderIcon(Icons.Rounded.FolderOpen, "打开${file.displayName}所在目录",
                Modifier.then(if (corner) Modifier.offset(x = 6.dp, y = 6.dp) else Modifier).size(20.dp))
        }
    }
    if (grid) Column(modifier.padding(1.dp)) {
        Box {
            thumbnail(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.small))
            // 入口只覆盖缩略图内部，不占用下方文件名的布局或点击区域。
            locationButton(Modifier.align(Alignment.BottomEnd), corner = true)
        }
        Text(name, Modifier.padding(vertical = 2.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall)
    } else Row(modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        thumbnail(Modifier.size(56.dp).clip(MaterialTheme.shapes.small))
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            val date = remember(file.lastModified) { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(file.lastModified)) }
            Text("$date · ${formatFileSize(file.size)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(file.name.substringBeforeLast('/', "内部存储"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        locationButton()
    }
}

@Composable
private fun CategorySelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(4.dp)
    Box(modifier.size(18.dp).clip(shape)
        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
        .border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
        .clearAndSetSemantics { stateDescription = if (selected) "已选择" else "未选择" }, contentAlignment = Alignment.Center) {
        if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoryDestinationPicker(root: String, move: Boolean, onDismiss: () -> Unit, onChoose: (String) -> Unit) {
    var path by rememberSaveable { mutableStateOf(root) }
    var directories by remember { mutableStateOf<List<File>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(path) {
        loading = true; error = null
        try {
            directories = withContext(Dispatchers.IO) {
                val directory = File(path)
                check(directory.canonicalFile.toPath().startsWith(File(root).canonicalFile.toPath())) { "目标必须位于内部存储" }
                checkNotNull(directory.listFiles()) { "无法读取目录，请检查权限" }.filter {
                    it.name != ".kiyori-recycle-bin" && Files.isDirectory(it.toPath(), LinkOption.NOFOLLOW_LINKS)
                }.sortedBy { it.name.lowercase(Locale.ROOT) }
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) { directories = emptyList(); error = failure.message ?: "无法读取目录"
        } finally { loading = false }
    }
    // 返回先退到上一级，只有停在根位置时才关闭选择器，与浏览页的路径导航保持同一手势含义。
    fun up() { if (path == root) onDismiss() else path = File(path).parent?.takeIf { it.length >= root.length } ?: root }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false,
        dismissOnBackPress = false, decorFitsSystemWindows = false)) {
        BackHandler(onBack = ::up)
        Surface(Modifier.fillMaxSize()) {
            Scaffold(contentWindowInsets = WindowInsets.safeDrawing, topBar = {
                TopAppBar(title = { Text(if (move) "选择移动目标" else "选择复制目标") }, navigationIcon = {
                    IconButton(onClick = ::up) { Icon(Icons.AutoMirrored.Filled.ArrowBack, if (path == root) "取消选择目标" else "返回上一级", tint = MaterialTheme.colorScheme.onSurface) }
                })
            }, bottomBar = { Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(enabled = !loading && error == null, onClick = { onChoose(path) }) { Text("选择此文件夹") }
            } }) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    FileManagerCategoryPathBar(path.removePrefix(root).trim('/'),
                        if (loading) "读取中" else "${directories.size} 个文件夹") { target ->
                        path = if (target.isEmpty()) root else "$root/$target"
                    }
                    error?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
                    LazyColumn { items(if (loading) emptyList() else directories, key = { it.path }) { directory ->
                        ListItem(headlineContent = { Text(directory.name) }, leadingContent = { FileManagerIconBadge(Icons.Rounded.Folder, com.kiyori.design.theme.KiyoriSemanticTone.ORANGE) },
                            modifier = Modifier.clip(KiyoriUiShapes.control).combinedClickable(onClick = { path = directory.path }))
                    } }
                }
            }
        }
    }
}
