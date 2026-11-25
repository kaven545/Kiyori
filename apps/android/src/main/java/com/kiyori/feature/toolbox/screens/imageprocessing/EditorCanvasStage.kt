package com.kiyori.feature.toolbox.screens.imageprocessing

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kiyori.data.imageprocessing.*
import com.kiyori.design.theme.KiyoriUiShapes
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** 画布评估中性底色 token（与 UI 主题语义分离，不强行全局黑底，也不用滤镜色污染 UI）。 */
@Composable
internal fun rememberEditorCanvasBackdrop(): Pair<Color, Color> {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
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

/**
 * 统一交互画布舞台：
 * - 单一 ViewportTransform 驱动双指缩放、平移、双击复位/100%、按住对比与分屏对比。
 * - 显式仲裁单指绘画/马赛克/裁剪手柄/对象拖拽与双指缩放冲突，第二指加入时自动取消误画线。
 * - 选中边框、裁剪参考线、笔刷预览仅渲染在叠加层，绝不进入导出栅格。
 */
@Composable
internal fun EditorCanvasStage(
    state: ImageEditorUiState,
    drawConfig: InteractiveDrawConfig,
    privacyConfig: InteractivePrivacyConfig,
    compareSplit: Boolean,
    compareSplitFraction: Float,
    holdCompare: Boolean,
    onCompareSplitFractionChange: (Float) -> Unit,
    onHoldCompareChange: (Boolean) -> Unit,
    onCropChange: (CropSpec) -> Unit,
    onStrokeCommit: (BrushStroke) -> Unit,
    onPrivacyCommit: (PrivacyMaskRegion) -> Unit,
    onSelectLayer: (String?) -> Unit,
    onDragLayer: (String, Float, Float, Boolean) -> Unit,
    onSampleColor: (Float, Float) -> Unit,
    onUndoShortcut: () -> Unit,
    onRedoShortcut: () -> Unit,
    onDeleteSelectedShortcut: () -> Unit,
    onNudgeSelected: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val doc = state.effectiveDocument
    val (backdrop, checkerAlt) = rememberEditorCanvasBackdrop()
    var stageSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember(doc?.documentId) { mutableFloatStateOf(1f) }
    var pan by remember(doc?.documentId) { mutableStateOf(Offset.Zero) }
    var activeStrokePoints by remember { mutableStateOf<List<PointNorm>>(emptyList()) }
    var draggingCropHandle by remember { mutableStateOf<String?>(null) }

    val previewBmp = state.previewBitmap
    val beforeBmp = state.beforePreviewBitmap
    val effectiveSize = remember(doc?.canvas, doc?.collage) {
        if (doc == null) ImageSize(1, 1)
        else EditorCoordinateMath.effectiveDocumentSize(doc.canvas)
    }

    val density = androidx.compose.ui.platform.LocalDensity.current
    val stagePaddingDp = 16.dp
    val stagePaddingPx = with(density) { stagePaddingDp.toPx() }

    val viewportTransform = remember(stageSize, effectiveSize, zoom, pan, stagePaddingPx) {
        ViewportTransform(
            viewportWidth = stageSize.width.toFloat().coerceAtLeast(1f),
            viewportHeight = stageSize.height.toFloat().coerceAtLeast(1f),
            contentWidth = effectiveSize.width.toFloat().coerceAtLeast(1f),
            contentHeight = effectiveSize.height.toFloat().coerceAtLeast(1f),
            zoom = zoom,
            panX = pan.x,
            panY = pan.y,
            paddingPx = stagePaddingPx,
        )
    }

    // 输出坐标 → 文档坐标的逆矩阵（使裁剪旋转后绘制/拖拽/命中测试依然 100% 精准）
    val outputToDocMatrix = remember(doc?.canvas, effectiveSize) {
        if (doc == null) null
        else EditorCoordinateMath.invertSafe(
            EditorCoordinateMath.buildDocumentToOutputMatrix(doc.canvas, effectiveSize.width, effectiveSize.height),
        )
    }

    fun viewportToDocPoint(pos: Offset): PointNorm? {
        val outPt = viewportTransform.viewportToContent(pos.x, pos.y)
        val inv = outputToDocMatrix ?: return outPt
        return EditorCoordinateMath.mapPoint(inv, outPt.x, outPt.y)
    }

    val isDrawMode = state.activeTool == EditorToolCategory.DRAW
    val isPrivacyMode = state.activeTool == EditorToolCategory.MOSAIC
    val isCropMode = state.activeTool == EditorToolCategory.CROP
    val isEyedropper = state.activeEyedropperTarget != null

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backdrop)
            .clipToBounds()
            .onSizeChanged { stageSize = it }
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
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
            .pointerInput(doc?.documentId, isEyedropper, viewportTransform) {
                detectTapGestures(
                    onTap = { tap ->
                        if (doc == null) return@detectTapGestures
                        if (isEyedropper) {
                            val contentPt = viewportTransform.viewportToContent(tap.x, tap.y)
                            onSampleColor(
                                (contentPt.x / effectiveSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                (contentPt.y / effectiveSize.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                            )
                            return@detectTapGestures
                        }
                        if (!isDrawMode && !isPrivacyMode && !isCropMode) {
                            val docPt = viewportToDocPoint(tap) ?: return@detectTapGestures
                            val hit = hitTestLayersTopDown(doc, docPt.x, docPt.y)
                            onSelectLayer(hit?.id)
                        }
                    },
                    onDoubleTap = {
                        if (zoom > 1.05f) {
                            zoom = 1f
                            pan = Offset.Zero
                        } else {
                            zoom = 2.4f
                            pan = Offset.Zero
                        }
                    },
                )
            }
            .pointerInput(doc?.documentId, state.activeTool, state.selectedLayerId, isEyedropper, drawConfig, privacyConfig, viewportTransform) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    if (doc == null || isEyedropper) return@awaitEachGesture

                    var multiTouch = false
                    val singleFingerAction = when {
                        isDrawMode -> "draw"
                        isPrivacyMode -> "privacy"
                        isCropMode -> detectCropHandle(firstDown.position, doc.canvas.crop, viewportTransform, effectiveSize) ?: "pan"
                        else -> {
                            val docPt = viewportToDocPoint(firstDown.position)
                            val hitLayer = if (docPt != null) hitTestLayersTopDown(doc, docPt.x, docPt.y) else null
                            if (hitLayer != null && !hitLayer.locked && hitLayer !is EditorLayer.BaseImageLayer) {
                                onSelectLayer(hitLayer.id)
                                "layer:${hitLayer.id}"
                            } else "pan"
                        }
                    }

                    if (singleFingerAction == "draw" || singleFingerAction == "privacy") {
                        val startDoc = viewportToDocPoint(firstDown.position)
                        if (startDoc != null) activeStrokePoints = listOf(startDoc)
                    } else if (singleFingerAction.startsWith("crop:")) {
                        draggingCropHandle = singleFingerAction
                    }

                    var lastPos = firstDown.position
                    var movedLayer = false
                    var accumDx = 0f
                    var accumDy = 0f

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val activePointers = event.changes.filter { it.pressed }
                        if (activePointers.isEmpty()) break

                        if (activePointers.size >= 2) {
                            // 第二指加入：立刻放弃未提交的单指笔画，防止误画线，无缝切换为双指缩放平移！
                            if (!multiTouch) {
                                multiTouch = true
                                activeStrokePoints = emptyList()
                                draggingCropHandle = null
                            }
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextZoom = (zoom * zoomChange).coerceIn(0.5f, 10f)
                            val clamped = viewportTransform.clampedPan(pan.x + panChange.x, pan.y + panChange.y, nextZoom)
                            zoom = nextZoom
                            pan = Offset(clamped.x, clamped.y)
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        if (multiTouch) continue
                        val change = activePointers.first()
                        val delta = change.position - lastPos
                        lastPos = change.position

                        when {
                            singleFingerAction == "draw" || singleFingerAction == "privacy" -> {
                                val docPt = viewportToDocPoint(change.position)
                                if (docPt != null) {
                                    val prev = activeStrokePoints.lastOrNull()
                                    if (prev == null || hypot(docPt.x - prev.x, docPt.y - prev.y) >= 2f) {
                                        activeStrokePoints = activeStrokePoints + docPt
                                    }
                                }
                                change.consume()
                            }
                            singleFingerAction.startsWith("crop:") -> {
                                val contentDeltaX = delta.x / (viewportTransform.effectiveScale() * effectiveSize.width.coerceAtLeast(1))
                                val contentDeltaY = delta.y / (viewportTransform.effectiveScale() * effectiveSize.height.coerceAtLeast(1))
                                onCropChange(applyCropHandleDrag(doc.canvas.crop, singleFingerAction, contentDeltaX, contentDeltaY))
                                change.consume()
                            }
                            singleFingerAction.startsWith("layer:") -> {
                                val layerId = singleFingerAction.removePrefix("layer:")
                                val scale = viewportTransform.effectiveScale().coerceAtLeast(0.05f)
                                accumDx += delta.x / scale
                                accumDy += delta.y / scale
                                if (abs(delta.x) > 0.1f || abs(delta.y) > 0.1f) {
                                    movedLayer = true
                                    onDragLayer(layerId, delta.x / scale, delta.y / scale, true)
                                }
                                change.consume()
                            }
                            else -> {
                                if (zoom > 1.02f) {
                                    val clamped = viewportTransform.clampedPan(pan.x + delta.x, pan.y + delta.y, zoom)
                                    pan = Offset(clamped.x, clamped.y)
                                    change.consume()
                                }
                            }
                        }
                    }

                    // 抬手提交单条原子撤销历史
                    if (!multiTouch) {
                        when {
                            singleFingerAction == "draw" && activeStrokePoints.isNotEmpty() -> {
                                onStrokeCommit(
                                    BrushStroke(
                                        kind = drawConfig.brushKind,
                                        points = activeStrokePoints,
                                        colorArgb = drawConfig.colorArgb,
                                        widthDocUnits = drawConfig.widthDocUnits,
                                        opacity = drawConfig.opacity,
                                        hardness = drawConfig.hardness,
                                        filled = drawConfig.filled,
                                    ),
                                )
                            }
                            singleFingerAction == "privacy" && activeStrokePoints.isNotEmpty() -> {
                                onPrivacyCommit(
                                    PrivacyMaskRegion(
                                        kind = privacyConfig.shapeKind,
                                        points = activeStrokePoints,
                                        brushWidthDocUnits = privacyConfig.brushWidthDocUnits,
                                        erase = privacyConfig.erase,
                                    ),
                                )
                            }
                            singleFingerAction.startsWith("layer:") && movedLayer -> {
                                val layerId = singleFingerAction.removePrefix("layer:")
                                onDragLayer(layerId, 0f, 0f, false)
                            }
                        }
                    }
                    activeStrokePoints = emptyList()
                    draggingCropHandle = null
                }
            }
            .semantics { contentDescription = "图片编辑画布" },
    ) {
        val fit = viewportTransform.fitRect()

        // 1. 透明棋盘底图（精准对齐内容显示框）
        if (previewBmp != null && !previewBmp.isRecycled && stageSize.width > 0 && stageSize.height > 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.x
                        translationY = pan.y
                    },
            ) {
                // 棋盘区域仅绘制在图像边界内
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

                // 主预览图像（来自唯一 ImageRenderPlan，与 ViewportTransform.fitRect 亚像素严格对齐）
                val activeDisplayBmp = if (holdCompare && beforeBmp != null && !beforeBmp.isRecycled) beforeBmp else previewBmp
                Image(
                    bitmap = activeDisplayBmp.asImageBitmap(),
                    contentDescription = if (holdCompare) "修改前对比图" else "当前编辑预览图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(stagePaddingDp),
                )

                // 分屏对比叠加层（裁剪左侧显示修改前对比基准）
                if (compareSplit && !holdCompare && beforeBmp != null && !beforeBmp.isRecycled) {
                    Image(
                        bitmap = beforeBmp.asImageBitmap(),
                        contentDescription = "左侧修改前对照",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(stagePaddingDp)
                            .drawWithContent {
                                clipRect(right = size.width * compareSplitFraction.coerceIn(0.05f, 0.95f)) {
                                    this@drawWithContent.drawContent()
                                }
                            },
                    )
                }
            }
        }

        // 2. 叠加绘制层：实时笔画预览、裁剪框三分线、选中对象外框（永不导出）
        if (doc != null && stageSize.width > 0) {
            Canvas(Modifier.fillMaxSize()) {
                val docToOut = EditorCoordinateMath.buildDocumentToOutputMatrix(doc.canvas, effectiveSize.width, effectiveSize.height)

                // 分屏对比中线指示
                if (compareSplit && !holdCompare && beforeBmp != null) {
                    val splitX = fit.left + fit.width() * compareSplitFraction.coerceIn(0.05f, 0.95f)
                    drawLine(Color.White, Offset(splitX, fit.top), Offset(splitX, fit.bottom), strokeWidth = 2.5.dp.toPx())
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

                // 裁剪模式交互参考线与角点手柄
                if (isCropMode) {
                    val crop = EditorCoordinateMath.clampCrop(doc.canvas.crop)
                    val tl = viewportTransform.contentToViewport(crop.left * effectiveSize.width, crop.top * effectiveSize.height)
                    val br = viewportTransform.contentToViewport(crop.right * effectiveSize.width, crop.bottom * effectiveSize.height)
                    val rectW = (br.x - tl.x).coerceAtLeast(8f)
                    val rectH = (br.y - tl.y).coerceAtLeast(8f)
                    // 暗角蒙版提示裁剪外区域
                    val scrim = Color.Black.copy(alpha = 0.48f)
                    drawRect(scrim, Offset(0f, 0f), Size(size.width, tl.y.coerceAtLeast(0f)))
                    drawRect(scrim, Offset(0f, br.y), Size(size.width, (size.height - br.y).coerceAtLeast(0f)))
                    drawRect(scrim, Offset(0f, tl.y), Size(tl.x.coerceAtLeast(0f), rectH))
                    drawRect(scrim, Offset(br.x, tl.y), Size((size.width - br.x).coerceAtLeast(0f), rectH))

                    // 外框 + 三分线
                    drawRect(Color.White, Offset(tl.x, tl.y), Size(rectW, rectH), style = Stroke(2.dp.toPx()))
                    for (i in 1..2) {
                        val x = tl.x + rectW * i / 3f
                        val y = tl.y + rectH * i / 3f
                        drawLine(Color.White.copy(alpha = 0.55f), Offset(x, tl.y), Offset(x, br.y), 1.dp.toPx())
                        drawLine(Color.White.copy(alpha = 0.55f), Offset(tl.x, y), Offset(br.x, y), 1.dp.toPx())
                    }
                    // 四个角点高亮手柄
                    val handleR = 8.dp.toPx()
                    listOf(Offset(tl.x, tl.y), Offset(br.x, tl.y), Offset(tl.x, br.y), Offset(br.x, br.y)).forEach { pt ->
                        drawCircle(Color.White, radius = handleR, center = pt)
                        drawCircle(Color(0xFF1A73E8), radius = handleR * 0.55f, center = pt)
                    }
                }

                // 选中对象虚线外框（绝不写入导出）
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
                        drawPath(outline, Color(0xFF38BDF8), style = Stroke(width = 2.dp.toPx()))
                        screenPts.forEach { pt ->
                            drawCircle(Color.White, 5.dp.toPx(), Offset(pt.x, pt.y))
                            drawCircle(Color(0xFF38BDF8), 3.dp.toPx(), Offset(pt.x, pt.y))
                        }
                    }
                }
            }
        }

        // 3. 画布角标：缩放复位、按住对比与预览语义提示（仅在需要时出现，不遮裁剪角点）
        if (doc != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (zoom > 1.05f || zoom < 0.95f) {
                    AssistChip(
                        onClick = { zoom = 1f; pan = Offset.Zero },
                        label = { Text("${(zoom * 100).toInt()}% 复位") },
                    )
                }
                if (beforeBmp != null) {
                    FilledTonalIconToggleButton(
                        checked = holdCompare,
                        onCheckedChange = onHoldCompareChange,
                        modifier = Modifier.size(40.dp).semantics { contentDescription = "对比${state.compareBaselineLabel}" },
                    ) {
                        Icon(Icons.Outlined.Compare, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
            }

            if (state.jobs.previewRendering || !state.previewHighQuality || isEyedropper || holdCompare) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.jobs.previewRendering) {
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.8.dp)
                        }
                        Text(
                            text = when {
                                isEyedropper -> "点击画面任意像素吸取颜色"
                                holdCompare -> "正在对比：${state.compareBaselineLabel}"
                                !state.previewHighQuality -> "交互采样预览，松手后自动精算"
                                else -> state.previewScaleNote
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (compareSplit && beforeBmp != null) {
            Slider(
                value = compareSplitFraction,
                onValueChange = onCompareSplitFractionChange,
                valueRange = 0.05f..0.95f,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 34.dp)
                    .widthIn(max = 360.dp),
            )
        }
    }
}

