package com.kiyori.feature.documents

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.min
import kotlinx.coroutines.runBlocking

/**
 * 原生 Android PrintManager 打印适配器：
 * - PDF：直接流式输出源文件，保持矢量与原始清晰度。
 * - Office（Word / PPT / Excel）：通过当前活动 [DocumentOfficeEngine] 按页光栅化写入 [PrintedPdfDocument]。
 * - 文本 / Markdown / 代码：按页面尺寸自动折行分页写入 [PrintedPdfDocument]。
 */
internal fun launchDocumentPrint(
    context: Context,
    document: WorkspaceDocument,
    officeEngine: DocumentOfficeEngine?,
): Result<Unit> = runCatching {
    val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        ?: error("当前设备不支持系统打印服务")
    val jobName = document.name.ifBlank { "Kiyori 文档" }
    val adapter: PrintDocumentAdapter = when {
        document.kind == DocumentKind.PDF -> PdfFilePrintAdapter(document.snapshot, jobName)
        document.kind.office -> {
            val engine = requireNotNull(officeEngine) { "办公引擎尚未就绪，暂时无法打印" }
            val state = engine.state.value
            val view = requireNotNull(state.view) { "文档页面正在加载，请稍后重试打印" }
            require(state.status == DocumentOfficeEngineStatus.READY && state.source?.identity == document.id) {
                "当前办公文档尚未就绪"
            }
            OfficeEnginePrintAdapter(context.applicationContext, engine, view, jobName)
        }
        else -> {
            val text = if (document.hasTextBuffer) document.text
            else document.content.sections.joinToString("\n\n") { it.readText() }
            require(text.isNotBlank()) { "当前文档没有可打印的正文内容" }
            PlainTextPrintAdapter(context.applicationContext, text, jobName)
        }
    }
    printManager.print(jobName, adapter, PrintAttributes.Builder().build())
}

private class PdfFilePrintAdapter(
    private val sourceFile: File,
    private val jobName: String,
) : PrintDocumentAdapter() {
    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        val info = PrintDocumentInfo.Builder(jobName)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
            .build()
        callback.onLayoutFinished(info, true)
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        try {
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destination.fileDescriptor).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (cancellationSignal?.isCanceled == true) {
                            callback.onWriteCancelled()
                            return
                        }
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                }
            }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (failure: Exception) {
            callback.onWriteFailed(failure.message ?: "PDF 打印写入失败")
        }
    }
}

private class OfficeEnginePrintAdapter(
    private val context: Context,
    private val engine: DocumentOfficeEngine,
    private val view: DocumentOfficeView,
    private val jobName: String,
) : PrintDocumentAdapter() {
    private var attributes: PrintAttributes? = null

    private fun totalPages(): Int = when (view.geometry.descriptor.type) {
        DocumentOfficeType.WRITER -> view.geometry.pages.size.coerceAtLeast(1)
        DocumentOfficeType.IMPRESS, DocumentOfficeType.DRAW -> view.geometry.descriptor.partCount.coerceAtLeast(1)
        DocumentOfficeType.CALC -> 1
    }

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        attributes = newAttributes
        val info = PrintDocumentInfo.Builder(jobName)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(totalPages())
            .build()
        callback.onLayoutFinished(info, newAttributes != oldAttributes)
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        val attrs = attributes ?: PrintAttributes.Builder().build()
        val pdf = PrintedPdfDocument(context, attrs)
        val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        val written = mutableListOf<PageRange>()
        try {
            val geometry = view.geometry
            val count = totalPages()
            for (index in 0 until count) {
                if (cancellationSignal?.isCanceled == true) {
                    pdf.close()
                    callback.onWriteCancelled()
                    return
                }
                if (!containsPage(pages, index)) continue
                val request = when (geometry.descriptor.type) {
                    DocumentOfficeType.WRITER -> {
                        val rect = geometry.pages[index]
                        documentOfficeWholePageRequest(
                            view.generation, view.renderRevision, 0,
                            rect.left, rect.top, rect.width, rect.height, targetPixelWidth = 1400,
                        )
                    }
                    DocumentOfficeType.IMPRESS, DocumentOfficeType.DRAW -> {
                        documentOfficeWholePageRequest(
                            view.generation, view.renderRevision, index,
                            0, 0, geometry.widthTwips, geometry.heightTwips, targetPixelWidth = 1400,
                        )
                    }
                    DocumentOfficeType.CALC -> {
                        val usedW = geometry.sheet?.usedWidth?.toInt()?.coerceAtLeast(1)?.coerceAtMost(geometry.widthTwips)
                            ?: geometry.widthTwips.coerceAtMost(24000)
                        val usedH = geometry.sheet?.usedHeight?.toInt()?.coerceAtLeast(1)?.coerceAtMost(geometry.heightTwips)
                            ?: geometry.heightTwips.coerceAtMost(24000)
                        documentOfficeWholePageRequest(
                            view.generation, view.renderRevision, geometry.currentPart,
                            0, 0, usedW, usedH, targetPixelWidth = 1400,
                        )
                    }
                }
                val tile = runBlocking { engine.renderTile(request) }
                    ?: error("文档视图已更新，请重新发起打印")
                val bitmap = tile.toAndroidBitmap()
                val page: PdfDocument.Page = pdf.startPage(index)
                val canvas: Canvas = page.canvas
                canvas.drawColor(Color.WHITE)
                val margin = 24f
                val availW = (canvas.width - margin * 2f).coerceAtLeast(1f)
                val availH = (canvas.height - margin * 2f).coerceAtLeast(1f)
                val scale = min(availW / bitmap.width.toFloat(), availH / bitmap.height.toFloat())
                val drawW = bitmap.width * scale
                val drawH = bitmap.height * scale
                val left = (canvas.width - drawW) / 2f
                val top = (canvas.height - drawH) / 2f
                canvas.drawBitmap(
                    bitmap,
                    Rect(0, 0, bitmap.width, bitmap.height),
                    RectF(left, top, left + drawW, top + drawH),
                    bitmapPaint,
                )
                pdf.finishPage(page)
                written += PageRange(index, index)
            }
            FileOutputStream(destination.fileDescriptor).use { pdf.writeTo(it) }
            callback.onWriteFinished(if (written.isEmpty()) arrayOf(PageRange.ALL_PAGES) else written.toTypedArray())
        } catch (failure: Exception) {
            callback.onWriteFailed(failure.message ?: "办公文档打印失败")
        } finally {
            pdf.close()
        }
    }
}

