package com.kiyori.feature.files

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.ui.features.player.PlayerActivity
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.chat.webview.workspace.workspaceMimeTypeForPath
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileManagerOpenKind
import com.kiyori.feature.files.models.FileManagerOpenRequest
import com.kiyori.feature.files.models.fileManagerShareMime
import com.kiyori.feature.files.models.resolveFileOpenKind
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.runtime.player.PlayerDebugLogBuffer
import com.kiyori.runtime.player.PlayerDebugLogLevel
import com.kiyori.runtime.player.PlayerDefaultVideoPlayer
import com.kiyori.runtime.player.PlayerMediaRequest
import com.kiyori.runtime.player.PlayerMediaSource
import com.kiyori.runtime.player.PlayerPresentation
import com.kiyori.runtime.player.PlayerQueueResolver
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSettingsStore
import com.kiyori.ui.components.KiyoriAlertDialog
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 内容页面只消费文件管理会话；媒体交给唯一 PlayerSession，文档交给共享 DocumentWorkspace。 */
@Composable
internal fun FileManagerContentHost(viewModel: FileManagerViewModel, onOpenBrowserUrl: ((String) -> Unit)? = null,
    imageFiles: List<FileItem> = emptyList(), imageActions: GallerySourceActions) {
    val context = LocalContext.current
    com.kiyori.feature.files.components.FileManagerArchivePrompts(viewModel)
    val request = viewModel.pendingOpen
    val share = viewModel.pendingShare
    LaunchedEffect(share) {
        val target = share ?: return@LaunchedEffect
        try {
            val paths = listOf(target.path) + target.additionalPaths
            val uris = withContext(Dispatchers.IO) {
                val tools = com.kiyori.runtime.tools.builtin.standard.StandardFileSystemTools(context)
                val env = target.environment ?: "android"
                paths.map { path ->
                    val file = if (fileManagerIsSandbox(env)) {
                        com.kiyori.runtime.tools.builtin.standard.SandboxFileSystemTools.stageReadableFileForOpen(context, env, path)
                    } else {
                        File(tools.resolveManagedContentPath(path, env))
                    }
                    check(file.isFile && file.canRead()) { "文件不存在或没有读取权限：${file.name}" }
                    com.kiyori.platform.storage.FileProviderShareGuard.getGuardedUriForFile(context, file)
                }
            }
            val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
                type = fileManagerShareMime(paths.map(::workspaceMimeTypeForPath))
                if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.single())
                else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                clipData = android.content.ClipData.newRawUri(target.name, uris.first()).apply {
                    uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "分享 ${target.name}"))
            viewModel.finishShare()
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) { viewModel.finishShare(failure.message ?: "无法分享，请检查文件、权限及可用应用") }
    }
    FileContentHost(request, onOpenBrowserUrl, onFinished = viewModel::finishOpen, imageManager = viewModel, imageFiles = imageFiles, imageActions = imageActions)
    viewModel.openError?.let { error ->
        KiyoriAlertDialog(onDismissRequest = viewModel::dismissOpenError,
            title = { Text("无法打开") }, text = { Text(error) },
            confirmButton = { TextButton(onClick = viewModel::dismissOpenError) { Text("知道了") } })
    }
}

