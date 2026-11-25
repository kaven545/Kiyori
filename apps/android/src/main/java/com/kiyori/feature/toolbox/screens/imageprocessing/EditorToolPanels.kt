package com.kiyori.feature.toolbox.screens.imageprocessing

import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.data.imageprocessing.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.util.Locale
import kotlin.math.roundToInt

private val paletteSwatches = listOf(
    AndroidColor.WHITE, AndroidColor.BLACK, Color(0xFFEF4444).hashCode(),
    AndroidColor.rgb(239, 68, 68), AndroidColor.rgb(249, 115, 22), AndroidColor.rgb(234, 179, 8),
    AndroidColor.rgb(34, 197, 94), AndroidColor.rgb(6, 182, 212), AndroidColor.rgb(59, 130, 246),
    AndroidColor.rgb(168, 85, 247), AndroidColor.rgb(236, 72, 153), AndroidColor.TRANSPARENT,
).let {
    listOf(
        AndroidColor.WHITE, AndroidColor.BLACK,
        AndroidColor.rgb(239, 68, 68), AndroidColor.rgb(249, 115, 22), AndroidColor.rgb(234, 179, 8),
        AndroidColor.rgb(34, 197, 94), AndroidColor.rgb(6, 182, 212), AndroidColor.rgb(59, 130, 246),
        AndroidColor.rgb(168, 85, 247), AndroidColor.rgb(236, 72, 153), AndroidColor.TRANSPARENT,
    )
}

