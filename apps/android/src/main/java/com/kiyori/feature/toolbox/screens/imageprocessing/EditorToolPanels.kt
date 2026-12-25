package com.kiyori.feature.toolbox.screens.imageprocessing

import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.imageprocessing.*
import com.kiyori.ui.components.KiyoriSegmentedOption
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriSlider
import com.kiyori.ui.components.KiyoriSwitch
import com.kiyori.ui.components.KiyoriTextInputDialog
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun EditorToolGroup.semanticTone(): KiyoriSemanticTone = when (this) {
    EditorToolGroup.BASIC -> KiyoriSemanticTone.BLUE
    EditorToolGroup.COLOR -> KiyoriSemanticTone.ORANGE
    EditorToolGroup.ANNOTATE -> KiyoriSemanticTone.PINK
    EditorToolGroup.PRIVACY -> KiyoriSemanticTone.CYAN
    EditorToolGroup.COMPOSE -> KiyoriSemanticTone.PURPLE
    EditorToolGroup.ENHANCE -> KiyoriSemanticTone.GREEN
}

internal fun EditorToolGroup.iconVector(): ImageVector = when (this) {
    EditorToolGroup.BASIC -> Icons.Outlined.Crop
    EditorToolGroup.COLOR -> Icons.Outlined.Tune
    EditorToolGroup.ANNOTATE -> Icons.Outlined.Brush
    EditorToolGroup.PRIVACY -> Icons.Outlined.GridOn
    EditorToolGroup.COMPOSE -> Icons.Outlined.Layers
    EditorToolGroup.ENHANCE -> Icons.Outlined.AutoAwesome
}

private val paletteSwatches = listOf(
    AndroidColor.WHITE,
    AndroidColor.BLACK,
    AndroidColor.rgb(239, 68, 68),
    AndroidColor.rgb(249, 115, 22),
    AndroidColor.rgb(234, 179, 8),
    AndroidColor.rgb(34, 197, 94),
    AndroidColor.rgb(6, 182, 212),
    AndroidColor.rgb(59, 130, 246),
    AndroidColor.rgb(168, 85, 247),
    AndroidColor.rgb(236, 72, 153),
    AndroidColor.TRANSPARENT,
)

/**
 * 统一工具属性检查器（手机端复用浏览器同款三态可拖拽底部抽屉，宽屏/横屏作为右侧属性栏共用同一实现）：
 * - 浏览器抽屉同款语义色图标徽标头部 + 组内子工具切换标签；
 * - 宽敞可滚动正文区，支持上拉至全屏展开；
 * - 直接画布交互工具提供“收起去画布”快捷入口；有未应用草案时固定底部主操作栏（放弃更改 / 应用修改）。
 */
@Composable
internal fun EditorActiveToolPanel(
    tool: EditorToolCategory,
    state: ImageEditorUiState,
    vm: ImageEditorViewModel,
    drawConfig: InteractiveDrawConfig,
    onDrawConfigChange: (InteractiveDrawConfig) -> Unit,
    privacyConfig: InteractivePrivacyConfig,
    onPrivacyConfigChange: (InteractivePrivacyConfig) -> Unit,
    perspectiveEditMode: Boolean,
    onPerspectiveEditModeChange: (Boolean) -> Unit,
    inBottomDrawer: Boolean,
    onCollapseToCanvas: (() -> Unit)?,
    onClosePanel: () -> Unit,
    onSelectToolInGroup: (EditorToolCategory) -> Unit,
    onPickOverlayImages: () -> Unit,
    onPickReplaceBase: () -> Unit,
    onPickWatermarkImage: () -> Unit,
    onPickCollageImages: () -> Unit,
    onAppendCollageImages: () -> Unit,
    onPickBatchImages: () -> Unit,
    onExportBatchToTree: () -> Unit,
    onSaveBatchItemSaf: (BatchQueueItem) -> Unit,
    onShareBatchResults: () -> Unit,
    onRequestDeleteModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val doc = state.effectiveDocument
    val busy = state.jobs.hasBlockingOperation
    val hasDraft = state.hasUncommittedToolDraft
    val groupTools = remember(tool.group) { EditorToolCategory.toolsInGroup(tool.group) }

    // F25：在面板根部原子消费取色事件，不受 activeEyedropperTarget 是否已清空影响
    LaunchedEffect(state.eyedropperSample?.seq) {
        val sample = state.eyedropperSample ?: return@LaunchedEffect
        when (sample.target) {
            "draw" -> onDrawConfigChange(drawConfig.copy(colorArgb = sample.colorArgb))
            "privacy_solid" -> onPrivacyConfigChange(privacyConfig.copy(solidColorArgb = sample.colorArgb))
            "text_color" -> {
                val sel = doc?.layers?.firstOrNull { it.id == state.selectedLayerId } as? EditorLayer.TextLayer
                if (sel != null) {
                    vm.updateLayer(sel.id, "文字颜色", liveDraft = true) { (it as EditorLayer.TextLayer).copy(colorArgb = sample.colorArgb) }
                }
            }
            "shape_stroke" -> {
                val sel = doc?.layers?.firstOrNull { it.id == state.selectedLayerId } as? EditorLayer.ShapeLayer
                if (sel != null) {
                    vm.updateLayer(sel.id, "描边颜色", liveDraft = true) { (it as EditorLayer.ShapeLayer).copy(strokeColorArgb = sample.colorArgb) }
                }
            }
        }
        vm.consumeEyedropperSample(sample.seq)
    }

    val containerColor = if (inBottomDrawer) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLow

    Surface(
        color = containerColor,
        tonalElevation = 0.dp,
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxSize()) {
            // 1. 浏览器抽屉同款语义头部：彩色语义图标徽标 + 清晰标题 + 画布直操入口 + 关闭
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = if (inBottomDrawer) 2.dp else 10.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = tool.group.iconVector(),
                    tone = tool.group.semanticTone(),
                    toneIsAuthoritative = true,
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                    shape = KiyoriUiShapes.control,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tool.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hasDraft) {
                        Text(
                            text = "有未应用的预览修改",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (inBottomDrawer && tool.isDirectCanvasTool() && onCollapseToCanvas != null) {
                    FilledTonalButton(
                        enabled = !busy,
                        onClick = onCollapseToCanvas,
                        shape = KiyoriUiShapes.pill,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.TouchApp, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.image_editor_action_edit_on_canvas), style = MaterialTheme.typography.labelMedium)
                    }
                }
                IconButton(
                    enabled = !busy,
                    onClick = onClosePanel,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.image_editor_action_close))
                }
            }

            // 2. 组内子工具切换行（同组多工具一键直达）
            if (groupTools.size > 1 && !(doc == null && tool == EditorToolCategory.BATCH)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    groupTools.forEach { sub ->
                        val isSel = sub == tool
                        val enabledSub = !busy && (doc != null || sub == EditorToolCategory.BATCH || sub == EditorToolCategory.COLLAGE)
                        KiyoriCapsuleChip(
                            label = sub.title,
                            selected = isSel,
                            enabled = enabledSub,
                            onClick = { onSelectToolInGroup(sub) },
                            compact = true,
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // 3. 舒展独立滚动的参数正文区（上拉抽屉可完整展开浏览）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tool) {
                    EditorToolCategory.CROP -> if (doc != null) CropGeometryPanel(doc, vm, busy, perspectiveEditMode, onPerspectiveEditModeChange)
                    EditorToolCategory.ADJUST -> if (doc != null) AdjustmentsPanel(doc, vm, busy)
                    EditorToolCategory.CURVE -> if (doc != null) CurveAndHslPanel(doc, state.histogram, vm, busy)
                    EditorToolCategory.FILTER -> if (doc != null) FilterPresetsPanel(doc, state.filterThumbnails, vm, busy)
                    EditorToolCategory.DRAW -> DrawToolPanel(
                        config = drawConfig,
                        eyedropperActive = state.activeEyedropperTarget == "draw",
                        busy = busy,
                        onChange = onDrawConfigChange,
                        onToggleEyedropper = { vm.setEyedropperTarget(if (state.activeEyedropperTarget == "draw") null else "draw") },
                    )
                    EditorToolCategory.SHAPE -> if (doc != null) ShapeToolPanel(
                        doc = doc,
                        selectedLayerId = state.selectedLayerId,
                        eyedropperActive = state.activeEyedropperTarget == "shape_stroke",
                        vm = vm,
                        busy = busy,
                        onToggleEyedropper = { vm.setEyedropperTarget(if (state.activeEyedropperTarget == "shape_stroke") null else "shape_stroke") },
                    )
                    EditorToolCategory.TEXT -> if (doc != null) TextToolPanel(
                        doc = doc,
                        selectedLayerId = state.selectedLayerId,
                        eyedropperActive = state.activeEyedropperTarget == "text_color",
                        vm = vm,
                        busy = busy,
                        onToggleEyedropper = { vm.setEyedropperTarget(if (state.activeEyedropperTarget == "text_color") null else "text_color") },
                    )
                    EditorToolCategory.MOSAIC -> PrivacyMosaicPanel(
                        config = privacyConfig,
                        eyedropperActive = state.activeEyedropperTarget == "privacy_solid",
                        onChange = onPrivacyConfigChange,
                        onToggleEyedropper = { vm.setEyedropperTarget(if (state.activeEyedropperTarget == "privacy_solid") null else "privacy_solid") },
                        vm = vm,
                        doc = doc,
                        busy = busy,
                    )
                    EditorToolCategory.BLUR -> if (doc != null) DepthBlurPanel(doc, vm, busy)
                    EditorToolCategory.LAYERS -> if (doc != null) LayersPanel(doc, state.selectedLayerId, vm, busy, onPickOverlayImages, onPickReplaceBase)
                    EditorToolCategory.WATERMARK -> if (doc != null) WatermarkPanel(doc, state.watermarkPresets, vm, busy, onPickWatermarkImage)
                    EditorToolCategory.COLLAGE -> CollageToolPanel(doc, vm, busy, onPickCollageImages, onAppendCollageImages)
                    EditorToolCategory.RESIZE -> if (doc != null) ResizeCompressPanel(doc, vm, busy)
                    EditorToolCategory.UPSCALE -> AiUpscalePanel(state, vm, busy, onRequestDeleteModel)
                    EditorToolCategory.BATCH -> BatchProcessingPanel(
                        state = state,
                        vm = vm,
                        busy = busy,
                        onPickBatchImages = onPickBatchImages,
                        onExportBatchToTree = onExportBatchToTree,
                        onSaveBatchItemSaf = onSaveBatchItemSaf,
                        onShareBatchResults = onShareBatchResults,
                    )
                }
                Spacer(Modifier.height(4.dp))
            }

            // 4. 固定底部确认栏：有未应用修改时始终停驻在抽屉底部，随时一键取消或应用（永不随正文滚走）
            if (tool != EditorToolCategory.BATCH && hasDraft) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = vm::cancelToolDraft,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.image_editor_action_cancel))
                    }
                    Button(
                        enabled = !busy,
                        onClick = { vm.applyToolDraft("应用${tool.title}") },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.image_editor_action_apply))
                    }
                }
            }
        }
    }
}

