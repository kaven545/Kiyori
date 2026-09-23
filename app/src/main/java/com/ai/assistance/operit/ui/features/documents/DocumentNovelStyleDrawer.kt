package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** 原版 ReadStyleDialog 的紧凑滑杆布局；实时消费 Workspace 偏好，正文与抽屉没有第二份设置。 */
@Composable
internal fun DocumentNovelStyleDrawer(workspace: DocumentWorkspace, onExit: () -> Unit, onDismiss: () -> Unit) {
    val style = workspace.editorPreferences.novel
    fun change(value: DocumentNovelStyle) = workspace.updateEditorPreferences(workspace.editorPreferences.copy(novel = value))
    var detail by remember { mutableStateOf<String?>(null) }
    var editingPreset by remember { mutableStateOf<Int?>(null) }
    var reset by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("界面与排版", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            DocumentIconButton("返回阅读", Icons.Outlined.Close, onClick = onDismiss)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ change(style.copy(weight = (style.weight + 1) % 3)) }, contentPadding = PaddingValues(4.dp)) {
                Text(listOf("常规", "加粗", "纤细")[style.weight])
            }
            TextButton({ detail = "字体" }, contentPadding = PaddingValues(4.dp)) { Text("字体") }
            TextButton({ detail = "缩进" }, contentPadding = PaddingValues(4.dp)) { Text("缩进") }
            TextButton({ detail = "边距" }, contentPadding = PaddingValues(4.dp)) { Text("边距") }
            TextButton({ detail = "信息" }, contentPadding = PaddingValues(4.dp)) { Text("信息") }
        }
        DocumentNovelSlider("字号", style.textSize, 12..50, "${style.textSize}") { change(style.copy(textSize = it)) }
        DocumentNovelSlider("字距", style.letterSpacing, -50..50, "${style.letterSpacing / 100f}") { change(style.copy(letterSpacing = it)) }
        DocumentNovelSlider("行距", style.lineSpacing, 10..30, "${style.lineSpacing / 10f}×") { change(style.copy(lineSpacing = it)) }
        DocumentNovelSlider("段距", style.paragraphSpacing, 0..20, "${style.paragraphSpacing / 10f}") { change(style.copy(paragraphSpacing = it)) }
        Text("翻页动画", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("覆盖", "滑动", "仿真", "滚动", "无动画").forEachIndexed { index, label ->
                FilterChip(style.pageAnimation == index, {
                    workspace.updateEditorPreferences(workspace.editorPreferences.copy(
                        novel = style.copy(pageAnimation = index), tapToTurn = true))
                }, label = { Text(label) })
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("背景与文字", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            TextButton({ change(style.copy(night = !style.night)) }) { Text(if (style.night) "日间" else "夜间") }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            documentNovelPresets.forEachIndexed { index, preset ->
                val colors = style.copy(preset = index).colors()
                Surface(Modifier.combinedClickable(onClick = { change(style.copy(preset = index)) },
                    onLongClick = { change(style.copy(preset = index)); editingPreset = index }),
                    shape = RoundedCornerShape(16.dp), color = Color(colors.background), contentColor = Color(colors.text),
                    border = BorderStroke(if (style.preset == index) 2.dp else 1.dp, Color(colors.text))) {
                    Text(preset.name, Modifier.padding(horizontal = 14.dp, vertical = 9.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ reset = true }) { Text("恢复默认") }
            TextButton(onExit) { Text("退出阅读") }
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("恢复默认排版") },
        text = { Text("恢复字体、间距和翻页设置；保留自定义配色与当前日夜模式。") },
        confirmButton = { TextButton({ change(DocumentNovelStyle(preset = style.preset, night = style.night,
            customColors = style.customColors, narrationSkipSilence = style.narrationSkipSilence,
            narrationStreaming = style.narrationStreaming)); reset = false }) { Text("恢复") } },
        dismissButton = { TextButton({ reset = false }) { Text("取消") } })
    detail?.let { title -> AlertDialog(onDismissRequest = { detail = null }, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            when (title) {
                "字体" -> listOf("系统字体", "衬线字体", "等宽字体").forEachIndexed { index, label ->
                    TextButton({ change(style.copy(font = index)) }) { Text(if (style.font == index) "✓ $label" else label) }
                }
                "缩进" -> (0..4).forEach { count -> TextButton({ change(style.copy(indent = count)) }) {
                    Text(if (style.indent == count) "✓ $count 字" else "$count 字")
                } }
                "边距" -> {
                    DocumentNovelSlider("左", style.left, 0..100) { change(style.copy(left = it)) }
                    DocumentNovelSlider("右", style.right, 0..100) { change(style.copy(right = it)) }
                    DocumentNovelSlider("上", style.top, 0..100) { change(style.copy(top = it)) }
                    DocumentNovelSlider("下", style.bottom, 0..100) { change(style.copy(bottom = it)) }
                }
                "信息" -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("底部阅读信息", Modifier.weight(1f))
                        Switch(style.showInfo, { change(style.copy(showInfo = it)) })
                    }
                    listOf("标题居左", "标题居中", "隐藏标题").forEachIndexed { index, label ->
                        TextButton({ change(style.copy(titleMode = index)) }) { Text(if (style.titleMode == index) "✓ $label" else label) }
                    }
                    DocumentNovelSlider("标题字号", style.titleSize, -4..20) { change(style.copy(titleSize = it)) }
                    DocumentNovelSlider("标题上距", style.titleTop, 0..100) { change(style.copy(titleTop = it)) }
                    DocumentNovelSlider("标题下距", style.titleBottom, 0..100) { change(style.copy(titleBottom = it)) }
                }
            }
        } }, confirmButton = { TextButton({ detail = null }) { Text("完成") } }) }
    editingPreset?.let { index ->
        val key = index * 2 + if (style.night) 1 else 0
        val colors = style.copy(preset = index).colors()
        var background by remember(key) { mutableStateOf(documentNovelColorHex(colors.background)) }
        var textColor by remember(key) { mutableStateOf(documentNovelColorHex(colors.text)) }
        var secondary by remember(key) { mutableStateOf(documentNovelColorHex(colors.secondary)) }
        var invalid by remember(key) { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { editingPreset = null },
            title = { Text("${documentNovelPresets[index].name} · ${if (style.night) "夜间" else "日间"}") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("长按预设可分别调整日间和夜间配色。请输入 6 位 RGB 或 8 位 ARGB 十六进制值。")
                Surface(color = Color(documentNovelParseColor(background) ?: colors.background), shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("阅读，让文字安静地流动。", color = Color(documentNovelParseColor(textColor) ?: colors.text))
                        Text("章节 · 阅读进度", color = Color(documentNovelParseColor(secondary) ?: colors.secondary), style = MaterialTheme.typography.labelSmall)
                    }
                }
                OutlinedTextField(background, { background = it; invalid = false }, label = { Text("背景") }, singleLine = true)
                OutlinedTextField(textColor, { textColor = it; invalid = false }, label = { Text("正文") }, singleLine = true)
                OutlinedTextField(secondary, { secondary = it; invalid = false }, label = { Text("次要文字") }, singleLine = true)
                if (invalid) Text("颜色格式无效，请检查后再保存。", color = MaterialTheme.colorScheme.error)
            } },
            confirmButton = { TextButton({
                val values = listOf(background, textColor, secondary).map(::documentNovelParseColor)
                if (values.any { it == null }) invalid = true
                else {
                    change(style.copy(customColors = style.customColors + (key to DocumentPaperColors(values[0]!!, values[1]!!, values[2]!!))))
                    editingPreset = null
                }
            }) { Text("保存") } },
            dismissButton = { TextButton({
                change(style.copy(customColors = style.customColors - key))
                editingPreset = null
            }) { Text("恢复预设") } })
    }
}

