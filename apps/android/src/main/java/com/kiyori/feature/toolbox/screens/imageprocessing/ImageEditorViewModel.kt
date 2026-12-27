package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.kiyori.data.imageprocessing.*
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.runtime.imageprocessing.RealSrOptions
import com.kiyori.runtime.imageprocessing.RealSrRunner
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class ExternalEntryMode {
    NONE,
    GALLERY_EDIT,
    ACTION_EDIT,
    SHARE_SINGLE,
    SHARE_MULTIPLE,
}

internal data class ExternalEditorRequest(
    val requestId: String = UUID.randomUUID().toString(),
    val mode: ExternalEntryMode,
    val uris: List<Uri> = emptyList(),
    val internalFilePath: String? = null,
    val displayName: String? = null,
    val callerOutputUri: Uri? = null,
    val callerOutputWritable: Boolean = false,
)

internal enum class BatchItemStatus(val title: String) {
    PENDING("待处理"),
    RUNNING("处理中"),
    DONE("已处理"),
    PUBLISHED("已导出"),
    PENDING_VERIFICATION("待核实"),
    FAILED("失败"),
    CANCELLED("已取消"),
}

internal data class BatchQueueItem(
    val id: String,
    val asset: EditorAsset,
    val status: BatchItemStatus = BatchItemStatus.PENDING,
    val targetSize: ImageSize? = null,
    val outputFile: File? = null,
    val outputBytes: Long? = null,
    val exportedToGallery: Boolean = false,
    val exportedTargetUri: String? = null,
    val error: String? = null,
)

internal data class EditorJobsState(
    val importing: Boolean = false,
    val previewRendering: Boolean = false,
    val savingDraft: Boolean = false,
    val aiRunning: Boolean = false,
    val downloadingModel: Boolean = false,
    val exporting: Boolean = false,
    val batchRunning: Boolean = false,
    val cancelling: Boolean = false,
    val stage: String = "",
    val progress: Float? = null,
    val exportingRevision: Long? = null,
) {
    val hasBlockingOperation: Boolean
        get() = importing || aiRunning || downloadingModel || exporting || batchRunning || savingDraft
}

internal data class ExportOutcomeInfo(
    val exportedRevision: Long,
    val file: File,
    val size: ImageSize,
    val format: ImageOutputFormat,
    val bytes: Long,
    val targetLabel: String,
    val returnedContentUri: Uri? = null,
    val note: String? = null,
)

internal data class HistorySnapshot(
    val label: String,
    val document: ImageEditorDocument,
)

/** 原子取色事件：携带单调序号与发起目标，彻底消除目标提前清空导致面板忽略颜色的问题（F25）。 */
internal data class EyedropperSampleEvent(
    val seq: Long,
    val target: String,
    val colorArgb: Int,
)

/** 当活动文档已打开时再多选图片，明确询问用户导入意图而非静默只打开首张（F26）。 */
internal data class PendingMultiImageImport(
    val uris: List<Uri>,
)

internal data class ImageEditorUiState(
    val sessionId: String = UUID.randomUUID().toString(),
    val document: ImageEditorDocument? = null,
    val draftDocument: ImageEditorDocument? = null,
    val activeTool: EditorToolCategory? = null,
    val selectedLayerId: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoLabel: String? = null,
    val redoLabel: String? = null,
    val previewBitmap: Bitmap? = null,
    val beforePreviewBitmap: Bitmap? = null,
    val previewHighQuality: Boolean = true,
    val previewScaleNote: String = "",
    val compareBaselineLabel: String = "导入原图",
    val histogram: ImageHistogram? = null,
    val filterThumbnails: Map<String, Bitmap> = emptyMap(),
    val recentDrafts: List<DraftSummary> = emptyList(),
    val corruptedDrafts: List<CorruptedDraftInfo> = emptyList(),
    val watermarkPresets: List<WatermarkPreset> = emptyList(),
    val modelCatalog: RealSrCatalog? = null,
    val installedModels: Set<String> = emptySet(),
    val partialModels: Set<String> = emptySet(),
    val selectedModelId: String = "models-Real-ESRGANv3-anime-x2",
    val srOptions: RealSrOptions = RealSrOptions(),
    val batchItems: List<BatchQueueItem> = emptyList(),
    val batchId: String = UUID.randomUUID().toString(),
    val batchResizeMode: ImageResizeMode = ImageResizeMode.PERCENT,
    val batchWidth: String = "",
    val batchHeight: String = "",
    val batchPercent: String = "100",
    val batchRatioLocked: Boolean = true,
    val batchWidthChanged: Boolean = true,
    val batchFormat: ImageOutputFormat = ImageOutputFormat.JPEG,
    val batchQuality: Int = 85,
    val batchWebpLossless: Boolean = false,
    val batchBackground: Int = Color.WHITE,
    val batchApplyAdjustments: Boolean = false,
    val batchApplyWatermark: Boolean = false,
    val jobs: EditorJobsState = EditorJobsState(),
    val externalRequest: ExternalEditorRequest? = null,
    val pendingExternalConflict: ExternalEditorRequest? = null,
    val pendingMultiImageImport: PendingMultiImageImport? = null,
    val pendingDraftLeaveAction: PendingDraftLeaveAction? = null,
    val lastExport: ExportOutcomeInfo? = null,
    val statusMessage: String? = null,
    val statusMessageId: Long = 0L,
    val errorMessage: String? = null,
    val errorMessageId: Long = 0L,
    val lastDraftSaveError: String? = null,
    val draftSavedRevision: Long? = null,
    val activeEyedropperTarget: String? = null,
    val sampledColorArgb: Int? = null,
    val eyedropperSample: EyedropperSampleEvent? = null,
    /** 进入编辑状态或最近一次显式保存/导出时的洁净内容哈希，用于判断文档是否有实际改动。 */
    val cleanBaselineContentHash: String? = null,
) {
    /** 当前应展示在画布上的有效文档（工具草案优先于已提交文档）。 */
    val effectiveDocument: ImageEditorDocument? get() = draftDocument ?: document
    val hasUncommittedToolDraft: Boolean get() = draftDocument != null
    /** 自打开文档、显式保存草稿或导出最新内容后是否存在实际修改（撤销回初始态也视为无修改）。 */
    val hasDocumentModifications: Boolean
        get() {
            val eff = effectiveDocument ?: return false
            if (draftDocument != null) return true
            val baseline = cleanBaselineContentHash
            if (baseline != null && eff.contentHash() == baseline) return false
            if (eff.isExportedUpToDate) return false
            return true
        }
    val hasUnsavedExportChanges: Boolean
        get() {
            val eff = effectiveDocument ?: return false
            if (!hasDocumentModifications) return false
            return !eff.isExportedUpToDate
        }
}

/**
 * Kiyori 统一图片编辑器唯一状态所有者。
 *
 * 所有入口（工具箱、旧三工具兼容路由、内置图库、外部 ACTION_EDIT / 分享）共享此文档模型、
 * 命令历史、单一渲染计划、共享坐标/存储协调与冻结导出生命周期。
 */
