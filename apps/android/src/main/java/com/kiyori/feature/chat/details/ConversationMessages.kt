package com.kiyori.feature.chat.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriStateMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AuditConversation(
    messages: List<ChatMessage>,
    isGenerating: Boolean,
    onEditMessage: suspend (original: ChatMessage, content: String) -> Boolean,
    systemBackEnabled: Boolean,
    showLatest: Boolean,
    latestShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var speaker by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    var expandedMessageKeys by remember { mutableStateOf(emptySet<String>()) }
    var editingMessage by rememberSaveable { mutableStateOf<ChatMessage?>(null) }
    var editingText by rememberSaveable { mutableStateOf("") }
    var discardMessage by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    fun closeMessage() {
        if (isSaving) return
        if (editingMessage?.content != editingText) discardMessage = true else {
            editingMessage = null
            editingText = ""
        }
    }
    var saveFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val visibleMessages =
        remember(messages) {
            messages.filter { message -> message.sender == "user" || message.sender == "ai" }
        }
    val normalized = query.trim()
    val bySpeaker = remember(visibleMessages, speaker) {
        if (speaker.isEmpty()) visibleMessages else visibleMessages.filter { it.sender == speaker }
    }
    // 大段正文不在 UI 线程逐键扫全表。切换查询或对话会取消旧扫描，等待期间不显示旧匹配数或“无结果”。
    val filtered = if (normalized.isEmpty()) bySpeaker else key(bySpeaker, normalized) {
        produceState<List<ChatMessage>?>(null) {
            delay(180)
            value = withContext(Dispatchers.Default) {
                bySpeaker.filter { message ->
                    ensureActive()
                    message.sender.contains(normalized, ignoreCase = true) ||
                        message.roleName.contains(normalized, ignoreCase = true) ||
                        message.provider.contains(normalized, ignoreCase = true) ||
                        message.modelName.contains(normalized, ignoreCase = true) ||
                        message.content.contains(normalized, ignoreCase = true) ||
                        message.timestamp.toString().contains(normalized)
                }
            }
        }.value
    }
    val keyOf: (ChatMessage) -> String = { message ->
        "${message.timestamp}:${message.selectedVariantIndex}:${message.sender}"
    }

    // 只有点概览中的最新消息才重置过滤并定位；普通换页保留各自位置。
    LaunchedEffect(showLatest, visibleMessages.lastOrNull()?.timestamp) {
        if (showLatest && visibleMessages.isNotEmpty()) {
            query = ""
            speaker = ""
            expandedMessageKeys = setOf(keyOf(visibleMessages.last()))
            listState.requestScrollToItem(visibleMessages.lastIndex)
            latestShown()
        }
    }
    fun resetMatches() {
        expandedMessageKeys = emptySet()
        listState.requestScrollToItem(0)
    }

    BackHandler(
        enabled = systemBackEnabled && (editingMessage != null || expandedMessageKeys.isNotEmpty() || query.isNotEmpty() || speaker.isNotEmpty())
    ) {
        when {
            editingMessage != null -> closeMessage()
            expandedMessageKeys.isNotEmpty() -> expandedMessageKeys = emptySet()
            else -> { query = ""; speaker = ""; resetMatches() }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        AuditSectionToolbar(
            query = query,
            onQueryChange = { query = it; resetMatches() },
            placeholder = R.string.agent_message_search,
            filters = {
                WorkspaceFilters(listOf("", "user", "ai"), speaker, {
                    stringResource(when (it) {
                        "user" -> R.string.conversation_audit_speaker_user
                        "ai" -> R.string.chat_sender_ai
                        else -> R.string.agent_center_all
                    })
                }) { speaker = it; resetMatches() }
            },
            matchingCount = filtered?.size,
            totalCount = visibleMessages.size,
            expanded = !filtered.isNullOrEmpty() && filtered.all { keyOf(it) in expandedMessageKeys },
            onExpandAll = { expandedMessageKeys = expandedMessageKeys + filtered.orEmpty().map(keyOf) },
            onCollapseAll = { expandedMessageKeys = expandedMessageKeys - filtered.orEmpty().map(keyOf).toSet() },
        )
        if (filtered == null) return@Column
        if (filtered.isEmpty()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                if (visibleMessages.isEmpty()) KiyoriStateMessage(stringResource(R.string.conversation_audit_conversation_empty),
                    icon = Icons.Outlined.ChatBubbleOutline)
                else ResetResults { query = ""; speaker = ""; resetMatches() }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 18.dp),
            ) {
                items(
                    items = filtered,
                    key = keyOf,
                ) { message ->
                    val messageKey = keyOf(message)
                    AuditMessageRow(
                        message = message, query = normalized,
                        expanded = messageKey in expandedMessageKeys,
                        isGenerating = isGenerating,
                        onEdit = {
                            editingMessage = message.copy(contentStream = null)
                            editingText = message.content
                            saveFailed = false
                        },
                        onClick = {
                            expandedMessageKeys =
                                if (messageKey in expandedMessageKeys) {
                                    expandedMessageKeys - messageKey
                                } else {
                                    expandedMessageKeys + messageKey
                                }
                        },
                    )
                }
            }
        }
    }

    if (systemBackEnabled && discardMessage) DiscardWorkspaceChanges({
        discardMessage = false
        editingMessage = null
        editingText = ""
    }) { discardMessage = false }
    if (systemBackEnabled && !discardMessage) editingMessage?.let { original ->
        AuditTextEditor(
            title = R.string.edit_message, label = R.string.conversation_audit_current_version,
            subtitle = messageAuthor(original) + " · " + workspaceTime(original.timestamp),
            description = R.string.conversation_audit_edit_description,
            confirmLabel = R.string.conversation_audit_save_revision,
            value = editingText, onValueChange = { editingText = it; saveFailed = false },
            error = if (saveFailed) stringResource(R.string.conversation_audit_write_failed_draft_kept) else null,
            busy = isSaving, canSubmit = !isGenerating && editingText != original.content, onDismiss = ::closeMessage,
        ) {
            if (!isSaving && !isGenerating) {
                isSaving = true
                saveFailed = false
                val submitted = editingText
                scope.launch {
                    try {
                        if (onEditMessage(original, submitted)) {
                            editingMessage = null
                            editingText = ""
                        } else saveFailed = true
                    } finally {
                        isSaving = false
                    }
                }
            }
        }
    }
}

