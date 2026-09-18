package com.ai.assistance.operit.ui.features.documents

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 原生 Writer/Calc/Impress 后端的唯一宿主边界。
 *
 * 这里不加载 native library，也不把 LOK 类型泄漏到 Compose。后续 JNI bridge 只需实现
 * [DocumentOfficeEngineBackend]；代际、串行调用、瓦片预算和保存结果语义由本类统一持有。
 * 这样旧文档的 callback 即使晚到，也不能覆盖当前文档或让未知写入结果被重放。
 */
internal class DocumentOfficeEngine(
    private val backend: DocumentOfficeEngineBackend,
    private val scope: CoroutineScope,
    // 生产宿主必须传入专用 OfficeThread dispatcher；Mutex 只保证串行，不能保证线程亲和性。
    private val officeDispatcher: CoroutineDispatcher,
    private val files: DocumentOfficeFiles,
) {
    private val stateLock = Any()
    private val operationLane = Mutex()
    private var operationJob: Job? = null
    private var nextGeneration = 0L
    // 只在 OfficeThread 串行通道访问，必须等真实 backend.close 返回才能释放。
    private var workingCopy: DocumentOfficeWorkingCopy? = null
    private val _state = MutableStateFlow(DocumentOfficeEngineState())
    val state: StateFlow<DocumentOfficeEngineState> = _state.asStateFlow()

    // 先登记惰性任务，退出状态锁后才启动。即时 dispatcher 下也不能持锁等待 native 的跨线程回调。
    fun open(source: DocumentOfficeSource): Job = synchronized(stateLock) {
        require(source.path.isAbsolutePath()) { "办公引擎只接受绝对路径副本" }
        val generation = beginGeneration(DocumentOfficeEngineStatus.LOADING, source)
        operationJob?.cancel()
        scope.launch(start = CoroutineStart.LAZY) {
            try {
                val caller = currentCoroutineContext()
                val descriptor = onOfficeLane {
                    checkCurrent(generation, DocumentOfficeEngineStatus.LOADING)
                    backend.close()
                    workingCopy?.let(files::release)
                    workingCopy = null
                    val prepared = files.prepare(source).also { workingCopy = it }
                    caller.ensureActive()
                    backend.open(prepared.source) { invalidate(generation) }.also {
                        require(it.type == DocumentOfficeFormat.forKind(source.kind).type) { "办公引擎识别出的文件类型不一致" }
                    }.let { it.copy(commands = it.commands.toSet()) }
                }
                updateCurrent(generation) { current ->
                    // load/initializeForRendering 内也可能回调；不能把这些失效修订重置为零。
                    current.copy(status = DocumentOfficeEngineStatus.READY, descriptor = descriptor)
                }
            } catch (cancelled: CancellationException) {
                failCurrent(generation, "办公文档打开已取消")
                throw cancelled
            } catch (failure: Exception) {
                updateCurrent(generation) {
                        DocumentOfficeEngineState(
                            status = DocumentOfficeEngineStatus.FAILED,
                            generation = generation,
                            source = source,
                            error = failure.message ?: failure.javaClass.simpleName,
                        )
                }
            }
        }.also {
            operationJob = it
            it.invokeOnCompletion { failure ->
                if (failure is CancellationException) failCurrent(generation, "办公文档打开已取消")
            }
        }
    }.also { it.start() }

    suspend fun renderTile(request: DocumentOfficeTileRequest): DocumentOfficeTile? {
        val current = _state.value
        require(current.status == DocumentOfficeEngineStatus.READY) { "办公引擎尚未就绪" }
        require(request.generation == current.generation) { "瓦片属于已关闭的文档代际" }
        require(request.renderRevision == current.renderRevision) { "瓦片内容已失效" }
        request.validate()
        require(request.part < requireNotNull(current.descriptor).partCount) { "瓦片 part 越界" }
        val rendered = onOfficeLane {
            checkCurrent(request.generation, DocumentOfficeEngineStatus.READY)
            check(request.renderRevision == _state.value.renderRevision) { "排队瓦片内容已失效" }
            backend.renderTile(request).also { require(it.request == request) { "后端返回了其他瓦片" } }
        }
        return rendered.takeIf {
            val latest = _state.value
            latest.generation == request.generation && latest.renderRevision == request.renderRevision
        }
    }

    suspend fun execute(command: DocumentOfficeCommand): DocumentOfficeCommandResult? {
        val current = _state.value
        require(current.status == DocumentOfficeEngineStatus.READY) { "办公引擎尚未就绪" }
        require(command.generation == current.generation) { "命令属于已关闭的文档代际" }
        require(current.descriptor?.commands?.contains(command.name) == true) {
            "办公引擎不支持命令：${command.name}"
        }
        val frozenCommand = command.copy(arguments = command.arguments.toMap())
        frozenCommand.toUnoArgumentsJson()
        val result = onOfficeLane {
            checkCurrent(command.generation, DocumentOfficeEngineStatus.READY)
            backend.execute(frozenCommand).also {
                // 在释放串行通道前推进修订，避免排队瓦片先于调用方收到命令结果而使用旧内容。
                if (it.changed) invalidate(command.generation)
            }
        }
        return result.takeIf { isCurrent(command.generation) }
    }

    suspend fun save(request: DocumentOfficeSaveRequest): DocumentOfficeSaveResult {
        val caller = currentCoroutineContext()
        synchronized(stateLock) {
            checkCurrent(request.generation, DocumentOfficeEngineStatus.READY)
            require(request.format.kind == _state.value.source?.kind) { "办公保存格式与当前文档不一致" }
            _state.value = _state.value.copy(status = DocumentOfficeEngineStatus.SAVING, saveResult = null)
        }
        var submitted = false
        return try {
            val result = onOfficeLane {
                checkCurrent(request.generation, DocumentOfficeEngineStatus.SAVING)
                val source = requireNotNull(_state.value.source)
                val expected = backend.describe().let { it.copy(commands = it.commands.toSet()) }
                require(expected.type == request.format.type) { "办公引擎当前类型发生变化" }
                caller.ensureActive()
                checkCurrent(request.generation, DocumentOfficeEngineStatus.SAVING)
                val attempt = files.begin(source, request.generation, request.format)
                caller.ensureActive()
                checkCurrent(request.generation, DocumentOfficeEngineStatus.SAVING)
                submitted = true
                val written = backend.save(DocumentOfficeWriteRequest(request.generation, attempt.candidatePath, request.format))
                if (written.status != DocumentOfficeSaveStatus.SUCCESS) written.copy(output = null)
                else {
                    caller.ensureActive()
                    val sealed = files.seal(attempt)
                    val inspected = backend.inspectSavedDocument(sealed.path, request.format)
                    check(inspected.type == expected.type && inspected.partCount == expected.partCount &&
                        (expected.pageCount == null || inspected.pageCount == expected.pageCount)) {
                        "办公输出回读的类型、part 或页数与保存前不一致"
                    }
                    caller.ensureActive()
                    val output = files.complete(sealed, inspected)
                    updateCurrent(request.generation) { it.copy(descriptor = expected) }
                    DocumentOfficeSaveResult(DocumentOfficeSaveStatus.SUCCESS, output = output)
                }
            }
            updateCurrent(request.generation) { current ->
                    current.copy(
                        status =
                            if (result.status == DocumentOfficeSaveStatus.SUCCESS) {
                                DocumentOfficeEngineStatus.READY
                            } else {
                                DocumentOfficeEngineStatus.FAILED
                            },
                        error = result.message,
                        saveResult = result,
                    )
            }
            result
        } catch (cancelled: CancellationException) {
            // 取消只能撤销排队。进入 native 后可能已经写盘，必须保留 UNKNOWN 并阻止重放。
            updateCurrent(request.generation) {
                if (submitted) it.copy(
                    status = DocumentOfficeEngineStatus.FAILED,
                    error = "办公文档保存结果未知",
                    saveResult = DocumentOfficeSaveResult(DocumentOfficeSaveStatus.UNKNOWN, "办公文档保存结果未知"),
                ) else it.copy(status = DocumentOfficeEngineStatus.READY)
            }
            throw cancelled
        } catch (failure: Exception) {
            val result =
                DocumentOfficeSaveResult(
                    status = if (submitted) DocumentOfficeSaveStatus.UNKNOWN else DocumentOfficeSaveStatus.FAILED,
                    message = failure.message ?: if (submitted) "办公文档保存结果未知" else "办公保存准备失败",
                )
            updateCurrent(request.generation) {
                it.copy(status = DocumentOfficeEngineStatus.FAILED, error = result.message, saveResult = result)
            }
            result
        }
    }

    fun close(): Job = synchronized(stateLock) {
        val generation = beginGeneration(DocumentOfficeEngineStatus.CLOSING, _state.value.source)
        operationJob?.cancel()
        scope.launch(start = CoroutineStart.LAZY) {
            try {
                onOfficeLane {
                    checkCurrent(generation, DocumentOfficeEngineStatus.CLOSING)
                    backend.close()
                    workingCopy?.let(files::release)
                    workingCopy = null
                }
                updateCurrent(generation) {
                    DocumentOfficeEngineState(status = DocumentOfficeEngineStatus.CLOSED, generation = generation)
                }
            } catch (cancelled: CancellationException) {
                failCurrent(generation, "办公引擎关闭已取消")
                throw cancelled
            } catch (failure: Exception) {
                failCurrent(generation, failure.message ?: "办公引擎关闭失败")
            }
        }.also {
            operationJob = it
            it.invokeOnCompletion { failure ->
                if (failure is CancellationException) failCurrent(generation, "办公引擎关闭已取消")
            }
        }
    }.also { it.start() }

    private fun beginGeneration(status: DocumentOfficeEngineStatus, source: DocumentOfficeSource?): Long {
        val generation = ++nextGeneration
        _state.value = DocumentOfficeEngineState(status = status, generation = generation, source = source)
        return generation
    }

    private fun isCurrent(generation: Long): Boolean = _state.value.generation == generation

    private fun invalidate(generation: Long) = updateCurrent(generation) {
        when (it.status) {
            DocumentOfficeEngineStatus.LOADING, DocumentOfficeEngineStatus.READY, DocumentOfficeEngineStatus.SAVING ->
                it.copy(renderRevision = it.renderRevision + 1)
            else -> it
        }
    }

    private fun checkCurrent(generation: Long, status: DocumentOfficeEngineStatus) {
        val current = _state.value
        check(current.generation == generation && current.status == status) { "办公会话或操作状态已改变" }
    }

    private fun updateCurrent(generation: Long, update: (DocumentOfficeEngineState) -> DocumentOfficeEngineState) {
        synchronized(stateLock) {
            if (isCurrent(generation)) _state.value = update(_state.value)
        }
    }

    private fun failCurrent(generation: Long, message: String) = updateCurrent(generation) {
        it.copy(status = DocumentOfficeEngineStatus.FAILED, error = message)
    }

    private suspend fun <T> onOfficeLane(block: suspend () -> T): T = operationLane.withLock {
        currentCoroutineContext().ensureActive()
        // 已进入 JNI 的调用不可通过协程取消来证明终止。锁必须持有到真实调用返回，之后才能 destroy/load。
        val result = withContext(officeDispatcher + NonCancellable) { block() }
        currentCoroutineContext().ensureActive()
        result
    }
}

