package com.kiyori.feature.toolbox.screens.imageprocessing

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kiyori.data.imageprocessing.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.ui.components.KiyoriSlider
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/** 画布评估中性底色 token（与 UI 主题语义分离，不强行全局黑底，也不用滤镜色污染 UI）。 */
@Composable
internal fun rememberEditorCanvasBackdrop(): Pair<Color, Color> {
    val dark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    return if (dark) {
        Color(0xFF141518) to Color(0xFF23252A)
    } else {
        Color(0xFFECEEF1) to Color(0xFFDCDFE5)
    }
}

internal data class InteractiveDrawConfig(
    val brushKind: BrushKind = BrushKind.FREEHAND,
    val colorArgb: Int = AndroidColor.RED,
    val widthDocUnits: Float = 16f,
    val opacity: Float = 1f,
    val hardness: Float = 0.85f,
    val filled: Boolean = false,
)

internal data class InteractivePrivacyConfig(
    val mode: PrivacyEffectMode = PrivacyEffectMode.MOSAIC,
    val shapeKind: PrivacyMaskShapeKind = PrivacyMaskShapeKind.BRUSH,
    val erase: Boolean = false,
    val blockSizeDocUnits: Float = 22f,
    val blurRadiusDocUnits: Float = 18f,
    val solidColorArgb: Int = AndroidColor.BLACK,
    val brushWidthDocUnits: Float = 44f,
)

/** 视口状态提升容器：跨布局断点、旋转与 IME 弹出时保持缩放与平移不重置（F37）。 */
internal class EditorViewportState {
    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)

    fun reset() {
        zoom = 1f
        pan = Offset.Zero
    }
}

/**
 * 统一交互画布舞台：
 * - 单一 ViewportTransform 驱动双指缩放、平移、双击适应/真实 100% 像素、按住临时对比与统一视口分屏对比（F34）；
 * - 统一正/逆变换矩阵包含透视单应、镜像、旋转、拉直与裁剪，拖动图层采用前后点逆映射差量（F11/F14）；
 * - 裁剪模式建立在未裁剪旋转参考空间上，支持固定比例锁定角点拖动与向回扩大裁剪区（F12/F13）；
 * - 稳定 pointerInput key（仅绑定 documentId）+ rememberUpdatedState，消除连续手势中途协程重启与二次复制（F18）。
 */
