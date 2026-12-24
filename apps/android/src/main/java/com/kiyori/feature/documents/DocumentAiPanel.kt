package com.kiyori.feature.documents

import android.content.ClipData
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.chat.webview.workspace.editor.EditorInteractionState
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSheetHeader
import com.kiyori.ui.components.KiyoriStatusChip
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.launch

@Composable
internal fun DocumentAiPanel(workspace: DocumentWorkspace, sectionText: String, selection: EditorInteractionState,
    onClose: () -> Unit, modifier: Modifier = Modifier, novelReading: Boolean = false,
    readingChapter: DocumentAiChapter? = null, readingAnchor: Pair<Int, Int>? = null,
    officeActivePart: Int = 0, initialInstruction: String = "") {
    val document = workspace.document ?: return
    val isOffice = document.kind.office
    LaunchedEffect(document.id, isOffice) { if (isOffice) workspace.prepareOfficeIndex() }
    val officeIndex = workspace.officeIndex
    var instruction by remember(document.id, initialInstruction) { mutableStateOf(initialInstruction) }
    var revise by remember(document.id) { mutableStateOf(false) }
    var rangeKind by remember(document.id) {
        mutableStateOf(
            when {
                isOffice && document.kind == DocumentKind.XLSX -> "当前工作表"
                isOffice && document.kind == DocumentKind.PPTX -> "当前页"
                isOffice -> "全文"
                novelReading -> "当前选段"
                selection.selectionCharacters > 0 -> "选区"
                else -> "章节"
            },
        )
    }
    var scopePreview by remember { mutableStateOf(false) }
    var previewPage by remember { mutableIntStateOf(0) }
    var copied by remember(workspace.answer) { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    var selectingExcerpt by remember { mutableStateOf(false) }
    var novelSelection by remember(sectionText) { mutableStateOf<DocumentMatch?>(null) }
    val excerpt = remember(sectionText, readingAnchor) { documentNovelExcerpt(sectionText, readingAnchor?.second ?: 0) }
    val range = if (rangeKind != "选区") null else if (novelReading) novelSelection else
        if (selection.selectionStart < selection.selectionEnd && selection.selectionEnd <= document.text.length)
            DocumentMatch(selection.selectionStart, selection.selectionEnd) else null
    val text = when {
        isOffice -> officeIndex?.aiContextFor(officeActivePart, rangeKind).orEmpty()
        document.kind == DocumentKind.PDF -> document.content.sections.firstOrNull()?.text.orEmpty()
        novelReading && rangeKind == "本章" -> readingChapter?.text.orEmpty()
        novelReading && rangeKind == "当前选段" -> excerpt?.let { sectionText.substring(it.start, it.end) }.orEmpty()
        novelReading && rangeKind == "选区" -> range?.let { sectionText.substring(it.start, it.end) }.orEmpty()
        rangeKind == "选区" -> range?.let { document.text.substring(it.start, it.end) }.orEmpty()
        revise || rangeKind == "全文" -> document.text
        else -> sectionText
    }
    val actualScope = when {
        isOffice && document.kind == DocumentKind.XLSX && rangeKind == "当前工作表" ->
            officeIndex?.sheets?.getOrNull(officeActivePart)?.name ?: "当前工作表"
        isOffice && document.kind == DocumentKind.PPTX && rangeKind == "当前页" -> "第 ${officeActivePart + 1} 页幻灯片"
        isOffice -> "全文"
        document.kind == DocumentKind.PDF -> "第 ${document.section + 1} 页"
        revise && rangeKind != "选区" -> "全文"
        else -> rangeKind
    }.let { if (isOffice && officeIndex?.truncated == true) "$it（已提取部分）" else it }
    val previewRanges = remember(text) { documentReadingTextRanges(text) }
    LaunchedEffect(text, actualScope) { previewPage = 0 }
    val mist = kiyoriMistBackdropColors()
    Column(modifier.fillMaxWidth().imePadding()) {
        KiyoriSheetHeader(
            title = when {
                isOffice -> "${document.kind.label} AI 助手"
                novelReading -> "阅读 AI 助手"
                else -> "文档 AI"
            },
            onClose = onClose,
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(if (novelReading) 8.dp else 12.dp)) {
            Text(
                when {
                    document.kind == DocumentKind.XLSX -> "分析表格数据、公式含义与关键指标；点击发送前可核对引用范围。"
                    document.kind == DocumentKind.PPTX -> "提炼演示核心结论、起草演讲逐字稿或优化表达。"
                    document.kind == DocumentKind.DOCX -> "总结文档要点、提炼大纲、润色纠错或翻译内容。"
                    novelReading -> "理解当前选段、梳理人物和情节；发送前可以核对引用的原文。"
                    else -> "围绕当前内容提问，或生成可审阅的修改建议。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (document.editable && !novelReading) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KiyoriCapsuleChip("问答", selected = !revise, onClick = { revise = false }, enabled = !workspace.aiBusy, compact = true)
                KiyoriCapsuleChip("修改建议", selected = revise, onClick = { revise = true }, enabled = !workspace.aiBusy, compact = true)
            }
            if (isOffice) {
                val officeScopes = when (document.kind) {
                    DocumentKind.XLSX -> listOf("当前工作表", "全文")
                    DocumentKind.PPTX -> listOf("当前页", "全文")
                    else -> listOf("全文")
                }
                if (officeScopes.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(officeScopes) { value ->
                            KiyoriCapsuleChip(value, selected = rangeKind == value, onClick = { rangeKind = value }, enabled = !workspace.aiBusy, compact = true)
                        }
                    }
                }
                if (workspace.officeIndexLoading && officeIndex == null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("正在提取办公文档文本…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                workspace.officeIndexError?.let {
                    KiyoriInlineNotice(title = "提取办公文档文本失败", message = it, icon = Icons.Outlined.ErrorOutline, tone = KiyoriSemanticTone.RED)
                }
                if (officeIndex?.truncated == true) {
                    KiyoriInlineNotice(title = "内容已按上限截断", message = DOCUMENT_OFFICE_TRUNCATION_NOTICE, icon = Icons.Outlined.Info, tone = KiyoriSemanticTone.ORANGE)
                }
            } else if (novelReading) {
                Text(readingChapter?.title ?: "正在读取当前章节…", style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("本章", "当前选段", "选区")) { value ->
                        KiyoriCapsuleChip(
                            label = value,
                            selected = rangeKind == value,
                            onClick = { rangeKind = value },
                            enabled = !workspace.aiBusy && (value != "选区" || novelSelection != null),
                            compact = true,
                        )
                    }
                }
                if (rangeKind == "本章" && readingChapter?.text == null && readingChapter != null)
                    Text("本章 ${readingChapter.characters} 字符，超过单次 $DOCUMENT_AI_LIMIT 字符上限。可选择当前位置附近的内容。",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (rangeKind == "当前选段") Text("已按阅读位置选中一段原文，可查看发送内容，或自行调整选区。", style = MaterialTheme.typography.bodySmall)
                TextButton(enabled = !workspace.aiBusy && sectionText.isNotBlank(), onClick = { selectingExcerpt = true }) { Text("选择附近原文") }
            } else if (document.hasTextBuffer) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(if (revise) listOf("选区", "全文") else listOf("章节", "选区", "全文")) { value ->
                    KiyoriCapsuleChip(
                        label = value,
                        selected = actualScope == value,
                        onClick = { rangeKind = value },
                        enabled = !workspace.aiBusy && (value != "选区" || selection.selectionCharacters > 0),
                        compact = true,
                    )
                }
            }
            KiyoriGlassCard(cornerRadius = 16.dp, contentPadding = PaddingValues(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("将发送：$actualScope", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    KiyoriStatusChip("${text.length} 字符", tone = if (text.length > DOCUMENT_AI_LIMIT) KiyoriSemanticTone.RED else KiyoriSemanticTone.BLUE)
                }
                Spacer(Modifier.height(4.dp))
                Text("使用当前对话模型，点击发送才会提供内容。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { scopePreview = !scopePreview }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                    Text(if (scopePreview) "收起范围" else "查看发送内容")
                }
                if (scopePreview) {
                    val pages = previewRanges.size
                    val page = previewPage.coerceIn(0, pages - 1)
                    val preview = previewRanges[page]
                    SelectionContainer { Text(text.substring(preview.start, preview.end), style = MaterialTheme.typography.bodySmall) }
                    if (pages > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = page > 0, onClick = { previewPage = page - 1 }) { Text("上一段") }
                        Text("${page + 1}/$pages", Modifier.weight(1f), style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium))
                        TextButton(enabled = page < pages - 1, onClick = { previewPage = page + 1 }) { Text("下一段") }
                    }
                }
            }
            if (text.length > DOCUMENT_AI_LIMIT) Text("超过 $DOCUMENT_AI_LIMIT 字符，请切换到更小的范围（如当前工作表/当前页）。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (rangeKind == "选区" && range == null) Text(if (novelReading) "请先从当前片段选择原文。" else "先返回编辑区选择文字，再打开 AI。", style = MaterialTheme.typography.bodySmall)
            KiyoriOutlinedTextField(instruction, { instruction = it }, Modifier.fillMaxWidth(), label = { Text(if (revise) "描述希望如何修改" else "输入问题") },
                minLines = if (novelReading) 2 else 3, maxLines = 6, enabled = !workspace.aiBusy)
            val suggestions = when {
                document.kind == DocumentKind.DOCX -> listOf("总结核心要点", "提炼文档目录大纲", "检查错别字与语句问题", "翻译为英文")
                document.kind == DocumentKind.XLSX -> listOf("分析表格核心数据与趋势", "解释关键公式与指标", "查找异常或缺失项", "生成汇报摘要")
                document.kind == DocumentKind.PPTX -> listOf("概括整份演示核心结论", "为当前页写演讲逐字稿", "优化标题与精简表达", "提炼常见 Q&A")
                novelReading -> listOf("概括所选内容，不猜测后续情节", "梳理人物关系并引用依据", "解释难懂的句子", "整理时间线", "提出三个阅读问题")
                revise -> listOf("润色表达", "修正错误", "补充注释")
                else -> listOf("总结要点", "解释内容", "检查问题")
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(suggestions) { value ->
                KiyoriCapsuleChip(value, selected = instruction == value, onClick = { instruction = value }, enabled = !workspace.aiBusy, compact = true)
            } }
            if (workspace.busy || workspace.aiBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            workspace.error?.let {
                KiyoriInlineNotice(title = "请求未完成", message = it, icon = Icons.Outlined.ErrorOutline, tone = KiyoriSemanticTone.RED)
            }
            workspace.answer?.let { answer ->
                Text("上次回答", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                workspace.aiSource?.let { source ->
                    KiyoriGlassCard(cornerRadius = 14.dp, contentPadding = PaddingValues(12.dp)) {
                        Text("${source.book} · ${source.chapter}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text("${source.scope} · ${source.characters} 字符", style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodySmall), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("问题：${source.instruction}", style = MaterialTheme.typography.bodySmall)
                        if (source.revision != document.revision || readingAnchor?.first?.let { it != source.section } == true)
                            Text("来源与当前阅读位置或修订不同。", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                }
                SelectionContainer { Text(answer, style = MaterialTheme.typography.bodyMedium) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ coroutineScope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("AI 回答", answer))); copied = true
                    } }) { Text(if (copied) "已复制" else "复制回答") }
                    TextButton({ workspace.aiSource?.let { instruction = it.instruction } }) { Text("复用问题") }
                }
            }
            workspace.proposal?.let { proposal ->
                Text("审阅修改", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("原文 ${proposal.original.length} 字符 → 建议 ${proposal.replacement.length} 字符", style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodySmall), color = MaterialTheme.colorScheme.onSurfaceVariant)
                KiyoriGlassCard(cornerRadius = 16.dp, contentPadding = PaddingValues(14.dp)) {
                    Text("原文", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                    SelectionContainer { Text(proposal.original, style = MaterialTheme.typography.bodySmall) }
                    HorizontalDivider(Modifier.padding(vertical = 10.dp), thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                    Text("建议", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    SelectionContainer { Text(proposal.replacement, style = MaterialTheme.typography.bodySmall) }
                }
                val stale = proposal.identity != document.id || proposal.revision != document.revision
                val unchanged = proposal.original == proposal.replacement
                Text(
                    when {
                        stale -> "文档已修改。可复制上方建议，或根据当前内容重新生成。"
                        unchanged -> "建议与原文相同，无需应用。"
                        else -> "接受后仍需保存副本，修改可以撤销。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (stale) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KiyoriPrimaryButton("接受修改", onClick = workspace::applyProposal, enabled = !workspace.busy && !stale && !unchanged)
                    OutlinedButton(onClick = workspace::rejectProposal, shape = KiyoriUiShapes.control, modifier = Modifier.heightIn(min = 48.dp)) { Text("放弃") }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Surface(color = mist.chromeFill, tonalElevation = 0.dp) {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.End) {
                    if (workspace.aiBusy) OutlinedButton(onClick = workspace::cancelAi, shape = KiyoriUiShapes.control, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消请求") }
                    else KiyoriPrimaryButton(
                        text = "发送",
                        icon = Icons.AutoMirrored.Outlined.Send,
                        onClick = { workspace.askAi(instruction, revise, text, if (rangeKind == "选区" && !novelReading) range else null,
                            DocumentAiSource(document.id, document.revision, document.name,
                                if (isOffice) actualScope else readingChapter?.title ?: document.content.sections.getOrNull(document.section)?.title.orEmpty(),
                                actualScope,
                                if (isOffice) officeActivePart else readingAnchor?.first ?: document.section,
                                range?.start ?: excerpt?.start?.takeIf { novelReading && rangeKind == "当前选段" }
                                    ?: readingAnchor?.second ?: 0, text.length, instruction)) },
                        enabled = !workspace.busy && instruction.isNotBlank() && text.isNotBlank() && text.length <= DOCUMENT_AI_LIMIT,
                    )
                }
            }
        }
    }
    if (selectingExcerpt) {
        var field by remember(sectionText) { mutableStateOf(TextFieldValue(sectionText,
            (novelSelection ?: excerpt)?.let { TextRange(it.start, it.end) } ?: TextRange.Zero)) }
        KiyoriAlertDialog(onDismissRequest = { selectingExcerpt = false }, title = { Text("选择发送原文") }, text = {
            DocumentReaderDialogStyle(workspace)
            Column {
                Text("长按并拖动选区手柄；只发送选中的原文。", style = MaterialTheme.typography.bodySmall)
                KiyoriOutlinedTextField(field, { field = it }, readOnly = true, minLines = 6, maxLines = 12,
                    modifier = Modifier.fillMaxWidth())
                Text("已选 ${field.selection.max - field.selection.min} 字符", style = MaterialTheme.typography.labelMedium)
            }
        }, confirmButton = { TextButton(enabled = !field.selection.collapsed, onClick = {
            novelSelection = DocumentMatch(field.selection.min, field.selection.max)
            rangeKind = "选区"; selectingExcerpt = false
        }) { Text("使用选区") } }, dismissButton = { TextButton({ selectingExcerpt = false }) { Text("取消") } })
    }
}
