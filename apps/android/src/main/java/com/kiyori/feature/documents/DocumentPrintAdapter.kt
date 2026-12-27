package com.kiyori.feature.documents

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import java.io.OutputStream
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val PRINT_CHANGED = "文档内容或版式已变化，请重新发起打印"

/**
 * 系统在主线程登记任务。入口按调用顺序取得串行通道，实际读写只在后台执行。
 * 取消只发给工作任务，外层必须等原生调用返回、关闭目的端，再回主线程裁定一次结果。
 */
internal class DocumentPrintTasks(
    private val worker: CoroutineDispatcher = Dispatchers.IO,
    main: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    private val scope = CoroutineScope(SupervisorJob() + main)
    private val lane = Mutex()
    private val pending = mutableSetOf<Job>()
    private var finished = false

    fun <T> submit(
        current: () -> Boolean,
        cancelled: () -> Boolean,
        listen: ((() -> Unit)?) -> Unit,
        cleanup: () -> Unit = {},
        work: suspend () -> T,
        deliver: (Result<T>) -> Unit,
    ) {
        val task = scope.async(worker, start = CoroutineStart.LAZY) {
            check(current()) { PRINT_CHANGED }
            work()
        }
        pending.add(task)
        listen { task.cancel() }
        if (finished || cancelled()) task.cancel()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            lane.withLock {
                val result = withContext(worker) {
                    runCatching {
                        try {
                            task.await()
                        } finally {
                            cleanup()
                        }
                    }
                }
                listen(null)
                pending.remove(task)
                // 已完成的任务不再接受 Job.cancel，仍须核对排队期间到达的系统取消。
                val terminal: Result<T> = when {
                    finished || cancelled() -> Result.failure(CancellationException("打印已取消"))
                    !current() -> Result.failure(IllegalStateException(PRINT_CHANGED))
                    else -> result
                }
                deliver(terminal)
            }
        }
    }

    fun finish() {
        finished = true
        pending.toList().forEach { it.cancel() }
    }
}

internal fun launchDocumentPrint(
    context: Context,
    document: WorkspaceDocument,
    workspace: DocumentWorkspace,
): Result<Unit> = runCatching {
    val manager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        ?: error("当前设备不支持系统打印服务")
    val engine = if (document.kind.office) requireNotNull(workspace.officeEngine) { "办公引擎尚未就绪" } else null
    val office = engine?.state?.value
    val view = office?.let { requireNotNull(it.view) { "文档页面正在加载，请稍后重试打印" } }
    fun current(): Boolean {
        val active = workspace.document ?: return false
        if (active.id != document.id || active.revision != document.revision ||
            active.snapshot != document.snapshot || active.kind != document.kind
        ) return false
        if (engine == null) return true
        val state = engine.state.value
        return workspace.officeEngine === engine && !workspace.officeFlowLayout && !workspace.officeLayoutBusy &&
            state.status == DocumentOfficeEngineStatus.READY && state.source?.identity == document.id &&
            state.generation == view?.generation && state.renderRevision == view?.renderRevision &&
            state.contentRevision == office?.contentRevision && state.view != null &&
            state.pendingEditCount == 0 && !state.editOutcomeUnknown
    }
    check(current()) { PRINT_CHANGED }
    val name = document.name.ifBlank { "Kiyori 文档" }
    val adapter = WorkspacePrintAdapter(context.applicationContext, document, name, engine, view, ::current)
    manager.print(name, adapter, PrintAttributes.Builder().build())
}

/** TXT 的分片是存储边界。保留编辑缓冲优先和其他文档已有的章节分隔。 */
internal fun documentPrintChunks(document: WorkspaceDocument, checkpoint: () -> Unit = {}): Sequence<String> = sequence {
    if (document.hasTextBuffer) {
        yield(document.text)
    } else {
        for ((index, section) in document.content.sections.withIndex()) {
            checkpoint()
            if (index != 0 && document.kind != DocumentKind.TEXT) yield("\n\n")
            yield(section.readText())
        }
    }
}

/** 每次仅保留未排完的一行，物理片尾不会多产生换行或拆开代理对。 */
internal fun documentPrintLines(
    chunks: Sequence<String>,
    checkpoint: () -> Unit = {},
    fit: (String, Int, Int) -> Int,
): Sequence<String> = sequence {
    var tail = ""
    var afterCr = false
    val separators = charArrayOf('\n', '\r')
    for (chunk in chunks) {
        checkpoint()
        if (chunk.isEmpty()) continue
        val text = if (tail.isEmpty()) chunk else tail + chunk
        var start = if (afterCr && text.startsWith('\n')) 1 else 0
        afterCr = false
        while (true) {
            checkpoint()
            val newline = text.indexOfAny(separators, start)
            val end = if (newline < 0) text.length else newline
            if (start == end && newline >= 0) yield("")
            while (start < end) {
                checkpoint()
                var cut = start + fit(text, start, end).coerceIn(1, end - start)
                if (cut < end && text[cut - 1].isHighSurrogate() && text[cut].isLowSurrogate()) {
                    cut += if (cut == start + 1) 1 else -1
                }
                if (cut == end && newline < 0) break
                yield(text.substring(start, cut))
                start = cut
            }
            if (newline < 0) {
                tail = text.substring(start)
                break
            }
            start = newline + 1
            if (text[newline] == '\r') {
                if (start == text.length) afterCr = true
                else if (text[start] == '\n') start++
            }
        }
    }
    yield(tail)
}

