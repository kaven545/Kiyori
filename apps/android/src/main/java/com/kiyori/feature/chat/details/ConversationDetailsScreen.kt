package com.kiyori.feature.chat.details

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ConversationAuditEntity
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.kiyori.data.audit.ConversationAuditExportFormat
import com.kiyori.data.audit.ConversationAuditLoadedPayload
import com.kiyori.data.audit.ConversationAuditSearchPage
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriStateMessage
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.json.JSONObject

private enum class ConversationDetailsTab {
    OVERVIEW, CONVERSATION, TASKS, AUDIT,
}

@Composable
fun ConversationDetailsScreen(
    audit: ConversationAuditEntity?,
    events: List<ConversationAuditEventEntity>,
    messages: List<ChatMessage>,
    storedPayloadBytes: Long,
    hasOlderEvents: Boolean,
    isLoadingOlderEvents: Boolean,
    isGenerating: Boolean,
    onEditMessage: suspend (original: ChatMessage, content: String) -> Boolean,
    onLoadPayloads: suspend (eventId: String) -> List<ConversationAuditLoadedPayload>,
    onSearchEvents: suspend (String, Long?) -> ConversationAuditSearchPage,
    onLoadOlderEvents: () -> Unit,
    onExport: suspend (ConversationAuditExportFormat) -> Boolean,
    onAddAnnotation: suspend (String) -> Boolean,
    onClose: () -> Unit,
    isLoading: Boolean,
    loadError: String?,
    onRetryLoading: () -> Unit,
    modifier: Modifier = Modifier,
    systemBackEnabled: Boolean = true,
    taskChatId: String? = null,
    taskController: com.kiyori.platform.services.core.AgentTaskController? = null,
    createProjectChat: (suspend (com.kiyori.data.agent.ProjectChatRequest) -> String)? = null,
    switchProjectChat: (suspend (String) -> Boolean)? = null,
) = androidx.compose.runtime.key(taskChatId ?: audit?.chatId) {
    // 备注、消息草稿、搜索、导出弹窗和未完成的读操作必须随所属对话一并离开组合。
    // 旧索引与新语义键分离。控制器消失时不保留一个不可达的选中页。
    val tabs = ConversationDetailsTab.entries.filter { it != ConversationDetailsTab.TASKS || taskController != null }
    var selectedKey by rememberSaveable(taskChatId) { mutableStateOf(ConversationDetailsTab.OVERVIEW.name) }
    val selected = tabs.firstOrNull { it.name == selectedKey } ?: ConversationDetailsTab.OVERVIEW
    LaunchedEffect(selected) { if (selectedKey != selected.name) selectedKey = selected.name }
    var raw by rememberSaveable(taskChatId) { mutableStateOf(false) }
    var auditInfo by rememberSaveable(taskChatId) { mutableStateOf(false) }
    var openProject by rememberSaveable(taskChatId) { mutableStateOf(false) }
    LaunchedEffect(taskController, createProjectChat, switchProjectChat) {
        if (taskController == null || createProjectChat == null || switchProjectChat == null) openProject = false
    }
    var annotationDiscard by remember { mutableStateOf(false) }
    var showAnnotationDialog by rememberSaveable { mutableStateOf(false) }
    var showExportDialog by rememberSaveable { mutableStateOf(false) }
    var annotationText by rememberSaveable { mutableStateOf("") }
    var isAddingAnnotation by remember { mutableStateOf(false) }
    var annotationFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun closeNote() {
        if (!isAddingAnnotation) {
            if (annotationText.isNotBlank()) annotationDiscard = true else showAnnotationDialog = false
        }
    }
    val tabState = rememberSaveableStateHolder()
    val providerModel =
        remember(messages) {
            messages
                .asReversed()
                .firstOrNull { message ->
                    message.sender == "ai" &&
                        (message.provider.isNotBlank() || message.modelName.isNotBlank())
                }
                ?.let { message ->
                    listOf(message.provider, message.modelName)
                        .filter(String::isNotBlank)
                        .joinToString(" / ")
                }
        }

    BackHandler(enabled = systemBackEnabled) {
        when {
            showExportDialog -> showExportDialog = false
            showAnnotationDialog -> closeNote()
            auditInfo -> auditInfo = false
            openProject -> openProject = false
            else -> onClose()
        }
    }

    val canBrowseProjects = taskController != null && createProjectChat != null && switchProjectChat != null
    var linkedProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var createTask by rememberSaveable { mutableStateOf(false) }
    var latestMessage by rememberSaveable { mutableStateOf(false) }
    val showProject: (String?) -> Unit = {
        // 从任务详情返回时沿用项目内的浏览位置。主动重新进入时则以会话的最新关联为准，
        // 不能恢复上次退出前的项目选择器，或把已解除关联的项目当成当前项目。
        tabState.removeState("PROJECT")
        linkedProjectId = it
        openProject = true
    }
    KiyoriSettingsTheme {
        Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            // 项目浏览是一层独立子页面，不能让两套“概览 / 任务”页签同时出现。
            if (openProject && taskController != null && createProjectChat != null && switchProjectChat != null) {
                tabState.SaveableStateProvider("PROJECT") {
                    EmbeddedProjects(taskChatId, taskController, systemBackEnabled, createProjectChat,
                        switchProjectChat, onClose, linkedProjectId) { openProject = false }
                }
                return@Surface
            }
            Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 1080.dp).fillMaxWidth()) {
                val dispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton({
                        if (dispatcher != null && systemBackEnabled) dispatcher.onBackPressed() else onClose()
                    }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.agent_back_chat)) }
                    Box(Modifier.weight(1f)) {
                        WorkspaceTabs(tabs, selected, { tabLabel(it) }) { selectedKey = it.name }
                    }
                }
                if (selected == ConversationDetailsTab.AUDIT) {
                    AuditModes(raw, { raw = it }, audit != null && !isLoading && loadError == null,
                        info = { auditInfo = true }, annotate = { annotationFailed = false; showAnnotationDialog = true },
                        export = { showExportDialog = true })
                }
                val usesAudit = selected == ConversationDetailsTab.AUDIT || selected == ConversationDetailsTab.CONVERSATION
                val unavailable = usesAudit && (isLoading || loadError != null)
                val noSnapshot = if (selected == ConversationDetailsTab.AUDIT) events.isEmpty() else messages.none {
                    it.sender == "user" || it.sender == "ai"
                }
                if (usesAudit && isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (usesAudit && loadError != null && !isLoading) {
                    Box(Modifier.fillMaxWidth().heightIn(max = 200.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                        WorkspaceProblem(loadError, R.string.conversation_audit_retry_payload, onRetryLoading)
                    }
                }
                // 加载失败不等于空对话。已有快照仍可浏览，重载完成前不能基于过期消息写修订。
                if (unavailable && noSnapshot) return@Column
                val stateKey = if (selected == ConversationDetailsTab.AUDIT && raw) "RAW" else selected.name
                val childBack = systemBackEnabled && !showAnnotationDialog && !showExportDialog && !auditInfo
                tabState.SaveableStateProvider(stateKey) {
                    when (selected) {
                        ConversationDetailsTab.OVERVIEW -> ConversationOverview(
                            taskChatId, taskController, messages, providerModel, audit,
                            isGenerating, isLoading, loadError, onRetryLoading,
                            openProject = showProject.takeIf { canBrowseProjects },
                            openTasks = { createTask = it; selectedKey = ConversationDetailsTab.TASKS.name },
                            openMessages = { latestMessage = true; selectedKey = ConversationDetailsTab.CONVERSATION.name },
                            openAudit = { raw = false; selectedKey = ConversationDetailsTab.AUDIT.name },
                        )
                        ConversationDetailsTab.TASKS -> taskController?.let {
                            AgentTaskPanel(taskChatId, it, onClose, childBack,
                                onShowProject = showProject.takeIf { canBrowseProjects }, startCreation = createTask, creationHandled = { createTask = false })
                        }
                        ConversationDetailsTab.CONVERSATION -> AuditConversation(
                            messages, isGenerating || unavailable, onEditMessage, childBack,
                            showLatest = latestMessage, latestShown = { latestMessage = false },
                            modifier = Modifier.weight(1f),
                        )
                        ConversationDetailsTab.AUDIT -> if (raw) {
                            AuditRaw(events, hasOlderEvents, isLoadingOlderEvents, onLoadOlderEvents, childBack, Modifier.weight(1f))
                        } else {
                            AuditTimeline(events, hasOlderEvents, isLoadingOlderEvents, onLoadOlderEvents,
                                onLoadPayloads, onSearchEvents, childBack, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (auditInfo && systemBackEnabled && audit != null) KiyoriSettingsTheme {
        KiyoriAlertDialog(onDismissRequest = { auditInfo = false },
            title = { Text(stringResource(R.string.agent_audit_info)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AuditHeader(audit, messages.count { it.sender == "user" || it.sender == "ai" }, storedPayloadBytes, providerModel)
                }
            },
            confirmButton = { TextButton({ auditInfo = false }) { Text(stringResource(R.string.close)) } })
    }
    if (showExportDialog && systemBackEnabled) {
        KiyoriSettingsTheme {
            ExportConversationDialog(
                onDismiss = { showExportDialog = false },
                onExport = onExport,
            )
        }
    }

    if (annotationDiscard && systemBackEnabled) DiscardWorkspaceChanges({
        annotationDiscard = false
        annotationText = ""
        showAnnotationDialog = false
    }) { annotationDiscard = false }
    if (showAnnotationDialog && systemBackEnabled && !annotationDiscard) KiyoriSettingsTheme {
        AuditTextEditor(
            title = R.string.conversation_audit_annotation_title,
            label = R.string.conversation_audit_annotation_content,
            description = R.string.conversation_audit_annotation_description,
            confirmLabel = R.string.conversation_audit_annotation_append,
            value = annotationText, onValueChange = { annotationText = it; annotationFailed = false },
            error = if (annotationFailed) stringResource(R.string.workspace_save_failed,
                stringResource(R.string.conversation_audit_annotation_content)) else null,
            busy = isAddingAnnotation, canSubmit = annotationText.isNotBlank(), onDismiss = ::closeNote,
        ) {
            if (!isAddingAnnotation) {
                isAddingAnnotation = true
                annotationFailed = false
                val submitted = annotationText.trim()
                scope.launch {
                    try {
                        if (onAddAnnotation(submitted)) {
                            showAnnotationDialog = false
                            annotationText = ""
                        } else annotationFailed = true
                    } finally {
                        isAddingAnnotation = false
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditHeader(
    audit: ConversationAuditEntity, messageCount: Int, storedPayloadBytes: Long, providerModel: String?,
) {
    val scheme = MaterialTheme.colorScheme
    val status = audit.completenessStatus
    val statusColor = when (status) {
        "COMPLETE" -> KiyoriSemanticTone.GREEN.resolveColors().icon
        "IN_PROGRESS" -> scheme.primary
        "PARTIAL", "BASIC" -> KiyoriSemanticTone.ORANGE.resolveColors().icon
        else -> scheme.error
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(when (status) {
                "COMPLETE" -> Icons.Outlined.CheckCircle
                "IN_PROGRESS" -> Icons.Outlined.Schedule
                else -> Icons.Outlined.WarningAmber
            }, null, tint = statusColor)
            Text(completenessLabel(status), style = MaterialTheme.typography.titleMedium)
        }
        WorkspaceMeta(stringResource(R.string.conversation_audit_header_counts,
            audit.eventCount, messageCount, Formatter.formatFileSize(LocalContext.current, storedPayloadBytes)))
        HorizontalDivider(color = scheme.outlineVariant)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.conversation_audit_header_runtime_compact,
                    providerModel ?: stringResource(R.string.conversation_audit_provider_not_recorded),
                    audit.chainHeadSha256.takeIf(String::isNotBlank)
                        ?: stringResource(R.string.conversation_audit_chain_pending)),
                    style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                audit.lastFailureCode?.let { failure ->
                    Text(stringResource(R.string.conversation_audit_last_failure, failure),
                        style = MaterialTheme.typography.bodyMedium, color = scheme.error)
                }
            }
        }
    }
}

@Composable
private fun AuditModes(
    raw: Boolean, change: (Boolean) -> Unit, writable: Boolean,
    info: () -> Unit, annotate: () -> Unit, export: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            WorkspaceFilters(listOf(false, true), raw, {
                stringResource(if (it) R.string.conversation_audit_tab_raw else R.string.conversation_audit_tab_timeline)
            }, change)
        }
        Box {
            IconButton({ menu = true }, enabled = writable) {
                Icon(Icons.Outlined.MoreVert, stringResource(R.string.more))
            }
            DropdownMenu(expanded = menu && writable, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.agent_audit_info)) },
                    leadingIcon = { Icon(Icons.Outlined.Info, null) }, onClick = { menu = false; info() })
                DropdownMenuItem(text = { Text(stringResource(R.string.conversation_audit_annotation_content_description)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.NoteAdd, null) },
                    onClick = { menu = false; annotate() })
                DropdownMenuItem(text = { Text(stringResource(R.string.conversation_audit_export_content_description)) },
                    leadingIcon = { Icon(Icons.Outlined.FileDownload, null) },
                    onClick = { menu = false; export() })
            }
        }
    }
}

@Composable
internal fun AuditSectionToolbar(
    query: String, onQueryChange: (String) -> Unit, placeholder: Int,
    matchingCount: Int?, totalCount: Int, expanded: Boolean, onExpandAll: () -> Unit, onCollapseAll: () -> Unit,
    loadedOnly: Boolean = false, filters: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp)) {
        WorkspaceSearch(query, placeholder, limit = Int.MAX_VALUE, change = onQueryChange)
        // 可用宽度不足时让统计和全展开一起换行，避免大字号把“用户 / AI”截在行中间。
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (filters != null) filters()
            Row(if (filters == null) Modifier.fillMaxWidth() else Modifier,
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (matchingCount == null) LinearProgressIndicator(Modifier.width(72.dp))
                else Text(stringResource(if (loadedOnly) R.string.conversation_audit_loaded_match_count
                    else R.string.conversation_audit_match_count, matchingCount, totalCount),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = if (filters == null) Modifier.weight(1f) else Modifier.widthIn(max = 152.dp))
                IconButton(if (expanded) onCollapseAll else onExpandAll, enabled = matchingCount != null && matchingCount > 0) {
                    Icon(if (expanded) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore,
                        stringResource(if (expanded) R.string.conversation_audit_collapse_all else R.string.conversation_audit_expand_all))
                }
            }
        }
    }
}

