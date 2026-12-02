package com.kiyori.feature.documents

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class DocumentInkPdfTicket(val identity: String, val file: File, val bytes: Long, val sha256: String,
    val preserveOnCancel: Boolean = false)
internal data class DocumentPageOutput(val name: String, val bytes: Long)

/** 页面图像 PDF：预算约束与纸框坐标共用，不能把屏幕截图或过渡缓存充当导出内容。 */
internal suspend fun writeDocumentInkPdf(file: File, document: WorkspaceDocument, ink: DocumentInkState,
    engine: DocumentOfficeEngine?): Unit = withContext(Dispatchers.Default) {
    require(ink.ready && ink.identity == document.id)
    val office = if (document.kind.office) requireNotNull(engine) else null
    val generation = office?.state?.value?.generation
    val view = office?.let {
        check(it.state.value.source?.identity == document.id && (ink.strokes.isEmpty() || it.state.value.contentRevision == 0L)) { "版式已改变，请重新打开导出副本后添加批注" }
        requireNotNull(it.refreshView(requireNotNull(generation))) { "页面布局正在变化，请稍后导出" }
    }
    val descriptor = if (document.kind == DocumentKind.PDF) ParcelFileDescriptor.open(document.snapshot, ParcelFileDescriptor.MODE_READ_ONLY) else null
    val contentRevision = office?.state?.value?.contentRevision
    val renderer = try { descriptor?.let(::PdfRenderer) } catch (failure: Exception) { descriptor?.close(); throw failure }
    try {
        val rectangles = if (renderer != null) (0 until renderer.pageCount).map { index ->
            renderer.openPage(index).use { DocumentOfficePageRectangle(0, 0, it.width, it.height) }
        } else requireNotNull(view).geometry.let { geometry ->
            when (geometry.descriptor.type) {
                DocumentOfficeType.WRITER -> geometry.pages
                DocumentOfficeType.IMPRESS -> List(geometry.descriptor.partCount) { DocumentOfficePageRectangle(0, 0, geometry.widthTwips, geometry.heightTwips) }
                else -> error("连续网格不能作为分页批注导出")
            }
        }
        require(rectangles.size in 1..200) { "单次批注 PDF 最多导出 200 页" }
        require(ink.strokes.all { it.page in rectangles.indices }) { "批注页码与当前版式不一致" }
        val targetWidth = sqrt(48_000_000.0 / rectangles.sumOf { it.height.toDouble() / it.width }).toInt().coerceAtMost(1440)
        require(targetWidth >= 320) { "页面过长，超出批注 PDF 的 4800 万像素预算" }
        val pdf = PdfDocument()
        try {
            var pixels = 0L
            rectangles.forEachIndexed { index, rect ->
                currentCoroutineContext().ensureActive()
                val request = documentOfficeWholePageRequest(view?.generation ?: 0L, view?.renderRevision ?: 0L,
                    if (view?.geometry?.descriptor?.type == DocumentOfficeType.IMPRESS) index else 0,
                    rect.left, rect.top, rect.width, rect.height, targetWidth)
                pixels += request.pixelWidth.toLong() * request.pixelHeight
                require(pixels <= 48_000_000) { "批注 PDF 超出像素预算" }
                val bitmap = if (renderer != null) Bitmap.createBitmap(request.pixelWidth, request.pixelHeight, Bitmap.Config.ARGB_8888).also { image ->
                    Canvas(image).drawColor(android.graphics.Color.WHITE)
                    renderer.openPage(index).use { it.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }
                } else requireNotNull(office?.renderTile(request)) { "页面绘制时版式已改变，请重新导出" }.toAndroidBitmap()
                try {
                    val unit = if (renderer != null) 1.0 else 20.0
                    val width = (rect.width / unit).roundToInt().coerceAtLeast(1)
                    val height = (rect.height / unit).roundToInt().coerceAtLeast(1)
                    require(width <= 14400 && height <= 14400) { "纸张尺寸超出 PDF 页面预算" }
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(width, height, index + 1).create())
                    page.canvas.drawColor(android.graphics.Color.WHITE)
                    page.canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), null)
                    drawDocumentInk(page.canvas, ink.strokes, index, 0f, 0f, width.toFloat(), height.toFloat())
                    pdf.finishPage(page)
                } finally { bitmap.recycle() }
            }
            office?.state?.value?.let { check(it.generation == generation && it.contentRevision == contentRevision && it.renderRevision == view?.renderRevision) { "导出期间文档已变化" } }
            file.outputStream().use { stream -> pdf.writeTo(DocumentInkBoundedOutput(stream)) }
        } finally { pdf.close() }
    } finally { renderer?.close(); descriptor?.close() }
}