internal fun documentPrintSelectedPages(count: Int, ranges: List<IntRange>, checkpoint: () -> Unit = {}): List<Int> =
    (0 until count).filter { index ->
        checkpoint()
        ranges.any { index in it }
    }.also {
        require(it.isNotEmpty()) { "所选页码超出文档范围" }
    }

internal fun documentPrintRanges(written: List<Int>): List<IntRange> {
    require(written.isNotEmpty()) { "未生成任何打印页" }
    val ranges = mutableListOf<IntRange>()
    var first = written.first()
    var last = first
    for (index in 1 until written.size) {
        val next = written[index]
        if (next != last + 1) {
            ranges += first..last
            first = next
        }
        last = next
    }
    ranges += first..last
    return ranges
}

private class WorkspacePrintAdapter(
    private val context: Context,
    private val document: WorkspaceDocument,
    private val name: String,
    private val engine: DocumentOfficeEngine?,
    private val view: DocumentOfficeView?,
    private val current: () -> Boolean,
) : PrintDocumentAdapter() {
    private data class Layout(
        val attributes: PrintAttributes,
        val count: Int,
        val rows: Int = 0,
        val area: RectF = RectF(),
    )

    private val tasks = DocumentPrintTasks()
    private var layout: Layout? = null

    private fun <T> submit(
        signal: CancellationSignal?,
        cleanup: () -> Unit = {},
        work: suspend () -> T,
        deliver: (Result<T>) -> Unit,
    ) = tasks.submit(
        current = current,
        cancelled = { signal?.isCanceled == true },
        listen = { listener ->
            signal?.setOnCancelListener(listener?.let { cancel -> CancellationSignal.OnCancelListener { cancel() } })
        },
        cleanup = cleanup,
        work = work,
        deliver = deliver,
    )

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        val media = newAttributes.mediaSize ?: PrintAttributes.MediaSize.ISO_A4
        val margins = newAttributes.minMargins ?: PrintAttributes.Margins.NO_MARGINS
        val changed = view == null || oldAttributes != newAttributes
        submit(cancellationSignal, work = {
            val attributes = PrintAttributes.Builder().setMediaSize(media).setMinMargins(margins).build()
            val pageLayout = buildLayout(attributes)
            val info = PrintDocumentInfo.Builder(name)
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(pageLayout.count)
                .build()
            pageLayout to info
        }) { result ->
            layout = result.getOrNull()?.first
            result.fold(
                onSuccess = { callback.onLayoutFinished(it.second, changed) },
                onFailure = {
                    if (it is CancellationException) callback.onLayoutCancelled()
                    else callback.onLayoutFailed(it.message ?: "文档分页失败")
                },
            )
        }
    }

    private fun textPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = 10.5f
    }

    private fun textLines(paint: Paint, width: Float, checkpoint: () -> Unit): Sequence<String> {
        val chunks = documentPrintChunks(document) {
            checkpoint()
            check(current()) { PRINT_CHANGED }
        }
        return documentPrintLines(chunks, checkpoint) { text, start, end ->
            paint.breakText(text, start, end, true, width, null)
        }
    }

    private suspend fun buildLayout(attributes: PrintAttributes): Layout {
        if (document.kind == DocumentKind.PDF) return Layout(attributes, PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
        val pdf = PrintedPdfDocument(context, attributes)
        val area = try {
            // 画布原点已移到可印区域。保留既有 24/36 pt 留白，仅补齐硬件边距不足的部分。
            val box = pdf.pageContentRect
            val margin = if (view == null) 36f else 24f
            RectF(
                (margin - box.left).coerceAtLeast(0f), (margin - box.top).coerceAtLeast(0f),
                min(box.right.toFloat(), pdf.pageWidth - margin) - box.left,
                min(box.bottom.toFloat(), pdf.pageHeight - margin) - box.top,
            ).also { require(!it.isEmpty) { "可打印区域过小" } }
        } finally {
            pdf.close()
        }
        if (view != null) {
            val geometry = view.geometry
            val count = when (geometry.descriptor.type) {
                DocumentOfficeType.WRITER -> geometry.pages.size
                DocumentOfficeType.IMPRESS, DocumentOfficeType.DRAW -> geometry.descriptor.partCount
                DocumentOfficeType.CALC -> 1
            }
            require(count > 0) { "办公文档没有可打印的页面" }
            return Layout(attributes, count, area = area)
        }
        val paint = textPaint()
        val rows = (area.height() / paint.fontSpacing.coerceAtLeast(12f)).toInt()
        require(rows > 0) { "可打印区域过小" }
        val task = currentCoroutineContext()
        var count = 0
        var printable = false
        for (line in textLines(paint, area.width()) { task.ensureActive() }) {
            if (!printable && line.isNotBlank()) printable = true
            count++
        }
        require(printable) { "当前文档没有可打印的正文内容" }
        return Layout(attributes, 1 + (count - 1) / rows, rows, area)
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        val requested = pages.copyOf()
        var stream: ParcelFileDescriptor.AutoCloseOutputStream? = null
        submit(cancellationSignal, cleanup = { stream?.close() ?: destination.close() }, work = {
            val accepted = requireNotNull(layout) { "请先完成文档分页" }
            val task = currentCoroutineContext()
            fun checkpoint() {
                task.ensureActive()
                check(current()) { PRINT_CHANGED }
            }
            checkpoint()
            val selected = if (document.kind == DocumentKind.PDF) null
                else documentPrintSelectedPages(accepted.count, requested.map { it.start..it.end }) { task.ensureActive() }
            val target = ParcelFileDescriptor.AutoCloseOutputStream(destination).also { stream = it }
            val output = object : OutputStream() {
                override fun write(value: Int) {
                    checkpoint()
                    target.write(value)
                }
                override fun write(buffer: ByteArray, offset: Int, count: Int) {
                    checkpoint()
                    target.write(buffer, offset, count)
                }
            }
            val receipt = if (selected == null) {
                // PDF 保留矢量原件直通，回报实际写出的整份文件。
                document.snapshot.inputStream().use { it.copyTo(output, 64 * 1024) }
                arrayOf(PageRange.ALL_PAGES)
            } else {
                writePages(accepted, selected, output, ::checkpoint)
            }
            target.flush()
            checkpoint()
            receipt
        }) { result ->
            result.fold(
                onSuccess = { callback.onWriteFinished(it) },
                onFailure = {
                    if (it is CancellationException) callback.onWriteCancelled()
                    else callback.onWriteFailed(it.message ?: "文档打印失败")
                },
            )
        }
    }

    private suspend fun writePages(
        accepted: Layout,
        selected: List<Int>,
        output: OutputStream,
        checkpoint: () -> Unit,
    ): Array<PageRange> {
        val written = mutableListOf<Int>()
        val pdf = PrintedPdfDocument(context, accepted.attributes)
        try {
            if (view == null) {
                val paint = textPaint()
                val spacing = paint.fontSpacing.coerceAtLeast(12f)
                val task = currentCoroutineContext()
                val lines = textLines(paint, accepted.area.width()) { task.ensureActive() }.iterator()
                var selectedIndex = 0
                for (index in 0..selected.last()) {
                    checkpoint()
                    check(lines.hasNext()) { PRINT_CHANGED }
                    val chosen = selected[selectedIndex] == index
                    val page = if (chosen) pdf.startPage(index) else null
                    try {
                        page?.canvas?.drawColor(Color.WHITE)
                        var y = accepted.area.top - paint.ascent()
                        for (row in 0 until accepted.rows) {
                            if (!lines.hasNext()) {
                                check(index == accepted.count - 1) { PRINT_CHANGED }
                                break
                            }
                            val line = lines.next()
                            page?.canvas?.drawText(line, accepted.area.left, y, paint)
                            y += spacing
                        }
                    } finally {
                        if (page != null) pdf.finishPage(page)
                    }
                    if (chosen) {
                        written += index
                        selectedIndex++
                    }
                }
                if (selected.last() == accepted.count - 1) check(!lines.hasNext()) { PRINT_CHANGED }
            } else {
                val geometry = view.geometry
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                for (index in selected) {
                    checkpoint()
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
                    val tile = requireNotNull(engine).renderTile(request) ?: error(PRINT_CHANGED)
                    checkpoint()
                    val bitmap = tile.toAndroidBitmap()
                    try {
                        val page = pdf.startPage(index)
                        try {
                            drawOfficePage(page.canvas, bitmap, accepted.area, paint)
                        } finally {
                            pdf.finishPage(page)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                    written += index
                }
            }
            checkpoint()
            pdf.writeTo(output)
        } finally {
            pdf.close()
        }
        return documentPrintRanges(written).map { PageRange(it.first, it.last) }.toTypedArray()
    }

    private fun drawOfficePage(canvas: Canvas, bitmap: android.graphics.Bitmap, area: RectF, paint: Paint) {
        canvas.drawColor(Color.WHITE)
        val scale = min(area.width() / bitmap.width, area.height() / bitmap.height)
        val width = bitmap.width * scale
        val height = bitmap.height * scale
        val left = area.centerX() - width / 2f
        val top = area.centerY() - height / 2f
        canvas.drawBitmap(bitmap, Rect(0, 0, bitmap.width, bitmap.height), RectF(left, top, left + width, top + height), paint)
    }

    override fun onFinish() {
        tasks.finish()
        super.onFinish()
    }
}