private class PlainTextPrintAdapter(
    private val context: Context,
    private val text: String,
    private val jobName: String,
) : PrintDocumentAdapter() {
    private var attributes: PrintAttributes? = null
    private var wrappedLines: List<String> = emptyList()
    private var linesPerPage: Int = 48

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = 10.5f
    }

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        attributes = newAttributes
        val media = newAttributes.mediaSize ?: PrintAttributes.MediaSize.ISO_A4
        val pageWidthPt = media.widthMils * 72f / 1000f
        val pageHeightPt = media.heightMils * 72f / 1000f
        val contentWidth = (pageWidthPt - 72f).coerceAtLeast(120f)
        val contentHeight = (pageHeightPt - 72f).coerceAtLeast(120f)
        val lineHeight = textPaint.fontSpacing.coerceAtLeast(12f)
        linesPerPage = (contentHeight / lineHeight).toInt().coerceAtLeast(1)
        val lines = ArrayList<String>()
        for (rawLine in text.split('\n')) {
            if (rawLine.isEmpty()) {
                lines += ""
                continue
            }
            var start = 0
            while (start < rawLine.length) {
                val count = textPaint.breakText(rawLine, start, rawLine.length, true, contentWidth, null)
                    .coerceAtLeast(1)
                lines += rawLine.substring(start, start + count)
                start += count
            }
        }
        wrappedLines = lines
        val totalPages = ceil(lines.size.toDouble() / linesPerPage.toDouble()).toInt().coerceAtLeast(1)
        val info = PrintDocumentInfo.Builder(jobName)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(totalPages)
            .build()
        callback.onLayoutFinished(info, true)
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        val attrs = attributes ?: PrintAttributes.Builder().build()
        val pdf = PrintedPdfDocument(context, attrs)
        val lineHeight = textPaint.fontSpacing.coerceAtLeast(12f)
        val totalPages = ceil(wrappedLines.size.toDouble() / linesPerPage.toDouble()).toInt().coerceAtLeast(1)
        try {
            for (pageIndex in 0 until totalPages) {
                if (cancellationSignal?.isCanceled == true) {
                    pdf.close()
                    callback.onWriteCancelled()
                    return
                }
                if (!containsPage(pages, pageIndex)) continue
                val page = pdf.startPage(pageIndex)
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)
                val startLine = pageIndex * linesPerPage
                val endLine = min(wrappedLines.size, startLine + linesPerPage)
                var y = 36f + lineHeight
                for (i in startLine until endLine) {
                    canvas.drawText(wrappedLines[i], 36f, y, textPaint)
                    y += lineHeight
                }
                pdf.finishPage(page)
            }
            FileOutputStream(destination.fileDescriptor).use { pdf.writeTo(it) }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (failure: Exception) {
            callback.onWriteFailed(failure.message ?: "文档打印失败")
        } finally {
            pdf.close()
        }
    }
}

private fun containsPage(ranges: Array<out PageRange>, index: Int): Boolean =
    ranges.any { it == PageRange.ALL_PAGES || index in it.start..it.end }
