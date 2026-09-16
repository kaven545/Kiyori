package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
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
    var search by rememberSaveable { mutableStateOf(catalog.query.isNotEmpty()) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf<FileManagerImageFolder?>(null) }
    var transfer by remember { mutableStateOf<Pair<List<FileItem>, Boolean>?>(null) }
    var busyExit by remember { mutableStateOf(false) }
    var observedTransfer by remember { mutableStateOf<Any?>(null) }
    var observedAction by remember { mutableStateOf<Any?>(null) }
    val selection = catalog.selectedFiles()
    val selectionMode = selecting || selection.isNotEmpty()
    KiyoriStatusBarAppearanceOverride(darkIcons = MaterialTheme.colorScheme.background.luminance() > 0.5f)

    LaunchedEffect(catalog, lifecycle, settings.showHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            catalog.refresh()
            try { awaitCancellation() } finally { catalog.cancel() }
        }
    }
    // 写操作持有原会话锁；终态出现后重新扫描，不能凭乐观移除假定文件已删除。
    LaunchedEffect(manager.transferState, manager.actionState) {
        val transferResult = manager.transferState.results
        val actionResult = manager.actionState?.results
        val changed = transferResult.isNotEmpty() && transferResult !== observedTransfer ||
            !actionResult.isNullOrEmpty() && actionResult !== observedAction
        if (!manager.isWriting && changed) {
            observedTransfer = transferResult; observedAction = actionResult
            catalog.clearSelection(); selecting = false; catalog.refresh()
        }
    }
    val directory = if (settings.imageFolders) catalog.directory else null
    val snapshot = catalog.index
    val query = catalog.query
    val projection by produceState<FileManagerImageProjection?>(null, snapshot, directory, query,
        settings.imageSort, settings.imageDescending) {
        value = null
        value = withContext(Dispatchers.Default) { fileManagerImageProjection(snapshot, directory, query,
            settings.imageSort, settings.imageDescending) }
    }
    fun back() {
        when {
            selectionMode -> { catalog.clearSelection(); selecting = false }
            search -> { search = false; catalog.query = "" }
            settings.imageFolders && catalog.directory.isNotEmpty() -> catalog.directory = catalog.directory.substringBeforeLast('/', "")
            manager.isWriting -> busyExit = true
            else -> onBack()
        }
    }
    BackHandler(onBack = ::back)
    Scaffold(modifier.fillMaxSize(), contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { TopAppBar(title = { Text(if (selectionMode) "已选 ${selection.size} 张" else "图片") },
            navigationIcon = { IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
            actions = {
                IconButton(onClick = { search = !search; if (!search) catalog.query = "" }) { Icon(Icons.Rounded.Search, "搜索图片") }
                IconButton(onClick = { selecting = !selectionMode; catalog.clearSelection() }) { Icon(Icons.Rounded.Checklist, "选择图片") }
                Box {
                    IconButton(onClick = { moreMenu = true }) { Icon(Icons.Rounded.MoreVert, "更多") }
                    DropdownMenu(moreMenu, { moreMenu = false }) {
                        DropdownMenuItem(text = { Text(if (catalog.loading) "停止扫描" else "刷新图片") }, onClick = {
                            moreMenu = false; if (catalog.loading) catalog.cancel() else catalog.refresh()
                        })
                        DropdownMenuItem(text = { Text("文件管理设置与权限") }, onClick = { moreMenu = false; onSettings() })
                    }
                }
            }) },
        bottomBar = {
            if (selectionMode) Surface(tonalElevation = 2.dp) {
                Row(Modifier.navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                    TextButton(onClick = { catalog.select(catalog.index.files.filter {
                        (directory == null || directory.isEmpty() || it.name.startsWith("$directory/")) &&
                            (catalog.query.isBlank() || it.name.contains(catalog.query.trim(), true))
                    }) }) { Text("全选") }
                    TextButton(onClick = { catalog.clearSelection(); selecting = false }) { Text("取消") }
                    TextButton(enabled = selection.isNotEmpty() && !manager.isWriting, onClick = { transfer = selection to false }) { Text("复制") }
                    TextButton(enabled = selection.isNotEmpty() && !manager.isWriting, onClick = { transfer = selection to true }) { Text("移动") }
                    TextButton(enabled = selection.isNotEmpty() && !manager.isWriting, onClick = { manager.beginImageAction(selection, FileManagerActionKind.DELETE) }) { Text("删除") }
                    if (selection.size == 1) {
                        TextButton(enabled = !manager.isWriting, onClick = { manager.locateIndexedImage(selection.single().name) }) { Text("所在目录") }
                        TextButton(enabled = !manager.isWriting, onClick = { manager.beginImageAction(selection, FileManagerActionKind.PROPERTIES) }) { Text("属性") }
                        TextButton(enabled = !manager.isWriting, onClick = { manager.shareIndexedImage(selection.single()) }) { Text("分享") }
                    }
                }
            }
        }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = if (settings.imageFolders) 1 else 0) {
                listOf("全部图片", "文件夹").forEachIndexed { index, title ->
                    Tab(selected = settings.imageFolders == (index == 1), text = { Text(title) }, onClick = {
                        preferences.update { it.copy(imageFolders = index == 1) }; catalog.clearSelection(); selecting = false
                    })
                }
            }
            if (search) OutlinedTextField(catalog.query, { catalog.query = it; catalog.clearSelection() },
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), singleLine = true,
                label = { Text("按图片名称或路径搜索") }, trailingIcon = {
                    IconButton(onClick = { search = false; catalog.query = "" }) { Icon(Icons.Rounded.Close, "关闭搜索") }
                })
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (directory == null) (if (catalog.loaded) "内部存储 · ${catalog.index.files.size} 张" else "内部存储 · 等待索引完成") else
                        "内部存储${directory.takeIf { it.isNotEmpty() }?.let { " / $it" }.orEmpty()}",
                        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    if (directory != null && directory.isNotEmpty()) TextButton(onClick = {
                        catalog.directory = catalog.directory.substringBeforeLast('/', ""); catalog.clearSelection()
                    }, contentPadding = PaddingValues(0.dp)) { Text("上一级") }
                }
                Box {
                    IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "排序") }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        listOf(FileManagerSortMode.MODIFIED to "修改时间", FileManagerSortMode.SIZE to "文件大小", FileManagerSortMode.NAME to "名称").forEach { (mode, title) ->
                            DropdownMenuItem(text = { Text((if (settings.imageSort == mode) "✓ " else "") + title) }, onClick = {
                                preferences.update { it.copy(imageSort = mode) }; sortMenu = false
                            })
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text(if (settings.imageDescending) "降序 ✓ · 点击改升序" else "升序 ✓ · 点击改降序") }, onClick = {
                            preferences.update { it.copy(imageDescending = !it.imageDescending) }; sortMenu = false
                        })
                    }
                }
                IconButton(onClick = { preferences.update { it.copy(imageGrid = !it.imageGrid) } }) {
                    Icon(if (settings.imageGrid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        if (settings.imageGrid) "切换详细列表" else "切换四列图标")
                }
            }
            if (catalog.loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("正在索引内部存储…", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelSmall) }
            catalog.error?.let { error ->
                Text(error, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error)
                Row { TextButton(onClick = catalog::refresh) { Text("重试") }; TextButton(onClick = onSettings) { Text("设置与权限") } }
            }
            if (catalog.index.unreadableCount > 0) Text("${catalog.index.unreadableCount} 个位置无法读取，当前为可访问范围的图片。可检查权限后刷新。",
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            val content = projection
            if (content != null && content.files.isEmpty() && content.folders.isEmpty() && !catalog.loading) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(if (catalog.error != null) "未取得可用图片索引" else if (catalog.query.isNotBlank()) "没有匹配的图片" else if (!catalog.loaded) "尚未完成扫描，请刷新" else "此范围没有可访问的图片")
                }
            } else if (content != null) {
                key(settings.imageFolders, directory, settings.imageGrid, catalog.query, settings.imageSort, settings.imageDescending) {
                    val scrollKey = "${settings.imageFolders}|$directory|${settings.imageGrid}|${catalog.query}|${settings.imageSort}|${settings.imageDescending}"
                    val position = remember(scrollKey) { catalog.scrollPosition(scrollKey) }
                    val gridState = rememberLazyGridState(position.index, position.offset)
                    LaunchedEffect(gridState, scrollKey) {
                        snapshotFlow { FileManagerScrollPosition(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) }
                            .collect { catalog.saveScroll(scrollKey, it) }
                    }
                    LazyVerticalGrid(columns = GridCells.Fixed(if (settings.imageGrid) 4 else 1), state = gridState,
                        modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(content.folders, key = { "folder:${it.path}" }, span = { GridItemSpan(maxLineSpan) }) { folder ->
                            Row(Modifier.fillMaxWidth().combinedClickable(onClick = {
                                catalog.directory = folder.path; catalog.clearSelection(); selecting = false
                            }, onLongClick = { folderMenu = folder }).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(folder.name, style = MaterialTheme.typography.bodyLarge)
                                    Text("${folder.count} 张图片（含子文件夹）", style = MaterialTheme.typography.bodySmall)
                                }
                                Icon(Icons.Rounded.ChevronRight, "进入文件夹")
                            }
                        }
                        items(content.files, key = { "image:${it.name}" }) { file ->
                            ImageCatalogItem(file, settings.imageGrid, file.name in catalog.selected,
                                onClick = { if (selectionMode) catalog.toggle(file.name) else manager.openIndexedImage(file) },
                                onLongClick = { selecting = true; catalog.toggle(file.name) })
                        }
                    }
                }
            }
            if (manager.transferState.running || manager.actionState?.running == true) Text("文件操作进行中，请等待结果", Modifier.padding(12.dp))
            if (manager.transferState.results.isNotEmpty()) TextButton(onClick = { manager.showTransferDetails = true }) { Text("查看最近复制 / 移动结果") }
        }
    }
    folderMenu?.let { folder ->
        AlertDialog(onDismissRequest = { folderMenu = null }, title = { Text(folder.name) },
            text = { Text("此视图只展示图片。选择其中图片会包含当前索引中的子文件夹图片；其他类型文件保持原样。") },
            confirmButton = { TextButton(onClick = {
                catalog.select(catalog.index.files.filter { it.name.startsWith("${folder.path}/") &&
                    (catalog.query.isBlank() || it.name.contains(catalog.query.trim(), true)) }); selecting = true; folderMenu = null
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
    FileManagerCopyConfirmation(manager.pendingCopy, manager::confirmPaste, manager::dismissPaste)
    FileManagerTransferDetails(manager.showTransferDetails && manager.copyConflict == null, manager.transferState,
        onDismiss = { manager.showTransferDetails = false }, onStop = manager::stopTransferAfterCurrent,
        onOpenDestination = { manager.openTransferDestination(); catalog.showingLocation = true })
    FileManagerCopyConflictDialog(manager.copyConflict, manager.transferState.destination, manager::resolveTransferConflict,
        manager::stopTransferAfterCurrent, manager.transferState.move)
    FileManagerContentHost(manager)
}

@Composable
private fun ImageCatalogItem(file: FileItem, grid: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val context = LocalContext.current
    val color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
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
            if (selected) Icon(Icons.Rounded.CheckCircle, "已选择", Modifier.align(Alignment.TopEnd).padding(4.dp), tint = MaterialTheme.colorScheme.primary)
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
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Scaffold(contentWindowInsets = WindowInsets.safeDrawing, topBar = {
                TopAppBar(title = { Text(if (move) "选择移动目标" else "选择复制目标") }, navigationIcon = {
                    IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "取消选择目标") }
                })
            }, bottomBar = { Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(enabled = !loading && error == null, onClick = { onChoose(path) }) { Text("选择此文件夹") }
            } }) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    Text(path, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                    if (path != root) TextButton(onClick = { path = File(path).parent ?: root }) { Text("上一级") }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
                    LazyColumn { items(if (loading) emptyList() else directories, key = { it.path }) { directory ->
                        ListItem(headlineContent = { Text(directory.name) }, leadingContent = { Icon(Icons.Rounded.Folder, null) },
                            modifier = Modifier.combinedClickable(onClick = { path = directory.path }))
                    } }
                }
            }
        }
    }
}