// =========================================================================
// 1. 裁剪、旋转、透视（完整四角 X/Y + 画布手柄）与画板扩展（锚点 + 不重采样）
// =========================================================================
@Composable
private fun CropGeometryPanel(
    doc: ImageEditorDocument,
    vm: ImageEditorViewModel,
    busy: Boolean,
    perspectiveEditMode: Boolean,
    onPerspectiveEditModeChange: (Boolean) -> Unit,
) {
    var customW by rememberSaveable { mutableStateOf("") }
    var customH by rememberSaveable { mutableStateOf("") }
    var showCanvasResize by rememberSaveable { mutableStateOf(false) }
    var artboardWText by remember(doc.canvas.width) { mutableStateOf(doc.canvas.width.toString()) }
    var artboardHText by remember(doc.canvas.height) { mutableStateOf(doc.canvas.height.toString()) }
    var artboardBg by remember(doc.canvas.backgroundColorArgb) { mutableIntStateOf(doc.canvas.backgroundColorArgb) }
    var artboardAnchor by rememberSaveable { mutableStateOf(ArtboardAnchor.CENTER) }

    val refSize = EditorCoordinateMath.rotatedUncroppedSize(doc.canvas)
    val croppedNatural = EditorCoordinateMath.effectiveDocumentSize(doc.canvas)
    val focusManager = LocalFocusManager.current

    Text(
        "裁后自然像素：${croppedNatural.width} × ${croppedNatural.height} px（参考画布 ${refSize.width} × ${refSize.height}）",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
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
        TextButton(enabled = !busy, onClick = { onPerspectiveEditModeChange(false); vm.resetGeometry() }) {
            Text(stringResource(R.string.image_editor_action_reset))
        }
    }

    // 比例快捷项：基于旋转后的真实参考空间计算（F13）
    val aspects = listOf(
        "自由" to ("FREE" to null),
        "原比例" to ("ORIGINAL" to (refSize.width.toFloat() / refSize.height.coerceAtLeast(1))),
        "1:1" to ("1:1" to 1f),
        "4:3" to ("4:3" to 4f / 3f),
        "3:2" to ("3:2" to 3f / 2f),
        "16:9" to ("16:9" to 16f / 9f),
        "9:16" to ("9:16" to 9f / 16f),
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        aspects.forEach { (label, pair) ->
            val (key, ratio) = pair
            KiyoriCapsuleChip(
                label = label,
                selected = doc.canvas.crop.aspectPreset == key,
                enabled = !busy,
                onClick = {
                    onPerspectiveEditModeChange(false)
                    vm.updateToolDraft { cur ->
                        val ref = EditorCoordinateMath.rotatedUncroppedSize(cur.canvas)
                        val nextCrop = if (ratio == null) cur.canvas.crop.copy(aspectPreset = "FREE", customAspectWidth = 0f, customAspectHeight = 0f)
                        else EditorCoordinateMath.fitCropAspect(ref.width, ref.height, ratio, key)
                        cur.copy(canvas = cur.canvas.copy(crop = nextCrop))
                    }
                },
                compact = true,
            )
        }
        AssistChip(
            enabled = !busy,
            onClick = {
                vm.updateToolDraft { cur ->
                    val ref = EditorCoordinateMath.rotatedUncroppedSize(cur.canvas)
                    val c = cur.canvas.crop
                    val curRatio = ((c.right - c.left) * ref.width) / ((c.bottom - c.top) * ref.height).coerceAtLeast(1f)
                    val swappedRatio = (1f / curRatio.coerceAtLeast(0.05f)).coerceIn(0.05f, 20f)
                    val swapped = EditorCoordinateMath.fitCropAspect(ref.width, ref.height, swappedRatio, "SWAPPED", swappedRatio, 1f)
                    cur.copy(canvas = cur.canvas.copy(crop = swapped))
                }
            },
            label = { Text("横竖切换") },
        )
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        KiyoriCompactTextField(
            value = customW,
            onValueChange = { if (it.length <= 5 && it.all { ch -> ch.isDigit() || ch == '.' }) customW = it },
            modifier = Modifier.weight(1f),
            label = { Text("自定义宽比") },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        )
        KiyoriCompactTextField(
            value = customH,
            onValueChange = { if (it.length <= 5 && it.all { ch -> ch.isDigit() || ch == '.' }) customH = it },
            modifier = Modifier.weight(1f),
            label = { Text("高比") },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        )
        val parsedW = customW.toFloatOrNull()
        val parsedH = customH.toFloatOrNull()
        val customValid = parsedW != null && parsedH != null && parsedW.isFinite() && parsedH.isFinite() && parsedW > 0f && parsedH > 0f
        OutlinedButton(
            enabled = !busy && customValid,
            onClick = {
                focusManager.clearFocus()
                val r = (parsedW!! / parsedH!!).coerceIn(0.05f, 20f)
                vm.updateToolDraft { cur ->
                    val ref = EditorCoordinateMath.rotatedUncroppedSize(cur.canvas)
                    cur.copy(canvas = cur.canvas.copy(crop = EditorCoordinateMath.fitCropAspect(ref.width, ref.height, r, "CUSTOM", parsedW, parsedH)))
                }
            },
        ) { Text("套用") }
    }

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
        KiyoriSwitch(checked = doc.canvas.expandOnRotate, enabled = !busy, onCheckedChange = { v -> vm.updateToolDraft { it.copy(canvas = it.canvas.copy(expandOnRotate = v)) } })
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KiyoriCapsuleChip(
            label = "四角透视矫正",
            selected = perspectiveEditMode,
            enabled = !busy,
            onClick = { onPerspectiveEditModeChange(!perspectiveEditMode) },
            compact = true,
        )
        KiyoriCapsuleChip(
            label = "扩展画板（不重采样）",
            selected = showCanvasResize,
            enabled = !busy,
            onClick = { showCanvasResize = !showCanvasResize },
            compact = true,
        )
    }

    // F11：开放完整四角 X/Y 精确调节，并同步开启画布四角拖拽手柄
    if (perspectiveEditMode) {
        val quad = doc.canvas.perspective
        val valid = EditorCoordinateMath.isValidPerspectiveQuad(quad)
        Text(
            if (valid) "可直接在画布拖动 4 个角点，或使用下方精确滑杆微调 X / Y。"
            else "当前四角自交或退化，点击应用将被阻止，请调整为凸四边形。",
            style = MaterialTheme.typography.bodySmall,
            color = if (valid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
        NumericSliderRow("左上 X", quad.topLeft.x, -0.15f..0.45f, "", 0f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(topLeft = quad.topLeft.copy(x = v)))) }
        }
        NumericSliderRow("左上 Y", quad.topLeft.y, -0.15f..0.45f, "", 0f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(topLeft = quad.topLeft.copy(y = v)))) }
        }
        NumericSliderRow("右上 X", quad.topRight.x, 0.55f..1.15f, "", 1f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(topRight = quad.topRight.copy(x = v)))) }
        }
        NumericSliderRow("右上 Y", quad.topRight.y, -0.15f..0.45f, "", 0f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(topRight = quad.topRight.copy(y = v)))) }
        }
        NumericSliderRow("左下 X", quad.bottomLeft.x, -0.15f..0.45f, "", 0f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(bottomLeft = quad.bottomLeft.copy(x = v)))) }
        }
        NumericSliderRow("左下 Y", quad.bottomLeft.y, 0.55f..1.15f, "", 1f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(bottomLeft = quad.bottomLeft.copy(y = v)))) }
        }
        NumericSliderRow("右下 X", quad.bottomRight.x, 0.55f..1.15f, "", 1f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(bottomRight = quad.bottomRight.copy(x = v)))) }
        }
        NumericSliderRow("右下 Y", quad.bottomRight.y, 0.55f..1.15f, "", 1f, !busy) { v ->
            vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = quad.copy(bottomRight = quad.bottomRight.copy(y = v)))) }
        }
    }

    // F10：画板扩展（保持底图原像素不拉伸，提供锚点与填充色选择）
    if (showCanvasResize) {
        val aw = artboardWText.toIntOrNull()
        val ah = artboardHText.toIntOrNull()
        val artboardValid = aw != null && ah != null && aw in 1..32768 && ah in 1..32768 && aw.toLong() * ah <= 32_000_000L
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            KiyoriCompactTextField(
                value = artboardWText,
                onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) artboardWText = it },
                modifier = Modifier.weight(1f),
                label = { Text("画板宽 px") },
                singleLine = true,
                enabled = !busy,
                isError = aw == null || aw !in 1..32768,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            )
            KiyoriCompactTextField(
                value = artboardHText,
                onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) artboardHText = it },
                modifier = Modifier.weight(1f),
                label = { Text("画板高 px") },
                singleLine = true,
                enabled = !busy,
                isError = ah == null || ah !in 1..32768,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            )
            FilledTonalButton(
                enabled = !busy && artboardValid,
                onClick = {
                    focusManager.clearFocus()
                    vm.resizeCanvasArtboard(aw!!, ah!!, artboardBg, artboardAnchor)
                },
            ) { Text("应用画板") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("锚点", style = MaterialTheme.typography.labelSmall)
            ArtboardAnchor.entries.forEach { anchor ->
                KiyoriCapsuleChip(label = anchor.title, selected = artboardAnchor == anchor, onClick = { artboardAnchor = anchor }, compact = true)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("扩充背景", style = MaterialTheme.typography.labelSmall)
            listOf("透明" to AndroidColor.TRANSPARENT, "白色" to AndroidColor.WHITE, "黑色" to AndroidColor.BLACK).forEach { (label, color) ->
                KiyoriCapsuleChip(label = label, selected = artboardBg == color, onClick = { artboardBg = color }, compact = true)
            }
        }
    }
}

