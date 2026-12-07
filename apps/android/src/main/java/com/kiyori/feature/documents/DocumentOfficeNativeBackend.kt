package com.kiyori.feature.documents

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

/** JNI 传输边界；init/资源准备仍由唯一进程运行时负责，本接口不创建线程或保存文件。 */
internal interface DocumentOfficeNativePort {
    fun openNative(path: ByteArray, type: Int): LongArray
    fun describeNative(): LongArray
    fun setPartNative(part: Int): LongArray
    fun partNamesNative(): Array<ByteArray>
    fun sheetGeometryNative(): Array<ByteArray>
    fun postCommandNative(command: ByteArray, arguments: ByteArray)
    fun commitTextNative(command: ByteArray, text: ByteArray)
    fun takeCommandResultsNative(): Array<ByteArray>
    fun interactionNative(): Array<ByteArray>
    fun selectTextNative(type: Int, x: Int, y: Int)
    fun inspectNative(path: ByteArray, type: Int): LongArray
    fun saveNative(path: ByteArray, format: ByteArray): Boolean
    fun paintNative(part: Int, left: Int, top: Int, width: Int, height: Int,
        pixelWidth: Int, pixelHeight: Int, metadata: LongArray): ByteArray
    fun revisionNative(): Long
    fun closeNative()
}

internal data class DocumentOfficePageRectangle(val left: Int, val top: Int, val width: Int, val height: Int)

internal data class DocumentOfficeGeometry(val descriptor: DocumentOfficeDescriptor,
    val currentPart: Int, val widthTwips: Int, val heightTwips: Int, val pages: List<DocumentOfficePageRectangle>,
    val partNames: List<String> = emptyList(), val sheet: DocumentSheetGeometry? = null) {
    /** 几何快照不可变；主流纸宽只排序一次，不在每帧绘制或拖动时排序整本文档。 */
    val paperWidth: Int by lazy { pages.map { it.width }.sorted().let { it.getOrNull((it.size - 1) / 2) ?: widthTwips } }
}

/** 原生结果不能通过 toInt 截断变成合法状态；所有界限与 C API 预算一致。 */
internal fun decodeDocumentOfficeGeometry(values: LongArray): DocumentOfficeGeometry {
    require(values.size in 6..(6 + 8192 * 4) && (values.size - 6) % 4 == 0) { "原生办公页面信息长度无效" }
    val type = when (values[0]) {
        0L -> DocumentOfficeType.WRITER
        1L -> DocumentOfficeType.CALC
        2L -> DocumentOfficeType.IMPRESS
        3L -> DocumentOfficeType.DRAW
        else -> error("原生办公类型无效")
    }
    require(values[1] in 1..8192 && values[2] in 0 until values[1]) { "原生办公 part 信息无效" }
    require(values[3] in 1..Int.MAX_VALUE.toLong() && values[4] in 1..Int.MAX_VALUE.toLong()) { "原生办公尺寸无效" }
    val pageCount = when (type) {
        DocumentOfficeType.WRITER -> {
            require(values[5] in 1..8192 && values[5] == (values.size - 6).toLong() / 4) { "Writer 页框与页数不一致" }
            // Writer 的 getParts 是 SwRootFrame::GetPageNum 维护的物理页框数，与页框数组同源，
            // 因此必须与页数一致。早先要求 parts==1 会拒绝一切真实多页文档：绘制侧忽略 part
            // （上游 init.cxx 注明 text 只有单一坐标系），但元数据侧仍按页计数。
            require(values[1] == values[5]) { "Writer 的 part 与页框数不一致" }
            values[5].toInt()
        }
        DocumentOfficeType.CALC -> {
            require(values[5] == -1L && values.size == 6) { "Calc 网格不能冒充打印页数" }
            null
        }
        DocumentOfficeType.IMPRESS, DocumentOfficeType.DRAW -> {
            require(values[5] == values[1] && values.size == 6) { "演示或绘图页数与 part 不一致" }
            values[5].toInt()
        }
    }
    val pages = (6 until values.size step 4).map { index ->
        val x = values[index]; val y = values[index + 1]; val width = values[index + 2]; val height = values[index + 3]
        // 页框由 root frame 布局产生，而 getDocumentSize 在其外再加 2*DOCUMENTBORDER，
        // 所以真实页框必然落在画布内。只检查 Int 溢出会放过整页尺寸异常的元数据。
        require(x in 0..Int.MAX_VALUE.toLong() && y in 0..Int.MAX_VALUE.toLong() &&
            width in 1..Int.MAX_VALUE.toLong() && height in 1..Int.MAX_VALUE.toLong() &&
            x + width <= values[3] && y + height <= values[4]) { "原生办公页框超出文档画布" }
        DocumentOfficePageRectangle(x.toInt(), y.toInt(), width.toInt(), height.toInt())
    }
    return DocumentOfficeGeometry(DocumentOfficeDescriptor(type, values[1].toInt(), pageCount, emptySet()),
        values[2].toInt(), values[3].toInt(), values[4].toInt(), pages)
}

