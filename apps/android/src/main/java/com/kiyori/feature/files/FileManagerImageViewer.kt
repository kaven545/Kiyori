package com.kiyori.feature.files

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.kiyori.feature.files.utils.formatFileSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.files.components.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.ui.media.OriginalImagePager
import com.kiyori.ui.media.OriginalImagePage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class GalleryImage(val name: String, val uri: Uri, val location: FileManagerLocation?, val modified: Long = 0, val size: Long? = null)

internal data class GallerySourceActions(
    val settings: () -> Unit,
    val tools: (() -> Unit)? = null,
    val selectAll: (() -> Unit)? = null,
    val invertSelection: (() -> Unit)? = null,
)

/** 只保存浏览位置；文件事实、确认、回收及任务状态继续由原文件管理 owner 持有。 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun FileManagerImageViewer(initial: GalleryImage, queue: List<GalleryImage>, manager: FileManagerViewModel?, sourceActions: GallerySourceActions? = null, onDismiss: () -> Unit) {
    var images by remember(initial) { mutableStateOf(queue.ifEmpty { listOf(initial) }.let { if (it.none { image -> image.uri == initial.uri }) listOf(initial) else it }) }
    var position by rememberSaveable(initial.uri.toString()) { mutableIntStateOf(images.indexOfFirst { it.uri == initial.uri }.coerceAtLeast(0)) }
    val current = images[position]
    var chrome by rememberSaveable { mutableStateOf(true) }
    // 加载提示只消费视口回报；切页不能先重置为loading，否则已预载图片也会闪一次进度圈。
    var imageState by remember { mutableStateOf<Triple<Uri, Boolean, String?>?>(null) }
    var more by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Boolean?>(null) }
    var openWith by remember { mutableStateOf(false) }
    var renamedPath by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val location = current.location
    val sources = listOfNotNull(location)
    val writing = manager?.isWriting == true
    val canAct = manager != null && location != null && !writing
    val actionOpen = manager?.actionState != null || manager?.renameState?.request != null || manager?.pendingCopy != null ||
        manager?.copyConflict != null || manager?.showTransferDetails == true || transfer != null || more || openWith
    fun close() { if (!writing) onDismiss() }
    DisposableEffect(manager) {
        manager?.imageViewerActive = true
        onDispose { manager?.imageViewerActive = false }
    }
    LaunchedEffect(current, writing, actionOpen) {
        if (!writing && !actionOpen && current.uri.scheme == "file") {
            val exists = withContext(Dispatchers.IO) { File(current.uri.path.orEmpty()).isFile }
            if (!exists) {
                val renamed = renamedPath?.let { path -> withContext(Dispatchers.IO) {
                    val mapped = com.kiyori.runtime.tools.builtin.standard.StandardFileSystemTools(context)
                        .resolveManagedContentPath(path, current.location?.environment ?: "android")
                    File(mapped).takeIf { it.isFile }?.let { file -> Triple(file, path, file.lastModified()) }
                } }
                if (renamed != null) {
                    val replacement = current.copy(name = renamed.first.name, uri = Uri.fromFile(renamed.first),
                        location = current.location?.copy(path = renamed.second), modified = renamed.third, size = renamed.first.length())
                    images = images.toMutableList().apply { set(position, replacement) }; renamedPath = null
                    return@LaunchedEffect
                }
                if (images.size == 1) onDismiss()
                else { val remaining = images.filterNot { it == current }; position = position.coerceAtMost(remaining.lastIndex); images = remaining }
            }
            renamedPath = null
        }
    }
    val metadata by produceState(current.modified to current.size, current) {
        value = withContext(Dispatchers.IO) {
            when (current.uri.scheme) {
                "file" -> File(current.uri.path.orEmpty()).let { it.lastModified() to it.length() }
                "content" -> {
                    var modified = current.modified
                    var bytes = current.size
                    // 提供方可能只支持标准大小列，两个字段分别查询，保留各自可用的事实。
                    for (column in listOf(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                        android.provider.OpenableColumns.SIZE)) {
                        try {
                            context.contentResolver.query(current.uri, arrayOf(column), null, null, null)?.use { cursor ->
                                val index = cursor.getColumnIndex(column)
                                if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) {
                                    if (column == android.provider.OpenableColumns.SIZE) bytes = cursor.getLong(index).takeIf { it >= 0 }
                                    else modified = cursor.getLong(index)
                                }
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
                        } catch (failure: Exception) {
                            com.kiyori.platform.logging.KiyoriLogger.w("ImageViewer", "图片提供方未提供元数据列 $column", failure)
                        }
                    }
                    modified to bytes
                }
                else -> current.modified to current.size
            }
        }
    }
    FileManagerCategoryTheme {
    val lightBars = MaterialTheme.colorScheme.background.luminance() > .5f
    val reducedMotion = rememberKiyoriReducedMotion()
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false, dismissOnBackPress = false)) {
        KiyoriDialogOwnsScrim()
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window, chrome, lightBars) {
            if (window == null) return@DisposableEffect onDispose {}
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = chrome && lightBars
            controller.isAppearanceLightNavigationBars = chrome && lightBars
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (chrome) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
        }
        BackHandler(enabled = !actionOpen, onBack = ::close)
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(factory = { OriginalImagePager(it) }, onRelease = { it.release() }, modifier = Modifier.fillMaxSize(), update = { image ->
                    image.onTap = { chrome = !chrome }
                    image.onPage = { delta -> if (!writing && !actionOpen) position = (position + delta).coerceIn(images.indices) }
                    image.onState = { busy, failure -> imageState = Triple(current.uri, busy, failure) }
                    fun GalleryImage.page() = OriginalImagePage(uri, name)
                    image.bind(images.getOrNull(position - 1)?.page(), current.page(), images.getOrNull(position + 1)?.page(), !writing && !actionOpen)
                })
                imageState?.takeIf { it.first == current.uri }?.let { (_, loading, error) ->
                    if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(30.dp), color = Color.White)
                    error?.let { Text(it, Modifier.align(Alignment.Center).padding(32.dp), color = Color.White) }
                }
                AnimatedVisibility(
                    chrome,
                    enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                    exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .heightIn(min = 64.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = ::close, enabled = !writing) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                            Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(current.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(if (metadata.first > 0) SimpleDateFormat("yyyy年M月d日 HH:mm", locale).format(Date(metadata.first)) else "时间信息不可用",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(metadata.second?.let(::formatFileSize) ?: "大小未知", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                            Text("${position + 1} / ${images.size}", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.width(4.dp))
                            FilledTonalButton(
                                onClick = {
                                    com.kiyori.integration.imageprocessing.launchGalleryImageEditor(
                                        context = context,
                                        uri = current.uri,
                                        internalFilePath = current.uri.takeIf { it.scheme == "file" }?.path,
                                        displayName = current.name,
                                    )
                                },
                                enabled = !writing,
                                shape = KiyoriUiShapes.control,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("编辑", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    chrome,
                    enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                    exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    // 与分类长按态是同一五格组件，图标、尺寸与动作 owner 完全一致。
                    FileManagerCategorySelectionBar(listOf(
                        FileManagerCategoryBarAction("分享", Icons.Outlined.Share, WebSessionBrowserMenuTone.NETWORK_LOG, canAct) { manager?.shareSourceFiles(sources) },
                        FileManagerCategoryBarAction("复制", Icons.Outlined.ContentCopy, WebSessionBrowserMenuTone.ADD_BOOKMARK, canAct) { transfer = false },
                        FileManagerCategoryBarAction("移动", Icons.AutoMirrored.Rounded.DriveFileMove, WebSessionBrowserMenuTone.BOOKMARKS, canAct) { transfer = true },
                        FileManagerCategoryBarAction("删除", Icons.Rounded.DeleteOutline, WebSessionBrowserMenuTone.AD_MARKING, canAct) { manager?.beginSourceAction(sources, FileManagerActionKind.DELETE) },
                        FileManagerCategoryBarAction("更多", Icons.Rounded.MoreHoriz, WebSessionBrowserMenuTone.TOOLBOX, canAct && sourceActions != null) { more = true },
                    ))
                }
            }
            if (manager != null) {
                if (more && sourceActions != null) FileContextMenu(
                    showMenu = true, onDismissRequest = { more = false },
                    contextMenuFile = FileItem(current.name, false, metadata.second ?: 0L, metadata.first, location?.path),
                    fullPath = location?.path ?: current.uri.toString(), environmentLabel = location?.environment ?: "内部存储",
                    indexedFiles = true, indexedLabel = "图片", selectionCount = 1, writing = writing, localActions = canAct,
                    onExit = ::close, onSettings = { close(); sourceActions.settings() },
                    onSelect = {}, onOpen = { openWith = true },
                    onCopy = { transfer = false }, onMove = { transfer = true },
                    onDelete = { manager.beginSourceAction(sources, FileManagerActionKind.DELETE) },
                    onRename = { manager.beginSourceAction(sources, FileManagerActionKind.RENAME) },
                    onProperties = { manager.beginSourceAction(sources, FileManagerActionKind.PROPERTIES) },
                    onShare = { manager.shareSourceFiles(sources) },
                    onTools = { close(); sourceActions.tools?.invoke() }, toolsEnabled = sourceActions.tools != null,
                    canSelect = !writing && sourceActions.selectAll != null, allSelected = false,
                    onSelectAll = { close(); sourceActions.selectAll?.invoke() }, onClearSelection = {},
                    onInvertSelection = { close(); sourceActions.invertSelection?.invoke() },
                    onPaste = {}, canPaste = false, onZip = {}, onExtract = {}, onBookmark = {}, onWorkspace = {},
                )
                if (openWith) FileOpenWithDialog(current.name, onDismiss = { openWith = false }, onOpen = { kind ->
                    openWith = false
                    location?.let { close(); manager.openSourceFile(it.path, current.name, it.environment, kind) }
                })
                transfer?.let { move -> CategoryDestinationPicker(manager.initialPath, move, { transfer = null }, onChoose = {
                    manager.prepareSourceTransfer(sources, it, move); transfer = null
                }) }
                FileManagerActionDialog(manager.actionState, !writing, manager::dismissAction, manager::updateActionName,
                    manager::confirmContextAction, manager::readActionInspection, manager::stopActionAfterCurrent,
                    onOpenRecycleBin = { close(); manager.openActionRecycleBin(); manager.showCategoryLocation() },
                    onPermanentDeleteChange = manager::updateActionPermanentDelete,
                    onCopyText = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("图片信息", it)) })
                FileManagerRenameDialog(manager.renameState, manager::updateRenameName, {
                    val rename = manager.renameState
                    // 只在 owner 成功关闭改名会话且新文件真实存在后更新图库身份。
                    renamedPath = rename.request?.let { "${it.location.path.trimEnd('/')}/${rename.newName}" }
                    manager.confirmRename()
                }, manager::dismissRename)
                FileManagerCopyConfirmation(manager.pendingCopy, manager::confirmPaste, manager::dismissPaste)
                FileManagerTransferDetails(manager.showTransferDetails && manager.copyConflict == null, manager.transferState,
                    onDismiss = { manager.showTransferDetails = false }, onStop = manager::stopTransferAfterCurrent,
                    onOpenDestination = { close(); manager.openTransferDestination(); manager.showCategoryLocation() })
                FileManagerCopyConflictDialog(manager.copyConflict, manager.transferState.destination, manager::resolveTransferConflict,
                    manager::stopTransferAfterCurrent, manager.transferState.move)
            }
        }
    }
}
}
