package com.kiyori.feature.toolbox.screens.questionbank.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.toolbox.screens.questionbank.AiCitation
import com.kiyori.feature.toolbox.screens.questionbank.AiConversationRecord
import com.kiyori.feature.toolbox.screens.questionbank.PracticeMode
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriTextInputDialog
import com.kiyori.ui.components.KiyoriTopBarIconButton

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun QuestionBankAiTab(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    pendingPrompt: String?,
    onConsumedPendingPrompt: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var showConvSheet by remember { mutableStateOf(false) }
    var renamingConv by remember { mutableStateOf<AiConversationRecord?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(pendingPrompt) {
        if (!pendingPrompt.isNullOrBlank()) {
            input = pendingPrompt
            onConsumedPendingPrompt()
        }
    }

    LaunchedEffect(state.activeAiMessages.size, state.aiStreamingText.length) {
        val total = state.activeAiMessages.size + if (state.aiStreaming) 1 else 0
        if (total > 0) listState.animateScrollToItem((total - 1).coerceAtLeast(0))
    }

    val activeTitle = state.aiConversations.firstOrNull { it.conversationId == state.activeAiConversationId }?.title ?: "AI 助教"

    Column(Modifier.fillMaxSize().background(kiyoriSurfaceColors().groupedPage).imePadding()) {
        QbTopBar(
            title = activeTitle,
            subtitle = if (state.aiRagEnabled) "题库检索增强 (RAG) 已开启" else "普通对话模式",
            onBack = onBack,
            actions = {
                KiyoriTopBarIconButton(onClick = { workspace.toggleAiRag() }) {
                    Icon(
                        Icons.AutoMirrored.Outlined.LibraryBooks,
                        contentDescription = "切换题库检索增强",
                        tint = if (state.aiRagEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                KiyoriTopBarIconButton(onClick = { showConvSheet = true }) {
                    Icon(Icons.Outlined.Forum, contentDescription = "会话列表")
                }
                KiyoriTopBarIconButton(onClick = { workspace.createNewAiConversation() }) {
                    Icon(Icons.Outlined.Add, contentDescription = "新对话")
                }
            },
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.activeAiMessages.isEmpty() && !state.aiStreaming) {
                item(key = "ai-welcome") {
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                                Text("题库增强 AI 助教", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                "直接复用 Kiyori 当前 AI 模型，无需额外配置密钥。开启 RAG 时自动检索本地题库最多 6 条相关原题作为依据，支持 Markdown 表格横向滚动、代码块与 LaTeX 公式渲染，并附可点击跳转的来源引用卡片。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "总结动作电位去极化与复极化的离子机制",
                                    "对比心肌梗死不同导联对应的梗死部位",
                                    "帮我梳理今天错题涉及的高频考点",
                                    "给我出 3 道高难度选择题并附解析",
                                ).forEach { suggestion ->
                                    Surface(
                                        onClick = {
                                            workspace.sendAiMessage(suggestion) { restored -> input = restored }
                                        },
                                        shape = KiyoriUiShapes.control,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                    ) {
                                        Text(
                                            suggestion,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            items(state.activeAiMessages, key = { it.messageId }) { msg ->
                val isUser = msg.role == "user"
                val isLastAssistant = !isUser && state.activeAiMessages.lastOrNull()?.messageId == msg.messageId
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = if (isUser) null else BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (isUser) "你" else "Kiyori 助教",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                            )
                            if (!isUser) {
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    IconButton(
                                        onClick = { context.copyPlainTextToClipboard("AI 回答", msg.content) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Outlined.ContentCopy, contentDescription = "复制 Markdown", modifier = Modifier.size(16.dp))
                                    }
                                    if (isLastAssistant && !state.aiStreaming) {
                                        IconButton(
                                            onClick = { workspace.regenerateLastAiAnswer() },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "原位重新生成", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }

                        if (isUser) {
                            Text(msg.content, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        } else {
                            MarkdownTextComposable(
                                text = msg.content,
                                textColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        if (msg.citations.isNotEmpty()) {
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Text("题库来源引用 (${msg.citations.size})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                msg.citations.take(6).forEachIndexed { idx, cite ->
                                    CitationCard(idx + 1, cite) {
                                        if (cite.occurrenceId > 0L) {
                                            workspace.openSingleQuestionStudy(cite.occurrenceId, "AI 引用原题", PracticeMode.MEMORIZE)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.aiStreaming) {
                item(key = "ai-streaming-bubble") {
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Kiyori 助教正在生成…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            if (state.aiStreamingText.isNotEmpty()) {
                                MarkdownTextComposable(
                                    text = state.aiStreamingText,
                                    textColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 底部输入栏
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KiyoriOutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text(if (state.aiRagEnabled) "输入问题，自动结合题库检索作答…" else "输入问题…") },
                        modifier = Modifier.weight(1f),
                        maxLines = 4,
                    )
                    if (state.aiStreaming) {
                        FilledTonalButton(
                            onClick = { workspace.stopAiStreaming() },
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = "停止")
                        }
                    } else {
                        Button(
                            onClick = {
                                val text = input.trim()
                                if (text.isNotEmpty()) {
                                    input = ""
                                    workspace.sendAiMessage(text) { restored -> input = restored }
                                }
                            },
                            enabled = input.isNotBlank(),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "发送")
                        }
                    }
                }
            }
        }
    }

    if (showConvSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showConvSheet = false },
            sheetState = sheetState,
            shape = KiyoriUiShapes.sheet,
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("AI 对话历史 (${state.aiConversations.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    TextButton(onClick = {
                        showConvSheet = false
                        workspace.createNewAiConversation()
                    }) {
                        Text("新建对话")
                    }
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(state.aiConversations, key = { it.conversationId }) { conv ->
                        val active = conv.conversationId == state.activeAiConversationId
                        Surface(
                            onClick = {
                                workspace.selectAiConversation(conv.conversationId)
                                showConvSheet = false
                            },
                            shape = KiyoriUiShapes.control,
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(conv.title, style = MaterialTheme.typography.bodyMedium, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${conv.messageCount} 条消息", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { renamingConv = conv }) {
                                    Icon(Icons.Outlined.Edit, contentDescription = "重命名", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { workspace.deleteAiConversation(conv.conversationId) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renamingConv?.let { conv ->
        KiyoriTextInputDialog(
            title = "重命名对话",
            initialValue = conv.title,
            label = "对话标题",
            onConfirm = { newTitle ->
                workspace.renameAiConversation(conv.conversationId, newTitle)
                renamingConv = null
            },
            onDismiss = { renamingConv = null },
            validate = { if (it.isBlank()) "标题不能为空" else null },
        )
    }
}

@Composable
private fun CitationCard(index: Int, citation: AiCitation, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "[$index] ${citation.typeLabel} · ${citation.stemPreview}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (citation.displayPath.isNotBlank()) {
                Text(
                    text = citation.displayPath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
