package com.ai.assistance.operit.ui.features.documents

import com.ai.assistance.operit.ui.components.kiyoriIconColor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.EditorInteractionState

@Composable
internal fun DocumentAiPanel(workspace: DocumentWorkspace, sectionText: String, selection: EditorInteractionState,
    onClose: () -> Unit, modifier: Modifier = Modifier, novelReading: Boolean = false,
    readingChapter: DocumentAiChapter? = null) {
    val document = workspace.document ?: return
    var instruction by remember(document.id) { mutableStateOf("") }
    var revise by remember(document.id) { mutableStateOf(false) }
    var rangeKind by remember(document.id) { mutableStateOf(if (novelReading) "当前内容" else if (selection.selectionCharacters > 0) "选区" else "章节") }
    var scopePreview by remember { mutableStateOf(false) }
    val range = if (rangeKind == "选区" && selection.selectionStart < selection.selectionEnd && selection.selectionEnd <= document.text.length)
        DocumentMatch(selection.selectionStart, selection.selectionEnd) else null
    val text = when {
        document.kind == DocumentKind.PDF -> document.content.sections.firstOrNull()?.text.orEmpty()
        novelReading && rangeKind == "本章" -> readingChapter?.text.orEmpty()
        rangeKind == "选区" -> range?.let { document.text.substring(it.start, it.end) }.orEmpty()
        revise || rangeKind == "全文" -> document.text
        else -> sectionText
    }
    val actualScope = if (document.kind == DocumentKind.PDF) "第 ${document.section + 1} 页" else if (revise && rangeKind != "选区") "全文" else rangeKind
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AutoAwesome, null, tint = kiyoriIconColor(Icons.Outlined.AutoAwesome))
            Text("文档 AI", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
            DocumentIconButton("关闭 AI 面板", Icons.Outlined.Close, onClick = onClose)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("围绕当前内容提问，或生成可审阅的修改建议。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (document.editable && !novelReading) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!revise, { revise = false }, label = { Text("问答") }, enabled = !workspace.aiBusy)
                FilterChip(revise, { revise = true }, label = { Text("修改建议") }, enabled = !workspace.aiBusy)
            }
            if (novelReading) {
                Text(readingChapter?.title ?: "正在读取当前章节…", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("本章", "当前内容").forEach { value ->
                        FilterChip(rangeKind == value, { rangeKind = value }, label = { Text(value) }, enabled = !workspace.aiBusy)
                    }
                }
                if (rangeKind == "本章" && readingChapter?.text == null && readingChapter != null)
                    Text("本章 ${readingChapter.characters} 字符，超过单次 $DOCUMENT_AI_LIMIT 字符上限。可选择当前位置附近的内容。",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (rangeKind == "当前内容") Text("发送当前阅读位置所在的一段内容，可在下方核对完整范围。", style = MaterialTheme.typography.bodySmall)
            } else if (document.hasTextBuffer) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(if (revise) listOf("选区", "全文") else listOf("章节", "选区", "全文")) { value ->
                    FilterChip(actualScope == value, { rangeKind = value }, label = { Text(value) }, enabled = !workspace.aiBusy && (value != "选区" || selection.selectionCharacters > 0))
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("将发送：$actualScope · ${text.length} 字符", style = MaterialTheme.typography.labelLarge)
                    Text("使用当前对话模型，点击发送才会提供内容。", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { scopePreview = !scopePreview }) { Text(if (scopePreview) "收起范围" else "查看发送内容") }
                    if (scopePreview) SelectionContainer { Text(text.take(2000) + if (text.length > 2000) "\n…界面仅预览前 2000 字符，发送范围如上。" else "", style = MaterialTheme.typography.bodySmall) }
                }
            }
            if (text.length > DOCUMENT_AI_LIMIT) Text("超过 $DOCUMENT_AI_LIMIT 字符，请使用较短选区或章节。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (rangeKind == "选区" && range == null) Text("先返回编辑区选择文字，再打开 AI。", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(instruction, { instruction = it }, Modifier.fillMaxWidth(), label = { Text(if (revise) "描述希望如何修改" else "输入问题") },
                minLines = 3, maxLines = 6, enabled = !workspace.aiBusy)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(if (novelReading) listOf("概括本段情节", "梳理人物关系", "解释难懂的句子") else if (revise) listOf("润色表达", "修正错误", "补充注释") else listOf("总结要点", "解释内容", "检查问题")) { value ->
                SuggestionChip(onClick = { instruction = value }, label = { Text(value) }, enabled = !workspace.aiBusy)
            } }
            if (workspace.busy || workspace.aiBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            workspace.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            workspace.answer?.let { answer ->
                Text("回答", style = MaterialTheme.typography.titleSmall)
                SelectionContainer { Text(answer, style = MaterialTheme.typography.bodyMedium) }
            }
            workspace.proposal?.let { proposal ->
                Text("审阅修改", style = MaterialTheme.typography.titleMedium)
                Text("原文 ${proposal.original.length} 字符 → 建议 ${proposal.replacement.length} 字符", style = MaterialTheme.typography.bodySmall)
                OutlinedCard { Column(Modifier.padding(12.dp)) {
                    Text("原文", fontWeight = FontWeight.SemiBold)
                    SelectionContainer { Text(proposal.original, style = MaterialTheme.typography.bodySmall) }
                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    Text("建议", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    SelectionContainer { Text(proposal.replacement, style = MaterialTheme.typography.bodySmall) }
                } }
                Text("接受后仍需保存副本。文档版本变化会拒绝应用，修改可以撤销。", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = workspace::applyProposal, enabled = !workspace.busy) { Text("接受修改") }
                    OutlinedButton(onClick = workspace::rejectProposal) { Text("放弃") }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Surface(shadowElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
                if (workspace.aiBusy) OutlinedButton(onClick = workspace::cancelAi) { Text("取消请求") }
                else Button(onClick = { workspace.askAi(instruction, revise, text, if (rangeKind == "选区") range else null) },
                    enabled = !workspace.busy && instruction.isNotBlank() && text.isNotBlank() && text.length <= DOCUMENT_AI_LIMIT) {
                    Icon(Icons.Outlined.Send, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("发送")
                }
            }
        }
    }
}