internal fun documentOfficeUtf8Path(path: String): ByteArray {
    require(path.startsWith('/') && '\u0000' !in path) { "原生办公路径必须为绝对路径" }
    val bytes = path.toByteArray(Charsets.UTF_8)
    require(bytes.size in 1..4095) { "原生办公路径超过长度限制" }
    // String.toByteArray 会把孤立代理字符替换为问号；显式往返检查，不能访问另一个同名文件。
    val decoded = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    require(decoded == path) { "原生办公路径包含不完整的 Unicode 字符" }
    require(path.drop(1).split('/').none { it.isEmpty() || it == "." || it == ".." }) { "原生办公路径没有规范化" }
    return bytes
}

/** 在初始化成功的 OfficeThread 上创建；正文/代际/保存事务仍由 Engine 和 Files 持有。 */
internal class DocumentOfficeNativeBackend(private val native: DocumentOfficeNativePort) : DocumentOfficeEngineBackend {
    private val thread = Thread.currentThread()
    private var lastRevision = native.revisionNative().also { require(it >= 0) { "原生办公失效计数无效" } }
    private var acquired = false
    private var ready = false
    private var format: DocumentOfficeFormat? = null
    private var invalidate: (() -> Unit)? = null
    private var lastInteraction: DocumentOfficeInteraction? = null

    private fun checkThread() { check(Thread.currentThread() === thread) { "原生办公调用离开专用线程" } }
    private fun checkReady() { checkThread(); check(ready && acquired) { "原生办公文档尚未就绪" } }
    private fun syncRevision(): Long {
        checkThread()
        val revision = native.revisionNative()
        check(revision >= lastRevision) { "原生办公失效计数倒退" }
        if (revision != lastRevision) {
            lastRevision = revision
            invalidate?.invoke()
        }
        return revision
    }
    private fun nativeType(value: DocumentOfficeFormat) = when (value) {
        DocumentOfficeFormat.DOCX -> 0
        DocumentOfficeFormat.XLSX -> 1
        DocumentOfficeFormat.PPTX -> 2
    }
    private fun capabilities(value: DocumentOfficeDescriptor) = value.copy(canCommitText = value.type == DocumentOfficeType.WRITER,
        canSelectText = value.type == DocumentOfficeType.WRITER, commands =
        if (value.type == DocumentOfficeType.WRITER) DocumentOfficeInvocation.writerCommands else emptySet())

    private fun descriptor(values: LongArray, expected: DocumentOfficeFormat): DocumentOfficeDescriptor =
        capabilities(decodeDocumentOfficeGeometry(values).descriptor).also { check(it.type == expected.type) { "原生办公格式与来源不一致" } }