@Composable
internal fun FileContentHost(request: FileManagerOpenRequest?, onOpenBrowserUrl: ((String) -> Unit)?,
    onFinished: (Long, String?) -> Unit, resolveDefault: Boolean = false, onOpenMusic: (() -> Unit)? = null,
    imageManager: FileManagerViewModel? = null, imageFiles: List<FileItem> = emptyList(), imageActions: GallerySourceActions? = null) {
    val context = LocalContext.current
    var resolved by remember { mutableStateOf<FileManagerOpenRequest?>(null) }
    var choosing by remember { mutableStateOf<FileManagerOpenRequest?>(null) }
    LaunchedEffect(request?.id) {
        val incoming = request ?: return@LaunchedEffect
        try {
            val target = if (resolveDefault) withContext(Dispatchers.IO) {
                val uri = Uri.parse(incoming.path)
                require(uri.scheme in setOf("file", "content", "http", "https")) { "不支持此文件地址" }
                val name = incoming.name.ifBlank {
                    if (uri.scheme == "content") context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }.orEmpty().ifBlank { uri.lastPathSegment.orEmpty() } else uri.lastPathSegment.orEmpty()
                }
                val mime = incoming.mimeType?.takeUnless { it == "application/octet-stream" || it == "*/*" }
                    ?: if (uri.scheme == "content") context.contentResolver.getType(uri) else null
                incoming.copy(name = name.ifBlank { "未命名文件" }, mimeType = mime,
                    kind = resolveFileOpenKind(name, mime, com.ai.assistance.operit.data.preferences.FileManagerPreferences.getInstance(context).current.openDefaults,
                        useSystemVideo = PlayerSettingsStore.getInstance(context).current.defaultVideoPlayer == PlayerDefaultVideoPlayer.SYSTEM))
            } else incoming
            if (target.kind == FileManagerOpenKind.CHOOSE) choosing = target else resolved = target
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { onFinished(incoming.id, "无法读取文件，请检查文件是否存在及读取权限") }
    }
    choosing?.let { target -> FileOpenWithDialog(target.name, target.mimeType,
        onDismiss = { choosing = null; onFinished(target.id, null) }, onOpen = { resolved = target.copy(kind = it) }) }
    var imagePreview by remember { mutableStateOf<GalleryImage?>(null) }
    var imageQueue by remember { mutableStateOf<List<GalleryImage>>(emptyList()) }
    var imageArchivePreview by remember { mutableStateOf(false) }
    LaunchedEffect(resolved) {
        val target = resolved ?: return@LaunchedEffect
        if (target.kind == FileManagerOpenKind.TEXT || target.kind == FileManagerOpenKind.DOCUMENT) {
            com.kiyori.feature.documents.DocumentWorkspace.getInstance(context)
                .open(if (target.path.startsWith("file:")) Uri.parse(target.path).path.orEmpty() else target.path,
                    if (target.kind == FileManagerOpenKind.DOCUMENT && com.kiyori.feature.documents.DocumentKind.detect(target.name) == null)
                        target.name + "." + (android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(target.mimeType.orEmpty()) ?: "") else target.name,
                    target.environment, forceText = target.kind == FileManagerOpenKind.TEXT, archivePreview = target.archivePreview)
            onFinished(target.id, null)
            return@LaunchedEffect
        }
        try {
            val uri = withContext(Dispatchers.IO) {
                val existing = Uri.parse(target.path)
                if (existing.scheme in setOf("content", "file", "http", "https")) return@withContext existing
                val env = target.environment ?: "android"
                val file = if (fileManagerIsSandbox(env)) {
                    com.kiyori.runtime.tools.builtin.standard.SandboxFileSystemTools.stageReadableFileForOpen(context, env, target.path)
                } else {
                    File(com.kiyori.runtime.tools.builtin.standard.StandardFileSystemTools(context)
                        .resolveManagedContentPath(target.path, env))
                }
                check(file.isFile && file.canRead()) { "文件不存在或没有读取权限" }
                // 应用内直接交给共享浏览器，保留 file 基址以加载同目录 CSS/图片；不经外部 Intent。
                if (target.kind in setOf(FileManagerOpenKind.BROWSER, FileManagerOpenKind.MUSIC, FileManagerOpenKind.IMAGE)) Uri.fromFile(file)
                else com.kiyori.platform.storage.FileProviderShareGuard.getGuardedUriForFile(context, file)
            }
            when (target.kind) {
                FileManagerOpenKind.BROWSER -> {
                    val openBrowser = checkNotNull(onOpenBrowserUrl) { "浏览器入口不可用" }
                    onFinished(target.id, null)
                    openBrowser(uri.toString())
                }
                FileManagerOpenKind.MUSIC -> {
                    MusicWorkspace.getInstance(context).openLocal(uri.toString(), target.name)
                    if (onOpenMusic != null) onOpenMusic() else context.startActivity(Intent(context, com.ai.assistance.operit.ui.main.MainActivity::class.java)
                        .setAction(com.ai.assistance.operit.ui.main.MainActivity.ACTION_OPEN_KIYORI_MUSIC)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
                FileManagerOpenKind.MEDIA -> {
                    val session = PlayerSession.getInstance(context)
                    val media = PlayerMediaRequest("file-manager-${target.id}-${System.nanoTime()}", uri.toString(), target.name,
                        source = PlayerMediaSource.EXTERNAL_INTENT)
                    session.open(media, PlayerPresentation.FULLSCREEN_PLAYER)
                    context.startActivity(PlayerActivity.createReuseSessionIntent(context))
                    try {
                        val queue = withContext(Dispatchers.IO) { PlayerQueueResolver.resolve(context.applicationContext, media) }
                        session.replaceQueueForCurrent(media.requestId, queue)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { PlayerDebugLogBuffer.append(PlayerDebugLogLevel.WARN, "FileContentHost", "无法建立同目录视频队列") }
                }
                FileManagerOpenKind.IMAGE -> {
                    val modifiedAt = withContext(Dispatchers.IO) { if (uri.scheme == "file") File(uri.path.orEmpty()).lastModified() else 0L }
                    // 归档预览是私有副本，不能混入原目录图库或借用原文件的写操作。
                    imageArchivePreview = target.archivePreview
                    imageQueue = (if (target.archivePreview) emptyList() else imageFiles).filter { fileManagerFileKind(it) == FileManagerFileKind.IMAGE }.mapNotNull { file ->
                        file.fullPath?.let { path -> GalleryImage(file.displayName, Uri.fromFile(File(path)), FileManagerLocation(path, null), file.lastModified, file.size) }
                    }
                    imagePreview = GalleryImage(target.name, uri,
                        if (Uri.parse(target.path).scheme == null) FileManagerLocation(target.path, target.environment)
                        else if (uri.scheme == "file") FileManagerLocation(uri.path.orEmpty(), null) else null, modifiedAt)
                }
                FileManagerOpenKind.SYSTEM -> openFileInOtherApp(context, uri, target.name, target.mimeType ?: workspaceMimeTypeForPath(target.path))
                FileManagerOpenKind.CHOOSE -> error("请先选择打开方式")
                FileManagerOpenKind.TEXT, FileManagerOpenKind.DOCUMENT -> error("文档由共享工作台加载")
            }
            onFinished(target.id, null)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            onFinished(target.id, if (failure is android.content.ActivityNotFoundException)
                "没有可打开此类型的应用" else failure.message ?: "无法打开文件，请检查文件和读取权限")
        }
    }
    imagePreview?.let { initial ->
        FileManagerImageViewer(initial, imageQueue, imageManager.takeUnless { imageArchivePreview },
            imageActions.takeUnless { imageArchivePreview }, onDismiss = { imagePreview = null })
    }
}