@Composable
internal fun EditorCanvasStage(
    state: ImageEditorUiState,
    viewportState: EditorViewportState,
    drawConfig: InteractiveDrawConfig,
    privacyConfig: InteractivePrivacyConfig,
    perspectiveEditMode: Boolean,
    compareSplit: Boolean,
    compareSplitFraction: Float,
    holdCompare: Boolean,
    onCompareSplitFractionChange: (Float) -> Unit,
    onHoldCompareChange: (Boolean) -> Unit,
    onCropChange: (CropSpec) -> Unit,
    onPerspectiveChange: (PerspectiveQuad) -> Unit,
    onStrokeCommit: (BrushStroke) -> Unit,
    onPrivacyCommit: (PrivacyMaskRegion) -> Unit,
    onSelectLayer: (String?) -> Unit,
    onDragLayer: (String, Float, Float, Boolean) -> Unit,
    onSampleColor: (Float, Float) -> Unit,
    onTemporaryGestureActiveChange: (Boolean) -> Unit,
    onUndoShortcut: () -> Unit,
    onRedoShortcut: () -> Unit,
    onDeleteSelectedShortcut: () -> Unit,
    onNudgeSelected: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val doc = state.effectiveDocument
    val (backdrop, checkerAlt) = rememberEditorCanvasBackdrop()
    val activeStrokePoints = remember { mutableStateListOf<PointNorm>() }
    var draggingCropHandle by remember { mutableStateOf<String?>(null) }
    var draggingPerspectiveCorner by remember { mutableStateOf<String?>(null) }

    val previewBmp = state.previewBitmap
    val beforeBmp = state.beforePreviewBitmap
    val isDrawMode = state.activeTool == EditorToolCategory.DRAW
    val isPrivacyMode = state.activeTool == EditorToolCategory.MOSAIC
    val isCropMode = state.activeTool == EditorToolCategory.CROP
    val isEyedropper = state.activeEyedropperTarget != null
    val isBusy = state.jobs.hasBlockingOperation

    // F12：裁剪模式在未裁剪旋转参考空间编辑，保证裁剪框参照稳定且可向外回拉；其他模式使用有效裁剪尺寸
    val contentSize = remember(doc?.canvas, doc?.collage, isCropMode) {
        if (doc == null) ImageSize(1, 1)
        else EditorCoordinateMath.effectiveDocumentSize(doc.canvas, ignoreCrop = isCropMode)
    }

    val density = LocalDensity.current
    val stagePaddingDp = 16.dp
    val stagePaddingPx = with(density) { stagePaddingDp.toPx() }

    // F11：统一矩阵（含透视单应 + 镜像 + 旋转 + 裁剪），与渲染引擎 100% 同源
    val docToOutputMatrix = remember(doc?.canvas, contentSize, isCropMode) {
        if (doc == null) null
        else EditorCoordinateMath.buildDocumentToOutputMatrix(
            canvas = doc.canvas,
            outputWidth = contentSize.width,
            outputHeight = contentSize.height,
            ignoreCrop = isCropMode,
        )
    }
    val outputToDocMatrix = remember(docToOutputMatrix) {
        docToOutputMatrix?.let(EditorCoordinateMath::invertSafe)
    }

    // 使用 BoxWithConstraints 同步获取同帧约束尺寸，彻底消除抽屉动画/旋转/IME 变化时棋盘、裁剪框与预览图的一帧错位
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(backdrop)
            .clipToBounds(),
    ) {
        val stageSize = IntSize(constraints.maxWidth, constraints.maxHeight)
        val viewportTransform = remember(stageSize, contentSize, viewportState.zoom, viewportState.pan, stagePaddingPx) {
            ViewportTransform(
                viewportWidth = stageSize.width.toFloat().coerceAtLeast(1f),
                viewportHeight = stageSize.height.toFloat().coerceAtLeast(1f),
                contentWidth = contentSize.width.toFloat().coerceAtLeast(1f),
                contentHeight = contentSize.height.toFloat().coerceAtLeast(1f),
                zoom = viewportState.zoom,
                panX = viewportState.pan.x,
                panY = viewportState.pan.y,
                paddingPx = stagePaddingPx,
            )
        }

        // F18：将可变状态全部通过 rememberUpdatedState 注入稳定手势协程，避免缩放/命中选中时重启 pointerInput！
        val latestDoc by rememberUpdatedState(doc)
        val latestContentSize by rememberUpdatedState(contentSize)
        val latestViewportTransform by rememberUpdatedState(viewportTransform)
        val latestOutputToDoc by rememberUpdatedState(outputToDocMatrix)
        val latestDrawMode by rememberUpdatedState(isDrawMode)
        val latestPrivacyMode by rememberUpdatedState(isPrivacyMode)
        val latestCropMode by rememberUpdatedState(isCropMode)
        val latestPerspectiveMode by rememberUpdatedState(isCropMode && perspectiveEditMode)
        val latestEyedropper by rememberUpdatedState(isEyedropper)
        val latestBusy by rememberUpdatedState(isBusy)
        val latestDrawConfig by rememberUpdatedState(drawConfig)
        val latestPrivacyConfig by rememberUpdatedState(privacyConfig)
        val latestOnCropChange by rememberUpdatedState(onCropChange)
        val latestOnPerspectiveChange by rememberUpdatedState(onPerspectiveChange)
        val latestOnStrokeCommit by rememberUpdatedState(onStrokeCommit)
        val latestOnPrivacyCommit by rememberUpdatedState(onPrivacyCommit)
        val latestOnSelectLayer by rememberUpdatedState(onSelectLayer)
        val latestOnDragLayer by rememberUpdatedState(onDragLayer)
        val latestOnSampleColor by rememberUpdatedState(onSampleColor)
        val latestOnTempGesture by rememberUpdatedState(onTemporaryGestureActiveChange)

        fun mapViewportToDoc(pos: Offset): PointNorm? {
            val outPt = latestViewportTransform.viewportToContent(pos.x, pos.y)
            val inv = latestOutputToDoc ?: return outPt
            return EditorCoordinateMath.mapPoint(inv, outPt.x, outPt.y)
        }

        // 真实 100% 像素缩放对应的 zoom 倍率（F34）
        val fitRect = viewportTransform.fitRect()
        val real100Zoom = remember(fitRect.width(), contentSize.width) {
            (contentSize.width.toFloat() / fitRect.width().coerceAtLeast(1f)).coerceIn(1.25f, 8f)
        }
        val realPixelPercent = (viewportTransform.effectiveScale() * 100f).roundToInt().coerceAtLeast(1)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown || isBusy) return@onPreviewKeyEvent false
                when {
                    ev.isCtrlPressed && ev.isShiftPressed && ev.key == Key.Z -> { onRedoShortcut(); true }
                    ev.isCtrlPressed && ev.key == Key.Y -> { onRedoShortcut(); true }
                    ev.isCtrlPressed && ev.key == Key.Z -> { onUndoShortcut(); true }
                    ev.key == Key.Delete || ev.key == Key.Backspace -> { onDeleteSelectedShortcut(); true }
                    ev.key == Key.DirectionLeft -> { onNudgeSelected(-4f, 0f); true }
                    ev.key == Key.DirectionRight -> { onNudgeSelected(4f, 0f); true }
                    ev.key == Key.DirectionUp -> { onNudgeSelected(0f, -4f); true }
                    ev.key == Key.DirectionDown -> { onNudgeSelected(0f, 4f); true }
                    else -> false
                }
            }
            // F18：稳定 key，仅随 documentId 变化
            .pointerInput(doc?.documentId) {
                detectTapGestures(
                    onTap = { tap ->
                        val curDoc = latestDoc ?: return@detectTapGestures
                        val vt = latestViewportTransform
                        val cSize = latestContentSize
                        if (latestEyedropper) {
                            val contentPt = vt.viewportToContent(tap.x, tap.y)
                            val nx = contentPt.x / cSize.width.coerceAtLeast(1)
                            val ny = contentPt.y / cSize.height.coerceAtLeast(1)
                            latestOnSampleColor(nx, ny)
                            return@detectTapGestures
                        }
                        if (!latestDrawMode && !latestPrivacyMode && !latestCropMode && !latestBusy) {
                            val docPt = mapViewportToDoc(tap) ?: return@detectTapGestures
                            val hit = hitTestLayersTopDown(curDoc, docPt.x, docPt.y)
                            latestOnSelectLayer(hit?.id)
                        }
                    },
                    onDoubleTap = {
                        // F34：双击在“适应画布（100% Fit）”与“真实 1:1 像素（100% 原始像素）”间切换
                        if (viewportState.zoom > 1.05f) {
                            viewportState.reset()
                        } else {
                            viewportState.zoom = real100Zoom
                            viewportState.pan = Offset.Zero
                        }
                    },
                )
            }
            .pointerInput(doc?.documentId) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    val curDoc = latestDoc ?: return@awaitEachGesture
                    if (latestEyedropper) return@awaitEachGesture

                    var multiTouch = false
                    var movedLayer = false
                    val singleFingerAction = when {
                        latestBusy -> "pan"
                        latestDrawMode -> "draw"
                        latestPrivacyMode -> "privacy"
                        latestPerspectiveMode -> detectPerspectiveCorner(firstDown.position, curDoc.canvas.perspective, latestViewportTransform, latestContentSize) ?: "pan"
                        latestCropMode -> detectCropHandle(firstDown.position, curDoc.canvas.crop, latestViewportTransform, latestContentSize) ?: "pan"
                        else -> {
                            val docPt = mapViewportToDoc(firstDown.position)
                            val hitLayer = if (docPt != null) hitTestLayersTopDown(curDoc, docPt.x, docPt.y) else null
                            if (hitLayer != null && !hitLayer.locked && hitLayer.supportsTransform) {
                                latestOnSelectLayer(hitLayer.id)
                                "layer:${hitLayer.id}"
                            } else "pan"
                        }
                    }

                    val isMutatingAction = singleFingerAction != "pan"
                    if (isMutatingAction) latestOnTempGesture(true)
                    try {
                        if (singleFingerAction == "draw" || singleFingerAction == "privacy") {
                            activeStrokePoints.clear()
                            mapViewportToDoc(firstDown.position)?.let { activeStrokePoints.add(it) }
                        } else if (singleFingerAction.startsWith("crop:")) {
                            draggingCropHandle = singleFingerAction
                        } else if (singleFingerAction.startsWith("persp:")) {
                            draggingPerspectiveCorner = singleFingerAction
                        }

                        var lastPos = firstDown.position
                        var lastDocPos = mapViewportToDoc(firstDown.position)

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val activePointers = event.changes.filter { it.pressed }
                            if (activePointers.isEmpty()) break

                            if (activePointers.size >= 2) {
                                // F18：第二指加入立即取消未提交的单指笔画/裁剪/拖拽，无缝切换双指缩放平移
                                if (!multiTouch) {
                                    multiTouch = true
                                    activeStrokePoints.clear()
                                    draggingCropHandle = null
                                    draggingPerspectiveCorner = null
                                    latestOnTempGesture(false)
                                }
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val nextZoom = (viewportState.zoom * zoomChange).coerceIn(0.5f, 10f)
                                val clamped = latestViewportTransform.clampedPan(
                                    viewportState.pan.x + panChange.x,
                                    viewportState.pan.y + panChange.y,
                                    nextZoom,
                                )
                                viewportState.zoom = nextZoom
                                viewportState.pan = Offset(clamped.x, clamped.y)
                                event.changes.forEach { it.consume() }
                                continue
                            }

                            if (multiTouch) continue
                            val change = activePointers.first()
                            val delta = change.position - lastPos
                            val curDocNow = latestDoc ?: break
                            val vtNow = latestViewportTransform
                            val cSizeNow = latestContentSize

                            when {
                                singleFingerAction == "draw" || singleFingerAction == "privacy" -> {
                                    val docPt = mapViewportToDoc(change.position)
                                    if (docPt != null) {
                                        val prev = activeStrokePoints.lastOrNull()
                                        if (prev == null || hypot(docPt.x - prev.x, docPt.y - prev.y) >= 2f) {
                                            activeStrokePoints.add(docPt)
                                        }
                                    }
                                    change.consume()
                                }
                                singleFingerAction.startsWith("persp:") -> {
                                    val contentPt = vtNow.viewportToContent(change.position.x, change.position.y)
                                    val nx = (contentPt.x / cSizeNow.width.coerceAtLeast(1)).coerceIn(-0.15f, 1.15f)
                                    val ny = (contentPt.y / cSizeNow.height.coerceAtLeast(1)).coerceIn(-0.15f, 1.15f)
                                    val q = curDocNow.canvas.perspective
                                    val nextQuad = when (singleFingerAction) {
                                        "persp:tl" -> q.copy(topLeft = PointNorm(nx, ny))
                                        "persp:tr" -> q.copy(topRight = PointNorm(nx, ny))
                                        "persp:br" -> q.copy(bottomRight = PointNorm(nx, ny))
                                        "persp:bl" -> q.copy(bottomLeft = PointNorm(nx, ny))
                                        else -> q
                                    }
                                    latestOnPerspectiveChange(nextQuad)
                                    change.consume()
                                }
                                singleFingerAction.startsWith("crop:") -> {
                                    // F13：通过统一 dragCropHandle 严格保持锁定比例约束
                                    val prevContent = vtNow.viewportToContent(lastPos.x, lastPos.y)
                                    val curContent = vtNow.viewportToContent(change.position.x, change.position.y)
                                    val dxNorm = (curContent.x - prevContent.x) / cSizeNow.width.coerceAtLeast(1)
                                    val dyNorm = (curContent.y - prevContent.y) / cSizeNow.height.coerceAtLeast(1)
                                    val nextCrop = EditorCoordinateMath.dragCropHandle(
                                        crop = curDocNow.canvas.crop,
                                        handle = singleFingerAction,
                                        dxNorm = dxNorm,
                                        dyNorm = dyNorm,
                                        refWidth = cSizeNow.width,
                                        refHeight = cSizeNow.height,
                                    )
                                    latestOnCropChange(nextCrop)
                                    change.consume()
                                }
                                singleFingerAction.startsWith("layer:") -> {
                                    // F14：采用手势前后两点经过完整逆矩阵（含透视/旋转/镜像/裁剪）后的文档空间差量驱动图层移动！
                                    val layerId = singleFingerAction.removePrefix("layer:")
                                    val curDocPt = mapViewportToDoc(change.position)
                                    if (curDocPt != null && lastDocPos != null) {
                                        val ddx = curDocPt.x - lastDocPos.x
                                        val ddy = curDocPt.y - lastDocPos.y
                                        if (abs(ddx) > 0.05f || abs(ddy) > 0.05f) {
                                            movedLayer = true
                                            latestOnDragLayer(layerId, ddx, ddy, true)
                                        }
                                        lastDocPos = curDocPt
                                    }
                                    change.consume()
                                }
                                else -> {
                                    if (viewportState.zoom > 1.02f) {
                                        val clamped = vtNow.clampedPan(
                                            viewportState.pan.x + delta.x,
                                            viewportState.pan.y + delta.y,
                                            viewportState.zoom,
                                        )
                                        viewportState.pan = Offset(clamped.x, clamped.y)
                                        change.consume()
                                    }
                                }
                            }
                            lastPos = change.position
                        }

                        // 抬手原子提交单条撤销历史
                        if (!multiTouch && !latestBusy) {
                            when {
                                singleFingerAction == "draw" && activeStrokePoints.isNotEmpty() -> {
                                    val cfg = latestDrawConfig
                                    latestOnStrokeCommit(
                                        BrushStroke(
                                            kind = cfg.brushKind,
                                            points = activeStrokePoints.toList(),
                                            colorArgb = cfg.colorArgb,
                                            widthDocUnits = cfg.widthDocUnits,
                                            opacity = cfg.opacity,
                                            hardness = cfg.hardness,
                                            filled = cfg.filled,
                                        ),
                                    )
                                }
                                singleFingerAction == "privacy" && activeStrokePoints.isNotEmpty() -> {
                                    val cfg = latestPrivacyConfig
                                    latestOnPrivacyCommit(
                                        PrivacyMaskRegion(
                                            kind = cfg.shapeKind,
                                            points = activeStrokePoints.toList(),
                                            brushWidthDocUnits = cfg.brushWidthDocUnits,
                                            erase = cfg.erase,
                                        ),
                                    )
                                }
                                singleFingerAction.startsWith("layer:") && movedLayer -> {
                                    val layerId = singleFingerAction.removePrefix("layer:")
                                    latestOnDragLayer(layerId, 0f, 0f, false)
                                }
                            }
                        }
                    } finally {
                        activeStrokePoints.clear()
                        draggingCropHandle = null
                        draggingPerspectiveCorner = null
                        if (isMutatingAction) latestOnTempGesture(false)
                    }
                }
            }
            .semantics { contentDescription = "图片编辑画布" },
    ) {
        val fit = viewportTransform.fitRect()

        // 1. 透明棋盘与预览图（精准对齐内容显示框，F34 分屏对比在同一视口坐标下裁切）
        if (previewBmp != null && !previewBmp.isRecycled && stageSize.width > 0 && stageSize.height > 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = viewportState.zoom
                        scaleY = viewportState.zoom
                        translationX = viewportState.pan.x
                        translationY = viewportState.pan.y
                    },
            ) {
                // 棋盘区域仅绘制在实际图像边界内
                Canvas(Modifier.fillMaxSize()) {
                    val cell = 10.dp.toPx()
                    val left = fit.left
                    val top = fit.top
                    val right = fit.right
                    val bottom = fit.bottom
                    clipRect(left, top, right, bottom) {
                        drawRect(Color.White.copy(alpha = 0.85f), Offset(left, top), Size(fit.width(), fit.height()))
                        var y = top
                        var row = 0
                        while (y < bottom) {
                            var x = left
                            var col = 0
                            while (x < right) {
                                if ((row + col) % 2 == 0) {
                                    drawRect(checkerAlt, Offset(x, y), Size(cell, cell))
                                }
                                x += cell; col++
                            }
                            y += cell; row++
                        }
                    }
                }

                val activeDisplayBmp = if (holdCompare && beforeBmp != null && !beforeBmp.isRecycled) beforeBmp else previewBmp
                Image(
                    bitmap = activeDisplayBmp.asImageBitmap(),
                    contentDescription = if (holdCompare) "修改前对比图" else "当前编辑预览图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(stagePaddingDp),
                )

                // F34：分屏对比在图像内容坐标系（fitRect）下裁切，与外层 graphicsLayer 同源缩放平移
                if (compareSplit && !holdCompare && beforeBmp != null && !beforeBmp.isRecycled) {
                    val splitLocalX = fit.left + fit.width() * compareSplitFraction.coerceIn(0.05f, 0.95f)
                    Image(
                        bitmap = beforeBmp.asImageBitmap(),
                        contentDescription = "左侧修改前对照",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(stagePaddingDp)
                            .drawWithContent {
                                // padding(stagePaddingDp) 内坐标需减去 stagePaddingPx
                                val clipRight = (splitLocalX - stagePaddingPx).coerceIn(0f, size.width)
                                clipRect(right = clipRight) {
                                    this@drawWithContent.drawContent()
                                }
                            },
                    )
                }
            }
        }

        // 2. 叠加绘制层：实时笔画预览、裁剪参考线、透视四角手柄、选中对象外框（永不导出）
        if (doc != null && stageSize.width > 0) {
            Canvas(Modifier.fillMaxSize()) {
                val docToOut = docToOutputMatrix ?: return@Canvas

                // F34：分屏对比中线使用同一 ViewportTransform 投影，缩放/平移后与图片裁切严丝合缝！
                if (compareSplit && !holdCompare && beforeBmp != null) {
                    val splitContentX = contentSize.width * compareSplitFraction.coerceIn(0.05f, 0.95f)
                    val topPt = viewportTransform.contentToViewport(splitContentX, 0f)
                    val botPt = viewportTransform.contentToViewport(splitContentX, contentSize.height.toFloat())
                    drawLine(Color.White, Offset(topPt.x, topPt.y), Offset(botPt.x, botPt.y), strokeWidth = 2.5.dp.toPx())
                }

                // 实时绘制中的笔画预览
                if (activeStrokePoints.size >= 2) {
                    val path = Path()
                    activeStrokePoints.forEachIndexed { i, docPt ->
                        val outPt = EditorCoordinateMath.mapPoint(docToOut, docPt.x, docPt.y)
                        val vPt = viewportTransform.contentToViewport(outPt.x, outPt.y)
                        if (i == 0) path.moveTo(vPt.x, vPt.y) else path.lineTo(vPt.x, vPt.y)
                    }
                    val previewColor = if (isPrivacyMode) Color(0xAA42A5F5) else Color(drawConfig.colorArgb)
                    val previewWidth = max(2f, (if (isPrivacyMode) privacyConfig.brushWidthDocUnits else drawConfig.widthDocUnits) * viewportTransform.effectiveScale())
                    drawPath(path, previewColor, style = Stroke(width = previewWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }

                // F11：透视四角可交互手柄
                if (isCropMode && perspectiveEditMode) {
                    val q = doc.canvas.perspective
                    val valid = EditorCoordinateMath.isValidPerspectiveQuad(q)
                    val pts = listOf(q.topLeft, q.topRight, q.bottomRight, q.bottomLeft).map { p ->
                        viewportTransform.contentToViewport(p.x * contentSize.width, p.y * contentSize.height)
                    }
                    val quadPath = Path().apply {
                        moveTo(pts[0].x, pts[0].y)
                        lineTo(pts[1].x, pts[1].y)
                        lineTo(pts[2].x, pts[2].y)
                        lineTo(pts[3].x, pts[3].y)
                        close()
                    }
                    val lineColor = if (valid) Color(0xFF38BDF8) else Color(0xFFEF4444)
                    drawPath(quadPath, lineColor, style = Stroke(2.dp.toPx()))
                    val r = 9.dp.toPx()
                    pts.forEach { pt ->
                        drawCircle(Color.White, r, Offset(pt.x, pt.y))
                        drawCircle(lineColor, r * 0.58f, Offset(pt.x, pt.y))
                    }
                } else if (isCropMode) {
                    // F12：建立在未裁剪旋转空间上的真实裁剪框与暗角蒙版
                    val crop = EditorCoordinateMath.clampCrop(doc.canvas.crop)
                    val tl = viewportTransform.contentToViewport(crop.left * contentSize.width, crop.top * contentSize.height)
                    val br = viewportTransform.contentToViewport(crop.right * contentSize.width, crop.bottom * contentSize.height)
                    val rectW = (br.x - tl.x).coerceAtLeast(8f)
                    val rectH = (br.y - tl.y).coerceAtLeast(8f)
                    val scrim = Color.Black.copy(alpha = 0.48f)
                    drawRect(scrim, Offset(0f, 0f), Size(size.width, tl.y.coerceAtLeast(0f)))
                    drawRect(scrim, Offset(0f, br.y), Size(size.width, (size.height - br.y).coerceAtLeast(0f)))
                    drawRect(scrim, Offset(0f, tl.y), Size(tl.x.coerceAtLeast(0f), rectH))
                    drawRect(scrim, Offset(br.x, tl.y), Size((size.width - br.x).coerceAtLeast(0f), rectH))

                    drawRect(Color.White.copy(alpha = 0.92f), Offset(tl.x, tl.y), Size(rectW, rectH), style = Stroke(1.5.dp.toPx()))
                    for (i in 1..2) {
                        val x = tl.x + rectW * i / 3f
                        val y = tl.y + rectH * i / 3f
                        drawLine(Color.White.copy(alpha = 0.45f), Offset(x, tl.y), Offset(x, br.y), 1.dp.toPx())
                        drawLine(Color.White.copy(alpha = 0.45f), Offset(tl.x, y), Offset(br.x, y), 1.dp.toPx())
                    }
                    // 现代 L 形四角折线手柄 + 四边中点条，清晰精确且不遮挡裁切边缘
                    val arm = minOf(20.dp.toPx(), rectW * 0.28f, rectH * 0.28f).coerceAtLeast(8.dp.toPx())
                    val armStroke = 3.5.dp.toPx()
                    val edgeBar = minOf(24.dp.toPx(), rectW * 0.25f, rectH * 0.25f).coerceAtLeast(10.dp.toPx())
                    // 左上
                    drawLine(Color.White, Offset(tl.x, tl.y), Offset(tl.x + arm, tl.y), armStroke, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(tl.x, tl.y), Offset(tl.x, tl.y + arm), armStroke, cap = StrokeCap.Round)
                    // 右上
                    drawLine(Color.White, Offset(br.x, tl.y), Offset(br.x - arm, tl.y), armStroke, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(br.x, tl.y), Offset(br.x, tl.y + arm), armStroke, cap = StrokeCap.Round)
                    // 左下
                    drawLine(Color.White, Offset(tl.x, br.y), Offset(tl.x + arm, br.y), armStroke, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(tl.x, br.y), Offset(tl.x, br.y - arm), armStroke, cap = StrokeCap.Round)
                    // 右下
                    drawLine(Color.White, Offset(br.x, br.y), Offset(br.x - arm, br.y), armStroke, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(br.x, br.y), Offset(br.x, br.y - arm), armStroke, cap = StrokeCap.Round)
                    // 四边中点拖拽条
                    val midX = (tl.x + br.x) * 0.5f
                    val midY = (tl.y + br.y) * 0.5f
                    drawLine(Color.White, Offset(midX - edgeBar * 0.5f, tl.y), Offset(midX + edgeBar * 0.5f, tl.y), armStroke, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(midX - edgeBar * 0.5f, br.y), Offset(midX + edgeBar * 0.5f, br.y), armStroke, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(tl.x, midY - edgeBar * 0.5f), Offset(tl.x, midY + edgeBar * 0.5f), armStroke, cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(br.x, midY - edgeBar * 0.5f), Offset(br.x, midY + edgeBar * 0.5f), armStroke, cap = StrokeCap.Round)
                }

                // 选中对象外框（支持透视后的精确四角投影，永不写入导出）
                val selected = doc.layers.firstOrNull { it.id == state.selectedLayerId && it !is EditorLayer.BaseImageLayer && it.visible }
                if (selected != null && !isCropMode) {
                    val (hw, hh) = layerHalfBounds(selected)
                    if (hw > 0f && hh > 0f) {
                        val corners = listOf(
                            PointNorm(-hw, -hh), PointNorm(hw, -hh),
                            PointNorm(hw, hh), PointNorm(-hw, hh),
                        )
                        val layerToDoc = EditorCoordinateMath.buildLayerLocalToDocMatrix(selected.transform)
                        val screenPts = corners.map { local ->
                            val dPt = EditorCoordinateMath.mapPoint(layerToDoc, local.x, local.y)
                            val oPt = EditorCoordinateMath.mapPoint(docToOut, dPt.x, dPt.y)
                            viewportTransform.contentToViewport(oPt.x, oPt.y)
                        }
                        val outline = Path().apply {
                            moveTo(screenPts[0].x, screenPts[0].y)
                            lineTo(screenPts[1].x, screenPts[1].y)
                            lineTo(screenPts[2].x, screenPts[2].y)
                            lineTo(screenPts[3].x, screenPts[3].y)
                            close()
                        }
                        val accent = if (selected.locked) Color(0xFF94A3B8) else Color(0xFF38BDF8)
                        drawPath(outline, accent, style = Stroke(width = 2.dp.toPx()))
                        screenPts.forEach { pt ->
                            drawCircle(Color.White, 5.dp.toPx(), Offset(pt.x, pt.y))
                            drawCircle(accent, 3.dp.toPx(), Offset(pt.x, pt.y))
                        }
                    }
                }
            }
        }

        // 3. 画布右上角控制：缩放复位（真实像素比例）与真·按住对比按钮（F34）
        if (doc != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (viewportState.zoom > 1.05f || viewportState.zoom < 0.95f) {
                    AssistChip(
                        onClick = { viewportState.reset() },
                        label = { Text("${realPixelPercent}% 复位") },
                    )
                }
                if (beforeBmp != null) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = if (holdCompare) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                        modifier = Modifier
                            .size(48.dp)
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    onHoldCompareChange(true)
                                    try {
                                        waitForUpOrCancellation()
                                    } finally {
                                        onHoldCompareChange(false)
                                    }
                                }
                            }
                            .semantics {
                                role = Role.Button
                                contentDescription = "按住对比${state.compareBaselineLabel}"
                                stateDescription = if (holdCompare) "正在显示对比原图" else "松开显示当前效果"
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.Compare,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = if (holdCompare) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // 仅在交互必要时显示轻量状态胶囊（绝不遮挡底部操作区）
            if (isEyedropper || holdCompare || state.jobs.previewRendering) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.jobs.previewRendering && !isEyedropper && !holdCompare) {
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.8.dp)
                        }
                        Text(
                            text = when {
                                isEyedropper -> "点击画面内容区域吸取颜色（返回可取消）"
                                holdCompare -> "按住对比：${state.compareBaselineLabel}"
                                else -> state.previewScaleNote.ifBlank { "渲染预览中…" }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (compareSplit && beforeBmp != null) {
            KiyoriSlider(
                value = compareSplitFraction,
                onValueChange = onCompareSplitFractionChange,
                valueRange = 0.05f..0.95f,
                compact = true,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 32.dp)
                    .widthIn(max = 340.dp)
                    .semantics { contentDescription = "分屏对比分割位置 ${(compareSplitFraction * 100).roundToInt()}%" },
            )
        }
        }
    }
}