internal interface DocumentOfficeEngineBackend {
    /** 回调可来自 native 线程，不得等待 OfficeThread；bridge 将当前文档瓦片失效汇聚到此入口。 */
    suspend fun open(source: DocumentOfficeSource, onTilesInvalidated: () -> Unit): DocumentOfficeDescriptor
    suspend fun renderTile(request: DocumentOfficeTileRequest): DocumentOfficeTile
    suspend fun execute(command: DocumentOfficeCommand): DocumentOfficeCommandResult
    suspend fun describe(): DocumentOfficeDescriptor
    /** 不传 TakeOwnership；只写宿主分配的候选路径，SUCCESS 仅代表 native 报告写入成功。 */
    suspend fun save(request: DocumentOfficeWriteRequest): DocumentOfficeSaveResult
    /** 用独立只读文档重新加载已密封输出并关闭，不替换活动 native 文档或执行宏/外链更新。 */
    suspend fun inspectSavedDocument(path: String, format: DocumentOfficeFormat): DocumentOfficeDescriptor
    suspend fun close()
}

internal data class DocumentOfficeSource(
    val path: String,
    val kind: DocumentKind,
    val identity: String,
    val revision: Long,
)

internal enum class DocumentOfficeEngineStatus { IDLE, LOADING, READY, SAVING, FAILED, CLOSING, CLOSED }

