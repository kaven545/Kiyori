package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.ai.assistance.operit.ui.features.chat.webview.workspace.WorkspaceImagePreview
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.ui.features.player.PlayerActivity
import com.ai.assistance.operit.ui.features.chat.webview.workspace.workspaceMimeTypeForPath
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 内容页面只消费文件管理会话；媒体交给唯一 PlayerSession，文档交给共享 DocumentWorkspace。 */
@Composable
internal fun FileManagerContentHost(viewModel: FileManagerViewModel, onOpenBrowserUrl: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    val request = viewModel.pendingOpen
    val share = viewModel.pendingShare
    LaunchedEffect(share) {
        val target = share ?: return@LaunchedEffect
        try {
            val paths = listOf(target.path) + target.additionalPaths
            val uris = withContext(Dispatchers.IO) {
                val tools = com.ai.assistance.operit.core.tools.defaultTool.standard.StandardFileSystemTools(context)
                paths.map { path ->
                    val file = File(tools.resolveManagedContentPath(path, target.environment ?: "android"))
                    check(file.isFile && file.canRead()) { "文件不存在或没有读取权限：${file.name}" }
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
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
    var imagePreview by remember { mutableStateOf<Pair<String, Uri>?>(null) }
    LaunchedEffect(request?.id) {
        val target = request ?: return@LaunchedEffect
        if (target.kind == FileManagerOpenKind.TEXT || target.kind == FileManagerOpenKind.DOCUMENT) {
            com.ai.assistance.operit.ui.features.documents.DocumentWorkspace.getInstance(context)
                .open(target.path, target.name, target.environment, forceText = target.kind == FileManagerOpenKind.TEXT &&
                    com.ai.assistance.operit.ui.features.documents.DocumentKind.detect(target.name) == null)
            viewModel.finishOpen(target.id)
            return@LaunchedEffect
        }
        try {
            val uri = withContext(Dispatchers.IO) {
                val file = File(com.ai.assistance.operit.core.tools.defaultTool.standard.StandardFileSystemTools(context)
                    .resolveManagedContentPath(target.path, target.environment ?: "android"))
                check(file.isFile && file.canRead()) { "文件不存在或没有读取权限" }
                // 应用内直接交给共享浏览器，保留 file 基址以加载同目录 CSS/图片；不经外部 Intent。
                if (target.kind == FileManagerOpenKind.BROWSER) Uri.fromFile(file)
                else FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
            when (target.kind) {
                FileManagerOpenKind.BROWSER -> {
                    val openBrowser = checkNotNull(onOpenBrowserUrl) { "浏览器入口不可用" }
                    viewModel.finishOpen(target.id)
                    openBrowser(uri.toString())
                }
                FileManagerOpenKind.MEDIA -> {
                    PlayerSession.getInstance(context).open(
                        PlayerMediaRequest("file-manager-${target.id}-${System.nanoTime()}", uri.toString(), target.name,
                            source = PlayerMediaSource.EXTERNAL_INTENT), PlayerPresentation.FULLSCREEN_PLAYER,
                    )
                    context.startActivity(PlayerActivity.createReuseSessionIntent(context))
                }
                FileManagerOpenKind.IMAGE -> { imagePreview = target.name to uri }
                FileManagerOpenKind.SYSTEM -> context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, workspaceMimeTypeForPath(target.path))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, "打开方式"))
                FileManagerOpenKind.TEXT, FileManagerOpenKind.DOCUMENT -> error("文档由共享工作台加载")
            }
            viewModel.finishOpen(target.id)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            viewModel.finishOpen(target.id, if (failure is android.content.ActivityNotFoundException)
                "没有可打开此类型的应用" else failure.message ?: "无法打开文件，请检查文件和读取权限")
        }
    }
    viewModel.openError?.let { error ->
        AlertDialog(onDismissRequest = viewModel::dismissOpenError,
            title = { Text("无法打开") }, text = { Text(error) },
            confirmButton = { TextButton(onClick = viewModel::dismissOpenError) { Text("知道了") } })
    }
    imagePreview?.let { (name, uri) ->
        Dialog(onDismissRequest = { imagePreview = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { imagePreview = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "关闭图片", tint = MaterialTheme.colorScheme.onSurface) }
                        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    WorkspaceImagePreview(fileName = name, previewUri = uri, isSourceLoading = false, errorMessage = null,
                        modifier = Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}
