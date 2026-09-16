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
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.utils.formatFileSize
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import com.ai.assistance.operit.ui.features.websession.browser.WebSessionBrowserMenuTone
import com.kiyori.design.theme.KiyoriBrowserTheme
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
internal fun FileManagerImagesScreen(manager: FileManagerViewModel, onBack: () -> Unit,
    onSettings: () -> Unit, modifier: Modifier = Modifier) {
    val catalog = manager.imageCatalog
    val context = LocalContext.current
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val settings by preferences.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var selecting by rememberSaveable { mutableStateOf(false) }
    var searchDrawer by remember { mutableStateOf(false) }
    var filterDrawer by remember { mutableStateOf(false) }
    var sortDrawer by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf<FileManagerImageFolder?>(null) }
    var transfer by remember { mutableStateOf<Pair<List<FileItem>, Boolean>?>(null) }
    var busyExit by remember { mutableStateOf(false) }
    var observedTransfer by remember { mutableStateOf<Any?>(null) }
    var observedAction by remember { mutableStateOf<Any?>(null) }
    val selection = catalog.selectedFiles()
    val selectionMode = selecting || selection.isNotEmpty()
    val canAct = selection.isNotEmpty() && !manager.isWriting

    // 快照归 ViewModel：分类页只声明可见，离开不再取消扫描，返回也不重新索引。
    LaunchedEffect(catalog, lifecycle, settings.showHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            catalog.attach()
            try { awaitCancellation() } finally { catalog.detach() }
        }
    }
    // 写操作持有原会话锁；终态出现后由 ViewModel 重新扫描，界面只负责放弃已经失效的选择。
    LaunchedEffect(manager.transferState, manager.actionState) {
        val transferResult = manager.transferState.results
        val actionResult = manager.actionState?.results
        val changed = transferResult.isNotEmpty() && transferResult !== observedTransfer ||
            !actionResult.isNullOrEmpty() && actionResult !== observedAction
        if (!manager.isWriting && changed) {
            observedTransfer = transferResult; observedAction = actionResult
            catalog.clearSelection(); selecting = false
        }
    }
    val directory = if (settings.imageFolders) catalog.directory else null
    val snapshot = catalog.index
    val query = catalog.query
    val projection by produceState<FileManagerImageProjection?>(null, snapshot, directory, query,
        settings.imageSort, settings.imageDescending, catalog.filter) {
        // 保留上一份投影直到新投影算完：清空会让每次排序或进入文件夹都闪一次空列表。
        value = withContext(Dispatchers.Default) { fileManagerImageProjection(snapshot, directory, query,
            settings.imageSort, settings.imageDescending, catalog.filter) }
    }
    fun leaveSelection() { catalog.clearSelection(); selecting = false }
    fun back() {
        when {
            selectionMode -> leaveSelection()
            catalog.query.isNotEmpty() -> catalog.query = ""
            settings.imageFolders && catalog.directory.isNotEmpty() -> catalog.directory = catalog.directory.substringBeforeLast('/', "")
            manager.isWriting -> busyExit = true
            else -> onBack()
        }
    }
    BackHandler(onBack = ::back)
    KiyoriBrowserTheme {
        KiyoriStatusBarAppearanceOverride(darkIcons = MaterialTheme.colorScheme.background.luminance() > 0.5f)
        Scaffold(modifier.fillMaxSize(), containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                if (selectionMode) FileManagerImageSelectionTopBar(selection.size,
                    onSelectAll = { catalog.select(catalog.matchingFiles(directory)) }, onCancel = ::leaveSelection)
                else FileManagerImageBrowseTopBar(settings.imageGrid, catalog.query.isNotEmpty(), catalog.hasFilter,
                    onBack = ::back, onSearch = { searchDrawer = true }, onFilter = { filterDrawer = true },
                    onSort = { sortDrawer = true }, onToggleView = { preferences.update { it.copy(imageGrid = !it.imageGrid) } })
            },
            bottomBar = {
                if (selectionMode) FileManagerImageSelectionBar(listOf(
                    FileManagerImageBarAction("分享", Icons.Outlined.Share, canAct) { manager.shareIndexedImages(selection) },
                    FileManagerImageBarAction("复制", Icons.Outlined.ContentCopy, canAct) { transfer = selection to false },
                    FileManagerImageBarAction("移动", Icons.AutoMirrored.Rounded.DriveFileMove, canAct) { transfer = selection to true },
                    FileManagerImageBarAction("删除", Icons.Rounded.DeleteOutline, canAct) { manager.beginImageAction(selection, FileManagerActionKind.DELETE) },
                    FileManagerImageBarAction("更多", Icons.Rounded.MoreHoriz, true) { moreMenu = true },
                ))
            }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.background)) {
                FileManagerImageScopeTabs(settings.imageFolders) { folders ->
                    preferences.update { it.copy(imageFolders = folders) }; leaveSelection()
                }
                val content = projection
                val countLabel = when {
                    content == null -> "统计中"
                    settings.imageFolders && content.folders.isNotEmpty() -> "${content.folders.size} 个文件夹 · ${content.files.size} 项"
                    else -> "${content.files.size} 项"
                }
                // 选择跨目录保留：路径跳转与进入文件夹都不清除已选，退出选择态才归零。
                FileManagerImagePathBar(directory.orEmpty(), countLabel) { catalog.directory = it }
                if (catalog.query.isNotEmpty() || catalog.hasFilter) Row(Modifier.fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (catalog.query.isNotEmpty()) FileManagerImageScopeChip("搜索：${catalog.query}") { catalog.query = ""; leaveSelection() }
                    if (catalog.hasFilter) FileManagerImageScopeChip("已过滤") { catalog.applyFilter(FileManagerFilterDraft()) }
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
                    val scrollKey = "${settings.imageFolders}|$directory|${settings.imageGrid}|${catalog.query}|${settings.imageSort}|${settings.imageDescending}"
                    key(scrollKey, catalog.filter) {
                        val position = remember(scrollKey) { catalog.scrollPosition(scrollKey) }
                        val gridState = rememberLazyGridState(position.index, position.offset)
                        LaunchedEffect(gridState, scrollKey) {
                            snapshotFlow { FileManagerScrollPosition(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) }
                                .collect { catalog.saveScroll(scrollKey, it) }
                        }
                        FileManagerPullRefresh(gridState, catalog.loading, true, catalog::refresh) {
                            LazyVerticalGrid(columns = GridCells.Fixed(if (settings.imageGrid) 4 else 1), state = gridState,
                                modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                items(content?.folders.orEmpty(), key = { "folder:${it.path}" }, span = { GridItemSpan(maxLineSpan) }) { folder ->
                                    Row(Modifier.fillMaxWidth().combinedClickable(onClick = { catalog.directory = folder.path },
                                        onLongClick = { folderMenu = folder }).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                            Text(folder.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${folder.count} 张图片（含子文件夹）", style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(Icons.Rounded.ChevronRight, "进入文件夹", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                items(content?.files.orEmpty(), key = { "image:${it.name}" }) { file ->
                                    ImageCatalogItem(file, settings.imageGrid, selectionMode, file.name in catalog.selected,
                                        onClick = { if (selectionMode) catalog.toggle(file.name) else manager.openIndexedImage(file) },
                                        onLongClick = { selecting = true; catalog.toggle(file.name) })
                                }
                                if (content?.files.isNullOrEmpty() && content?.folders.isNullOrEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 96.dp), contentAlignment = Alignment.Center) {
                                        Text(when {
                                            catalog.error != null -> "未取得可用图片索引"
                                            catalog.loading && !catalog.loaded -> "正在整理内部存储的图片…"
                                            catalog.query.isNotBlank() || catalog.hasFilter -> "没有符合当前搜索或过滤条件的图片"
                                            else -> "此范围没有可访问的图片，下拉可重新扫描"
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
                text = { Text("此视图只展示图片。选择其中图片会加入当前索引中该文件夹及其子文件夹的图片，并遵循当前搜索与过滤范围；其他类型文件保持原样。") },
                confirmButton = { TextButton(onClick = {
                    catalog.addAll(catalog.matchingFiles(folder.path)); selecting = true; folderMenu = null
                }) { Text("选择其中图片") } }, dismissButton = { TextButton(enabled = !manager.isWriting, onClick = {
                    manager.locateIndexedImage(folder.path, directory = true); folderMenu = null
                }) { Text("打开实际目录") } })
        }
        transfer?.let { (files, move) ->
            ImageDestinationPicker(manager.initialPath, move, onDismiss = { transfer = null }, onChoose = {
                manager.prepareImageTransfer(files, it, move); transfer = null
            })
        }
        if (busyExit) AlertDialog(onDismissRequest = { busyExit = false }, title = { Text("文件操作仍在进行") },
            text = { Text("请等待本次操作完成；复制或移动可在进度窗口选择完成当前项后停止。") },
            confirmButton = { TextButton(onClick = { busyExit = false; manager.showTransferDetails = true }) { Text("查看进度") } })
        FileManagerActionDialog(manager.actionState, !manager.isWriting, manager::dismissAction, manager::updateActionName,
            manager::confirmContextAction, manager::readActionInspection, manager::stopActionAfterCurrent,
            onOpenRecycleBin = { manager.openActionRecycleBin(); catalog.showingLocation = true },
            onCopyText = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("图片信息", it)) })
        if (searchDrawer) FileManagerImageSearchDrawer(catalog.query, { searchDrawer = false }) {
            catalog.query = it; catalog.clearSelection(); selecting = false
        }
        if (filterDrawer) FileManagerImageFilterDrawer(catalog.filterDraft, { filterDrawer = false }) { draft ->
            // 编译失败只可能来自抽屉未拦住的输入；保留原过滤比静默清空更接近用户预期。
            runCatching { catalog.applyFilter(draft) }
            selecting = false
        }
        if (sortDrawer) FileManagerImageSortDrawer(settings.imageSort, settings.imageDescending, { sortDrawer = false }) { mode, descending ->
            preferences.update { it.copy(imageSort = mode, imageDescending = descending) }
        }
        if (moreMenu) FileManagerImageActionMenu("已选择 ${selection.size} 项", "内部存储${directory?.takeIf { it.isNotEmpty() }?.let { " / $it" }.orEmpty()}",
            listOf(
                FileManagerImageMenuAction("所在目录", Icons.Rounded.FolderOpen, WebSessionBrowserMenuTone.HISTORY,
                    selection.size == 1 && !manager.isWriting) { manager.locateIndexedImage(selection.single().name) },
                FileManagerImageMenuAction("属性", Icons.Rounded.Info, WebSessionBrowserMenuTone.DIAGNOSTICS, canAct) {
                    manager.beginImageAction(selection, FileManagerActionKind.PROPERTIES)
                },
                FileManagerImageMenuAction("打开", Icons.AutoMirrored.Outlined.OpenInNew, WebSessionBrowserMenuTone.PAGE_SOURCE,
                    selection.size == 1 && !manager.isWriting) { manager.openIndexedImage(selection.single()) },
                FileManagerImageMenuAction("反选", Icons.Rounded.FlipToBack, WebSessionBrowserMenuTone.READER_MODE, true) {
                    catalog.invert(catalog.matchingFiles(directory)); selecting = true
                },
                FileManagerImageMenuAction("全不选", Icons.Rounded.SelectAll, WebSessionBrowserMenuTone.INCOGNITO, selection.isNotEmpty()) {
                    catalog.clearSelection()
                },
            ), onDismissRequest = { moreMenu = false }, onSettings = onSettings)
        FileManagerCopyConfirmation(manager.pendingCopy, manager::confirmPaste, manager::dismissPaste)
        FileManagerTransferDetails(manager.showTransferDetails && manager.copyConflict == null, manager.transferState,
            onDismiss = { manager.showTransferDetails = false }, onStop = manager::stopTransferAfterCurrent,
            onOpenDestination = { manager.openTransferDestination(); catalog.showingLocation = true })
        FileManagerCopyConflictDialog(manager.copyConflict, manager.transferState.destination, manager::resolveTransferConflict,
            manager::stopTransferAfterCurrent, manager.transferState.move)
        FileManagerContentHost(manager)
    }
}

@Composable
private fun FileManagerImageScopeChip(label: String, onClear: () -> Unit) {
    AssistChip(onClick = onClear, label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Rounded.Close, "清除$label", Modifier.size(16.dp)) })
}

@Composable
private fun ImageCatalogItem(file: FileItem, grid: Boolean, selectionMode: Boolean, selected: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit) {
    val context = LocalContext.current
    val color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background
    val modifier = Modifier.fillMaxWidth().background(color).semantics { this.selected = selected }
        .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "选择图片")
    @Composable fun thumbnail(modifier: Modifier) {
        var failed by remember(file.fullPath, file.lastModified, file.size) { mutableStateOf(false) }
        Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            AsyncImage(model = ImageRequest.Builder(context).data(File(requireNotNull(file.fullPath)))
                .memoryCacheKey("${file.fullPath}:${file.lastModified}:${file.size}").size(320).build(),
                onError = { failed = true }, onSuccess = { failed = false },
                contentDescription = file.displayName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (failed) Text("无法预览", style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomCenter).background(MaterialTheme.colorScheme.surface))
            // 选择态必须给未选中的项也留出可见的勾选框，否则无法判断哪些项目参与批量操作。
            if (selectionMode) ImageSelectionMark(selected, Modifier.align(Alignment.TopEnd).padding(5.dp))
        }
    }
    if (grid) Column(modifier.padding(2.dp)) {
        thumbnail(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.small))
        Text(file.displayName, Modifier.padding(vertical = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
    } else Row(modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        thumbnail(Modifier.size(56.dp).clip(MaterialTheme.shapes.small))
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(file.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            val date = remember(file.lastModified) { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(file.lastModified)) }
            Text("$date · ${formatFileSize(file.size)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(file.name.substringBeforeLast('/', "内部存储"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ImageSelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(modifier.size(22.dp).clip(shape)
        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
        .border(1.5.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, shape)
        .clearAndSetSemantics { stateDescription = if (selected) "已选择" else "未选择" }, contentAlignment = Alignment.Center) {
        if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImageDestinationPicker(root: String, move: Boolean, onDismiss: () -> Unit, onChoose: (String) -> Unit) {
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
                    IconButton(onClick = ::up) { Icon(Icons.AutoMirrored.Filled.ArrowBack, if (path == root) "取消选择目标" else "返回上一级") }
                })
            }, bottomBar = { Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(enabled = !loading && error == null, onClick = { onChoose(path) }) { Text("选择此文件夹") }
            } }) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    FileManagerImagePathBar(path.removePrefix(root).trim('/'),
                        if (loading) "读取中" else "${directories.size} 个文件夹") { target ->
                        path = if (target.isEmpty()) root else "$root/$target"
                    }
                    error?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
                    LazyColumn { items(if (loading) emptyList() else directories, key = { it.path }) { directory ->
                        ListItem(headlineContent = { Text(directory.name) }, leadingContent = { Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier.clip(KiyoriUiShapes.control).combinedClickable(onClick = { path = directory.path }))
                    } }
                }
            }
        }
    }
}