/** 统一工具属性面板分发器：在手机底部稳定区与宽屏右侧栏完全共用同一套控件。 */
@Composable
internal fun EditorActiveToolPanel(
    tool: EditorToolCategory,
    state: ImageEditorUiState,
    vm: ImageEditorViewModel,
    drawConfig: InteractiveDrawConfig,
    onDrawConfigChange: (InteractiveDrawConfig) -> Unit,
    privacyConfig: InteractivePrivacyConfig,
    onPrivacyConfigChange: (InteractivePrivacyConfig) -> Unit,
    onPickOverlayImages: () -> Unit,
    onPickReplaceBase: () -> Unit,
    onPickWatermarkImage: () -> Unit,
    onPickCollageImages: () -> Unit,
    onPickBatchImages: () -> Unit,
    onRequestDeleteModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val doc = state.effectiveDocument
    val busy = state.jobs.hasBlockingOperation

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 工具确认/取消头（与全局导出严格区分）
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(tool.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (state.hasUncommittedToolDraft) {
                TextButton(enabled = !busy, onClick = vm::cancelToolDraft) { Text("取消") }
                FilledTonalButton(enabled = !busy, onClick = { vm.applyToolDraft("应用${tool.title}") }) {
                    Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("应用")
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (tool) {
                EditorToolCategory.CROP -> if (doc != null) CropGeometryPanel(doc, vm, busy)
                EditorToolCategory.ADJUST -> if (doc != null) AdjustmentsPanel(doc, vm, busy)
                EditorToolCategory.CURVE -> if (doc != null) CurveAndHslPanel(doc, state.histogram, vm, busy)
                EditorToolCategory.FILTER -> if (doc != null) FilterPresetsPanel(doc, state.filterThumbnails, vm, busy)
                EditorToolCategory.DRAW -> DrawToolPanel(drawConfig, state.sampledColorArgb, state.activeEyedropperTarget == "draw", onDrawConfigChange, { vm.setEyedropperTarget(if (state.activeEyedropperTarget == "draw") null else "draw") })
                EditorToolCategory.SHAPE -> if (doc != null) ShapeToolPanel(doc, state.selectedLayerId, vm, busy)
                EditorToolCategory.TEXT -> if (doc != null) TextToolPanel(doc, state.selectedLayerId, vm, busy)
                EditorToolCategory.MOSAIC -> PrivacyMosaicPanel(privacyConfig, onPrivacyConfigChange, vm, doc)
                EditorToolCategory.BLUR -> if (doc != null) DepthBlurPanel(doc, vm, busy)
                EditorToolCategory.LAYERS -> if (doc != null) LayersPanel(doc, state.selectedLayerId, vm, busy, onPickOverlayImages, onPickReplaceBase)
                EditorToolCategory.WATERMARK -> if (doc != null) WatermarkPanel(doc, state.watermarkPresets, vm, busy, onPickWatermarkImage)
                EditorToolCategory.COLLAGE -> CollageToolPanel(doc, vm, busy, onPickCollageImages)
                EditorToolCategory.RESIZE -> if (doc != null) ResizeCompressPanel(doc, vm, busy)
                EditorToolCategory.UPSCALE -> AiUpscalePanel(state, vm, busy, onRequestDeleteModel)
                EditorToolCategory.BATCH -> BatchProcessingPanel(state, vm, busy, onPickBatchImages)
            }
        }
    }
}

// =========================================================================
// 1. 裁剪与几何（含比例、拉直、90°旋转、镜像、透视矫正与画板扩展）
// =========================================================================
@Composable
private fun CropGeometryPanel(doc: ImageEditorDocument, vm: ImageEditorViewModel, busy: Boolean) {
    var customW by rememberSaveable { mutableStateOf("") }
    var customH by rememberSaveable { mutableStateOf("") }
    var showPerspective by rememberSaveable { mutableStateOf(false) }
    var showCanvasResize by rememberSaveable { mutableStateOf(false) }
    var canvasWText by remember(doc.canvas.width) { mutableStateOf(doc.canvas.width.toString()) }
    var canvasHText by remember(doc.canvas.height) { mutableStateOf(doc.canvas.height.toString()) }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledTonalIconButton(enabled = !busy, onClick = { vm.rotate90(false) }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.RotateLeft, "逆时针旋转 90°")
        }
        FilledTonalIconButton(enabled = !busy, onClick = { vm.rotate90(true) }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.RotateRight, "顺时针旋转 90°")
        }
        FilledTonalIconButton(enabled = !busy, onClick = vm::flipHorizontal, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Flip, "水平镜像")
        }
        FilledTonalIconButton(enabled = !busy, onClick = vm::flipVertical, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.SwapVert, "垂直镜像")
        }
        Spacer(Modifier.weight(1f))
        TextButton(enabled = !busy, onClick = vm::resetGeometry) { Text("复位") }
    }

    // 比例快捷项
    val aspects = listOf(
        "自由" to ("FREE" to null),
        "原比例" to ("ORIGINAL" to (doc.canvas.width.toFloat() / doc.canvas.height.coerceAtLeast(1))),
        "1:1" to ("1:1" to 1f),
        "4:3" to ("4:3" to 4f / 3f),
        "3:2" to ("3:2" to 3f / 2f),
        "16:9" to ("16:9" to 16f / 9f),
        "9:16" to ("9:16" to 9f / 16f),
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        aspects.forEach { (label, pair) ->
            val (key, ratio) = pair
            FilterChip(
                selected = doc.canvas.crop.aspectPreset == key,
                enabled = !busy,
                onClick = {
                    vm.updateToolDraft { cur ->
                        val nextCrop = if (ratio == null) cur.canvas.crop.copy(aspectPreset = "FREE")
                        else EditorCoordinateMath.fitCropAspect(cur.canvas.width, cur.canvas.height, ratio, key)
                        cur.copy(canvas = cur.canvas.copy(crop = nextCrop))
                    }
                },
                label = { Text(label) },
            )
        }
        AssistChip(
            enabled = !busy,
            onClick = {
                vm.updateToolDraft { cur ->
                    val c = cur.canvas.crop
                    val curRatio = ((c.right - c.left) * cur.canvas.width) / ((c.bottom - c.top) * cur.canvas.height).coerceAtLeast(1f)
                    val swapped = EditorCoordinateMath.fitCropAspect(cur.canvas.width, cur.canvas.height, 1f / curRatio.coerceAtLeast(0.05f), "SWAPPED")
                    cur.copy(canvas = cur.canvas.copy(crop = swapped))
                }
            },
            label = { Text("横竖切换") },
        )
    }

    // 自定义比例输入
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        KiyoriCompactTextField(customW, { if (it.length <= 4) customW = it }, Modifier.weight(1f), label = { Text("自定义宽比") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        KiyoriCompactTextField(customH, { if (it.length <= 4) customH = it }, Modifier.weight(1f), label = { Text("高比") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        OutlinedButton(
            enabled = !busy && (customW.toFloatOrNull() ?: 0f) > 0f && (customH.toFloatOrNull() ?: 0f) > 0f,
            onClick = {
                val r = customW.toFloat() / customH.toFloat()
                vm.updateToolDraft { cur -> cur.copy(canvas = cur.canvas.copy(crop = EditorCoordinateMath.fitCropAspect(cur.canvas.width, cur.canvas.height, r, "CUSTOM"))) }
            },
        ) { Text("套用") }
    }

    // 连续拉直角度 + 扩展画布开关
    NumericSliderRow(
        label = "拉直角度",
        value = doc.canvas.straightenDegrees,
        range = -45f..45f,
        suffix = "°",
        defaultValue = 0f,
        enabled = !busy,
        onValueChange = { deg -> vm.updateToolDraft { cur -> cur.copy(canvas = cur.canvas.copy(straightenDegrees = deg)) } },
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("旋转时扩展画布（保留四角并透明填充）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = doc.canvas.expandOnRotate, enabled = !busy, onCheckedChange = { v -> vm.updateToolDraft { it.copy(canvas = it.canvas.copy(expandOnRotate = v)) } })
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { showPerspective = !showPerspective }) { Text(if (showPerspective) "收起透视矫正" else "四角透视矫正") }
        TextButton(onClick = { showCanvasResize = !showCanvasResize }) { Text(if (showCanvasResize) "收起画板扩展" else "扩展画板（不重采样）") }
    }

    if (showPerspective) {
        val quad = doc.canvas.perspective
        val valid = EditorCoordinateMath.isValidPerspectiveQuad(quad)
        Text(
            if (valid) "四角归一化微调（单应变换经凸性验证）" else "当前四角自交或退化，已保护不应用无效矩阵",
            style = MaterialTheme.typography.bodySmall,
            color = if (valid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
        NumericSliderRow("左上角 X", quad.topLeft.x, 0f..0.4f, "", 0f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(topLeft = quad.topLeft.copy(x = v)))) }
        }
        NumericSliderRow("右上角 X", quad.topRight.x, 0.6f..1f, "", 1f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(topRight = quad.topRight.copy(x = v)))) }
        }
        NumericSliderRow("左下角 X", quad.bottomLeft.x, 0f..0.4f, "", 0f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(bottomLeft = quad.bottomLeft.copy(x = v)))) }
        }
        NumericSliderRow("右下角 X", quad.bottomRight.x, 0.6f..1f, "", 1f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(bottomRight = quad.bottomRight.copy(x = v)))) }
        }
    }

    if (showCanvasResize) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            KiyoriCompactTextField(canvasWText, { if (it.length <= 5 && it.all(Char::isDigit)) canvasWText = it }, Modifier.weight(1f), label = { Text("画板宽 px") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            KiyoriCompactTextField(canvasHText, { if (it.length <= 5 && it.all(Char::isDigit)) canvasHText = it }, Modifier.weight(1f), label = { Text("画板高 px") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            FilledTonalButton(
                enabled = !busy && canvasWText.toIntOrNull() != null && canvasHText.toIntOrNull() != null,
                onClick = { vm.resizeCanvasArtboard(canvasWText.toInt(), canvasHText.toInt(), doc.canvas.backgroundColorArgb) },
            ) { Text("应用画板") }
        }
    }
}

// =========================================================================
// 2. 专业调色（15 项互相独立的非线性/空间参数 + 精确数值输入 + 单项/整组复位）
// =========================================================================
private data class AdjustParamDef(
    val key: String,
    val title: String,
    val range: ClosedFloatingPointRange<Float>,
    val getter: (ImageAdjustments) -> Float,
    val setter: (ImageAdjustments, Float) -> ImageAdjustments,
)

private val adjustParams = listOf(
    AdjustParamDef("exposure", "曝光", -2f..2f, { it.exposure }, { a, v -> a.copy(exposure = v) }),
    AdjustParamDef("brightness", "亮度", -1f..1f, { it.brightness }, { a, v -> a.copy(brightness = v) }),
    AdjustParamDef("contrast", "对比度", -1f..1f, { it.contrast }, { a, v -> a.copy(contrast = v) }),
    AdjustParamDef("highlights", "高光", -1f..1f, { it.highlights }, { a, v -> a.copy(highlights = v) }),
    AdjustParamDef("shadows", "阴影", -1f..1f, { it.shadows }, { a, v -> a.copy(shadows = v) }),
    AdjustParamDef("whites", "白场", -1f..1f, { it.whites }, { a, v -> a.copy(whites = v) }),
    AdjustParamDef("blacks", "黑场", -1f..1f, { it.blacks }, { a, v -> a.copy(blacks = v) }),
    AdjustParamDef("saturation", "饱和度", -1f..1f, { it.saturation }, { a, v -> a.copy(saturation = v) }),
    AdjustParamDef("vibrance", "自然饱和度", -1f..1f, { it.vibrance }, { a, v -> a.copy(vibrance = v) }),
    AdjustParamDef("temperature", "色温", -1f..1f, { it.temperature }, { a, v -> a.copy(temperature = v) }),
    AdjustParamDef("tint", "色调", -1f..1f, { it.tint }, { a, v -> a.copy(tint = v) }),
    AdjustParamDef("clarity", "清晰度", -1f..1f, { it.clarity }, { a, v -> a.copy(clarity = v) }),
    AdjustParamDef("sharpen", "锐化", 0f..1f, { it.sharpen }, { a, v -> a.copy(sharpen = v) }),
    AdjustParamDef("denoise", "降噪", 0f..1f, { it.denoise }, { a, v -> a.copy(denoise = v) }),
    AdjustParamDef("vignette", "暗角", -1f..1f, { it.vignette }, { a, v -> a.copy(vignette = v) }),
)

@Composable
private fun AdjustmentsPanel(doc: ImageEditorDocument, vm: ImageEditorViewModel, busy: Boolean) {
    var selectedKey by rememberSaveable { mutableStateOf("exposure") }
    val activeDef = adjustParams.firstOrNull { it.key == selectedKey } ?: adjustParams.first()
    val currentVal = activeDef.getter(doc.adjustments)

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        adjustParams.forEach { def ->
            val nonZero = kotlin.math.abs(def.getter(doc.adjustments)) > 0.005f
            FilterChip(
                selected = def.key == activeDef.key,
                onClick = { selectedKey = def.key },
                label = { Text(if (nonZero) "${def.title} •" else def.title) },
            )
        }
    }

    NumericSliderRow(
        label = activeDef.title,
        value = currentVal,
        range = activeDef.range,
        suffix = if (activeDef.key == "exposure") " EV" else "",
        defaultValue = 0f,
        enabled = !busy,
        scaleDisplay = if (activeDef.key == "exposure") 1f else 100f,
        onValueChange = { v -> vm.updateToolDraft { cur -> cur.copy(adjustments = activeDef.setter(cur.adjustments, v)) } },
    )

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("色温/色调为相对平衡调节；降噪采用边缘保护双边滤波。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        TextButton(enabled = !busy && !doc.adjustments.isNeutral(), onClick = {
            vm.updateToolDraft { it.copy(adjustments = ImageAdjustments()) }
        }) { Text("全部复位") }
    }
}