// =========================================================================
// 2. 专业调色（15 项非线性/空间调节 + 精确输入 + 单项/全部复位）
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
    val modifiedCount = adjustParams.count { abs(it.getter(doc.adjustments)) > 0.005f }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (modifiedCount > 0) "已调整 $modifiedCount 项参数" else "选择参数后拖动微调，点数值可精确输入",
            style = MaterialTheme.typography.bodySmall,
            color = if (modifiedCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(enabled = !busy && !doc.adjustments.isNeutral(), onClick = {
            vm.updateToolDraft { it.copy(adjustments = ImageAdjustments()) }
        }) { Text("全部复位") }
    }

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        adjustParams.forEach { def ->
            val nonZero = abs(def.getter(doc.adjustments)) > 0.005f
            KiyoriCapsuleChip(
                label = if (nonZero) "${def.title} •" else def.title,
                selected = def.key == activeDef.key,
                onClick = { selectedKey = def.key },
                compact = true,
            )
        }
    }

    KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        tier = KiyoriSurfaceTier.CARD,
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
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

    KiyoriSegmentedPill(
        options = listOf(
            KiyoriSegmentedOption(0, "RGB 曲线与直方图"),
            KiyoriSegmentedOption(1, "HSL 分色"),
        ),
        selectedValue = tab,
        onSelect = { tab = it },
        modifier = Modifier.fillMaxWidth(),
    )

    if (tab == 0) {
        if (histogram != null) {
            val lumaColor = MaterialTheme.colorScheme.primary
            val borderColor = MaterialTheme.colorScheme.outlineVariant
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(80.dp)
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
                    "R" -> doc.curve.red; "G" -> doc.curve.green; "B" -> doc.curve.blue; else -> doc.curve.master
                }
                val lut = CompiledCurveLuts.buildLut(activePts)
                val path = Path()
                for (i in 0..255 step 4) {
                    val x = (i / 255f) * size.width
                    val y = (1f - lut[i] / 255f) * size.height
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val strokeColor = when (channel) {
                    "R" -> Color(0xFFEF4444); "G" -> Color(0xFF22C55E); "B" -> Color(0xFF3B82F6); else -> lumaColor
                }
                drawPath(path, strokeColor, style = Stroke(2.dp.toPx()))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("RGB", "R", "G", "B").forEach { ch ->
                KiyoriCapsuleChip(label = ch, selected = channel == ch, onClick = { channel = ch }, compact = true)
            }
            Spacer(Modifier.weight(1f))
            TextButton(enabled = !busy && !doc.curve.isNeutral(), onClick = {
                vm.updateToolDraft { it.copy(curve = ToneCurveSpec()) }
            }) { Text("重置曲线") }
        }

        val currentPts = when (channel) {
            "R" -> doc.curve.red; "G" -> doc.curve.green; "B" -> doc.curve.blue; else -> doc.curve.master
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
        NumericSliderRow("暗部 (25%)", shadowY, 0f..1f, "", 0.25f, !busy, 100f) { updateThreePoints(it, midY, highY) }
        NumericSliderRow("中调 (50%)", midY, 0f..1f, "", 0.50f, !busy, 100f) { updateThreePoints(shadowY, it, highY) }
        NumericSliderRow("亮部 (75%)", highY, 0f..1f, "", 0.75f, !busy, 100f) { updateThreePoints(shadowY, midY, it) }
    } else {
        val bandNames = listOf("红", "橙", "黄", "绿", "蓝", "紫")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            bandNames.forEachIndexed { idx, name ->
                KiyoriCapsuleChip(label = name, selected = hslBandIndex == idx, onClick = { hslBandIndex = idx }, compact = true)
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
// 4. 滤镜预设（完整 selected 语义 + 强度 0 恒等）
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
            val isSelected = doc.filter.presetId == preset.id
            Column(
                modifier = Modifier
                    .width(72.dp)
                    .clip(KiyoriUiShapes.control)
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = KiyoriUiShapes.control,
                    )
                    .selectable(selected = isSelected, enabled = !busy, role = Role.RadioButton) {
                        vm.updateToolDraft { cur -> cur.copy(filter = cur.filter.copy(presetId = preset.id)) }
                    }
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box {
                    val bmp = thumbnails[preset.id]
                    if (bmp != null && !bmp.isRecycled) {
                        Image(bmp.asImageBitmap(), preset.title, Modifier.size(56.dp).clip(KiyoriUiShapes.small), contentScale = ContentScale.Crop)
                    } else {
                        Box(Modifier.size(56.dp).clip(KiyoriUiShapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh))
                    }
                    if (isSelected) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(18.dp),
                        ) {
                            Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(2.dp))
                        }
                    }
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
// 5. 涂鸦画笔（含橡皮/荧光笔/形状笔、HEX/真吸色器 F25）
// =========================================================================
@Composable
private fun DrawToolPanel(
    config: InteractiveDrawConfig,
    eyedropperActive: Boolean,
    busy: Boolean,
    onChange: (InteractiveDrawConfig) -> Unit,
    onToggleEyedropper: () -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BrushKind.entries.forEach { kind ->
            KiyoriCapsuleChip(label = kind.title, selected = config.brushKind == kind, enabled = !busy, onClick = { onChange(config.copy(brushKind = kind)) }, compact = true)
        }
    }
    if (config.brushKind != BrushKind.ERASER) {
        ColorSwatchRow(
            selectedColor = config.colorArgb,
            includeTransparent = false,
            eyedropperActive = eyedropperActive,
            enabled = !busy,
            onSelect = { onChange(config.copy(colorArgb = it)) },
            onToggleEyedropper = onToggleEyedropper,
        )
    }
    NumericSliderRow("粗细", config.widthDocUnits, 2f..120f, " px", 16f, !busy) { onChange(config.copy(widthDocUnits = it)) }
    if (config.brushKind != BrushKind.ERASER) {
        NumericSliderRow("不透明度", config.opacity, 0.05f..1f, "%", 1f, !busy, 100f) { onChange(config.copy(opacity = it)) }
        if (config.brushKind == BrushKind.FREEHAND) {
            NumericSliderRow("边缘硬度", config.hardness, 0.1f..1f, "%", 0.85f, !busy, 100f) { onChange(config.copy(hardness = it)) }
        }
        if (config.brushKind == BrushKind.RECT || config.brushKind == BrushKind.OVAL) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("实心填充", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                KiyoriSwitch(checked = config.filled, enabled = !busy, onCheckedChange = { onChange(config.copy(filled = it)) })
            }
        }
    }
}

// =========================================================================
// 6. 形状标注（含吸色器与无障碍微调）
// =========================================================================
@Composable
private fun ShapeToolPanel(
    doc: ImageEditorDocument,
    selectedLayerId: String?,
    eyedropperActive: Boolean,
    vm: ImageEditorViewModel,
    busy: Boolean,
    onToggleEyedropper: () -> Unit,
) {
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
    val locked = selected?.locked == true
    Text("描边色", style = MaterialTheme.typography.labelSmall)
    ColorSwatchRow(
        selectedColor = selected?.strokeColorArgb ?: strokeColor,
        includeTransparent = true,
        eyedropperActive = eyedropperActive,
        enabled = !busy && !locked,
        onSelect = { c ->
            strokeColor = c
            selected?.let { l -> vm.updateLayer(l.id, "修改形状描边", liveDraft = true) { (it as EditorLayer.ShapeLayer).copy(strokeColorArgb = c) } }
        },
        onToggleEyedropper = if (selected != null && !locked) onToggleEyedropper else null,
    )
    Text("填充色", style = MaterialTheme.typography.labelSmall)
    ColorSwatchRow(
        selectedColor = selected?.fillColorArgb ?: fillColor,
        includeTransparent = true,
        eyedropperActive = false,
        enabled = !busy && !locked,
        onSelect = { c ->
            fillColor = c
            selected?.let { l -> vm.updateLayer(l.id, "修改形状填充", liveDraft = true) { (it as EditorLayer.ShapeLayer).copy(fillColorArgb = c) } }
        },
    )
    if (selected != null) {
        NumericSliderRow("描边粗细", selected.strokeWidthDocUnits, 1f..60f, " px", 10f, !busy && !locked) { v ->
            vm.updateLayer(selected.id, "形状粗细", liveDraft = true) { (it as EditorLayer.ShapeLayer).copy(strokeWidthDocUnits = v) }
        }
        LayerTransformAccessibleControls(selected, vm, busy)
    }
}

