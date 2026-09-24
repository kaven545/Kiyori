package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import kotlin.math.roundToInt

/** ReadStyleDialog 的功能分组；偏好预览与提交均由 Workspace 持有。 */
@Composable
internal fun DocumentNovelStyleDrawer(workspace: DocumentWorkspace, onExit: () -> Unit, onDismiss: () -> Unit) {
    val style = workspace.editorPreferences.novel
    fun change(value: DocumentNovelStyle) = workspace.updateEditorPreferences(workspace.editorPreferences.copy(novel = value))
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var editingPreset by rememberSaveable { mutableStateOf<Int?>(null) }
    var reset by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(workspace) { onDispose { workspace.cancelEditorPreferencePreview() } }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("界面与排版", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            DocumentIconButton("返回阅读", Icons.Outlined.Close, onClick = onDismiss)
        }
        Text("拖动即时预览，松手保存；取消拖动恢复原值。", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ change(style.copy(weight = (style.weight + 1) % 3)) }) { Text(listOf("常规", "加粗", "纤细")[style.weight]) }
            listOf("字体", "缩进", "边距", "标题与信息").forEach { label -> TextButton({ detail = label }) { Text(label) } }
        }
        DocumentNovelStyleSlider(workspace, "字号", style.textSize, 12..50) { s, v -> s.copy(textSize = v) }
        DocumentNovelStyleSlider(workspace, "字距", style.letterSpacing, -50..50, "${style.letterSpacing / 100f}em") { s, v -> s.copy(letterSpacing = v) }
        DocumentNovelStyleSlider(workspace, "行距", style.lineSpacing, 10..30, "${style.lineSpacing / 10f}×") { s, v -> s.copy(lineSpacing = v) }
        DocumentNovelStyleSlider(workspace, "段距", style.paragraphSpacing, 0..20, "${style.paragraphSpacing / 10f}×") { s, v -> s.copy(paragraphSpacing = v) }
        val justify = workspace.editorPreferences.justify
        FilterChip(justify, { workspace.updateEditorPreferences(workspace.editorPreferences.copy(justify = !justify)) },
            label = { Text(if (justify) "两端对齐" else "左对齐") })
        Text("翻页方式", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("覆盖", "滑动", "仿真", "滚动", "无动画").forEachIndexed { index, label ->
                FilterChip(style.pageAnimation == index, { change(style.copy(pageAnimation = index)) }, label = { Text(label) })
            }
        }
        Text(if (style.pageAnimation == 3) "上下滑动连续阅读。" else "左右滑动翻页；点击翻页区域可在阅读设置中调整。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("背景与文字", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            TextButton({ change(style.copy(night = !style.night)) }) { Text(if (style.night) "切换日间" else "切换夜间") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            documentNovelPresets.forEachIndexed { index, _ ->
                val colors = style.copy(preset = index).colors()
                Surface(Modifier.combinedClickable(onClick = { change(style.copy(preset = index)) },
                    onLongClickLabel = "编辑${style.presetName(index)}", onLongClick = { editingPreset = index }),
                    shape = RoundedCornerShape(16.dp), color = Color(colors.background), contentColor = Color(colors.text),
                    border = BorderStroke(if (style.preset == index) 2.dp else 1.dp, Color(colors.text))) {
                    Text(style.presetName(index), Modifier.padding(horizontal = 10.dp, vertical = 8.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text("长按预设编辑日夜配色，或使用下方按钮。", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
        TextButton({ editingPreset = style.preset }) { Text("编辑当前预设") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ reset = true }) { Text("恢复默认排版") }
            TextButton(onExit) { Text("退出阅读") }
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("恢复默认排版") },
        text = { Text("恢复字体、间距和翻页方式，保留自定义预设、日夜模式及阅读设置。") },
        confirmButton = { TextButton({
            change(style.copy(textSize = 24, lineSpacing = 11, paragraphSpacing = 2, letterSpacing = 0,
                indent = 2, weight = 0, font = 0, left = 22, right = 22, top = 8, bottom = 8,
                titleSize = 4, titleTop = 0, titleBottom = 0, titleMode = 0, pageAnimation = 3))
            reset = false
        }) { Text("恢复") } }, dismissButton = { TextButton({ reset = false }) { Text("取消") } })
    detail?.let { title -> AlertDialog(onDismissRequest = { workspace.cancelEditorPreferencePreview(); detail = null },
        title = { Text(title) }, text = { DocumentReaderDialogStyle(workspace); Column(Modifier.verticalScroll(rememberScrollState())) {
            when (title) {
                "字体" -> listOf("系统字体", "衬线字体", "等宽字体").forEachIndexed { index, label ->
                    DocumentNovelChoice(label, style.font == index) { change(style.copy(font = index)) }
                }
                "缩进" -> (0..4).forEach { count -> DocumentNovelChoice("首行 $count 字", style.indent == count) { change(style.copy(indent = count)) } }
                "边距" -> {
                    DocumentNovelStyleSlider(workspace, "左", style.left, 0..100) { s, v -> s.copy(left = v) }
                    DocumentNovelStyleSlider(workspace, "右", style.right, 0..100) { s, v -> s.copy(right = v) }
                    DocumentNovelStyleSlider(workspace, "上", style.top, 0..100) { s, v -> s.copy(top = v) }
                    DocumentNovelStyleSlider(workspace, "下", style.bottom, 0..100) { s, v -> s.copy(bottom = v) }
                }
                "标题与信息" -> {
                    DocumentNovelSwitch("底部阅读信息", "收起菜单时显示章节和进度", style.showInfo) { change(style.copy(showInfo = it)) }
                    listOf("标题居左", "标题居中", "隐藏标题").forEachIndexed { index, label ->
                        DocumentNovelChoice(label, style.titleMode == index) { change(style.copy(titleMode = index)) }
                    }
                    DocumentNovelStyleSlider(workspace, "字号差", style.titleSize, -4..20) { s, v -> s.copy(titleSize = v) }
                    DocumentNovelStyleSlider(workspace, "标题上", style.titleTop, 0..100) { s, v -> s.copy(titleTop = v) }
                    DocumentNovelStyleSlider(workspace, "标题下", style.titleBottom, 0..100) { s, v -> s.copy(titleBottom = v) }
                }
            }
    } }, confirmButton = { TextButton({ workspace.cancelEditorPreferencePreview(); detail = null }) { Text("完成") } }) }
    editingPreset?.let { index -> DocumentNovelPresetEditor(workspace, index) { editingPreset = null } }
    }
}

