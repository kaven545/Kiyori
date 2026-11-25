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
import androidx.lifecycle.viewModelScope
import com.kiyori.data.imageprocessing.*
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.runtime.imageprocessing.RealSrOptions
import com.kiyori.runtime.imageprocessing.RealSrRunner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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
    DONE("已完成"),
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
    val error: String? = null,
)

internal data class EditorJobsState(
    val importing: Boolean = false,
    val previewRendering: Boolean = false,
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
        get() = importing || aiRunning || downloadingModel || exporting || batchRunning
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
    val lastExport: ExportOutcomeInfo? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val lastDraftSaveError: String? = null,
    val draftSavedRevision: Long? = null,
    val activeEyedropperTarget: String? = null,
    val sampledColorArgb: Int? = null,
) {
    /** 当前应展示在画布上的有效文档（工具草案优先于已提交文档）。 */
    val effectiveDocument: ImageEditorDocument? get() = draftDocument ?: document
    val hasUncommittedToolDraft: Boolean get() = draftDocument != null
    val hasUnsavedExportChanges: Boolean
        get() = document != null && !document.isExportedUpToDate
}

/**
 * Kiyori 统一图片编辑器唯一状态所有者。
 *
 * 所有入口（工具箱、旧三工具兼容路由、内置图库、外部 ACTION_EDIT / 分享）共享此文档模型、
 * 命令历史、单一渲染计划、本地草稿存储与冻结导出生命周期。
 */
