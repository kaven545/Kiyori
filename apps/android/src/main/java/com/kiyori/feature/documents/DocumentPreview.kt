package com.kiyori.feature.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import com.kiyori.runtime.tools.builtin.standard.StandardFileSystemTools
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class DocumentPreview(val bitmap: Bitmap? = null, val message: String? = null)

/**
 * 本地文件预览身份的轻量内存索引：按 `(fileLength, lastModified)` 复用已计算好的 SHA-256 身份，
 * 避免网格视图上下滚动 Office 文档时反复全文件流式读取和哈希；文件长度或修改时间变化即自动失效重算。
 */
internal class DocumentLocalFileIdentityCache(private val maxEntries: Int = 128) {
    private data class Entry(val length: Long, val lastModified: Long, val identity: String)

    private val entries = object : LinkedHashMap<String, Entry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(cacheKey: String, length: Long, lastModified: Long): String? {
        val entry = entries[cacheKey] ?: return null
        if (entry.length == length && entry.lastModified == lastModified) {
            return entry.identity
        }
        entries.remove(cacheKey)
        return null
    }

    @Synchronized
    fun put(cacheKey: String, length: Long, lastModified: Long, identity: String) {
        entries[cacheKey] = Entry(length, lastModified, identity)
    }

    @Synchronized
    fun size(): Int = entries.size
}

