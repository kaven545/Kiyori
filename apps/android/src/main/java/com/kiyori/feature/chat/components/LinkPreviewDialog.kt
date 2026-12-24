package com.kiyori.feature.chat.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.documents.DocumentKind
import com.kiyori.feature.documents.DocumentWorkspace
import com.kiyori.feature.files.openFileInOtherApp
import com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory
import com.kiyori.platform.storage.FileProviderShareGuard
import com.kiyori.ui.common.copyPlainTextToClipboard
import java.io.File
import java.net.URI
import java.util.Locale

internal fun resolveLocalFileFromLink(rawUrl: String): File? {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("file://", ignoreCase = true)) return null
    val decodedPath = runCatching {
        URI(trimmed.replace(" ", "%20")).path
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: run {
        val after = trimmed.substringAfter("://")
        val withoutHost = if (after.startsWith("/")) after else "/$after"
        Uri.decode(withoutHost)
    }
    val normalized = decodedPath.replace('\\', '/')
    if (!normalized.startsWith("/") || normalized.any { it.isISOControl() }) return null
    val segments = normalized.split('/').filter { it.isNotEmpty() }
    if (segments.any { it == ".." }) return null
    return File(normalized)
}

internal fun guessMimeTypeForLocalFile(file: File): String {
    val ext = file.extension.lowercase(Locale.ROOT)
    return when (ext) {
        "md", "markdown" -> "text/markdown"
        "txt", "log", "csv", "json", "xml", "yaml", "yml", "toml", "ini", "conf",
        "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "c", "cpp", "h", "rs", "go", "sh", "sql" -> "text/plain"
        "html", "htm" -> "text/html"
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4" -> "video/mp4"
        "mp3" -> "audio/mpeg"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}

internal fun openLocalFileViaFileProvider(context: Context, file: File): Result<Unit> = runCatching {
    require(file.exists()) { "文件不存在或已被移动" }
    require(file.isFile) { "目标不是常规文件" }
    val canonical = file.canonicalFile
    val contentUri = FileProviderShareGuard.getGuardedUriForFile(context, canonical)
    val mime = guessMimeTypeForLocalFile(canonical)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(contentUri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        clipData = ClipData.newRawUri(canonical.name, contentUri)
    }
    val chooser = Intent.createChooser(intent, canonical.name).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(chooser)
}

/**
 * 统一安全打开聊天内链接（网页或本地 file:// 文件）：
 * - 对本地文件优先使用 Kiyori 内置文档工作台（如 Markdown/文本/Office/PDF/EPUB），
 *   其余文件经 [FileProviderShareGuard] 生成安全 `content://` URI，彻底杜绝 FileUriExposedException。
 */
internal fun openChatLinkSafely(
    context: Context,
    url: String,
    openDirectoryInFileManager: ((String) -> Unit)? = null,
): Result<Unit> {
    val localFile = resolveLocalFileFromLink(url)
    if (localFile != null) {
        return runCatching {
            require(localFile.exists()) { "文件不存在或已被移动" }
            val canonical = localFile.canonicalFile
            when {
                canonical.isDirectory -> {
                    if (openDirectoryInFileManager != null) {
                        openDirectoryInFileManager(canonical.absolutePath)
                    } else {
                        error("请在文件管理中打开此目录")
                    }
                }
                DocumentKind.detect(canonical.name) != null -> {
                    DocumentWorkspace.getInstance(context).open(
                        source = canonical.absolutePath,
                        name = canonical.name,
                        environment = "android",
                    )
                }
                else -> {
                    openLocalFileViaFileProvider(context, canonical).getOrThrow()
                }
            }
        }
    }
    return runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse(url)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val packageManager = context.packageManager
        require(intent.resolveActivity(packageManager) != null) {
            context.getString(R.string.no_app_found)
        }
        context.startActivity(intent)
    }
}

/**
 * 链接预览弹窗组件
 * 显示链接内容并提供安全的打开选项（兼容网页链接与本地 file:// 文件）
 */