internal data class DocumentOfficeEngineState(
    val status: DocumentOfficeEngineStatus = DocumentOfficeEngineStatus.IDLE,
    val generation: Long = 0L,
    val source: DocumentOfficeSource? = null,
    val descriptor: DocumentOfficeDescriptor? = null,
    val error: String? = null,
    val saveResult: DocumentOfficeSaveResult? = null,
    val renderRevision: Long = 0L,
)

internal enum class DocumentOfficeType { WRITER, CALC, IMPRESS, DRAW }

internal data class DocumentOfficeDescriptor(
    val type: DocumentOfficeType,
    val partCount: Int,
    // Calc 普通网格没有已计算的纸张页数；不能用 sheet 数或一个虚构页数代替。
    val pageCount: Int?,
    val commands: Set<String>,
) {
    init {
        require(partCount >= 1) { "办公文档至少包含一个 part" }
        require(pageCount == null || pageCount >= 1) { "已知页数必须为正数" }
    }
}

internal data class DocumentOfficeTileRequest(
    val generation: Long,
    val renderRevision: Long,
    val part: Int,
    val leftTwips: Int,
    val topTwips: Int,
    val widthTwips: Int,
    val heightTwips: Int,
    val pixelWidth: Int,
    val pixelHeight: Int,
) {
    fun validate() {
        require(generation >= 0 && renderRevision >= 0) { "文档与渲染代际不能为负数" }
        require(part >= 0) { "瓦片 part 不能为负数" }
        require(leftTwips >= 0 && topTwips >= 0) { "瓦片坐标不能为负数" }
        require(widthTwips > 0 && heightTwips > 0) { "文档绘制区域必须为正数" }
        require(leftTwips.toLong() + widthTwips <= Int.MAX_VALUE && topTwips.toLong() + heightTwips <= Int.MAX_VALUE) {
            "文档绘制区域超出 LOK 坐标范围"
        }
        require(pixelWidth in 1..DocumentOfficeEngineLimits.maxTileDimension)
        require(pixelHeight in 1..DocumentOfficeEngineLimits.maxTileDimension)
        require(pixelWidth.toLong() * pixelHeight <= DocumentOfficeEngineLimits.maxTilePixels) {
            "瓦片超过像素预算"
        }
    }
}

