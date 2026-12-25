package com.kiyori.feature.toolbox.screens.imageprocessing

import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.imageprocessing.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSegmentedOption
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriSlider
import com.kiyori.ui.components.KiyoriSwitch

private sealed interface DeferredExportAction {
    data object SaveGallery : DeferredExportAction
    data class SaveSaf(val format: ImageOutputFormat, val fileName: String) : DeferredExportAction
    data object Share : DeferredExportAction
    data object ReturnCopy : DeferredExportAction
    data object WriteCaller : DeferredExportAction
}

/**
 * 统一导出抽屉（基于共享 KiyoriModalBottomDrawer，F40/F33）：
 * - 固定标题与关闭区 + 独立滚动配置区 + 固定底部主动作区（不把所有按钮塞进同一滚动流）；
 * - 复用共享抽屉隐藏动画协议：点击导出/SAF/分享后先执行 hide 动画，待 onHidden 回调后再安全启动外部选择器或任务，防双击；
 * - 不重复叠加 imePadding（共享 KiyoriDraggableBottomDrawer 已单次消费 navigationBars + IME）；
 * - 严格校验目标文件大小与文件名草案输入，错误态阻止错误提交。
 */
@Composable
internal fun EditorExportSheet(
    state: ImageEditorUiState,
    onUpdateExport: ((ExportSettings) -> ExportSettings) -> Unit,
    onOneTapCompress: () -> Unit,
    onSaveGallery: () -> Unit,
    onSaveSaf: (ImageOutputFormat, String) -> Unit,
    onShare: () -> Unit,
    onReturnCopyToCaller: (() -> Unit)?,
    onWriteToCallerOutput: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val doc = state.effectiveDocument ?: return
    val settings = doc.exportSettings
    val naturalSize = EditorCoordinateMath.effectiveDocumentSize(doc.canvas)
    val resolvedSize = runCatching { ImageRenderPlan.resolveExportTargetSize(naturalSize, settings).checked() }
    val busy = state.jobs.hasBlockingOperation
    val focusManager = LocalFocusManager.current

    var targetKbDraft by remember(settings.targetMaxBytes, settings.format, settings.webpLossless) {
        mutableStateOf(settings.targetMaxBytes?.let { (it / 1024L).toString() }.orEmpty())
    }
    var targetKbError by remember(settings.format, settings.webpLossless) { mutableStateOf<String?>(null) }

    var nameText by remember(doc.documentId) {
        mutableStateOf(settings.outputName.ifBlank { doc.name })
    }
    var pendingAction by remember { mutableStateOf<DeferredExportAction?>(null) }
    var dispatched by remember { mutableStateOf(false) }

    val isLosslessFormat = settings.format == ImageOutputFormat.PNG ||
        (settings.format == ImageOutputFormat.WEBP && settings.webpLossless && Build.VERSION.SDK_INT >= 30)

    fun dispatchAfterHidden() {
        val action = pendingAction
        pendingAction = null
        onDismiss()
        if (action == null) return
        when (action) {
            DeferredExportAction.SaveGallery -> onSaveGallery()
            is DeferredExportAction.SaveSaf -> onSaveSaf(action.format, action.fileName)
            DeferredExportAction.Share -> onShare()
            DeferredExportAction.ReturnCopy -> onReturnCopyToCaller?.invoke()
            DeferredExportAction.WriteCaller -> onWriteToCallerOutput?.invoke()
        }
    }

    KiyoriModalBottomDrawer(
        onDismissRequest = ::dispatchAfterHidden,
        confirmDismiss = { !busy },
        gesturesEnabled = !busy,
    ) { dismissDrawer ->
        fun scheduleAction(action: DeferredExportAction) {
            if (dispatched || busy) return
            dispatched = true
            pendingAction = action
            focusManager.clearFocus()
            dismissDrawer()
        }

        // 1. 浏览器抽屉同款语义标题栏（不随正文滚出视野）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.SaveAlt,
                tone = KiyoriSemanticTone.GREEN,
                toneIsAuthoritative = true,
                contentDescription = null,
                containerSize = 36.dp,
                iconSize = 19.dp,
                shape = KiyoriUiShapes.control,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.image_editor_export_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.image_editor_export_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(
                enabled = !busy,
                onClick = onOneTapCompress,
                shape = KiyoriUiShapes.pill,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(Icons.Outlined.Bolt, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.image_editor_export_one_tap), style = MaterialTheme.typography.labelMedium)
            }
            IconButton(
                enabled = !busy,
                onClick = { dismissDrawer() },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Outlined.Close, stringResource(R.string.image_editor_action_close))
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // 2. 独立滚动正文配置区（不重复消费 imePadding）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 尺寸摘要卡（同时准确呈现自然尺寸与实际导出尺寸，F07）
            val mist = kiyoriMistBackdropColors()
            Surface(
                shape = KiyoriUiShapes.groupCard,
                color = mist.cardFill,
                border = androidx.compose.foundation.BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.AspectRatio, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val sizeLine = resolvedSize.fold(
                            onSuccess = { "${it.width} × ${it.height} px（%.2f MP）".format(it.pixels / 1_000_000.0) },
                            onFailure = { it.message ?: "尺寸超出上限" },
                        )
                        Text(
                            sizeLine,
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.titleSmall),
                            color = if (resolvedSize.isSuccess) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        )
                        val modeDesc = if (settings.explicitResize) "已指定重采样尺寸" else "跟随自然裁剪像素"
                        Text(
                            "画布自然尺寸 ${naturalSize.width} × ${naturalSize.height} · $modeDesc · 修订 #${doc.revision}",
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodySmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            KiyoriCompactTextField(
                value = nameText,
                onValueChange = {
                    nameText = it
                    onUpdateExport { cur -> cur.copy(outputName = it) }
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("输出文件名（不含扩展名）") },
                singleLine = true,
                enabled = !busy,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            )

            Text("输出格式", style = MaterialTheme.typography.labelLarge)
            KiyoriSegmentedPill(
                options = ImageOutputFormat.entries.map { fmt ->
                    KiyoriSegmentedOption(value = fmt, label = fmt.title)
                },
                selectedValue = settings.format,
                onSelect = { fmt -> if (!busy) onUpdateExport { it.copy(format = fmt) } },
                modifier = Modifier.fillMaxWidth(),
            )

            if (settings.format == ImageOutputFormat.PNG) {
                Text(
                    "PNG 采用无损编码并完整保留透明通道。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (settings.format == ImageOutputFormat.WEBP && Build.VERSION.SDK_INT >= 30) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("WebP 无损模式", style = MaterialTheme.typography.bodyMedium)
                            Text("保留无损像素与透明通道，文件体积通常较大。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        KiyoriSwitch(
                            checked = settings.webpLossless,
                            enabled = !busy,
                            onCheckedChange = { v -> onUpdateExport { it.copy(webpLossless = v) } },
                        )
                    }
                }
                if (!isLosslessFormat) {
                    Text("图像品质 · ${settings.quality}%", style = MaterialTheme.typography.labelLarge)
                    KiyoriSlider(
                        value = settings.quality.toFloat(),
                        onValueChange = { onUpdateExport { cur -> cur.copy(quality = it.toInt().coerceIn(10, 100)) } },
                        valueRange = 10f..100f,
                        steps = 89,
                        enabled = !busy,
                    )
                    KiyoriCompactTextField(
                        value = targetKbDraft,
                        onValueChange = { input ->
                            if (input.length <= 7 && input.all(Char::isDigit)) {
                                targetKbDraft = input
                                when {
                                    input.isEmpty() -> {
                                        targetKbError = null
                                        onUpdateExport { it.copy(targetMaxBytes = null) }
                                    }
                                    else -> {
                                        val kb = input.toLongOrNull()
                                        if (kb == null || kb < 10L) {
                                            targetKbError = "目标体积至少 10 KiB，或留空表示不限制"
                                        } else {
                                            targetKbError = null
                                            onUpdateExport { it.copy(targetMaxBytes = kb * 1024L) }
                                        }
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("目标文件大小上限（KiB，留空不限制）") },
                        singleLine = true,
                        enabled = !busy,
                        isError = targetKbError != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    )
                    if (targetKbError != null) {
                        Text(targetKbError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    } else {
                        Text(
                            "仅通过品质搜索逼近目标体积，绝不擅自缩小像素尺寸。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (settings.format == ImageOutputFormat.JPEG) {
                Text("JPEG 透明区域底色", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("白色" to AndroidColor.WHITE, "黑色" to AndroidColor.BLACK, "浅灰" to AndroidColor.LTGRAY).forEach { (label, color) ->
                        KiyoriCapsuleChip(
                            label = label,
                            selected = settings.backgroundColorArgb == color,
                            onClick = { onUpdateExport { it.copy(backgroundColorArgb = color) } },
                            enabled = !busy,
                            compact = true,
                        )
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("保留非敏感拍摄信息（仅 JPEG）", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "默认清除 GPS 与全部 EXIF；开启后仅保留相机型号与曝光白名单并重写方向尺寸。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                KiyoriSwitch(
                    checked = settings.keepBasicExif,
                    enabled = !busy && settings.format == ImageOutputFormat.JPEG,
                    onCheckedChange = { v -> onUpdateExport { it.copy(keepBasicExif = v) } },
                )
            }

            state.lastExport?.let { outcome ->
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 14.dp,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                    contentPadding = PaddingValues(12.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("上次导出（修订 #${outcome.exportedRevision}）· ${outcome.targetLabel}", style = MaterialTheme.typography.labelLarge)
                        Text("${outcome.size.width} × ${outcome.size.height} · ${outcome.format.title} · ${imageBytes(outcome.bytes)}", style = MaterialTheme.typography.bodySmall)
                        outcome.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // 3. 固定底部主动作区（任何屏高下始终可达，主次动作清晰分离）
        val canExport = !busy && !dispatched && resolvedSize.isSuccess && targetKbError == null
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onReturnCopyToCaller != null) {
                Button(
                    onClick = { scheduleAction(DeferredExportAction.ReturnCopy) },
                    enabled = canExport,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.image_editor_export_return_copy))
                }
            } else if (Build.VERSION.SDK_INT >= 29) {
                Button(
                    onClick = { scheduleAction(DeferredExportAction.SaveGallery) },
                    enabled = canExport,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.SaveAlt, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.image_editor_export_save_gallery))
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onReturnCopyToCaller != null && Build.VERSION.SDK_INT >= 29) {
                    OutlinedButton(
                        onClick = { scheduleAction(DeferredExportAction.SaveGallery) },
                        enabled = canExport,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.image_editor_export_save_gallery))
                    }
                }
                OutlinedButton(
                    onClick = {
                        val fileName = "${nameText.ifBlank { "Kiyori_${System.currentTimeMillis()}" }}.${settings.format.extension}"
                        scheduleAction(DeferredExportAction.SaveSaf(settings.format, fileName))
                    },
                    enabled = canExport,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.image_editor_export_save_saf))
                }
                FilledTonalButton(
                    onClick = { scheduleAction(DeferredExportAction.Share) },
                    enabled = canExport,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Share, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.image_editor_export_share))
                }
            }

            if (onWriteToCallerOutput != null) {
                TextButton(
                    onClick = { scheduleAction(DeferredExportAction.WriteCaller) },
                    enabled = canExport,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Save, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.image_editor_export_write_caller))
                }
            }
        }
    }
}
