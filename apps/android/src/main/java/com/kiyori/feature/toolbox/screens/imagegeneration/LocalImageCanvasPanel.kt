package com.kiyori.feature.toolbox.screens.imagegeneration

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.kiyori.data.imagegeneration.*
import com.kiyori.ui.components.KiyoriCompactTextField

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun LocalImageCanvasPanel(model: LocalImageModel, width: String, height: String, aspect: String,
    busy: Boolean, onCanvas: (String, String) -> Unit, onAspect: (String) -> Unit) {
    val ratio = LocalImageAspectRatio.find(aspect)
    val actualWidth = if (aspect != "1:1") ratio?.width else width.toIntOrNull()
    val actualHeight = if (aspect != "1:1") ratio?.height else height.toIntOrNull()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (actualWidth != null && actualHeight != null && actualWidth > 0 && actualHeight > 0) Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 64.dp).heightIn(max = 64.dp).aspectRatio(actualWidth.toFloat() / actualHeight)
                .background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.extraSmall)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraSmall))
        }
        Column(Modifier.weight(1f)) {
            Text("画布与比例", style = MaterialTheme.typography.titleSmall)
            Text("输出 ${actualWidth ?: "—"} × ${actualHeight ?: "—"}", style = MaterialTheme.typography.bodyLarge)
        }
    }
    when {
        model.aspectCanvas -> {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { LocalImageAspectRatio.entries.forEach { value ->
                FilterChip(aspect == value.key, { onAspect(value.key) }, enabled = !busy,
                    label = { Text("${value.title} ${value.key}") })
            } }
            Text("使用固定 1024 × 1024 图进行比例区域遮罩生成，再输出该区域；不是生成完方图后直接裁切。较窄比例不代表更快。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (aspect == "2:3" || aspect == "3:2") Text("尺寸按模型要求对齐到 8 像素，实际比例略有偏差。", style = MaterialTheme.typography.bodySmall)
        }
        model.format.fixedCanvas -> Text("此模型使用固定 1024 × 1024 画布。QNN 比例生成需要模型包内匹配的 VAE encoder。", style = MaterialTheme.typography.bodySmall)
        model.format == LocalImageFormat.SD15_QNN -> {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { model.compiledCanvases.forEach { (w, h) ->
                FilterChip(width == "$w" && height == "$h", { onCanvas("$w", "$h") }, enabled = !busy, label = { Text("$w × $h") })
            } }
            Text("只列出模型包中已有编译图或 patch 的尺寸。", style = MaterialTheme.typography.bodySmall)
        }
        else -> {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (if (model.format.dit) listOf(1024 to 1024, 768 to 1024, 1024 to 768, 768 to 1152, 1152 to 768)
                    else listOf(512 to 512, 512 to 768, 768 to 512, 768 to 768)).forEach { (w, h) ->
                    FilterChip(width == "$w" && height == "$h", { onCanvas("$w", "$h") }, enabled = !busy, label = { Text("$w × $h") })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KiyoriCompactTextField(width, { if (it.length <= 4 && it.all(Char::isDigit)) onCanvas(it, height) }, label = { Text("宽度 / px") }, modifier = Modifier.weight(1f), enabled = !busy, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                KiyoriCompactTextField(height, { if (it.length <= 4 && it.all(Char::isDigit)) onCanvas(width, it) }, label = { Text("高度 / px") }, modifier = Modifier.weight(1f), enabled = !busy, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Text(if (model.format.dit) "128–2048，必须为 128 的倍数；大画布会增加内存与用时。" else "128–2048，必须为 8 的倍数。", style = MaterialTheme.typography.bodySmall)
        }
    }
}