/** Workspace 的派生预览缓存。只读、有界、串行；不创建文档会话或第二个 Office 引擎。 */
internal class DocumentPreviewStore(private val context: Context, private val dispatcher: CoroutineDispatcher) {
    private val lock = Mutex()
    private val cache = object : LruCache<String, DocumentPreview>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: DocumentPreview) = value.bitmap?.allocationByteCount ?: 256
    }
    private val office = mutableMapOf<String, DocumentPreview>()
    private val officeIdentityCache = DocumentLocalFileIdentityCache(maxEntries = 128)
    private val directory get() = File(context.cacheDir, "document_previews")
    var revision by mutableIntStateOf(0); private set

    private fun digest(key: String) = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun sourceFile(row: RecentDocument): File = File(StandardFileSystemTools(context)
        .resolveManagedContentPath(row.source, row.environment ?: "android")).also {
        require(java.nio.file.Files.isRegularFile(it.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) { "来源不是可读取的普通文件" }
    }

    private fun key(row: RecentDocument): String {
        val stamp = sourceFile(row).let { "${it.length()}:${it.lastModified()}" }
        return digest(row.recordKey() + ":" + stamp)
    }

    private suspend fun officeKey(row: RecentDocument, snapshot: File? = null): String {
        val localFile = snapshot ?: if (!row.source.startsWith("content:")) sourceFile(row) else null
        val fastCacheKey = if (localFile != null) {
            "${row.recordKey()}|${localFile.absolutePath}"
        } else {
            null
        }
        val length = localFile?.length() ?: -1L
        val lastModified = localFile?.lastModified() ?: -1L
        if (fastCacheKey != null && length >= 0L) {
            officeIdentityCache.get(fastCacheKey, length, lastModified)?.let { return it }
        }
        val checksum = MessageDigest.getInstance("SHA-256")
        val input = localFile?.inputStream()
            ?: requireNotNull(context.contentResolver.openInputStream(row.source.toUri()))
        input.use { stream ->
            val buffer = ByteArray(32768); var total = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = stream.read(buffer); if (count < 0) break
                total += count; require(total <= DOCUMENT_FILE_LIMIT) { "文件超过预览大小上限" }
                checksum.update(buffer, 0, count)
            }
        }
        val identity = digest(row.recordKey() + checksum.digest().joinToString("") { "%02x".format(it) })
        if (fastCacheKey != null && length >= 0L) {
            officeIdentityCache.put(fastCacheKey, length, lastModified, identity)
        }
        return identity
    }

    suspend fun load(row: RecentDocument, opened: WorkspaceDocument?): DocumentPreview = withContext(dispatcher) {
        lock.withLock {
            try {
                ensureActive()
                val kind = opened?.kind ?: DocumentKind.detect(row.name)
                    ?: return@withLock DocumentPreview(message = "此格式暂不支持预览")
                val identity = when {
                    kind.office -> officeKey(row, opened?.snapshot)
                    opened != null -> digest("${opened.id}:${opened.snapshot.lastModified()}")
                    // 提供者不一定公布修改时间；源记录每次入屏读取，不能以相同长度认定内容未变。
                    row.source.startsWith("content:") -> digest(row.recordKey())
                    else -> key(row)
                }
                // 活动/后台窗口显示本会话修订；最近记录读取源文件。两者不可共用脏正文的缓存键。
                val cacheKey = identity + (opened?.let { ":${it.id}:${it.revision}" } ?: ":source")
                if (kind.office) {
                    office[identity]?.let { return@withLock it }
                    val stored = File(directory, "$identity.png")
                    if (stored.isFile) {
                        val bitmap = BitmapFactory.decodeFile(stored.absolutePath)
                        if (bitmap != null) return@withLock DocumentPreview(bitmap)
                    }
                    return@withLock DocumentPreview(message = "打开文档后生成首页预览")
                }
                val cacheable = opened != null || !row.source.startsWith("content:")
                if (cacheable) cache.get(cacheKey)?.let { return@withLock it }
                var temporary: File? = null
                try {
                    val snapshot = opened?.snapshot ?: if (row.source.startsWith("content:")) {
                        directory.mkdirs()
                        File.createTempFile("preview-", ".snapshot", directory).also { local ->
                            temporary = local
                            requireNotNull(context.contentResolver.openInputStream(row.source.toUri())).use { input ->
                                local.outputStream().use { output ->
                                    val buffer = ByteArray(32768); var total = 0L
                                    while (true) {
                                        ensureActive()
                                        val count = input.read(buffer); if (count < 0) break
                                        total += count; require(total <= DOCUMENT_FILE_LIMIT) { "文件超过预览大小上限" }
                                        output.write(buffer, 0, count)
                                    }
                                }
                            }
                        }
                    } else sourceFile(row)
                    require(snapshot.isFile && snapshot.length() <= DOCUMENT_FILE_LIMIT) { "文件不可读或超过预览大小上限" }
                    val bitmap = when {
                        kind == DocumentKind.PDF -> pdf(snapshot)
                        kind.editable -> {
                            val text = opened?.text?.take(6000) ?: snapshot.inputStream().use { input ->
                                java.io.InputStreamReader(input, Charsets.UTF_8.newDecoder()).use { reader ->
                                    val chars = CharArray(6000); val result = StringBuilder()
                                    while (result.length < chars.size) {
                                        val count = reader.read(chars, 0, chars.size - result.length)
                                        if (count < 0) break
                                        result.append(chars, 0, count)
                                    }
                                    result.toString().removePrefix("\uFEFF").also { require('\u0000' !in it) { "不是 UTF-8 文本" } }
                                }
                            }
                            text(text)
                        }
                        else -> text((opened?.content ?: DocumentArchiveReader(snapshot).use { it.read(kind) })
                            .sections.firstOrNull()?.text.orEmpty().take(6000))
                    }
                    DocumentPreview(bitmap).also { if (cacheable) cache.put(cacheKey, it) }
                } finally { temporary?.delete() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { DocumentPreview(message = "预览不可用：${failure.message ?: "请重新选择文件"}") }
        }
    }

    /** 初次打开原生文档时采集第一页/首张表；仅消费现有 Engine 已发布的真实几何和像素。 */
    suspend fun captureOffice(document: WorkspaceDocument, engine: DocumentOfficeEngine) {
        val state = engine.state.value
        val view = state.view ?: return
        val row = RecentDocument(document.name, document.source, document.environment, 0)
        try {
            val request = documentFirstPageTile(view) ?: return
            val tile = engine.renderTile(request) ?: return
            withContext(dispatcher) { lock.withLock {
                val bitmap = createBitmap(request.pixelWidth, request.pixelHeight, Bitmap.Config.ARGB_8888)
                bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(tile.androidRgba()))
                val identity = officeKey(row, document.snapshot)
                office[identity] = DocumentPreview(bitmap)
                while (office.size > 20) office.remove(office.keys.first())
                directory.mkdirs()
                val target = android.util.AtomicFile(File(directory, "$identity.png"))
                val output = target.startWrite()
                try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)); target.finishWrite(output) }
                catch (failure: Exception) { target.failWrite(output); throw failure }
                directory.listFiles { file -> file.extension == "png" }?.sortedByDescending { it.lastModified() }
                    ?.drop(40)?.forEach { it.delete() }
            } }
            revision++
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            // 预览失败不撤销已成功打开的正文，但必须在卡片上保留失败事实。
            withContext(dispatcher) { lock.withLock {
                val identity = runCatching { officeKey(row, document.snapshot) }.getOrNull()
                if (identity != null) office[identity] = DocumentPreview(message = "首页预览生成失败，请重新打开文档")
            } }
            revision++
        }
    }

    private fun pdf(file: File): Bitmap = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            require(renderer.pageCount > 0) { "PDF 没有页面" }
            renderer.openPage(0).use { page ->
                val scale = 360f / maxOf(page.width, page.height)
                createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(Color.WHITE); page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    }

    private fun text(content: String): Bitmap = createBitmap(360, 240, Bitmap.Config.ARGB_8888).also { bitmap ->
        bitmap.eraseColor(Color.WHITE)
        val canvas = Canvas(bitmap); canvas.translate(16f, 14f)
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 40, 40); textSize = 13f }
        StaticLayout.Builder.obtain(content, 0, content.length, paint, 328).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(3f, 1f).setMaxLines(14).build().draw(canvas)
    }
}

@Composable
internal fun DocumentFirstPage(workspace: DocumentWorkspace, row: RecentDocument, modifier: Modifier = Modifier,
    opened: WorkspaceDocument? = null) {
    val preview by produceState<DocumentPreview?>(null, row.recordKey(), opened?.id, opened?.revision, workspace.previews.revision) {
        value = null
        value = workspace.previews.load(row, opened)
    }
    Box(modifier.fillMaxWidth().aspectRatio(1.5f).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val bitmap = preview?.bitmap
        if (bitmap != null) Image(bitmap.asImageBitmap(), "${row.name} 的首页预览", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else if (preview == null) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        else Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(documentIcon(opened?.kind ?: DocumentKind.detect(row.name)), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(preview?.message.orEmpty(), style = MaterialTheme.typography.labelSmall, maxLines = 3,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
