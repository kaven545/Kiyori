package com.kiyori.feature.files

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.data.preferences.categoryView
import com.ai.assistance.operit.data.preferences.withCategoryView
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.files.components.*
import com.kiyori.feature.files.components.FileContextMenu
import com.kiyori.feature.files.components.FileManagerActionDialog
import com.kiyori.feature.files.components.FileManagerCategoryBarAction
import com.kiyori.feature.files.components.FileManagerCategoryBrowseTopBar
import com.kiyori.feature.files.components.FileManagerCategoryFilterDrawer
import com.kiyori.feature.files.components.FileManagerCategoryPathBar
import com.kiyori.feature.files.components.FileManagerCategoryScopeTabs
import com.kiyori.feature.files.components.FileManagerCategorySearchDrawer
import com.kiyori.feature.files.components.FileManagerCategorySelectionBar
import com.kiyori.feature.files.components.FileManagerCategorySelectionTopBar
import com.kiyori.feature.files.components.FileManagerCategorySortDrawer
import com.kiyori.feature.files.components.FileManagerCategoryTheme
import com.kiyori.feature.files.components.FileManagerCopyConfirmation
import com.kiyori.feature.files.components.FileManagerCopyConflictDialog
import com.kiyori.feature.files.components.FileManagerHiddenDrawer
import com.kiyori.feature.files.components.FileManagerIconBadge
import com.kiyori.feature.files.components.FileManagerPullRefresh
import com.kiyori.feature.files.components.FileManagerRenameDialog
import com.kiyori.feature.files.components.FileManagerTaskDrawer
import com.kiyori.feature.files.components.FileManagerThumbnail
import com.kiyori.feature.files.components.FileManagerToolboxDrawer
import com.kiyori.feature.files.components.FileManagerTransferDetails
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerActionKind
import com.kiyori.feature.files.models.FileManagerCategoryFolder
import com.kiyori.feature.files.models.FileManagerCategoryProjection
import com.kiyori.feature.files.models.FileManagerFilterDraft
import com.kiyori.feature.files.models.FileManagerScrollPosition
import com.kiyori.feature.files.models.fileManagerCategoryAccessKey
import com.kiyori.feature.files.models.fileManagerCategoryCanExtract
import com.kiyori.feature.files.models.fileManagerCategoryProjection
import com.kiyori.feature.files.utils.formatFileSize
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.platform.util.ReferentialKey
import com.kiyori.platform.window.KiyoriStatusBarAppearanceOverride
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.rememberKiyoriFloatingBottomBarClearance
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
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
    val shortcut = catalog.shortcut
    val label = catalog.fileLabel
    val viewKey = catalog.sessionKey
    val view = if (shortcut == null) settings.categoryView(category)
        else settings.categoryViews[viewKey] ?: com.ai.assistance.operit.data.preferences.FileManagerCategoryView()
    fun updateView(value: com.ai.assistance.operit.data.preferences.FileManagerCategoryView) {
        preferences.update { if (shortcut == null) it.withCategoryView(category, value)
            else it.copy(categoryViews = it.categoryViews + (viewKey to value)) }
    }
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
    val selection = remember(catalog.index, catalog.selected) { catalog.selectedFiles() }
    val selectionMode = catalog.selectionMode
    val canBrowse = !manager.isWriting && !catalog.loading && catalog.error == null
    val canAct = selection.isNotEmpty() && canBrowse

    // 快照归 ViewModel：分类页只声明可见，离开不再取消扫描，返回也不重新索引。
    LaunchedEffect(catalog, lifecycle, settings.showHiddenFiles, settings.showSystemHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            catalog.attach(fileManagerCategoryAccessKey(context))
            try { awaitCancellation() } finally { catalog.detach() }
        }
    }
    val directory = if (view.folders) catalog.directory else null
    val scopeLabel = directory?.takeIf { it.isNotEmpty() }?.let { "内部存储 / $it" }
        ?: shortcut?.roots?.joinToString("、") { it.ifEmpty { "内部存储" } } ?: "内部存储"
    val snapshot = catalog.index
    val query = catalog.query
    // 范围变更时不显示旧范围的文件；同范围排序可以保留内容，避免选中屏幕上已过期的对象。
    val projectionState = key(viewKey, directory, query, catalog.filter, ReferentialKey(snapshot)) {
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
        val mist = kiyoriMistBackdropColors()
        KiyoriStatusBarAppearanceOverride(darkIcons = MaterialTheme.colorScheme.background.luminance() > 0.5f)
        val selectionFloatingClearance = if (selectionMode) rememberKiyoriFloatingBottomBarClearance() else 0.dp
        val shouldCaptureCatGlass = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
        val catBgBackdrop = if (shouldCaptureCatGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
        val catContentBackdrop = if (shouldCaptureCatGlass) rememberLayerBackdrop() else null
        val catCombinedBackdrop = if (catBgBackdrop != null && catContentBackdrop != null) {
            rememberCombinedBackdrop(catBgBackdrop, catContentBackdrop)
        } else {
            catBgBackdrop ?: catContentBackdrop
        }
        Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (catBgBackdrop != null) Modifier.layerBackdrop(catBgBackdrop) else Modifier)
                .background(MaterialTheme.colorScheme.background)
                .kiyoriMistBackdrop(mist),
        )
        Scaffold(Modifier.fillMaxSize(), containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                CompositionLocalProvider(com.kiyori.design.theme.LocalLiquidGlassBackdrop provides catBgBackdrop) {
                    if (selectionMode) FileManagerCategorySelectionTopBar(selection.size,
                        onSelectAll = { catalog.select(catalog.matchingFiles(directory)) }, onCancel = ::leaveSelection, canSelectAll = canBrowse && projection != null)
                    else FileManagerCategoryBrowseTopBar(category, view.grid, catalog.query.isNotEmpty(), catalog.hasFilter,
                        onBack = ::back, onSearch = { searchDrawer = true }, onFilter = { filterDrawer = true },
                        onSort = { sortDrawer = true }, onToggleView = { updateView(view.copy(grid = !view.grid)) }, label = catalog.label)
                }
            }) { padding ->
            val layoutDirection = LocalLayoutDirection.current
            val bottomInsetPadding = padding.calculateBottomPadding()
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (catContentBackdrop != null) Modifier.layerBackdrop(catContentBackdrop) else Modifier)
                    .padding(
                        start = padding.calculateStartPadding(layoutDirection),
                        top = padding.calculateTopPadding(),
                        end = padding.calculateEndPadding(layoutDirection),
                        bottom = 0.dp,
                    ),
            ) {
                FileManagerCategoryScopeTabs(category, view.folders, label = label) { folders ->
                    updateView(view.copy(folders = folders)); leaveSelection()
                }
                val content = projection
                val countLabel = when {
                    content == null -> "统计中"
                    view.folders && content.folders.isNotEmpty() -> "${content.folders.size} 个文件夹 · ${content.files.size} 项"
                    else -> "${content.files.size} 项"
                }
                // 选择跨目录保留：路径跳转与进入文件夹都不清除已选，退出选择态才归零。
                val base = catalog.baseDirectory
                val relativeDirectory = directory.orEmpty().removePrefix(base).trimStart('/')
                FileManagerCategoryPathBar(relativeDirectory, countLabel, rootLabel = shortcut?.title ?: "内部存储") {
                    catalog.directory = listOf(base, it).filter(String::isNotEmpty).joinToString("/")
                }
                if (catalog.query.isNotEmpty() || catalog.hasFilter) Row(Modifier.fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (catalog.query.isNotEmpty()) FileManagerCategoryScopeChip("搜索：${catalog.query}") { catalog.query = ""; leaveSelection() }
                    if (catalog.hasFilter) FileManagerCategoryScopeChip("已筛选") { catalog.applyFilter(FileManagerFilterDraft()) }
                }
                val isEmptyContent = content?.files.isNullOrEmpty() && content?.folders.isNullOrEmpty()
                if (catalog.error != null && !isEmptyContent) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(catalog.error.orEmpty(), style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = catalog::refresh, shape = KiyoriUiShapes.control,
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text("重试") }
                                TextButton(onClick = onSettings, shape = KiyoriUiShapes.control,
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text("设置与权限") }
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val scrollKey = "$viewKey|${view.folders}|$directory|${view.grid}|${catalog.query}|${view.sort}|${view.descending}"
                    key(scrollKey, catalog.filter) {
                        val position = remember(scrollKey) { catalog.scrollPosition(scrollKey) }
                        val gridState = rememberLazyGridState(position.index, position.offset)
                        LaunchedEffect(gridState, scrollKey) {
                            snapshotFlow { FileManagerScrollPosition(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) }
                                .collect { catalog.saveScroll(scrollKey, it) }
                        }
                        FileManagerPullRefresh(gridState, catalog.loading, true, catalog::refresh) {
                            LazyVerticalGrid(columns = GridCells.Fixed(if (view.grid) 4 else 1), state = gridState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 3.dp,
                                    top = 3.dp,
                                    end = 3.dp,
                                    bottom = if (selectionMode) selectionFloatingClearance + 8.dp else bottomInsetPadding + 8.dp,
                                ),
                                horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                items(
                                    items = content?.folders.orEmpty(),
                                    key = { "folder:${it.path}" },
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = { "category_folder" },
                                ) { folder ->
                                    Row(Modifier.fillMaxWidth().combinedClickable(enabled = canBrowse, onClick = { catalog.directory = folder.path },
                                        onLongClick = { folderMenu = folder }).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        FileManagerIconBadge(Icons.Rounded.Folder, com.kiyori.design.theme.KiyoriSemanticTone.ORANGE)
                                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                            Text(folder.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${folder.count} 项${label}（含子文件夹）", style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(Icons.Rounded.ChevronRight, "进入文件夹", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                items(
                                    items = content?.files.orEmpty(),
                                    key = { "file:${it.name}" },
                                    contentType = { if (view.grid) "category_file_grid" else "category_file_row" },
                                ) { file ->
                                    CategoryCatalogItem(file, view.grid, selectionMode, file.name in catalog.selected,
                                        onClick = { if (selectionMode) catalog.toggle(file.name) else manager.openIndexedFile(file) },
                                        onLongClick = { catalog.toggle(file.name) },
                                        enabled = !manager.isWriting && !catalog.loading && catalog.error == null && content != null,
                                        query = catalog.query,
                                        onLocation = { manager.locateIndexedFile(file.name) })
                                }
                                if (isEmptyContent) item(key = "category_empty", span = { GridItemSpan(maxLineSpan) }, contentType = "category_empty") {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                                        when {
                                            catalog.error != null -> KiyoriStateMessage(
                                                title = "未取得可用${label}索引",
                                                description = catalog.error.orEmpty(),
                                                icon = Icons.Rounded.ErrorOutline,
                                                iconTint = MaterialTheme.colorScheme.error,
                                                iconContainerColor = MaterialTheme.colorScheme.errorContainer,
                                                action = {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        OutlinedButton(onClick = onSettings, shape = KiyoriUiShapes.control) { Text("设置与权限") }
                                                        Button(onClick = catalog::refresh, shape = KiyoriUiShapes.control) { Text("重试") }
                                                    }
                                                },
                                            )
                                            content == null || catalog.loading && !catalog.loaded -> KiyoriStateMessage(
                                                title = "正在整理内部存储的${label}…",
                                                badge = { CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp) },
                                            )
                                            catalog.query.isNotBlank() || catalog.hasFilter -> KiyoriStateMessage(
                                                title = "没有符合当前条件的${label}",
                                                description = "没有符合当前搜索或筛选条件的${label}",
                                                icon = Icons.Rounded.SearchOff,
                                            )
                                            else -> KiyoriStateMessage(
                                                title = "此范围暂无${label}",
                                                description = "此范围没有可访问的${label}，下拉可重新扫描",
                                                icon = Icons.Rounded.FolderOpen,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        FileManagerScrollIndicator(gridState, Modifier.fillMaxSize())
                    }
                }
                if (manager.transferState.running || manager.actionState?.running == true)
                    Text(
                        "文件操作进行中，请等待结果",
                        Modifier
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .padding(bottom = if (selectionMode) 0.dp else bottomInsetPadding),
                        style = MaterialTheme.typography.bodySmall,
                    )
                else if (manager.transferState.results.isNotEmpty()) TextButton(onClick = { manager.showTransferDetails = true },
                    shape = KiyoriUiShapes.control, modifier = Modifier.padding(start = 4.dp, bottom = if (selectionMode) selectionFloatingClearance else bottomInsetPadding)) { Text("查看最近复制 / 移动结果") }
            }
        }
        if (selectionMode) {
            CompositionLocalProvider(com.kiyori.design.theme.LocalLiquidGlassBackdrop provides catCombinedBackdrop) {
                Box(Modifier.align(Alignment.BottomCenter)) {
                    FileManagerCategorySelectionBar(listOf(
                        FileManagerCategoryBarAction("分享", Icons.Outlined.Share, WebSessionBrowserMenuTone.NETWORK_LOG, canAct) { manager.shareIndexedFiles(selection) },
                        FileManagerCategoryBarAction("复制", Icons.Outlined.ContentCopy, WebSessionBrowserMenuTone.ADD_BOOKMARK, canAct) { transfer = selection to false },
                        FileManagerCategoryBarAction("移动", Icons.AutoMirrored.Outlined.DriveFileMove, WebSessionBrowserMenuTone.BOOKMARKS, canAct) { transfer = selection to true },
                        FileManagerCategoryBarAction("删除", Icons.Outlined.DeleteOutline, WebSessionBrowserMenuTone.AD_MARKING, canAct) { manager.beginCategoryAction(selection, FileManagerActionKind.DELETE) },
                        FileManagerCategoryBarAction("更多", Icons.Outlined.MoreHoriz, WebSessionBrowserMenuTone.TOOLBOX, true) { moreMenu = true },
                    ))
                }
            }
        }
        }
        folderMenu?.let { folder ->
            KiyoriAlertDialog(onDismissRequest = { folderMenu = null }, title = { Text(folder.name) },
                text = { Text("选择其中${label}会加入当前范围内该文件夹及子文件夹的匹配文件，并遵循当前搜索与筛选条件；文件夹本身不会被移动或删除。") },
                confirmButton = { TextButton(enabled = canBrowse, onClick = {
                    catalog.addAll(catalog.matchingFiles(folder.path)); folderMenu = null
                }) { Text("选择其中${label}") } }, dismissButton = { TextButton(enabled = !manager.isWriting, onClick = {
                    manager.locateIndexedFile(folder.path, directory = true); folderMenu = null
                }) { Text("打开实际目录") } })
        }
        if (!com.kiyori.feature.documents.DocumentWorkspace.getInstance(context).visible) {
        transfer?.let { (files, move) ->
            CategoryDestinationPicker(manager.initialPath, move, onDismiss = { transfer = null }, onChoose = {
                manager.prepareCategoryTransfer(files, it, move); transfer = null
            })
        }
        if (busyExit) KiyoriAlertDialog(onDismissRequest = { busyExit = false }, title = { Text("文件操作仍在进行") },
            text = { Text("请等待本次操作完成；复制或移动可在进度窗口选择完成当前项后停止。") },
            confirmButton = { TextButton(onClick = { busyExit = false; manager.showTransferDetails = true }) { Text("查看进度") } })
        if (!manager.imageViewerActive) FileManagerActionDialog(manager.actionState, !manager.isWriting, manager::dismissAction, manager::updateActionName,
            manager::confirmContextAction, manager::readActionInspection, manager::stopActionAfterCurrent,
            onOpenRecycleBin = { manager.openActionRecycleBin(); manager.showCategoryLocation() },
            onPermanentDeleteChange = manager::updateActionPermanentDelete,
            archiveOptions = { com.kiyori.feature.files.components.FileManagerArchiveActionOptions(manager, it) },
            onCopyText = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("${label}信息", it)) })
        if (searchDrawer) FileManagerCategorySearchDrawer(category, catalog.query, scopeLabel, { searchDrawer = false }, label = label) {
            catalog.query = it; catalog.exitSelection()
        }
        if (filterDrawer) FileManagerCategoryFilterDrawer(category, catalog.filterDraft, scopeLabel, { filterDrawer = false }, mixed = shortcut != null) { draft ->
            catalog.applyFilter(draft)
        }
        if (sortDrawer) FileManagerCategorySortDrawer(category, view.sort, view.descending, { sortDrawer = false }, label = label) { mode, descending ->
            updateView(view.copy(sort = mode, descending = descending))
        }
        // 完整菜单的范围统计只在展开时计算，避免浏览和选择每次重组都遍历整份索引。
        if (moreMenu) FileContextMenu(
            showMenu = moreMenu, onDismissRequest = { moreMenu = false },
            contextMenuFile = selection.firstOrNull(), fullPath = selection.singleOrNull()?.fullPath
                ?: "内部存储${directory?.takeIf { it.isNotEmpty() }?.let { " / $it" }.orEmpty()}",
            environmentLabel = "内部存储", indexedFiles = true, indexedLabel = label,
            allArchives = selection.isNotEmpty() && selection.all(::fileManagerCategoryCanExtract), selectionCount = selection.size, zipEnabled = true,
            writing = !canBrowse, localActions = true,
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
            onPaste = {}, canPaste = false, onRename = { manager.beginRenameIndexedFiles(selection) }, onTools = { showToolbox = true },
            onZip = { manager.beginCategoryAction(selection, FileManagerActionKind.ZIP) },
            onBookmark = {}, onExtract = { manager.beginCategoryAction(selection, FileManagerActionKind.EXTRACT) }, onWorkspace = {},
        )
        openWith?.let { file ->
            FileOpenWithDialog(file.displayName, onDismiss = { openWith = null },
                onOpen = { manager.openIndexedFile(file, preferredKind = it) },
                onLocate = { manager.locateIndexedFile(file.name) })
        }
        if (!manager.imageViewerActive) FileManagerCopyConfirmation(manager.pendingCopy, manager::confirmPaste, manager::dismissPaste)
        if (!manager.imageViewerActive) FileManagerTransferDetails(manager.showTransferDetails && manager.copyConflict == null, manager.transferState,
            onDismiss = { manager.showTransferDetails = false }, onStop = manager::stopTransferAfterCurrent,
            onOpenDestination = { manager.openTransferDestination(); manager.showCategoryLocation() })
        if (!manager.imageViewerActive) FileManagerCopyConflictDialog(manager.copyConflict, manager.transferState.destination, manager::resolveTransferConflict,
            manager::stopTransferAfterCurrent, manager.transferState.move)
        if (showToolbox) FileManagerToolboxDrawer(manager, { showToolbox = false }, onOpenAiDialogue, onOpenBrowser,
            onHiddenFiles = { showHiddenDrawer = true }, onTasks = { taskPage = it })
        if (showHiddenDrawer) FileManagerHiddenDrawer(manager) { showHiddenDrawer = false }
        taskPage?.let { recent -> FileManagerTaskDrawer(recent, manager.history.tasks, manager.transferState,
            manager.actionState, manager.isWriting, manager.copyConflict != null, manager.historyError, { taskPage = null },
            { manager.showTransferDetails = true }, manager::removeTaskRecord,
            { location -> manager.navigateToPath(location.path, location.environment); manager.showCategoryLocation() },
            onResetCorruptHistory = manager::archiveAndResetCorruptHistory) }
        if (!manager.imageViewerActive) FileManagerRenameDialog(manager.renameState, manager::updateRenameName, manager::confirmRename, manager::dismissRename)
        FileManagerContentHost(manager, imageFiles = projection?.files.orEmpty(), imageActions = GallerySourceActions(
            settings = onSettings, tools = { showToolbox = true },
            selectAll = { catalog.select(catalog.matchingFiles(directory)) },
            invertSelection = { catalog.invert(catalog.matchingFiles(directory)) },
        ))
        }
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
    val thumbnailPixels = with(androidx.compose.ui.platform.LocalDensity.current) { if (grid) 320 else 56.dp.roundToPx() }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val mist = kiyoriMistBackdropColors()
    val visualState = resolveFileItemVisualState(
        enabled = enabled,
        isSelected = selected,
        isPressed = pressed && enabled,
        isFocused = focused,
    )
    val tokens = resolveFileItemVisualTokens(
        state = visualState,
        scheme = MaterialTheme.colorScheme,
        mist = mist,
        isFocused = focused,
    )
    val itemShape = remember { RoundedCornerShape(12.dp) }
    val outerModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .semantics {
            this.selected = selected
            if (!enabled) stateDescription = "不可用"
        }
        .combinedClickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick,
            onLongClickLabel = "选择文件",
        )
    val innerVisualModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = if (grid) 2.dp else 6.dp, vertical = 2.dp)
        .clip(itemShape)
        .background(tokens.containerColor)
        .indication(
            interactionSource = interactionSource,
            indication = ripple(bounded = true, color = tokens.indicatorColor),
        )
        .drawWithContent {
            drawContent()
            if (tokens.borderWidth > 0.dp && tokens.borderColor.alpha > 0f) {
                val strokePx = tokens.borderWidth.toPx()
                val half = strokePx / 2f
                val radiusPx = (tokens.cornerRadius.toPx() - half).coerceAtLeast(0f)
                val pathEffect = if (tokens.borderDashed) {
                    PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                } else {
                    null
                }
                drawRoundRect(
                    color = tokens.borderColor,
                    topLeft = Offset(half, half),
                    size = Size(
                        (size.width - strokePx).coerceAtLeast(0f),
                        (size.height - strokePx).coerceAtLeast(0f),
                    ),
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    style = Stroke(width = strokePx, pathEffect = pathEffect),
                )
            }
        }
        .alpha(tokens.contentAlpha)
    val highlight = tokens.indicatorColor
    val name = remember(file.displayName, query, highlight) { buildAnnotatedString {
        append(file.displayName)
        val term = query.trim()
        if (term.isNotEmpty()) {
            var start = file.displayName.indexOf(term, ignoreCase = true)
            while (start >= 0) {
                addStyle(SpanStyle(color = highlight, fontWeight = FontWeight.SemiBold), start, start + term.length)
                start = file.displayName.indexOf(term, start + term.length, ignoreCase = true)
            }
        }
    } }
    @Composable fun thumbnail(modifier: Modifier) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            FileManagerThumbnail(file, Modifier.fillMaxSize(), thumbnailPixels)
            // 选择态必须给未选中的项也留出可见的勾选框，否则无法判断哪些项目参与批量操作；角标叠放不移动文件名。
            if (selectionMode || selected) {
                CategorySelectionMark(
                    selected = selected,
                    tokens = tokens,
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                )
            }
        }
    }
    @Composable fun locationButton(modifier: Modifier = Modifier, corner: Boolean = false) {
        if (!selectionMode && onLocation != null) IconButton(onClick = onLocation, enabled = enabled,
            modifier = modifier.size(48.dp)) {
            Icon(Icons.Rounded.FolderOpen, "打开${file.displayName}所在目录",
                Modifier.then(if (corner) Modifier.background(mist.chromeFallbackFill, KiyoriUiShapes.small) else Modifier)
                    .size(24.dp).padding(2.dp), tint = tokens.metaColor)
        }
    }
    Box(outerModifier) {
        if (grid) Column(innerVisualModifier.padding(3.dp)) {
            Box {
                thumbnail(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.small))
                // 入口只覆盖缩略图内部，不占用下方文件名的布局或点击区域。
                locationButton(Modifier.align(Alignment.BottomEnd), corner = true)
            }
            Text(
                name,
                Modifier.padding(top = 3.dp, bottom = 2.dp, start = 2.dp, end = 2.dp),
                color = tokens.titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
            )
        } else Row(innerVisualModifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            thumbnail(Modifier.size(56.dp).clip(MaterialTheme.shapes.small))
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                CatalogFileName(name, query, tokens.titleColor)
                val date = remember(file.lastModified) { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(file.lastModified)) }
                Text("$date · ${formatFileSize(file.size)}", style = MaterialTheme.typography.bodySmall, color = tokens.metaColor)
                Text(file.name.substringBeforeLast('/', "内部存储"), maxLines = 1, overflow = TextOverflow.StartEllipsis,
                    style = MaterialTheme.typography.labelSmall, color = tokens.metaColor)
            }
            locationButton()
        }
    }
}

