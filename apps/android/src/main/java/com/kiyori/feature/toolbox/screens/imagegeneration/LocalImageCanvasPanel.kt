package com.kiyori.feature.toolbox.screens.imagegeneration

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kiyori.data.imagegeneration.*
import com.kiyori.ui.components.KiyoriCompactTextField

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun LocalImageCanvasPanel(model: LocalImageModel, width: String, height: String, aspect: String,
    busy: Boolean, onCanvas: (String, String) -> Unit, onAspect: (String) -> Unit) {
    // 历史非方形参数必须展示原执行语义，不能静默迁移成原生尺寸或重置成方图。
    var regionExpanded by rememberSaveable(model.id) { mutableStateOf(false) }
    val region = aspect != "1:1"
    val ratio = LocalImageAspectRatio.find(aspect)
    val actualWidth = if (region) ratio?.width else width.toIntOrNull()
    val actualHeight = if (region) ratio?.height else height.toIntOrNull()
    val canvasError = LocalImageCanvas.error(model.format, width.toIntOrNull(), height.toIntOrNull())
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            if (actualWidth != null && actualHeight != null && actualWidth in 128..2048 && actualHeight in 128..2048) {
                val scale = 56f / maxOf(actualWidth, actualHeight)
                Box(Modifier.size((actualWidth * scale).dp, (actualHeight * scale).dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.extraSmall)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraSmall))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("画布与分辨率", style = MaterialTheme.typography.titleMedium)
            Text("输出 ${actualWidth ?: "—"} × ${actualHeight ?: "—"}", style = MaterialTheme.typography.titleSmall)
            Text(if (region) "比例区域 · 解码后裁出" else "原生画布 · 无裁剪", style = MaterialTheme.typography.labelMedium,
                color = if (region) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LocalImageCanvas.presets(model).forEach { (w, h) ->
            FilterChip(!region && width == "$w" && height == "$h", {
                onAspect("1:1"); onCanvas("$w", "$h")
            }, enabled = !busy, label = { Text("$w × $h") })
        }
    }
    if (LocalImageCanvas.custom(model.format)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriCompactTextField(width, { if (it.length <= 4 && it.all(Char::isDigit)) { onAspect("1:1"); onCanvas(it, height) } },
                label = { Text("宽 / px") }, modifier = Modifier.weight(1f), enabled = !busy, singleLine = true,
                isError = canvasError != null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            IconButton(enabled = !busy, onClick = { onAspect("1:1"); onCanvas(height, width) }) { Icon(Icons.Outlined.SwapHoriz, "交换宽高") }
            KiyoriCompactTextField(height, { if (it.length <= 4 && it.all(Char::isDigit)) { onAspect("1:1"); onCanvas(width, it) } },
                label = { Text("高 / px") }, modifier = Modifier.weight(1f), enabled = !busy, singleLine = true,
                isError = canvasError != null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Text(canvasError ?: "自定义 128–2048 px · ${LocalImageCanvas.alignment(model.format)} 像素对齐",
            style = MaterialTheme.typography.bodySmall,
            color = if (canvasError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        if ((width.toIntOrNull() ?: 0).toLong() * (height.toIntOrNull() ?: 0) > 1024L * 1024)
            Text("高分辨率会显著增加内存和耗时，画质取决于模型训练范围；不会自动缩小画布。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        Text(if (model.format.fixedCanvas) "此模型仅支持原生 1024 × 1024。原生 1080p / 2K 需要新的适配模型，当前不可用。"
            else "仅提供模型包内已编译的尺寸。自定义分辨率需要匹配的 patch。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (model.aspectCanvas) {
        TextButton(onClick = { regionExpanded = !regionExpanded }) { Text(if (regionExpanded || region) "比例区域模式（含裁剪）" else "旧比例区域模式（含裁剪）") }
        if (regionExpanded || region) {
            Text("此模式在 1024 × 1024 图内遮罩生成，解码后裁出所选区域。不是原生长方形，不会提升到 1080p 或 2K。选择上方原生尺寸可退出。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LocalImageAspectRatio.entries.filterNot { it.key == "1:1" }.forEach { value ->
                    FilterChip(aspect == value.key, { onAspect(value.key) }, enabled = !busy, label = { Text("${value.title} ${value.key}") })
                }
            }
            if (aspect == "2:3" || aspect == "3:2") Text("区域向下对齐 8 像素，实际比例略有偏差。", style = MaterialTheme.typography.bodySmall)
        }
    }
}