// =========================================================================
// 7. 文字图层（含明确“完成输入 / 收起键盘”与吸色器，F39/F42）
// =========================================================================
@Composable
private fun TextToolPanel(
    doc: ImageEditorDocument,
    selectedLayerId: String?,
    eyedropperActive: Boolean,
    vm: ImageEditorViewModel,
    busy: Boolean,
    onToggleEyedropper: () -> Unit,
) {
    val selected = doc.layers.firstOrNull { it.id == selectedLayerId } as? EditorLayer.TextLayer
    val locked = selected?.locked == true
    var inputText by remember(selected?.id) { mutableStateOf(selected?.text.orEmpty()) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        KiyoriCompactTextField(
            value = inputText,
            onValueChange = { v ->
                inputText = v
                if (selected != null && !locked) {
                    vm.updateLayer(selected.id, "编辑文字", liveDraft = true) { (it as EditorLayer.TextLayer).copy(text = v, name = v.trim().take(12).ifBlank { "文字" }) }
                }
            },
            modifier = Modifier.weight(1f),
            label = { Text(if (selected != null) "编辑选中文字" else "输入文字（支持多行）") },
            maxLines = 3,
            enabled = !busy && !locked,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus(); keyboard?.hide() }),
        )
        FilledTonalButton(
            enabled = !busy && !locked && inputText.isNotBlank(),
            onClick = {
                focusManager.clearFocus()
                keyboard?.hide()
                if (selected == null) {
                    vm.addTextLayer(inputText)
                    inputText = ""
                } else {
                    vm.applyToolDraft("更新文字")
                }
            },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(if (selected == null) "添加" else stringResource(R.string.image_editor_action_done_input)) }
    }

    if (selected != null) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            KiyoriCapsuleChip(label = "粗体", selected = selected.bold, enabled = !busy && !locked, onClick = { vm.updateLayer(selected.id, "粗体") { (it as EditorLayer.TextLayer).copy(bold = !it.bold) } }, compact = true)
            KiyoriCapsuleChip(label = "斜体", selected = selected.italic, enabled = !busy && !locked, onClick = { vm.updateLayer(selected.id, "斜体") { (it as EditorLayer.TextLayer).copy(italic = !it.italic) } }, compact = true)
            TextAlignKind.entries.forEach { align ->
                KiyoriCapsuleChip(label = align.title, selected = selected.alignment == align, enabled = !busy && !locked, onClick = { vm.updateLayer(selected.id, "对齐") { (it as EditorLayer.TextLayer).copy(alignment = align) } }, compact = true)
            }
            listOf("sans-serif" to "无衬线", "serif" to "衬线", "monospace" to "等宽").forEach { (family, title) ->
                KiyoriCapsuleChip(label = title, selected = selected.fontFamilyName == family, enabled = !busy && !locked, onClick = { vm.updateLayer(selected.id, "字体") { (it as EditorLayer.TextLayer).copy(fontFamilyName = family) } }, compact = true)
            }
        }
        NumericSliderRow("字号", selected.fontSizeDocUnits, 14f..240f, " px", 54f, !busy && !locked) { v ->
            vm.updateLayer(selected.id, "字号", liveDraft = true) { (it as EditorLayer.TextLayer).copy(fontSizeDocUnits = v) }
        }
        NumericSliderRow("行距", selected.lineSpacingMultiplier, 0.8f..2.2f, "×", 1.2f, !busy && !locked) { v ->
            vm.updateLayer(selected.id, "行距", liveDraft = true) { (it as EditorLayer.TextLayer).copy(lineSpacingMultiplier = v) }
        }
        Text("文字颜色", style = MaterialTheme.typography.labelSmall)
        ColorSwatchRow(
            selectedColor = selected.colorArgb,
            includeTransparent = false,
            eyedropperActive = eyedropperActive,
            enabled = !busy && !locked,
            onSelect = { c -> vm.updateLayer(selected.id, "文字颜色", liveDraft = true) { (it as EditorLayer.TextLayer).copy(colorArgb = c) } },
            onToggleEyedropper = if (!locked) onToggleEyedropper else null,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriCapsuleChip(
                label = "描边",
                selected = AndroidColor.alpha(selected.strokeColorArgb) > 0,
                enabled = !busy && !locked,
                onClick = {
                    val next = if (AndroidColor.alpha(selected.strokeColorArgb) > 0) AndroidColor.TRANSPARENT else AndroidColor.BLACK
                    vm.updateLayer(selected.id, "文字描边") { (it as EditorLayer.TextLayer).copy(strokeColorArgb = next, strokeWidthDocUnits = if (next == 0) 0f else 4f) }
                },
                compact = true,
            )
            KiyoriCapsuleChip(
                label = "底色气泡",
                selected = AndroidColor.alpha(selected.backgroundColorArgb) > 0,
                enabled = !busy && !locked,
                onClick = {
                    val next = if (AndroidColor.alpha(selected.backgroundColorArgb) > 0) AndroidColor.TRANSPARENT else AndroidColor.argb(160, 0, 0, 0)
                    vm.updateLayer(selected.id, "文字背景") { (it as EditorLayer.TextLayer).copy(backgroundColorArgb = next) }
                },
                compact = true,
            )
        }
        LayerTransformAccessibleControls(selected, vm, busy)
    }
}

// =========================================================================
// 8. 马赛克、局部虚化与纯色遮挡（F35 新笔参数绝不误改旧笔迹）
// =========================================================================
@Composable
private fun PrivacyMosaicPanel(
    config: InteractivePrivacyConfig,
    eyedropperActive: Boolean,
    onChange: (InteractivePrivacyConfig) -> Unit,
    onToggleEyedropper: () -> Unit,
    vm: ImageEditorViewModel,
    doc: ImageEditorDocument?,
    busy: Boolean,
) {
    KiyoriSegmentedPill(
        options = PrivacyEffectMode.entries.map { mode ->
            KiyoriSegmentedOption(mode, mode.title)
        },
        selectedValue = config.mode,
        onSelect = { mode -> if (!busy) onChange(config.copy(mode = mode)) },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(PrivacyMaskShapeKind.BRUSH to "笔刷", PrivacyMaskShapeKind.RECT to "矩形", PrivacyMaskShapeKind.OVAL to "椭圆").forEach { (k, label) ->
            KiyoriCapsuleChip(label = label, selected = config.shapeKind == k, enabled = !busy, onClick = { onChange(config.copy(shapeKind = k)) }, compact = true)
        }
        KiyoriCapsuleChip(label = "橡皮擦除", selected = config.erase, enabled = !busy, onClick = { onChange(config.copy(erase = !config.erase)) }, compact = true)
    }
    when (config.mode) {
        PrivacyEffectMode.MOSAIC -> NumericSliderRow("新笔马赛克块", config.blockSizeDocUnits, 6f..96f, " px", 22f, !busy) { onChange(config.copy(blockSizeDocUnits = it)) }
        PrivacyEffectMode.BLUR -> NumericSliderRow("新笔模糊半径", config.blurRadiusDocUnits, 4f..54f, " px", 18f, !busy) { onChange(config.copy(blurRadiusDocUnits = it)) }
        PrivacyEffectMode.SOLID_REDACT -> ColorSwatchRow(
            selectedColor = config.solidColorArgb,
            includeTransparent = false,
            eyedropperActive = eyedropperActive,
            enabled = !busy,
            onSelect = { onChange(config.copy(solidColorArgb = it)) },
            onToggleEyedropper = onToggleEyedropper,
        )
    }
    if (config.shapeKind == PrivacyMaskShapeKind.BRUSH) {
        NumericSliderRow("笔刷尺寸", config.brushWidthDocUnits, 10f..140f, " px", 44f, !busy) { onChange(config.copy(brushWidthDocUnits = it)) }
    }
    val hasPrivacyLayer = doc?.layers?.any { it is EditorLayer.PrivacyEffectLayer } == true
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("更改颜色/块大小仅作用于新笔迹，不影响已涂抹区域；彻底遮挡敏感信息请选“纯色遮挡”。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (hasPrivacyLayer) {
            TextButton(enabled = !busy, onClick = {
                vm.commitDirect("清除隐私遮挡") { cur -> cur.copy(layers = cur.layers.filterNot { it is EditorLayer.PrivacyEffectLayer && !it.locked }) }
            }) { Text("清空") }
        }
    }
}