/** 当前页 PNG 与分页 PDF 同样直接请求真实页面，不读取 UI 回退缓存。 */
internal suspend fun writeDocumentPagePng(file: File, document: WorkspaceDocument, ink: DocumentInkState,
    engine: DocumentOfficeEngine?, page: Int): Unit = withContext(Dispatchers.Default) {
    require(ink.ready && ink.identity == document.id && page >= 0)
    val office = if (document.kind.office) requireNotNull(engine) else null
    val state = office?.state?.value
    check(state == null || (state.source?.identity == document.id && (ink.strokes.isEmpty() || state.contentRevision == 0L))) { "当前批注与版式不一致" }
    val view = office?.let { requireNotNull(it.refreshView(requireNotNull(state).generation)) { "页面布局正在变化" } }
    val descriptor = if (document.kind == DocumentKind.PDF) ParcelFileDescriptor.open(document.snapshot, ParcelFileDescriptor.MODE_READ_ONLY) else null
    val renderer = try { descriptor?.let(::PdfRenderer) } catch (failure: Exception) { descriptor?.close(); throw failure }
    try {
        val rect = if (renderer != null) {
            require(page < renderer.pageCount)
            renderer.openPage(page).use { DocumentOfficePageRectangle(0, 0, it.width, it.height) }
        } else requireNotNull(view).geometry.let { geometry ->
            when (geometry.descriptor.type) {
                DocumentOfficeType.WRITER -> geometry.pages.getOrNull(page) ?: error("页码超出当前文档")
                DocumentOfficeType.IMPRESS -> {
                    require(page < geometry.descriptor.partCount)
                    DocumentOfficePageRectangle(0, 0, geometry.widthTwips, geometry.heightTwips)
                }
                else -> error("连续表格网格没有固定纸张页，不能导出为当前页图片")
            }
        }
        val request = documentOfficeWholePageRequest(view?.generation ?: 0L, view?.renderRevision ?: 0L,
            if (view?.geometry?.descriptor?.type == DocumentOfficeType.IMPRESS) page else 0,
            rect.left, rect.top, rect.width, rect.height, 1440)
        val bitmap = if (renderer != null) Bitmap.createBitmap(request.pixelWidth, request.pixelHeight, Bitmap.Config.ARGB_8888).also { image ->
            Canvas(image).drawColor(android.graphics.Color.WHITE)
            renderer.openPage(page).use { it.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }
        } else requireNotNull(office?.renderTile(request)) { "绘制时版式已变化" }.toAndroidBitmap()
        try {
            drawDocumentInk(Canvas(bitmap), ink.strokes, page, 0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
            office?.state?.value?.let { check(it.generation == state?.generation && it.contentRevision == state?.contentRevision && it.renderRevision == view?.renderRevision) { "导出期间文档已变化" } }
            file.outputStream().use { output -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, DocumentInkBoundedOutput(output))) { "PNG 编码未完成" } }
        } finally { bitmap.recycle() }
    } finally { renderer?.close(); descriptor?.close() }
}

internal fun documentInkFileHash(file: File): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    file.inputStream().use { stream ->
        val buffer = ByteArray(65536)
        while (true) { val count = stream.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private class DocumentInkBoundedOutput(output: OutputStream) : FilterOutputStream(output) {
    private var count = 0L
    override fun write(value: Int) { check(++count <= 128L * 1024 * 1024) { "批注 PDF 超过 128 MiB" }; out.write(value) }
    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        count += length
        check(count <= 128L * 1024 * 1024) { "批注 PDF 超过 128 MiB" }
        out.write(buffer, offset, length)
    }
}
