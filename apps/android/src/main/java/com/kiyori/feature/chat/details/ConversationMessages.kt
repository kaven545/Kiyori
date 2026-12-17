package com.kiyori.feature.chat.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriStatusBadge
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
    showSearchBar: Boolean = false,
    onToggleSearch: (() -> Unit)? = null,
    canExport: Boolean = false,
    onOpenExport: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var speaker by rememberSaveable { mutableStateOf("") }
    var sortDescending by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var expandedMessageKeys by remember { mutableStateOf(emptySet<String>()) }
    var editingMessage by rememberSaveable { mutableStateOf<ChatMessage?>(null) }
    var editingText by rememberSaveable { mutableStateOf("") }
    var discardMessage by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    fun closeMessage() {
        if (isSaving) return
        if (editingMessage?.content != editingText) {
            discardMessage = true
        } else {
            editingMessage = null
            editingText = ""
        }
    }
    var saveFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val surfaces = kiyoriSurfaceColors()
    val visibleMessages =
        remember(messages) {
            messages.filter { message ->
                message.sender == "user" || message.sender == "ai" || message.sender == "summary"
            }
        }
    val userMessageCount = remember(visibleMessages) { visibleMessages.count { it.sender == "user" } }
    val aiMessageCount = remember(visibleMessages) { visibleMessages.count { it.sender == "ai" } }
    val toolMessageCount = remember(visibleMessages) {
        visibleMessages.count {
            ChatMarkupRegex.containsToolTag(it.content) || ChatMarkupRegex.containsToolResultTag(it.content)
        }
    }
    val summaryMessageCount = remember(visibleMessages) { visibleMessages.count { it.sender == "summary" } }
    val filterOptions = remember(toolMessageCount, summaryMessageCount, speaker) {
        buildList {
            add("")
            add("user")
            add("ai")
            if (toolMessageCount > 0 || speaker == "tool") add("tool")
            if (summaryMessageCount > 0 || speaker == "summary") add("summary")
        }
    }
    val normalized = query.trim()
    val bySpeaker =
        remember(visibleMessages, speaker) {
            when (speaker) {
                "" -> visibleMessages
                "tool" -> visibleMessages.filter {
                    ChatMarkupRegex.containsToolTag(it.content) || ChatMarkupRegex.containsToolResultTag(it.content)
                }
                else -> visibleMessages.filter { it.sender == speaker }
            }
        }
    // 大段正文不在 UI 线程逐键扫全表。切换查询或对话会取消旧扫描，等待期间不显示旧匹配数或“无结果”。
    val filtered =
        if (normalized.isEmpty()) bySpeaker
        else key(bySpeaker, normalized) {
            produceState<List<ChatMessage>?>(null) {
                delay(180)
                value =
                    withContext(Dispatchers.Default) {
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

    val displayedMessages = remember(filtered, sortDescending) {
        filtered?.let { list -> if (sortDescending) list.asReversed() else list }
    }

    // 只有点概览中的最新消息才重置过滤并定位；普通换页保留各自位置。
    LaunchedEffect(showLatest, visibleMessages.lastOrNull()?.timestamp) {
        if (showLatest && visibleMessages.isNotEmpty()) {
            query = ""
            speaker = ""
            expandedMessageKeys = setOf(keyOf(visibleMessages.last()))
            listState.requestScrollToItem(if (sortDescending) 0 else visibleMessages.lastIndex)
            latestShown()
        }
    }
    fun resetMatches() {
        expandedMessageKeys = emptySet()
        listState.requestScrollToItem(0)
    }

    BackHandler(
        enabled =
            systemBackEnabled &&
                (editingMessage != null || expandedMessageKeys.isNotEmpty() || query.isNotEmpty() || speaker.isNotEmpty()),
    ) {
        when {
            editingMessage != null -> closeMessage()
            expandedMessageKeys.isNotEmpty() -> expandedMessageKeys = emptySet()
            else -> {
                query = ""
                speaker = ""
                resetMatches()
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().background(surfaces.groupedPage)) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column {
                AuditSectionToolbar(
                    query = query,
                    onQueryChange = {
                        query = it
                        resetMatches()
                    },
                    placeholder = R.string.agent_message_search,
                    showSearch = showSearchBar,
                    filters = {
                        WorkspaceHorizontalFilters(
                            options = filterOptions,
                            selected = speaker,
                            label = { role ->
                                when (role) {
                                    "user" -> "${stringResource(R.string.conversation_audit_speaker_user)} ($userMessageCount)"
                                    "ai" -> "${stringResource(R.string.chat_sender_ai)} ($aiMessageCount)"
                                    "tool" -> "含工具 ($toolMessageCount)"
                                    "summary" -> "摘要 ($summaryMessageCount)"
                                    else -> "${stringResource(R.string.agent_center_all)} (${visibleMessages.size})"
                                }
                            },
                        ) {
                            speaker = it
                            resetMatches()
                        }
                    },
                    trailingActions = {
                        if (onToggleSearch != null) {
                            IconButton(
                                onClick = onToggleSearch,
                                modifier = Modifier.size(38.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = stringResource(R.string.agent_message_search),
                                    tint = if (showSearchBar || query.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        if (onOpenExport != null) {
                            IconButton(
                                onClick = onOpenExport,
                                enabled = canExport,
                                modifier = Modifier.size(38.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FileDownload,
                                    contentDescription = stringResource(R.string.export),
                                    tint = if (canExport) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    },
                    matchingCount = displayedMessages?.size,
                    totalCount = visibleMessages.size,
                    expanded = !displayedMessages.isNullOrEmpty() && displayedMessages.all { keyOf(it) in expandedMessageKeys },
                    onExpandAll = { expandedMessageKeys = expandedMessageKeys + displayedMessages.orEmpty().map(keyOf) },
                    onCollapseAll = { expandedMessageKeys = expandedMessageKeys - displayedMessages.orEmpty().map(keyOf).toSet() },
                    sortDescending = sortDescending,
                    onToggleSortOrder = {
                        sortDescending = !sortDescending
                        listState.requestScrollToItem(0)
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
        if (displayedMessages == null) return@Column
        if (displayedMessages.isEmpty()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                if (visibleMessages.isEmpty()) {
                    KiyoriStateMessage(
                        stringResource(R.string.conversation_audit_conversation_empty),
                        icon = Icons.Outlined.ChatBubbleOutline,
                    )
                } else {
                    ResetResults {
                        query = ""
                        speaker = ""
                        resetMatches()
                    }
                }
            }
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                ) {
                    items(
                        items = displayedMessages,
                        key = keyOf,
                    ) { message ->
                        val messageKey = keyOf(message)
                        AuditMessageRow(
                            message = message,
                            query = normalized,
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
                KiyoriLazyListScrollHandle(
                    listState = listState,
                    modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                )
            }
        }
    }

    if (systemBackEnabled && discardMessage) {
        DiscardWorkspaceChanges({
            discardMessage = false
            editingMessage = null
            editingText = ""
        }) { discardMessage = false }
    }
    if (systemBackEnabled && !discardMessage) {
        editingMessage?.let { original ->
            AuditTextEditor(
                title = R.string.edit_message,
                label = R.string.conversation_audit_current_version,
                subtitle = messageAuthor(original) + " · " + workspaceTime(original.timestamp),
                description = R.string.conversation_audit_edit_description,
                confirmLabel = R.string.conversation_audit_save_revision,
                value = editingText,
                onValueChange = {
                    editingText = it
                    saveFailed = false
                },
                error = if (saveFailed) stringResource(R.string.conversation_audit_write_failed_draft_kept) else null,
                busy = isSaving,
                canSubmit = !isGenerating && editingText != original.content,
                onDismiss = ::closeMessage,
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
}

@Composable
internal fun messageAuthor(message: ChatMessage): String = when (message.sender) {
    "user" -> stringResource(R.string.conversation_audit_speaker_user)
    "summary" -> "上下文摘要"
    else -> message.roleName.ifBlank { stringResource(R.string.chat_sender_ai) }
}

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
    message: ChatMessage,
    query: String,
    expanded: Boolean,
    isGenerating: Boolean,
    onEdit: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val user = message.sender == "user"
    val isSummary = message.sender == "summary"
    val author = messageAuthor(message)
    WorkspaceExpandableRow(
        expanded = expanded,
        toggle = onClick,
        header = {
            WorkspaceGlyph(
                icon = when {
                    user -> Icons.Outlined.Person
                    isSummary -> Icons.Outlined.Summarize
                    else -> Icons.Outlined.AutoAwesome
                },
                tone = when {
                    user -> KiyoriSemanticTone.BLUE
                    isSummary -> KiyoriSemanticTone.GREEN
                    else -> KiyoriSemanticTone.PURPLE
                },
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = author,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!user && message.variantCount > 1) {
                        KiyoriStatusBadge(
                            label =
                                stringResource(
                                    R.string.agent_message_version,
                                    message.selectedVariantIndex + 1,
                                    message.variantCount,
                                ),
                            containerColor = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer,
                        )
                    }
                }
                Text(
                    text = workspaceTime(message.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (expanded) {
                WorkspaceCopyButton(
                    textToCopy = message.content,
                    contentDescription = stringResource(R.string.copy),
                )
                IconButton(enabled = !isGenerating, onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, stringResource(R.string.edit_message))
                }
            }
        },
    ) {
        if (expanded) {
            SelectionContainer { AuditPagedText(message.content, query, prose = true) }
        } else {
            val excerpt = remember(message.content, query) { messageExcerpt(message.content, query) }
            Text(
                text = highlightFirstMatch(excerpt, query),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (message.inputTokens > 0 || message.outputTokens > 0) {
                Text(
                    text = "↑${message.inputTokens} · ↓${message.outputTokens} tokens",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (expanded) {
            Surface(shape = KiyoriUiShapes.control, color = colors.surfaceContainerLow) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val model = listOf(message.provider, message.modelName).filter(String::isNotBlank).joinToString(" / ")
                    if (model.isNotEmpty()) {
                        Text(model, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                    }
                    Text(
                        text =
                            stringResource(
                                R.string.conversation_audit_message_token_metadata,
                                message.timestamp,
                                message.inputTokens,
                                message.outputTokens,
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