@Composable
fun LinkPreviewDialog(
    url: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val surfaceColors = kiyoriSurfaceColors()
    val openProjectDirectory = LocalOpenProjectDirectory.current
    val dialogMetrics = rememberCompactDialogMetrics(compactWidthThreshold = 360)
    val scrollState = rememberCompactDialogScrollState()
    var openErrorMessage by remember(url) { mutableStateOf<String?>(null) }
    var copiedLink by remember(url) { mutableStateOf(false) }

    val localFile = remember(url) { resolveLocalFileFromLink(url) }
    val isLocalFile = localFile != null
    val localExists = remember(localFile) { localFile?.exists() == true }
    val localIsDir = remember(localFile, localExists) { localExists && localFile?.isDirectory == true }
    val canOpenInDocumentWorkbench = remember(localFile, localExists, localIsDir) {
        localExists && !localIsDir && localFile != null && DocumentKind.detect(localFile.name) != null
    }

    val surfaceModifier =
        modifier.safeDrawingPadding().compactDialogHeight(dialogMetrics)
    val contentModifier =
        Modifier
            .padding(if (dialogMetrics.isCompactWidth) 16.dp else 24.dp)
            .fillMaxWidth()
            .verticalScrollWhenCompact(dialogMetrics, scrollState)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Surface(
            modifier = surfaceModifier,
            shape = KiyoriUiShapes.dialog,
            color = surfaceColors.popup,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = contentModifier,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 标题
                Text(
                    text = if (isLocalFile) {
                        if (localIsDir) "本地目录" else "本地文件预览"
                    } else {
                        localizedResources.getString(R.string.link_preview)
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() }
                )

                Spacer(modifier = Modifier.height(16.dp))

                // 链接 / 文件路径显示区域
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Text(
                            text = if (isLocalFile) {
                                localFile?.name?.takeIf { it.isNotBlank() } ?: "文件路径"
                            } else {
                                localizedResources.getString(R.string.link_address)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        SelectionContainer {
                            Text(
                                text = localFile?.path ?: url,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (isLocalFile && !localExists && openErrorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = "该本地文件不存在或已被移动",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                } else if (!openErrorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = openErrorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                TextButton(
                    onClick = {
                        context.copyPlainTextToClipboard(
                            localizedResources.getString(R.string.link_address),
                            localFile?.path ?: url
                        )
                        copiedLink = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (copiedLink) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (copiedLink) {
                            stringResource(R.string.web_session_network_log_copied)
                        } else if (isLocalFile) {
                            "复制路径"
                        } else {
                            stringResource(R.string.web_session_history_copy_link)
                        }
                    )
                }

                if (canOpenInDocumentWorkbench && localFile != null) {
                    TextButton(
                        onClick = {
                            openErrorMessage = null
                            runCatching {
                                openFileInOtherApp(
                                    context = context,
                                    source = Uri.fromFile(localFile.canonicalFile),
                                    name = localFile.name,
                                    mime = guessMimeTypeForLocalFile(localFile),
                                )
                            }.onSuccess {
                                onDismiss()
                            }.onFailure { err ->
                                openErrorMessage = localizedResources.getString(
                                    R.string.open_link_failed,
                                    err.message ?: localizedResources.getString(R.string.unknown_error)
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("用其他应用打开")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 主操作逻辑
                val openLink: () -> Unit = {
                    openErrorMessage = null
                    openChatLinkSafely(
                        context = context,
                        url = url,
                        openDirectoryInFileManager = openProjectDirectory,
                    ).onSuccess {
                        onDismiss()
                    }.onFailure { err ->
                        openErrorMessage = localizedResources.getString(
                            R.string.open_link_failed,
                            err.message ?: localizedResources.getString(R.string.unknown_error)
                        )
                    }
                    Unit
                }

                val primaryLabel = when {
                    localIsDir -> "在文件管理中打开"
                    canOpenInDocumentWorkbench -> "在 Kiyori 中打开"
                    isLocalFile -> "打开文件"
                    else -> localizedResources.getString(R.string.visit)
                }
                val primaryIcon = when {
                    localIsDir -> Icons.Outlined.FolderOpen
                    canOpenInDocumentWorkbench -> Icons.Outlined.Description
                    isLocalFile -> Icons.Outlined.OpenInNew
                    else -> Icons.Default.OpenInBrowser
                }
                val primaryEnabled = !isLocalFile || localExists

                if (dialogMetrics.isCompactWidth) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cancel,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(localizedResources.getString(R.string.cancel))
                        }

                        Button(
                            onClick = openLink,
                            enabled = primaryEnabled,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = primaryIcon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(primaryLabel)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cancel,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(localizedResources.getString(R.string.cancel))
                        }

                        Button(
                            onClick = openLink,
                            enabled = primaryEnabled,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = primaryIcon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(primaryLabel)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = if (isLocalFile) {
                        "将通过受保护的本地文件通道打开"
                    } else {
                        localizedResources.getString(R.string.confirm_link_safety)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