private fun documentNovelColorHex(value: Long): String = "#" + value.toString(16).padStart(8, '0').uppercase()

private fun documentNovelParseColor(value: String): Long? {
    val digits = value.trim().removePrefix("#")
    if (digits.length != 6 && digits.length != 8 || digits.any { !it.isDigit() && it.lowercaseChar() !in 'a'..'f' }) return null
    val color = digits.toLongOrNull(16) ?: return null
    return if (digits.length == 6) color or 0xFF000000 else color
}

/** 拖动只预览当前值，松手提交一次，避免每一像素都写偏好和重新定位正文。 */
@Composable
private fun DocumentNovelSlider(label: String, value: Int, bounds: IntRange, display: String = value.toString(), onChange: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    Row(Modifier.fillMaxWidth().heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(38.dp), style = MaterialTheme.typography.labelMedium)
        IconButton({ onChange((value - 1).coerceIn(bounds)) }, Modifier.size(40.dp), enabled = value > bounds.first) {
            Icon(Icons.Outlined.Remove, "减小$label", Modifier.size(18.dp))
        }
        Slider(dragging ?: value.toFloat(), { dragging = it }, Modifier.weight(1f), valueRange = bounds.first.toFloat()..bounds.last.toFloat(),
            steps = (bounds.last - bounds.first - 1).coerceAtLeast(0), onValueChangeFinished = {
                dragging?.let { onChange(it.roundToInt()) }; dragging = null
            })
        IconButton({ onChange((value + 1).coerceIn(bounds)) }, Modifier.size(40.dp), enabled = value < bounds.last) {
            Icon(Icons.Outlined.Add, "增大$label", Modifier.size(18.dp))
        }
        Text(dragging?.roundToInt()?.toString() ?: display, Modifier.width(36.dp), style = MaterialTheme.typography.labelSmall)
    }
}