// =========================================================================
// 9. 景深虚化
// =========================================================================
@Composable
private fun DepthBlurPanel(doc: ImageEditorDocument, vm: ImageEditorViewModel, busy: Boolean) {
    val blur = doc.depthBlur
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(DepthBlurMode.NONE to "关闭", DepthBlurMode.GLOBAL to "全图", DepthBlurMode.RADIAL to "径向景深", DepthBlurMode.LINEAR to "线性景深").forEach { (mode, title) ->
            KiyoriCapsuleChip(
                label = title,
                selected = blur.mode == mode,
                enabled = !busy,
                onClick = { vm.updateToolDraft { cur -> cur.copy(depthBlur = cur.depthBlur.copy(mode = mode)) } },
                compact = true,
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
                KiyoriSwitch(checked = blur.inverted, enabled = !busy, onCheckedChange = { inv -> vm.updateToolDraft { cur -> cur.copy(depthBlur = cur.depthBlur.copy(inverted = inv)) } })
            }
        }
    }
}

// =========================================================================
// 10. 图层管理（真实能力表：底图固定、锁定守护、混合模式、局部调节完整控制，F30）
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
            Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("添加贴图")
        }
        OutlinedButton(enabled = !busy, onClick = onPickReplaceBase) { Text("替换底图") }
        OutlinedButton(enabled = !busy, onClick = { vm.addLocalAdjustmentLayer(LocalMaskKind.RADIAL) }) { Text("+ 局部调色") }
    }

    val minReorderIndex = if (doc.layers.firstOrNull() is EditorLayer.BaseImageLayer) 1 else 0

    doc.layers.asReversed().forEachIndexed { revIdx, layer ->
        val realIdx = doc.layers.lastIndex - revIdx
        val isSelected = layer.id == selectedLayerId
        Surface(
            shape = KiyoriUiShapes.control,
            color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .clip(KiyoriUiShapes.control)
                .selectable(selected = isSelected, role = Role.RadioButton) { vm.selectLayer(layer.id) },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        enabled = !busy,
                        onClick = { vm.updateLayer(layer.id, "切换可见", allowWhenLocked = true) { it.withVisibility(!it.visible) } },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(if (layer.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, if (layer.visible) "隐藏图层 ${layer.name}" else "显示图层 ${layer.name}")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(layer.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val blendLabel = if (layer.supportsBlendMode) " · ${layer.blendMode.title}" else ""
                        val lockLabel = if (layer.locked) " · 已锁定" else ""
                        Text(
                            "不透明度 ${(layer.opacity * 100).roundToInt()}%$blendLabel$lockLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        enabled = !busy,
                        onClick = { vm.updateLayer(layer.id, "切换锁定", allowWhenLocked = true) { it.withLocked(!it.locked) } },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(if (layer.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, if (layer.locked) "解锁图层 ${layer.name}" else "锁定图层 ${layer.name}")
                    }
                }
                if (layer.supportsReorder || layer !is EditorLayer.BaseImageLayer) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (layer.supportsReorder) {
                            IconButton(enabled = !busy && !layer.locked && realIdx < doc.layers.lastIndex, onClick = { vm.moveLayerOrder(layer.id, 1) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.KeyboardArrowUp, "上移图层 ${layer.name}")
                            }
                            IconButton(enabled = !busy && !layer.locked && realIdx > minReorderIndex, onClick = { vm.moveLayerOrder(layer.id, -1) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.KeyboardArrowDown, "下移图层 ${layer.name}")
                            }
                        }
                        if (layer !is EditorLayer.BaseImageLayer) {
                            IconButton(enabled = !busy, onClick = { vm.duplicateLayer(layer.id) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.ContentCopy, "复制图层 ${layer.name}")
                            }
                            IconButton(enabled = !busy && !layer.locked, onClick = { vm.deleteLayer(layer.id) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.DeleteOutline, "删除图层 ${layer.name}")
                            }
                        }
                    }
                }
            }
        }
    }

    val selected = doc.layers.firstOrNull { it.id == selectedLayerId }
    if (selected != null) {
        val editable = !busy && !selected.locked
        NumericSliderRow("选中图层不透明度", selected.opacity, 0f..1f, "%", 1f, editable, 100f) { v ->
            vm.updateLayer(selected.id, "透明度", liveDraft = true) { it.withOpacity(v) }
        }
        if (selected.supportsBlendMode) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("混合", style = MaterialTheme.typography.labelSmall)
                BlendModeKind.entries.forEach { bm ->
                    KiyoriCapsuleChip(
                        label = bm.title,
                        selected = selected.blendMode == bm,
                        enabled = editable,
                        onClick = { vm.updateLayer(selected.id, "混合模式") { it.withBlendMode(bm) } },
                        compact = true,
                    )
                }
            }
        }
        if (selected is EditorLayer.LocalAdjustmentLayer) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(LocalMaskKind.RADIAL, LocalMaskKind.LINEAR).forEach { kind ->
                    KiyoriCapsuleChip(
                        label = kind.title,
                        selected = selected.maskKind == kind,
                        enabled = editable,
                        onClick = { vm.updateLayer(selected.id, "局部遮罩类型", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(maskKind = kind) } },
                        compact = true,
                    )
                }
                KiyoriCapsuleChip(
                    label = "反选区域",
                    selected = selected.inverted,
                    enabled = editable,
                    onClick = { vm.updateLayer(selected.id, "反选局部遮罩", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(inverted = !it.inverted) } },
                    compact = true,
                )
            }
            NumericSliderRow("区域中心 X", selected.centerX, 0f..1f, "%", 0.5f, editable, 100f) { v ->
                vm.updateLayer(selected.id, "局部位置 X", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(centerX = v) }
            }
            NumericSliderRow("区域中心 Y", selected.centerY, 0f..1f, "%", 0.5f, editable, 100f) { v ->
                vm.updateLayer(selected.id, "局部位置 Y", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(centerY = v) }
            }
            if (selected.maskKind == LocalMaskKind.RADIAL) {
                NumericSliderRow("横向范围", selected.radiusX, 0.05f..1f, "%", 0.3f, editable, 100f) { v ->
                    vm.updateLayer(selected.id, "局部范围 X", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(radiusX = v) }
                }
                NumericSliderRow("纵向范围", selected.radiusY, 0.05f..1f, "%", 0.3f, editable, 100f) { v ->
                    vm.updateLayer(selected.id, "局部范围 Y", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(radiusY = v) }
                }
            }
            NumericSliderRow("羽化过渡", selected.feather, 0.05f..0.95f, "%", 0.35f, editable, 100f) { v ->
                vm.updateLayer(selected.id, "局部羽化", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(feather = v) }
            }
            NumericSliderRow("局部曝光", selected.exposure, -2f..2f, " EV", 0f, editable) { v ->
                vm.updateLayer(selected.id, "局部曝光", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(exposure = v) }
            }
            NumericSliderRow("局部亮度", selected.brightness, -1f..1f, "", 0f, editable, 100f) { v ->
                vm.updateLayer(selected.id, "局部亮度", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(brightness = v) }
            }
            NumericSliderRow("局部对比度", selected.contrast, -1f..1f, "", 0f, editable, 100f) { v ->
                vm.updateLayer(selected.id, "局部对比度", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(contrast = v) }
            }
            NumericSliderRow("局部饱和度", selected.saturation, -1f..1f, "", 0f, editable, 100f) { v ->
                vm.updateLayer(selected.id, "局部饱和度", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(saturation = v) }
            }
            NumericSliderRow("局部色温", selected.temperature, -1f..1f, "", 0f, editable, 100f) { v ->
                vm.updateLayer(selected.id, "局部色温", liveDraft = true) { (it as EditorLayer.LocalAdjustmentLayer).copy(temperature = v) }
            }
        } else if (selected.supportsTransform) {
            LayerTransformAccessibleControls(selected, vm, busy)
        }
    }
}

