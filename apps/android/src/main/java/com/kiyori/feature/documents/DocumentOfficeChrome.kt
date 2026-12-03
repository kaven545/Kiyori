package com.kiyori.feature.documents

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight

internal val DocumentOfficeBlue = Color(0xFF2962FF)
internal val DocumentOfficePanel = Color(0xFFF4F5F7)
private val LocalOfficeBarLabels = staticCompositionLocalOf { true }
private val LocalOfficeBarTint = staticCompositionLocalOf { Color(0xFF25272B) }

/** 二级浮条和主胶囊共享呈现状态，固定工具/键盘不会被横滑移出视口。 */
@Composable
internal fun DocumentOfficeEditBar(enabled: Boolean, onCommand: (String) -> Unit, onFit: () -> Unit,
    onTools: () -> Unit, onKeyboard: () -> Unit, onAi: () -> Unit, onImage: () -> Unit,
    keyboardVisible: Boolean, onTypedCommand: (String, Map<String, DocumentOfficeArgument>) -> Unit,
    onAnnotation: () -> Unit, onDraw: () -> Unit, onSpeech: (String) -> Unit,
    onOcr: () -> Unit, onMindMap: () -> Unit, onTable: () -> Unit,
    mobileLayout: Boolean, layoutBusy: Boolean) {
    var secondary by remember { mutableIntStateOf(0) }
    val barHeight = if (keyboardVisible) 48.dp else 60.dp
    CompositionLocalProvider(LocalOfficeBarLabels provides !keyboardVisible) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (secondary != 0) Surface(shape = RoundedCornerShape(24.dp), color = Color.White, shadowElevation = 4.dp) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                when (secondary) {
                    1 -> {
                        OfficeBarAction("标题样式", Icons.Outlined.Title, enabled) { secondary = 6 }
                        OfficeBarAction("增大字号", Icons.Outlined.TextIncrease, enabled) { onCommand(".uno:Grow") }
                        OfficeBarAction("减小字号", Icons.Outlined.TextDecrease, enabled) { onCommand(".uno:Shrink") }
                        OfficeBarAction("加粗", Icons.Outlined.FormatBold, enabled) { onCommand(".uno:Bold") }
                        OfficeBarAction("高亮颜色", Icons.Outlined.Highlight, enabled) { secondary = 5 }
                        OfficeBarAction("文字颜色", Icons.Outlined.FormatColorText, enabled) { secondary = 4 }
                        OfficeBarAction("更多格式", Icons.Outlined.MoreHoriz, enabled, onTools)
                    }
                    2 -> {
                        OfficeBarAction("左对齐", Icons.Outlined.FormatAlignLeft, enabled) { onCommand(".uno:LeftPara") }
                        OfficeBarAction("居中", Icons.Outlined.FormatAlignCenter, enabled) { onCommand(".uno:CenterPara") }
                        OfficeBarAction("右对齐", Icons.Outlined.FormatAlignRight, enabled) { onCommand(".uno:RightPara") }
                        OfficeBarAction("两端对齐", Icons.Outlined.FormatAlignJustify, enabled) { onCommand(".uno:JustifyPara") }
                        OfficeBarAction("项目符号", Icons.Outlined.FormatListBulleted, enabled) { onCommand(".uno:DefaultBullet") }
                        OfficeBarAction("编号", Icons.Outlined.FormatListNumbered, enabled) { onCommand(".uno:DefaultNumbering") }
                    }
                    3 -> {
                        OfficeBarAction("表格", Icons.Outlined.TableChart, enabled, onTable)
                        OfficeBarAction("批注", Icons.Outlined.Comment, enabled, onAnnotation)
                        OfficeBarAction("自由绘制", Icons.Outlined.Draw, enabled, onDraw)
                        OfficeBarAction("分页符", Icons.Outlined.InsertPageBreak, enabled) { onCommand(".uno:InsertPagebreak") }
                        OfficeBarAction("更多插入", Icons.Outlined.MoreHoriz, enabled, onTools)
                    }
                    4, 5 -> listOf(0x25272B, 0x2979FF, 0xE94747, 0x39A76B, 0xFFC928).forEach { color ->
                        IconButton(onClick = {
                            val command = if (secondary == 4) "Color" else "CharBackColor"
                            onTypedCommand(".uno:$command", mapOf(command to DocumentOfficeArgument.IntegerNumber(color)))
                        }, enabled = enabled) { Icon(Icons.Outlined.FormatColorText, "颜色 ${color.toString(16)}", tint = Color(0xFF000000L or color.toLong())) }
                    }
                    6 -> listOf("标题 1" to "Heading 1", "标题 2" to "Heading 2", "标题 3" to "Heading 3", "正文" to "Standard").forEach { (label, style) ->
                        TextButton(onClick = { onTypedCommand(".uno:StyleApply", mapOf("Style" to DocumentOfficeArgument.Text(style), "FamilyName" to DocumentOfficeArgument.Text("ParagraphStyles"))) }, enabled = enabled) { Text(label) }
                    }
                }
                OfficeBarAction("收起", Icons.Outlined.ExpandMore, true) { secondary = 0 }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(Modifier.weight(1f), shape = RoundedCornerShape(30.dp), color = Color.White, shadowElevation = 5.dp) {
                Row(Modifier.height(barHeight), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.background(if (mobileLayout) DocumentOfficePanel else Color.Transparent, RoundedCornerShape(14.dp))
                            .semantics(mergeDescendants = true) {
                                selected = mobileLayout
                                stateDescription = if (layoutBusy) "正在等待原生版式确认" else if (mobileLayout) "手机流式布局" else "原始分页版式"
                            }) {
                            CompositionLocalProvider(LocalOfficeBarTint provides if (mobileLayout) DocumentOfficeBlue else Color(0xFF25272B)) {
                                OfficeBarAction(if (layoutBusy) "切换版式" else "适应屏幕", Icons.Outlined.FitScreen, enabled && !layoutBusy, onFit)
                            }
                        }
                        OfficeBarAction("格式", Icons.Outlined.TextFormat, enabled) { secondary = if (secondary == 1) 0 else 1 }
                        OfficeBarAction("段落", Icons.Outlined.FormatAlignLeft, enabled) { secondary = if (secondary == 2) 0 else 2 }
                        OfficeBarAction("图片", Icons.Outlined.Image, enabled, onImage)
                        OfficeBarAction("插入", Icons.Outlined.AddCircleOutline, enabled) { secondary = if (secondary == 3) 0 else 3 }
                        if (!keyboardVisible) {
                            OfficeBarAction("语音输入", Icons.Outlined.Mic, enabled) { onSpeech("语音输入") }
                            OfficeBarAction("思维导图", Icons.Outlined.AccountTree, enabled, onMindMap)
                            OfficeBarAction("扫描文本", Icons.Outlined.DocumentScanner, enabled, onOcr)
                            OfficeBarAction("语音记事", Icons.Outlined.Notes, enabled) { onSpeech("语音记事（转文字）") }
                        }
                    }
                    VerticalDivider(Modifier.height(28.dp), color = Color(0xFFE7E8EB))
                    OfficeBarAction("工具", Icons.Outlined.GridView, true, onTools)
                    OfficeBarAction(if (keyboardVisible) "收起键盘" else "键盘", if (keyboardVisible) Icons.Outlined.KeyboardHide else Icons.Outlined.Keyboard, enabled, onKeyboard)
                }
            }
            Surface(modifier = Modifier.size(barHeight), shape = CircleShape, color = Color.White, shadowElevation = 5.dp, onClick = onAi) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.AutoAwesome, "AI 助手", tint = Color(0xFF6077EB)) }
            }
        }
    }
    }
}