// =========================================================================
// 3. 曲线、直方图与 HSL 6 分色调节
// =========================================================================
@Composable
private fun CurveAndHslPanel(doc: ImageEditorDocument, histogram: ImageHistogram?, vm: ImageEditorViewModel, busy: Boolean) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var channel by rememberSaveable { mutableStateOf("RGB") }
    var hslBandIndex by rememberSaveable { mutableIntStateOf(0) }

    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf("RGB 曲线与直方图", "HSL 分色").forEachIndexed { idx, title ->
            SegmentedButton(selected = tab == idx, onClick = { tab = idx }, shape = SegmentedButtonDefaults.itemShape(idx, 2)) {
                Text(title)
            }
        }
    }

    if (tab == 0) {
        // 直方图 + 曲线可视化
        if (histogram != null) {
            val lumaColor = MaterialTheme.colorScheme.primary
            val borderColor = MaterialTheme.colorScheme.outlineVariant
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(KiyoriUiShapes.small)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, borderColor, KiyoriUiShapes.small)
                    .padding(4.dp),
            ) {
                val maxV = histogram.maxCount.coerceAtLeast(1).toFloat()
                val stepW = size.width / 256f
                for (i in 0 until 256 step 2) {
                    val h = (histogram.luma[i] / maxV) * size.height
                    drawLine(lumaColor.copy(alpha = 0.35f), Offset(i * stepW, size.height), Offset(i * stepW, size.height - h), strokeWidth = stepW * 1.8f)
                }
                val activePts = when (channel) {
                    "R" -> doc.curve.red
                    "G" -> doc.curve.green
                    "B" -> doc.curve.blue
                    else -> doc.curve.master
                }
                val lut = CompiledCurveLuts.buildLut(activePts)
                val path = Path()
                for (i in 0..255 step 4) {
                    val x = (i / 255f) * size.width
                    val y = (1f - lut[i] / 255f) * size.height
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val strokeColor = when (channel) {
                    "R" -> Color(0xFFEF4444)
                    "G" -> Color(0xFF22C55E)
                    "B" -> Color(0xFF3B82F6)
                    else -> lumaColor
                }
                drawPath(path, strokeColor, style = Stroke(2.dp.toPx()))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("RGB", "R", "G", "B").forEach { ch ->
                FilterChip(selected = channel == ch, onClick = { channel = ch }, label = { Text(ch) })
            }
            Spacer(Modifier.weight(1f))
            TextButton(enabled = !busy && !doc.curve.isNeutral(), onClick = {
                vm.updateToolDraft { it.copy(curve = ToneCurveSpec()) }
            }) { Text("重置曲线") }
        }

        val currentPts = when (channel) {
            "R" -> doc.curve.red
            "G" -> doc.curve.green
            "B" -> doc.curve.blue
            else -> doc.curve.master
        }
        val lut = remember(currentPts) { CompiledCurveLuts.buildLut(currentPts) }
        val shadowY = lut[64] / 255f
        val midY = lut[128] / 255f
        val highY = lut[192] / 255f

        fun updateThreePoints(s: Float, m: Float, h: Float) {
            val pts = listOf(
                CurvePoint(0f, 0f),
                CurvePoint(0.25f, s.coerceIn(0f, 1f)),
                CurvePoint(0.5f, m.coerceIn(0f, 1f)),
                CurvePoint(0.75f, h.coerceIn(0f, 1f)),
                CurvePoint(1f, 1f),
            )
            vm.updateToolDraft { cur ->
                val nextCurve = when (channel) {
                    "R" -> cur.curve.copy(red = pts)
                    "G" -> cur.curve.copy(green = pts)
                    "B" -> cur.curve.copy(blue = pts)
                    else -> cur.curve.copy(master = pts)
                }
                cur.copy(curve = nextCurve)
            }
        }
        NumericSliderRow("暗部节点 (25%)", shadowY, 0f..1f, "", 0.25f, !busy, 100f) { updateThreePoints(it, midY, highY) }
        NumericSliderRow("中调节点 (50%)", midY, 0f..1f, "", 0.50f, !busy, 100f) { updateThreePoints(shadowY, it, highY) }
        NumericSliderRow("亮部节点 (75%)", highY, 0f..1f, "", 0.75f, !busy, 100f) { updateThreePoints(shadowY, midY, it) }
    } else {
        val bandNames = listOf("红", "橙", "黄", "绿", "蓝", "紫")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            bandNames.forEachIndexed { idx, name ->
                FilterChip(selected = hslBandIndex == idx, onClick = { hslBandIndex = idx }, label = { Text(name) })
            }
            TextButton(enabled = !busy && !doc.hsl.isNeutral(), onClick = { vm.updateToolDraft { it.copy(hsl = HslAdjustmentSpec()) } }) { Text("复位") }
        }
        val band = when (hslBandIndex) {
            0 -> doc.hsl.red; 1 -> doc.hsl.orange; 2 -> doc.hsl.yellow
            3 -> doc.hsl.green; 4 -> doc.hsl.blue; else -> doc.hsl.purple
        }
        fun updateBand(next: HslBand) {
            vm.updateToolDraft { cur ->
                val nextHsl = when (hslBandIndex) {
                    0 -> cur.hsl.copy(red = next); 1 -> cur.hsl.copy(orange = next); 2 -> cur.hsl.copy(yellow = next)
                    3 -> cur.hsl.copy(green = next); 4 -> cur.hsl.copy(blue = next); else -> cur.hsl.copy(purple = next)
                }
                cur.copy(hsl = nextHsl)
            }
        }
        NumericSliderRow("色相", band.hueShiftDegrees, -30f..30f, "°", 0f, !busy) { updateBand(band.copy(hueShiftDegrees = it)) }
        NumericSliderRow("饱和度", band.saturationDelta, -1f..1f, "", 0f, !busy, 100f) { updateBand(band.copy(saturationDelta = it)) }
        NumericSliderRow("明度", band.luminanceDelta, -1f..1f, "", 0f, !busy, 100f) { updateBand(band.copy(luminanceDelta = it)) }
    }
}

