package com.kiyori.feature.documents

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
    private var queryingGeometry = false
    private var pendingInvalidation = false
    private val operationLane = Mutex()
    private var operationJob: Job? = null
    private var nextGeneration = 0L
    private enum class EditOutcome { COMPLETED, NOT_APPLIED, UNKNOWN }
    private class EditAdmission(val generation: Long) {
        val completion = CompletableDeferred<EditOutcome>()
    }
    // 包含尚未真正返回的旧代际操作，不能在切换时清空而绕过预算。
    private val pendingEdits = LinkedHashSet<EditAdmission>()
    private class SaveNotStarted : IllegalStateException("先前排队的编辑已取消，保存未开始，请确认内容后重新保存")
    // 只在 OfficeThread 串行通道访问，必须等真实 backend.close 返回才能释放。
    private var workingCopy: DocumentOfficeWorkingCopy? = null
    private val _state = MutableStateFlow(DocumentOfficeEngineState())
    val state: StateFlow<DocumentOfficeEngineState> = _state.asStateFlow()

    // 先登记惰性任务，退出状态锁后才启动。即时 dispatcher 下也不能持锁等待 native 的跨线程回调。
    fun open(source: DocumentOfficeSource): Job = synchronized(stateLock) {
        source.validate()
        val generation = beginGeneration(DocumentOfficeEngineStatus.LOADING, source)
        operationJob?.cancel()
        scope.launch(start = CoroutineStart.LAZY) {
            try {
                val caller = currentCoroutineContext()
                val descriptor = onOfficeLane {
                    checkCurrent(generation, DocumentOfficeEngineStatus.LOADING)
                    val prepared = files.prepare(source)
                    var transferred = false
                    try {
                        // 损坏输入不能提前销毁仍由 native 持有的旧文档；准备副本期间也可能切换代际。
                        caller.ensureActive()
                        checkCurrent(generation, DocumentOfficeEngineStatus.LOADING)
                        backend.close()
                        workingCopy?.let(files::release)
                        workingCopy = null
                        caller.ensureActive()
                        checkCurrent(generation, DocumentOfficeEngineStatus.LOADING)
                        workingCopy = prepared
                        transferred = true
                        // load 抛错也可能已持有文件句柄，转交后必须等待下一次真实 close 才释放。
                        backend.open(prepared.source) { invalidate(generation) }.also {
                            require(it.type == DocumentOfficeFormat.forKind(source.kind).type) { "办公引擎识别出的文件类型不一致" }
                        }.let { it.copy(commands = it.commands.toSet()) }
                    } catch (failure: Exception) {
                        if (!transferred) {
                            try { files.release(prepared) } catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
                        }
                        throw failure
                    }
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
            latest.status == DocumentOfficeEngineStatus.READY && latest.generation == request.generation &&
                latest.renderRevision == request.renderRevision
        }
    }

    /**
     * UI 只消费本 owner 发布的同修订几何。查询也可能触发布局失效；这种结果不能贴上较新的
     * 修订号发布，否则新瓦片会按旧画布裁剪。返回 null 时由下一次可见视口更新重新查询。
     */
    suspend fun refreshView(generation: Long): DocumentOfficeView? = onOfficeLane {
        checkCurrent(generation, DocumentOfficeEngineStatus.READY)
        val source = requireNotNull(_state.value.source)
        synchronized(stateLock) { queryingGeometry = true }
        try {
            backend.pollInvalidations()
            val revision = _state.value.renderRevision
            val geometry = backend.geometry().let {
                it.copy(descriptor = it.descriptor.copy(commands = it.descriptor.commands.toSet()), pages = it.pages.toList(), partNames = it.partNames.toList())
            }
            require(geometry.descriptor.type == DocumentOfficeFormat.forKind(source.kind).type) { "办公页面类型与来源不一致" }
            val interaction = if (geometry.descriptor.canSelectText) backend.interaction() else null
            synchronized(stateLock) {
                val current = _state.value
                if (current.generation != generation || current.status != DocumentOfficeEngineStatus.READY ||
                    current.renderRevision != revision) null
                else DocumentOfficeView(generation, revision, geometry).also {
                    pendingInvalidation = false
                    _state.value = current.copy(descriptor = geometry.descriptor, view = it, interaction = interaction)
                }
            }
        } catch (failure: Exception) {
            failCurrent(generation, "办公页面几何同步失败，已停止渲染")
            throw failure
        } finally {
            synchronized(stateLock) { queryingGeometry = false }
        }
    }

    /** Calc/Impress part 切换与几何读取必须属于同一 native 操作和渲染修订。 */
    suspend fun setPart(generation: Long, part: Int): DocumentOfficeView? = onOfficeLane {
        checkCurrent(generation, DocumentOfficeEngineStatus.READY)
        val descriptor = requireNotNull(_state.value.descriptor)
        require(descriptor.type != DocumentOfficeType.WRITER) { "Writer 页码不是可切换的 part" }
        require(part in 0 until descriptor.partCount) { "办公 part 越界" }
        synchronized(stateLock) { queryingGeometry = true }
        try {
            // 即使上游不发失效回调，也要在操作之前废弃视图和排队旧瓦片。
            invalidate(generation)
            backend.setPart(part)
            backend.pollInvalidations()
            val revision = _state.value.renderRevision
            val geometry = backend.geometry().let {
                it.copy(descriptor = it.descriptor.copy(commands = it.descriptor.commands.toSet()), pages = it.pages.toList(), partNames = it.partNames.toList())
            }
            check(geometry.descriptor.type == descriptor.type && geometry.currentPart == part) {
                "办公引擎未切换到请求的 part"
            }
            synchronized(stateLock) {
                val current = _state.value
                if (current.generation != generation || current.status != DocumentOfficeEngineStatus.READY ||
                    current.renderRevision != revision) null
                else DocumentOfficeView(generation, revision, geometry).also {
                    pendingInvalidation = false
                    _state.value = current.copy(descriptor = geometry.descriptor, view = it)
                }
            }
        } catch (failure: Exception) {
            failCurrent(generation, "办公 part 切换失败，已停止渲染")
            throw failure
        } finally {
            synchronized(stateLock) { queryingGeometry = false }
        }
    }

    /** 可见视口主动刷新 native 失效；复用同一通道，不让独立定时器在 close/save 期间访问文档。 */
    suspend fun pollInvalidations(generation: Long): Long? {
        onOfficeLane {
            checkCurrent(generation, DocumentOfficeEngineStatus.READY)
            try {
                backend.pollInvalidations()
                if (_state.value.descriptor?.canSelectText == true) {
                    val revision = _state.value.renderRevision
                    val interaction = backend.interaction()
                    updateCurrent(generation) { current ->
                        if (current.renderRevision == revision && current.view != null) current.copy(interaction = interaction) else current
                    }
                }
            } catch (failure: Exception) {
                // 同步失效计数失败后无法再证明瓦片新鲜度，继续绘制会把陈旧内容当作当前内容发布。
                failCurrent(generation, "办公失效同步失败，已停止渲染")
                throw failure
            }
        }
        val current = _state.value
        return current.renderRevision.takeIf { current.generation == generation && current.status == DocumentOfficeEngineStatus.READY }
    }

    suspend fun execute(command: DocumentOfficeCommand): DocumentOfficeCommandResult? {
        val frozenCommand = command.copy(arguments = command.arguments.toMap())
        frozenCommand.toUnoArgumentsJson()
        return edit(command.generation, { current ->
            require(current.descriptor?.commands?.contains(command.name) == true) {
                "办公引擎不支持命令：${command.name}"
            }
        }) { backend.execute(frozenCommand) }
    }

    suspend fun commitText(generation: Long, text: String): DocumentOfficeCommandResult? {
        documentOfficeCommitBytes(text)
        return edit(generation, { current ->
            require(current.descriptor?.canCommitText == true) { "办公引擎不支持文字提交" }
        }) { backend.commitText(text) }
    }

    suspend fun selectText(request: DocumentOfficeSelectionRequest): DocumentOfficeCommandResult? =
        edit(request.generation, { current ->
            require(current.descriptor?.canSelectText == true) { "当前文档不支持文字选择" }
            val view = requireNotNull(current.view) { "页面正在更新，请稍后选择" }
            require(request.renderRevision == current.renderRevision && view.renderRevision == request.renderRevision) { "选择位置来自已失效的页面" }
            require(request.x in 0 until view.geometry.widthTwips && request.y in 0 until view.geometry.heightTwips) { "选择位置超出文档" }
        }) {
            backend.selectText(request.edge, request.x, request.y)
            val interaction = backend.interaction()
            updateCurrent(request.generation) { it.copy(interaction = interaction) }
            DocumentOfficeCommandResult(changed = false)
        }

    /** 文字、格式与撤销复用同一准入队列；保存不能越过尚未确认的文字提交。 */
    private suspend fun edit(generation: Long, validate: (DocumentOfficeEngineState) -> Unit,
        action: suspend () -> DocumentOfficeCommandResult): DocumentOfficeCommandResult? {
        val (admission, predecessors) = synchronized(stateLock) {
            val current = _state.value
            require(current.status == DocumentOfficeEngineStatus.READY) { "办公引擎尚未就绪" }
            require(generation == current.generation) { "命令属于已关闭的文档代际" }
            validate(current)
            check(pendingEdits.size < DocumentOfficeEngineLimits.maxPendingEdits) { "办公编辑队列已满，请等待当前操作完成" }
            val earlier = pendingEdits.filter { it.generation == generation }.map { it.completion }
            EditAdmission(generation).also {
                pendingEdits.add(it)
                _state.value = current.copy(pendingEditCount = pendingEdits.count { entry -> entry.generation == generation })
            } to earlier
        }
        var outcome = EditOutcome.NOT_APPLIED
        try {
            // 等待所有较早凭据，而非只等上一条；中间编辑取消也不能让后继越过仍在执行的编辑。
            for (previous in predecessors) check(previous.await() != EditOutcome.UNKNOWN) { "先前办公编辑结果未知" }
            val caller = currentCoroutineContext()
            val result = onOfficeLane {
                caller.ensureActive()
                synchronized(stateLock) {
                    val current = _state.value
                    check(current.generation == admission.generation && admission in pendingEdits &&
                        (current.status == DocumentOfficeEngineStatus.READY || current.status == DocumentOfficeEngineStatus.SAVING)) {
                        "办公会话或操作状态已改变"
                    }
                    // 排队期间内容可能已经改变；特别是选区坐标不能作用于新一轮画布。
                    validate(current)
                }
                outcome = EditOutcome.UNKNOWN
                try {
                    action().also {
                        // native 返回即已有确定结果；随后调用方取消不能把已执行命令当成未提交。
                        outcome = EditOutcome.COMPLETED
                        if (it.changed || it.viewChanged) updateCurrent(generation) { current ->
                            current.copy(contentRevision = if (it.changed) Math.addExact(current.contentRevision, 1L) else current.contentRevision,
                                renderRevision = current.renderRevision + 1, view = null, interaction = null)
                        }
                    }
                } catch (failure: Exception) {
                    updateCurrent(generation) { it.copy(editOutcomeUnknown = true) }
                    failCurrent(generation, "办公编辑结果未知，已停止后续操作")
                    throw failure
                }
            }
            return result.takeIf { isCurrent(generation) }
        } finally {
            synchronized(stateLock) {
                pendingEdits.remove(admission)
                updateCurrent(generation) { it.copy(pendingEditCount = pendingEdits.count { entry -> entry.generation == generation }) }
            }
            admission.completion.complete(outcome)
        }
    }

    suspend fun save(request: DocumentOfficeSaveRequest): DocumentOfficeSaveResult {
        val caller = currentCoroutineContext()
        val precedingEdits = synchronized(stateLock) {
            checkCurrent(request.generation, DocumentOfficeEngineStatus.READY)
            require(request.format.kind == _state.value.source?.kind) { "办公保存格式与当前文档不一致" }
            _state.value = _state.value.copy(status = DocumentOfficeEngineStatus.SAVING, saveResult = null)
            pendingEdits.filter { it.generation == request.generation }.map { it.completion }
        }
        var submitted = false
        return try {
            // 不占用 native 通道等编辑，否则保存与排队编辑会互相等待。
            val outcomes = precedingEdits.map { it.await() }
            check(EditOutcome.UNKNOWN !in outcomes) { "先前办公编辑结果未知，保存未开始" }
            if (EditOutcome.NOT_APPLIED in outcomes) throw SaveNotStarted()
            val result = onOfficeLane {
                checkCurrent(request.generation, DocumentOfficeEngineStatus.SAVING)
                val source = requireNotNull(_state.value.source)
                val expected = backend.describe().let { it.copy(commands = it.commands.toSet()) }
                require(expected.type == request.format.type) { "办公引擎当前类型发生变化" }
                caller.ensureActive()
                checkCurrent(request.generation, DocumentOfficeEngineStatus.SAVING)
                // 内容修订在先行编辑真正完成后采样；瓦片失效或缩放不代表正文变化。
                val revision = _state.value.contentRevision
                check(!_state.value.editOutcomeUnknown) { "办公编辑结果未知，不能冻结保存修订" }
                val attempt = files.begin(source, request.generation, request.format, revision)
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
                    updateCurrent(request.generation) { it.copy(descriptor = expected, view = null) }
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
                        lastSealedRevision = result.output?.contentRevision ?: current.lastSealedRevision,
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
                ) else if (it.status == DocumentOfficeEngineStatus.SAVING) {
                    it.copy(status = DocumentOfficeEngineStatus.READY)
                } else it
            }
            throw cancelled
        } catch (failure: Exception) {
            val result =
                DocumentOfficeSaveResult(
                    status = if (submitted) DocumentOfficeSaveStatus.UNKNOWN else DocumentOfficeSaveStatus.FAILED,
                    message = failure.message ?: if (submitted) "办公文档保存结果未知" else "办公保存准备失败",
                )
            updateCurrent(request.generation) {
                if (failure is SaveNotStarted && it.status == DocumentOfficeEngineStatus.SAVING) {
                    it.copy(status = DocumentOfficeEngineStatus.READY, error = result.message, saveResult = result)
                } else it.copy(status = DocumentOfficeEngineStatus.FAILED, error = result.message, saveResult = result)
            }
            result
        }
    }

    /** 重验已有密封产物，不重放 native 保存，也不声称已经交付到用户位置。 */
    suspend fun verifiedExport(token: String): DocumentOfficeExport = onOfficeLane { files.verifiedExport(token) }
    suspend fun exportRecords(): List<DocumentOfficeExportRecord> = onOfficeLane { files.exportRecords() }
    suspend fun exportUsage(): DocumentOfficeExportUsage = onOfficeLane { files.exportUsage() }
    suspend fun discardExport(token: String) = onOfficeLane { files.discardExport(token) }
    suspend fun discardDeliveredExports(): List<String> = onOfficeLane { files.discardDeliveredExports() }

    /** 所有外部流必须在 transfer 内关闭并回读。已进入交付不因 UI 协程取消而并发关闭/重放。 */
    suspend fun deliverExport(token: String, target: String,
        transfer: suspend (DocumentOfficeExport) -> Unit): DocumentOfficeExport = onOfficeLane {
        val delivery = files.beginDelivery(token, target)
        transfer(delivery.output)
        files.completeDelivery(delivery)
        val output = delivery.output
        // 交付固定副本可能晚于文档切换或后续编辑；只确认它所属代际、身份与实际内容修订。
        updateCurrent(output.generation) { current ->
            if (current.source?.identity == output.identity && output.contentRevision != null)
                current.copy(lastDeliveredRevision = maxOf(current.lastDeliveredRevision ?: 0L, output.contentRevision))
            else current
        }
        delivery.output
    }

    fun close(): Job = synchronized(stateLock) {
        val retained = _state.value
        val generation = beginGeneration(DocumentOfficeEngineStatus.CLOSING, _state.value.source)
        // destroy 失败不能抹掉需要用户处理的内容/交付事实；仅真正 CLOSED 才清空。
        _state.value = _state.value.copy(contentRevision = retained.contentRevision,
            lastSealedRevision = retained.lastSealedRevision, lastDeliveredRevision = retained.lastDeliveredRevision,
            editOutcomeUnknown = retained.editOutcomeUnknown, saveResult = retained.saveResult)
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
        pendingInvalidation = false
        _state.value = DocumentOfficeEngineState(status = status, generation = generation, source = source)
        return generation
    }

    private fun isCurrent(generation: Long): Boolean = _state.value.generation == generation

    private fun invalidate(generation: Long) = updateCurrent(generation) {
        when (it.status) {
            DocumentOfficeEngineStatus.LOADING, DocumentOfficeEngineStatus.READY, DocumentOfficeEngineStatus.SAVING ->
                // 尚无同修订几何时，后续回调属于同一批失效。保留一个待刷新代际，
                // 否则光标/布局的连续通知会使几何永远追不上修订并饿死绘制。
                if (pendingInvalidation && !queryingGeometry) it else {
                    pendingInvalidation = true
                    it.copy(renderRevision = it.renderRevision + 1, view = null, interaction = null)
                }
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
        it.copy(status = DocumentOfficeEngineStatus.FAILED, error = message, view = null)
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
    suspend fun pollInvalidations()
    suspend fun execute(command: DocumentOfficeCommand): DocumentOfficeCommandResult
    suspend fun commitText(text: String): DocumentOfficeCommandResult
    suspend fun interaction(): DocumentOfficeInteraction
    suspend fun selectText(edge: DocumentOfficeSelectionEdge, x: Int, y: Int)
    suspend fun describe(): DocumentOfficeDescriptor
    /** 查询活动 part 的真实画布与页框；不能由宿主按纸张/工作表数量猜测。 */
    suspend fun geometry(): DocumentOfficeGeometry
    /** Calc/Impress 的真实工作表或幻灯片切换；Writer 必须拒绝。 */
    suspend fun setPart(part: Int): DocumentOfficeGeometry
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
) {
    fun validate() {
        require(path.isAbsolutePath()) { "办公引擎只接受绝对路径副本" }
        DocumentOfficeFormat.forKind(kind)
        require(identity.isNotBlank() && identity.length <= 4096 && revision >= 0) { "办公来源身份无效" }
    }
}

internal enum class DocumentOfficeEngineStatus { IDLE, LOADING, READY, SAVING, FAILED, CLOSING, CLOSED }

internal data class DocumentOfficeEngineState(
    val status: DocumentOfficeEngineStatus = DocumentOfficeEngineStatus.IDLE,
    val generation: Long = 0L,
    val source: DocumentOfficeSource? = null,
    val descriptor: DocumentOfficeDescriptor? = null,
    val error: String? = null,
    val saveResult: DocumentOfficeSaveResult? = null,
    val renderRevision: Long = 0L,
    val view: DocumentOfficeView? = null,
    val contentRevision: Long = 0L,
    val lastSealedRevision: Long? = null,
    val editOutcomeUnknown: Boolean = false,
    val interaction: DocumentOfficeInteraction? = null,
    val pendingEditCount: Int = 0,
    val lastDeliveredRevision: Long? = null,
)

/** 与 Engine 状态原子发布的只读投影；失效后清除，不能独立推进修订。 */
internal data class DocumentOfficeView(val generation: Long, val renderRevision: Long, val geometry: DocumentOfficeGeometry)

internal enum class DocumentOfficeType { WRITER, CALC, IMPRESS, DRAW }

internal data class DocumentOfficeDescriptor(
    val type: DocumentOfficeType,
    val partCount: Int,
    // Calc 普通网格没有已计算的纸张页数；不能用 sheet 数或一个虚构页数代替。
    val pageCount: Int?,
    val commands: Set<String>,
    val canCommitText: Boolean = false,
    val canSelectText: Boolean = false,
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

/** 正文修订与版式失效分别记录；视图命令不能制造未保存正文，但仍须刷新几何和选区。 */
internal data class DocumentOfficeCommandResult(val changed: Boolean, val message: String? = null, val viewChanged: Boolean = changed)

internal data class DocumentOfficeSaveRequest(val generation: Long, val format: DocumentOfficeFormat)
internal data class DocumentOfficeWriteRequest(val generation: Long, val targetPath: String, val format: DocumentOfficeFormat)

internal enum class DocumentOfficeSaveStatus { SUCCESS, FAILED, UNKNOWN }

internal data class DocumentOfficeSaveResult(val status: DocumentOfficeSaveStatus, val message: String? = null,
    val output: DocumentOfficeExport? = null)

internal object DocumentOfficeEngineLimits {
    const val maxPendingEdits = 64
    const val maxTileDimension = 2048
    const val maxTilePixels = 2048L * 2048L
}

private fun String.isAbsolutePath(): Boolean =
    isNotBlank() && '\u0000' !in this && (startsWith('/') || matches(Regex("^[A-Za-z]:[\\\\/].*")))