internal data class DocumentOfficeTile(
    val request: DocumentOfficeTileRequest,
    val pixels: ByteArray,
    val pixelFormat: DocumentOfficePixelFormat,
) {
    init {
        request.validate()
        require(pixels.size.toLong() == request.pixelWidth.toLong() * request.pixelHeight * 4L) { "瓦片像素缓冲区大小不匹配" }
    }
}

internal enum class DocumentOfficePixelFormat { RGBA8888, BGRA8888 }

internal data class DocumentOfficeCommandResult(val changed: Boolean, val message: String? = null)

internal data class DocumentOfficeSaveRequest(val generation: Long, val format: DocumentOfficeFormat)
internal data class DocumentOfficeWriteRequest(val generation: Long, val targetPath: String, val format: DocumentOfficeFormat)

internal enum class DocumentOfficeSaveStatus { SUCCESS, FAILED, UNKNOWN }

internal data class DocumentOfficeSaveResult(val status: DocumentOfficeSaveStatus, val message: String? = null,
    val output: DocumentOfficeExport? = null)

internal object DocumentOfficeEngineLimits {
    const val maxTileDimension = 2048
    const val maxTilePixels = 2048L * 2048L
}

private fun String.isAbsolutePath(): Boolean =
    isNotBlank() && '\u0000' !in this && (startsWith('/') || matches(Regex("^[A-Za-z]:[\\\\/].*")))