// =========================================================================
// 4. 滤镜预设（10 套视觉差异明显，缩略图 + 强度，不覆盖用户手动调节）
// =========================================================================
@Composable
private fun FilterPresetsPanel(
    doc: ImageEditorDocument,
    thumbnails: Map<String, android.graphics.Bitmap>,
    vm: ImageEditorViewModel,
    busy: Boolean,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BuiltInFilterPreset.entries.forEach { preset ->
            val selected = doc.filter.presetId == preset.id
            Column(
                modifier = Modifier
                    .width(68.dp)
                    .clip(KiyoriUiShapes.control)
                    .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, KiyoriUiShapes.control)
                    .clickable(enabled = !busy) {
                        vm.updateToolDraft { cur -> cur.copy(filter = cur.filter.copy(presetId = preset.id)) }
                    }
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val bmp = thumbnails[preset.id]
                if (bmp != null && !bmp.isRecycled) {
                    Image(bmp.asImageBitmap(), preset.title, Modifier.size(54.dp).clip(KiyoriUiShapes.small), contentScale = ContentScale.Crop)
                } else {
                    Box(Modifier.size(54.dp).clip(KiyoriUiShapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh))
                }
                Text(preset.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (doc.filter.presetId != BuiltInFilterPreset.ORIGINAL.id) {
        NumericSliderRow(
            label = "滤镜强度",
            value = doc.filter.intensity,
            range = 0f..1f,
            suffix = "%",
            defaultValue = 1f,
            enabled = !busy,
            scaleDisplay = 100f,
            onValueChange = { v -> vm.updateToolDraft { cur -> cur.copy(filter = cur.filter.copy(intensity = v)) } },
        )
    }
}

// =========================================================================
// 5. 涂鸦画笔（含橡皮/荧光笔/形状笔、HEX/吸色器）
// =========================================================================
@Composable
private fun DrawToolPanel(
    config: InteractiveDrawConfig,
    sampledColor: Int?,
    eyedropperActive: Boolean,
    onChange: (InteractiveDrawConfig) -> Unit,
    onToggleEyedropper: () -> Unit,
) {
    LaunchedEffect(sampledColor) {
        if (sampledColor != null && eyedropperActive) {
            onChange(config.copy(colorArgb = sampledColor))
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BrushKind.entries.forEach { kind ->
            FilterChip(selected = config.brushKind == kind, onClick = { onChange(config.copy(brushKind = kind)) }, label = { Text(kind.title) })
        }
    }
    if (config.brushKind != BrushKind.ERASER) {
        ColorSwatchRow(
            selectedColor = config.colorArgb,
            includeTransparent = false,
            eyedropperActive = eyedropperActive,
            onSelect = { onChange(config.copy(colorArgb = it)) },
            onToggleEyedropper = onToggleEyedropper,
        )
    }
    NumericSliderRow("粗细", config.widthDocUnits, 2f..120f, " px", 16f, true) { onChange(config.copy(widthDocUnits = it)) }
    if (config.brushKind != BrushKind.ERASER) {
        NumericSliderRow("不透明度", config.opacity, 0.05f..1f, "%", 1f, true, 100f) { onChange(config.copy(opacity = it)) }
        if (config.brushKind == BrushKind.FREEHAND) {
            NumericSliderRow("边缘硬度", config.hardness, 0.1f..1f, "%", 0.85f, true, 100f) { onChange(config.copy(hardness = it)) }
        }
        if (config.brushKind == BrushKind.RECT || config.brushKind == BrushKind.OVAL) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("实心填充", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Switch(checked = config.filled, onCheckedChange = { onChange(config.copy(filled = it)) })
            }
        }
    }
    Text("单指在画布绘制，双指缩放平移；橡皮仅擦除涂鸦层，不破坏原图。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// =========================================================================
// 6. 形状标注（含独立按钮微调替代拖拽）
// =========================================================================
@Composable
private fun ShapeToolPanel(doc: ImageEditorDocument, selectedLayerId: String?, vm: ImageEditorViewModel, busy: Boolean) {
    var strokeColor by remember { mutableIntStateOf(AndroidColor.rgb(239, 68, 68)) }
    var fillColor by remember { mutableIntStateOf(AndroidColor.TRANSPARENT) }
    val selected = doc.layers.firstOrNull { it.id == selectedLayerId } as? EditorLayer.ShapeLayer

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ShapeKind.entries.forEach { kind ->
            FilledTonalButton(enabled = !busy, onClick = { vm.addShapeLayer(kind, strokeColor, fillColor, 10f) }) {
                Text("+ ${kind.title}")
            }
        }
    }
    Text("描边色", style = MaterialTheme.typography.labelSmall)
    ColorSwatchRow(selected?.strokeColorArgb ?: strokeColor, includeTransparent = true, eyedropperActive = false, onSelect = { c ->
        strokeColor = c
        selected?.let { l -> vm.updateLayer(l.id, "修改形状描边", liveDraft = true) { (it as EditorLayer.ShapeLayer).copy(strokeColorArgb = c) } }
    })
    Text("填充色", style = MaterialTheme.typography.labelSmall)
    ColorSwatchRow(selected?.fillColorArgb ?: fillColor, includeTransparent = true, eyedropperActive = false, onSelect = { c ->
        fillColor = c
        selected?.let { l -> vm.updateLayer(l.id, "修改形状填充", liveDraft = true) { (it as EditorLayer.ShapeLayer).copy(fillColorArgb = c) } }
    })
    if (selected != null) {
        NumericSliderRow("描边粗细", selected.strokeWidthDocUnits, 1f..60f, " px", 10f, !busy) { v ->
            vm.updateLayer(selected.id, "形状粗细", liveDraft = true) { (it as EditorLayer.ShapeLayer).copy(strokeWidthDocUnits = v) }
        }
        LayerTransformAccessibleControls(selected, vm, busy)
    }
}

// =========================================================================
// 7. 文字图层（多行、中英文与 Emoji、字体/粗斜/对齐/描边/阴影/背景/无障碍微调）
// =========================================================================
@Composable
private fun TextToolPanel(doc: ImageEditorDocument, selectedLayerId: String?, vm: ImageEditorViewModel, busy: Boolean) {
    val selected = doc.layers.firstOrNull { it.id == selectedLayerId } as? EditorLayer.TextLayer
    var inputText by remember(selected?.id) { mutableStateOf(selected?.text.orEmpty()) }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        KiyoriCompactTextField(
            value = inputText,
            onValueChange = { v ->
                inputText = v
                if (selected != null) {
                    vm.updateLayer(selected.id, "编辑文字", liveDraft = true) { (it as EditorLayer.TextLayer).copy(text = v, name = v.trim().take(12).ifBlank { "文字" }) }
                }
            },
            modifier = Modifier.weight(1f),
            label = { Text(if (selected != null) "编辑选中文字" else "输入文字内容（支持多行）") },
            maxLines = 3,
        )
        FilledTonalButton(
            enabled = !busy && inputText.isNotBlank(),
            onClick = {
                if (selected == null) {
                    vm.addTextLayer(inputText)
                    inputText = ""
                } else {
                    vm.applyToolDraft("更新文字")
                }
            },
        ) { Text(if (selected == null) "添加" else "确认") }
    }

    if (selected != null) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = selected.bold, onClick = { vm.updateLayer(selected.id, "粗体") { (it as EditorLayer.TextLayer).copy(bold = !it.bold) } }, label = { Text("粗体") })
            FilterChip(selected = selected.italic, onClick = { vm.updateLayer(selected.id, "斜体") { (it as EditorLayer.TextLayer).copy(italic = !it.italic) } }, label = { Text("斜体") })
            TextAlignKind.entries.forEach { align ->
                FilterChip(selected = selected.alignment == align, onClick = { vm.updateLayer(selected.id, "对齐") { (it as EditorLayer.TextLayer).copy(alignment = align) } }, label = { Text(align.title) })
            }
            listOf("sans-serif" to "无衬线", "serif" to "衬线", "monospace" to "等宽").forEach { (family, title) ->
                FilterChip(selected = selected.fontFamilyName == family, onClick = { vm.updateLayer(selected.id, "字体") { (it as EditorLayer.TextLayer).copy(fontFamilyName = family) } }, label = { Text(title) })
            }
        }
        NumericSliderRow("字号", selected.fontSizeDocUnits, 14f..240f, " px", 54f, !busy) { v ->
            vm.updateLayer(selected.id, "字号", liveDraft = true) { (it as EditorLayer.TextLayer).copy(fontSizeDocUnits = v) }
        }
        NumericSliderRow("行距", selected.lineSpacingMultiplier, 0.8f..2.2f, "×", 1.2f, !busy) { v ->
            vm.updateLayer(selected.id, "行距", liveDraft = true) { (it as EditorLayer.TextLayer).copy(lineSpacingMultiplier = v) }
        }
        Text("文字颜色", style = MaterialTheme.typography.labelSmall)
        ColorSwatchRow(selected.colorArgb, includeTransparent = false, eyedropperActive = false, onSelect = { c ->
            vm.updateLayer(selected.id, "文字颜色", liveDraft = true) { (it as EditorLayer.TextLayer).copy(colorArgb = c) }
        })
        Text("描边色 / 背景色", style = MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = AndroidColor.alpha(selected.strokeColorArgb) > 0, onClick = {
                val next = if (AndroidColor.alpha(selected.strokeColorArgb) > 0) AndroidColor.TRANSPARENT else AndroidColor.BLACK
                vm.updateLayer(selected.id, "文字描边") { (it as EditorLayer.TextLayer).copy(strokeColorArgb = next, strokeWidthDocUnits = if (next == 0) 0f else 4f) }
            }, label = { Text("描边") })
            FilterChip(selected = AndroidColor.alpha(selected.backgroundColorArgb) > 0, onClick = {
                val next = if (AndroidColor.alpha(selected.backgroundColorArgb) > 0) AndroidColor.TRANSPARENT else AndroidColor.argb(160, 0, 0, 0)
                vm.updateLayer(selected.id, "文字背景") { (it as EditorLayer.TextLayer).copy(backgroundColorArgb = next) }
            }, label = { Text("底色气泡") })
        }
        LayerTransformAccessibleControls(selected, vm, busy)
    }
}