@Composable
internal fun DocumentNovelStyleSlider(workspace: DocumentWorkspace, label: String, value: Int, bounds: IntRange,
    display: String = value.toString(), transform: (DocumentNovelStyle, Int) -> DocumentNovelStyle) {
    fun set(number: Int, preview: Boolean) {
        val prefs = workspace.editorPreferences
        val updated = prefs.copy(novel = transform(prefs.novel, number.coerceIn(bounds)))
        if (preview) workspace.previewEditorPreferences(updated) else workspace.updateEditorPreferences(updated)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.widthIn(min = 54.dp, max = 54.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            Text(display, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        IconButton({ set(value - 1, false) }, enabled = value > bounds.first, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Outlined.Remove, "减小$label", modifier = Modifier.size(18.dp))
        }
        DocumentReaderSlider(value.toFloat(), { set(it.roundToInt(), true) },
                onCommit = { workspace.updateEditorPreferences(workspace.editorPreferences) },
                onCancel = workspace::cancelEditorPreferencePreview, modifier = Modifier.weight(1f).height(36.dp),
                valueRange = bounds.first.toFloat()..bounds.last.toFloat(), steps = bounds.last - bounds.first - 1)
        IconButton({ set(value + 1, false) }, enabled = value < bounds.last, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Outlined.Add, "增大$label", modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun DocumentNovelChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null)
        Text(label, Modifier.padding(start = 8.dp))
    }
}