@Composable
internal fun OfficeBarAction(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    val labels = LocalOfficeBarLabels.current
    val tint = if (enabled) LocalOfficeBarTint.current else Color(0xFFB9BBC0)
    Column(Modifier.widthIn(min = if (labels) 52.dp else 44.dp).heightIn(min = if (labels) 56.dp else 44.dp).clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 8.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Icon(icon, label, Modifier.size(22.dp), tint = tint)
        if (labels) Text(label, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

internal enum class DocumentOfficeToolTab(val label: String) {
    PAPER("论文工具"), START("开始"), INSERT("插入"), VIEW("查看"), REVIEW("审阅"), DRAW("画笔")
}

@Composable
internal fun DocumentOfficeToolsDrawer(workspace: DocumentWorkspace, document: WorkspaceDocument,
    mode: DocumentViewerMode, navigation: DocumentCanvasNavigationSnapshot,
    onStats: () -> Unit, onOutline: () -> Unit, onPageJump: () -> Unit, onPrint: () -> Unit,
    onExport: () -> Unit, onEnterEdit: () -> Unit, onEnterRead: () -> Unit,
    onKeyboard: () -> Unit, onImage: () -> Unit, onExportInk: () -> Unit, onAnnotation: () -> Unit,
    onAi: (String) -> Unit, onNarrate: () -> Unit, onFind: () -> Unit, onSpeech: (String) -> Unit,
    onOcr: () -> Unit, onTable: () -> Unit, onDismiss: () -> Unit) {
    var tab by remember { mutableStateOf(DocumentOfficeToolTab.START) }
    var fieldPending by remember(document.id) { mutableStateOf(false) }
    val fieldPanelActive = remember(document.id) { java.util.concurrent.atomic.AtomicBoolean(true) }
    DisposableEffect(fieldPanelActive) { onDispose { fieldPanelActive.set(false) } }
    val editable = document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.EDIT && !workspace.busy && navigation.facts.ready
    fun insertField(command: String, keyboard: Boolean = false) {
        if (fieldPending || workspace.operationInProgress) return
        val generation = workspace.officeEngine?.state?.value?.generation ?: return
        fieldPending = true
        val admitted = workspace.executeOfficeCommand(command) { failure ->
            fieldPending = false
            if (fieldPanelActive.get() && failure == null && workspace.document?.id == document.id && workspace.officeEngine?.state?.value?.generation == generation) {
                onDismiss()
                if (keyboard) onKeyboard()
            }
        }
        if (!admitted) fieldPending = false
    }
    Column(Modifier.fillMaxWidth().background(DocumentOfficePanel).padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                DocumentOfficeToolTab.entries.forEach { item ->
                    Column(Modifier.clickable { tab = item }.padding(horizontal = 13.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(item.label, Modifier.padding(vertical = 12.dp), color = if (tab == item) Color(0xFF25272B) else Color(0xFF62656D),
                            fontWeight = if (tab == item) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.labelLarge)
                        Box(Modifier.width(22.dp).height(3.dp).background(if (tab == item) DocumentOfficeBlue else Color.Transparent, RoundedCornerShape(2.dp)))
                    }
                }
            }
            IconButton(onClick = { onDismiss(); onKeyboard() }, enabled = editable) { Icon(Icons.Outlined.Keyboard, "键盘", tint = DocumentOfficeBlue) }
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭工具") }
        }
        Column(Modifier.fillMaxWidth().heightIn(min = 250.dp, max = 460.dp).verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (document.kind == DocumentKind.DOCX && mode != DocumentViewerMode.EDIT && tab in setOf(DocumentOfficeToolTab.START, DocumentOfficeToolTab.INSERT, DocumentOfficeToolTab.REVIEW)) {
                TextButton(onClick = { onDismiss(); onEnterEdit() }) { Icon(Icons.Outlined.Edit, null); Text("进入编辑以修改正文") }
            }
            when (tab) {
                DocumentOfficeToolTab.PAPER -> {
                    OfficeToolCard("论文工具") {
                        listOf("格式体检" to "检查本文的论文格式、标题层级、术语和引用一致性。区分能够从正文核验的问题和需要版式现场核验的项目。",
                            "目录核查" to "核查本文的章节层次与目录结构，标明断层、重复和缺失，不猜测未给出的内容。",
                            "摘要生成" to "根据本文生成准确摘要、关键词与核心结论，标注依据，不添加原文没有的结论。",
                            "润色建议" to "给出本文的表达润色与重复表述修改建议，保留原意、事实、引文和术语，并逐项列出理由。",
                            "参考文献统计" to "统计本文中可见的引用与参考文献，核对引用对应关系。缺少参考文献正文时明确指出。"
                        ).forEach { (label, instruction) -> OfficeBarAction(label, Icons.Outlined.AutoAwesome) { onAi(instruction) } }
                    }
                    OfficeToolCard("文档检查") {
                        OfficeBarAction("字数统计", Icons.Outlined.Analytics, onClick = onStats)
                        OfficeBarAction("大纲", Icons.Outlined.List, onClick = onOutline)
                        OfficeBarAction("打印预览", Icons.Outlined.Print, !workspace.busy, onPrint)
                        OfficeBarAction("导出副本", Icons.Outlined.SaveAs, !workspace.busy, onExport)
                    }
                }
                DocumentOfficeToolTab.START -> {
                    DocumentOfficeCharacterTools(editable) { name, arguments -> workspace.executeOfficeCommand(name, arguments) }
                    OfficeToolCard("快捷格式") {
                        OfficeBarAction("增大字号", Icons.Outlined.TextIncrease, editable) { workspace.executeOfficeCommand(".uno:Grow") }
                        OfficeBarAction("减小字号", Icons.Outlined.TextDecrease, editable) { workspace.executeOfficeCommand(".uno:Shrink") }
                        OfficeBarAction("加粗", Icons.Outlined.FormatBold, editable) { workspace.executeOfficeCommand(".uno:Bold") }
                        OfficeBarAction("斜体", Icons.Outlined.FormatItalic, editable) { workspace.executeOfficeCommand(".uno:Italic") }
                        OfficeBarAction("下划线", Icons.Outlined.FormatUnderlined, editable) { workspace.executeOfficeCommand(".uno:Underline") }
                        OfficeBarAction("删除线", Icons.Outlined.FormatStrikethrough, editable) { workspace.executeOfficeCommand(".uno:Strikeout") }
                    }
                    OfficeToolCard("段落") {
                        listOf("左对齐" to "LeftPara", "居中" to "CenterPara", "右对齐" to "RightPara", "两端对齐" to "JustifyPara",
                            "项目符号" to "DefaultBullet", "编号" to "DefaultNumbering", "增加缩进" to "IncrementIndent", "减少缩进" to "DecrementIndent").forEach { (label, command) ->
                            OfficeBarAction(label, Icons.Outlined.FormatAlignLeft, editable) { workspace.executeOfficeCommand(".uno:$command") }
                        }
                    }
                    OfficeToolCard("行距") {
                        listOf("单倍" to "SpacePara1", "1.5 倍" to "SpacePara15", "双倍" to "SpacePara2").forEach { (label, command) ->
                            OfficeBarAction(label, Icons.Outlined.FormatLineSpacing, editable) { workspace.executeOfficeCommand(".uno:$command") }
                        }
                    }
                }
                DocumentOfficeToolTab.INSERT -> {
                    val fieldEnabled = editable && !fieldPending && !workspace.operationInProgress
                    OfficeToolCard("插入") {
                        OfficeBarAction("表格", Icons.Outlined.TableChart, editable, onTable)
                        OfficeBarAction("图片", Icons.Outlined.Image, editable, onImage)
                        OfficeBarAction("分页符", Icons.Outlined.InsertPageBreak, editable) { workspace.executeOfficeCommand(".uno:InsertPagebreak") }
                        OfficeBarAction("文字批注", Icons.Outlined.Comment, editable, onAnnotation)
                        OfficeBarAction("书签", Icons.Outlined.BookmarkAdd) { workspace.addBookmark() }
                        OfficeBarAction("扫描文本", Icons.Outlined.DocumentScanner, editable, onOcr)
                        OfficeBarAction("语音输入", Icons.Outlined.Mic, editable) { onSpeech("语音输入") }
                        OfficeBarAction("思维导图", Icons.Outlined.AccountTree) { onAi("根据本文生成有原文依据的分层提纲与 Mermaid 脑图，不添加未提供的信息。") }
                    }
                    OfficeToolCard("脚注与尾注") {
                        OfficeBarAction("脚注", Icons.Outlined.FormatQuote, fieldEnabled) { insertField(".uno:InsertFootnote", keyboard = true) }
                        OfficeBarAction("尾注", Icons.Outlined.Notes, fieldEnabled) { insertField(".uno:InsertEndnote", keyboard = true) }
                    }
                    Text("先将光标放在正文，再插入脚注或尾注；插入后可直接输入注释正文，点击文档正文可继续编辑。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF62656D))
                    OfficeToolCard("固定日期与时间") {
                        OfficeBarAction("日期", Icons.Outlined.Today, fieldEnabled) { insertField(".uno:InsertDateField") }
                        OfficeBarAction("时间", Icons.Outlined.Schedule, fieldEnabled) { insertField(".uno:InsertTimeField") }
                    }
                    OfficeToolCard("页码字段") {
                        val enabled = fieldEnabled && !workspace.officeFlowLayout && !workspace.officeLayoutBusy
                        OfficeBarAction("当前页码", Icons.Outlined.FormatListNumbered, enabled) { insertField(".uno:InsertPageNumberField") }
                        OfficeBarAction("总页数", Icons.Outlined.Numbers, enabled) { insertField(".uno:InsertPageCountField") }
                    }
                    Text(if (workspace.officeFlowLayout) "请先恢复原始版式，再插入页码字段。" else "页码字段插入当前光标处，随文档分页更新。",
                        style = MaterialTheme.typography.bodySmall, color = Color(0xFF62656D))
                }
                DocumentOfficeToolTab.VIEW -> {
                    OfficeToolCard("页面视图") {
                        OfficeBarAction("查找", Icons.Outlined.Search, document.kind != DocumentKind.PDF, onFind)
                        if (document.kind == DocumentKind.DOCX) {
                            OfficeBarAction(if (workspace.officeFlowLayout) "原始版式" else "手机流式", Icons.Outlined.FitScreen,
                                (workspace.officeFlowLayout || navigation.facts.ready) && !workspace.officeLayoutBusy && !workspace.busy) {
                                workspace.requestOfficeMobileLayout(!workspace.officeFlowLayout)
                            }
                        } else OfficeBarAction("适应屏幕", Icons.Outlined.FitScreen, navigation.facts.ready) { navigation.invoke(DocumentNavigationAction.FIT) }
                        OfficeBarAction("缩小", Icons.Outlined.ZoomOut, navigation.facts.ready) { navigation.invoke(DocumentNavigationAction.ZOOM_OUT) }
                        OfficeBarAction("放大", Icons.Outlined.ZoomIn, navigation.facts.ready) { navigation.invoke(DocumentNavigationAction.ZOOM_IN) }
                        OfficeBarAction("跳页", Icons.Outlined.MyLocation, navigation.facts.ready, onPageJump)
                        OfficeBarAction("大纲", Icons.Outlined.List, onClick = onOutline)
                        if (document.kind.office) OfficeBarAction("阅读模式", Icons.Outlined.ChromeReaderMode, onClick = onEnterRead)
                    }
                    Surface(shape = RoundedCornerShape(14.dp), color = Color.White) {
                        Column(Modifier.padding(horizontal = 14.dp)) {
                            OfficeToolSwitch("护眼模式", navigation.eyeCareFilter) { navigation.toggleEyeCareFilter() }
                            OfficeToolSwitch("屏幕常亮", workspace.editorPreferences.keepScreenOn) {
                                workspace.updateEditorPreferences(workspace.editorPreferences.copy(keepScreenOn = it))
                            }
                            if (document.kind == DocumentKind.XLSX) OfficeToolSwitch("显示行列标题", navigation.showHeaders) { navigation.toggleHeaders() }
                        }
                    }
                }
                DocumentOfficeToolTab.REVIEW -> {
                    OfficeToolCard("审阅") {
                        OfficeBarAction("繁简转换", Icons.Outlined.Translate) { onAi("将所选正文转换为简体中文，保留数字、专有名词、引用和结构；同时说明不确定的词语。") }
                        OfficeBarAction("全文翻译", Icons.Outlined.Language) { onAi("将所选正文翻译为英文，保留标题、段落和引用，说明专业术语的译法。") }
                        OfficeBarAction("字数统计", Icons.Outlined.Analytics, onClick = onStats)
                        OfficeBarAction("AI 朗读", Icons.Outlined.RecordVoiceOver, onClick = onNarrate)
                        OfficeBarAction("文档校对", Icons.Outlined.Spellcheck) { onAi("校对本文的错别字、语法、标点和前后不一致处，逐项给出原文、建议和理由，不直接覆盖正文。") }
                        OfficeBarAction("插入批注", Icons.Outlined.Comment, editable, onAnnotation)
                    }
                    OfficeToolCard("校阅与选择") {
                        OfficeBarAction("全选", Icons.Outlined.SelectAll, editable) { workspace.executeOfficeCommand(".uno:SelectAll") }
                        OfficeBarAction("选区起点", Icons.Outlined.FirstPage, navigation.canSelectText) { navigation.selectTextMode(DocumentOfficeSelectionEdge.START); onDismiss() }
                        OfficeBarAction("选区终点", Icons.Outlined.LastPage, navigation.canSelectText) { navigation.selectTextMode(DocumentOfficeSelectionEdge.END); onDismiss() }
                        OfficeBarAction("字数统计", Icons.Outlined.Analytics, onClick = onStats)
                    }
                }
                DocumentOfficeToolTab.DRAW -> {
                    if (document.kind == DocumentKind.XLSX) Text("表格使用连续单元格网格。页坐标画笔适用于 Word、演示和 PDF 页面。",
                        color = Color(0xFF62656D), style = MaterialTheme.typography.bodyMedium)
                    else {
                        val prefs = workspace.inkPreferences
                        Surface(shape = RoundedCornerShape(14.dp), color = Color.White) {
                            Column(Modifier.padding(horizontal = 14.dp)) {
                                OfficeToolSwitch("启用画笔", prefs.enabled) {
                                    workspace.updateInkPreferences(prefs.copy(enabled = it)); if (it && workspace.inkPreferences.enabled) onDismiss()
                                }
                                OfficeToolSwitch("手指书写", prefs.finger) { workspace.updateInkPreferences(prefs.copy(finger = it)) }
                            }
                        }
                        OfficeToolCard("画笔") {
                            listOf(Triple("钢笔", Icons.Outlined.Edit, DocumentInkTool.PEN), Triple("荧光笔", Icons.Outlined.Highlight, DocumentInkTool.HIGHLIGHTER),
                                Triple("橡皮擦", Icons.Outlined.AutoFixNormal, DocumentInkTool.ERASER)).forEach { (label, icon, tool) ->
                                OfficeBarAction(if (prefs.tool == tool) "$label ✓" else label, icon) { workspace.updateInkPreferences(prefs.copy(tool = tool, enabled = true)); if (workspace.inkPreferences.enabled) onDismiss() }
                            }
                            OfficeBarAction("撤销", Icons.Outlined.Undo) { workspace.undoInk() }
                            OfficeBarAction("重做", Icons.Outlined.Redo) { workspace.redoInk() }
                            OfficeBarAction("清除批注", Icons.Outlined.DeleteOutline) { workspace.clearInk() }
                        }
                        Surface(shape = RoundedCornerShape(14.dp), color = Color.White) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    listOf(0xFF25272B, 0xFF2979FF, 0xFFE94747, 0xFF39A76B, 0xFFFFC928).forEach { color ->
                                        Box(Modifier.size(36.dp).background(Color(color), CircleShape).clickable { workspace.updateInkPreferences(prefs.copy(color = color.toInt())) }, contentAlignment = Alignment.Center) {
                                            if (prefs.color == color.toInt()) Icon(Icons.Outlined.Check, "已选颜色", tint = Color.White, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }
                                Text("笔宽 ${(prefs.width * 600).toInt()} · ${workspace.inkState.strokes.size} 笔", style = MaterialTheme.typography.bodySmall)
                                Slider(value = prefs.width, onValueChange = { workspace.updateInkPreferences(prefs.copy(width = it)) }, valueRange = .001f..0.02f)
                            }
                        }
                        Button(onClick = onExportInk, enabled = workspace.inkState.strokes.isNotEmpty() && !workspace.busy, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.PictureAsPdf, null); Spacer(Modifier.width(8.dp)); Text("导出带批注 PDF（页面图像）")
                        }
                        if (workspace.inkSaveFailed) TextButton(onClick = workspace::persistDocumentInk) { Text("重试保存批注") }
                        Text("批注自动保存在原始快照的页坐标中。为避免版式变化错位，有批注时需先导出或清除，再编辑正文。PDF 画笔开启时，关闭手指书写可用手指滚动。",
                            color = Color(0xFF777B84), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfficeToolCard(title: String, content: @Composable FlowRowScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = Color.White) {
        Column(Modifier.padding(10.dp)) {
            Text(title, Modifier.padding(start = 6.dp, bottom = 6.dp), color = Color(0xFF777B84), style = MaterialTheme.typography.labelMedium)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)
        }
    }
}

@Composable
private fun OfficeToolSwitch(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Color(0xFF25272B), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChecked, colors = SwitchDefaults.colors(checkedTrackColor = DocumentOfficeBlue))
    }
}