@Composable
internal fun AuditExpansionIcon(expanded: Boolean) {
    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
        stringResource(if (expanded) R.string.collapse else R.string.expand),
        Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun AuditTimeline(
    events: List<ConversationAuditEventEntity>,
    hasOlderEvents: Boolean,
    isLoadingOlderEvents: Boolean,
    onLoadOlderEvents: () -> Unit,
    onLoadPayloads: suspend (eventId: String) -> List<ConversationAuditLoadedPayload>,
    onSearchEvents: suspend (String, Long?) -> ConversationAuditSearchPage,
    systemBackEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val search = rememberConversationAuditSearch(query.trim(), onSearchEvents)
    val searching = query.isNotBlank()
    val matches = remember(search.matches) { search.matches.associateBy { it.event.eventId } }
    val filtered = if (searching) remember(matches) { matches.values.map { it.event }.sortedBy { it.sequenceNumber } } else events
    val timeline = rememberLazyListState()
    val listState = if (searching) key(query.trim()) { rememberLazyListState() } else timeline
    val loadedPayloads = remember { mutableStateMapOf<String, List<ConversationAuditLoadedPayload>>() }
    val loadingPayloads = remember { mutableStateMapOf<String, Boolean>() }
    val payloadErrors = remember { mutableStateMapOf<String, String>() }
    val payloadJobs = remember { mutableMapOf<String, Job>() }
    var expandedEventIds by remember { mutableStateOf(emptySet<String>()) }
    var previousLastSequence by rememberSaveable { mutableLongStateOf(0L) }
    var unreadEventCount by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val olderItemCount = if (hasOlderEvents || isLoadingOlderEvents) 1 else 0

    fun releasePayloads(eventId: String) {
        payloadJobs.remove(eventId)?.cancel()
        loadedPayloads.remove(eventId)
        loadingPayloads.remove(eventId)
        payloadErrors.remove(eventId)
    }

    fun requestPayloads(eventId: String) {
        if (loadedPayloads[eventId] != null || loadingPayloads[eventId] == true) return
        loadingPayloads[eventId] = true
        payloadErrors.remove(eventId)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val payloads = onLoadPayloads(eventId)
                currentCoroutineContext().ensureActive()
                loadedPayloads[eventId] = payloads
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                AppLogger.e("ConversationDetails", "Unable to load event payload: $eventId", error)
                payloadErrors[eventId] = error.javaClass.simpleName
            } finally {
                if (payloadJobs[eventId] === currentCoroutineContext()[Job]) {
                    loadingPayloads[eventId] = false
                    payloadJobs.remove(eventId)
                }
            }
        }
        payloadJobs[eventId] = job
        job.start()
    }

    BackHandler(enabled = systemBackEnabled && (expandedEventIds.isNotEmpty() || query.isNotBlank())) {
        if (expandedEventIds.isNotEmpty()) {
            expandedEventIds = emptySet()
        } else {
            query = ""
        }
    }

    LaunchedEffect(timeline) {
        snapshotFlow { timeline.canScrollForward }.collect { if (!it) unreadEventCount = 0 }
    }
    LaunchedEffect(searching, events.lastOrNull()?.sequenceNumber, filtered.size) {
        if (searching) return@LaunchedEffect
        val currentLastSequence = events.lastOrNull()?.sequenceNumber ?: 0L
        val newCount =
            if (previousLastSequence == 0L) {
                events.size
            } else {
                events.count { event -> event.sequenceNumber > previousLastSequence }
            }
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        val lastContentIndex = (filtered.lastIndex + olderItemCount).coerceAtLeast(0)
        val newMatchingCount = filtered.count { it.sequenceNumber > previousLastSequence }
        val wasAtBottom =
            previousLastSequence == 0L || lastVisible == null || lastVisible >= lastContentIndex - newMatchingCount - 1
        if (filtered.isNotEmpty() && (previousLastSequence == 0L || newCount > 0 && wasAtBottom)) {
            listState.scrollToItem(lastContentIndex)
            unreadEventCount = 0
        } else if (newCount > 0) {
            unreadEventCount += newMatchingCount
        }
        previousLastSequence = currentLastSequence
    }

    Column(modifier = modifier.fillMaxSize()) {
        AuditSectionToolbar(
            query = query,
            onQueryChange = { query = it; expandedEventIds = emptySet() },
            placeholder = R.string.conversation_audit_search_timeline,
            matchingCount = filtered.size,
            totalCount = if (searching) search.scannedCount else events.size,
            loadedOnly = !searching,
            expanded = filtered.isNotEmpty() && filtered.all { it.eventId in expandedEventIds },
            onExpandAll = { expandedEventIds = expandedEventIds + filtered.map { it.eventId } },
            onCollapseAll = { expandedEventIds = expandedEventIds - filtered.map { it.eventId }.toSet() },
        )
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (searching) item(key = "search:scope") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(if (search.error) R.string.conversation_audit_search_failed
                            else R.string.conversation_audit_search_scope), style = MaterialTheme.typography.bodySmall,
                            color = if (search.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (search.loading) {
                            Text(stringResource(R.string.conversation_audit_search_running), style = MaterialTheme.typography.labelMedium)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else if (search.hasMore || search.error) TextButton(onClick = { search.request++ }) {
                            Text(stringResource(if (search.error) R.string.conversation_audit_retry_payload
                                else R.string.conversation_audit_search_more))
                        }
                    }
                }
                if (!searching && (hasOlderEvents || isLoadingOlderEvents)) item(key = "older") {
                    LoadOlderEvents(isLoadingOlderEvents, onLoadOlderEvents)
                }
                if (filtered.isEmpty()) item {
                    when {
                        searching && !search.error && !search.loading && !search.hasMore -> ResetResults { query = "" }
                        !searching && !hasOlderEvents && !isLoadingOlderEvents ->
                            KiyoriStateMessage(stringResource(R.string.conversation_audit_empty), icon = Icons.Outlined.History)
                    }
                }
                items(filtered, key = { "event:" + it.eventId }) { event ->
                    AuditEventRow(
                        event = event, searchExcerpt = matches[event.eventId]?.excerpt,
                        searchQuery = query.takeIf { searching },
                        expanded = event.eventId in expandedEventIds,
                        loading = loadingPayloads[event.eventId] == true,
                        payloads = loadedPayloads[event.eventId],
                        payloadError = payloadErrors[event.eventId],
                        onRequestPayloads = { requestPayloads(event.eventId) },
                        onReleasePayloads = { releasePayloads(event.eventId) },
                        onClick = {
                            expandedEventIds = if (event.eventId in expandedEventIds) expandedEventIds - event.eventId
                                else expandedEventIds + event.eventId
                        },
                    )
                }
            }
            if (unreadEventCount > 0 && !searching) {
                val colors = LocalKiyoriSettingsColors.current
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                    shape = KiyoriUiShapes.card,
                    color = colors.accent,
                    shadowElevation = 4.dp,
                    onClick = {
                        scope.launch {
                            if (filtered.isNotEmpty()) {
                                listState.animateScrollToItem(filtered.lastIndex + olderItemCount)
                            }
                            unreadEventCount = 0
                        }
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = colors.accentContent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text =
                                pluralStringResource(
                                    R.plurals.conversation_audit_new_events,
                                    unreadEventCount,
                                    unreadEventCount,
                                ),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accentContent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditEventRow(
    event: ConversationAuditEventEntity,
    searchExcerpt: String? = null,
    searchQuery: String? = null,
    expanded: Boolean,
    loading: Boolean,
    payloads: List<ConversationAuditLoadedPayload>?,
    payloadError: String?,
    onRequestPayloads: () -> Unit,
    onReleasePayloads: () -> Unit,
    onClick: () -> Unit,
) {
    LaunchedEffect(expanded, event.eventId) {
        if (expanded) onRequestPayloads() else onReleasePayloads()
    }
    DisposableEffect(event.eventId) {
        // payload 可能很大；缓存只随可见事件行存活，离屏/筛选/关闭后释放并取消未完成读取。
        onDispose { onReleasePayloads() }
    }
    val scheme = MaterialTheme.colorScheme
    WorkspaceExpandableRow(expanded, onClick, header = {
        Text(auditCategory(event), style = MaterialTheme.typography.titleSmall, color = scheme.primary,
            modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("#" + event.sequenceNumber, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
    }) {
        val summary: @Composable () -> Unit = {
            Text(event.summary, style = MaterialTheme.typography.bodyLarge,
                maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
            if (searchExcerpt != null && searchExcerpt != event.summary) {
                Text(searchExcerpt, style = MaterialTheme.typography.bodyMedium, color = scheme.primary,
                    maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
        if (expanded) SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { summary() } }
        else summary()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(formatTime(event.occurredAt), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            if (event.visibility == "TOMBSTONE") Text(stringResource(R.string.removed),
                style = MaterialTheme.typography.labelMedium, color = scheme.error)
            event.terminalState?.let { terminal ->
                val label = when (terminal) {
                    "COMPLETED" -> stringResource(R.string.agent_event_completed)
                    "FAILED" -> stringResource(R.string.failed)
                    "CANCELLED" -> stringResource(R.string.agent_task_cancelled)
                    "INTERRUPTED" -> stringResource(R.string.agent_event_interrupted)
                    else -> terminal
                }
                Text(label, style = MaterialTheme.typography.labelMedium, color = when (terminal) {
                    "FAILED", "INTERRUPTED" -> scheme.error
                    "COMPLETED" -> scheme.primary
                    else -> scheme.onSurfaceVariant
                })
            }
        }
        if (expanded) {
            Surface(shape = KiyoriUiShapes.control, color = scheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        loading || (payloads == null && payloadError == null) -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        payloadError != null -> WorkspaceProblem(
                            stringResource(R.string.conversation_audit_payload_load_failed, payloadError),
                            R.string.conversation_audit_retry_payload, onRequestPayloads)
                        payloads.isNullOrEmpty() -> WorkspaceMeta(stringResource(R.string.conversation_audit_no_payload))
                        else -> payloads.forEach { payload ->
                            Text(stringResource(R.string.conversation_audit_payload_metadata, payload.ordinal,
                                payload.label, payload.mediaType, payload.bytes.size), style = MaterialTheme.typography.labelLarge)
                            if (payload.encoding == "utf-8") SelectionContainer {
                                AuditPagedText(remember(payload) { payload.bytes.toString(Charsets.UTF_8) }, searchQuery)
                            } else WorkspaceMeta(stringResource(R.string.conversation_audit_binary_payload))
                        }
                    }
                    var identifiers by remember(event.eventId) { mutableStateOf(false) }
                    TextButton({ identifiers = !identifiers }) {
                        Text(stringResource(R.string.details))
                        AuditExpansionIcon(identifiers)
                    }
                    if (identifiers) SelectionContainer {
                        Text(
                            "category=${event.category}\n" +
                                "eventType=${event.eventType}\n" +
                                "terminalState=${event.terminalState ?: "—"}\n" +
                                "eventId=${event.eventId}\n" +
                                "actor=${event.actor}\n" +
                                "localExecutionId=${event.localExecutionId ?: "—"}\n" +
                                "providerCallId=${event.providerCallId ?: "—"}\n" +
                                "parentEventId=${event.parentEventId ?: "—"}\n" +
                                "occurredAt=${java.time.Instant.ofEpochMilli(event.occurredAt)}\n" +
                                "eventSha256=${event.eventSha256}\n" +
                                "previousEventSha256=${event.previousEventSha256}",
                            style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                            color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditRaw(
    events: List<ConversationAuditEventEntity>,
    hasOlderEvents: Boolean,
    isLoadingOlderEvents: Boolean,
    onLoadOlderEvents: () -> Unit,
    systemBackEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var expandedEventIds by remember { mutableStateOf(emptySet<String>()) }
    val term = query.trim()
    val list = rememberLazyListState()
    // 未搜索时只序列化当前可见事件。全文过滤在后台执行；更换查询时不发布旧结果。
    val filtered = if (term.isEmpty()) events else key(term, events) {
        produceState<List<ConversationAuditEventEntity>?>(null) {
            value = withContext(Dispatchers.Default) {
                events.filter { event ->
                    ensureActive()
                    event.summary.contains(term, true) || event.eventType.contains(term, true) ||
                        eventToJson(event).contains(term, true)
                }
            }
        }.value
    }
    fun update(value: String) {
        query = value
        expandedEventIds = emptySet()
        list.requestScrollToItem(0)
    }
    BackHandler(enabled = systemBackEnabled && (expandedEventIds.isNotEmpty() || query.isNotEmpty())) {
        if (expandedEventIds.isNotEmpty()) expandedEventIds = emptySet() else update("")
    }
    Column(modifier = modifier.fillMaxSize()) {
        AuditSectionToolbar(
            query, ::update, R.string.conversation_audit_search_raw,
            matchingCount = filtered?.size, totalCount = events.size, loadedOnly = true,
            expanded = !filtered.isNullOrEmpty() && filtered.all { it.eventId in expandedEventIds },
            onExpandAll = { expandedEventIds = filtered.orEmpty().mapTo(mutableSetOf()) { it.eventId } },
            onCollapseAll = { expandedEventIds = emptySet() },
        )
        if (filtered == null) return@Column
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (hasOlderEvents || isLoadingOlderEvents) item(key = "older") {
                LoadOlderEvents(isLoadingOlderEvents, onLoadOlderEvents)
            }
            if (filtered.isEmpty()) item {
                when {
                    hasOlderEvents || isLoadingOlderEvents -> KiyoriStateMessage(stringResource(R.string.conversation_audit_no_loaded_matches))
                    events.isEmpty() -> KiyoriStateMessage(stringResource(R.string.conversation_audit_empty), icon = Icons.Outlined.History)
                    else -> ResetResults { update("") }
                }
            }
            items(filtered, key = { it.eventId }) { event ->
                val expanded = event.eventId in expandedEventIds
                val json = remember(event) { eventToJson(event) }
                WorkspaceExpandableRow(expanded, toggle = {
                    expandedEventIds = if (expanded) expandedEventIds - event.eventId else expandedEventIds + event.eventId
                }, header = {
                    Text("#" + event.sequenceNumber, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    Text("${event.category} / ${event.eventType}", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall)
                }) {
                    if (expanded) SelectionContainer { AuditPagedText(remember(json) { prettyJson(json) }, term) }
                    else Text(highlightFirstMatch(messageExcerpt(json, term), term), fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun LoadOlderEvents(loading: Boolean, load: () -> Unit) {
    TextButton(onClick = load, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(stringResource(if (loading) R.string.conversation_audit_loading_older else R.string.conversation_audit_load_older))
    }
}

@Composable
private fun ExportConversationDialog(
    onDismiss: () -> Unit,
    onExport: suspend (ConversationAuditExportFormat) -> Boolean,
) {
    val colors = LocalKiyoriSettingsColors.current
    var isExporting by remember { mutableStateOf(false) }
    var exportFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun export(format: ConversationAuditExportFormat) {
        if (isExporting) return
        isExporting = true
        exportFailed = false
        scope.launch {
            try {
                if (onExport(format)) onDismiss() else exportFailed = true
            } finally {
                isExporting = false
            }
        }
    }
    KiyoriAlertDialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        title = { Text(stringResource(R.string.conversation_audit_export_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.conversation_audit_export_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                ExportOption(
                    enabled = !isExporting,
                    title = stringResource(R.string.conversation_audit_export_ai_title),
                    description = stringResource(R.string.conversation_audit_export_ai_description),
                    onClick = {
                        export(ConversationAuditExportFormat.AI_DIAGNOSTICS_MARKDOWN)
                    },
                )
                ExportOption(
                    enabled = !isExporting,
                    title = stringResource(R.string.conversation_audit_export_package_title),
                    description =
                        stringResource(R.string.conversation_audit_export_package_description),
                    onClick = {
                        export(ConversationAuditExportFormat.COMPLETE_AUDIT_PACKAGE)
                    },
                )
                if (isExporting) CircularProgressIndicator(modifier = Modifier.size(24.dp))
                if (exportFailed) {
                    Text(stringResource(R.string.conversation_audit_export_failed_retry), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !isExporting, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun ExportOption(
    title: String,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
        shape = KiyoriUiShapes.field,
        color = colors.pageBackground,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
            Text(description, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
        }
    }
}

/** 两种长文输入复用同一独立窗口。键盘改变可用高度时正文可滚动，确认操作始终留在窗口内。 */
@Composable
internal fun AuditTextEditor(
    title: Int, label: Int, description: Int, confirmLabel: Int, value: String,
    onValueChange: (String) -> Unit, error: String?, busy: Boolean, canSubmit: Boolean,
    onDismiss: () -> Unit, subtitle: String? = null, onSubmit: () -> Unit,
) {
    Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 720.dp).fillMaxWidth()
                .padding(horizontal = 16.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(title), style = MaterialTheme.typography.headlineSmall)
                    if (subtitle != null) WorkspaceMeta(subtitle)
                    WorkspaceMeta(stringResource(description))
                    KiyoriOutlinedTextField(value, onValueChange,
                        Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 420.dp), enabled = !busy,
                        label = { Text(stringResource(label)) }, minLines = 3)
                    if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                }
                HorizontalDivider()
                FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                    TextButton(onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) }
                    Button(onSubmit, enabled = canSubmit && !busy) {
                        Text(stringResource(if (busy) R.string.processing else confirmLabel))
                    }
                }
            }
        }
    }
}

@Composable
private fun tabLabel(tab: ConversationDetailsTab): String =
    when (tab) {
        ConversationDetailsTab.OVERVIEW -> stringResource(R.string.agent_overview)
        ConversationDetailsTab.TASKS -> stringResource(R.string.agent_task_tab)
        ConversationDetailsTab.CONVERSATION ->
            stringResource(R.string.settings_total_messages)
        ConversationDetailsTab.AUDIT -> stringResource(R.string.agent_audit)
    }

@Composable
internal fun completenessLabel(status: String): String =
    when (status) {
        "COMPLETE" -> stringResource(R.string.conversation_audit_completeness_complete)
        "IN_PROGRESS" -> stringResource(R.string.conversation_audit_completeness_in_progress)
        "PARTIAL" -> stringResource(R.string.conversation_audit_completeness_partial)
        "BASIC" -> stringResource(R.string.conversation_audit_completeness_basic)
        "RECORDING_INTERRUPTED" ->
            stringResource(R.string.conversation_audit_completeness_interrupted)
        "CONTENT_CORRUPTED" ->
            stringResource(R.string.conversation_audit_completeness_corrupted)
        "SOURCE_UNVERIFIED" ->
            stringResource(R.string.conversation_audit_completeness_source_unverified)
        "KEY_UNAVAILABLE" ->
            stringResource(R.string.conversation_audit_completeness_key_unavailable)
        else -> status
    }

@Composable
private fun auditCategory(event: ConversationAuditEventEntity): String = when (event.category) {
    "TOOL" -> stringResource(when (event.eventType) {
        "TOOL_RESULT_EMITTED", "TOOL_RESULT" -> R.string.tool_result_block
        else -> R.string.tool_call
    })
    "SESSION" -> stringResource(R.string.conversation_audit_tab_conversation)
    "MESSAGE", "REVISION" -> stringResource(R.string.settings_total_messages)
    "PROVIDER" -> stringResource(R.string.model)
    "VARIANT" -> stringResource(R.string.version_label)
    "ERROR" -> stringResource(R.string.error_title)
    "BRANCH" -> stringResource(R.string.agent_event_branch)
    "COMPACTION" -> stringResource(R.string.agent_event_compaction)
    "USER_NOTE" -> stringResource(R.string.agent_event_note)
    "INTEGRITY" -> stringResource(R.string.agent_event_integrity)
    "IMPORT_EXPORT" -> stringResource(R.string.agent_event_export)
    "HOOK" -> "Prompt Hook"
    else -> event.category
}

@Composable
private fun formatTime(timestamp: Long): String =
    remember(timestamp, androidx.compose.ui.platform.LocalConfiguration.current.locales) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(timestamp))
    }

private fun eventToJson(event: ConversationAuditEventEntity): String =
    JSONObject()
        .put("eventId", event.eventId)
        .put("chatId", event.chatId)
        .put("sequenceNumber", event.sequenceNumber)
        .put("occurredAt", event.occurredAt)
        .put("recordedAt", event.recordedAt)
        .put("category", event.category)
        .put("eventType", event.eventType)
        .put("actor", event.actor)
        .put("summary", event.summary)
        .put("messageTimestamp", event.messageTimestamp ?: JSONObject.NULL)
        .put("variantIndex", event.variantIndex ?: JSONObject.NULL)
        .put("localExecutionId", event.localExecutionId ?: JSONObject.NULL)
        .put("providerCallId", event.providerCallId ?: JSONObject.NULL)
        .put("parentEventId", event.parentEventId ?: JSONObject.NULL)
        .put("sourceChatId", event.sourceChatId ?: JSONObject.NULL)
        .put("sourceEventId", event.sourceEventId ?: JSONObject.NULL)
        .put("previousEventSha256", event.previousEventSha256)
        .put("eventSha256", event.eventSha256)
        .put("visibility", event.visibility)
        .put("terminalState", event.terminalState ?: JSONObject.NULL)
        .toString()

private fun prettyJson(json: String): String = JSONObject(json).toString(2)
