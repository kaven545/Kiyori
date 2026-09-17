package com.ai.assistance.operit.ui.features.documents

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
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
) {
    private val stateLock = Any()
    private val operationLane = Mutex()
    private var operationJob: Job? = null
    private var nextGeneration = 0L
    private val _state = MutableStateFlow(DocumentOfficeEngineState())
    val state: StateFlow<DocumentOfficeEngineState> = _state.asStateFlow()

    fun open(source: DocumentOfficeSource): Job = synchronized(stateLock) {
        require(source.path.isAbsolutePath()) { "办公引擎只接受绝对路径副本" }
        val generation = beginGeneration(DocumentOfficeEngineStatus.LOADING, source)
        operationJob?.cancel()
        scope.launch {
            try {
                val descriptor = onOfficeLane {
                    checkCurrent(generation, DocumentOfficeEngineStatus.LOADING)
                    backend.close()
                    backend.open(source).let { it.copy(commands = it.commands.toSet()) }
                }
                updateCurrent(generation) {
                        DocumentOfficeEngineState(
                            status = DocumentOfficeEngineStatus.READY,
                            generation = generation,
                            source = source,
                            descriptor = descriptor,
                        )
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
    }

    suspend fun renderTile(request: DocumentOfficeTileRequest): DocumentOfficeTile? {
        val current = _state.value
        require(current.status == DocumentOfficeEngineStatus.READY) { "办公引擎尚未就绪" }
        require(request.generation == current.generation) { "瓦片属于已关闭的文档代际" }
        request.validate()
        require(request.part < requireNotNull(current.descriptor).partCount) { "瓦片 part 越界" }
        val rendered = onOfficeLane {
            checkCurrent(request.generation, DocumentOfficeEngineStatus.READY)
            backend.renderTile(request).also { require(it.request == request) { "后端返回了其他瓦片" } }
        }
        return rendered.takeIf { isCurrent(request.generation) }
    }

    suspend fun execute(command: DocumentOfficeCommand): DocumentOfficeCommandResult? {
        val current = _state.value
        require(current.status == DocumentOfficeEngineStatus.READY) { "办公引擎尚未就绪" }
        require(command.generation == current.generation) { "命令属于已关闭的文档代际" }
        require(current.descriptor?.commands?.contains(command.name) == true) {
            "办公引擎不支持命令：${command.name}"
        }
        val frozenCommand = command.copy(arguments = command.arguments.toMap())
        val result = onOfficeLane {
            checkCurrent(command.generation, DocumentOfficeEngineStatus.READY)
            backend.execute(frozenCommand)
        }
        return result.takeIf { isCurrent(command.generation) }
    }

    suspend fun save(request: DocumentOfficeSaveRequest): DocumentOfficeSaveResult {
        require(request.targetPath.isAbsolutePath()) { "办公引擎保存目标必须是绝对路径" }
        require(request.format.isNotBlank()) { "保存格式不能为空" }
        synchronized(stateLock) {
            checkCurrent(request.generation, DocumentOfficeEngineStatus.READY)
            require(request.targetPath != _state.value.source?.path) { "办公引擎只能另存临时输出" }
            _state.value = _state.value.copy(status = DocumentOfficeEngineStatus.SAVING, saveResult = null)
        }
        var submitted = false
        return try {
            val result = onOfficeLane {
                checkCurrent(request.generation, DocumentOfficeEngineStatus.SAVING)
                submitted = true
                backend.save(request)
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
                    status = DocumentOfficeSaveStatus.UNKNOWN,
                    message = failure.message ?: "办公文档保存结果未知",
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
        scope.launch {
            try {
                onOfficeLane {
                    checkCurrent(generation, DocumentOfficeEngineStatus.CLOSING)
                    backend.close()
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
    }

    private fun beginGeneration(status: DocumentOfficeEngineStatus, source: DocumentOfficeSource?): Long {
        val generation = ++nextGeneration
        _state.value = DocumentOfficeEngineState(status = status, generation = generation, source = source)
        return generation
    }

    private fun isCurrent(generation: Long): Boolean = _state.value.generation == generation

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
    suspend fun open(source: DocumentOfficeSource): DocumentOfficeDescriptor
    suspend fun renderTile(request: DocumentOfficeTileRequest): DocumentOfficeTile
    suspend fun execute(command: DocumentOfficeCommand): DocumentOfficeCommandResult
    suspend fun save(request: DocumentOfficeSaveRequest): DocumentOfficeSaveResult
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
)

internal data class DocumentOfficeDescriptor(
    val partCount: Int,
    val pageCount: Int,
    val commands: Set<String>,
) {
    init {
        require(partCount >= 1) { "办公文档至少包含一个 part" }
        require(pageCount >= 1) { "办公文档至少包含一页或一个可见区域" }
    }
}

internal data class DocumentOfficeTileRequest(
    val generation: Long,
    val part: Int,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val zoomPercent: Int,
) {
    fun validate() {
        require(part >= 0) { "瓦片 part 不能为负数" }
        require(left >= 0 && top >= 0) { "瓦片坐标不能为负数" }
        require(width in 1..DocumentOfficeEngineLimits.maxTileDimension)
        require(height in 1..DocumentOfficeEngineLimits.maxTileDimension)
        require(width.toLong() * height <= DocumentOfficeEngineLimits.maxTilePixels) {
            "瓦片超过像素预算"
        }
        require(zoomPercent in 25..400) { "缩放必须在 25% 到 400% 之间" }
    }
}

internal data class DocumentOfficeTile(
    val request: DocumentOfficeTileRequest,
    val argb8888: ByteArray,
) {
    init {
        request.validate()
        require(argb8888.size.toLong() == request.width.toLong() * request.height * 4L) { "瓦片像素缓冲区大小不匹配" }
    }
}

internal data class DocumentOfficeCommand(val generation: Long, val name: String, val arguments: Map<String, String> = emptyMap())

internal data class DocumentOfficeCommandResult(val changed: Boolean, val message: String? = null)

internal data class DocumentOfficeSaveRequest(val generation: Long, val targetPath: String, val format: String)

internal enum class DocumentOfficeSaveStatus { SUCCESS, FAILED, UNKNOWN }

internal data class DocumentOfficeSaveResult(val status: DocumentOfficeSaveStatus, val message: String? = null)

internal object DocumentOfficeEngineLimits {
    const val maxTileDimension = 2048
    const val maxTilePixels = 2048L * 2048L
}

private fun String.isAbsolutePath(): Boolean =
    isNotBlank() && '\u0000' !in this && (startsWith('/') || matches(Regex("^[A-Za-z]:[\\\\/].*")))