private fun layerHalfBounds(layer: EditorLayer): Pair<Float, Float> = when (layer) {
    is EditorLayer.ImageOverlayLayer -> layer.widthDocUnits * 0.5f to layer.heightDocUnits * 0.5f
    is EditorLayer.ShapeLayer -> layer.widthDocUnits * 0.5f to layer.heightDocUnits * 0.5f
    is EditorLayer.TextLayer -> {
        val (w, h) = EditorCoordinateMath.measureTextLayerDocBounds(layer)
        w * 0.5f to h * 0.5f
    }
    else -> 0f to 0f
}

private fun hitTestLayersTopDown(doc: ImageEditorDocument, docX: Float, docY: Float): EditorLayer? {
    for (layer in doc.layers.asReversed()) {
        if (!layer.visible || layer is EditorLayer.BaseImageLayer) continue
        val (hw, hh) = layerHalfBounds(layer)
        if (hw > 0f && hh > 0f && EditorCoordinateMath.hitTestCenteredRect(docX, docY, layer.transform, hw, hh, slopDocUnits = 24f)) {
            return layer
        }
    }
    return null
}

private fun detectPerspectiveCorner(
    pos: Offset,
    quad: PerspectiveQuad,
    vt: ViewportTransform,
    contentSize: ImageSize,
): String? {
    val threshold = 52f
    val corners = listOf(
        "persp:tl" to vt.contentToViewport(quad.topLeft.x * contentSize.width, quad.topLeft.y * contentSize.height),
        "persp:tr" to vt.contentToViewport(quad.topRight.x * contentSize.width, quad.topRight.y * contentSize.height),
        "persp:br" to vt.contentToViewport(quad.bottomRight.x * contentSize.width, quad.bottomRight.y * contentSize.height),
        "persp:bl" to vt.contentToViewport(quad.bottomLeft.x * contentSize.width, quad.bottomLeft.y * contentSize.height),
    )
    corners.forEach { (id, pt) ->
        if (hypot(pos.x - pt.x, pos.y - pt.y) <= threshold) return id
    }
    return null
}