private fun layerHalfBounds(layer: EditorLayer): Pair<Float, Float> = when (layer) {
    is EditorLayer.ImageOverlayLayer -> layer.widthDocUnits * 0.5f to layer.heightDocUnits * 0.5f
    is EditorLayer.ShapeLayer -> layer.widthDocUnits * 0.5f to layer.heightDocUnits * 0.5f
    is EditorLayer.TextLayer -> {
        val approxW = min(layer.maxWidthDocUnits, max(layer.fontSizeDocUnits * 2f, layer.text.length * layer.fontSizeDocUnits * 0.65f))
        val approxH = max(layer.fontSizeDocUnits * 1.4f, layer.text.lines().size * layer.fontSizeDocUnits * layer.lineSpacingMultiplier)
        approxW * 0.5f to approxH * 0.5f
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

private fun detectCropHandle(
    pos: Offset,
    crop: CropSpec,
    vt: ViewportTransform,
    contentSize: ImageSize,
): String? {
    val c = EditorCoordinateMath.clampCrop(crop)
    val tl = vt.contentToViewport(c.left * contentSize.width, c.top * contentSize.height)
    val br = vt.contentToViewport(c.right * contentSize.width, c.bottom * contentSize.height)
    val threshold = 48f
    val corners = listOf(
        "crop:tl" to Offset(tl.x, tl.y),
        "crop:tr" to Offset(br.x, tl.y),
        "crop:bl" to Offset(tl.x, br.y),
        "crop:br" to Offset(br.x, br.y),
    )
    corners.forEach { (name, pt) ->
        if (hypot(pos.x - pt.x, pos.y - pt.y) <= threshold) return name
    }
    if (pos.x in tl.x..br.x && pos.y in tl.y..br.y) return "crop:move"
    return null
}

private fun applyCropHandleDrag(crop: CropSpec, handle: String, dx: Float, dy: Float): CropSpec {
    val next = when (handle) {
        "crop:tl" -> crop.copy(left = crop.left + dx, top = crop.top + dy)
        "crop:tr" -> crop.copy(right = crop.right + dx, top = crop.top + dy)
        "crop:bl" -> crop.copy(left = crop.left + dx, bottom = crop.bottom + dy)
        "crop:br" -> crop.copy(right = crop.right + dx, bottom = crop.bottom + dy)
        "crop:move" -> {
            val w = crop.right - crop.left
            val h = crop.bottom - crop.top
            val nl = (crop.left + dx).coerceIn(0f, 1f - w)
            val nt = (crop.top + dy).coerceIn(0f, 1f - h)
            crop.copy(left = nl, top = nt, right = nl + w, bottom = nt + h)
        }
        else -> crop
    }
    return EditorCoordinateMath.clampCrop(next)
}