/** 首行保留时间戳等前缀，次行保留扩展名。命中较远处时从匹配词开始第二行。 */
@Composable
private fun CatalogFileName(
    name: androidx.compose.ui.text.AnnotatedString,
    query: String,
    color: androidx.compose.ui.graphics.Color,
) {
    val style = MaterialTheme.typography.bodyMedium
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = name.text }) {
        val layout = measurer.measure(name, style, maxLines = 3,
            constraints = androidx.compose.ui.unit.Constraints(maxWidth = constraints.maxWidth))
        if (layout.lineCount <= 2) {
            Text(name, color = color, style = style)
        } else {
            val end = layout.getLineEnd(0)
            val match = name.text.indexOf(query.trim(), ignoreCase = true)
            val split = if (match in 1 until end && match + query.trim().length > end) match else end
            Column {
                Text(name.subSequence(0, split), color = color, style = style, maxLines = 1)
                val tail = if (match > split) androidx.compose.ui.text.AnnotatedString("…") +
                    name.subSequence(match, name.length) else name.subSequence(split, name.length)
                Text(tail, color = color, style = style, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
        }
    }
}

@Composable
private fun CategorySelectionMark(selected: Boolean, tokens: FileItemVisualTokens, modifier: Modifier = Modifier) {
    val shape = KiyoriUiShapes.extraSmall
    Box(
        modifier
            .size(18.dp)
            .clip(shape)
            .background(if (selected) tokens.indicatorColor else tokens.indicatorRingColor.copy(alpha = 0.85f))
            .border(1.5.dp, if (selected) tokens.indicatorRingColor else tokens.indicatorColor, shape)
            .clearAndSetSemantics { stateDescription = if (selected) "已选择" else "未选择" },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(13.dp), tint = tokens.onIndicatorColor)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoryDestinationPicker(root: String, move: Boolean, onDismiss: () -> Unit,
    title: String = if (move) "选择移动目标" else "选择复制目标", confirmLabel: String = "选择此文件夹",
    initialPath: String = root, onChoose: (String) -> Unit) {
    var path by rememberSaveable { mutableStateOf(initialPath) }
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
        KiyoriDialogOwnsScrim()
        BackHandler(onBack = ::up)
        val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
        val shouldCapturePickerGlass = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
        val pickerBgBackdrop = if (shouldCapturePickerGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
        val pickerListBackdrop = if (shouldCapturePickerGlass) rememberLayerBackdrop() else null
        val pickerCombinedBackdrop = if (pickerBgBackdrop != null && pickerListBackdrop != null) {
            rememberCombinedBackdrop(pickerBgBackdrop, pickerListBackdrop)
        } else {
            pickerBgBackdrop ?: pickerListBackdrop
        }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (pickerBgBackdrop != null) Modifier.layerBackdrop(pickerBgBackdrop) else Modifier)
                    .background(MaterialTheme.colorScheme.background)
                    .kiyoriMistBackdrop(mist),
            )
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                topBar = {
                    CompositionLocalProvider(com.kiyori.design.theme.LocalLiquidGlassBackdrop provides pickerBgBackdrop) {
                        com.kiyori.ui.components.KiyoriCompactTopBar(
                            title = title,
                            onBack = ::up,
                            backContentDescription = if (path == root) "取消选择目标" else "返回上一级",
                        )
                    }
                }) { padding ->
                val pickerBottomClearance = rememberKiyoriFloatingBottomBarClearance()
                Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .then(if (pickerListBackdrop != null) Modifier.layerBackdrop(pickerListBackdrop) else Modifier),
                    ) {
                        FileManagerCategoryPathBar(path.removePrefix(root).trim('/'),
                            if (loading) "读取中" else "${directories.size} 个文件夹", rootLabel = if (root == "/") "设备目录" else "内部存储") { target ->
                            path = if (target.isEmpty()) root else File(root, target).path
                        }
                        error?.let {
                            KiyoriStateMessage(
                                title = "无法读取目录",
                                description = it,
                                icon = Icons.Rounded.ErrorOutline,
                                iconTint = MaterialTheme.colorScheme.error,
                                iconContainerColor = MaterialTheme.colorScheme.errorContainer,
                            )
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = pickerBottomClearance),
                        ) { items(if (loading) emptyList() else directories, key = { it.path }) { directory ->
                            ListItem(headlineContent = { Text(directory.name) }, leadingContent = { FileManagerIconBadge(Icons.Rounded.Folder, com.kiyori.design.theme.KiyoriSemanticTone.ORANGE) },
                                modifier = Modifier.clip(KiyoriUiShapes.control).combinedClickable(onClick = { path = directory.path }))
                        } }
                    }
                    CompositionLocalProvider(com.kiyori.design.theme.LocalLiquidGlassBackdrop provides pickerCombinedBackdrop) {
                        KiyoriFloatingCapsuleBottomBar(
                            modifier = Modifier.align(Alignment.BottomCenter),
                            capsuleHeight = 56.dp,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(onClick = onDismiss, shape = KiyoriUiShapes.pill) { Text("取消") }
                                Button(enabled = !loading && error == null, onClick = { onChoose(path) }, shape = KiyoriUiShapes.pill) { Text(confirmLabel) }
                            }
                        }
                    }
                }
            }
        }
    }
}