// =========================================================================
// 8. 马赛克、局部虚化与纯色遮挡
// =========================================================================
@Composable
private fun PrivacyMosaicPanel(
    config: InteractivePrivacyConfig,
    onChange: (InteractivePrivacyConfig) -> Unit,
    vm: ImageEditorViewModel,
    doc: ImageEditorDocument?,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        PrivacyEffectMode.entries.forEachIndexed { idx, mode ->
            SegmentedButton(selected = config.mode == mode, onClick = { onChange(config.copy(mode = mode)) }, shape = SegmentedButtonDefaults.itemShape(idx, PrivacyEffectMode.entries.size)) {
                Text(mode.title)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(PrivacyMaskShapeKind.BRUSH to "笔刷", PrivacyMaskShapeKind.RECT to "矩形", PrivacyMaskShapeKind.OVAL to "椭圆").forEach { (k, label) ->
            FilterChip(selected = config.shapeKind == k, onClick = { onChange(config.copy(shapeKind = k)) }, label = { Text(label) })
        }
        FilterChip(selected = config.erase, onClick = { onChange(config.copy(erase = !config.erase)) }, label = { Text("橡皮擦除") })
    }
    when (config.mode) {
        PrivacyEffectMode.MOSAIC -> NumericSliderRow("马赛克块大小", config.blockSizeDocUnits, 6f..96f, " px", 22f, true) { onChange(config.copy(blockSizeDocUnits = it)) }
        PrivacyEffectMode.BLUR -> NumericSliderRow("模糊半径", config.blurRadiusDocUnits, 4f..54f, " px", 18f, true) { onChange(config.copy(blurRadiusDocUnits = it)) }
        PrivacyEffectMode.SOLID_REDACT -> ColorSwatchRow(config.solidColorArgb, includeTransparent = false, eyedropperActive = false, onSelect = { onChange(config.copy(solidColorArgb = it)) })
    }
    if (config.shapeKind == PrivacyMaskShapeKind.BRUSH) {
        NumericSliderRow("笔刷尺寸", config.brushWidthDocUnits, 10f..140f, " px", 44f, true) { onChange(config.copy(brushWidthDocUnits = it)) }
    }
    val hasPrivacyLayer = doc?.layers?.any { it is EditorLayer.PrivacyEffectLayer } == true
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("在画布涂抹即生效并烤入导出栅格；彻底隐藏敏感信息请选“纯色遮挡”。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (hasPrivacyLayer) {
            TextButton(onClick = {
                vm.commitDirect("清除隐私遮挡") { cur -> cur.copy(layers = cur.layers.filterNot { it is EditorLayer.PrivacyEffectLayer }) }
            }) { Text("清空") }
        }
    }
}

// =========================================================================
// 9. 虚化（全图 / 径向 / 线性景深 + 羽化 + 反选）
// =========================================================================
@Composable
private fun DepthBlurPanel(doc: ImageEditorDocument, vm: ImageEditorViewModel, busy: Boolean) {
    val blur = doc.depthBlur
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(DepthBlurMode.NONE to "关闭", DepthBlurMode.GLOBAL to "全图", DepthBlurMode.RADIAL to "径向景深", DepthBlurMode.LINEAR to "线性景深").forEach { (mode, title) ->
            FilterChip(
                selected = blur.mode == mode,
                enabled = !busy,
                onClick = { vm.updateToolDraft { cur -> cur.copy(depthBlur = cur.depthBlur.copy(mode = mode)) } },
                label = { Text(title) },
            )
        }
    }
    if (blur.mode != DepthBlurMode.NONE) {
        NumericSliderRow("模糊强度", blur.radiusDocUnits, 1f..56f, " px", 16f, !busy) { v ->
            vm.updateToolDraft { cur -> cur.copy(depthBlur = cur.depthBlur.copy(radiusDocUnits = v)) }
        }
        if (blur.mode == DepthBlurMode.RADIAL || blur.mode == DepthBlurMode.LINEAR) {
            NumericSliderRow("清晰范围", blur.innerRadius, 0.05f..0.75f, "%", 0.22f, !busy, 100f) { v ->
                vm.updateToolDraft { cur -> cur.copy(depthBlur = cur.depthBlur.copy(innerRadius = v, outerRadius = maxOf(v + 0.08f, cur.depthBlur.outerRadius))) }
            }
            NumericSliderRow("过渡羽化", blur.outerRadius, 0.15f..1.2f, "%", 0.50f, !busy, 100f) { v ->
                vm.updateToolDraft { cur -> cur.copy(depthBlur = cur.depthBlur.copy(outerRadius = maxOf(cur.depthBlur.innerRadius + 0.05f, v))) }
            }
            if (blur.mode == DepthBlurMode.LINEAR) {
                NumericSliderRow("方向角度", blur.angleDegrees, -90f..90f, "°", 0f, !busy) { v ->
                    vm.updateToolDraft { cur -> cur.copy(depthBlur = cur.depthBlur.copy(angleDegrees = v)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("反转模糊区域", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Switch(checked = blur.inverted, enabled = !busy, onCheckedChange = { inv -> vm.updateToolDraft { cur -> cur.copy(depthBlur = cur.depthBlur.copy(inverted = inv)) } })
            }
        }
    }
}

// =========================================================================
// 10. 图层管理、图片叠加与局部调节遮罩
// =========================================================================
@Composable
private fun LayersPanel(
    doc: ImageEditorDocument,
    selectedLayerId: String?,
    vm: ImageEditorViewModel,
    busy: Boolean,
    onPickOverlayImages: () -> Unit,
    onPickReplaceBase: () -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTonalButton(enabled = !busy, onClick = onPickOverlayImages) {
            Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("添加贴图/叠加")
        }
        OutlinedButton(enabled = !busy, onClick = onPickReplaceBase) { Text("替换底图") }
        OutlinedButton(enabled = !busy, onClick = { vm.addLocalAdjustmentLayer(LocalMaskKind.RADIAL) }) { Text("+ 局部调色") }
    }

    doc.layers.asReversed().forEachIndexed { revIdx, layer ->
        val realIdx = doc.layers.lastIndex - revIdx
        val selected = layer.id == selectedLayerId
        Surface(
            shape = KiyoriUiShapes.control,
            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().clickable { vm.selectLayer(layer.id) },
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.updateLayer(layer.id, "切换可见") { it.withVisibility(!it.visible) } }, modifier = Modifier.size(40.dp)) {
                    Icon(if (layer.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, if (layer.visible) "隐藏图层" else "显示图层")
                }
                Column(Modifier.weight(1f)) {
                    Text(layer.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("不透明度 ${(layer.opacity * 100).roundToInt()}% · ${layer.blendMode.title}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(enabled = !busy && realIdx < doc.layers.lastIndex, onClick = { vm.moveLayerOrder(layer.id, 1) }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Outlined.KeyboardArrowUp, "上移图层")
                }
                IconButton(enabled = !busy && realIdx > 0, onClick = { vm.moveLayerOrder(layer.id, -1) }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Outlined.KeyboardArrowDown, "下移图层")
                }
                IconButton(onClick = { vm.updateLayer(layer.id, "切换锁定") { it.withLocked(!it.locked) } }, modifier = Modifier.size(40.dp)) {
                    Icon(if (layer.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, if (layer.locked) "解锁图层" else "锁定图层")
                }
                if (layer !is EditorLayer.BaseImageLayer) {
                    IconButton(enabled = !busy, onClick = { vm.duplicateLayer(layer.id) }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Outlined.ContentCopy, "复制图层")
                    }
                    IconButton(enabled = !busy, onClick = { vm.deleteLayer(layer.id) }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Outlined.DeleteOutline, "删除图层")
                    }
                }
            }
        }
    }

    val selected = doc.layers.firstOrNull { it.id == selectedLayerId }
    if (selected != null) {
        NumericSliderRow("选中图层不透明度", selected.opacity, 0f..1f, "%", 1f, !busy, 100f) { v ->
            vm.updateLayer(selected.id, "透明度", liveDraft = true) { it.withOpacity(v) }
        }
        if (selected is EditorLayer.LocalAdjustmentLayer) {
            NumericSliderRow("局部曝光", selected.exposure, -2f..2f, " EV", 0f, !busy) { v ->
                vm.updateLayer(selected.id, "局部曝光", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(exposure = v) }
            }
            NumericSliderRow("局部饱和度", selected.saturation, -1f..1f, "", 0f, !busy, 100f) { v ->
                vm.updateLayer(selected.id, "局部饱和度", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(saturation = v) }
            }
        } else if (selected !is EditorLayer.BaseImageLayer) {
            LayerTransformAccessibleControls(selected, vm, busy)
        }
    }
}