// =========================================================================
// 11. 水印（文字/图片闭环 F24 + 预设素材寿命 F06 + 48dp 删除触达区 F42）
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
    val wmAsset = wm.imageAssetId?.let { doc.assets[it] }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("启用水印（默认关闭）", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        KiyoriSwitch(checked = wm.enabled, enabled = !busy, onCheckedChange = { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(enabled = v)) } })
    }
    if (wm.enabled) {
        KiyoriSegmentedPill(
            options = listOf(
                KiyoriSegmentedOption(WatermarkMode.TEXT, "文字水印"),
                KiyoriSegmentedOption(WatermarkMode.IMAGE, "图片水印"),
            ),
            selectedValue = wm.mode,
            onSelect = { mode -> if (!busy) vm.updateToolDraft { it.copy(watermark = wm.copy(mode = mode)) } },
            modifier = Modifier.fillMaxWidth(),
        )
        if (wm.mode == WatermarkMode.TEXT) {
            KiyoriCompactTextField(
                value = wm.text,
                onValueChange = { txt -> vm.updateToolDraft { it.copy(watermark = wm.copy(text = txt)) } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("水印文字") },
                singleLine = true,
                enabled = !busy,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("附加导出时间戳（任务开始时冻结）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                KiyoriSwitch(checked = wm.includeTimestamp, enabled = !busy, onCheckedChange = { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(includeTimestamp = v)) } })
            }
            ColorSwatchRow(wm.colorArgb, includeTransparent = false, eyedropperActive = false, enabled = !busy, onSelect = { c ->
                vm.updateToolDraft { it.copy(watermark = wm.copy(colorArgb = c)) }
            })
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(enabled = !busy, onClick = onPickWatermarkImage, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Image, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (wmAsset != null) "更换水印图片" else "选择图片水印")
                }
                if (wmAsset != null) {
                    Text("${wmAsset.displayName} (${wmAsset.width}×${wmAsset.height})", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("全图平铺水印", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            KiyoriSwitch(checked = wm.tiled, enabled = !busy, onCheckedChange = { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(tiled = v)) } })
        }
        if (!wm.tiled) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                WatermarkAnchor.entries.forEach { anchor ->
                    KiyoriCapsuleChip(label = anchor.title, selected = wm.anchor == anchor, enabled = !busy, onClick = { vm.updateToolDraft { it.copy(watermark = wm.copy(anchor = anchor)) } }, compact = true)
                }
            }
        } else {
            NumericSliderRow("平铺密度", wm.tileDensity, 2f..6f, " 列", 3f, !busy) { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(tileDensity = v)) } }
        }
        NumericSliderRow("缩放大小", wm.scale, 0.3f..3f, "×", 1f, !busy) { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(scale = v)) } }
        NumericSliderRow("不透明度", wm.opacity, 0.05f..1f, "%", 0.65f, !busy, 100f) { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(opacity = v)) } }
        NumericSliderRow("旋转角度", wm.rotationDegrees, -90f..90f, "°", 0f, !busy) { v -> vm.updateToolDraft { it.copy(watermark = wm.copy(rotationDegrees = v)) } }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            KiyoriCompactTextField(presetName, { presetName = it }, Modifier.weight(1f), label = { Text("预设名称") }, singleLine = true, enabled = !busy)
            OutlinedButton(enabled = !busy && presetName.isNotBlank(), onClick = { vm.saveWatermarkPreset(presetName, wm); presetName = "" }) { Text("存预设") }
        }
        if (presets.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                presets.forEach { preset ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = { vm.applyWatermarkPreset(preset) },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(
                                "${preset.name}（${if (preset.spec.mode == WatermarkMode.IMAGE) "图片" else "文字"}）",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            enabled = !busy,
                            onClick = { vm.deleteWatermarkPreset(preset.id) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, "删除预设 ${preset.name}")
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 12. 拼图与长图（支持追加图片保留标注、仅开放兼容张数模板）
// =========================================================================
@Composable
private fun CollageToolPanel(
    doc: ImageEditorDocument?,
    vm: ImageEditorViewModel,
    busy: Boolean,
    onPickCollageImages: () -> Unit,
    onAppendCollageImages: () -> Unit,
) {
    if (doc == null || doc.collage.mode == CollageMode.NONE) {
        Text("选择 2–24 张图片即可创建纵向长图、横向拼接或网格拼图，并可继续添加文字、涂鸦和调色。", style = MaterialTheme.typography.bodySmall)
        FilledTonalButton(enabled = !busy, onClick = onPickCollageImages, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.ViewAgenda, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("选择 2–24 张图片开始拼图")
        }
        return
    }
    val collage = doc.collage
    KiyoriSegmentedPill(
        options = listOf(
            KiyoriSegmentedOption(CollageMode.LONG_VERTICAL, "纵向长图"),
            KiyoriSegmentedOption(CollageMode.LONG_HORIZONTAL, "横向拼接"),
            KiyoriSegmentedOption(CollageMode.GRID, "网格拼图"),
        ),
        selectedValue = collage.mode,
        onSelect = { mode -> if (!busy) vm.updateCollageSpec { it.copy(mode = mode) } },
        modifier = Modifier.fillMaxWidth(),
    )
    if (collage.mode == CollageMode.GRID) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CollageGridTemplate.entries.forEach { tpl ->
                val compatible = EditorCoordinateMath.isCollageTemplateCompatible(tpl, collage.cells.size)
                KiyoriCapsuleChip(
                    label = if (compatible) tpl.title else "${tpl.title}(${tpl.minImages}-${tpl.maxImages}张)",
                    selected = collage.template == tpl && compatible,
                    enabled = !busy && compatible,
                    onClick = { vm.updateCollageSpec { it.copy(template = tpl) } },
                    compact = true,
                )
            }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("等边对齐（统一到最小边，关闭则原尺寸居中）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            KiyoriSwitch(checked = collage.uniformEdge, enabled = !busy, onCheckedChange = { v -> vm.updateCollageSpec { it.copy(uniformEdge = v) } })
        }
    }
    NumericSliderRow("间距", collage.gapPx.toFloat(), 0f..120f, " px", 8f, !busy) { v -> vm.updateCollageSpec { it.copy(gapPx = v.roundToInt()) } }
    NumericSliderRow("外边距", collage.marginPx.toFloat(), 0f..120f, " px", 12f, !busy) { v -> vm.updateCollageSpec { it.copy(marginPx = v.roundToInt()) } }
    NumericSliderRow("图片圆角", collage.cornerRadiusPx.toFloat(), 0f..80f, " px", 0f, !busy) { v -> vm.updateCollageSpec { it.copy(cornerRadiusPx = v.roundToInt()) } }
    Text("背景色", style = MaterialTheme.typography.labelSmall)
    ColorSwatchRow(collage.backgroundColorArgb, includeTransparent = true, eyedropperActive = false, enabled = !busy, onSelect = { c ->
        vm.updateCollageSpec { it.copy(backgroundColorArgb = c) }
    })
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("拼图顺序（${collage.cells.size}/24 张）", style = MaterialTheme.typography.labelMedium)
        TextButton(enabled = !busy && collage.cells.size < 24, onClick = onAppendCollageImages) {
            Icon(Icons.Outlined.Add, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("追加图片")
        }
    }
    collage.cells.forEachIndexed { idx, cell ->
        val asset = doc.assets[cell.assetId]
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${idx + 1}. ${asset?.displayName ?: cell.assetId}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(enabled = !busy && idx > 0, onClick = { vm.moveCollageCell(idx, -1) }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.KeyboardArrowUp, "上移第 ${idx + 1} 张")
            }
            IconButton(enabled = !busy && idx < collage.cells.lastIndex, onClick = { vm.moveCollageCell(idx, 1) }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.KeyboardArrowDown, "下移第 ${idx + 1} 张")
            }
            if (collage.cells.size > 2) {
                IconButton(enabled = !busy, onClick = { vm.removeCollageCell(idx) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, "移除第 ${idx + 1} 张")
                }
            }
        }
    }
}