    override suspend fun open(source: DocumentOfficeSource, onTilesInvalidated: () -> Unit): DocumentOfficeDescriptor {
        checkThread()
        check(!acquired) { "原生办公资源尚未关闭" }
        source.validate()
        val expected = DocumentOfficeFormat.forKind(source.kind)
        val path = documentOfficeUtf8Path(source.path)
        syncRevision()
        invalidate = onTilesInvalidated
        format = expected
        acquired = true
        ready = false
        lastInteraction = null
        // 一旦提交 native open，失败也可能已持有工作副本；仅真实 close 成功后释放 acquired。
        return descriptor(native.openNative(path, nativeType(expected)), expected).also {
            syncRevision()
            ready = true
        }
    }

    override suspend fun describe(): DocumentOfficeDescriptor {
        return geometry().descriptor
    }

    override suspend fun interaction(): DocumentOfficeInteraction {
        checkReady()
        return decodeDocumentOfficeInteraction(native.interactionNative()).also { next ->
            lastInteraction?.let { previous ->
                check(next.viewId == previous.viewId && next.revision >= previous.revision &&
                    (next.revision != previous.revision || next == previous)) { "办公选区身份或修订不一致" }
            }
            lastInteraction = next
        }
    }

    override suspend fun selectText(edge: DocumentOfficeSelectionEdge, x: Int, y: Int) {
        checkReady()
        require(format == DocumentOfficeFormat.DOCX) { "此格式尚未开放文字选择" }
        val revision = lastRevision
        check(syncRevision() == revision) { "文字选择前页面已失效" }
        val geometry = geometry()
        check(syncRevision() == revision) { "文字选择前页面已失效" }
        require(x in 0 until geometry.widthTwips && y in 0 until geometry.heightTwips) { "选择位置超出文档" }
        native.selectTextNative(edge.nativeValue, x, y)
        syncRevision()
    }

    override suspend fun geometry(): DocumentOfficeGeometry {
        checkReady()
        syncRevision()
        return decodeDocumentOfficeGeometry(native.describeNative()).let { geometry ->
            geometry.copy(descriptor = capabilities(geometry.descriptor))
        }.let { geometry ->
            if (geometry.descriptor.type == DocumentOfficeType.WRITER) geometry else {
                val names = native.partNamesNative()
                require(names.size == geometry.descriptor.partCount && names.sumOf { it.size.toLong() } <= 1024 * 1024) {
                    "原生办公名称数量或总长度无效"
                }
                geometry.copy(partNames = names.map { bytes ->
                    require(bytes.size <= 4096) { "原生办公名称超出长度限制" }
                    Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
                })
            }
        }.let { geometry ->
            if (geometry.descriptor.type == DocumentOfficeType.CALC)
                geometry.copy(sheet = decodeDocumentSheetGeometry(native.sheetGeometryNative(), geometry.currentPart))
            else geometry
        }.also {
            check(it.descriptor.type == requireNotNull(format).type) { "原生办公格式与来源不一致" }
            syncRevision()
        }
    }

    override suspend fun setPart(part: Int): DocumentOfficeGeometry {
        checkReady()
        require(format != DocumentOfficeFormat.DOCX) { "Writer 使用单一坐标系，不支持按页切换 part" }
        val geometry = decodeDocumentOfficeGeometry(native.setPartNative(part))
        syncRevision()
        check(geometry.descriptor.type == requireNotNull(format).type) { "原生办公格式与来源不一致" }
        check(geometry.currentPart == part) { "原生办公引擎未切换到请求的 part" }
        return geometry
    }

    override suspend fun pollInvalidations() { checkReady(); syncRevision() }

