package com.kiyori.feature.chat.components.attachments

import com.kiyori.ui.components.KiyoriModalDialog
import com.kiyori.ui.components.kiyoriModalDialogSurface
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.chat.components.compactDialogHeightWhenShort
import com.kiyori.feature.chat.components.rememberCompactDialogMetrics
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ImageBitmapLimiter
import com.kiyori.platform.util.MediaBase64Limiter
import com.kiyori.platform.util.MediaPoolManager
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.kiyoriIconColor
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class ChatAttachment(
    val id: String,
    val filename: String,
    val mimeType: String,
    val size: Long = 0,
    val content: String = ""
)

// 同一附件切走后再打开也创建新身份，不能只比较字符串。
internal class AttachmentPreviewRequest(val id: String, val mimeType: String)

internal class AttachmentPreviewLoader(
    private val cacheDir: () -> File,
    private val getMedia: (String) -> MediaPoolManager.MediaData? = { MediaPoolManager.getMedia(it) },
    private val estimate: (String) -> Int? = MediaBase64Limiter::estimateDecodedSizeBytes,
    private val decode: (String) -> ByteArray = { Base64.decode(it, Base64.DEFAULT) },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val cpu: CoroutineDispatcher = Dispatchers.Default,
) {
    private companion object {
        const val PREFIX = "media_pool:"
        const val MAX_BYTES = 20 * 1024 * 1024
    }

    suspend fun preparePreview(
        request: AttachmentPreviewRequest,
        current: () -> AttachmentPreviewRequest,
    ): File? {
        val caller = currentCoroutineContext()
        fun active(): Boolean {
            caller.ensureActive()
            return current() === request
        }
        if (!active()) return null
        val id = request.id
        if (id.startsWith("content://") || id.startsWith("file://")) return null
        if (!id.startsWith(PREFIX)) {
            val local = withContext(io) { File(id).takeIf { it.exists() } }
            return local.takeIf { active() }
        }
        val poolId = id.removePrefix(PREFIX)
        if (poolId.isBlank() || poolId == "." || poolId == ".." ||
            poolId.any { it == '/' || it == '\\' || it.isISOControl() || it.isWhitespace() }
        ) return null

        // 热命中也要更新磁盘时间。池的同步入口和元数据读取必须整体留在 IO。
        val data = withContext(io) { getMedia(poolId) } ?: return null
        if (!active()) return null
        val (bytes, digest) = withContext(cpu) {
            val estimated = estimate(data.base64) ?: return@withContext null
            if (estimated > MAX_BYTES) return@withContext null
            ensureActive()
            val decoded = decode(data.base64)
            if (decoded.size > MAX_BYTES) return@withContext null
            ensureActive()
            val hash = MessageDigest.getInstance("SHA-256").digest(decoded)
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
            decoded to hash
        } ?: return null
        if (!active()) return null

        val file = withContext(io) {
            val dir = File(cacheDir(), "media_pool_preview")
            check(dir.isDirectory || dir.mkdirs() || dir.isDirectory)
            // 气泡传入 audio/* 或 video/*，后缀沿用池内实际类型，不把标签 ID 拼入输出路径。
            val extension = fileExtForMimeType(data.mimeType)
            if (extension.any { it == '/' || it == '\\' || it.isISOControl() }) return@withContext null
            val target = File(dir, "preview-$digest.$extension")
            val pending = if (target.exists()) null else File.createTempFile(".preview-", ".part", dir)
            try {
                pending?.writeBytes(bytes)
                ensureActive()
                // 移除或替换发生在解码或写盘期间时拒绝交付。内存修剪后同内容的冷加载仍可用。
                if (getMedia(poolId) != data || !active()) return@withContext null
                if (pending != null) {
                    try {
                        Files.move(pending.toPath(), target.toPath())
                    } catch (race: FileAlreadyExistsException) {
                        if (!target.isFile) throw race
                    }
                }
                target.takeIf { it.isFile && it.length() == bytes.size.toLong() }
            } finally {
                // 已发布路径可能仍由播放器或 FileProvider 的外部读者使用。
                if (pending != null && pending.exists() && !pending.delete()) {
                    AppLogger.w("AttachmentViewerDialog", "未能清理本次预览临时文件")
                }
            }
        }
        return file.takeIf { active() }
    }
}

