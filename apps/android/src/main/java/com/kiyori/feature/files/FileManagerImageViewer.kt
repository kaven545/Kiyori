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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.files.components.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class GalleryImage(val name: String, val uri: Uri, val location: FileManagerLocation?, val modified: Long = 0)

/** 只保存浏览位置；文件事实、确认、回收及任务状态继续由原文件管理 owner 持有。 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun FileManagerImageViewer(initial: GalleryImage, queue: List<GalleryImage>, manager: FileManagerViewModel?, onDismiss: () -> Unit) {
    var images by remember(initial) { mutableStateOf(queue.ifEmpty { listOf(initial) }.let { if (it.none { image -> image.uri == initial.uri }) listOf(initial) else it }) }
    var position by rememberSaveable(initial.uri.toString()) { mutableIntStateOf(images.indexOfFirst { it.uri == initial.uri }.coerceAtLeast(0)) }
    val current = images[position]
    var chrome by rememberSaveable { mutableStateOf(true) }
    var loading by remember(current) { mutableStateOf(true) }
    var error by remember(current) { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Boolean?>(null) }
    var openWith by remember { mutableStateOf(false) }
    var renamedPath by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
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
                        location = current.location?.copy(path = renamed.second), modified = renamed.third)
                    images = images.toMutableList().apply { set(position, replacement) }; renamedPath = null
                    return@LaunchedEffect
                }
                if (images.size == 1) onDismiss()
                else { val remaining = images.filterNot { it == current }; position = position.coerceAtMost(remaining.lastIndex); images = remaining }
            }
            renamedPath = null
        }
    }
    val metadata by produceState(current.modified, current) {
        value = current.modified
        if (value == 0L) value = withContext(Dispatchers.IO) {
            when (current.uri.scheme) {
                "file" -> File(current.uri.path.orEmpty()).lastModified()
                "content" -> try {
                    context.contentResolver.query(current.uri, arrayOf(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use {
                        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L
                    } ?: 0L
                } catch (failure: Exception) {
                    com.kiyori.platform.logging.KiyoriLogger.w("ImageViewer", "图片提供方未提供修改时间", failure)
                    0L
                }
                else -> 0L
            }
        }
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false, dismissOnBackPress = false)) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        DisposableEffect(window, chrome) {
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
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (chrome) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
        }
        BackHandler(enabled = !actionOpen, onBack = ::close)
        MaterialTheme(colorScheme = darkColorScheme(background = Color.Black, surface = Color(0xFF171717), onBackground = Color.White)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(factory = { OriginalImageView(it) }, onRelease = { it.release() }, modifier = Modifier.fillMaxSize(), update = { image ->
                    image.onTap = { chrome = !chrome }
                    image.onPage = { delta -> if (!writing && !actionOpen) position = (position + delta).coerceIn(images.indices) }
                    image.onState = { busy, failure -> loading = busy; error = failure }
                    image.bind(current.uri, current.name, !writing && !actionOpen)
                })
                if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(30.dp), color = Color.White)
                error?.let { Text(it, Modifier.align(Alignment.Center).padding(32.dp), color = Color.White) }
                AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                    Surface(color = Color.Black.copy(alpha = .82f), contentColor = Color.White) {
                        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .heightIn(min = 64.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = ::close, enabled = !writing) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                            Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(current.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (metadata > 0) SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.getDefault()).format(Date(metadata)) else "时间信息不可用",
                                    style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .7f))
                            }
                            Text("${position + 1} / ${images.size}", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                    // 与分类长按态是同一五格组件，图标、尺寸与动作 owner 完全一致。
                    FileManagerCategorySelectionBar(listOf(
                        FileManagerCategoryBarAction("分享", Icons.Outlined.Share, WebSessionBrowserMenuTone.NETWORK_LOG, canAct) { manager?.shareSourceFiles(sources) },
                        FileManagerCategoryBarAction("复制", Icons.Outlined.ContentCopy, WebSessionBrowserMenuTone.ADD_BOOKMARK, canAct) { transfer = false },
                        FileManagerCategoryBarAction("移动", Icons.AutoMirrored.Rounded.DriveFileMove, WebSessionBrowserMenuTone.BOOKMARKS, canAct) { transfer = true },
                        FileManagerCategoryBarAction("删除", Icons.Rounded.DeleteOutline, WebSessionBrowserMenuTone.AD_MARKING, canAct) { manager?.beginSourceAction(sources, FileManagerActionKind.DELETE) },
                        FileManagerCategoryBarAction("更多", Icons.Rounded.MoreHoriz, WebSessionBrowserMenuTone.TOOLBOX, canAct) { more = true },
                    ))
                }
            }
            if (manager != null) {
                if (more) ModalBottomSheet(onDismissRequest = { more = false }) {
                    Text(current.name, Modifier.padding(20.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    listOf("重命名" to { manager.beginSourceAction(sources, FileManagerActionKind.RENAME) },
                        "详细信息" to { manager.beginSourceAction(sources, FileManagerActionKind.PROPERTIES) },
                        "其他应用打开" to { openWith = true }).forEach { (label, action) ->
                        TextButton(onClick = { more = false; action() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label) }
                    }
                    Spacer(Modifier.navigationBarsPadding())
                }
                if (openWith) {
                    LaunchedEffect(current) {
                        try { openFileInOtherApp(context, current.uri, current.name, com.kiyori.feature.chat.webview.workspace.workspaceMimeTypeForPath(current.name)) }
                        catch (failure: Exception) {
                            com.kiyori.platform.logging.KiyoriLogger.e("ImageViewer", "无法交给其他图片应用", failure)
                            error = failure.message ?: "没有可用的图片应用"
                        }
                        finally { openWith = false }
                    }
                }
                transfer?.let { move -> CategoryDestinationPicker(manager.initialPath, move, { transfer = null }, onChoose = {
                    manager.prepareSourceTransfer(sources, it, move); transfer = null
                }) }
                FileManagerActionDialog(manager.actionState, !writing, manager::dismissAction, manager::updateActionName,
                    manager::confirmContextAction, manager::readActionInspection, manager::stopActionAfterCurrent,
                    onOpenRecycleBin = { close(); manager.openActionRecycleBin(); manager.showCategoryLocation() },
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