internal class ImageEditorViewModel(
    application: Application,
    private val initialTool: EditorToolCategory? = null,
    private val loadCatalog: () -> RealSrCatalog = { RealSrCatalog.read(application) },
    private val draftStoreOverride: ImageDraftStore? = null,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : AndroidViewModel(application) {

    private val mutable = MutableStateFlow(ImageEditorUiState(activeTool = initialTool))
    val state = mutable.asStateFlow()

    val draftStore: ImageDraftStore = draftStoreOverride ?: ImageDraftStore(
        draftsDir = KiyoriPaths.imageEditorDraftsDir(application),
        assetsDir = KiyoriPaths.imageEditorAssetsDir(application),
        presetsDir = KiyoriPaths.imageEditorPresetsDir(application),
    )

    private val sessionId: String = mutable.value.sessionId
    private val sessionCacheDir = File(KiyoriPaths.imageProcessingSessionDir(application), "s-${sessionId.take(12)}").apply { mkdirs() }
    private val shareDir = KiyoriPaths.imageProcessingShareDir(application)
    private val taskStop = AtomicBoolean(false)
    private val files = ImageFiles(application, sessionCacheDir, taskStop::get)
    private val srRunner = RealSrRunner(application, taskStop::get)

    private val undoStack = ArrayDeque<HistorySnapshot>()
    private val redoStack = ArrayDeque<HistorySnapshot>()
    private val maxHistorySteps = 50
    private val consumedRequestIds = HashSet<String>(
        savedStateHandle.get<ArrayList<String>>(KEY_CONSUMED_REQUESTS).orEmpty(),
    )

    private var previewJob: Job? = null
    private var settlePreviewJob: Job? = null
    private var filterThumbJob: Job? = null
    private var autoSaveJob: Job? = null
    private var activeTaskJob: Job? = null

    private val previewSeq = AtomicLong(0L)
    private val draftSeq = AtomicLong(0L)
    private val persistGenSeq = AtomicLong(0L)
    private val messageSeq = AtomicLong(0L)
    private val eyedropperSeq = AtomicLong(0L)

    private var lastFilterBaseHash: String? = null
    private var toolBaselineDoc: ImageEditorDocument? = null
    private var compareSourceAssetId: String? = null
    /** 每次打开均分配独立写序列。同一 ID 再次打开也不能让上次异步写入借用新的前版。 */
    private class DraftSession(
        val documentId: String,
        loaded: ImageEditorDocument?,
        rebuilt: Boolean,
    ) {
        var confirmed = loaded?.savedVersion()
        @Volatile var baseline = loaded?.takeUnless { rebuilt }
        @Volatile var originKnown = !rebuilt
        var closed = false
    }

    @Volatile private var draftSession: DraftSession? = null
    private val batchLeaseId = "batch-lease-$sessionId"
    private val undoLeaseId = "undo-lease-$sessionId"

    init {
        restoreSavedSessionIfAny()
        refreshDraftsAndPresets()
        viewModelScope.launch(Dispatchers.IO) {
            ImageFiles.cleanupExpiredShareCopies(shareDir)
        }
        if (initialTool == EditorToolCategory.UPSCALE || state.value.activeTool == EditorToolCategory.UPSCALE) {
            reloadModels()
        }
    }

    private fun restoreSavedSessionIfAny() {
        val savedBatchId = savedStateHandle.get<String>(KEY_BATCH_ID)
        val savedToolName = savedStateHandle.get<String>(KEY_ACTIVE_TOOL)
        val restoredTool = savedToolName?.let { runCatching { EditorToolCategory.valueOf(it) }.getOrNull() }
        if (restoredTool != null) {
            mutable.update { it.copy(activeTool = restoredTool) }
        }
        if (!savedBatchId.isNullOrBlank()) {
            mutable.update { it.copy(batchId = savedBatchId) }
        }

        // 恢复持久化的批量队列与中断崩溃窗口状态（F32）
        viewModelScope.launch(Dispatchers.IO) {
            val persistedQueue = draftStore.loadBatchQueue()
            if (persistedQueue != null && persistedQueue.items.isNotEmpty() && state.value.batchItems.isEmpty()) {
                val ledger = draftStore.loadBatchLedger(persistedQueue.batchId)
                val restoredItems = persistedQueue.items.map { item ->
                    val status = when {
                        item.exportedToGallery || ledger?.publishedItemIds?.contains(item.id) == true -> BatchItemStatus.PUBLISHED
                        item.uncertainPublish || ledger?.inFlightItemId == item.id || ledger?.uncertainItemIds?.contains(item.id) == true ->
                            BatchItemStatus.PENDING_VERIFICATION
                        else -> BatchItemStatus.PENDING
                    }
                    BatchQueueItem(
                        id = item.id,
                        asset = item.asset,
                        status = status,
                        exportedToGallery = status == BatchItemStatus.PUBLISHED,
                        exportedTargetUri = item.exportedTargetUri,
                        error = if (status == BatchItemStatus.PENDING_VERIFICATION) "上次写入期间中断，请核实相册/目标目录后再决定是否重新导出" else null,
                    )
                }
                mutable.update {
                    it.copy(
                        batchId = persistedQueue.batchId,
                        batchItems = restoredItems,
                    )
                }
                draftStore.acquireAssetLease(batchLeaseId, restoredItems.map { it.asset.assetId }.toSet())
            }
        }

        // 恢复因配置变更/进程重建保留的活动草稿身份（F19）
        val savedDocId = savedStateHandle.get<String>(KEY_ACTIVE_DOC_ID)
        val savedLayerId = savedStateHandle.get<String>(KEY_SELECTED_LAYER_ID)
        if (!savedDocId.isNullOrBlank()) {
            viewModelScope.launch(Dispatchers.IO) {
                val res = draftStore.loadDraft(savedDocId)
                if (res is DraftLoadResult.Success && state.value.document == null && !res.recoveredFromBackup) {
                    withContext(Dispatchers.Main) {
                        if (state.value.document == null && !state.value.jobs.hasBlockingOperation) {
                            compareSourceAssetId = res.document.baseLayer()?.assetId
                            publishNewDocument(
                                doc = res.document,
                                message = null,
                                loaded = true,
                                rebuilt = true,
                                initialSelectedLayerId = savedLayerId?.takeIf { id -> res.document.layers.any { it.id == id } },
                            )
                            emitStatus("已重新打开磁盘草稿。无法确认中断前的基线，请先手动保存再继续自动保存。")
                        }
                    }
                }
            }
        }
    }

    private fun syncSavedState() {
        val st = state.value
        savedStateHandle[KEY_ACTIVE_DOC_ID] = st.document?.documentId
        savedStateHandle[KEY_ACTIVE_TOOL] = st.activeTool?.name
        savedStateHandle[KEY_SELECTED_LAYER_ID] = st.selectedLayerId
        savedStateHandle[KEY_BATCH_ID] = st.batchId
        savedStateHandle[KEY_CONSUMED_REQUESTS] = ArrayList(consumedRequestIds)
    }

    private fun nextPersistGen(): Long = persistGenSeq.incrementAndGet()

    private fun syncPersistGen(doc: ImageEditorDocument) {
        while (true) {
            val cur = persistGenSeq.get()
            if (doc.persistGeneration <= cur) break
            if (persistGenSeq.compareAndSet(cur, doc.persistGeneration)) break
        }
    }

    private fun stampPersistGen(doc: ImageEditorDocument): ImageEditorDocument =
        doc.copy(persistGeneration = nextPersistGen(), updatedAtMs = System.currentTimeMillis())

    private fun emitStatus(message: String) {
        val id = messageSeq.incrementAndGet()
        mutable.update { it.copy(statusMessage = message, statusMessageId = id) }
    }

    private fun emitError(message: String) {
        val id = messageSeq.incrementAndGet()
        mutable.update { it.copy(errorMessage = message, errorMessageId = id) }
    }

    fun dismissStatusMessage(id: Long) {
        mutable.update { if (it.statusMessageId == id) it.copy(statusMessage = null) else it }
    }

    fun dismissErrorMessage(id: Long) {
        mutable.update { if (it.errorMessageId == id) it.copy(errorMessage = null) else it }
    }

    fun clearMessages() {
        mutable.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun refreshDraftsAndPresets() {
        viewModelScope.launch(Dispatchers.IO) {
            val list = draftStore.listDrafts()
            val presets = draftStore.loadWatermarkPresets()
            mutable.update { it.copy(recentDrafts = list.drafts, corruptedDrafts = list.corrupted, watermarkPresets = presets) }
        }
    }

    // =========================================================================
    // 1. 导入、新建画布、拼图与外部请求冲突仲裁（F03/F20/F24/F26）
    // =========================================================================

    fun handleExternalRequest(request: ExternalEditorRequest) {
        if (request.requestId in consumedRequestIds) return
        val st = state.value
        val hasUnsaved = st.hasDocumentModifications
        if (hasUnsaved || st.jobs.hasBlockingOperation) {
            mutable.update { it.copy(pendingExternalConflict = request) }
            return
        }
        consumeExternalRequest(request, asOverlay = false)
    }

    fun resolveExternalConflict(choice: String) {
        val req = state.value.pendingExternalConflict ?: return
        if (state.value.jobs.hasBlockingOperation && choice != "cancel") {
            emitError("当前有正在进行的任务，请等待完成或先取消后再打开新图片。")
            return
        }
        when (choice) {
            "save_and_open" -> {
                // F20：必须先等待当前可见草稿真正保存成功，再打开新图；失败时保留当前会话与可重试请求！
                saveCurrentDraftNowAndThen {
                    mutable.update { it.copy(pendingExternalConflict = null) }
                    consumeExternalRequest(req, asOverlay = false)
                }
            }
            "add_overlay" -> {
                mutable.update { it.copy(pendingExternalConflict = null) }
                consumeExternalRequest(req, asOverlay = true)
            }
            else -> {
                consumedRequestIds.add(req.requestId)
                mutable.update { it.copy(pendingExternalConflict = null) }
                syncSavedState()
            }
        }
    }

    private fun consumeExternalRequest(request: ExternalEditorRequest, asOverlay: Boolean) {
        if (state.value.jobs.hasBlockingOperation) {
            mutable.update { it.copy(pendingExternalConflict = request) }
            emitError("当前有正在进行的任务，请等待完成后再打开新图片。")
            return
        }
        // F20：仅在确认能够启动导入时才标记消费，若导入因故启动失败会移出以允许重试
        consumedRequestIds.add(request.requestId)
        syncSavedState()
        // 旧文档提交可能失败。等新图真正导入后再切换外部返回目标。
        val incoming = request.takeUnless { asOverlay }
        val started = when (request.mode) {
            ExternalEntryMode.GALLERY_EDIT -> {
                val path = request.internalFilePath
                if (path != null) {
                    importTrustedInternalFile(File(path), request.displayName, asOverlay, incoming)
                } else if (request.uris.isNotEmpty()) {
                    importUris(request.uris, asOverlay = asOverlay, incoming = incoming)
                } else false
            }
            ExternalEntryMode.ACTION_EDIT, ExternalEntryMode.SHARE_SINGLE -> {
                if (request.uris.isNotEmpty()) {
                    importUris(listOf(request.uris.first()), asOverlay = asOverlay, incoming = incoming)
                } else false
            }
            ExternalEntryMode.SHARE_MULTIPLE -> {
                if (request.uris.size > 1 && !asOverlay) {
                    importUris(
                        request.uris,
                        openAsCollage = (initialTool == EditorToolCategory.COLLAGE),
                        openAsBatch = (initialTool != EditorToolCategory.COLLAGE),
                        incoming = incoming,
                    )
                } else if (request.uris.isNotEmpty()) {
                    importUris(request.uris, asOverlay = asOverlay, incoming = incoming)
                } else false
            }
            ExternalEntryMode.NONE -> false
        }
        if (!started) {
            consumedRequestIds.remove(request.requestId)
            syncSavedState()
        }
    }

    fun resolveMultiImageImportChoice(choice: String) {
        val pending = state.value.pendingMultiImageImport ?: return
        mutable.update { it.copy(pendingMultiImageImport = null) }
        when (choice) {
            "collage" -> importUris(pending.uris, openAsCollage = true, bypassMultiPrompt = true)
            "batch" -> importUris(pending.uris, openAsBatch = true, bypassMultiPrompt = true)
            "overlay" -> importUris(pending.uris, asOverlay = true, bypassMultiPrompt = true)
            "first_only" -> {
                saveCurrentDraftNowAndThen {
                    importUris(listOf(pending.uris.first()), bypassMultiPrompt = true)
                }
            }
            else -> Unit
        }
    }

    fun createBlankCanvas(width: Int, height: Int, backgroundColorArgb: Int, name: String = "新建画布") {
        if (state.value.jobs.hasBlockingOperation) {
            emitError("当前有正在进行的任务，请等待完成或先取消。")
            return
        }
        val checked = try { ImageSize(width, height).checked() } catch (err: IllegalArgumentException) {
            emitError(err.message ?: "画布尺寸无效"); return
        }
        saveCurrentDraftNowAndThen(explicit = false) {
            resetDocumentSession()
            val doc = stampPersistGen(
                ImageEditorDocument(
                    name = name.ifBlank { "新建画布" },
                    canvas = EditorCanvas(width = checked.width, height = checked.height, backgroundColorArgb = backgroundColorArgb),
                    exportSettings = ExportSettings(format = ImageOutputFormat.PNG, backgroundColorArgb = backgroundColorArgb, explicitResize = false),
                ),
            )
            publishNewDocument(doc, message = null)
        }
    }

    fun importUris(
        uris: List<Uri>,
        openAsCollage: Boolean = false,
        openAsBatch: Boolean = false,
        asOverlay: Boolean = false,
        replaceBase: Boolean = false,
        asWatermarkImage: Boolean = false,
        appendToCollage: Boolean = false,
        bypassMultiPrompt: Boolean = false,
        incoming: ExternalEditorRequest? = null,
    ): Boolean {
        if (uris.isEmpty()) return false
        if (state.value.jobs.hasBlockingOperation) {
            emitError("当前有正在进行的任务，请等待完成或先取消。")
            return false
        }
        if (uris.size > 24) {
            emitError("每次最多导入 24 张图片，请减少选择后重试。")
            return false
        }
        // F26：已有活动文档时普通多选图片不再静默只打开第一张，而是明确让用户选择意图
        if (!bypassMultiPrompt && uris.size >= 2 && state.value.document != null &&
            !openAsCollage && !openAsBatch && !asOverlay && !replaceBase && !asWatermarkImage && !appendToCollage
        ) {
            mutable.update { it.copy(pendingMultiImageImport = PendingMultiImageImport(uris)) }
            return true
        }

        val targetSessionId = sessionId
        val targetDocId = state.value.document?.documentId
        val replacesDocument = !openAsBatch && !asWatermarkImage && !asOverlay && !replaceBase &&
            !(appendToCollage && state.value.effectiveDocument?.collage?.mode != CollageMode.NONE)
        runExclusiveTask(kind = "import", initialStage = "正在读取图片…") {
            if (replacesDocument && !flushBeforeImport(incoming)) return@runExclusiveTask
            val imported = mutableListOf<EditorAsset>()
            var totalBytes = 0L
            try {
                val effectiveUris = if (replaceBase || asWatermarkImage) listOf(uris.first()) else uris
                effectiveUris.forEachIndexed { idx, uri ->
                    files.checkCancelled()
                    updateProgress("读取图片 ${idx + 1} / ${effectiveUris.size}", idx.toFloat() / effectiveUris.size)
                    val asset = files.importAsset(uri, draftStore.assetsDir)
                    totalBytes += asset.bytes
                    require(totalBytes <= 512L * 1024 * 1024) { "本次图片累计不能超过 512 MiB。" }
                    imported += asset
                }
                files.checkCancelled()
                val animatedNotice = if (imported.any { it.isAnimatedSource }) " 动图已按静态首帧导入。" else ""
                withContext(Dispatchers.Main) {
                    files.checkCancelled()
                    if (state.value.sessionId != targetSessionId) return@withContext
                    when {
                        openAsBatch -> addAssetsToBatch(imported, "已加入批量队列 ${imported.size} 张。$animatedNotice")
                        asWatermarkImage && state.value.document?.documentId == targetDocId -> applyImportedWatermarkAsset(imported.first())
                        asOverlay && state.value.document?.documentId == targetDocId -> addOverlayAssets(imported)
                        replaceBase && state.value.document?.documentId == targetDocId -> replaceBaseAsset(imported.first())
                        appendToCollage && state.value.document?.documentId == targetDocId && state.value.effectiveDocument?.collage?.mode != CollageMode.NONE ->
                            appendCollageAssets(imported)
                        openAsCollage || (imported.size >= 2 && state.value.document == null) ->
                            createCollageDocument(imported, animatedNotice, incoming)
                        else -> createSingleImageDocument(imported.first(), animatedNotice, incoming)
                    }
                }
            } catch (failure: Throwable) {
                // F26：本次导入失败或取消时，仅清理本次尚未归属任何文档/队列的临时素材文件
                imported.forEach { asset ->
                    runCatching { draftStore.resolveAssetFile(asset).delete() }
                }
                throw failure
            }
        }
        return true
    }

    /** F24：专用图片水印选图事务，仅更新 watermark.imageAssetId 与 assets，绝不插入普通贴图层。 */
    fun importWatermarkImage(uri: Uri) {
        importUris(listOf(uri), asWatermarkImage = true)
    }

    private fun applyImportedWatermarkAsset(asset: EditorAsset) {
        val updater: (ImageEditorDocument) -> ImageEditorDocument = { doc ->
            doc.copy(
                assets = doc.assets + (asset.assetId to asset),
                watermark = doc.watermark.copy(
                    enabled = true,
                    mode = WatermarkMode.IMAGE,
                    imageAssetId = asset.assetId,
                ),
            )
        }
        if (state.value.activeTool == EditorToolCategory.WATERMARK) {
            updateToolDraftInternal(updater)
            emitStatus("已载入图片水印：${asset.displayName}")
        } else {
            commitDirectInternal("设置图片水印", updater)
            emitStatus("已应用图片水印：${asset.displayName}")
        }
        updateUndoLease()
    }

    fun importTrustedInternalFile(
        sourceFile: File,
        displayName: String?,
        asOverlay: Boolean = false,
        incoming: ExternalEditorRequest? = null,
    ): Boolean {
        if (state.value.jobs.hasBlockingOperation) return false
        runExclusiveTask(kind = "import", initialStage = "正在读取图库图片…") {
            if (!asOverlay && !flushBeforeImport(incoming)) return@runExclusiveTask
            var importedAsset: EditorAsset? = null
            try {
                val asset = files.importTrustedInternalAsset(sourceFile, displayName, draftStore.assetsDir)
                importedAsset = asset
                val animatedNotice = if (asset.isAnimatedSource) " 动图已按静态首帧导入。" else ""
                withContext(Dispatchers.Main) {
                    files.checkCancelled()
                    if (asOverlay && state.value.document != null) addOverlayAssets(listOf(asset))
                    else createSingleImageDocument(asset, animatedNotice, incoming)
                }
            } catch (failure: Throwable) {
                importedAsset?.let { runCatching { draftStore.resolveAssetFile(it).delete() } }
                throw failure
            }
        }
        return true
    }

    private fun createSingleImageDocument(asset: EditorAsset, extraNote: String, incoming: ExternalEditorRequest?) {
        val baseLayer = EditorLayer.BaseImageLayer(
            assetId = asset.assetId,
            name = asset.displayName,
            contentWidthDocUnits = asset.width.toFloat(),
            contentHeightDocUnits = asset.height.toFloat(),
            offsetXDocUnits = 0f,
            offsetYDocUnits = 0f,
        )
        // F07：默认 explicitResize=false、targetWidth/Height=null，使普通裁剪严格跟随自然像素，不隐式放大
        val doc = stampPersistGen(
            ImageEditorDocument(
                name = asset.displayName.substringBeforeLast('.').ifBlank { "图片" },
                canvas = EditorCanvas(width = asset.width, height = asset.height, backgroundColorArgb = Color.TRANSPARENT),
                assets = mapOf(asset.assetId to asset),
                layers = listOf(baseLayer),
                exportSettings = ExportSettings(
                    format = if (asset.hasAlpha) ImageOutputFormat.PNG else ImageOutputFormat.JPEG,
                    quality = 90,
                    explicitResize = false,
                    targetWidth = null,
                    targetHeight = null,
                    targetPercent = 100,
                ),
            ),
        )
        resetDocumentSession()
        compareSourceAssetId = asset.assetId
        val note = extraNote.trim().ifBlank { null }
        publishNewDocument(doc, note, incoming = incoming)
    }

    private fun createCollageDocument(assets: List<EditorAsset>, extraNote: String, incoming: ExternalEditorRequest?) {
        require(assets.size in 2..24) { "拼图需要 2–24 张图片。" }
        val assetMap = assets.associateBy { it.assetId }
        val collage = CollageSpec(
            mode = CollageMode.LONG_VERTICAL,
            template = bestGridTemplateForCount(assets.size),
            uniformEdge = true,
            gapPx = 8,
            marginPx = 12,
            backgroundColorArgb = Color.WHITE,
            cells = assets.map { CollageCell(it.assetId) },
        )
        val plan = EditorCoordinateMath.computeCollagePlan(collage, assetMap.mapValues { it.value.size })
        val doc = stampPersistGen(
            ImageEditorDocument(
                name = "拼图_${assets.size}张",
                canvas = EditorCanvas(width = plan.canvasSize.width, height = plan.canvasSize.height, backgroundColorArgb = collage.backgroundColorArgb),
                assets = assetMap,
                layers = emptyList(),
                collage = collage,
                exportSettings = ExportSettings(format = ImageOutputFormat.PNG, backgroundColorArgb = collage.backgroundColorArgb, explicitResize = false),
            ),
        )
        resetDocumentSession()
        compareSourceAssetId = null
        mutable.update { it.copy(activeTool = EditorToolCategory.COLLAGE, compareBaselineLabel = "拼图初始布局") }
        publishNewDocument(doc, "已创建 ${assets.size} 图拼接文档。$extraNote".trim(), incoming = incoming)
    }

    /** F26：在现有拼图中追加图片，保留全部既有文字/涂鸦/调色图层。 */
    private fun appendCollageAssets(newAssets: List<EditorAsset>) {
        commitDirectInternal("追加拼图图片") { doc ->
            val spaceLeft = (24 - doc.collage.cells.size).coerceAtLeast(0)
            if (spaceLeft == 0) return@commitDirectInternal doc
            val accepted = newAssets.take(spaceLeft)
            val mergedAssets = doc.assets + accepted.associateBy { it.assetId }
            val mergedCells = doc.collage.cells + accepted.map { CollageCell(it.assetId) }
            val fixedTemplate = if (EditorCoordinateMath.isCollageTemplateCompatible(doc.collage.template, mergedCells.size)) {
                doc.collage.template
            } else {
                bestGridTemplateForCount(mergedCells.size)
            }
            val nextCollage = doc.collage.copy(cells = mergedCells, template = fixedTemplate)
            val plan = EditorCoordinateMath.computeCollagePlan(nextCollage, mergedAssets.mapValues { it.value.size })
            doc.copy(
                assets = mergedAssets,
                collage = nextCollage,
                canvas = doc.canvas.copy(width = plan.canvasSize.width, height = plan.canvasSize.height),
            )
        }
        emitStatus("已向当前拼图追加图片。")
    }

    fun removeCollageCell(index: Int) {
        if (state.value.jobs.hasBlockingOperation) return
        val doc = state.value.effectiveDocument ?: return
        if (doc.collage.cells.size <= 2) {
            emitError("拼图至少需要 2 张图片。")
            return
        }
        commitDirect("移除拼图图片") { cur ->
            if (index !in cur.collage.cells.indices) return@commitDirect cur
            val cells = cur.collage.cells.filterIndexed { i, _ -> i != index }
            val fixedTemplate = if (EditorCoordinateMath.isCollageTemplateCompatible(cur.collage.template, cells.size)) {
                cur.collage.template
            } else {
                bestGridTemplateForCount(cells.size)
            }
            val nextCollage = cur.collage.copy(cells = cells, template = fixedTemplate)
            val plan = EditorCoordinateMath.computeCollagePlan(nextCollage, cur.assets.mapValues { it.value.size })
            cur.copy(
                collage = nextCollage,
                canvas = cur.canvas.copy(width = plan.canvasSize.width, height = plan.canvasSize.height),
            )
        }
    }

    private fun bestGridTemplateForCount(count: Int): CollageGridTemplate = when (count) {
        2 -> CollageGridTemplate.GRID_1X2
        3 -> CollageGridTemplate.GRID_1_2
        4 -> CollageGridTemplate.GRID_2X2
        in 5..6 -> CollageGridTemplate.GRID_3X2
        else -> CollageGridTemplate.GRID_3X3
    }

    private fun addOverlayAssets(assets: List<EditorAsset>) {
        commitDirectInternal("添加叠加图片") { doc ->
            val newAssets = doc.assets + assets.associateBy { it.assetId }
            val newLayers = assets.mapIndexed { idx, asset ->
                val maxSpan = minOf(doc.canvas.width, doc.canvas.height) * 0.45f
                val scale = minOf(maxSpan / asset.width.coerceAtLeast(1), maxSpan / asset.height.coerceAtLeast(1))
                EditorLayer.ImageOverlayLayer(
                    name = asset.displayName,
                    assetId = asset.assetId,
                    widthDocUnits = (asset.width * scale).coerceAtLeast(32f),
                    heightDocUnits = (asset.height * scale).coerceAtLeast(32f),
                    transform = LayerTransform(
                        x = doc.canvas.width * 0.5f + idx * 24f,
                        y = doc.canvas.height * 0.5f + idx * 24f,
                    ),
                )
            }
            doc.copy(assets = newAssets, layers = doc.layers + newLayers)
        }
        val lastId = state.value.document?.layers?.lastOrNull()?.id
        mutable.update { it.copy(selectedLayerId = lastId) }
        syncSavedState()
        emitStatus("已添加 ${assets.size} 个图片叠加图层。")
    }

    /** 替换底图且保留既有标注/图层/调节，不静默丢失用户作品。 */
    private fun replaceBaseAsset(asset: EditorAsset) {
        commitDirectInternal("替换底图") { doc ->
            val existingBase = doc.baseLayer()
            val updatedBase = EditorLayer.BaseImageLayer(
                id = existingBase?.id ?: "layer-base",
                name = asset.displayName,
                visible = existingBase?.visible ?: true,
                locked = existingBase?.locked ?: false,
                opacity = existingBase?.opacity ?: 1f,
                assetId = asset.assetId,
                contentWidthDocUnits = asset.width.toFloat(),
                contentHeightDocUnits = asset.height.toFloat(),
                offsetXDocUnits = 0f,
                offsetYDocUnits = 0f,
            )
            val updatedLayers = if (existingBase != null) {
                doc.layers.map { if (it.id == existingBase.id) updatedBase else it }
            } else {
                listOf(updatedBase) + doc.layers
            }
            doc.copy(
                assets = doc.assets + (asset.assetId to asset),
                layers = updatedLayers,
                canvas = doc.canvas.copy(width = asset.width, height = asset.height),
            )
        }
        compareSourceAssetId = asset.assetId
        schedulePreviewRender(highQuality = true, refreshBefore = true, refreshFilters = true)
        emitStatus("已替换底图并保留全部标注与调节。")
    }

    private fun resetDocumentSession() {
        autoSaveJob?.cancel()
        draftSession = null
        previewSeq.incrementAndGet()
        previewJob?.cancel()
        settlePreviewJob?.cancel()
        filterThumbJob?.cancel()
        lastFilterBaseHash = null
        undoStack.clear()
        redoStack.clear()
        toolBaselineDoc = null
        mutable.update {
            it.copy(
                document = null,
                externalRequest = null,
                draftDocument = null,
                draftSavedRevision = null,
                selectedLayerId = null,
                previewBitmap = null,
                beforePreviewBitmap = null,
                histogram = null,
                filterThumbnails = emptyMap(),
                canUndo = false,
                canRedo = false,
                undoLabel = null,
                redoLabel = null,
                lastExport = null,
                errorMessage = null,
                lastDraftSaveError = null,
                activeEyedropperTarget = null,
                sampledColorArgb = null,
                eyedropperSample = null,
                pendingDraftLeaveAction = null,
                cleanBaselineContentHash = null,
            )
        }
        updateUndoLease()
        syncSavedState()
    }

    private fun publishNewDocument(
        doc: ImageEditorDocument,
        message: String?,
        initialSelectedLayerId: String? = null,
        loaded: Boolean = false,
        rebuilt: Boolean = false,
        incoming: ExternalEditorRequest? = null,
    ) {
        syncPersistGen(doc)
        draftSession = DraftSession(doc.documentId, doc.takeIf { loaded }, rebuilt)
        val selected = initialSelectedLayerId ?: doc.layers.lastOrNull { it !is EditorLayer.BaseImageLayer }?.id ?: doc.layers.lastOrNull()?.id
        mutable.update {
            it.copy(
                document = doc,
                // 外部返回目标仅随新建的单图或拼图发布，批量和叠图不接管当前文档。
                externalRequest = incoming,
                draftSavedRevision = doc.revision.takeIf { loaded },
                draftDocument = null,
                selectedLayerId = selected,
                errorMessage = null,
                compareBaselineLabel = if (doc.collage.mode != CollageMode.NONE) "拼图初始布局" else "导入原图",
                cleanBaselineContentHash = doc.contentHash(),
            )
        }
        if (!message.isNullOrBlank()) emitStatus(message)
        syncSavedState()
        updateUndoLease()
        if (!loaded) scheduleAutoSave(doc)
        schedulePreviewRender(highQuality = true, refreshBefore = true, refreshFilters = true)
    }

    // =========================================================================
    // 2. 工具事务（草案预览 / 应用 / 取消）、统一离开仲裁与撤销重做（F15/F16/F17）
    // =========================================================================

    /**
     * 请求切换或关闭工具（F16）：
     * 若存在未应用工具草案，挂起统一 3 选 1 决策（应用并离开 / 放弃更改 / 继续编辑），不再静默应用也不再静默丢弃。
     */
    fun requestSelectTool(tool: EditorToolCategory?) {
        if (state.value.jobs.hasBlockingOperation) return
        val current = state.value
        if (current.activeTool == tool) return
        if (current.hasUncommittedToolDraft) {
            mutable.update { it.copy(pendingDraftLeaveAction = PendingDraftLeaveAction.SwitchTool(tool)) }
            return
        }
        selectToolInternal(tool)
    }

    fun requestDraftLeaveDecision(action: PendingDraftLeaveAction) {
        if (state.value.hasUncommittedToolDraft) {
            mutable.update { it.copy(pendingDraftLeaveAction = action) }
        }
    }

    /** 执行未应用草案离开弹窗中的用户选择（返回 / 切工具 / 关面板 / 回启动页共用同一逻辑）。 */
    fun resolvePendingDraftLeave(
        choice: DraftLeaveChoice,
        onExitConfirmed: (() -> Unit)? = null,
    ) {
        val action = state.value.pendingDraftLeaveAction ?: return
        mutable.update { it.copy(pendingDraftLeaveAction = null) }
        when (choice) {
            DraftLeaveChoice.KEEP_EDITING -> return
            DraftLeaveChoice.APPLY_AND_PROCEED -> {
                if (!applyToolDraft("应用${state.value.activeTool?.title ?: "编辑"}")) return
            }
            DraftLeaveChoice.DISCARD_AND_PROCEED -> {
                cancelToolDraft()
            }
        }
        when (action) {
            is PendingDraftLeaveAction.SwitchTool -> selectToolInternal(action.nextTool)
            PendingDraftLeaveAction.CloseToolPanel -> selectToolInternal(null)
            PendingDraftLeaveAction.ReturnToHub -> closeDocumentToHub()
            PendingDraftLeaveAction.LeaveEditor -> {
                saveCurrentDraftNowAndThen(onSuccess = { onExitConfirmed?.invoke() })
            }
        }
    }

    /** 直接切换工具（无未应用草案时或内部确认后调用）。 */
    fun selectTool(tool: EditorToolCategory?) {
        if (state.value.jobs.hasBlockingOperation) return
        val current = state.value
        if (current.activeTool == tool) return
        if (current.hasUncommittedToolDraft) {
            mutable.update { it.copy(pendingDraftLeaveAction = PendingDraftLeaveAction.SwitchTool(tool)) }
            return
        }
        selectToolInternal(tool)
    }

    private fun selectToolInternal(tool: EditorToolCategory?) {
        val prevTool = state.value.activeTool
        toolBaselineDoc = state.value.document
        mutable.update { it.copy(activeTool = tool, activeEyedropperTarget = null) }
        syncSavedState()
        if (tool == EditorToolCategory.UPSCALE && state.value.modelCatalog == null) {
            reloadModels()
        }
        if (tool == EditorToolCategory.FILTER && state.value.document != null) {
            generateFilterThumbnails()
        }
        // F12：进入/离开裁剪模式时切换未裁剪参照空间与裁剪结果预览
        if ((prevTool == EditorToolCategory.CROP) != (tool == EditorToolCategory.CROP) && state.value.effectiveDocument != null) {
            schedulePreviewRender(highQuality = true, refreshBefore = true)
        }
    }

    /** F17：无文档批量模式先返回编辑器启动页（保留队列），不直接退出路由。 */
    fun exitBatchToHub() {
        if (state.value.jobs.hasBlockingOperation) return
        mutable.update { it.copy(activeTool = null, activeEyedropperTarget = null) }
        syncSavedState()
    }

    /** 实时预览滑杆/参数拖动，不污染撤销栈。 */
    fun updateToolDraft(transform: (ImageEditorDocument) -> ImageEditorDocument) {
        if (state.value.jobs.hasBlockingOperation) return
        updateToolDraftInternal(transform)
    }

    private fun updateToolDraftInternal(transform: (ImageEditorDocument) -> ImageEditorDocument) {
        val base = state.value.draftDocument ?: state.value.document ?: return
        if (toolBaselineDoc == null) toolBaselineDoc = state.value.document
        val next = transform(base)
        if (next == base) return
        draftSeq.incrementAndGet()
        mutable.update { it.copy(draftDocument = next, errorMessage = null) }
        schedulePreviewRender(highQuality = false)
    }

    /** 将当前工具草案原子提交为单条历史记录；返回是否成功提交（透视退化时明确阻止提交，F11）。 */
    fun applyToolDraft(label: String? = null): Boolean {
        if (state.value.jobs.hasBlockingOperation) return false
        val draft = state.value.draftDocument ?: return true
        val committed = state.value.document ?: return false
        if (!draft.canvas.perspective.isIdentity() && !EditorCoordinateMath.isValidPerspectiveQuad(draft.canvas.perspective)) {
            emitError("透视四角自交或面积过小，无法应用。请调整角点为凸四边形或点击复位。")
            return false
        }
        if (draft == committed) {
            mutable.update { it.copy(draftDocument = null) }
            toolBaselineDoc = committed
            return true
        }
        val geomChanged = draft.canvas != committed.canvas || draft.collage != committed.collage
        val actionName = label ?: "应用${state.value.activeTool?.title ?: "修改"}"
        commitSnapshot(actionName, committed, draft)
        toolBaselineDoc = state.value.document
        mutable.update { it.copy(draftDocument = null) }
        schedulePreviewRender(highQuality = true, refreshBefore = geomChanged)
        return true
    }

    /** 取消当前工具草案，恢复进入工具前快照，不落历史，并同步落盘以防先前手动保存过草案。 */
    fun cancelToolDraft() {
        if (state.value.jobs.hasBlockingOperation) return
        val baseline = toolBaselineDoc ?: state.value.document ?: return
        if (state.value.draftDocument == null) return
        draftSeq.incrementAndGet()
        val stampedBaseline = stampPersistGen(baseline)
        mutable.update { it.copy(draftDocument = null, document = stampedBaseline) }
        emitStatus("已取消未应用的更改")
        scheduleAutoSave(stampedBaseline)
        schedulePreviewRender(highQuality = true, refreshBefore = true)
    }

    /**
     * 离散操作提交为单条撤销记录（例如旋转 90°、一笔画完、添加文字、图层重排）。
     * F15 根因修复：若当前存在未应用的 live draft，必须先把 draft 提交为独立历史条目，
     * 再在此基础上提交离散命令，确保连续撤销一定能完整回到导入原始态，绝不产生历史断层！
     */
    fun commitDirect(label: String, transform: (ImageEditorDocument) -> ImageEditorDocument) {
        if (state.value.jobs.hasBlockingOperation) return
        commitDirectInternal(label, transform)
    }

    private fun commitDirectInternal(label: String, transform: (ImageEditorDocument) -> ImageEditorDocument) {
        val activeDraft = state.value.draftDocument
        val committedDoc = state.value.document ?: return
        if (activeDraft != null && activeDraft != committedDoc) {
            val draftLabel = "应用${state.value.activeTool?.title ?: "编辑"}"
            commitSnapshot(draftLabel, committedDoc, activeDraft)
        }
        val current = state.value.document ?: return
        val updated = transform(current)
        if (updated == current) return
        val geomChanged = updated.canvas != current.canvas || updated.collage != current.collage
        commitSnapshot(label, current, updated)
        toolBaselineDoc = state.value.document
        mutable.update { it.copy(draftDocument = null) }
        schedulePreviewRender(highQuality = true, refreshBefore = geomChanged)
    }

    private fun commitSnapshot(label: String, before: ImageEditorDocument, afterRaw: ImageEditorDocument) {
        if (undoStack.size >= maxHistorySteps) undoStack.removeFirst()
        undoStack.addLast(HistorySnapshot(label, before))
        redoStack.clear()
        val nextRev = maxOf(before.revision, state.value.document?.revision ?: 0L) + 1L
        val nextDoc = stampPersistGen(
            afterRaw.copy(
                revision = nextRev,
                lastExportedRevision = before.lastExportedRevision,
                lastExportedContentHash = before.lastExportedContentHash,
            ),
        )
        mutable.update {
            it.copy(
                document = nextDoc,
                draftDocument = null,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false,
                undoLabel = undoStack.lastOrNull()?.label,
                redoLabel = null,
            )
        }
        updateUndoLease()
        scheduleAutoSave(nextDoc)
    }

    fun undo() {
        if (state.value.jobs.hasBlockingOperation) return
        if (state.value.draftDocument != null) {
            cancelToolDraft()
            return
        }
        val current = state.value.document ?: return
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(HistorySnapshot(previous.label, current))
        val geomChanged = previous.document.canvas != current.canvas || previous.document.collage != current.collage
        val restored = stampPersistGen(
            previous.document.copy(
                revision = current.revision + 1L,
                lastExportedRevision = current.lastExportedRevision,
                lastExportedContentHash = current.lastExportedContentHash,
            ),
        )
        toolBaselineDoc = restored
        val validSelectedId = state.value.selectedLayerId?.takeIf { id -> restored.layers.any { it.id == id } }
        mutable.update {
            it.copy(
                document = restored,
                draftDocument = null,
                selectedLayerId = validSelectedId,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                undoLabel = undoStack.lastOrNull()?.label,
                redoLabel = redoStack.lastOrNull()?.label,
            )
        }
        emitStatus("已撤销：${previous.label}")
        syncSavedState()
        updateUndoLease()
        scheduleAutoSave(restored)
        schedulePreviewRender(highQuality = true, refreshBefore = geomChanged)
    }

    fun redo() {
        if (state.value.jobs.hasBlockingOperation) return
        if (state.value.draftDocument != null) {
            emitError("请先应用或取消当前工具更改后再重做。")
            return
        }
        val current = state.value.document ?: return
        val nextSnap = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(HistorySnapshot(nextSnap.label, current))
        val geomChanged = nextSnap.document.canvas != current.canvas || nextSnap.document.collage != current.collage
        val restored = stampPersistGen(
            nextSnap.document.copy(
                revision = current.revision + 1L,
                lastExportedRevision = current.lastExportedRevision,
                lastExportedContentHash = current.lastExportedContentHash,
            ),
        )
        toolBaselineDoc = restored
        val validSelectedId = state.value.selectedLayerId?.takeIf { id -> restored.layers.any { it.id == id } }
        mutable.update {
            it.copy(
                document = restored,
                draftDocument = null,
                selectedLayerId = validSelectedId,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                undoLabel = undoStack.lastOrNull()?.label,
                redoLabel = redoStack.lastOrNull()?.label,
            )
        }
        emitStatus("已重做：${nextSnap.label}")
        syncSavedState()
        updateUndoLease()
        scheduleAutoSave(restored)
        schedulePreviewRender(highQuality = true, refreshBefore = geomChanged)
    }

    private fun updateUndoLease() {
        val ids = HashSet<String>()
        draftSession?.baseline?.let { ids.addAll(it.assets.keys) }
        state.value.document?.let { ids.addAll(it.assets.keys) }
        state.value.draftDocument?.let { ids.addAll(it.assets.keys) }
        undoStack.forEach { ids.addAll(it.document.assets.keys) }
        redoStack.forEach { ids.addAll(it.document.assets.keys) }
        draftStore.acquireAssetLease(undoLeaseId, ids)
    }

    // =========================================================================
    // 3. 几何、画板扩展、图层、标注、隐私、水印与拼图快捷命令
    // =========================================================================

    fun rotate90(clockwise: Boolean = true) {
        commitDirect(if (clockwise) "顺时针旋转 90°" else "逆时针旋转 90°") { doc ->
            val delta = if (clockwise) 1 else -1
            val nextTurns = ((doc.canvas.rotationQuarterTurns + delta) % 4 + 4) % 4
            val nextCanvas = doc.canvas.copy(rotationQuarterTurns = nextTurns)
            // 旋转后若处于固定比例预设，重新适配旋转后的参考空间（F13）
            val adjustedCrop = if (nextCanvas.crop.aspectPreset != "FREE") {
                val ref = EditorCoordinateMath.rotatedUncroppedSize(nextCanvas)
                val targetRatio = EditorCoordinateMath.resolveLockedAspectRatio(nextCanvas.crop, ref.width, ref.height)
                if (targetRatio != null) {
                    EditorCoordinateMath.fitCropAspect(ref.width, ref.height, targetRatio, nextCanvas.crop.aspectPreset, nextCanvas.crop.customAspectWidth, nextCanvas.crop.customAspectHeight)
                } else nextCanvas.crop
            } else nextCanvas.crop
            doc.copy(canvas = nextCanvas.copy(crop = adjustedCrop))
        }
    }

    fun flipHorizontal() = commitDirect("水平镜像") { doc ->
        doc.copy(canvas = doc.canvas.copy(flipHorizontal = !doc.canvas.flipHorizontal))
    }

    fun flipVertical() = commitDirect("垂直镜像") { doc ->
        doc.copy(canvas = doc.canvas.copy(flipVertical = !doc.canvas.flipVertical))
    }

    fun resetGeometry() = commitDirect("重置裁剪与几何") { doc ->
        doc.copy(canvas = doc.canvas.copy(rotationQuarterTurns = 0, straightenDegrees = 0f, flipHorizontal = false, flipVertical = false, crop = CropSpec(), perspective = PerspectiveQuad()))
    }

    /**
     * F10 根因修复：画板扩展/裁切不重采样、不拉伸底图！
     * 保持底图原始像素逻辑宽高，按锚点偏移底图和全部叠加标注，扩展出透明或指定底色的真实空间。
     */
    fun resizeCanvasArtboard(
        newWidth: Int,
        newHeight: Int,
        backgroundColorArgb: Int,
        anchor: ArtboardAnchor = ArtboardAnchor.CENTER,
    ) {
        if (state.value.jobs.hasBlockingOperation) return
        val checked = try { ImageSize(newWidth, newHeight).checked() } catch (e: IllegalArgumentException) {
            emitError(e.message ?: "画板尺寸超出上限"); return
        }
        commitDirect("调整画板尺寸") { doc ->
            val dx = (checked.width - doc.canvas.width) * anchor.alignX
            val dy = (checked.height - doc.canvas.height) * anchor.alignY
            doc.shiftArtboardContent(dx, dy, checked.width, checked.height, backgroundColorArgb)
        }
    }

    fun addTextLayer(text: String, colorArgb: Int = Color.WHITE, fontSizeDocUnits: Float = 54f) {
        if (state.value.jobs.hasBlockingOperation || text.isBlank()) return
        val doc = state.value.effectiveDocument ?: return
        val layer = EditorLayer.TextLayer(
            name = text.trim().take(12),
            text = text,
            fontSizeDocUnits = fontSizeDocUnits,
            colorArgb = colorArgb,
            maxWidthDocUnits = (doc.canvas.width * 0.78f).coerceAtLeast(120f),
            transform = LayerTransform(x = doc.canvas.width * 0.5f, y = doc.canvas.height * 0.5f),
        )
        commitDirect("添加文字") { it.copy(layers = it.layers + layer) }
        mutable.update { it.copy(selectedLayerId = layer.id) }
        syncSavedState()
    }

    /** F30：统一守护图层锁定状态，非解锁/可见性操作不可修改已锁定图层。 */
    fun updateLayer(
        layerId: String,
        label: String = "更新图层",
        liveDraft: Boolean = false,
        allowWhenLocked: Boolean = false,
        transform: (EditorLayer) -> EditorLayer,
    ) {
        if (state.value.jobs.hasBlockingOperation) return
        val target = state.value.effectiveDocument?.layers?.firstOrNull { it.id == layerId } ?: return
        if (target.locked && !allowWhenLocked) {
            emitError("图层“${target.name}”已锁定，请先解锁后再编辑。")
            return
        }
        val updater: (ImageEditorDocument) -> ImageEditorDocument = { doc ->
            doc.copy(layers = doc.layers.map { if (it.id == layerId) transform(it) else it })
        }
        if (liveDraft) updateToolDraft(updater) else commitDirect(label, updater)
    }

    fun addShapeLayer(kind: ShapeKind, strokeColor: Int, fillColor: Int, strokeWidth: Float) {
        if (state.value.jobs.hasBlockingOperation) return
        val doc = state.value.effectiveDocument ?: return
        val span = minOf(doc.canvas.width, doc.canvas.height) * 0.35f
        val layer = EditorLayer.ShapeLayer(
            name = kind.title,
            kind = kind,
            widthDocUnits = span.coerceAtLeast(48f),
            heightDocUnits = (span * 0.72f).coerceAtLeast(48f),
            strokeColorArgb = strokeColor,
            fillColorArgb = fillColor,
            strokeWidthDocUnits = strokeWidth,
            transform = LayerTransform(x = doc.canvas.width * 0.5f, y = doc.canvas.height * 0.5f),
        )
        commitDirect("添加${kind.title}") { it.copy(layers = it.layers + layer) }
        mutable.update { it.copy(selectedLayerId = layer.id) }
        syncSavedState()
    }

    fun appendDrawStroke(stroke: BrushStroke) {
        if (state.value.jobs.hasBlockingOperation || stroke.points.isEmpty()) return
        commitDirect("绘制${stroke.kind.title}") { doc ->
            val selectedDraw = doc.layers.firstOrNull { it.id == state.value.selectedLayerId && it is EditorLayer.DrawLayer && !it.locked } as? EditorLayer.DrawLayer
            val existing = selectedDraw ?: doc.layers.lastOrNull { it is EditorLayer.DrawLayer && !it.locked } as? EditorLayer.DrawLayer
            if (existing != null) {
                doc.copy(layers = doc.layers.map { if (it.id == existing.id) existing.copy(strokes = existing.strokes + stroke) else it })
            } else {
                val created = EditorLayer.DrawLayer(name = "涂鸦层", strokes = listOf(stroke))
                doc.copy(layers = doc.layers + created)
            }
        }
    }

    /**
     * F35 根因修复：新隐私笔参数绝不追溯改写旧隐私层的块大小/模糊半径/遮挡颜色！
     * - 橡皮：作用于当前选中的未锁定隐私层（或最新同模式未锁定隐私层），不改动任何旧参数；
     * - 绘制：仅当最新未锁定隐私层与当前模式及参数完全一致时合并，否则新建独立隐私层。
     */
    fun appendPrivacyRegion(mode: PrivacyEffectMode, region: PrivacyMaskRegion, blockSize: Float, blurRadius: Float, solidColor: Int) {
        if (state.value.jobs.hasBlockingOperation || region.points.isEmpty()) return
        commitDirect(if (region.erase) "擦除${mode.title}" else "应用${mode.title}") { doc ->
            if (region.erase) {
                val selectedPrivacy = doc.layers.firstOrNull { it.id == state.value.selectedLayerId && it is EditorLayer.PrivacyEffectLayer && !it.locked } as? EditorLayer.PrivacyEffectLayer
                val target = selectedPrivacy ?: doc.layers.lastOrNull { it is EditorLayer.PrivacyEffectLayer && it.mode == mode && !it.locked } as? EditorLayer.PrivacyEffectLayer
                    ?: return@commitDirect doc
                return@commitDirect doc.copy(layers = doc.layers.map {
                    if (it.id == target.id) target.copy(regions = target.regions + region) else it
                })
            }

            fun matchesParams(layer: EditorLayer.PrivacyEffectLayer): Boolean = when (mode) {
                PrivacyEffectMode.MOSAIC -> layer.mode == mode && abs(layer.blockSizeDocUnits - blockSize) < 0.5f
                PrivacyEffectMode.BLUR -> layer.mode == mode && abs(layer.blurRadiusDocUnits - blurRadius) < 0.5f
                PrivacyEffectMode.SOLID_REDACT -> layer.mode == mode && layer.solidColorArgb == solidColor
            }

            val existing = doc.layers.lastOrNull { it is EditorLayer.PrivacyEffectLayer && !it.locked && matchesParams(it) } as? EditorLayer.PrivacyEffectLayer
            if (existing != null) {
                doc.copy(layers = doc.layers.map {
                    if (it.id == existing.id) existing.copy(regions = existing.regions + region) else it
                })
            } else {
                val created = EditorLayer.PrivacyEffectLayer(
                    name = when (mode) {
                        PrivacyEffectMode.MOSAIC -> "马赛克 (${blockSize.toInt()}px)"
                        PrivacyEffectMode.BLUR -> "局部虚化 (${blurRadius.toInt()}px)"
                        PrivacyEffectMode.SOLID_REDACT -> "纯色遮挡 #${String.format(Locale.ROOT, "%06X", solidColor and 0xFFFFFF)}"
                    },
                    mode = mode,
                    blockSizeDocUnits = blockSize,
                    blurRadiusDocUnits = blurRadius,
                    solidColorArgb = solidColor,
                    regions = listOf(region),
                )
                doc.copy(layers = doc.layers + created)
            }
        }
        val latestPrivacy = state.value.document?.layers?.lastOrNull { it is EditorLayer.PrivacyEffectLayer }?.id
        if (latestPrivacy != null) {
            mutable.update { it.copy(selectedLayerId = latestPrivacy) }
        }
    }

    fun addLocalAdjustmentLayer(maskKind: LocalMaskKind) {
        if (state.value.jobs.hasBlockingOperation) return
        val layer = EditorLayer.LocalAdjustmentLayer(name = maskKind.title, maskKind = maskKind, exposure = 0.25f)
        commitDirect("添加${maskKind.title}") { it.copy(layers = it.layers + layer) }
        mutable.update { it.copy(selectedLayerId = layer.id) }
        syncSavedState()
    }

    fun selectLayer(layerId: String?) {
        mutable.update { it.copy(selectedLayerId = layerId) }
        syncSavedState()
    }

    /** F30：底图固定在底层索引 0，不可上移，其他图层也不可移至底图下方。 */
    fun moveLayerOrder(layerId: String, delta: Int) {
        if (state.value.jobs.hasBlockingOperation) return
        val doc = state.value.effectiveDocument ?: return
        val targetLayer = doc.layers.firstOrNull { it.id == layerId } ?: return
        if (!targetLayer.supportsReorder) {
            emitError("底图固定位于最底层，不可调整顺序。")
            return
        }
        val hasBaseAtZero = doc.layers.firstOrNull() is EditorLayer.BaseImageLayer
        val minIdx = if (hasBaseAtZero) 1 else 0
        commitDirect("调整图层顺序") { cur ->
            val list = cur.layers.toMutableList()
            val idx = list.indexOfFirst { it.id == layerId }
            val target = idx + delta
            if (idx >= minIdx && target in minIdx..list.lastIndex) {
                list.add(target, list.removeAt(idx))
            }
            cur.copy(layers = list)
        }
    }

    fun duplicateLayer(layerId: String) {
        if (state.value.jobs.hasBlockingOperation) return
        val source = state.value.effectiveDocument?.layers?.firstOrNull { it.id == layerId } ?: return
        val copy = source.duplicateWithNewId()
        commitDirect("复制图层") { doc -> doc.copy(layers = doc.layers + copy) }
        mutable.update { it.copy(selectedLayerId = copy.id) }
        syncSavedState()
    }

    fun deleteLayer(layerId: String) {
        if (state.value.jobs.hasBlockingOperation) return
        val target = state.value.effectiveDocument?.layers?.firstOrNull { it.id == layerId } ?: return
        if (target is EditorLayer.BaseImageLayer) {
            emitError("底图不可直接删除，可切换可见性或使用“替换底图”。")
            return
        }
        if (target.locked) {
            emitError("图层“${target.name}”已锁定，请先解锁后再删除。")
            return
        }
        commitDirect("删除图层") { doc -> doc.copy(layers = doc.layers.filterNot { it.id == layerId }) }
        if (state.value.selectedLayerId == layerId) {
            mutable.update { it.copy(selectedLayerId = state.value.document?.layers?.lastOrNull()?.id) }
            syncSavedState()
        }
    }

    fun moveCollageCell(index: Int, delta: Int) {
        if (state.value.jobs.hasBlockingOperation) return
        commitDirect("调整拼图顺序") { doc ->
            val cells = doc.collage.cells.toMutableList()
            val target = index + delta
            if (index !in cells.indices || target !in cells.indices) return@commitDirect doc
            cells.add(target, cells.removeAt(index))
            val updatedCollage = doc.collage.copy(cells = cells)
            val plan = EditorCoordinateMath.computeCollagePlan(updatedCollage, doc.assets.mapValues { it.value.size })
            doc.copy(
                collage = updatedCollage,
                canvas = doc.canvas.copy(width = plan.canvasSize.width, height = plan.canvasSize.height),
            )
        }
    }

    fun updateCollageSpec(liveDraft: Boolean = true, transform: (CollageSpec) -> CollageSpec) {
        if (state.value.jobs.hasBlockingOperation) return
        val updater: (ImageEditorDocument) -> ImageEditorDocument = { doc ->
            val nextCollage = transform(doc.collage)
            if (nextCollage.mode != CollageMode.NONE && nextCollage.cells.size >= 2) {
                val plan = runCatching { EditorCoordinateMath.computeCollagePlan(nextCollage, doc.assets.mapValues { it.value.size }) }.getOrNull()
                if (plan != null) {
                    doc.copy(
                        collage = nextCollage,
                        canvas = doc.canvas.copy(width = plan.canvasSize.width, height = plan.canvasSize.height, backgroundColorArgb = nextCollage.backgroundColorArgb),
                    )
                } else doc.copy(collage = nextCollage)
            } else doc.copy(collage = nextCollage)
        }
        if (liveDraft) updateToolDraft(updater) else commitDirect("更新拼图布局", updater)
    }

    /**
     * F25 根因修复：原子发布带唯一 seq 与目标标识的取色事件，并校验点击落在图像内容内。
     */
    fun sampleEyedropperAt(normX: Float, normY: Float) {
        val target = state.value.activeEyedropperTarget ?: return
        if (normX !in 0f..1f || normY !in 0f..1f) {
            emitStatus("请点击图片内容区域内吸取颜色")
            return
        }
        val bmp = state.value.previewBitmap ?: return
        if (bmp.isRecycled) return
        val color = ImageRenderEngine.sampleColor(bmp, normX, normY)
        val seq = eyedropperSeq.incrementAndGet()
        mutable.update {
            it.copy(
                sampledColorArgb = color,
                eyedropperSample = EyedropperSampleEvent(seq = seq, target = target, colorArgb = color),
                activeEyedropperTarget = null,
            )
        }
        emitStatus("已吸取颜色 #${String.format(Locale.ROOT, "%08X", color)}")
    }

    fun consumeEyedropperSample(seq: Long) {
        mutable.update { if (it.eyedropperSample?.seq == seq) it.copy(eyedropperSample = null) else it }
    }

    fun setEyedropperTarget(target: String?) {
        mutable.update { it.copy(activeEyedropperTarget = target) }
    }

    // =========================================================================
    // 4. 水印预设（含图片素材生命周期保护，F06）与草稿管理（F03/F04）
    // =========================================================================

    fun saveWatermarkPreset(name: String, spec: WatermarkSpec) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val doc = state.value.effectiveDocument
        val imgAsset = if (spec.mode == WatermarkMode.IMAGE && spec.imageAssetId != null) {
            doc?.assets?.get(spec.imageAssetId)
        } else null
        viewModelScope.launch(Dispatchers.IO) {
            val presets = draftStore.saveWatermarkPreset(
                WatermarkPreset(name = trimmed, spec = spec, imageAsset = imgAsset),
            )
            mutable.update { it.copy(watermarkPresets = presets) }
            emitStatus("已保存水印预设“$trimmed”。")
        }
    }

    /** F06：跨文档套用图片水印预设时自动验证素材文件并将 EditorAsset 引入目标文档，缺失时明确提示。 */
    fun applyWatermarkPreset(preset: WatermarkPreset) {
        if (state.value.jobs.hasBlockingOperation) return
        val doc = state.value.effectiveDocument ?: return
        val spec = preset.spec.copy(enabled = true)
        if (spec.mode == WatermarkMode.IMAGE && spec.imageAssetId != null) {
            val resolvedAsset = doc.assets[spec.imageAssetId] ?: preset.imageAsset
            val file = resolvedAsset?.let { runCatching { draftStore.resolveAssetFile(it) }.getOrNull() }
            if (resolvedAsset == null || file == null || !file.isFile) {
                emitError("图片水印预设“${preset.name}”的素材已丢失，请重新选择水印图片或删除该预设。")
                return
            }
            updateToolDraft { cur ->
                cur.copy(
                    assets = cur.assets + (resolvedAsset.assetId to resolvedAsset),
                    watermark = spec,
                )
            }
            updateUndoLease()
        } else {
            updateToolDraft { cur -> cur.copy(watermark = spec) }
        }
    }

    fun deleteWatermarkPreset(presetId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val presets = draftStore.deleteWatermarkPreset(presetId)
            draftStore.gcUnusedAssets()
            mutable.update { it.copy(watermarkPresets = presets) }
            emitStatus("已删除水印预设。")
        }
    }

    private fun scheduleAutoSave(doc: ImageEditorDocument) {
        autoSaveJob?.cancel()
        val session = draftSession ?: return
        if (!session.originKnown) return
        autoSaveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(450)
            persistDraftInternal(session, doc)
        }
    }

    /** 普通导入也可能替换活动文档。先确认前版，不能丢下尚未完成的写入就切换素材租约。 */
    private fun flushBeforeImport(incoming: ExternalEditorRequest?): Boolean {
        fun reject(): Boolean {
            if (incoming != null) {
                mutable.update { it.copy(pendingExternalConflict = it.pendingExternalConflict ?: incoming) }
            }
            return false
        }
        val visible = state.value.effectiveDocument ?: return true
        val session = draftSession ?: return reject()
        if (!session.originKnown) {
            emitError("请先手动保存重建的草稿，再打开其他图片。")
            return reject()
        }
        autoSaveJob?.cancel()
        synchronized(session) {
            val current = session.confirmed
            if (current != null && current == visible.savedVersion() && draftStore.isCurrent(current)) return true
        }
        if (persistDraftInternal(session, stampPersistGen(visible))) return true
        emitError(state.value.lastDraftSaveError ?: "当前草稿未能保存，未打开新图片。")
        return reject()
    }

    private fun <T> runDraftAction(action: () -> T, onComplete: (T) -> Unit) {
        if (state.value.jobs.hasBlockingOperation) return
        mutable.update { it.copy(jobs = it.jobs.copy(savingDraft = true)) }
        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { action() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                emitError(sanitizeError(failure))
                return@launch
            } finally {
                mutable.update { it.copy(jobs = it.jobs.copy(savingDraft = false)) }
            }
            onComplete(result)
        }
    }

    /**
     * F03 根因修复：手动“保存草稿”保存的是用户当前屏幕可见的有效文档（包含未应用工具草案），
     * 并通过单调 persistGeneration 避免同 revision 写入被误拒或覆盖。
     */
    fun saveCurrentDraftNow() {
        saveCurrentDraftNowAndThen(showSuccessToast = true, onSuccess = null)
    }

    fun saveCurrentDraftNowAndThen(
        showSuccessToast: Boolean = false,
        explicit: Boolean = true,
        onSuccess: (() -> Unit)? = null,
    ) {
        if (state.value.jobs.hasBlockingOperation) return
        val visibleDoc = state.value.effectiveDocument ?: run {
            onSuccess?.invoke()
            return
        }
        val session = draftSession ?: return
        if (!explicit && !session.originKnown) {
            emitError("请先手动保存重建的草稿，再打开其他文档。")
            return
        }
        autoSaveJob?.cancel()
        val stamped = stampPersistGen(visibleDoc)
        // 若当前没有未应用草案，同步更新内存中的 persistGeneration，保证后续保存单调递增
        if (state.value.draftDocument == null && state.value.document?.documentId == stamped.documentId) {
            mutable.update { it.copy(document = stamped) }
        }
        runDraftAction({ persistDraftInternal(session, stamped, explicit = explicit) }) { ok ->
            if (draftSession !== session) return@runDraftAction
            if (ok) {
                if (explicit) {
                    updateUndoLease()
                    mutable.update { it.copy(cleanBaselineContentHash = stamped.contentHash()) }
                }
                if (showSuccessToast) {
                    emitStatus("草稿已保存到本地（修订 #${stamped.revision}）。")
                }
                onSuccess?.invoke()
            } else {
                emitError(state.value.lastDraftSaveError ?: "草稿保存失败，请检查存储空间后重试。")
            }
        }
    }

    private fun persistDraftInternal(
        session: DraftSession,
        doc: ImageEditorDocument,
        explicit: Boolean = false,
        renderThumbnail: Boolean = true,
    ): Boolean = synchronized(session) {
        if (draftSession !== session || session.closed || doc.documentId != session.documentId) return false
        if (!explicit && !session.originKnown) return false
        // 旧自动保存排在本窗口较新写入后，不能倒写，也不能把外部冲突当作已保存。
        if (!explicit && (session.confirmed?.persistGeneration ?: -1L) > doc.persistGeneration) return false
        try {
            val thumb = if (renderThumbnail) runCatching {
                val plan = ImageRenderPlan.compile(doc, RenderPurpose.THUMBNAIL, maxPreviewEdge = 240, applyExportResize = false)
                ImageRenderEngine.render(plan, draftStore::resolveAssetFile, files::decode, files::memory, { false })
            }.getOrNull() else null
            try {
                if (!draftStore.saveIfCurrent(session.confirmed, doc, thumb)) {
                    val message = "磁盘草稿已更改或不可用，未覆盖。当前编辑仍保留，请先导出副本。"
                    mutable.update { it.copy(lastDraftSaveError = message) }
                    if (!explicit) emitError(message)
                    return false
                }
                session.confirmed = doc.savedVersion()
                if (explicit) {
                    session.baseline = doc
                    session.originKnown = true
                }
                mutable.update { it.copy(draftSavedRevision = doc.revision, lastDraftSaveError = null) }
                if (renderThumbnail) refreshDraftsAndPresets()
                true
            } finally {
                thumb?.recycle()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            KiyoriLogger.e("ImageEditor", "Draft save failed: ${err.javaClass.simpleName}: ${sanitizeLogMessage(err)}")
            mutable.update { it.copy(lastDraftSaveError = sanitizeError(err)) }
            false
        }
    }

    fun openDraft(documentId: String) {
        if (state.value.jobs.hasBlockingOperation) return
        if (state.value.document?.documentId == documentId) return
        saveCurrentDraftNowAndThen(explicit = false) {
            runDraftAction({ draftStore.loadDraft(documentId) }) { res ->
                when (res) {
                    is DraftLoadResult.Success -> {
                        if (res.recoveredFromBackup) {
                            emitError("草稿主文件不可用，请先在草稿列表确认恢复备份。")
                            return@runDraftAction
                        }
                        resetDocumentSession()
                        compareSourceAssetId = res.document.baseLayer()?.assetId
                        publishNewDocument(res.document, message = null, loaded = true)
                    }
                    is DraftLoadResult.UnsupportedSchema -> emitError(
                        "该草稿为更新版本（v${res.foundVersion}），当前版本无法打开，原文件已保留。",
                    )
                    is DraftLoadResult.Corrupted -> emitError("草稿已损坏且无法自动恢复：${res.info.reason}")
                    DraftLoadResult.NotFound -> emitError("未找到该草稿。")
                }
            }
        }
    }

    fun deleteDraft(draft: DraftSummary) {
        if (draftSession != null) return
        runDraftAction({ draftStore.deleteIfCurrent(draft.documentId, draft.version) }) { deleted ->
            refreshDraftsAndPresets()
            if (deleted) {
                viewModelScope.launch(Dispatchers.IO) { draftStore.gcUnusedAssets() }
                emitStatus("已删除草稿。")
            } else {
                emitError("草稿已更改或无法安全删除，请刷新后重试。")
            }
        }
    }

    fun recoverCorruptedDraft(documentId: String) {
        if (draftSession != null) return
        runDraftAction({ draftStore.restoreFromBackup(documentId) }) { restored ->
            if (restored != null) {
                resetDocumentSession()
                compareSourceAssetId = restored.baseLayer()?.assetId
                publishNewDocument(restored, "已从备份恢复草稿“${restored.name}”。", loaded = true)
                refreshDraftsAndPresets()
            } else {
                emitError("主文件已变更或没有可用备份，未执行恢复。")
            }
        }
    }

    fun closeDocumentToHub(onClosed: (() -> Unit)? = null) {
        if (state.value.jobs.hasBlockingOperation) return
        if (state.value.hasUncommittedToolDraft) {
            mutable.update { it.copy(pendingDraftLeaveAction = PendingDraftLeaveAction.ReturnToHub) }
            return
        }
        val visible = state.value.effectiveDocument
        if (visible != null) {
            saveCurrentDraftNowAndThen {
                resetDocumentSession()
                mutable.update { it.copy(document = null, activeTool = null) }
                syncSavedState()
                refreshDraftsAndPresets()
                onClosed?.invoke()
            }
        } else {
            resetDocumentSession()
            mutable.update { it.copy(document = null, activeTool = null) }
            syncSavedState()
            refreshDraftsAndPresets()
            onClosed?.invoke()
        }
    }

    /** 先等本窗口的写入结束，再按最后确认的前版恢复内容或删除。失败不清编辑态。 */
    fun discardDocumentToHub(onDiscarded: (() -> Unit)? = null) {
        if (state.value.jobs.hasBlockingOperation) return
        val session = draftSession ?: return
        val visible = state.value.effectiveDocument ?: return
        if (!session.originKnown) {
            emitError("无法确认重建前的原始草稿，未丢弃或删除。请手动保存当前版本，或先导出副本。")
            return
        }
        autoSaveJob?.cancel()
        runDraftAction({
            synchronized(session) {
                if (draftSession !== session || session.closed || visible.documentId != session.documentId) {
                    return@synchronized false
                }
                val baseline = session.baseline
                val discarded = if (baseline != null) {
                    val confirmed = session.confirmed ?: return@synchronized false
                    if (confirmed == baseline.savedVersion()) {
                        // 编辑尚未写入时无需轮换备份，但仍须拒绝另一窗口已接管的版本。
                        draftStore.isCurrent(confirmed)
                    } else {
                        val lastRevision = maxOf(visible.revision, baseline.revision, confirmed.revision)
                        val restored = stampPersistGen(baseline.copy(revision = Math.incrementExact(lastRevision)))
                        persistDraftInternal(session, restored)
                    }
                } else {
                    draftStore.deleteIfCurrent(session.documentId, session.confirmed)
                }
                if (discarded) session.closed = true
                discarded
            }
        }) { discarded ->
            if (draftSession !== session) return@runDraftAction
            if (!discarded) {
                emitError("草稿已更改或无法安全丢弃，已保留当前编辑。")
                return@runDraftAction
            }
            resetDocumentSession()
            mutable.update { it.copy(activeTool = null) }
            syncSavedState()
            refreshDraftsAndPresets()
            if (session.baseline == null) viewModelScope.launch(Dispatchers.IO) { draftStore.gcUnusedAssets() }
            onDiscarded?.invoke()
        }
    }

    // =========================================================================
    // 5. Latest-Wins 预览渲染与滤镜缩略图（F12/F22/F34/Perf）
    // =========================================================================

    fun schedulePreviewRender(
        highQuality: Boolean,
        refreshBefore: Boolean = false,
        refreshFilters: Boolean = false,
    ) {
        val doc = state.value.effectiveDocument ?: return
        val session = state.value.sessionId
        val targetRev = doc.revision
        val targetDraftSeq = draftSeq.get()
        val cropEditing = state.value.activeTool == EditorToolCategory.CROP
        val jobSeq = previewSeq.incrementAndGet()
        val maxEdge = if (highQuality) 1440 else 720

        previewJob?.cancel()
        settlePreviewJob?.cancel()

        previewJob = viewModelScope.launch(Dispatchers.Default) {
            mutable.update { cur ->
                if (previewSeq.get() == jobSeq) cur.copy(jobs = cur.jobs.copy(previewRendering = true)) else cur
            }
            try {
                val plan = ImageRenderPlan.compile(
                    document = doc,
                    purpose = RenderPurpose.PREVIEW,
                    maxPreviewEdge = maxEdge,
                    applyExportResize = false,
                    ignoreCrop = cropEditing,
                )
                val rendered = ImageRenderEngine.render(
                    plan = plan,
                    assetFileProvider = draftStore::resolveAssetFile,
                    decodeAsset = files::decode,
                    checkMemory = files::memory,
                    cancelled = { !isActive || previewSeq.get() != jobSeq },
                    decodeRegion = files::decodeRegionIfSupported,
                )
                val hist = if (highQuality) ImageRenderEngine.computeHistogram(rendered) else null
                var beforeBmp: Bitmap? = null
                if (refreshBefore || state.value.beforePreviewBitmap == null) {
                    val neutralDoc = doc.copy(
                        adjustments = ImageAdjustments(),
                        curve = ToneCurveSpec(),
                        hsl = HslAdjustmentSpec(),
                        filter = FilterPresetSpec(),
                        depthBlur = DepthBlurSpec(),
                        watermark = WatermarkSpec(),
                        layers = doc.layers.filterIsInstance<EditorLayer.BaseImageLayer>(),
                    )
                    val beforePlan = ImageRenderPlan.compile(
                        document = neutralDoc,
                        purpose = RenderPurpose.PREVIEW,
                        maxPreviewEdge = 1080,
                        applyExportResize = false,
                        ignoreCrop = cropEditing,
                    )
                    beforeBmp = runCatching {
                        ImageRenderEngine.render(beforePlan, draftStore::resolveAssetFile, files::decode, files::memory, { !isActive || previewSeq.get() != jobSeq })
                    }.getOrNull()
                }

                // F22：在状态更新临界区内原子校验完整身份，旧任务晚到立刻回收绝不污染当前文档
                var published = false
                val scaleNote = if (plan.finalOutputSize == plan.croppedOutputSize) "1:1 预览" else "预览 ${plan.finalOutputSize.width}×${plan.finalOutputSize.height}"
                val baselineLabel = when {
                    doc.collage.mode != CollageMode.NONE -> "拼图初始布局"
                    !doc.canvas.crop.isFullFrame() || doc.canvas.rotationQuarterTurns % 4 != 0 -> "当前几何原图"
                    else -> "导入原图"
                }
                mutable.update { cur ->
                    // CAS 重试时必须重置标记，避免首次尝试置 true、重试时失效分支返回 cur 却跳过回收。
                    published = false
                    val curDoc = cur.effectiveDocument
                    val stillValid = isActive &&
                        previewSeq.get() == jobSeq &&
                        cur.sessionId == session &&
                        curDoc?.documentId == doc.documentId &&
                        curDoc.revision == targetRev &&
                        draftSeq.get() == targetDraftSeq &&
                        (cur.activeTool == EditorToolCategory.CROP) == cropEditing
                    if (!stillValid) {
                        cur
                    } else {
                        published = true
                        cur.copy(
                            previewBitmap = rendered,
                            beforePreviewBitmap = beforeBmp ?: cur.beforePreviewBitmap,
                            previewHighQuality = highQuality,
                            previewScaleNote = scaleNote,
                            compareBaselineLabel = baselineLabel,
                            histogram = hist ?: cur.histogram,
                            jobs = cur.jobs.copy(previewRendering = false),
                        )
                    }
                }
                if (!published) {
                    if (!rendered.isRecycled) rendered.recycle()
                    if (beforeBmp != null && !beforeBmp.isRecycled) beforeBmp.recycle()
                    return@launch
                }

                if (!highQuality) {
                    settlePreviewJob = viewModelScope.launch {
                        delay(180)
                        if (previewSeq.get() == jobSeq) {
                            schedulePreviewRender(highQuality = true)
                        }
                    }
                }
                if (refreshFilters) generateFilterThumbnails()
            } catch (_: CancellationException) {
                // F22：只有仍是当前最新任务才清理 previewRendering，绝不清掉新任务的忙碌态
                mutable.update { cur ->
                    if (previewSeq.get() == jobSeq) cur.copy(jobs = cur.jobs.copy(previewRendering = false)) else cur
                }
            } catch (_: OutOfMemoryError) {
                mutable.update { cur ->
                    if (previewSeq.get() == jobSeq) {
                        cur.copy(
                            jobs = cur.jobs.copy(previewRendering = false),
                            errorMessage = "预览内存不足，请减小画布或关闭部分图层。",
                            errorMessageId = messageSeq.incrementAndGet(),
                        )
                    } else cur
                }
            } catch (err: Exception) {
                KiyoriLogger.e("ImageEditor", "Preview render failed: ${err.javaClass.simpleName}: ${sanitizeLogMessage(err)}")
                mutable.update { cur ->
                    if (previewSeq.get() == jobSeq) {
                        cur.copy(
                            jobs = cur.jobs.copy(previewRendering = false),
                            errorMessage = sanitizeError(err),
                            errorMessageId = messageSeq.incrementAndGet(),
                        )
                    } else cur
                }
            }
        }
    }

    private fun generateFilterThumbnails() {
        val doc = state.value.effectiveDocument ?: return
        val baseHash = doc.filterPreviewBaseHash()
        if (baseHash == lastFilterBaseHash && state.value.filterThumbnails.size == BuiltInFilterPreset.entries.size) {
            return
        }
        val targetSession = state.value.sessionId
        val targetDocId = doc.documentId
        filterThumbJob?.cancel()
        filterThumbJob = viewModelScope.launch(Dispatchers.Default) {
            val map = linkedMapOf<String, Bitmap>()
            try {
                for (preset in BuiltInFilterPreset.entries) {
                    if (!isActive) {
                        map.values.forEach { if (!it.isRecycled) it.recycle() }
                        return@launch
                    }
                    val sampleDoc = doc.copy(filter = FilterPresetSpec(preset.id, 1f))
                    val plan = ImageRenderPlan.compile(sampleDoc, RenderPurpose.THUMBNAIL, maxPreviewEdge = 160, applyExportResize = false)
                    runCatching {
                        map[preset.id] = ImageRenderEngine.render(plan, draftStore::resolveAssetFile, files::decode, files::memory, { !isActive })
                    }
                }
                var accepted = false
                mutable.update { cur ->
                    accepted = false
                    val curDoc = cur.effectiveDocument
                    if (isActive && cur.sessionId == targetSession && curDoc?.documentId == targetDocId && curDoc.filterPreviewBaseHash() == baseHash) {
                        accepted = true
                        lastFilterBaseHash = baseHash
                        cur.copy(filterThumbnails = map)
                    } else cur
                }
                if (!accepted) {
                    map.values.forEach { if (!it.isRecycled) it.recycle() }
                }
            } catch (_: CancellationException) {
                map.values.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    // =========================================================================
    // 6. AI 超分（保留 RealSR 全链路 + 修复 F27 标注比例与 F28 不重复烤水印）
    // =========================================================================

    fun reloadModels() {
        if (state.value.jobs.downloadingModel || state.value.jobs.aiRunning) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val catalog = loadCatalog()
                val store = RealSrModels(getApplication(), catalog, taskStop::get)
                val installed = catalog.models.filter(store::ready).map { it.id }.toSet()
                val partial = catalog.models.filter { store.pendingBytes(it) > 0 }.map { it.id }.toSet()
                val defaultId = catalog.models.firstOrNull { it.id == state.value.selectedModelId }?.id
                    ?: catalog.models.firstOrNull { it.id == "models-Real-ESRGANv3-anime-x2" }?.id
                    ?: catalog.models.first().id
                mutable.update { it.copy(modelCatalog = catalog, installedModels = installed, partialModels = partial, selectedModelId = defaultId) }
            } catch (err: Exception) {
                KiyoriLogger.e("ImageEditor", "Model catalog load failed: ${err.javaClass.simpleName}: ${sanitizeLogMessage(err)}")
                emitError("模型目录无法读取，请重试或重新安装完整的 Kiyori 安装包。")
            }
        }
    }

    fun selectModel(model: RealSrModel) {
        if (state.value.jobs.aiRunning || state.value.jobs.downloadingModel) return
        val curOpt = state.value.srOptions
        val fixedBackend = if (model.engine != "mnn" && curOpt.backend == "opencl") "vulkan" else curOpt.backend
        val fixedTta = if (model.engine == "mnn") false else curOpt.tta
        mutable.update { it.copy(selectedModelId = model.id, srOptions = curOpt.copy(backend = fixedBackend, tta = fixedTta)) }
    }

    fun updateSrOptions(transform: (RealSrOptions) -> RealSrOptions) {
        if (state.value.jobs.aiRunning) return
        mutable.update { it.copy(srOptions = transform(it.srOptions)) }
    }

    fun installSelectedModel() {
        val catalog = state.value.modelCatalog ?: return
        val model = catalog.models.firstOrNull { it.id == state.value.selectedModelId } ?: return
        runExclusiveTask(kind = "download", initialStage = "下载 ${model.name}") {
            val models = RealSrModels(getApplication(), catalog, taskStop::get)
            try {
                models.install(model) { done, total ->
                    updateProgress("下载并校验模型 · ${imageBytes(done)} / ${imageBytes(total)}", done.toFloat() / total.coerceAtLeast(1L))
                }
            } finally {
                val installed = catalog.models.filter(models::ready).map { it.id }.toSet()
                val partial = catalog.models.filter { models.pendingBytes(it) > 0 }.map { it.id }.toSet()
                mutable.update { it.copy(installedModels = installed, partialModels = partial) }
            }
            emitStatus("模型已下载并通过 SHA-256 校验。")
        }
    }

    fun deleteSelectedModel() {
        val catalog = state.value.modelCatalog ?: return
        val model = catalog.models.firstOrNull { it.id == state.value.selectedModelId } ?: return
        runExclusiveTask(kind = "download", initialStage = "删除模型与断点") {
            val models = RealSrModels(getApplication(), catalog, taskStop::get)
            models.delete(model)
            val installed = catalog.models.filter(models::ready).map { it.id }.toSet()
            val partial = catalog.models.filter { models.pendingBytes(it) > 0 }.map { it.id }.toSet()
            mutable.update { it.copy(installedModels = installed, partialModels = partial) }
            emitStatus("已删除模型，可随时重新下载。")
        }
    }

    fun runAiUpscale(applyToComposite: Boolean = false) {
        if (state.value.jobs.hasBlockingOperation) return
        val doc = state.value.effectiveDocument ?: run {
            emitError("请先导入图片再执行 AI 超分。"); return
        }
        val missing = doc.findMissingAssets(draftStore::resolveAssetFile)
        if (missing.isNotEmpty()) {
            emitError("存在缺失素材（${missing.joinToString("、") { it.roleLabel }}），请先修复再执行 AI 超分。")
            return
        }
        val catalog = state.value.modelCatalog ?: run {
            emitError("模型目录尚未就绪。"); return
        }
        val model = catalog.models.firstOrNull { it.id == state.value.selectedModelId } ?: return
        if (model.id !in state.value.installedModels) {
            emitError("请先下载所选模型，再开始 AI 超分。"); return
        }
        val options = state.value.srOptions
        val frozenDoc = doc
        val targetSession = sessionId
        val targetDocId = frozenDoc.documentId
        val leaseKey = "ai-$sessionId-${UUID.randomUUID()}"
        draftStore.acquireAssetLease(leaseKey, frozenDoc.assets.keys)

        runExclusiveTask(kind = "ai", initialStage = "准备本地 AI 超分…") {
            try {
                val models = RealSrModels(getApplication(), catalog, taskStop::get)
                val targetBaseLayer = frozenDoc.baseLayer()
                val sourceAssetId = targetBaseLayer?.assetId
                val tempInputFile: File
                val inputSize: ImageSize
                var deleteTempInput = false

                if (!applyToComposite && sourceAssetId != null && frozenDoc.assets[sourceAssetId] != null) {
                    val asset = frozenDoc.assets.getValue(sourceAssetId)
                    tempInputFile = draftStore.resolveAssetFile(asset)
                    inputSize = asset.size
                } else {
                    updateProgress("正在合成当前画面供 AI 超分…", 0.05f)
                    val plan = ImageRenderPlan.compile(frozenDoc, RenderPurpose.EXPORT, applyExportResize = false)
                    val bmp = ImageRenderEngine.render(plan, draftStore::resolveAssetFile, files::decode, files::memory, taskStop::get, files::decodeRegionIfSupported)
                    try {
                        tempInputFile = files.encode(bmp, ImageOutputFormat.PNG, 100, Color.TRANSPARENT)
                        inputSize = ImageSize(bmp.width, bmp.height)
                        deleteTempInput = true
                    } finally { bmp.recycle() }
                }

                try {
                    val workbenchInput = WorkbenchImage(frozenDoc.documentId, tempInputFile, frozenDoc.name, inputSize, tempInputFile.length())
                    val result = srRunner.runWithAlphaPreservation(workbenchInput, model, models, options, files) { phase, frac ->
                        updateProgress(phase, frac)
                    }
                    try {
                        val derivedAsset = files.registerDerivedAsset(
                            sourceFile = result.product.file,
                            displayName = "${frozenDoc.name}_${model.scale}x",
                            assetsDir = draftStore.assetsDir,
                            sourceAssetId = sourceAssetId,
                            isDerivedFromAi = true,
                        )
                        val alphaNote = if (result.alphaInterpolated) "（透明通道已按双线性插值同步放大并保留）" else ""
                        withContext(Dispatchers.Main) {
                            // F21：校验文档身份未切换后才合并 AI 结果
                            if (state.value.sessionId != targetSession || state.value.document?.documentId != targetDocId) {
                                runCatching { draftStore.resolveAssetFile(derivedAsset).delete() }
                                return@withContext
                            }
                            applyAiUpscaleResultOnMain(derivedAsset, model, applyToComposite, alphaNote)
                        }
                    } finally {
                        result.product.file.delete()
                    }
                } finally {
                    if (deleteTempInput) tempInputFile.delete()
                }
            } finally {
                draftStore.releaseAssetLease(leaseKey)
            }
        }
    }

    /** 独立可测的 AI 超分结果合并逻辑（同步验证 F27 标注坐标等比迁移 & F28 合成不重复烤水印）。 */
    internal fun applyAiUpscaleResultOnMain(
        derivedAsset: EditorAsset,
        model: RealSrModel,
        applyToComposite: Boolean,
        alphaNote: String = "",
    ) {
        val beforeDoc = state.value.effectiveDocument ?: return
        val nextDoc = if (applyToComposite || beforeDoc.baseLayer() == null) {
            // F28：合成画面已烤入当前水印与调色/图层，重置 watermark 防止导出时重复叠加第二次水印！
            beforeDoc.copy(
                canvas = EditorCanvas(width = derivedAsset.width, height = derivedAsset.height, backgroundColorArgb = beforeDoc.canvas.backgroundColorArgb),
                assets = beforeDoc.assets + (derivedAsset.assetId to derivedAsset),
                layers = listOf(
                    EditorLayer.BaseImageLayer(
                        assetId = derivedAsset.assetId,
                        name = derivedAsset.displayName,
                        contentWidthDocUnits = derivedAsset.width.toFloat(),
                        contentHeightDocUnits = derivedAsset.height.toFloat(),
                    ),
                ),
                adjustments = ImageAdjustments(),
                curve = ToneCurveSpec(),
                hsl = HslAdjustmentSpec(),
                filter = FilterPresetSpec(),
                depthBlur = DepthBlurSpec(),
                watermark = WatermarkSpec(),
                collage = CollageSpec(),
                exportSettings = if (beforeDoc.exportSettings.explicitResize) beforeDoc.exportSettings else beforeDoc.exportSettings.copy(targetWidth = null, targetHeight = null),
            )
        } else {
            // F27：仅超分底图时，按真实倍率等比迁移画板与全部文字/形状/涂鸦/隐私/局部蒙版坐标与线宽！
            val base = beforeDoc.baseLayer()!!
            val oldBaseW = if (base.contentWidthDocUnits > 0f) base.contentWidthDocUnits else beforeDoc.canvas.width.coerceAtLeast(1).toFloat()
            val oldBaseH = if (base.contentHeightDocUnits > 0f) base.contentHeightDocUnits else beforeDoc.canvas.height.coerceAtLeast(1).toFloat()
            val scaleX = derivedAsset.width.toFloat() / oldBaseW.coerceAtLeast(1f)
            val scaleY = derivedAsset.height.toFloat() / oldBaseH.coerceAtLeast(1f)
            val newCanvasW = maxOf(1, (beforeDoc.canvas.width * scaleX).toInt())
            val newCanvasH = maxOf(1, (beforeDoc.canvas.height * scaleY).toInt())
            val scaledDoc = beforeDoc.scaleDocumentCoordinates(scaleX, scaleY)
            scaledDoc.copy(
                canvas = scaledDoc.canvas.copy(width = newCanvasW, height = newCanvasH),
                assets = scaledDoc.assets + (derivedAsset.assetId to derivedAsset),
                layers = scaledDoc.layers.map { l ->
                    if (l.id == base.id && l is EditorLayer.BaseImageLayer) {
                        l.copy(
                            assetId = derivedAsset.assetId,
                            name = derivedAsset.displayName,
                            contentWidthDocUnits = derivedAsset.width.toFloat(),
                            contentHeightDocUnits = derivedAsset.height.toFloat(),
                        )
                    } else l
                },
                exportSettings = if (scaledDoc.exportSettings.explicitResize) scaledDoc.exportSettings else scaledDoc.exportSettings.copy(targetWidth = null, targetHeight = null),
            )
        }
        commitSnapshot("AI 超分 ${model.scale}×（${model.name}）", beforeDoc, nextDoc)
        toolBaselineDoc = state.value.document
        schedulePreviewRender(highQuality = true, refreshBefore = true, refreshFilters = true)
        emitStatus("AI 超分完成：${derivedAsset.width} × ${derivedAsset.height}（${model.name}）$alphaNote")
    }

    // =========================================================================
    // 7. 冻结导出闭环（相册 / SAF / 分享 / 外部调用方返回，F29/F33/F36）
    // =========================================================================

    fun updateExportSettings(transform: (ExportSettings) -> ExportSettings) {
        if (state.value.jobs.hasBlockingOperation) return
        val doc = state.value.effectiveDocument ?: return
        var nextSettings = transform(doc.exportSettings)
        // F33：切换为无损格式（PNG / API 30+ WebP 无损）时自动清理隐藏的 targetMaxBytes，避免隐藏约束残留
        val isLossless = nextSettings.format == ImageOutputFormat.PNG ||
            (nextSettings.format == ImageOutputFormat.WEBP && nextSettings.webpLossless && Build.VERSION.SDK_INT >= 30)
        if (isLossless && nextSettings.targetMaxBytes != null) {
            nextSettings = nextSettings.copy(targetMaxBytes = null)
        }
        if (state.value.draftDocument != null) {
            mutable.update { it.copy(draftDocument = doc.copy(exportSettings = nextSettings)) }
        } else {
            val nextDoc = stampPersistGen(doc.copy(exportSettings = nextSettings))
            mutable.update { it.copy(document = nextDoc) }
            scheduleAutoSave(nextDoc)
        }
    }

    /** 一键压缩快捷设置：JPEG 80% 跟随当前自然像素（不悄悄缩图）。 */
    fun applyOneTapCompressionPreset() {
        val doc = state.value.effectiveDocument ?: return
        val natural = EditorCoordinateMath.effectiveDocumentSize(doc.canvas)
        updateExportSettings {
            it.copy(
                format = ImageOutputFormat.JPEG,
                quality = 80,
                webpLossless = false,
                resizeMode = ImageResizeMode.PIXELS,
                explicitResize = false,
                targetWidth = null,
                targetHeight = null,
                targetPercent = 100,
                targetMaxBytes = null,
            )
        }
        emitStatus("已应用一键压缩：JPEG 80% 品质、保持原始像素（${natural.width} × ${natural.height}）。")
    }

    fun exportToGallery() {
        if (Build.VERSION.SDK_INT < 29) {
            emitError("Android 8–9 请使用“另存为”选择导出位置。")
            return
        }
        exportDocumentFrozen(targetLabel = "Pictures/Kiyori/Images") { product, doc ->
            files.save(product, doc.exportSettings.outputName.ifBlank { doc.name })
        }
    }

    fun exportToSaf(uri: Uri) {
        exportDocumentFrozen(targetLabel = "选定位置") { product, _ ->
            try {
                files.write(product, uri)
                uri
            } catch (failure: Throwable) {
                val removed = runCatching { DocumentsContract.deleteDocument(getApplication<Application>().contentResolver, uri) }.getOrDefault(false)
                if (!removed) throw IllegalStateException("导出失败，未完成的文档无法自动清理，请在所选目录检查。", failure)
                throw failure
            }
        }
    }

    /** F36：先完成编码、写入、本地状态与草稿记账，最后才交付结果 Intent 并结束外部调用 Activity。 */
    fun exportToCallerOutput(callerUri: Uri, onReadyToReturn: (Intent) -> Unit) {
        var readyIntent: Intent? = null
        exportDocumentFrozen(
            targetLabel = "外部调用目标",
            onAfterStateCommitted = {
                readyIntent?.let(onReadyToReturn)
            },
        ) { product, _ ->
            // 外部已有文档归调用方所有：失败时绝不删除 callerUri！
            files.writeFileToUri(product.file, callerUri)
            readyIntent = Intent().apply {
                setDataAndType(callerUri, product.format.mime)
                clipData = ClipData.newRawUri("编辑结果", callerUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            callerUri
        }
    }

    /** F36：先完成副本复制、本地状态与草稿落盘，最后才向调用方交付只读 FileProvider URI。 */
    fun exportCopyForCallerResult(onReadyToReturn: (Intent) -> Unit) {
        var readyIntent: Intent? = null
        exportDocumentFrozen(
            targetLabel = "返回只读副本",
            onAfterStateCommitted = {
                readyIntent?.let(onReadyToReturn)
            },
        ) { product, _ ->
            shareDir.mkdirs()
            val copy = File(shareDir, "edit-result-${UUID.randomUUID()}.${product.format.extension}")
            product.file.copyTo(copy, overwrite = true)
            val context = getApplication<Application>()
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
            readyIntent = Intent().apply {
                setDataAndType(uri, product.format.mime)
                clipData = ClipData.newRawUri("编辑结果", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            uri
        }
    }

    fun exportAndShare(onShareStarted: () -> Unit = {}) {
        val context = getApplication<Application>()
        exportDocumentFrozen(targetLabel = "系统分享（未自动存入相册）", markExported = false) { product, _ ->
            shareDir.mkdirs()
            val copy = File(shareDir, "share-${UUID.randomUUID()}.${product.format.extension}")
            var handedOff = false
            try {
                product.file.copyTo(copy, overwrite = true)
                files.checkCancelled()
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
                withContext(Dispatchers.Main) {
                    onShareStarted()
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = product.format.mime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newRawUri("图片", uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "分享图片").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    handedOff = true
                }
                uri
            } finally {
                if (!handedOff) copy.delete()
            }
        }
    }

    private fun exportDocumentFrozen(
        targetLabel: String,
        markExported: Boolean = true,
        onAfterStateCommitted: (() -> Unit)? = null,
        deliver: suspend (ImageProduct, ImageEditorDocument) -> Uri?,
    ) {
        if (state.value.jobs.hasBlockingOperation) return
        if (state.value.draftDocument != null) {
            if (!applyToolDraft("导出前应用编辑")) return
        }
        val baseDoc = state.value.document ?: return
        // F29：导出前完整校验底图/贴图/拼图/图片水印素材文件，绝不静默跳过缺失原图后宣称成功
        val missing = baseDoc.findMissingAssets(draftStore::resolveAssetFile)
        if (missing.isNotEmpty()) {
            emitError("无法导出：缺少 ${missing.joinToString("、") { "${it.roleLabel}（${it.displayName}）" }}，请替换素材或删除对应项后再试。")
            return
        }
        val frozenTimestamp = if (baseDoc.watermark.enabled && baseDoc.watermark.includeTimestamp) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        } else baseDoc.watermark.frozenTimestampText
        val frozenDoc = baseDoc.copy(watermark = baseDoc.watermark.copy(frozenTimestampText = frozenTimestamp))
        val frozenRev = frozenDoc.revision
        val frozenHash = baseDoc.contentHash()
        val leaseKey = "export-$sessionId-${UUID.randomUUID()}"
        draftStore.acquireAssetLease(leaseKey, frozenDoc.assets.keys)

        runExclusiveTask(kind = "export", initialStage = "正在按原分辨率渲染导出…", exportingRevision = frozenRev) {
            try {
                val plan = ImageRenderPlan.compile(frozenDoc, RenderPurpose.EXPORT, applyExportResize = true)
                updateProgress("渲染图像（${plan.finalOutputSize.width} × ${plan.finalOutputSize.height}）…", 0.35f)
                val rendered = ImageRenderEngine.render(
                    plan = plan,
                    assetFileProvider = draftStore::resolveAssetFile,
                    decodeAsset = files::decode,
                    checkMemory = files::memory,
                    cancelled = taskStop::get,
                    decodeRegion = files::decodeRegionIfSupported,
                )
                val encodedResult: EncodedImageResult
                try {
                    updateProgress("正在编码 ${frozenDoc.exportSettings.format.title}…", 0.72f)
                    encodedResult = files.encodeWithOptions(
                        bitmap = rendered,
                        format = frozenDoc.exportSettings.format,
                        quality = frozenDoc.exportSettings.quality,
                        webpLossless = frozenDoc.exportSettings.webpLossless,
                        background = frozenDoc.exportSettings.backgroundColorArgb,
                        targetMaxBytes = frozenDoc.exportSettings.targetMaxBytes,
                        outputDir = sessionCacheDir,
                        onProgress = { msg -> updateProgress(msg, 0.80f) },
                    )
                } finally {
                    rendered.recycle()
                }

                if (frozenDoc.exportSettings.keepBasicExif && encodedResult.format == ImageOutputFormat.JPEG) {
                    val baseAsset = frozenDoc.baseLayer()?.assetId?.let { frozenDoc.assets[it] }
                    if (baseAsset != null) {
                        val srcFile = draftStore.resolveAssetFile(baseAsset)
                        ImageFiles.copyNonSensitiveExif(srcFile, encodedResult.file, encodedResult.size.width, encodedResult.size.height)
                    }
                }

                val product = ImageProduct(
                    file = encodedResult.file,
                    size = encodedResult.size,
                    format = encodedResult.format,
                    sourceBytes = frozenDoc.assets.values.sumOf { it.bytes },
                    label = frozenDoc.name,
                )
                updateProgress("正在写入 $targetLabel…", 0.90f)
                val deliveredUri = deliver(product, frozenDoc)

                // 先在主线程更新已导出记账并在后台落盘草稿，再回调外部返回结束 Activity（F36）
                var docToPersist: ImageEditorDocument? = null
                withContext(Dispatchers.Main) {
                    val outcome = ExportOutcomeInfo(
                        exportedRevision = frozenRev,
                        file = encodedResult.file,
                        size = encodedResult.size,
                        format = encodedResult.format,
                        bytes = encodedResult.bytes,
                        targetLabel = targetLabel,
                        returnedContentUri = deliveredUri,
                        note = encodedResult.targetSizeNote,
                    )
                    mutable.update { old ->
                        val updatedDoc = if (markExported && old.document?.documentId == frozenDoc.documentId) {
                            stampPersistGen(old.document.copy(lastExportedRevision = frozenRev, lastExportedContentHash = frozenHash))
                                .also { docToPersist = it }
                        } else old.document
                        old.copy(
                            document = updatedDoc,
                            lastExport = outcome,
                            cleanBaselineContentHash = if (markExported) frozenHash else old.cleanBaselineContentHash,
                        )
                    }
                    val sizeText = "${encodedResult.size.width} × ${encodedResult.size.height} · ${encodedResult.format.title} · ${imageBytes(encodedResult.bytes)}"
                    emitStatus("导出完成：$targetLabel（$sizeText）${encodedResult.targetSizeNote?.let { " · $it" }.orEmpty()}")
                }
                docToPersist?.let { snapshot ->
                    val session = draftSession
                    if (session == null || !persistDraftInternal(session, snapshot)) {
                        emitError("导出文件已生成，但草稿未能提交。请检查草稿后再离开。")
                        return@runExclusiveTask
                    }
                }
                if (onAfterStateCommitted != null) {
                    withContext(Dispatchers.Main) { onAfterStateCommitted() }
                }
            } finally {
                draftStore.releaseAssetLease(leaseKey)
            }
        }
    }

    // =========================================================================
    // 8. 批量处理模式（全版本 SAF/相册/分享交付、参数指纹、崩溃窗口待核实，F31/F32）
    // =========================================================================

    private fun computeBatchParamsFingerprint(st: ImageEditorUiState): String {
        val raw = buildString {
            append(st.batchResizeMode.name).append('|')
            append(st.batchWidth).append('|').append(st.batchHeight).append('|')
            append(st.batchPercent).append('|').append(st.batchRatioLocked).append('|')
            append(st.batchWidthChanged).append('|').append(st.batchFormat.name).append('|')
            append(st.batchQuality).append('|').append(st.batchWebpLossless).append('|')
            append(st.batchBackground).append('|').append(st.batchApplyAdjustments).append('|')
            append(st.batchApplyWatermark).append('|')
            if (st.batchApplyAdjustments || st.batchApplyWatermark) {
                append(st.document?.contentHash().orEmpty())
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    private fun persistBatchQueueAsync() {
        val st = state.value
        val snapshot = PersistedBatchQueue(
            batchId = st.batchId,
            paramsFingerprint = computeBatchParamsFingerprint(st),
            items = st.batchItems.map { item ->
                PersistedBatchItem(
                    id = item.id,
                    asset = item.asset,
                    exportedToGallery = item.exportedToGallery,
                    exportedTargetUri = item.exportedTargetUri,
                    uncertainPublish = item.status == BatchItemStatus.PENDING_VERIFICATION,
                )
            },
            updatedAtMs = System.currentTimeMillis(),
        )
        viewModelScope.launch(Dispatchers.IO) {
            if (snapshot.items.isEmpty()) draftStore.clearBatchQueue()
            else draftStore.saveBatchQueue(snapshot)
        }
    }

    private fun addAssetsToBatch(assets: List<EditorAsset>, note: String) {
        val existing = state.value.batchItems
        val spaceLeft = (24 - existing.size).coerceAtLeast(0)
        val toAdd = assets.take(spaceLeft).map { BatchQueueItem(id = UUID.randomUUID().toString(), asset = it) }
        val combined = existing + toAdd
        val firstSize = combined.firstOrNull()?.asset?.size
        mutable.update {
            it.copy(
                activeTool = EditorToolCategory.BATCH,
                batchItems = combined,
                batchWidth = if (it.batchWidth.isBlank() && firstSize != null) firstSize.width.toString() else it.batchWidth,
                batchHeight = if (it.batchHeight.isBlank() && firstSize != null) firstSize.height.toString() else it.batchHeight,
            )
        }
        emitStatus(note)
        draftStore.acquireAssetLease(batchLeaseId, combined.map { it.asset.assetId }.toSet())
        persistBatchQueueAsync()
        syncSavedState()
    }

    fun removeBatchItem(itemId: String) {
        if (state.value.jobs.batchRunning) return
        val next = state.value.batchItems.filterNot { it.id == itemId }
        mutable.update { it.copy(batchItems = next) }
        draftStore.acquireAssetLease(batchLeaseId, next.map { it.asset.assetId }.toSet())
        persistBatchQueueAsync()
    }

    fun clearBatchItems() {
        if (state.value.jobs.batchRunning) return
        val newBatchId = UUID.randomUUID().toString()
        mutable.update { it.copy(batchItems = emptyList(), batchId = newBatchId) }
        draftStore.releaseAssetLease(batchLeaseId)
        persistBatchQueueAsync()
        syncSavedState()
    }

    /** F32：修改批量导出参数时重置发布身份，防止参数变化后仍按旧 batchId 跳过已发布项！ */
    fun updateBatchSettings(transform: (ImageEditorUiState) -> ImageEditorUiState) {
        if (state.value.jobs.batchRunning) return
        val beforeFp = computeBatchParamsFingerprint(state.value)
        mutable.update(transform)
        val afterFp = computeBatchParamsFingerprint(state.value)
        if (beforeFp != afterFp) {
            val freshBatchId = UUID.randomUUID().toString()
            mutable.update { st ->
                st.copy(
                    batchId = freshBatchId,
                    batchItems = st.batchItems.map { item ->
                        item.copy(
                            status = BatchItemStatus.PENDING,
                            exportedToGallery = false,
                            exportedTargetUri = null,
                            outputFile = null,
                            outputBytes = null,
                            error = null,
                        )
                    },
                )
            }
            persistBatchQueueAsync()
            syncSavedState()
        }
    }

    fun validateBatch(): Result<List<ImageSize>> {
        val st = state.value
        val originals = st.batchItems.map { it.asset.size }
        return runCatching {
            ImageGeometry.resizeBatchUnified(
                originals = originals,
                mode = st.batchResizeMode,
                width = st.batchWidth,
                height = st.batchHeight,
                percent = st.batchPercent,
                locked = st.batchRatioLocked,
                widthChanged = st.batchWidthChanged,
            )
        }
    }

    /**
     * 批量处理与交付：
     * - Android 10+ 支持直接发布到相册 Pictures/Kiyori/Images；
     * - 所有版本（含 Android 8–9，F31）均支持传目标 SAF 目录树 URI（targetTreeUri）直接批量保存，以及逐项另存或分享全部结果；
     * - F32：参数指纹隔离、inFlightItemId 崩溃窗口记账、取消如实报告“批量已取消”。
     */
    fun runBatchExport(
        saveToGallery: Boolean = Build.VERSION.SDK_INT >= 29,
        targetTreeUri: Uri? = null,
    ) {
        val st = state.value
        if (st.batchItems.isEmpty()) {
            emitError("批量队列为空，请先选择图片。"); return
        }
        val targets = validateBatch().getOrElse { err ->
            emitError(err.message ?: "批量参数无效。"); return
        }
        val itemsSnapshot = st.batchItems.toList()
        val format = st.batchFormat
        val quality = st.batchQuality
        val webpLossless = st.batchWebpLossless
        val bg = st.batchBackground
        val batchId = st.batchId
        val paramsFp = computeBatchParamsFingerprint(st)
        val activeDoc = st.document
        val applyAdj = st.batchApplyAdjustments && activeDoc != null
        val applyWm = st.batchApplyWatermark && activeDoc != null && activeDoc.watermark.enabled
        val frozenTimestamp = if (applyWm && activeDoc.watermark.includeTimestamp) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        } else ""

        val deliverToDestination = targetTreeUri != null || (saveToGallery && Build.VERSION.SDK_INT >= 29)

        runExclusiveTask(kind = "batch", initialStage = "正在批量处理 ${itemsSnapshot.size} 张图片…") {
            val loadedLedger = draftStore.loadBatchLedger(batchId)?.takeIf { it.paramsFingerprint == paramsFp }
            val publishedIds = (loadedLedger?.publishedItemIds ?: emptySet()).toMutableSet()
            val uncertainIds = (loadedLedger?.uncertainItemIds ?: emptySet()).toMutableSet()
            if (loadedLedger?.inFlightItemId != null) {
                uncertainIds.add(loadedLedger.inFlightItemId)
            }
            var successCount = 0
            var failCount = 0
            var cancelCount = 0
            var skippedCount = 0
            var wasCancelled = false

            itemsSnapshot.forEachIndexed { idx, item ->
                if (taskStop.get()) {
                    wasCancelled = true
                    cancelCount++
                    mutable.update { old ->
                        old.copy(batchItems = old.batchItems.map {
                            if (it.id == item.id && (it.status == BatchItemStatus.PENDING || it.status == BatchItemStatus.RUNNING)) {
                                it.copy(status = BatchItemStatus.CANCELLED)
                            } else it
                        })
                    }
                    return@forEachIndexed
                }
                if (deliverToDestination && (item.exportedToGallery || item.id in publishedIds)) {
                    skippedCount++
                    successCount++
                    return@forEachIndexed
                }
                val targetSize = targets[idx]
                updateProgress("批量处理 ${idx + 1} / ${itemsSnapshot.size} · ${item.asset.displayName}", idx.toFloat() / itemsSnapshot.size)
                mutable.update { old ->
                    old.copy(batchItems = old.batchItems.map { if (it.id == item.id) it.copy(status = BatchItemStatus.RUNNING, targetSize = targetSize, error = null) else it })
                }
                try {
                    val tempDoc = ImageEditorDocument(
                        documentId = "batch-${item.id}",
                        name = item.asset.displayName.substringBeforeLast('.'),
                        canvas = EditorCanvas(width = item.asset.width, height = item.asset.height, backgroundColorArgb = Color.TRANSPARENT),
                        assets = mapOf(item.asset.assetId to item.asset) + (activeDoc?.watermark?.imageAssetId?.let { id -> activeDoc.assets[id]?.let { mapOf(id to it) } }.orEmpty()),
                        layers = listOf(EditorLayer.BaseImageLayer(assetId = item.asset.assetId, contentWidthDocUnits = item.asset.width.toFloat(), contentHeightDocUnits = item.asset.height.toFloat())),
                        adjustments = if (applyAdj) activeDoc.adjustments else ImageAdjustments(),
                        curve = if (applyAdj) activeDoc.curve else ToneCurveSpec(),
                        hsl = if (applyAdj) activeDoc.hsl else HslAdjustmentSpec(),
                        filter = if (applyAdj) activeDoc.filter else FilterPresetSpec(),
                        watermark = if (applyWm) activeDoc.watermark.copy(frozenTimestampText = frozenTimestamp) else WatermarkSpec(),
                    )
                    val missing = tempDoc.findMissingAssets(draftStore::resolveAssetFile)
                    if (missing.isNotEmpty()) {
                        throw IllegalStateException("素材缺失：${missing.joinToString("、") { it.displayName }}")
                    }
                    val plan = ImageRenderPlan.compile(tempDoc, RenderPurpose.EXPORT, applyExportResize = false, overrideOutputSize = targetSize)
                    val bmp = ImageRenderEngine.render(plan, draftStore::resolveAssetFile, files::decode, files::memory, taskStop::get, files::decodeRegionIfSupported)
                    val encoded = try {
                        files.encodeWithOptions(bmp, format, quality, webpLossless, bg, null, sessionCacheDir)
                    } finally { bmp.recycle() }

                    var published = false
                    var targetUriString: String? = null
                    if (targetTreeUri != null) {
                        draftStore.saveBatchLedger(BatchExportLedger(batchId, paramsFp, publishedIds.toSet(), inFlightItemId = item.id, uncertainItemIds = uncertainIds.toSet()))
                        val baseName = "${item.asset.displayName.substringBeforeLast('.').ifBlank { "image_${idx + 1}" }}_batch.${format.extension}"
                        val createdUri = files.writeToDocumentTree(targetTreeUri, encoded.file, baseName, format.mime)
                        targetUriString = createdUri.toString()
                        published = true
                        publishedIds.add(item.id)
                        uncertainIds.remove(item.id)
                        draftStore.saveBatchLedger(BatchExportLedger(batchId, paramsFp, publishedIds.toSet(), inFlightItemId = null, uncertainItemIds = uncertainIds.toSet()))
                    } else if (saveToGallery && Build.VERSION.SDK_INT >= 29) {
                        draftStore.saveBatchLedger(BatchExportLedger(batchId, paramsFp, publishedIds.toSet(), inFlightItemId = item.id, uncertainItemIds = uncertainIds.toSet()))
                        val product = ImageProduct(encoded.file, encoded.size, format, item.asset.bytes, item.asset.displayName)
                        val savedUri = files.save(product, "${item.asset.displayName.substringBeforeLast('.')}_batch")
                        targetUriString = savedUri.toString()
                        published = true
                        publishedIds.add(item.id)
                        uncertainIds.remove(item.id)
                        draftStore.saveBatchLedger(BatchExportLedger(batchId, paramsFp, publishedIds.toSet(), inFlightItemId = null, uncertainItemIds = uncertainIds.toSet()))
                    }
                    successCount++
                    mutable.update { old ->
                        old.copy(batchItems = old.batchItems.map {
                            if (it.id == item.id) {
                                it.copy(
                                    status = if (published) BatchItemStatus.PUBLISHED else BatchItemStatus.DONE,
                                    outputFile = encoded.file,
                                    outputBytes = encoded.bytes,
                                    exportedToGallery = published,
                                    exportedTargetUri = targetUriString,
                                    error = null,
                                )
                            } else it
                        })
                    }
                } catch (_: CancellationException) {
                    wasCancelled = true
                    cancelCount++
                    mutable.update { old ->
                        old.copy(batchItems = old.batchItems.map { if (it.id == item.id) it.copy(status = BatchItemStatus.CANCELLED) else it })
                    }
                } catch (err: Exception) {
                    failCount++
                    mutable.update { old ->
                        old.copy(batchItems = old.batchItems.map { if (it.id == item.id) it.copy(status = BatchItemStatus.FAILED, error = sanitizeError(err)) else it })
                    }
                }
            }
            persistBatchQueueAsync()
            val summary = when {
                wasCancelled -> "批量已取消：已完成 $successCount 张，已取消 $cancelCount 张，失败 $failCount 张。"
                deliverToDestination -> "批量导出完成：成功 $successCount 张（跳过已导出 $skippedCount 张），失败 $failCount 张。"
                else -> "批量处理完成（待保存/分享）：已生成 $successCount 张，失败 $failCount 张。请选择目录保存或分享。"
            }
            emitStatus(summary)
        }
    }

    /** F31：将单个已处理的批量项另存到用户指定的 SAF URI（支持 Android 8–9 及自定义目录）。 */
    fun saveBatchItemToSaf(itemId: String, uri: Uri) {
        val item = state.value.batchItems.firstOrNull { it.id == itemId } ?: return
        val file = item.outputFile?.takeIf { it.isFile } ?: run {
            emitError("该项尚未生成处理结果，请先执行批量处理。"); return
        }
        runExclusiveTask(kind = "export", initialStage = "正在保存批量项…") {
            files.writeFileToUri(file, uri)
            mutable.update { old ->
                old.copy(batchItems = old.batchItems.map {
                    if (it.id == itemId) it.copy(status = BatchItemStatus.PUBLISHED, exportedToGallery = true, exportedTargetUri = uri.toString()) else it
                })
            }
            persistBatchQueueAsync()
            emitStatus("已保存 ${item.asset.displayName} 到选定位置。")
        }
    }

    /** F31：将全部已处理的批量结果复制至独立分享目录并通过系统多图分享交付用户（全版本可用）。 */
    fun shareProcessedBatchResults(onShareStarted: () -> Unit = {}) {
        val ready = state.value.batchItems.filter { it.outputFile?.isFile == true }
        if (ready.isEmpty()) {
            emitError("暂无可分享的批量结果，请先执行批量处理。"); return
        }
        val context = getApplication<Application>()
        val format = state.value.batchFormat
        runExclusiveTask(kind = "export", initialStage = "正在准备分享 ${ready.size} 张结果…") {
            shareDir.mkdirs()
            val uris = ArrayList<Uri>()
            val copies = mutableListOf<File>()
            var handedOff = false
            try {
                ready.forEach { item ->
                    files.checkCancelled()
                    val copy = File(shareDir, "batch-share-${UUID.randomUUID()}.${format.extension}")
                    item.outputFile!!.copyTo(copy, overwrite = true)
                    copies += copy
                    uris += FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
                }
                withContext(Dispatchers.Main) {
                    onShareStarted()
                    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                        type = format.mime
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                        clipData = ClipData.newRawUri("批量图片", uris.first()).apply {
                            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
                        }
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "分享批量结果（${uris.size} 张）").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    handedOff = true
                }
                emitStatus("已调起系统分享（${uris.size} 张独立只读副本）。")
            } finally {
                if (!handedOff) copies.forEach { it.delete() }
            }
        }
    }

    // =========================================================================
    // 9. 任务调度、取消与生命周期（F03/F21/F23）
    // =========================================================================

    fun cancelActiveTask() {
        if (!state.value.jobs.hasBlockingOperation || state.value.jobs.savingDraft) return
        taskStop.set(true)
        srRunner.cancel()
        mutable.update { it.copy(jobs = it.jobs.copy(cancelling = true, stage = "正在取消并等待清理…")) }
    }

    /** 区分短暂离开（选图/SAF/分享触发 ON_STOP）与真正退出：选图或分享期间不取消编辑；真正离开时保存当前可见草案（F03）。 */
    fun onHostStopped(systemPickerOrShareActive: Boolean) {
        if (systemPickerOrShareActive || state.value.jobs.savingDraft || state.value.jobs.importing) return
        state.value.effectiveDocument?.let { visibleDoc ->
            val session = draftSession ?: return@let
            val snapshot = stampPersistGen(visibleDoc)
            viewModelScope.launch(Dispatchers.IO) { persistDraftInternal(session, snapshot) }
        }
        if (state.value.jobs.downloadingModel) {
            cancelActiveTask()
        }
    }

    private fun updateProgress(stage: String, progress: Float?) {
        if (!taskStop.get()) {
            mutable.update { it.copy(jobs = it.jobs.copy(stage = stage, progress = progress?.coerceIn(0f, 1f))) }
        }
    }

    private fun runExclusiveTask(
        kind: String,
        initialStage: String,
        exportingRevision: Long? = null,
        block: suspend () -> Unit,
    ) {
        if (state.value.jobs.hasBlockingOperation) return
        taskStop.set(false)
        mutable.update {
            it.copy(
                errorMessage = null,
                jobs = it.jobs.copy(
                    importing = kind == "import",
                    aiRunning = kind == "ai",
                    downloadingModel = kind == "download",
                    exporting = kind == "export",
                    batchRunning = kind == "batch",
                    cancelling = false,
                    stage = initialStage,
                    progress = null,
                    exportingRevision = exportingRevision,
                ),
            )
        }
        activeTaskJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (_: CancellationException) {
                emitStatus("已取消，当前文档和已完成项已保留。")
            } catch (_: OutOfMemoryError) {
                emitError("可用内存不足，请降低输出像素、分块大小或减少图层后重试。")
            } catch (err: Exception) {
                KiyoriLogger.e("ImageEditor", "$kind failed: ${err.javaClass.simpleName}: ${sanitizeLogMessage(err)}")
                if (taskStop.get()) emitStatus("操作已取消。") else emitError(sanitizeError(err))
            } finally {
                mutable.update {
                    it.copy(
                        jobs = it.jobs.copy(
                            importing = false,
                            aiRunning = false,
                            downloadingModel = false,
                            exporting = false,
                            batchRunning = false,
                            cancelling = false,
                            progress = null,
                            exportingRevision = null,
                        ),
                    )
                }
            }
        }
    }

    private fun sanitizeLogMessage(failure: Throwable): String {
        val raw = failure.message.orEmpty()
            .replace(Regex("content://\\S+"), "<content-uri>")
            .replace(Regex("/data/\\S+"), "<private-path>")
            .replace(Regex("/storage/\\S+"), "<storage-path>")
        return raw.take(240)
    }

    private fun sanitizeError(failure: Throwable): String {
        val raw = failure.message?.takeUnless { it.contains("/data/") || it.contains("content://") }?.take(400)
        return raw ?: "操作失败（${failure.javaClass.simpleName}），请检查文件权限、格式与可用空间。"
    }

    override fun onCleared() {
        taskStop.set(true)
        srRunner.cancel()
        previewJob?.cancel()
        settlePreviewJob?.cancel()
        filterThumbJob?.cancel()
        autoSaveJob?.cancel()
        val running = activeTaskJob
        // F03：退出清理同样持久化当前屏幕可见有效文档（含未应用草案）
        val session = draftSession
        val docToFlush = state.value.effectiveDocument?.let(::stampPersistGen)
        CoroutineScope(Dispatchers.IO).launch {
            running?.join()
            if (session != null && docToFlush != null) {
                runCatching { persistDraftInternal(session, docToFlush, renderThumbnail = false) }
            }
            draftStore.releaseAssetLease(undoLeaseId)
            draftStore.releaseAssetLease(batchLeaseId)
            sessionCacheDir.deleteRecursively()
        }
    }

    companion object {
        private const val KEY_ACTIVE_DOC_ID = "image_editor.active_doc_id"
        private const val KEY_ACTIVE_TOOL = "image_editor.active_tool"
        private const val KEY_SELECTED_LAYER_ID = "image_editor.selected_layer_id"
        private const val KEY_BATCH_ID = "image_editor.batch_id"
        private const val KEY_CONSUMED_REQUESTS = "image_editor.consumed_requests"
    }
}

internal fun imageBytes(bytes: Long): String =
    if (bytes < 1024 * 1024) "%.1f KiB".format(Locale.ROOT, bytes / 1024.0)
    else "%.1f MiB".format(Locale.ROOT, bytes / (1024.0 * 1024.0))