internal class ImageEditorViewModel(
    application: Application,
    private val initialTool: EditorToolCategory? = null,
    private val loadCatalog: () -> RealSrCatalog = { RealSrCatalog.read(application) },
    private val draftStoreOverride: ImageDraftStore? = null,
) : AndroidViewModel(application) {

    private val mutable = MutableStateFlow(ImageEditorUiState(activeTool = initialTool))
    val state = mutable.asStateFlow()

    val draftStore: ImageDraftStore = draftStoreOverride ?: ImageDraftStore(
        draftsDir = KiyoriPaths.imageEditorDraftsDir(application),
        assetsDir = KiyoriPaths.imageEditorAssetsDir(application),
        presetsDir = KiyoriPaths.imageEditorPresetsDir(application),
    )

    private val sessionCacheDir = KiyoriPaths.imageProcessingSessionDir(application)
    private val shareDir = KiyoriPaths.imageProcessingShareDir(application)
    private val taskStop = AtomicBoolean(false)
    private val files = ImageFiles(application, sessionCacheDir, taskStop::get)
    private val srRunner = RealSrRunner(application, taskStop::get)

    private val undoStack = ArrayDeque<HistorySnapshot>()
    private val redoStack = ArrayDeque<HistorySnapshot>()
    private val maxHistorySteps = 50
    private val consumedRequestIds = HashSet<String>()

    private var previewJob: Job? = null
    private var settlePreviewJob: Job? = null
    private var filterThumbJob: Job? = null
    private var autoSaveJob: Job? = null
    private var activeTaskJob: Job? = null

    private val previewSeq = AtomicLong(0L)
    private val draftSeq = AtomicLong(0L)
    private var toolBaselineDoc: ImageEditorDocument? = null
    private var compareSourceAssetId: String? = null
    private var batchLeaseId = "batch-lease"
    private val undoLeaseId = "undo-lease"

    init {
        refreshDraftsAndPresets()
        viewModelScope.launch(Dispatchers.IO) {
            ImageFiles.cleanupExpiredShareCopies(shareDir)
        }
        if (initialTool == EditorToolCategory.UPSCALE) {
            reloadModels()
        }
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
    // 1. 导入、新建画布、拼图与外部请求冲突仲裁
    // =========================================================================

    fun handleExternalRequest(request: ExternalEditorRequest) {
        if (request.requestId in consumedRequestIds) return
        val currentDoc = state.value.document
        if (currentDoc != null && !currentDoc.isExportedUpToDate) {
            mutable.update { it.copy(pendingExternalConflict = request) }
            return
        }
        consumeExternalRequest(request, asOverlay = false)
    }

    fun resolveExternalConflict(choice: String) {
        val req = state.value.pendingExternalConflict ?: return
        mutable.update { it.copy(pendingExternalConflict = null) }
        when (choice) {
            "save_and_open" -> {
                saveCurrentDraftNow()
                consumeExternalRequest(req, asOverlay = false)
            }
            "add_overlay" -> consumeExternalRequest(req, asOverlay = true)
            else -> consumedRequestIds.add(req.requestId)
        }
    }

    private fun consumeExternalRequest(request: ExternalEditorRequest, asOverlay: Boolean) {
        consumedRequestIds.add(request.requestId)
        if (!asOverlay) {
            mutable.update { it.copy(externalRequest = request) }
        }
        when (request.mode) {
            ExternalEntryMode.GALLERY_EDIT -> {
                val path = request.internalFilePath
                if (path != null) {
                    importTrustedInternalFile(File(path), request.displayName, asOverlay)
                } else if (request.uris.isNotEmpty()) {
                    importUris(request.uris, openAsCollage = false, asOverlay = asOverlay)
                }
            }
            ExternalEntryMode.ACTION_EDIT, ExternalEntryMode.SHARE_SINGLE -> {
                if (request.uris.isNotEmpty()) {
                    importUris(listOf(request.uris.first()), openAsCollage = false, asOverlay = asOverlay)
                }
            }
            ExternalEntryMode.SHARE_MULTIPLE -> {
                if (request.uris.size > 1 && !asOverlay) {
                    importUris(request.uris, openAsCollage = (initialTool == EditorToolCategory.COLLAGE), openAsBatch = (initialTool != EditorToolCategory.COLLAGE))
                } else if (request.uris.isNotEmpty()) {
                    importUris(request.uris, openAsCollage = false, asOverlay = asOverlay)
                }
            }
            ExternalEntryMode.NONE -> Unit
        }
    }

    fun createBlankCanvas(width: Int, height: Int, backgroundColorArgb: Int, name: String = "新建画布") {
        val checked = try { ImageSize(width, height).checked() } catch (err: IllegalArgumentException) {
            mutable.update { it.copy(errorMessage = err.message) }; return
        }
        resetDocumentSession()
        val doc = ImageEditorDocument(
            name = name.ifBlank { "新建画布" },
            canvas = EditorCanvas(width = checked.width, height = checked.height, backgroundColorArgb = backgroundColorArgb),
            exportSettings = ExportSettings(format = ImageOutputFormat.PNG, backgroundColorArgb = backgroundColorArgb),
        )
        publishNewDocument(doc, "已创建 ${checked.width} × ${checked.height} 画布。")
    }

    fun importUris(
        uris: List<Uri>,
        openAsCollage: Boolean = false,
        openAsBatch: Boolean = false,
        asOverlay: Boolean = false,
        replaceBase: Boolean = false,
    ) {
        if (uris.isEmpty()) return
        if (state.value.jobs.hasBlockingOperation) {
            mutable.update { it.copy(errorMessage = "当前有正在进行的任务，请等待完成或先取消。") }
            return
        }
        if (uris.size > 24) {
            mutable.update { it.copy(errorMessage = "每次最多导入 24 张图片，请减少选择后重试。") }
            return
        }
        runExclusiveTask(kind = "import", initialStage = "正在读取图片…") {
            val imported = mutableListOf<EditorAsset>()
            var totalBytes = 0L
            uris.forEachIndexed { idx, uri ->
                files.checkCancelled()
                updateProgress("读取图片 ${idx + 1} / ${uris.size}", idx.toFloat() / uris.size)
                val asset = files.importAsset(uri, draftStore.assetsDir)
                totalBytes += asset.bytes
                require(totalBytes <= 512L * 1024 * 1024) { "本次图片累计不能超过 512 MiB。" }
                imported += asset
            }
            files.checkCancelled()
            val animatedNotice = if (imported.any { it.isAnimatedSource }) " 动图已按静态首帧导入。" else ""
            withContext(Dispatchers.Main) {
                files.checkCancelled()
                when {
                    openAsBatch -> addAssetsToBatch(imported, "已加入批量队列 ${imported.size} 张。$animatedNotice")
                    asOverlay && state.value.document != null -> addOverlayAssets(imported)
                    replaceBase && state.value.document != null -> replaceBaseAsset(imported.first())
                    openAsCollage || (imported.size >= 2 && state.value.document == null) -> createCollageDocument(imported, animatedNotice)
                    else -> createSingleImageDocument(imported.first(), animatedNotice)
                }
            }
        }
    }

    fun importTrustedInternalFile(sourceFile: File, displayName: String?, asOverlay: Boolean = false) {
        if (state.value.jobs.hasBlockingOperation) return
        runExclusiveTask(kind = "import", initialStage = "正在读取图库图片…") {
            val asset = files.importTrustedInternalAsset(sourceFile, displayName, draftStore.assetsDir)
            val animatedNotice = if (asset.isAnimatedSource) " 动图已按静态首帧导入。" else ""
            withContext(Dispatchers.Main) {
                files.checkCancelled()
                if (asOverlay && state.value.document != null) addOverlayAssets(listOf(asset))
                else createSingleImageDocument(asset, animatedNotice)
            }
        }
    }

    private fun createSingleImageDocument(asset: EditorAsset, extraNote: String) {
        resetDocumentSession()
        val baseLayer = EditorLayer.BaseImageLayer(assetId = asset.assetId, name = asset.displayName)
        val doc = ImageEditorDocument(
            name = asset.displayName.substringBeforeLast('.').ifBlank { "图片" },
            canvas = EditorCanvas(width = asset.width, height = asset.height, backgroundColorArgb = Color.TRANSPARENT),
            assets = mapOf(asset.assetId to asset),
            layers = listOf(baseLayer),
            exportSettings = ExportSettings(
                format = if (asset.hasAlpha) ImageOutputFormat.PNG else ImageOutputFormat.JPEG,
                quality = 90,
                targetWidth = asset.width,
                targetHeight = asset.height,
            ),
        )
        compareSourceAssetId = asset.assetId
        publishNewDocument(doc, "已打开 ${asset.displayName}（${asset.width} × ${asset.height} · ${asset.sourceFormat}）。$extraNote")
    }

    private fun createCollageDocument(assets: List<EditorAsset>, extraNote: String) {
        require(assets.size in 2..24) { "拼图需要 2–24 张图片。" }
        resetDocumentSession()
        val assetMap = assets.associateBy { it.assetId }
        val mode = if (initialTool == EditorToolCategory.COLLAGE) CollageMode.LONG_VERTICAL else CollageMode.LONG_VERTICAL
        val collage = CollageSpec(
            mode = mode,
            template = when (assets.size) {
                2 -> CollageGridTemplate.GRID_1X2
                3 -> CollageGridTemplate.GRID_1_2
                4 -> CollageGridTemplate.GRID_2X2
                in 5..6 -> CollageGridTemplate.GRID_3X2
                else -> CollageGridTemplate.GRID_3X3
            },
            uniformEdge = true,
            gapPx = 8,
            marginPx = 12,
            backgroundColorArgb = Color.WHITE,
            cells = assets.map { CollageCell(it.assetId) },
        )
        val plan = EditorCoordinateMath.computeCollagePlan(collage, assetMap.mapValues { it.value.size })
        val doc = ImageEditorDocument(
            name = "拼图_${assets.size}张",
            canvas = EditorCanvas(width = plan.canvasSize.width, height = plan.canvasSize.height, backgroundColorArgb = collage.backgroundColorArgb),
            assets = assetMap,
            layers = emptyList(),
            collage = collage,
            exportSettings = ExportSettings(format = ImageOutputFormat.PNG, backgroundColorArgb = collage.backgroundColorArgb),
        )
        compareSourceAssetId = null
        mutable.update { it.copy(activeTool = EditorToolCategory.COLLAGE, compareBaselineLabel = "拼图初始布局") }
        publishNewDocument(doc, "已创建 ${assets.size} 图拼接文档，可继续加文字、涂鸦、调色和水印。$extraNote")
    }

    private fun addOverlayAssets(assets: List<EditorAsset>) {
        commitDirect("添加叠加图片") { doc ->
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
        mutable.update { it.copy(selectedLayerId = lastId, statusMessage = "已添加 ${assets.size} 个图片叠加图层。") }
    }

    /** 替换底图且保留既有标注/图层/调节，不静默丢失用户作品。 */
    private fun replaceBaseAsset(asset: EditorAsset) {
        commitDirect("替换底图") { doc ->
            val existingBase = doc.baseLayer()
            val updatedLayers = if (existingBase != null) {
                doc.layers.map { if (it.id == existingBase.id) existingBase.copy(assetId = asset.assetId, name = asset.displayName) else it }
            } else {
                listOf(EditorLayer.BaseImageLayer(assetId = asset.assetId, name = asset.displayName)) + doc.layers
            }
            doc.copy(
                assets = doc.assets + (asset.assetId to asset),
                layers = updatedLayers,
                canvas = doc.canvas.copy(width = asset.width, height = asset.height),
            )
        }
        compareSourceAssetId = asset.assetId
        mutable.update { it.copy(statusMessage = "已替换底图并保留全部标注与调节。") }
    }

    private fun resetDocumentSession() {
        previewJob?.cancel()
        settlePreviewJob?.cancel()
        filterThumbJob?.cancel()
        undoStack.clear()
        redoStack.clear()
        toolBaselineDoc = null
        mutable.update {
            it.copy(
                draftDocument = null,
                selectedLayerId = null,
                canUndo = false,
                canRedo = false,
                undoLabel = null,
                redoLabel = null,
                lastExport = null,
                errorMessage = null,
                lastDraftSaveError = null,
                activeEyedropperTarget = null,
                sampledColorArgb = null,
            )
        }
        updateUndoLease()
    }

    private fun publishNewDocument(doc: ImageEditorDocument, message: String) {
        mutable.update {
            it.copy(
                document = doc,
                draftDocument = null,
                selectedLayerId = doc.layers.lastOrNull()?.id,
                statusMessage = message,
                errorMessage = null,
                compareBaselineLabel = if (doc.collage.mode != CollageMode.NONE) "拼图初始布局" else "导入原图",
            )
        }
        updateUndoLease()
        scheduleAutoSave(doc)
        schedulePreviewRender(highQuality = true, refreshBefore = true, refreshFilters = true)
    }

    // =========================================================================
    // 2. 工具事务（草案预览 / 应用 / 取消）与撤销重做
    // =========================================================================

    fun selectTool(tool: EditorToolCategory?) {
        val current = state.value
        if (current.activeTool == tool) return
        // 若离开工具时存在未应用草案，先提交为一次明确历史，避免用户误丢调节
        if (current.draftDocument != null) {
            applyToolDraft("应用${current.activeTool?.title ?: "编辑"}")
        }
        toolBaselineDoc = state.value.document
        mutable.update { it.copy(activeTool = tool, activeEyedropperTarget = null) }
        if (tool == EditorToolCategory.UPSCALE && state.value.modelCatalog == null) {
            reloadModels()
        }
        if (tool == EditorToolCategory.FILTER && state.value.filterThumbnails.isEmpty() && state.value.document != null) {
            generateFilterThumbnails()
        }
    }

    /** 实时预览滑杆/参数拖动，不污染撤销栈。 */
    fun updateToolDraft(transform: (ImageEditorDocument) -> ImageEditorDocument) {
        val base = state.value.draftDocument ?: state.value.document ?: return
        if (toolBaselineDoc == null) toolBaselineDoc = state.value.document
        val next = transform(base)
        if (next == base) return
        draftSeq.incrementAndGet()
        mutable.update { it.copy(draftDocument = next, errorMessage = null) }
        schedulePreviewRender(highQuality = false)
    }

    /** 将当前工具草案原子提交为单条历史记录。 */
    fun applyToolDraft(label: String? = null) {
        val draft = state.value.draftDocument ?: return
        val committed = state.value.document ?: return
        if (draft == committed) {
            mutable.update { it.copy(draftDocument = null) }
            toolBaselineDoc = committed
            return
        }
        val actionName = label ?: "应用${state.value.activeTool?.title ?: "修改"}"
        commitSnapshot(actionName, committed, draft)
        toolBaselineDoc = state.value.document
        mutable.update { it.copy(draftDocument = null, statusMessage = "已$actionName") }
        schedulePreviewRender(highQuality = true)
    }

    /** 取消当前工具草案，恢复进入工具前快照，不落历史。 */
    fun cancelToolDraft() {
        val baseline = toolBaselineDoc ?: state.value.document
        if (state.value.draftDocument == null) return
        draftSeq.incrementAndGet()
        mutable.update { it.copy(draftDocument = null, document = baseline, statusMessage = "已取消未应用的更改") }
        schedulePreviewRender(highQuality = true)
    }

    /** 离散操作直接提交为单条撤销记录（例如旋转 90°、一笔画完、添加文字、图层重排）。 */
    fun commitDirect(label: String, transform: (ImageEditorDocument) -> ImageEditorDocument) {
        val current = state.value.draftDocument ?: state.value.document ?: return
        val updated = transform(current)
        if (updated == current) return
        commitSnapshot(label, current, updated)
        toolBaselineDoc = state.value.document
        mutable.update { it.copy(draftDocument = null) }
        schedulePreviewRender(highQuality = true)
    }

    private fun commitSnapshot(label: String, before: ImageEditorDocument, afterRaw: ImageEditorDocument) {
        if (undoStack.size >= maxHistorySteps) undoStack.removeFirst()
        undoStack.addLast(HistorySnapshot(label, before))
        redoStack.clear()
        val nextRev = maxOf(before.revision, state.value.document?.revision ?: 0L) + 1L
        val nextDoc = afterRaw.copy(
            revision = nextRev,
            updatedAtMs = System.currentTimeMillis(),
            lastExportedRevision = before.lastExportedRevision,
            lastExportedContentHash = before.lastExportedContentHash,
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
        if (state.value.draftDocument != null) {
            cancelToolDraft()
            return
        }
        val current = state.value.document ?: return
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(HistorySnapshot(previous.label, current))
        val restored = previous.document.copy(
            revision = current.revision + 1L,
            updatedAtMs = System.currentTimeMillis(),
            lastExportedRevision = current.lastExportedRevision,
            lastExportedContentHash = current.lastExportedContentHash,
        )
        toolBaselineDoc = restored
        mutable.update {
            it.copy(
                document = restored,
                draftDocument = null,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                undoLabel = undoStack.lastOrNull()?.label,
                redoLabel = redoStack.lastOrNull()?.label,
                statusMessage = "已撤销：${previous.label}",
            )
        }
        updateUndoLease()
        scheduleAutoSave(restored)
        schedulePreviewRender(highQuality = true)
    }

    fun redo() {
        val current = state.value.document ?: return
        val nextSnap = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(HistorySnapshot(nextSnap.label, current))
        val restored = nextSnap.document.copy(
            revision = current.revision + 1L,
            updatedAtMs = System.currentTimeMillis(),
            lastExportedRevision = current.lastExportedRevision,
            lastExportedContentHash = current.lastExportedContentHash,
        )
        toolBaselineDoc = restored
        mutable.update {
            it.copy(
                document = restored,
                draftDocument = null,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                undoLabel = undoStack.lastOrNull()?.label,
                redoLabel = redoStack.lastOrNull()?.label,
                statusMessage = "已重做：${nextSnap.label}",
            )
        }
        updateUndoLease()
        scheduleAutoSave(restored)
        schedulePreviewRender(highQuality = true)
    }

    private fun updateUndoLease() {
        val ids = HashSet<String>()
        state.value.document?.let { ids.addAll(it.assets.keys) }
        state.value.draftDocument?.let { ids.addAll(it.assets.keys) }
        undoStack.forEach { ids.addAll(it.document.assets.keys) }
        redoStack.forEach { ids.addAll(it.document.assets.keys) }
        draftStore.acquireAssetLease(undoLeaseId, ids)
    }

    // =========================================================================
    // 3. 几何、图层、标注、水印与拼图快捷命令
    // =========================================================================

    fun rotate90(clockwise: Boolean = true) {
        commitDirect(if (clockwise) "顺时针旋转 90°" else "逆时针旋转 90°") { doc ->
            val delta = if (clockwise) 1 else -1
            doc.copy(canvas = doc.canvas.copy(rotationQuarterTurns = ((doc.canvas.rotationQuarterTurns + delta) % 4 + 4) % 4))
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

    /** 画板扩展 vs 图像重采样明确分开：此处扩展画板，不缩放原图。 */
    fun resizeCanvasArtboard(newWidth: Int, newHeight: Int, backgroundColorArgb: Int) {
        val checked = try { ImageSize(newWidth, newHeight).checked() } catch (e: IllegalArgumentException) {
            mutable.update { it.copy(errorMessage = e.message) }; return
        }
        commitDirect("调整画板尺寸") { doc ->
            doc.copy(canvas = doc.canvas.copy(width = checked.width, height = checked.height, backgroundColorArgb = backgroundColorArgb))
        }
    }

    fun addTextLayer(text: String, colorArgb: Int = Color.WHITE, fontSizeDocUnits: Float = 54f) {
        if (text.isBlank()) return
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
    }

    fun updateLayer(layerId: String, label: String = "更新图层", liveDraft: Boolean = false, transform: (EditorLayer) -> EditorLayer) {
        val updater: (ImageEditorDocument) -> ImageEditorDocument = { doc ->
            doc.copy(layers = doc.layers.map { if (it.id == layerId) transform(it) else it })
        }
        if (liveDraft) updateToolDraft(updater) else commitDirect(label, updater)
    }

    fun addShapeLayer(kind: ShapeKind, strokeColor: Int, fillColor: Int, strokeWidth: Float) {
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
    }

    fun appendDrawStroke(stroke: BrushStroke) {
        if (stroke.points.isEmpty()) return
        commitDirect("绘制${stroke.kind.title}") { doc ->
            val existing = doc.layers.lastOrNull { it is EditorLayer.DrawLayer && !it.locked } as? EditorLayer.DrawLayer
            if (existing != null) {
                doc.copy(layers = doc.layers.map { if (it.id == existing.id) existing.copy(strokes = existing.strokes + stroke) else it })
            } else {
                val created = EditorLayer.DrawLayer(name = "涂鸦层", strokes = listOf(stroke))
                doc.copy(layers = doc.layers + created)
            }
        }
    }

    fun appendPrivacyRegion(mode: PrivacyEffectMode, region: PrivacyMaskRegion, blockSize: Float, blurRadius: Float, solidColor: Int) {
        if (region.points.isEmpty()) return
        commitDirect("应用${mode.title}") { doc ->
            val existing = doc.layers.lastOrNull { it is EditorLayer.PrivacyEffectLayer && it.mode == mode && !it.locked } as? EditorLayer.PrivacyEffectLayer
            if (existing != null) {
                doc.copy(layers = doc.layers.map {
                    if (it.id == existing.id) existing.copy(regions = existing.regions + region, blockSizeDocUnits = blockSize, blurRadiusDocUnits = blurRadius, solidColorArgb = solidColor) else it
                })
            } else {
                val created = EditorLayer.PrivacyEffectLayer(
                    name = mode.title,
                    mode = mode,
                    blockSizeDocUnits = blockSize,
                    blurRadiusDocUnits = blurRadius,
                    solidColorArgb = solidColor,
                    regions = listOf(region),
                )
                doc.copy(layers = doc.layers + created)
            }
        }
    }

    fun addLocalAdjustmentLayer(maskKind: LocalMaskKind) {
        val layer = EditorLayer.LocalAdjustmentLayer(name = maskKind.title, maskKind = maskKind, exposure = 0.25f)
        commitDirect("添加${maskKind.title}") { it.copy(layers = it.layers + layer) }
        mutable.update { it.copy(selectedLayerId = layer.id) }
    }

    fun selectLayer(layerId: String?) {
        mutable.update { it.copy(selectedLayerId = layerId) }
    }

    fun moveLayerOrder(layerId: String, delta: Int) {
        commitDirect("调整图层顺序") { doc ->
            val list = doc.layers.toMutableList()
            val idx = list.indexOfFirst { it.id == layerId }
            val target = idx + delta
            if (idx >= 0 && target in list.indices) {
                list.add(target, list.removeAt(idx))
            }
            doc.copy(layers = list)
        }
    }

    fun duplicateLayer(layerId: String) {
        val source = state.value.effectiveDocument?.layers?.firstOrNull { it.id == layerId } ?: return
        val copy = source.duplicateWithNewId()
        commitDirect("复制图层") { doc -> doc.copy(layers = doc.layers + copy) }
        mutable.update { it.copy(selectedLayerId = copy.id) }
    }

    fun deleteLayer(layerId: String) {
        val target = state.value.effectiveDocument?.layers?.firstOrNull { it.id == layerId } ?: return
        if (target is EditorLayer.BaseImageLayer) {
            mutable.update { it.copy(errorMessage = "底图不可直接删除，可切换可见性或使用“替换底图”。") }
            return
        }
        commitDirect("删除图层") { doc -> doc.copy(layers = doc.layers.filterNot { it.id == layerId }) }
        if (state.value.selectedLayerId == layerId) {
            mutable.update { it.copy(selectedLayerId = state.value.document?.layers?.lastOrNull()?.id) }
        }
    }

    fun moveCollageCell(index: Int, delta: Int) {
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

    fun sampleEyedropperAt(normX: Float, normY: Float) {
        val bmp = state.value.previewBitmap ?: return
        if (bmp.isRecycled) return
        val color = ImageRenderEngine.sampleColor(bmp, normX, normY)
        mutable.update { it.copy(sampledColorArgb = color, activeEyedropperTarget = null, statusMessage = "已吸取颜色 #${Integer.toHexString(color).uppercase(Locale.ROOT)}") }
    }

    fun setEyedropperTarget(target: String?) {
        mutable.update { it.copy(activeEyedropperTarget = target) }
    }

    // =========================================================================
    // 4. 水印预设与草稿管理
    // =========================================================================

    fun saveWatermarkPreset(name: String, spec: WatermarkSpec) {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val presets = draftStore.saveWatermarkPreset(WatermarkPreset(name = name.trim(), spec = spec))
            mutable.update { it.copy(watermarkPresets = presets, statusMessage = "已保存水印预设“${name.trim()}”。") }
        }
    }

    fun deleteWatermarkPreset(presetId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val presets = draftStore.deleteWatermarkPreset(presetId)
            mutable.update { it.copy(watermarkPresets = presets, statusMessage = "已删除水印预设。") }
        }
    }

    private fun scheduleAutoSave(doc: ImageEditorDocument) {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(450)
            persistDraftInternal(doc)
        }
    }

    fun saveCurrentDraftNow() {
        val doc = state.value.document ?: return
        autoSaveJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            val ok = persistDraftInternal(doc)
            if (ok) mutable.update { it.copy(statusMessage = "草稿已保存到本地（修订 #${doc.revision}）。") }
        }
    }

    private fun persistDraftInternal(doc: ImageEditorDocument): Boolean {
        return try {
            val thumb = runCatching {
                val plan = ImageRenderPlan.compile(doc, RenderPurpose.THUMBNAIL, maxPreviewEdge = 240, applyExportResize = false)
                ImageRenderEngine.render(plan, draftStore::resolveAssetFile, files::decode, files::memory) { false }
            }.getOrNull()
            try {
                val saved = draftStore.saveDraft(doc, thumbnail = thumb)
                if (saved) {
                    val list = draftStore.listDrafts()
                    mutable.update { it.copy(recentDrafts = list.drafts, corruptedDrafts = list.corrupted, draftSavedRevision = doc.revision, lastDraftSaveError = null) }
                }
                saved
            } finally {
                thumb?.recycle()
            }
        } catch (err: Exception) {
            KiyoriLogger.e("ImageEditor", "Draft save failed (${err.javaClass.simpleName})")
            mutable.update { it.copy(lastDraftSaveError = err.message ?: "草稿保存失败，请检查存储空间。") }
            false
        }
    }

    fun openDraft(documentId: String) {
        if (state.value.jobs.hasBlockingOperation) return
        viewModelScope.launch(Dispatchers.IO) {
            when (val res = draftStore.loadDraft(documentId)) {
                is DraftLoadResult.Success -> {
                    withContext(Dispatchers.Main) {
                        resetDocumentSession()
                        compareSourceAssetId = res.document.baseLayer()?.assetId
                        val note = if (res.recoveredFromBackup) "已从备份恢复草稿“${res.document.name}”。" else "已打开草稿“${res.document.name}”。"
                        publishNewDocument(res.document, note)
                    }
                }
                is DraftLoadResult.UnsupportedSchema -> mutable.update {
                    it.copy(errorMessage = "该草稿为更新版本（v${res.foundVersion}），当前版本无法打开，原文件已保留。")
                }
                is DraftLoadResult.Corrupted -> mutable.update {
                    it.copy(errorMessage = "草稿已损坏且无法自动恢复：${res.info.reason}")
                }
                DraftLoadResult.NotFound -> mutable.update { it.copy(errorMessage = "未找到该草稿。") }
            }
        }
    }

    fun deleteDraft(documentId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            draftStore.deleteDraft(documentId)
            draftStore.gcUnusedAssets()
            val list = draftStore.listDrafts()
            mutable.update { old ->
                val closeCurrent = old.document?.documentId == documentId
                old.copy(
                    document = if (closeCurrent) null else old.document,
                    draftDocument = if (closeCurrent) null else old.draftDocument,
                    previewBitmap = if (closeCurrent) null else old.previewBitmap,
                    recentDrafts = list.drafts,
                    corruptedDrafts = list.corrupted,
                    statusMessage = "已删除草稿。",
                )
            }
        }
    }

    fun recoverCorruptedDraft(documentId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val restored = draftStore.restoreFromBackup(documentId)
            if (restored != null) {
                val list = draftStore.listDrafts()
                withContext(Dispatchers.Main) {
                    resetDocumentSession()
                    mutable.update { it.copy(recentDrafts = list.drafts, corruptedDrafts = list.corrupted) }
                    publishNewDocument(restored, "已从备份恢复草稿“${restored.name}”。")
                }
            } else {
                mutable.update { it.copy(errorMessage = "该草稿没有可用的备份快照。") }
            }
        }
    }

    fun closeDocumentToHub() {
        if (state.value.document != null) saveCurrentDraftNow()
        resetDocumentSession()
        mutable.update { it.copy(document = null, previewBitmap = null, beforePreviewBitmap = null, histogram = null, filterThumbnails = emptyMap(), activeTool = null) }
        refreshDraftsAndPresets()
    }

    // =========================================================================
    // 5. Latest-Wins 预览渲染与滤镜缩略图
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
        val jobSeq = previewSeq.incrementAndGet()
        val maxEdge = if (highQuality) 1440 else 720

        previewJob?.cancel()
        settlePreviewJob?.cancel()

        previewJob = viewModelScope.launch(Dispatchers.Default) {
            mutable.update { it.copy(jobs = it.jobs.copy(previewRendering = true)) }
            try {
                val plan = ImageRenderPlan.compile(doc, RenderPurpose.PREVIEW, maxPreviewEdge = maxEdge, applyExportResize = false)
                val rendered = ImageRenderEngine.render(
                    plan = plan,
                    assetFileProvider = draftStore::resolveAssetFile,
                    decodeAsset = files::decode,
                    checkMemory = files::memory,
                    cancelled = { !isActive || previewSeq.get() != jobSeq },
                )
                val hist = if (highQuality) ImageRenderEngine.computeHistogram(rendered) else null
                var beforeBmp: Bitmap? = null
                if (refreshBefore) {
                    val neutralDoc = doc.copy(
                        adjustments = ImageAdjustments(),
                        curve = ToneCurveSpec(),
                        hsl = HslAdjustmentSpec(),
                        filter = FilterPresetSpec(),
                        depthBlur = DepthBlurSpec(),
                        watermark = WatermarkSpec(),
                        layers = doc.layers.filterIsInstance<EditorLayer.BaseImageLayer>(),
                    )
                    val beforePlan = ImageRenderPlan.compile(neutralDoc, RenderPurpose.PREVIEW, maxPreviewEdge = 1080, applyExportResize = false)
                    beforeBmp = runCatching {
                        ImageRenderEngine.render(beforePlan, draftStore::resolveAssetFile, files::decode, files::memory) { !isActive }
                    }.getOrNull()
                }

                // Latest-wins 校验：旧任务晚到绝不覆盖更新的文档/修订/草案
                val cur = state.value
                val curDoc = cur.effectiveDocument
                if (!isActive || previewSeq.get() != jobSeq || cur.sessionId != session || curDoc?.documentId != doc.documentId || curDoc.revision != targetRev || draftSeq.get() != targetDraftSeq) {
                    rendered.recycle()
                    beforeBmp?.recycle()
                    return@launch
                }

                val scaleNote = if (plan.finalOutputSize == plan.documentSize) "1:1 预览像素" else "采样预览 ${plan.finalOutputSize.width}×${plan.finalOutputSize.height}（导出使用原分辨率）"
                mutable.update {
                    it.copy(
                        previewBitmap = rendered,
                        beforePreviewBitmap = beforeBmp ?: it.beforePreviewBitmap,
                        previewHighQuality = highQuality,
                        previewScaleNote = scaleNote,
                        histogram = hist ?: it.histogram,
                        jobs = it.jobs.copy(previewRendering = false),
                    )
                }

                if (!highQuality) {
                    settlePreviewJob = viewModelScope.launch {
                        delay(180)
                        schedulePreviewRender(highQuality = true)
                    }
                }
                if (refreshFilters) generateFilterThumbnails()
            } catch (_: CancellationException) {
                mutable.update { it.copy(jobs = it.jobs.copy(previewRendering = false)) }
            } catch (err: OutOfMemoryError) {
                mutable.update { it.copy(jobs = it.jobs.copy(previewRendering = false), errorMessage = "预览内存不足，请减小画布或关闭部分图层。") }
            } catch (err: Exception) {
                KiyoriLogger.e("ImageEditor", "Preview render failed (${err.javaClass.simpleName})")
                mutable.update { it.copy(jobs = it.jobs.copy(previewRendering = false), errorMessage = sanitizeError(err)) }
            }
        }
    }

    private fun generateFilterThumbnails() {
        val doc = state.value.document ?: return
        filterThumbJob?.cancel()
        filterThumbJob = viewModelScope.launch(Dispatchers.Default) {
            val map = linkedMapOf<String, Bitmap>()
            for (preset in BuiltInFilterPreset.entries) {
                if (!isActive) return@launch
                val sampleDoc = doc.copy(filter = FilterPresetSpec(preset.id, 1f))
                val plan = ImageRenderPlan.compile(sampleDoc, RenderPurpose.THUMBNAIL, maxPreviewEdge = 160, applyExportResize = false)
                runCatching {
                    map[preset.id] = ImageRenderEngine.render(plan, draftStore::resolveAssetFile, files::decode, files::memory) { !isActive }
                }
            }
            if (isActive && state.value.document?.documentId == doc.documentId) {
                mutable.update { it.copy(filterThumbnails = map) }
            }
        }
    }

    // =========================================================================
    // 6. AI 超分（保留全部 RealSR 模型/下载/校验/独立进程/透明通道保护）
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
                mutable.update { it.copy(errorMessage = "模型目录无法读取，请重试或重新安装完整的 Kiyori 安装包。") }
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
            mutable.update { it.copy(statusMessage = "模型已下载并通过 SHA-256 校验。") }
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
            mutable.update { it.copy(installedModels = installed, partialModels = partial, statusMessage = "已删除模型，可随时重新下载。") }
        }
    }

    /**
     * AI 超分作用于当前底图/选中图像图层或当前合成结果：
     * 生成新的可撤销派生素材，保留原素材引用，不覆盖原图；完成后可继续调色标注并由统一导出器按用户格式编码。
     */
    fun runAiUpscale(applyToComposite: Boolean = false) {
        val doc = state.value.effectiveDocument ?: run {
            mutable.update { it.copy(errorMessage = "请先导入图片再执行 AI 超分。") }; return
        }
        val catalog = state.value.modelCatalog ?: run {
            mutable.update { it.copy(errorMessage = "模型目录尚未就绪。") }; return
        }
        val model = catalog.models.firstOrNull { it.id == state.value.selectedModelId } ?: return
        if (model.id !in state.value.installedModels) {
            mutable.update { it.copy(errorMessage = "请先下载所选模型，再开始 AI 超分。") }; return
        }
        val options = state.value.srOptions
        val frozenDoc = doc
        val leaseKey = "ai-${UUID.randomUUID()}"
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
                    val bmp = ImageRenderEngine.render(plan, draftStore::resolveAssetFile, files::decode, files::memory, taskStop::get)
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
                            commitDirect("AI 超分 ${model.scale}×（${model.name}）") { current ->
                                if (applyToComposite || current.baseLayer() == null) {
                                    current.copy(
                                        canvas = EditorCanvas(width = derivedAsset.width, height = derivedAsset.height, backgroundColorArgb = current.canvas.backgroundColorArgb),
                                        assets = current.assets + (derivedAsset.assetId to derivedAsset),
                                        layers = listOf(EditorLayer.BaseImageLayer(assetId = derivedAsset.assetId, name = derivedAsset.displayName)),
                                        adjustments = ImageAdjustments(),
                                        curve = ToneCurveSpec(),
                                        hsl = HslAdjustmentSpec(),
                                        filter = FilterPresetSpec(),
                                        depthBlur = DepthBlurSpec(),
                                        collage = CollageSpec(),
                                        exportSettings = current.exportSettings.copy(targetWidth = derivedAsset.width, targetHeight = derivedAsset.height),
                                    )
                                } else {
                                    val base = current.baseLayer()!!
                                    current.copy(
                                        canvas = current.canvas.copy(width = derivedAsset.width, height = derivedAsset.height),
                                        assets = current.assets + (derivedAsset.assetId to derivedAsset),
                                        layers = current.layers.map { if (it.id == base.id) base.copy(assetId = derivedAsset.assetId, name = derivedAsset.displayName) else it },
                                        exportSettings = current.exportSettings.copy(targetWidth = derivedAsset.width, targetHeight = derivedAsset.height),
                                    )
                                }
                            }
                            mutable.update {
                                it.copy(statusMessage = "AI 超分完成：${derivedAsset.width} × ${derivedAsset.height}（${model.name}）$alphaNote。可继续编辑并导出为任意格式。")
                            }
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

    // =========================================================================
    // 7. 冻结导出闭环（相册 / SAF / 分享 / 外部调用方返回）
    // =========================================================================

    fun updateExportSettings(transform: (ExportSettings) -> ExportSettings) {
        val doc = state.value.effectiveDocument ?: return
        val nextSettings = transform(doc.exportSettings)
        if (state.value.draftDocument != null) {
            mutable.update { it.copy(draftDocument = doc.copy(exportSettings = nextSettings)) }
        } else {
            val nextDoc = doc.copy(exportSettings = nextSettings)
            mutable.update { it.copy(document = nextDoc) }
            scheduleAutoSave(nextDoc)
        }
    }

    /** 一键压缩快捷设置：JPEG 80% 保持原始像素（不悄悄缩图）。 */
    fun applyOneTapCompressionPreset() {
        val doc = state.value.effectiveDocument ?: return
        val natural = EditorCoordinateMath.effectiveDocumentSize(doc.canvas)
        updateExportSettings {
            it.copy(
                format = ImageOutputFormat.JPEG,
                quality = 80,
                webpLossless = false,
                resizeMode = ImageResizeMode.PIXELS,
                targetWidth = natural.width,
                targetHeight = natural.height,
                targetPercent = 100,
                targetMaxBytes = null,
            )
        }
        mutable.update { it.copy(statusMessage = "已应用一键压缩：JPEG 80% 品质、保持原始像素（${natural.width} × ${natural.height}）。") }
    }

    fun exportToGallery() {
        if (Build.VERSION.SDK_INT < 29) {
            mutable.update { it.copy(errorMessage = "Android 8–9 请使用“另存为”选择导出位置。") }
            return
        }
        exportDocumentFrozen(targetLabel = "Pictures/Kiyori/Images") { product, doc ->
            val uri = files.save(product, doc.exportSettings.outputName.ifBlank { doc.name })
            uri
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

    fun exportToCallerOutput(callerUri: Uri, onReadyToReturn: (Intent) -> Unit) {
        exportDocumentFrozen(targetLabel = "外部调用目标") { product, _ ->
            // 外部已有文档归调用方所有：失败时绝不删除 callerUri！
            files.writeFileToUri(product.file, callerUri)
            val resultIntent = Intent().setData(callerUri)
            withContext(Dispatchers.Main) { onReadyToReturn(resultIntent) }
            callerUri
        }
    }

    fun exportCopyForCallerResult(onReadyToReturn: (Intent) -> Unit) {
        exportDocumentFrozen(targetLabel = "返回只读副本") { product, _ ->
            val copy = File(shareDir, "edit-result-${UUID.randomUUID()}.${product.format.extension}")
            product.file.copyTo(copy, overwrite = true)
            val context = getApplication<Application>()
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
            val resultIntent = Intent().apply {
                setDataAndType(uri, product.format.mime)
                clipData = ClipData.newRawUri("编辑结果", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            withContext(Dispatchers.Main) { onReadyToReturn(resultIntent) }
            uri
        }
    }

    fun exportAndShare() {
        val context = getApplication<Application>()
        exportDocumentFrozen(targetLabel = "系统分享（未自动存入相册）", markExported = false) { product, _ ->
            val copy = File(shareDir, "share-${UUID.randomUUID()}.${product.format.extension}")
            var handedOff = false
            try {
                product.file.copyTo(copy, overwrite = true)
                files.checkCancelled()
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
                withContext(Dispatchers.Main) {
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
        deliver: suspend (ImageProduct, ImageEditorDocument) -> Uri?,
    ) {
        // 先提交未应用工具草案，确保导出与屏幕所见 100% 一致
        if (state.value.draftDocument != null) applyToolDraft("导出前应用编辑")
        val baseDoc = state.value.document ?: return
        val frozenTimestamp = if (baseDoc.watermark.enabled && baseDoc.watermark.includeTimestamp) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        } else baseDoc.watermark.frozenTimestampText
        val frozenDoc = baseDoc.copy(watermark = baseDoc.watermark.copy(frozenTimestampText = frozenTimestamp))
        val frozenRev = frozenDoc.revision
        val frozenHash = baseDoc.contentHash()
        val leaseKey = "export-${UUID.randomUUID()}"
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

                // 若用户显式选择保留非敏感 EXIF 且输出为 JPEG，按白名单写入（绝不复制 GPS，且重写方向/尺寸）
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
                            old.document.copy(lastExportedRevision = frozenRev, lastExportedContentHash = frozenHash)
                        } else old.document
                        val sizeText = "${encodedResult.size.width} × ${encodedResult.size.height} · ${encodedResult.format.title} · ${imageBytes(encodedResult.bytes)}"
                        old.copy(
                            document = updatedDoc,
                            lastExport = outcome,
                            statusMessage = "导出完成：$targetLabel（$sizeText）${encodedResult.targetSizeNote?.let { " · $it" }.orEmpty()}",
                        )
                    }
                    state.value.document?.let(::scheduleAutoSave)
                }
            } finally {
                draftStore.releaseAssetLease(leaseKey)
            }
        }
    }

    // =========================================================================
    // 8. 批量处理模式（逐图保持原比例、整批预检、事务记账与失败重试跳过已发布项）
    // =========================================================================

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
                statusMessage = note,
            )
        }
        draftStore.acquireAssetLease(batchLeaseId, combined.map { it.asset.assetId }.toSet())
    }

    fun removeBatchItem(itemId: String) {
        if (state.value.jobs.batchRunning) return
        val next = state.value.batchItems.filterNot { it.id == itemId }
        mutable.update { it.copy(batchItems = next) }
        draftStore.acquireAssetLease(batchLeaseId, next.map { it.asset.assetId }.toSet())
    }

    fun clearBatchItems() {
        if (state.value.jobs.batchRunning) return
        mutable.update { it.copy(batchItems = emptyList(), batchId = UUID.randomUUID().toString()) }
        draftStore.releaseAssetLease(batchLeaseId)
    }

    fun updateBatchSettings(transform: (ImageEditorUiState) -> ImageEditorUiState) {
        if (state.value.jobs.batchRunning) return
        mutable.update(transform)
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

    fun runBatchExport(saveToGallery: Boolean = Build.VERSION.SDK_INT >= 29) {
        val st = state.value
        if (st.batchItems.isEmpty()) {
            mutable.update { it.copy(errorMessage = "批量队列为空，请先选择图片。") }; return
        }
        val targets = validateBatch().getOrElse { err ->
            mutable.update { it.copy(errorMessage = err.message ?: "批量参数无效。") }; return
        }
        val itemsSnapshot = st.batchItems.toList()
        val format = st.batchFormat
        val quality = st.batchQuality
        val webpLossless = st.batchWebpLossless
        val bg = st.batchBackground
        val batchId = st.batchId
        val activeDoc = st.document
        val applyAdj = st.batchApplyAdjustments && activeDoc != null
        val applyWm = st.batchApplyWatermark && activeDoc != null && activeDoc.watermark.enabled
        val frozenTimestamp = if (applyWm && activeDoc?.watermark?.includeTimestamp == true) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        } else ""

        runExclusiveTask(kind = "batch", initialStage = "正在批量处理 ${itemsSnapshot.size} 张图片…") {
            val ledger = draftStore.loadBatchLedger(batchId) ?: BatchExportLedger(batchId)
            val publishedIds = ledger.publishedItemIds.toMutableSet()
            var successCount = 0
            var failCount = 0

            itemsSnapshot.forEachIndexed { idx, item ->
                if (taskStop.get()) {
                    mutable.update { old ->
                        old.copy(batchItems = old.batchItems.map { if (it.id == item.id && it.status == BatchItemStatus.PENDING) it.copy(status = BatchItemStatus.CANCELLED) else it })
                    }
                    return@forEachIndexed
                }
                if (item.exportedToGallery || item.id in publishedIds) {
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
                        layers = listOf(EditorLayer.BaseImageLayer(assetId = item.asset.assetId)),
                        adjustments = if (applyAdj) activeDoc!!.adjustments else ImageAdjustments(),
                        curve = if (applyAdj) activeDoc!!.curve else ToneCurveSpec(),
                        hsl = if (applyAdj) activeDoc!!.hsl else HslAdjustmentSpec(),
                        filter = if (applyAdj) activeDoc!!.filter else FilterPresetSpec(),
                        watermark = if (applyWm) activeDoc!!.watermark.copy(frozenTimestampText = frozenTimestamp) else WatermarkSpec(),
                    )
                    val plan = ImageRenderPlan.compile(tempDoc, RenderPurpose.EXPORT, applyExportResize = false, overrideOutputSize = targetSize)
                    val bmp = ImageRenderEngine.render(plan, draftStore::resolveAssetFile, files::decode, files::memory, taskStop::get)
                    val encoded = try {
                        files.encodeWithOptions(bmp, format, quality, webpLossless, bg, null, sessionCacheDir)
                    } finally { bmp.recycle() }

                    var savedGallery = false
                    if (saveToGallery && Build.VERSION.SDK_INT >= 29) {
                        val product = ImageProduct(encoded.file, encoded.size, format, item.asset.bytes, item.asset.displayName)
                        files.save(product, "${item.asset.displayName.substringBeforeLast('.')}_batch")
                        savedGallery = true
                        publishedIds.add(item.id)
                        draftStore.saveBatchLedger(BatchExportLedger(batchId, publishedIds.toSet(), System.currentTimeMillis()))
                    }
                    successCount++
                    mutable.update { old ->
                        old.copy(batchItems = old.batchItems.map {
                            if (it.id == item.id) it.copy(status = BatchItemStatus.DONE, outputFile = encoded.file, outputBytes = encoded.bytes, exportedToGallery = savedGallery, error = null) else it
                        })
                    }
                } catch (cancelled: CancellationException) {
                    mutable.update { old ->
                        old.copy(batchItems = old.batchItems.map { if (it.id == item.id) it.copy(status = BatchItemStatus.CANCELLED) else it })
                    }
                    throw cancelled
                } catch (err: Exception) {
                    failCount++
                    mutable.update { old ->
                        old.copy(batchItems = old.batchItems.map { if (it.id == item.id) it.copy(status = BatchItemStatus.FAILED, error = sanitizeError(err)) else it })
                    }
                }
            }
            mutable.update {
                it.copy(statusMessage = "批量完成：成功 $successCount 张，失败 $failCount 张。再次重试会自动跳过已发布项。")
            }
        }
    }

    // =========================================================================
    // 9. 任务调度、取消与生命周期
    // =========================================================================

    fun cancelActiveTask() {
        if (!state.value.jobs.hasBlockingOperation) return
        taskStop.set(true)
        srRunner.cancel()
        mutable.update { it.copy(jobs = it.jobs.copy(cancelling = true, stage = "正在取消并等待清理…")) }
    }

    /** 区分短暂离开（选图/SAF/分享触发 ON_STOP）与真正退出：选图或分享期间不取消编辑。 */
    fun onHostStopped(systemPickerOrShareActive: Boolean) {
        if (systemPickerOrShareActive) return
        // 自动保存当前已提交文档；若正在下载模型则暂停请求（断点保留），不破坏草稿
        state.value.document?.let { doc ->
            viewModelScope.launch(Dispatchers.IO) { persistDraftInternal(doc) }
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
                statusMessage = null,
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
                mutable.update { it.copy(statusMessage = "已取消，当前文档和已完成项已保留。") }
            } catch (_: OutOfMemoryError) {
                mutable.update { it.copy(errorMessage = "可用内存不足，请降低输出像素、分块大小或减少图层后重试。") }
            } catch (err: Exception) {
                KiyoriLogger.e("ImageEditor", "$kind failed (${err.javaClass.simpleName})")
                mutable.update { it.copy(errorMessage = if (taskStop.get()) "操作已取消。" else sanitizeError(err)) }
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
        val docToFlush = state.value.document
        CoroutineScope(Dispatchers.IO).launch {
            running?.join()
            if (docToFlush != null) runCatching { draftStore.saveDraft(docToFlush) }
            draftStore.releaseAssetLease(undoLeaseId)
            draftStore.releaseAssetLease(batchLeaseId)
            sessionCacheDir.deleteRecursively()
        }
    }
}

internal fun imageBytes(bytes: Long): String =
    if (bytes < 1024 * 1024) "%.1f KiB".format(Locale.ROOT, bytes / 1024.0)
    else "%.1f MiB".format(Locale.ROOT, bytes / (1024.0 * 1024.0))