// =========================================================================
// 11. 水印（文字/图片、九宫格、平铺、相对比例、本地预设保存与删除）
// =========================================================================
@Composable
private fun WatermarkPanel(
    doc: ImageEditorDocument,
    presets: List<WatermarkPreset>,
    vm: ImageEditorViewModel,
    busy: Boolean,
    onPickWatermarkImage: () -> Unit,
) {
    val wm = doc.watermark
    var presetName by rememberSaveable { mutableStateOf("") }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("启用水印（默认不自动添加品牌水印）", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = wm.enabled, enabled = !busy, onCheckedChange = { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(enabled = v)) } })
    }
    if (wm.enabled) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(WatermarkMode.TEXT to "文字水印", WatermarkMode.IMAGE to "图片水印").forEachIndexed { idx, (mode, label) ->
                SegmentedButton(selected = wm.mode == mode, onClick = { vm.updateToolDraft { it.copy(watermark = wm.copy(mode = mode)) } }, shape = SegmentedButtonDefaults.itemShape(idx, 2)) {
                    Text(label)
                }
            }
        }
        if (wm.mode == WatermarkMode.TEXT) {
            KiyoriCompactTextField(
                value = wm.text,
                onValueChange = { txt -> vm.updateToolDraft { it.copy(watermark = wm.copy(text = txt)) } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("水印文字") },
                singleLine = true,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("附加导出时间戳（任务开始时冻结）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Switch(checked = wm.includeTimestamp, onCheckedChange = { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(includeTimestamp = v)) } })
            }
            ColorSwatchRow(wm.colorArgb, includeTransparent = false, eyedropperActive = false, onSelect = { c ->
                vm.updateToolDraft { it.copy(watermark = wm.copy(colorArgb = c)) }
            })
        } else {
            FilledTonalButton(enabled = !busy, onClick = onPickWatermarkImage) { Text(if (wm.imageAssetId != null) "更换水印图片" else "选择透明 PNG / 图片水印") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("全图平铺水印", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Switch(checked = wm.tiled, onCheckedChange = { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(tiled = v)) } })
        }
        if (!wm.tiled) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                WatermarkAnchor.entries.forEach { anchor ->
                    FilterChip(selected = wm.anchor == anchor, onClick = { vm.updateToolDraft { it.copy(watermark = wm.copy(anchor = anchor)) } }, label = { Text(anchor.title) })
                }
            }
        } else {
            NumericSliderRow("平铺密度", wm.tileDensity, 2f..6f, " 列", 3f, !busy) { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(tileDensity = v)) } }
        }
        NumericSliderRow("缩放大小", wm.scale, 0.3f..3f, "×", 1f, !busy) { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(scale = v)) } }
        NumericSliderRow("不透明度", wm.opacity, 0.05f..1f, "%", 0.65f, !busy, 100f) { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(opacity = v)) } }
        NumericSliderRow("旋转角度", wm.rotationDegrees, -90f..90f, "°", 0f, !busy) { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(rotationDegrees = v)) } }

        // 预设保存与套用
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            KiyoriCompactTextField(presetName, { presetName = it }, Modifier.weight(1f), label = { Text("预设名称") }, singleLine = true)
            OutlinedButton(enabled = presetName.isNotBlank(), onClick = { vm.saveWatermarkPreset(presetName, wm); presetName = "" }) { Text("存预设") }
        }
        if (presets.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                presets.forEach { preset ->
                    InputChip(
                        selected = false,
                        onClick = { vm.updateToolDraft { it.copy(watermark = preset.spec.copy(enabled = true)) } },
                        label = { Text(preset.name) },
                        trailingIcon = { Icon(Icons.Outlined.Close, "删除预设", Modifier.size(16.dp).clickable { vm.deleteWatermarkPreset(preset.id) }) },
                    )
                }
            }
        }
    }
}

// =========================================================================
// 12. 拼图与长图（保留全部旧拼接能力 + 网格模板 + 圆角 + 可访问重排）
// =========================================================================
@Composable
private fun CollageToolPanel(
    doc: ImageEditorDocument?,
    vm: ImageEditorViewModel,
    busy: Boolean,
    onPickCollageImages: () -> Unit,
) {
    if (doc == null || doc.collage.mode == CollageMode.NONE) {
        Text("选择 2–24 张图片即可创建纵向长图、横向拼接或网格拼图，并可继续添加文字、涂鸦和调色。", style = MaterialTheme.typography.bodySmall)
        FilledTonalButton(enabled = !busy, onClick = onPickCollageImages) {
            Icon(Icons.Outlined.ViewAgenda, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("选择 2–24 张图片开始拼图")
        }
        return
    }
    val collage = doc.collage
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(CollageMode.LONG_VERTICAL to "纵向长图", CollageMode.LONG_HORIZONTAL to "横向拼接", CollageMode.GRID to "网格拼图").forEachIndexed { idx, (mode, label) ->
            SegmentedButton(selected = collage.mode == mode, onClick = { vm.updateCollageSpec { it.copy(mode = mode) } }, shape = SegmentedButtonDefaults.itemShape(idx, 3)) {
                Text(label)
            }
        }
    }
    if (collage.mode == CollageMode.GRID) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CollageGridTemplate.entries.forEach { tpl ->
                FilterChip(selected = collage.template == tpl, onClick = { vm.updateCollageSpec { it.copy(template = tpl) } }, label = { Text(tpl.title) })
            }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("等边对齐（统一到最小边，关闭则原尺寸居中）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Switch(checked = collage.uniformEdge, onCheckedChange = { v -> vm.updateCollageSpec { it.copy(uniformEdge = v) } })
        }
    }
    NumericSliderRow("间距", collage.gapPx.toFloat(), 0f..120f, " px", 8f, !busy) { v -> vm.updateCollageSpec { it.copy(gapPx = v.roundToInt()) } }
    NumericSliderRow("外边距", collage.marginPx.toFloat(), 0f..120f, " px", 12f, !busy) { v -> vm.updateCollageSpec { it.copy(marginPx = v.roundToInt()) } }
    NumericSliderRow("图片圆角", collage.cornerRadiusPx.toFloat(), 0f..80f, " px", 0f, !busy) { v -> vm.updateCollageSpec { it.copy(cornerRadiusPx = v.roundToInt()) } }
    Text("背景色", style = MaterialTheme.typography.labelSmall)
    ColorSwatchRow(collage.backgroundColorArgb, includeTransparent = true, eyedropperActive = false, onSelect = { c ->
        vm.updateCollageSpec { it.copy(backgroundColorArgb = c) }
    })
    Text("拼图顺序（${collage.cells.size} 张，支持无障碍上下移）", style = MaterialTheme.typography.labelMedium)
    collage.cells.forEachIndexed { idx, cell ->
        val asset = doc.assets[cell.assetId]
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${idx + 1}. ${asset?.displayName ?: cell.assetId}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(enabled = !busy && idx > 0, onClick = { vm.moveCollageCell(idx, -1) }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Outlined.KeyboardArrowUp, "上移第 ${idx + 1} 张")
            }
            IconButton(enabled = !busy && idx < collage.cells.lastIndex, onClick = { vm.moveCollageCell(idx, 1) }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Outlined.KeyboardArrowDown, "下移第 ${idx + 1} 张")
            }
        }
    }
}