@Composable
fun AttachmentViewerDialog(
    visible: Boolean,
    attachment: ChatAttachment?,
    onDismiss: () -> Unit
) {
    if (!visible || attachment == null) return

    val context = LocalContext.current
    val surfaceColors = kiyoriSurfaceColors()
    val dialogMetrics = rememberCompactDialogMetrics()
    val mediaMaxHeight = if (dialogMetrics.isCompactHeight) 220.dp else 500.dp
    val request = remember(attachment.id, attachment.mimeType) {
        AttachmentPreviewRequest(attachment.id, attachment.mimeType)
    }
    val currentRequest by rememberUpdatedState(request)
    var openErrorMessage by remember(request) { mutableStateOf<String?>(null) }

    val isImage = request.mimeType.startsWith("image/")
    val isAudio = request.mimeType.startsWith("audio/")
    val isVideo = request.mimeType.startsWith("video/")
    val isTextLike = isTextLikeMimeType(request.mimeType)

    val loadedFile = remember(request) { mutableStateOf<File?>(null) }
    LaunchedEffect(request) {
        try {
            val loader = AttachmentPreviewLoader(cacheDir = { context.cacheDir })
            loadedFile.value = loader.preparePreview(request) { currentRequest }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.w("AttachmentViewerDialog", "附件预览失败：${e.javaClass.simpleName}")
        }
    }
    val file = loadedFile.value

    val fileUri = remember(attachment.id, file) {
        when {
            attachment.id.startsWith("content://") -> Uri.parse(attachment.id)
            attachment.id.startsWith("file://") -> Uri.parse(attachment.id)
            file != null -> Uri.fromFile(file)
            else -> null
        }
    }

    val imageBitmapState = remember(request, fileUri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(request, fileUri) {
        if (!isImage || fileUri == null) return@LaunchedEffect
        try {
            val bytes = withContext(Dispatchers.IO) {
                readBytesLimited(context, fileUri, 20 * 1024 * 1024)
            }
            imageBitmapState.value = withContext(Dispatchers.Default) { ImageBitmapLimiter.decodeDownsampledBitmap(bytes) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.w("AttachmentViewerDialog", "读取图片附件失败：${e.javaClass.simpleName}")
        }
    }

    val textContentState = remember(request, file, attachment.content) {
        mutableStateOf(attachment.content.takeIf { it.isNotBlank() })
    }
    LaunchedEffect(request, file, attachment.content) {
        if (textContentState.value != null || !isTextLike || file == null) return@LaunchedEffect
        try {
            textContentState.value = withContext(Dispatchers.IO) {
                if (file.length() > 512 * 1024) null else file.readText()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.w("AttachmentViewerDialog", "读取文本附件失败：${e.javaClass.simpleName}")
        }
    }

    KiyoriModalDialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .compactDialogHeightWhenShort(dialogMetrics, defaultMaxHeight = 520.dp)
                .kiyoriModalDialogSurface(shape = KiyoriUiShapes.dialog),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        val icon = when {
                            isImage -> Icons.Default.Image
                            isAudio -> Icons.AutoMirrored.Filled.VolumeUp
                            isVideo -> Icons.Default.PlayArrow
                            else -> Icons.Default.Description
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = kiyoriIconColor(icon)
                        )
                        Text(
                            text = attachment.filename,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.close),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                when {
                    isImage -> {
                        if (imageBitmapState.value != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = mediaMaxHeight)
                                    .clip(KiyoriUiShapes.small)
                            ) {
                                Image(
                                    bitmap = imageBitmapState.value!!.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.cannot_decode_bitmap_from_uri),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    isAudio -> {
                        if (fileUri != null) {
                            AudioAttachmentPlayer(
                                uri = fileUri,
                                modifier = Modifier.fillMaxWidth(),
                                autoPlay = false
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.cannot_open_file, attachment.filename),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    isVideo -> {
                        if (fileUri != null) {
                            VideoAttachmentPlayer(
                                uri = fileUri,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(
                                        min = if (dialogMetrics.isCompactHeight) 120.dp else 180.dp,
                                        max = if (dialogMetrics.isCompactHeight) 220.dp else 420.dp
                                    ),
                                autoPlay = false
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.cannot_open_file, attachment.filename),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    textContentState.value != null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight(align = Alignment.Top)
                                .weight(1f, fill = false)
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = KiyoriUiShapes.extraSmall
                                )
                                .padding(8.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = textContentState.value.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        Spacer(modifier = Modifier.size(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Button(
                                onClick = {
                                    context.copyPlainTextToClipboard(
                                        "Kiyori attachment",
                                        textContentState.value.orEmpty()
                                    )
                                    onDismiss()
                                }
                            ) {
                                Text(stringResource(R.string.copy_content))
                            }
                        }
                    }

                    else -> {
                        Text(
                            text = stringResource(R.string.open_file),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!openErrorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.size(8.dp))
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

                if (file != null) {
                    Spacer(modifier = Modifier.size(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(
                            onClick = {
                                openErrorMessage =
                                    openFile(context, file, attachment.mimeType, attachment.filename)
                            }
                        ) {
                            Text(stringResource(R.string.open_file))
                        }
                    }
                }
            }
        }
    }
}

private fun isTextLikeMimeType(mimeType: String): Boolean {
    val mt = mimeType.lowercase().substringBefore(';')
    return mt.startsWith("text/") ||
        mt.contains("json") ||
        mt.contains("xml") ||
        mt.contains("yaml") ||
        mt.contains("yml") ||
        mt.contains("csv")
}

private fun fileExtForMimeType(mimeType: String): String {
    val mt = mimeType.lowercase().substringBefore(';')
    return when (mt) {
        "audio/mpeg", "audio/mp3" -> "mp3"
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/ogg", "audio/opus" -> "ogg"
        "audio/webm" -> "webm"
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "video/ogg" -> "ogv"
        else -> mt.substringAfter('/', "bin").ifBlank { "bin" }
    }
}

private fun openFile(
    context: Context,
    file: File,
    mimeType: String,
    fileNameForError: String
): String? {
    return try {
        // R3-13: 所有可变路径的外部授权统一经由 FileProviderShareGuard，防止授予内部私密目录读取权限。
        val uri = com.kiyori.platform.storage.FileProviderShareGuard.getGuardedUriForFile(
            context = context,
            file = file
        )

        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, if (mimeType.isNotBlank()) mimeType else "*/*")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        context.startActivity(intent)
        null
    } catch (security: SecurityException) {
        AppLogger.w("AttachmentViewerDialog", "Blocked external open of protected file: ${security.message}")
        security.message ?: context.getString(R.string.file_open_failed, fileNameForError)
    } catch (_: ActivityNotFoundException) {
        context.getString(R.string.file_open_failed, fileNameForError)
    } catch (e: Exception) {
        AppLogger.e("AttachmentViewerDialog", "openFile failed", e)
        context.getString(R.string.file_open_failed, fileNameForError)
    }
}

private fun readBytesLimited(context: Context, uri: Uri, maxBytes: Int): ByteArray {
    if (maxBytes <= 0) throw IllegalArgumentException("maxBytes must be positive")

    val input = if (uri.scheme.equals("file", ignoreCase = true)) {
        val path = uri.path ?: throw IllegalArgumentException("file uri without path")
        FileInputStream(File(path))
    } else {
        context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException(context.getString(R.string.cannot_open_uri_input_stream))
    }

    input.use { stream ->
        val buffer = ByteArray(64 * 1024)
        val out = ByteArrayOutputStream()
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            if (out.size() + read > maxBytes) {
                throw IllegalArgumentException("Input exceeds limit: $maxBytes bytes")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