// =========================================================================
// 13. 尺寸与导出重采样（明确区分跟随自然尺寸 vs 显式重采样 + 草案校验 F07/F33）
// =========================================================================
@Composable
private fun ResizeCompressPanel(doc: ImageEditorDocument, vm: ImageEditorViewModel, busy: Boolean) {
    val settings = doc.exportSettings
    val natural = EditorCoordinateMath.effectiveDocumentSize(doc.canvas)
    val resolved = runCatching { ImageRenderPlan.resolveExportTargetSize(natural, settings).checked() }
    val focusManager = LocalFocusManager.current

    var wDraft by remember(settings.targetWidth, settings.explicitResize, natural.width) {
        mutableStateOf((if (settings.explicitResize) settings.targetWidth ?: natural.width else natural.width).toString())
    }
    var hDraft by remember(settings.targetHeight, settings.explicitResize, natural.height) {
        mutableStateOf((if (settings.explicitResize) settings.targetHeight ?: natural.height else natural.height).toString())
    }
    var pctDraft by remember(settings.targetPercent, settings.explicitResize) {
        mutableStateOf(settings.targetPercent.toString())
    }
    var inputError by remember(settings.resizeMode, settings.explicitResize) { mutableStateOf<String?>(null) }

    val statusDesc = resolved.fold(
        onSuccess = {
            if (settings.explicitResize) "将导出重采样为：${it.width} × ${it.height} px（画布自然尺寸 ${natural.width} × ${natural.height}）"
            else "当前跟随自然裁剪尺寸：${it.width} × ${it.height} px（导出时不额外缩放）"
        },
        onFailure = { it.message ?: "目标尺寸超出 3200 万像素上限" },
    )
    Text(
        statusDesc,
        style = MaterialTheme.typography.bodySmall,
        color = if (resolved.isSuccess) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
    )

    KiyoriSegmentedPill(
        options = ImageResizeMode.entries.map { mode ->
            KiyoriSegmentedOption(mode, mode.title)
        },
        selectedValue = settings.resizeMode,
        onSelect = { mode -> if (!busy) vm.updateExportSettings { it.copy(resizeMode = mode) } },
        modifier = Modifier.fillMaxWidth(),
    )

    if (settings.resizeMode == ImageResizeMode.PERCENT) {
        KiyoriCompactTextField(
            value = pctDraft,
            onValueChange = { v ->
                if (v.length <= 4 && v.all(Char::isDigit)) {
                    pctDraft = v
                    val pct = v.toIntOrNull()
                    if (pct == null || pct !in 1..800) {
                        inputError = "请输入 1–800 之间的整数百分比"
                    } else {
                        inputError = null
                        vm.updateExportSettings { it.copy(explicitResize = pct != 100, targetPercent = pct) }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("导出缩放百分比（1–800%）") },
            singleLine = true,
            enabled = !busy,
            isError = inputError != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        )
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriCompactTextField(
                value = wDraft,
                onValueChange = { v ->
                    if (v.length <= 5 && v.all(Char::isDigit)) {
                        wDraft = v
                        val nw = v.toIntOrNull()
                        if (nw == null || nw !in 1..32768) {
                            inputError = "宽度必须为 1–32768 的整数"
                        } else {
                            val nh = if (settings.ratioLocked) ImageGeometry.resized(natural, nw, true).height else (hDraft.toIntOrNull() ?: natural.height)
                            if (nw.toLong() * nh > 32_000_000L) {
                                inputError = "总像素超过 3200 万上限，请减小尺寸"
                            } else {
                                inputError = null
                                if (settings.ratioLocked) hDraft = nh.toString()
                                vm.updateExportSettings { it.copy(explicitResize = true, targetWidth = nw, targetHeight = nh, widthChanged = true) }
                            }
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                label = { Text("目标宽 / px") },
                singleLine = true,
                enabled = !busy,
                isError = inputError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            )
            KiyoriCompactTextField(
                value = hDraft,
                onValueChange = { v ->
                    if (v.length <= 5 && v.all(Char::isDigit)) {
                        hDraft = v
                        val nh = v.toIntOrNull()
                        if (nh == null || nh !in 1..32768) {
                            inputError = "高度必须为 1–32768 的整数"
                        } else {
                            val nw = if (settings.ratioLocked) ImageGeometry.resized(natural, nh, false).width else (wDraft.toIntOrNull() ?: natural.width)
                            if (nw.toLong() * nh > 32_000_000L) {
                                inputError = "总像素超过 3200 万上限，请减小尺寸"
                            } else {
                                inputError = null
                                if (settings.ratioLocked) wDraft = nw.toString()
                                vm.updateExportSettings { it.copy(explicitResize = true, targetWidth = nw, targetHeight = nh, widthChanged = false) }
                            }
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                label = { Text("目标高 / px") },
                singleLine = true,
                enabled = !busy,
                isError = inputError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("锁定宽高比", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            KiyoriSwitch(checked = settings.ratioLocked, enabled = !busy, onCheckedChange = { locked -> vm.updateExportSettings { it.copy(ratioLocked = locked) } })
        }
    }

    if (inputError != null) {
        Text(inputError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(25, 50, 75, 100, 150, 200).forEach { pct ->
            SuggestionChip(enabled = !busy, onClick = {
                inputError = null
                pctDraft = pct.toString()
                vm.updateExportSettings { it.copy(resizeMode = ImageResizeMode.PERCENT, explicitResize = pct != 100, targetPercent = pct) }
            }, label = { Text("$pct%") })
        }
        TextButton(enabled = !busy, onClick = {
            inputError = null
            wDraft = natural.width.toString(); hDraft = natural.height.toString(); pctDraft = "100"
            vm.updateExportSettings { it.copy(resizeMode = ImageResizeMode.PIXELS, explicitResize = false, targetWidth = null, targetHeight = null, targetPercent = 100) }
        }) { Text("跟随自然尺寸") }
        FilledTonalButton(enabled = !busy, onClick = vm::applyOneTapCompressionPreset) { Text("一键压缩 JPEG 80%") }
    }
}

// =========================================================================
// 14. 本地 AI 超分（保留完整 RealSR 模型与选项）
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
        KiyoriGlassCard(
            onClick = { modelDrawerOpen = true },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            contentPadding = PaddingValues(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Text("下载 ${imageBytes(model.downloadBytes)} · 安装 ${imageBytes(model.installedBytes)} · 透明图同步插值保留 Alpha。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!modelInstalled) {
                    FilledTonalButton(enabled = !busy, onClick = vm::installSelectedModel, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.Download, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                        Text(if (modelPartial) "继续下载模型" else "下载模型")
                    }
                } else {
                    Button(enabled = !busy && state.effectiveDocument != null, onClick = { vm.runAiUpscale(applyToComposite) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                        Text("执行 ${model.scale}× 超分")
                    }
                }
                if (modelInstalled || modelPartial) {
                    TextButton(enabled = !busy, onClick = onRequestDeleteModel) { Text("删除模型") }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { advancedOpen = !advancedOpen }) { Text(if (advancedOpen) "收起选项" else "运行选项") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("作用范围：${if (applyToComposite) "当前完整合成画面" else "仅底图（等比保留标注）"}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                KiyoriSwitch(checked = applyToComposite, enabled = !busy, onCheckedChange = { applyToComposite = it })
            }
            if (advancedOpen) {
                val backends = if (model.engine == "mnn") listOf("vulkan", "opencl", "cpu") else listOf("vulkan", "cpu")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    backends.forEach { b ->
                        KiyoriCapsuleChip(label = b.uppercase(), selected = state.srOptions.backend == b, enabled = !busy, onClick = { vm.updateSrOptions { it.copy(backend = b) } }, compact = true)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(32, 64, 128, 200).forEach { tile ->
                        KiyoriCapsuleChip(label = "分块 $tile", selected = state.srOptions.tile == tile, enabled = !busy, onClick = { vm.updateSrOptions { it.copy(tile = tile) } }, compact = true)
                    }
                }
                if (model.engine != "mnn") {
                    NumericSliderRow("CPU 线程", state.srOptions.threads.toFloat(), 1f..8f, "", 2f, !busy) { v -> vm.updateSrOptions { it.copy(threads = v.roundToInt().coerceIn(1, 8)) } }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("TTA 多方向增强（耗时与内存更高）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        KiyoriSwitch(checked = state.srOptions.tta, enabled = !busy, onCheckedChange = { v -> vm.updateSrOptions { it.copy(tta = v) } })
                    }
                }
            }
        }
    }

    if (modelDrawerOpen && catalog != null) {
        KiyoriModalBottomDrawer(onDismissRequest = { modelDrawerOpen = false }) { dismissDrawer ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("选择超分模型（${catalog.models.size}）", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { dismissDrawer() }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.image_editor_action_close))
                    }
                }
                KiyoriCompactTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("搜索模型、倍率或引擎") }, singleLine = true)
                KiyoriCapsuleChip(label = "已安装 · ${state.installedModels.size}", selected = installedOnly, onClick = { installedOnly = !installedOnly }, compact = true)
                val filtered = catalog.models.filter { (!installedOnly || it.id in state.installedModels) && (it.name + " " + it.scale + "x " + it.description + " " + it.engine).contains(query.trim(), true) }
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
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
// 15. 批量处理（全系统 SAF 目录/逐项另存/分享交付，参数指纹与中断待核实，F31/F32）
// =========================================================================
@Composable
internal fun BatchProcessingPanel(
    state: ImageEditorUiState,
    vm: ImageEditorViewModel,
    busy: Boolean,
    onPickBatchImages: () -> Unit,
    onExportBatchToTree: () -> Unit,
    onSaveBatchItemSaf: (BatchQueueItem) -> Unit,
    onShareBatchResults: () -> Unit,
) {
    val validation = remember(state.batchItems, state.batchResizeMode, state.batchWidth, state.batchHeight, state.batchPercent, state.batchRatioLocked, state.batchWidthChanged) {
        if (state.batchItems.isEmpty()) null else vm.validateBatch().exceptionOrNull()?.message
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(enabled = !busy && state.batchItems.size < 24, onClick = onPickBatchImages, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
            Text("添加图片（${state.batchItems.size}/24）")
        }
        if (state.batchItems.isNotEmpty()) {
            TextButton(enabled = !busy, onClick = vm::clearBatchItems) { Text("清空队列") }
        }
    }

    KiyoriSegmentedPill(
        options = ImageResizeMode.entries.map { mode ->
            KiyoriSegmentedOption(mode, mode.title)
        },
        selectedValue = state.batchResizeMode,
        onSelect = { mode -> if (!busy) vm.updateBatchSettings { it.copy(batchResizeMode = mode) } },
        modifier = Modifier.fillMaxWidth(),
    )

    if (state.batchResizeMode == ImageResizeMode.PERCENT) {
        KiyoriCompactTextField(
            value = state.batchPercent,
            onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) vm.updateBatchSettings { s -> s.copy(batchPercent = it) } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("每张图缩放百分比（1–800%）") },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriCompactTextField(state.batchWidth, { if (it.length <= 5 && it.all(Char::isDigit)) vm.updateBatchSettings { s -> s.copy(batchWidth = it, batchWidthChanged = true) } }, Modifier.weight(1f), label = { Text("宽 / px") }, singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            KiyoriCompactTextField(state.batchHeight, { if (it.length <= 5 && it.all(Char::isDigit)) vm.updateBatchSettings { s -> s.copy(batchHeight = it, batchWidthChanged = false) } }, Modifier.weight(1f), label = { Text("高 / px") }, singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("锁比例（按每张原图各自比例，不把首图尺寸强加整批）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            KiyoriSwitch(checked = state.batchRatioLocked, enabled = !busy, onCheckedChange = { v -> vm.updateBatchSettings { it.copy(batchRatioLocked = v) } })
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ImageOutputFormat.entries.forEach { fmt ->
            KiyoriCapsuleChip(label = fmt.title, selected = state.batchFormat == fmt, enabled = !busy, onClick = { vm.updateBatchSettings { it.copy(batchFormat = fmt) } }, compact = true)
        }
    }
    if (state.batchFormat != ImageOutputFormat.PNG) {
        NumericSliderRow("输出品质", state.batchQuality.toFloat(), 10f..100f, "%", 85f, !busy) { v -> vm.updateBatchSettings { it.copy(batchQuality = v.roundToInt()) } }
    }
    if (state.document != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriCapsuleChip(label = "套用当前调色/滤镜", selected = state.batchApplyAdjustments, enabled = !busy, onClick = { vm.updateBatchSettings { it.copy(batchApplyAdjustments = !it.batchApplyAdjustments) } }, compact = true)
            KiyoriCapsuleChip(label = "套用当前水印", selected = state.batchApplyWatermark, enabled = !busy, onClick = { vm.updateBatchSettings { it.copy(batchApplyWatermark = !it.batchApplyWatermark) } }, compact = true)
        }
    }
    if (validation != null) {
        Text(validation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }

    // F31：所有 Android 版本均提供真实用户可取走的交付出口
    val canRunBatch = !busy && state.batchItems.isNotEmpty() && validation == null
    if (Build.VERSION.SDK_INT >= 29) {
        Button(
            enabled = canRunBatch,
            onClick = { vm.runBatchExport(saveToGallery = true) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text("批量导出到相册（跳过已发布项）")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = canRunBatch, onClick = onExportBatchToTree, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text("导出到指定文件夹")
            }
            val hasProcessed = state.batchItems.any { it.outputFile?.isFile == true }
            FilledTonalButton(enabled = !busy && hasProcessed, onClick = onShareBatchResults, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text("分享已处理结果")
            }
        }
    } else {
        Button(
            enabled = canRunBatch,
            onClick = onExportBatchToTree,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text("选择文件夹并批量导出 (SAF)")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = canRunBatch, onClick = { vm.runBatchExport(saveToGallery = false) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text("先处理（逐项另存/分享）")
            }
            val hasProcessed = state.batchItems.any { it.outputFile?.isFile == true }
            FilledTonalButton(enabled = !busy && hasProcessed, onClick = onShareBatchResults, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text("分享全部结果")
            }
        }
    }

    state.batchItems.forEachIndexed { idx, item ->
        Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.surface) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("${idx + 1}. ${item.asset.displayName} (${item.asset.width}×${item.asset.height})", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        buildString {
                            append(item.status.title)
                            item.targetSize?.let { append(" → ${it.width}×${it.height}") }
                            item.outputBytes?.let { append(" · ${imageBytes(it)}") }
                            if (item.exportedToGallery) append(" · 已交付")
                            item.error?.let { append(" · $it") }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when (item.status) {
                            BatchItemStatus.FAILED, BatchItemStatus.PENDING_VERIFICATION -> MaterialTheme.colorScheme.error
                            BatchItemStatus.PUBLISHED -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (item.outputFile?.isFile == true) {
                    TextButton(enabled = !busy, onClick = { onSaveBatchItemSaf(item) }) { Text("另存") }
                }
                IconButton(enabled = !busy, onClick = { vm.removeBatchItem(item.id) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, "移除批量项 ${idx + 1}")
                }
            }
        }
    }
}

// =========================================================================
// 共用控件：现代 Material 3 精确滑杆（点击数值胶囊弹出精确输入，界面清爽无杂乱文本框）、48dp 色板与 HEX 弹窗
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
    var showNumericDialog by remember { mutableStateOf(false) }
    val displaySuffix = suffix.trim()
    val valuePillText = if (displaySuffix.isEmpty()) formatted else "$formatted$displaySuffix"
    val minDisplay = if (scaleDisplay >= 10f) "${(range.start * scaleDisplay).roundToInt()}" else String.format(Locale.ROOT, "%.2f", range.start).trimEnd('0').trimEnd('.')
    val maxDisplay = if (scaleDisplay >= 10f) "${(range.endInclusive * scaleDisplay).roundToInt()}" else String.format(Locale.ROOT, "%.2f", range.endInclusive).trimEnd('0').trimEnd('.')

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (abs(value - defaultValue) > 0.005f) {
                Surface(
                    onClick = { onValueChange(defaultValue) },
                    enabled = enabled,
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = stringResource(R.string.image_editor_action_reset),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            Surface(
                onClick = { showNumericDialog = true },
                enabled = enabled,
                shape = KiyoriUiShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.semantics { contentDescription = "点击精确输入$label：$valuePillText" },
            ) {
                Text(
                    text = valuePillText,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        KiyoriSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label $valuePillText" },
        )
    }

    if (showNumericDialog) {
        KiyoriTextInputDialog(
            title = "精确输入：$label",
            initialValue = formatted,
            label = "允许范围 $minDisplay .. $maxDisplay${if (displaySuffix.isNotEmpty()) " ($displaySuffix)" else ""}",
            confirmText = stringResource(R.string.image_editor_action_apply),
            validate = { raw ->
                val cleaned = raw.trim().replace(',', '.')
                val parsed = cleaned.toFloatOrNull()
                val actual = parsed?.div(scaleDisplay)
                when {
                    parsed == null || !parsed.isFinite() -> "请输入有效数字"
                    actual == null || actual < range.start - 1e-4f || actual > range.endInclusive + 1e-4f -> "超出范围 $minDisplay .. $maxDisplay"
                    else -> null
                }
            },
            onDismiss = { showNumericDialog = false },
            onConfirm = { raw ->
                val cleaned = raw.trim().replace(',', '.')
                val parsed = cleaned.toFloatOrNull()
                if (parsed != null && parsed.isFinite()) {
                    onValueChange((parsed / scaleDisplay).coerceIn(range.start, range.endInclusive))
                }
                showNumericDialog = false
            },
        )
    }
}

/** F42：每个色板拥有独立 48×48dp 触达容器（零相邻命中冲突）、RadioButton 语义、非颜色勾选标识与无跳焦 HEX 弹窗。 */
@Composable
private fun ColorSwatchRow(
    selectedColor: Int,
    includeTransparent: Boolean,
    eyedropperActive: Boolean,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
    onToggleEyedropper: (() -> Unit)? = null,
) {
    var showHexDialog by remember { mutableStateOf(false) }
    val hexLabel = remember(selectedColor) {
        if (selectedColor == AndroidColor.TRANSPARENT) "透明"
        else String.format(Locale.ROOT, "#%06X", selectedColor and 0xFFFFFF)
    }

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onToggleEyedropper != null) {
            FilledTonalIconToggleButton(
                checked = eyedropperActive,
                enabled = enabled,
                onCheckedChange = { onToggleEyedropper() },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Outlined.Colorize, "从图片吸色", Modifier.size(20.dp))
            }
        }
        paletteSwatches.filter { includeTransparent || it != AndroidColor.TRANSPARENT }.forEach { argb ->
            val isSelected = argb == selectedColor
            val swatchLabel = if (argb == AndroidColor.TRANSPARENT) "透明" else "颜色 #${String.format(Locale.ROOT, "%06X", argb and 0xFFFFFF)}"
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .selectable(selected = isSelected, enabled = enabled, role = Role.RadioButton) { onSelect(argb) }
                    .semantics {
                        contentDescription = swatchLabel
                        selected = isSelected
                    },
                contentAlignment = Alignment.Center,
            ) {
                val fill = if (argb == AndroidColor.TRANSPARENT) MaterialTheme.colorScheme.surfaceVariant else Color(argb)
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(fill)
                        .border(if (isSelected) 2.5.dp else 1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (argb == AndroidColor.TRANSPARENT) {
                        Icon(Icons.Outlined.Block, null, Modifier.size(16.dp))
                    } else if (isSelected) {
                        val checkTint = if (fill.luminance() > 0.5f) Color.Black else Color.White
                        Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = checkTint)
                    }
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        OutlinedButton(
            enabled = enabled,
            onClick = { showHexDialog = true },
            shape = KiyoriUiShapes.control,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(
                text = hexLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
            )
        }
    }

    if (showHexDialog) {
        KiyoriTextInputDialog(
            title = "自定义 HEX 颜色",
            initialValue = String.format(Locale.ROOT, "#%08X", selectedColor),
            label = "格式 #RRGGBB 或 #AARRGGBB",
            confirmText = stringResource(R.string.image_editor_action_apply),
            validate = { raw ->
                val cleaned = raw.trim()
                val ok = cleaned.startsWith("#") && (cleaned.length == 7 || cleaned.length == 9) &&
                    runCatching { AndroidColor.parseColor(cleaned) }.isSuccess
                if (ok) null else "请输入合法的 #RRGGBB 或 #AARRGGBB 颜色值"
            },
            onDismiss = { showHexDialog = false },
            onConfirm = { raw ->
                val cleaned = raw.trim()
                runCatching { AndroidColor.parseColor(cleaned) }.getOrNull()?.let(onSelect)
                showHexDialog = false
            },
        )
    }
}

/** 为画布对象提供无需拖拽的无障碍微调、缩放、旋转控制（48dp 触达区）。 */
@Composable
private fun LayerTransformAccessibleControls(layer: EditorLayer, vm: ImageEditorViewModel, busy: Boolean) {
    val t = layer.transform
    val editable = !busy && !layer.locked
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("微调", style = MaterialTheme.typography.labelSmall)
        IconButton(enabled = editable, onClick = { vm.updateLayer(layer.id, "左移") { it.withTransform(t.copy(x = t.x - 16f)) } }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.KeyboardArrowLeft, "左移图层") }
        IconButton(enabled = editable, onClick = { vm.updateLayer(layer.id, "右移") { it.withTransform(t.copy(x = t.x + 16f)) } }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.KeyboardArrowRight, "右移图层") }
        IconButton(enabled = editable, onClick = { vm.updateLayer(layer.id, "上移") { it.withTransform(t.copy(y = t.y - 16f)) } }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.KeyboardArrowUp, "上移图层") }
        IconButton(enabled = editable, onClick = { vm.updateLayer(layer.id, "下移") { it.withTransform(t.copy(y = t.y + 16f)) } }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.KeyboardArrowDown, "下移图层") }
    }
    NumericSliderRow("缩放", t.scaleX, 0.2f..4f, "×", 1f, editable) { s ->
        vm.updateLayer(layer.id, "缩放图层", liveDraft = true) { it.withTransform(t.copy(scaleX = s, scaleY = s)) }
    }
    NumericSliderRow("旋转", t.rotationDegrees, -180f..180f, "°", 0f, editable) { deg ->
        vm.updateLayer(layer.id, "旋转图层", liveDraft = true) { it.withTransform(t.copy(rotationDegrees = deg)) }
    }
}