// =========================================================================
// 13. 统一尺寸与压缩（自由双向缩放，与 AI 超分清楚区分）
// =========================================================================
@Composable
private fun ResizeCompressPanel(doc: ImageEditorDocument, vm: ImageEditorViewModel, busy: Boolean) {
    val settings = doc.exportSettings
    val natural = EditorCoordinateMath.effectiveDocumentSize(doc.canvas)
    var wText by remember(settings.targetWidth, natural.width) { mutableStateOf((settings.targetWidth ?: natural.width).toString()) }
    var hText by remember(settings.targetHeight, natural.height) { mutableStateOf((settings.targetHeight ?: natural.height).toString()) }
    var pctText by remember(settings.targetPercent) { mutableStateOf(settings.targetPercent.toString()) }

    Text("原始画板尺寸：${natural.width} × ${natural.height} px · 普通像素缩放使用插值重采样（放大不生成新细节，需细节重建请选“超分”）。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        ImageResizeMode.entries.forEachIndexed { idx, mode ->
            SegmentedButton(selected = settings.resizeMode == mode, onClick = { vm.updateExportSettings { it.copy(resizeMode = mode) } }, shape = SegmentedButtonDefaults.itemShape(idx, 2)) {
                Text(mode.title)
            }
        }
    }

    if (settings.resizeMode == ImageResizeMode.PERCENT) {
        KiyoriCompactTextField(
            value = pctText,
            onValueChange = { v ->
                if (v.length <= 4 && v.all(Char::isDigit)) {
                    pctText = v
                    v.toIntOrNull()?.takeIf { it in 1..800 }?.let { pct -> vm.updateExportSettings { it.copy(targetPercent = pct) } }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("缩放百分比（1–800%）") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriCompactTextField(
                value = wText,
                onValueChange = { v ->
                    if (v.length <= 5 && v.all(Char::isDigit)) {
                        wText = v
                        v.toIntOrNull()?.takeIf { it in 1..32768 }?.let { nw ->
                            val nh = if (settings.ratioLocked) ImageGeometry.resized(natural, nw, true).height else (settings.targetHeight ?: natural.height)
                            if (settings.ratioLocked) hText = nh.toString()
                            vm.updateExportSettings { it.copy(targetWidth = nw, targetHeight = nh, widthChanged = true) }
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                label = { Text("目标宽度 / px") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            KiyoriCompactTextField(
                value = hText,
                onValueChange = { v ->
                    if (v.length <= 5 && v.all(Char::isDigit)) {
                        hText = v
                        v.toIntOrNull()?.takeIf { it in 1..32768 }?.let { nh ->
                            val nw = if (settings.ratioLocked) ImageGeometry.resized(natural, nh, false).width else (settings.targetWidth ?: natural.width)
                            if (settings.ratioLocked) wText = nw.toString()
                            vm.updateExportSettings { it.copy(targetWidth = nw, targetHeight = nh, widthChanged = false) }
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                label = { Text("目标高度 / px") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("锁定宽高比", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Switch(checked = settings.ratioLocked, enabled = !busy, onCheckedChange = { locked -> vm.updateExportSettings { it.copy(ratioLocked = locked) } })
        }
    }

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(25, 50, 75, 100, 150, 200).forEach { pct ->
            SuggestionChip(enabled = !busy, onClick = {
                pctText = pct.toString()
                vm.updateExportSettings { it.copy(resizeMode = ImageResizeMode.PERCENT, targetPercent = pct) }
            }, label = { Text("$pct%") })
        }
        TextButton(enabled = !busy, onClick = {
            wText = natural.width.toString(); hText = natural.height.toString(); pctText = "100"
            vm.updateExportSettings { it.copy(resizeMode = ImageResizeMode.PIXELS, targetWidth = natural.width, targetHeight = natural.height, targetPercent = 100) }
        }) { Text("还原原尺寸") }
        FilledTonalButton(enabled = !busy, onClick = vm::applyOneTapCompressionPreset) { Text("一键压缩 JPEG 80%") }
    }
}

// =========================================================================
// 14. 本地 AI 超分（保留完整 RealSR/RealCUGAN/MNN 目录、搜索、下载、后端与选项）
// =========================================================================
@Composable
private fun AiUpscalePanel(
    state: ImageEditorUiState,
    vm: ImageEditorViewModel,
    busy: Boolean,
    onRequestDeleteModel: () -> Unit,
) {
    var modelDrawerOpen by remember { mutableStateOf(false) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    var applyToComposite by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var installedOnly by rememberSaveable { mutableStateOf(false) }

    val catalog = state.modelCatalog
    val model = catalog?.models?.firstOrNull { it.id == state.selectedModelId }
    val modelInstalled = model != null && model.id in state.installedModels
    val modelPartial = model != null && model.id in state.partialModels

    if (catalog == null) {
        Text("正在读取本地超分模型目录…", style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = !busy, onClick = vm::reloadModels) { Text("重新读取") }
    } else {
        OutlinedCard(onClick = { modelDrawerOpen = true }, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.card) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(model?.name ?: "选择超分模型", style = MaterialTheme.typography.titleSmall)
                    model?.let {
                        Text("${it.description} · ${it.engine.uppercase()} · ${it.scale}× · ${if (modelInstalled) "已安装" else if (modelPartial) "有断点" else "未下载"}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Icon(Icons.Outlined.UnfoldMore, "切换模型")
            }
        }
        if (model != null) {
            Text("下载 ${imageBytes(model.downloadBytes)} · 安装 ${imageBytes(model.installedBytes)} · 透明图将同步插值保留 Alpha 通道。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!modelInstalled) {
                    FilledTonalButton(enabled = !busy, onClick = vm::installSelectedModel) {
                        Icon(Icons.Outlined.Download, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                        Text(if (modelPartial) "继续下载模型" else "下载模型")
                    }
                } else {
                    Button(enabled = !busy && state.effectiveDocument != null, onClick = { vm.runAiUpscale(applyToComposite) }) {
                        Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                        Text("执行 ${model.scale}× AI 超分")
                    }
                }
                if (modelInstalled || modelPartial) {
                    TextButton(enabled = !busy, onClick = onRequestDeleteModel) { Text("删除模型") }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { advancedOpen = !advancedOpen }) { Text(if (advancedOpen) "收起选项" else "运行选项") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("作用范围：${if (applyToComposite) "当前完整合成画面" else "仅底图（保留叠加与标注）"}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Switch(checked = applyToComposite, enabled = !busy, onCheckedChange = { applyToComposite = it })
            }
            if (advancedOpen) {
                val backends = if (model.engine == "mnn") listOf("vulkan", "opencl", "cpu") else listOf("vulkan", "cpu")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    backends.forEach { b ->
                        FilterChip(selected = state.srOptions.backend == b, enabled = !busy, onClick = { vm.updateSrOptions { it.copy(backend = b) } }, label = { Text(b.uppercase()) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(32, 64, 128, 200).forEach { tile ->
                        FilterChip(selected = state.srOptions.tile == tile, enabled = !busy, onClick = { vm.updateSrOptions { it.copy(tile = tile) } }, label = { Text("分块 $tile") })
                    }
                }
                if (model.engine != "mnn") {
                    NumericSliderRow("CPU 线程", state.srOptions.threads.toFloat(), 1f..8f, "", 2f, !busy) { v -> vm.updateSrOptions { it.copy(threads = v.roundToInt().coerceIn(1, 8)) } }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("TTA 多方向增强（耗时与内存更高）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = state.srOptions.tta, enabled = !busy, onCheckedChange = { v -> vm.updateSrOptions { it.copy(tta = v) } })
                    }
                }
            }
        }
    }

    if (modelDrawerOpen && catalog != null) {
        KiyoriModalBottomDrawer(onDismissRequest = { modelDrawerOpen = false }) { dismissDrawer ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("选择超分模型（${catalog.models.size}）", style = MaterialTheme.typography.titleLarge)
                KiyoriCompactTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("搜索模型、倍率或引擎") }, singleLine = true)
                FilterChip(selected = installedOnly, onClick = { installedOnly = !installedOnly }, label = { Text("已安装 · ${state.installedModels.size}") })
                val filtered = catalog.models.filter { (!installedOnly || it.id in state.installedModels) && (it.name + " " + it.scale + "x " + it.description + " " + it.engine).contains(query.trim(), true) }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    itemsIndexed(filtered, key = { _, m -> m.id }) { _, m ->
                        ListItem(
                            headlineContent = { Text(m.name) },
                            supportingContent = { Text("${m.description} · ${m.scale}× · ${imageBytes(m.downloadBytes)}${if (m.id in state.installedModels) " · 已安装" else if (m.id in state.partialModels) " · 可续传" else ""}") },
                            trailingContent = { RadioButton(m.id == state.selectedModelId, onClick = null) },
                            modifier = Modifier.fillMaxWidth().selectable(m.id == state.selectedModelId, role = Role.RadioButton) { vm.selectModel(m); dismissDrawer() },
                        )
                    }
                }
            }
        }
    }
}

// =========================================================================
// 15. 批量处理（逐图原比例缩放、格式转换、压缩、水印与失败重试记账）
// =========================================================================
@Composable
private fun BatchProcessingPanel(
    state: ImageEditorUiState,
    vm: ImageEditorViewModel,
    busy: Boolean,
    onPickBatchImages: () -> Unit,
) {
    val validation = remember(state.batchItems, state.batchResizeMode, state.batchWidth, state.batchHeight, state.batchPercent, state.batchRatioLocked, state.batchWidthChanged) {
        if (state.batchItems.isEmpty()) null else vm.validateBatch().exceptionOrNull()?.message
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(enabled = !busy && state.batchItems.size < 24, onClick = onPickBatchImages) {
            Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
            Text("添加批量图片（${state.batchItems.size}/24）")
        }
        if (state.batchItems.isNotEmpty()) {
            TextButton(enabled = !busy, onClick = vm::clearBatchItems) { Text("清空") }
        }
    }

    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        ImageResizeMode.entries.forEachIndexed { idx, mode ->
            SegmentedButton(selected = state.batchResizeMode == mode, onClick = { vm.updateBatchSettings { it.copy(batchResizeMode = mode) } }, shape = SegmentedButtonDefaults.itemShape(idx, 2)) {
                Text(mode.title)
            }
        }
    }

    if (state.batchResizeMode == ImageResizeMode.PERCENT) {
        KiyoriCompactTextField(state.batchPercent, { if (it.length <= 4 && it.all(Char::isDigit)) vm.updateBatchSettings { s -> s.copy(batchPercent = it) } }, Modifier.fillMaxWidth(), label = { Text("每张图缩放百分比（1–800%）") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriCompactTextField(state.batchWidth, { if (it.length <= 5 && it.all(Char::isDigit)) vm.updateBatchSettings { s -> s.copy(batchWidth = it, batchWidthChanged = true) } }, Modifier.weight(1f), label = { Text("宽 / px") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            KiyoriCompactTextField(state.batchHeight, { if (it.length <= 5 && it.all(Char::isDigit)) vm.updateBatchSettings { s -> s.copy(batchHeight = it, batchWidthChanged = false) } }, Modifier.weight(1f), label = { Text("高 / px") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("锁比例（按每张原图各自比例，不把首图尺寸强加整批）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Switch(checked = state.batchRatioLocked, enabled = !busy, onCheckedChange = { v -> vm.updateBatchSettings { it.copy(batchRatioLocked = v) } })
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ImageOutputFormat.entries.forEach { fmt ->
            FilterChip(selected = state.batchFormat == fmt, enabled = !busy, onClick = { vm.updateBatchSettings { it.copy(batchFormat = fmt) } }, label = { Text(fmt.title) })
        }
    }
    if (state.batchFormat != ImageOutputFormat.PNG) {
        NumericSliderRow("输出品质", state.batchQuality.toFloat(), 10f..100f, "%", 85f, !busy) { v -> vm.updateBatchSettings { it.copy(batchQuality = v.roundToInt()) } }
    }
    if (state.document != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.batchApplyAdjustments, onClick = { vm.updateBatchSettings { it.copy(batchApplyAdjustments = !it.batchApplyAdjustments) } }, label = { Text("套用当前调色/滤镜") })
            FilterChip(selected = state.batchApplyWatermark, onClick = { vm.updateBatchSettings { it.copy(batchApplyWatermark = !it.batchApplyWatermark) } }, label = { Text("套用当前水印") })
        }
    }
    if (validation != null) {
        Text(validation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    Button(
        enabled = !busy && state.batchItems.isNotEmpty() && validation == null,
        onClick = { vm.runBatchExport(saveToGallery = Build.VERSION.SDK_INT >= 29) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(if (Build.VERSION.SDK_INT >= 29) "批量处理并保存到相册（跳过已发布项）" else "开始批量处理")
    }
    state.batchItems.forEachIndexed { idx, item ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f)) {
                Text("${idx + 1}. ${item.asset.displayName} (${item.asset.width}×${item.asset.height})", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    buildString {
                        append(item.status.title)
                        item.targetSize?.let { append(" → ${it.width}×${it.height}") }
                        item.outputBytes?.let { append(" · ${imageBytes(it)}") }
                        if (item.exportedToGallery) append(" · 已存相册")
                        item.error?.let { append(" · $it") }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.status == BatchItemStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(enabled = !busy, onClick = { vm.removeBatchItem(item.id) }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Close, "移除批量项 ${idx + 1}")
            }
        }
    }
}

// =========================================================================
// 共用控件：精确滑杆+数值输入、色板+HEX+吸色、无障碍图层微调按钮
// =========================================================================
@Composable
private fun NumericSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    suffix: String,
    defaultValue: Float,
    enabled: Boolean,
    scaleDisplay: Float = 1f,
    onValueChange: (Float) -> Unit,
) {
    val formatted = remember(value, scaleDisplay) {
        if (scaleDisplay >= 10f) "${(value * scaleDisplay).roundToInt()}"
        else String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
    }
    var text by remember(formatted) { mutableStateOf(formatted) }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            KiyoriCompactTextField(
                value = text,
                onValueChange = { raw ->
                    text = raw
                    raw.replace(',', '.').toFloatOrNull()?.let { parsed ->
                        val actual = (parsed / scaleDisplay).coerceIn(range.start, range.endInclusive)
                        onValueChange(actual)
                    }
                },
                modifier = Modifier.width(76.dp),
                singleLine = true,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            if (suffix.isNotEmpty()) {
                Text(suffix.trim(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (kotlin.math.abs(value - defaultValue) > 0.005f) {
                IconButton(enabled = enabled, onClick = { onValueChange(defaultValue) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Refresh, "复位$label", Modifier.size(18.dp))
                }
            }
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label $formatted$suffix" },
        )
    }
}

@Composable
private fun ColorSwatchRow(
    selectedColor: Int,
    includeTransparent: Boolean,
    eyedropperActive: Boolean,
    onSelect: (Int) -> Unit,
    onToggleEyedropper: (() -> Unit)? = null,
) {
    var hexText by remember(selectedColor) {
        mutableStateOf(String.format(Locale.ROOT, "#%08X", selectedColor))
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onToggleEyedropper != null) {
            FilledTonalIconToggleButton(checked = eyedropperActive, onCheckedChange = { onToggleEyedropper() }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Colorize, "从图片吸色", Modifier.size(18.dp))
            }
        }
        paletteSwatches.filter { includeTransparent || it != AndroidColor.TRANSPARENT }.forEach { argb ->
            val selected = argb == selectedColor
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (argb == AndroidColor.TRANSPARENT) MaterialTheme.colorScheme.surfaceVariant else Color(argb))
                    .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
                    .clickable { onSelect(argb) }
                    .semantics { contentDescription = if (argb == AndroidColor.TRANSPARENT) "透明" else "颜色 #${Integer.toHexString(argb)}" },
                contentAlignment = Alignment.Center,
            ) {
                if (argb == AndroidColor.TRANSPARENT) Icon(Icons.Outlined.Block, null, Modifier.size(16.dp))
            }
        }
        KiyoriCompactTextField(
            value = hexText,
            onValueChange = { raw ->
                hexText = raw
                runCatching {
                    val cleaned = raw.trim()
                    if (cleaned.startsWith("#") && (cleaned.length == 7 || cleaned.length == 9)) {
                        onSelect(AndroidColor.parseColor(cleaned))
                    }
                }
            },
            modifier = Modifier.width(108.dp),
            singleLine = true,
            label = { Text("HEX") },
        )
    }
}

/** 为画布对象提供无需拖拽的无障碍微调、缩放、旋转控制。 */
@Composable
private fun LayerTransformAccessibleControls(layer: EditorLayer, vm: ImageEditorViewModel, busy: Boolean) {
    val t = layer.transform
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("位置微调", style = MaterialTheme.typography.labelSmall)
        IconButton(enabled = !busy && !layer.locked, onClick = { vm.updateLayer(layer.id, "左移") { it.withTransform(t.copy(x = t.x - 16f)) } }, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.KeyboardArrowLeft, "左移图层") }
        IconButton(enabled = !busy && !layer.locked, onClick = { vm.updateLayer(layer.id, "右移") { it.withTransform(t.copy(x = t.x + 16f)) } }, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.KeyboardArrowRight, "右移图层") }
        IconButton(enabled = !busy && !layer.locked, onClick = { vm.updateLayer(layer.id, "上移") { it.withTransform(t.copy(y = t.y - 16f)) } }, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.KeyboardArrowUp, "上移图层") }
        IconButton(enabled = !busy && !layer.locked, onClick = { vm.updateLayer(layer.id, "下移") { it.withTransform(t.copy(y = t.y + 16f)) } }, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.KeyboardArrowDown, "下移图层") }
    }
    NumericSliderRow("缩放", t.scaleX, 0.2f..4f, "×", 1f, !busy && !layer.locked) { s ->
        vm.updateLayer(layer.id, "缩放图层", liveDraft = true) { it.withTransform(t.copy(scaleX = s, scaleY = s)) }
    }
    NumericSliderRow("旋转", t.rotationDegrees, -180f..180f, "°", 0f, !busy && !layer.locked) { deg ->
        vm.updateLayer(layer.id, "旋转图层", liveDraft = true) { it.withTransform(t.copy(rotationDegrees = deg)) }
    }
}