    override suspend fun renderTile(request: DocumentOfficeTileRequest): DocumentOfficeTile {
        checkReady(); request.validate()
        val before = syncRevision()
        val metadata = longArrayOf(-1, -1)
        val pixels = native.paintNative(request.part, request.leftTwips, request.topTwips, request.widthTwips,
            request.heightTwips, request.pixelWidth, request.pixelHeight, metadata)
        val after = syncRevision()
        check(metadata[1] in before..after) { "原生办公瓦片失效修订无效" }
        val pixelFormat = when (metadata[0]) {
            0L -> DocumentOfficePixelFormat.RGBA8888
            1L -> DocumentOfficePixelFormat.BGRA8888
            else -> error("原生办公像素格式无效")
        }
        // syncRevision 已在返回前推进 Engine 修订，宿主会丢弃绘制途中失效的旧瓦片。
        return DocumentOfficeTile(request, pixels, pixelFormat)
    }

    override suspend fun save(request: DocumentOfficeWriteRequest): DocumentOfficeSaveResult {
        checkReady()
        require(request.format == format) { "原生办公保存格式不一致" }
        val successful = native.saveNative(documentOfficeUtf8Path(request.targetPath), request.format.extension.toByteArray(Charsets.US_ASCII))
        syncRevision()
        return if (successful) DocumentOfficeSaveResult(DocumentOfficeSaveStatus.SUCCESS)
        else DocumentOfficeSaveResult(DocumentOfficeSaveStatus.FAILED, "原生办公引擎未完成保存")
    }

    override suspend fun inspectSavedDocument(path: String, format: DocumentOfficeFormat): DocumentOfficeDescriptor {
        checkReady()
        require(format == this.format) { "原生办公回读格式不一致" }
        return descriptor(native.inspectNative(documentOfficeUtf8Path(path), nativeType(format)), format).also { syncRevision() }
    }

    override suspend fun execute(command: DocumentOfficeCommand): DocumentOfficeCommandResult {
        checkReady()
        require(format == DocumentOfficeFormat.DOCX) { "此格式尚未开放编辑命令" }
        val invocation = DocumentOfficeInvocation(command)
        // 身份属于此次调用，不把同名命令、旧文档或迟到通知归给新操作。URI 参数由上游标准
        // Sfx dispatch 解析；完成回调保留完整 URI。保存和专用提前返回分支不进入此接口。
        native.postCommandNative(invocation.uri.toByteArray(Charsets.US_ASCII), command.toUnoArgumentsJson().toByteArray(Charsets.UTF_8))
        return awaitCompletion(invocation)
    }

    override suspend fun commitText(text: String): DocumentOfficeCommandResult {
        checkReady()
        require(format == DocumentOfficeFormat.DOCX) { "此格式尚未开放文字提交" }
        val bytes = documentOfficeCommitBytes(text)
        val invocation = DocumentOfficeInvocation.textCommit()
        native.commitTextNative(invocation.uri.toByteArray(Charsets.US_ASCII), bytes)
        return awaitCompletion(invocation)
    }

    private suspend fun awaitCompletion(invocation: DocumentOfficeInvocation): DocumentOfficeCommandResult {
        return withTimeout(15_000) {
            var completed: DocumentOfficeCommandResult? = null
            var attempt = 0
            while (completed == null) {
                val results = native.takeCommandResultsNative()
                require(results.size <= 64 && results.sumOf { it.size.toLong() } <= 262144) { "办公完成通知超出预算" }
                for (payload in results) {
                    val result = invocation.accept(payload) ?: continue
                    check(completed == null) { "办公命令收到重复完成通知，结果需确认" }
                    completed = result
                }
                syncRevision()
                if (completed == null) {
                    // 自适应极速退避：击键与短命令 2ms 内即确认，长操作回退到 15ms 不占 CPU。
                    val waitMs = when {
                        attempt < 6 -> 2L
                        attempt < 16 -> 5L
                        else -> 15L
                    }
                    attempt++
                    delay(waitMs)
                }
            }
            // 超时只产生未知结果，由 Engine 停止后续写入；轮询时长从不作为成功依据。
            requireNotNull(completed)
        }
    }

    override suspend fun close() {
        checkThread()
        if (!acquired) return
        ready = false
        native.closeNative()
        acquired = false
        invalidate = null
        format = null
        lastInteraction = null
        syncRevision()
    }
}