private fun detectCropHandle(
    pos: Offset,
    crop: CropSpec,
    vt: ViewportTransform,
    contentSize: ImageSize,
): String? {
    val c = EditorCoordinateMath.clampCrop(crop)
    val tl = vt.contentToViewport(c.left * contentSize.width, c.top * contentSize.height)
    val br = vt.contentToViewport(c.right * contentSize.width, c.bottom * contentSize.height)
    val cornerThreshold = 52f
    val corners = listOf(
        "crop:tl" to Offset(tl.x, tl.y),
        "crop:tr" to Offset(br.x, tl.y),
        "crop:bl" to Offset(tl.x, br.y),
        "crop:br" to Offset(br.x, br.y),
    )
    corners.forEach { (name, pt) ->
        if (hypot(pos.x - pt.x, pos.y - pt.y) <= cornerThreshold) return name
    }
    val edgeThreshold = 36f
    if (pos.y in tl.y..br.y) {
        if (abs(pos.x - tl.x) <= edgeThreshold) return "crop:l"
        if (abs(pos.x - br.x) <= edgeThreshold) return "crop:r"
    }
    if (pos.x in tl.x..br.x) {
        if (abs(pos.y - tl.y) <= edgeThreshold) return "crop:t"
        if (abs(pos.y - br.y) <= edgeThreshold) return "crop:b"
    }
    if (pos.x in tl.x..br.x && pos.y in tl.y..br.y) return "crop:move"
    return null
}
