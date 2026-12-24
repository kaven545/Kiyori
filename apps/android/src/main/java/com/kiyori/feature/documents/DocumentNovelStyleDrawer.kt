package com.kiyori.feature.documents

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.*
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriSwitch
import kotlin.math.roundToInt

/** ReadStyleDialog 的功能分组；偏好预览与提交均由 Workspace 持有。 */
@Composable
internal fun DocumentNovelStyleDrawer(workspace: DocumentWorkspace, onExit: () -> Unit, onDismiss: () -> Unit) {
    val style = workspace.editorPreferences.novel
    fun change(value: DocumentNovelStyle) = workspace.updateEditorPreferences(workspace.editorPreferences.copy(novel = value))
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var editingPreset by rememberSaveable { mutableStateOf<Int?>(null) }
    var reset by rememberSaveable { mutableStateOf(false) }
    var infoColor by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) workspace.importNovelFont(uri)
    }
    DisposableEffect(workspace) { onDispose { workspace.cancelEditorPreferencePreview() } }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
        // ReadStyleDialog 的首行入口；窄窗可水平滚动，不能压缩文字或让触摸目标相互重叠。
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DocumentNovelStyleButton("常/粗/细", style.weight * 2, listOf("常规", "加粗", "纤细")[style.weight]) { detail = "字重" }
            listOf("字体", "缩进", "简/繁", "边距", "信息").forEach { label ->
                DocumentNovelStyleButton(label, if (label == "简/繁" && style.chineseMode != 0) (style.chineseMode - 1) * 2 else null,
                    if (label == "简/繁") listOf("原文", "简体", "繁体")[style.chineseMode] else null) { detail = label }
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.padding(horizontal = 16.dp)) {
        DocumentNovelStyleSlider(workspace, "字号", style.textSize, 12..50) { s, v -> s.copy(textSize = v) }
        DocumentNovelStyleSlider(workspace, "字距", style.letterSpacing, -50..50, "${style.letterSpacing / 100f}em") { s, v -> s.copy(letterSpacing = v) }
        DocumentNovelStyleSlider(workspace, "行距", style.lineSpacing, 10..30, "${style.lineSpacing / 10f}×") { s, v -> s.copy(lineSpacing = v) }
        DocumentNovelStyleSlider(workspace, "段距", style.paragraphSpacing, 0..20, "${style.paragraphSpacing / 10f}×") { s, v -> s.copy(paragraphSpacing = v) }
        Row(Modifier.fillMaxWidth().toggleable(workspace.editorPreferences.justify, role = Role.Switch) {
            workspace.updateEditorPreferences(workspace.editorPreferences.copy(justify = it))
        }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("两端对齐", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            KiyoriSwitch(workspace.editorPreferences.justify, onCheckedChange = null)
        }
        }
        val mist = kiyoriMistBackdropColors()
        HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
        Text("翻页动画", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        KiyoriSegmentedPill(
            segments = listOf("覆盖", "滑动", "仿真", "滚动", "无动画").mapIndexed { idx, label -> idx to label },
            selected = style.pageAnimation,
            enabled = true,
            onSelect = { change(style.copy(pageAnimation = it)) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("背景与文字", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.toggleable(value = style.shareLayout, role = Role.Checkbox, onValueChange = { change(style.setShareLayout(it)) }),
                verticalAlignment = Alignment.CenterVertically) {
                Text("共享排版", style = MaterialTheme.typography.bodyMedium)
                Checkbox(style.shareLayout, onCheckedChange = null, modifier = Modifier.size(36.dp))
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            style.presets().forEachIndexed { index, _ ->
                val colors = style.copy(preset = index).colors()
                Surface(Modifier.size(48.dp).semantics { this.selected = style.preset == index; contentDescription = style.presetName(index) }
                    .combinedClickable(onClick = { change(style.selectPreset(index)) },
                        onLongClickLabel = "编辑${style.presetName(index)}", onLongClick = { editingPreset = index }),
                    shape = CircleShape, color = Color(colors.background), contentColor = Color(colors.text),
                    border = BorderStroke(if (style.preset == index) 2.dp else 1.dp,
                        if (style.preset == index) MaterialTheme.colorScheme.primary else Color(colors.text))) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(style.presetName(index).take(4), style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (style.preset == index) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            if (style.presets().size < 32) OutlinedIconButton(onClick = {
                val added = style.addPreset()
                change(added); editingPreset = added.preset
            }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.Add, "添加阅读预设") }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onExit) { Text("退出阅读") }
            TextButton({ reset = true }) { Text("恢复默认排版") }
            TextButton(onDismiss) { Text("完成") }
        }
    }
    if (reset) KiyoriAlertDialog(onDismissRequest = { reset = false }, title = { Text("恢复默认排版") },
        text = { Text("恢复字体、间距和翻页方式，保留自定义预设、日夜模式及阅读设置。") },
        confirmButton = { TextButton({
            change(style.copy(textSize = 24, lineSpacing = 11, paragraphSpacing = 2, letterSpacing = 0,
                indent = 2, weight = 0, font = 0, fontPath = "", left = 22, right = 22, top = 8, bottom = 8,
                titleSize = 4, titleTop = 0, titleBottom = 0, titleMode = 0, pageAnimation = 3))
            reset = false
        }) { Text("恢复") } }, dismissButton = { TextButton({ reset = false }) { Text("取消") } })
    detail?.let { title -> KiyoriAlertDialog(onDismissRequest = { workspace.cancelEditorPreferencePreview(); detail = null },
        title = { Text(title) }, text = { DocumentReaderDialogStyle(workspace); Column(Modifier.verticalScroll(rememberScrollState())) {
            when (title) {
                "字重" -> listOf("常规", "加粗", "纤细").forEachIndexed { index, label ->
                    DocumentNovelChoice(label, style.weight == index) { change(style.copy(weight = index)); detail = null }
                }
                "字体" -> {
                    listOf("系统字体", "衬线字体", "等宽字体").forEachIndexed { index, label ->
                        DocumentNovelChoice(label, style.fontPath.isEmpty() && style.font == index) { change(style.copy(font = index, fontPath = "")) }
                    }
                    if (style.fontPath.isNotEmpty()) Text("已使用导入字体", style = MaterialTheme.typography.bodySmall)
                    TextButton({ fontPicker.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-opentype", "application/octet-stream")) }) {
                        Text("导入字体（TTF / OTF）")
                    }
                }
                "简/繁" -> listOf("原文", "简体", "繁体").forEachIndexed { index, label ->
                    DocumentNovelChoice(label, style.chineseMode == index) { change(style.copy(chineseMode = index)); detail = null }
                }
                "缩进" -> (0..4).forEach { count -> DocumentNovelChoice("首行 $count 字", style.indent == count) { change(style.copy(indent = count)) } }
                "边距" -> {
                    Text("正文", style = MaterialTheme.typography.titleSmall)
                    DocumentNovelStyleSlider(workspace, "左", style.left, 0..100) { s, v -> s.copy(left = v) }
                    DocumentNovelStyleSlider(workspace, "右", style.right, 0..100) { s, v -> s.copy(right = v) }
                    DocumentNovelStyleSlider(workspace, "上", style.top, 0..100) { s, v -> s.copy(top = v) }
                    DocumentNovelStyleSlider(workspace, "下", style.bottom, 0..100) { s, v -> s.copy(bottom = v) }
                    for (header in listOf(true, false)) {
                        val info = style.info
                        Text(if (header) "页眉" else "页脚", style = MaterialTheme.typography.titleSmall)
                        DocumentNovelSwitch("分隔线", "", if (header) info.headerLine else info.footerLine) {
                            change(style.copy(info = if (header) info.copy(headerLine = it) else info.copy(footerLine = it)))
                        }
                        DocumentNovelStyleSlider(workspace, "上", if (header) info.headerTop else info.footerTop, 0..100) { s, v ->
                            s.copy(info = if (header) s.info.copy(headerTop = v) else s.info.copy(footerTop = v)) }
                        DocumentNovelStyleSlider(workspace, "下", if (header) info.headerBottom else info.footerBottom, 0..100) { s, v ->
                            s.copy(info = if (header) s.info.copy(headerBottom = v) else s.info.copy(footerBottom = v)) }
                        DocumentNovelStyleSlider(workspace, "左", if (header) info.headerStart else info.footerStart, 0..100) { s, v ->
                            s.copy(info = if (header) s.info.copy(headerStart = v) else s.info.copy(footerStart = v)) }
                        DocumentNovelStyleSlider(workspace, "右", if (header) info.headerEnd else info.footerEnd, 0..100) { s, v ->
                            s.copy(info = if (header) s.info.copy(headerEnd = v) else s.info.copy(footerEnd = v)) }
                    }
                }
                "信息" -> {
                    DocumentNovelSwitch("阅读信息", "控制页眉和页脚的信息显示", style.showInfo) { change(style.copy(showInfo = it)) }
                    listOf("标题居左", "标题居中", "隐藏标题").forEachIndexed { index, label ->
                        DocumentNovelChoice(label, style.titleMode == index) { change(style.copy(titleMode = index)) }
                    }
                    DocumentNovelStyleSlider(workspace, "字号差", style.titleSize, -4..20) { s, v -> s.copy(titleSize = v) }
                    DocumentNovelStyleSlider(workspace, "标题上", style.titleTop, 0..100) { s, v -> s.copy(titleTop = v) }
                    DocumentNovelStyleSlider(workspace, "标题下", style.titleBottom, 0..100) { s, v -> s.copy(titleBottom = v) }
                    DocumentNovelInfoChoices(style, ::change)
                    Row {
                        TextButton({ infoColor = false }) { Text("信息颜色") }
                        TextButton({ infoColor = true }) { Text("分隔线颜色") }
                    }
                    TextButton({ change(style.copy(info = style.info.copy(color = null, dividerColor = null))) }) { Text("颜色跟随预设") }
                    TextButton({ change(style.copy(night = !style.night)) }) { Text(if (style.night) "切换日间" else "切换夜间") }
                    TextButton({ editingPreset = style.preset; detail = null }) { Text("编辑当前预设") }
                }
            }
    } }, confirmButton = { TextButton({ workspace.cancelEditorPreferencePreview(); detail = null }) { Text("完成") } }) }
    editingPreset?.let { index -> DocumentNovelPresetEditor(workspace, index) { editingPreset = null } }
    infoColor?.let { divider -> DocumentNovelColorPicker(workspace, if (divider) "分隔线颜色" else "信息颜色",
        (if (divider) style.info.dividerColor else style.info.color) ?: style.colors().secondary, onDismiss = { infoColor = null }) {
        change(style.copy(info = if (divider) style.info.copy(dividerColor = it) else style.info.copy(color = it)))
        infoColor = null
    } }
    }
}

@Composable
private fun DocumentNovelStyleButton(label: String, highlighted: Int? = null, state: String? = null, onClick: () -> Unit) {
    val mist = kiyoriMistBackdropColors()
    Surface(onClick = onClick, modifier = Modifier.semantics { if (state != null) stateDescription = state },
        shape = KiyoriUiShapes.pill, color = mist.pillFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline)) {
        Text(documentNovelChoiceLabel(label, highlighted, MaterialTheme.colorScheme.primary),
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
    }
}

internal fun documentNovelChoiceLabel(label: String, highlighted: Int?, color: Color): AnnotatedString = buildAnnotatedString {
    append(label)
    if (highlighted != null && highlighted in label.indices) addStyle(SpanStyle(color = color), highlighted, highlighted + 1)
}

@Composable
internal fun DocumentNovelStyleSlider(workspace: DocumentWorkspace, label: String, value: Int, bounds: IntRange,
    display: String = value.toString(), transform: (DocumentNovelStyle, Int) -> DocumentNovelStyle) {
    fun set(number: Int, preview: Boolean) {
        val prefs = workspace.editorPreferences
        val updated = prefs.copy(novel = transform(prefs.novel, number.coerceIn(bounds)))
        if (preview) workspace.previewEditorPreferences(updated) else workspace.updateEditorPreferences(updated)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    // 主面板的短标签维持紧凑行；设置中的长标签和大字体不能被固定 44dp 截成半句。
    val separateLabel = maxWidth < 280.dp || LocalDensity.current.fontScale > 1.3f
    Column {
    if (separateLabel) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(display, style = MaterialTheme.typography.labelMedium)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!separateLabel) {
            Text(label, Modifier.width(if (label.length > 3) 100.dp else 44.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
        IconButton({ set(value - 1, false) }, enabled = value > bounds.first, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Outlined.Remove, "减小$label", modifier = Modifier.size(18.dp))
        }
        DocumentReaderSlider(value.toFloat(), { set(it.roundToInt(), true) },
                onCommit = { workspace.updateEditorPreferences(workspace.editorPreferences) },
                onCancel = workspace::cancelEditorPreferencePreview, modifier = Modifier.weight(1f).height(36.dp),
                valueRange = bounds.first.toFloat()..bounds.last.toFloat(), steps = bounds.last - bounds.first - 1, compact = true)
        IconButton({ set(value + 1, false) }, enabled = value < bounds.last, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Outlined.Add, "增大$label", modifier = Modifier.size(18.dp))
        }
        if (!separateLabel) Text(display, Modifier.width(60.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, maxLines = 1)
    }
    }
    }
}

@Composable
internal fun DocumentNovelChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 40.dp).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null)
        Text(label, Modifier.padding(start = 8.dp))
    }
}