@Composable
internal fun messageAuthor(message: ChatMessage): String =
    if (message.sender == "user") stringResource(R.string.conversation_audit_speaker_user)
    else message.roleName.ifBlank { stringResource(R.string.chat_sender_ai) }

/** 折叠状态也展示命中处。截取范围不拆开 UTF-16 代理对，正文与保存快照不受截取影响。 */
internal fun messageExcerpt(text: String, query: String): String {
    val match = if (query.isBlank()) 0 else text.indexOf(query, ignoreCase = true).coerceAtLeast(0)
    var start = (match - 14).coerceAtLeast(0)
    for (i in start until match) if (text[i] == '\n' || text[i] == '\r') start = i + 1
    var end = (start.toLong() + 480).coerceAtMost(text.length.toLong()).toInt()
    if (start > 0 && text[start].isLowSurrogate()) start--
    if (end < text.length && text[end].isLowSurrogate()) end--
    return buildString {
        if (start > 0) append("…")
        append(text, start, end)
        if (end < text.length) append("…")
    }
}

@Composable
private fun AuditMessageRow(
    message: ChatMessage, query: String, expanded: Boolean, isGenerating: Boolean, onEdit: () -> Unit, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val user = message.sender == "user"
    val author = messageAuthor(message)
    WorkspaceExpandableRow(expanded, onClick, header = {
        WorkspaceGlyph(if (user) Icons.Outlined.Person else Icons.Outlined.AutoAwesome, emphasis = !user)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(author, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(workspaceTime(message.timestamp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (expanded) IconButton(enabled = !isGenerating, onClick = onEdit) {
            Icon(Icons.Outlined.Edit, stringResource(R.string.edit_message))
        }
    }) {
        if (!user && message.variantCount > 1) {
            Text(stringResource(R.string.agent_message_version, message.selectedVariantIndex + 1, message.variantCount),
                color = colors.primary, style = MaterialTheme.typography.labelMedium)
        }
        if (expanded) SelectionContainer { AuditPagedText(message.content, query, prose = true) }
        else {
            val excerpt = remember(message.content, query) { messageExcerpt(message.content, query) }
            Text(highlightFirstMatch(excerpt, query), style = MaterialTheme.typography.bodyLarge,
                maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        if (expanded) {
            Surface(shape = KiyoriUiShapes.control, color = colors.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val model = listOf(message.provider, message.modelName).filter(String::isNotBlank).joinToString(" / ")
                    if (model.isNotEmpty()) Text(model, style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(R.string.conversation_audit_message_token_metadata,
                        message.timestamp, message.inputTokens, message.outputTokens),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}
