package com.kiyori.feature.toolbox.screens.imageprocessing

import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kiyori.data.imageprocessing.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriModalBottomDrawer

/**
 * 统一导出抽屉（基于 KiyoriModalBottomDrawer）：
 * 清楚区分“保存草稿”与“导出图片”；展示最终输出像素、格式、品质/无损、透明底色、
 * 目标体积、元数据隐私策略，以及相册 / SAF 另存 / 分享 / 外部调用方返回目标。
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
    var targetKbText by remember(settings.targetMaxBytes) {
        mutableStateOf(settings.targetMaxBytes?.let { (it / 1024L).toString() }.orEmpty())
    }
    var nameText by remember(settings.outputName, doc.name) {
        mutableStateOf(settings.outputName.ifBlank { doc.name })
    }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("导出图片", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "工作空间：sRGB SDR · 保存草稿与导出图片相互独立",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(enabled = !busy, onClick = onOneTapCompress) {
                    Icon(Icons.Outlined.Bolt, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("一键压缩")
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
            )

            // 尺寸摘要
            Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.AspectRatio, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        val sizeLine = resolvedSize.fold(
                            onSuccess = { "${it.width} × ${it.height} 像素（%.2f MP）".format(it.pixels / 1_000_000.0) },
                            onFailure = { it.message ?: "尺寸超出上限" },
                        )
                        Text(sizeLine, style = MaterialTheme.typography.titleSmall, color = if (resolvedSize.isSuccess) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                        Text("原始画板 ${naturalSize.width} × ${naturalSize.height} · 当前修订 #${doc.revision}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // 格式选择（不提供不支持编码的 HEIF/AVIF 占位项）
            Text("输出格式", style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ImageOutputFormat.entries.forEachIndexed { idx, fmt ->
                    SegmentedButton(
                        selected = settings.format == fmt,
                        onClick = { onUpdateExport { it.copy(format = fmt) } },
                        shape = SegmentedButtonDefaults.itemShape(idx, ImageOutputFormat.entries.size),
                        enabled = !busy,
                    ) {
                        Text(fmt.title)
                    }
                }
            }

            if (settings.format == ImageOutputFormat.PNG) {
                Text("PNG 为无损编码并完整保留透明通道，不使用有损品质滑杆。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                if (settings.format == ImageOutputFormat.WEBP && Build.VERSION.SDK_INT >= 30) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("WebP 无损模式", style = MaterialTheme.typography.bodyMedium)
                            Text("开启后保留无损像素与透明通道，文件体积通常较大。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = settings.webpLossless, enabled = !busy, onCheckedChange = { v -> onUpdateExport { it.copy(webpLossless = v) } })
                    }
                }
                if (!(settings.format == ImageOutputFormat.WEBP && settings.webpLossless && Build.VERSION.SDK_INT >= 30)) {
                    Text("图像品质 · ${settings.quality}%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = settings.quality.toFloat(),
                        onValueChange = { onUpdateExport { cur -> cur.copy(quality = it.toInt().coerceIn(10, 100)) } },
                        valueRange = 10f..100f,
                        steps = 89,
                        enabled = !busy,
                    )
                    KiyoriCompactTextField(
                        value = targetKbText,
                        onValueChange = { input ->
                            if (input.length <= 7 && input.all(Char::isDigit)) {
                                targetKbText = input
                                val kb = input.toLongOrNull()
                                onUpdateExport { it.copy(targetMaxBytes = kb?.takeIf { v -> v >= 10L }?.times(1024L)) }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("目标文件大小上限（KiB，留空不限制）") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Text("指定目标体积时仅按实际编码搜索品质，不会擅自缩小像素尺寸；无法达标时将如实报告最小结果。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // JPEG 透明底色合成选择
            if (settings.format == ImageOutputFormat.JPEG) {
                Text("JPEG 透明区域合成底色", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("白色" to AndroidColor.WHITE, "黑色" to AndroidColor.BLACK, "浅灰" to AndroidColor.LTGRAY).forEach { (label, color) ->
                        FilterChip(
                            selected = settings.backgroundColorArgb == color,
                            onClick = { onUpdateExport { it.copy(backgroundColorArgb = color) } },
                            enabled = !busy,
                            label = { Text(label) },
                        )
                    }
                }
            }

            // 元数据隐私策略
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("保留非敏感拍摄信息（仅 JPEG）", style = MaterialTheme.typography.bodyMedium)
                    Text("默认清除全部 EXIF/GPS 定位；开启后仅保留相机型号/光圈/快门等白名单字段并重写方向与尺寸。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.keepBasicExif,
                    enabled = !busy && settings.format == ImageOutputFormat.JPEG,
                    onCheckedChange = { v -> onUpdateExport { it.copy(keepBasicExif = v) } },
                )
            }

            state.lastExport?.let { outcome ->
                Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("上次导出（修订 #${outcome.exportedRevision}）· ${outcome.targetLabel}", style = MaterialTheme.typography.labelLarge)
                        Text("${outcome.size.width} × ${outcome.size.height} · ${outcome.format.title} · 实测 ${imageBytes(outcome.bytes)}", style = MaterialTheme.typography.bodySmall)
                        outcome.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }

            // 导出动作区
            val canExport = !busy && resolvedSize.isSuccess
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onReturnCopyToCaller != null) {
                    Button(
                        onClick = { dismissDrawer(); onReturnCopyToCaller() },
                        enabled = canExport,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("保存副本并返回调用应用（推荐）")
                    }
                }
                if (onWriteToCallerOutput != null) {
                    OutlinedButton(
                        onClick = { dismissDrawer(); onWriteToCallerOutput() },
                        enabled = canExport,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Save, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("写入调用方指定目标（EXTRA_OUTPUT）")
                    }
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    Button(
                        onClick = { dismissDrawer(); onSaveGallery() },
                        enabled = canExport,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.SaveAlt, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("保存到相册（Pictures/Kiyori/Images）")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val fileName = "${nameText.ifBlank { "Kiyori_${System.currentTimeMillis()}" }}.${settings.format.extension}"
                            dismissDrawer()
                            onSaveSaf(settings.format, fileName)
                        },
                        enabled = canExport,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("另存为…")
                    }
                    FilledTonalButton(
                        onClick = { dismissDrawer(); onShare() },
                        enabled = canExport,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Share, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("分享副本")
                    }
                }
                Text("说明：分享会使用独立只读缓存副本，退出编辑器不会立即失效，且分享不会自动存入相册。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
