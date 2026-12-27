package com.kiyori.feature.chat.details

import com.kiyori.ui.components.KiyoriPopupMenu
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.converter.ExportFormat
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ConversationAuditEntity
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.kiyori.data.audit.ConversationAuditExportFormat
import com.kiyori.data.audit.ConversationAuditExportProgress
import com.kiyori.data.audit.ConversationAuditLoadedPayload
import com.kiyori.data.audit.ConversationAuditSearchMatch
import com.kiyori.data.audit.ConversationAuditSearchPage
import com.kiyori.data.audit.ConversationAuditSearchQuery
import com.kiyori.data.audit.searchFields
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriStatusBadge
import java.text.DateFormat
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private enum class ConversationDetailsTab {
    WORKBENCH, CHANGES, SQUAD, CONVERSATION, AUDIT,
}

private enum class AuditCategoryFilter {
    ALL,
    TOOL,
    PROVIDER,
    MESSAGE,
    ERROR,
    COMPACTION,
    BRANCH,
    HOOK,
    USER_NOTE,
    SYSTEM,
}

@Composable
private fun AuditCategoryFilter.labelText(): String = when (this) {
    AuditCategoryFilter.ALL -> stringResource(R.string.agent_center_all)
    AuditCategoryFilter.TOOL -> stringResource(R.string.audit_filter_tools)
    AuditCategoryFilter.PROVIDER -> stringResource(R.string.audit_filter_model)
    AuditCategoryFilter.MESSAGE -> stringResource(R.string.audit_filter_messages)
    AuditCategoryFilter.ERROR -> stringResource(R.string.audit_filter_errors)
    AuditCategoryFilter.COMPACTION -> "压缩"
    AuditCategoryFilter.BRANCH -> "分支"
    AuditCategoryFilter.HOOK -> "钩子"
    AuditCategoryFilter.USER_NOTE -> "备注"
    AuditCategoryFilter.SYSTEM -> "系统"
}

private fun ConversationAuditEventEntity.matchesAuditFilter(filter: AuditCategoryFilter): Boolean = when (filter) {
    AuditCategoryFilter.ALL -> true
    AuditCategoryFilter.TOOL -> category == "TOOL"
    AuditCategoryFilter.PROVIDER -> category == "PROVIDER"
    AuditCategoryFilter.MESSAGE -> category in setOf("MESSAGE", "REVISION", "SESSION")
    AuditCategoryFilter.ERROR -> category == "ERROR" || terminalState in setOf("FAILED", "INTERRUPTED")
    AuditCategoryFilter.COMPACTION -> category == "COMPACTION"
    AuditCategoryFilter.BRANCH -> category in setOf("BRANCH", "VARIANT")
    AuditCategoryFilter.HOOK -> category == "HOOK"
    AuditCategoryFilter.USER_NOTE -> category == "USER_NOTE"
    AuditCategoryFilter.SYSTEM -> category in setOf("INTEGRITY", "RECOVERY", "DELETION", "IMPORT_EXPORT")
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
    onExport: suspend (ConversationAuditExportFormat, (ConversationAuditExportProgress) -> Unit) -> Boolean,
    onAddAnnotation: suspend (String) -> Boolean,
    onClose: () -> Unit,
    isLoading: Boolean,
    loadError: String?,
    onRetryLoading: () -> Unit,
    modifier: Modifier = Modifier,
    isLoadingMessages: Boolean = isLoading,
    messagesLoadError: String? = loadError,
    maxContextTokens: Long = 0L,
    systemBackEnabled: Boolean = true,
    chatId: String? = null,
    workspaceRepository: com.kiyori.data.agent.ConversationWorkspaceRepository? = null,
    chatTitle: String? = null,
    chatCreatedAtMillis: Long? = null,
    chatUpdatedAtMillis: Long? = null,
    chatPinned: Boolean = false,
    chatLocked: Boolean = false,
    chatArchived: Boolean = false,
    onRenameChat: (suspend (String) -> Unit)? = null,
    onOpenWorkspace: (() -> Unit)? = null,
    onUnbindWorkspace: (suspend (workspace: String, env: String?) -> Unit)? = null,
    onSwitchWorkspace: (suspend (workspace: String, env: String?) -> Unit)? = null,
    onSelectSubagentChat: ((String) -> Unit)? = null,
    codeEditorSlot: (@Composable (code: String, fileName: String, onCodeChange: (String) -> Unit, modifier: Modifier) -> Unit)? = null,
    diffEditorSlot: (@Composable (fileName: String, diffCode: String, diffRowsEncoded: List<String>, modifier: Modifier) -> Unit)? = null,
    // 引擎卡片读取设备绑定与密钥。将其与工作台排版分开，允许独立预览不含引擎的会话。
    runtimeCard: @Composable (String) -> Unit = { id -> CodexWorkbenchRuntimeCard(chatId = id) },
) = key(chatId ?: audit?.chatId) {
    // 备注、消息草稿、搜索、导出弹窗和未完成的读操作必须随所属对话一并离开组合。
    val tabs = ConversationDetailsTab.entries
    var selectedKey by rememberSaveable(chatId) { mutableStateOf(ConversationDetailsTab.WORKBENCH.name) }
    val selected = tabs.firstOrNull { it.name == selectedKey } ?: ConversationDetailsTab.WORKBENCH
    val pagerState = rememberPagerState(
        initialPage = tabs.indexOf(selected).coerceAtLeast(0),
        pageCount = { tabs.size },
    )
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            val target = tabs.getOrNull(page) ?: return@collect
            if (selectedKey != target.name) {
                selectedKey = target.name
            }
        }
    }
    LaunchedEffect(selected) {
        if (selectedKey != selected.name) selectedKey = selected.name
        val targetIndex = tabs.indexOf(selected).coerceAtLeast(0)
        if (pagerState.currentPage != targetIndex && !pagerState.isScrollInProgress) {
            pagerState.scrollToPage(targetIndex)
        }
    }
    val settledTab = tabs.getOrElse(pagerState.settledPage) { selected }
    var raw by rememberSaveable(chatId) { mutableStateOf(false) }
    var auditSearchVisible by rememberSaveable(chatId) { mutableStateOf(false) }
    var messageSearchVisible by rememberSaveable(chatId) { mutableStateOf(false) }
    var showMessageExportDialog by rememberSaveable { mutableStateOf(false) }
    var auditMenuOpen by remember { mutableStateOf(false) }
    var auditInfo by rememberSaveable(chatId) { mutableStateOf(false) }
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
    val hasAuditWarning =
        audit != null && audit.completenessStatus !in setOf("COMPLETE", "IN_PROGRESS")

    val navigateBack: () -> Unit = {
        when {
            showMessageExportDialog -> showMessageExportDialog = false
            showExportDialog -> showExportDialog = false
            showAnnotationDialog -> closeNote()
            auditInfo -> auditInfo = false
            else -> onClose()
        }
    }

    BackHandler(enabled = systemBackEnabled, onBack = navigateBack)

    var latestMessage by rememberSaveable { mutableStateOf(false) }
    val resolvedChatId = chatId ?: audit?.chatId
    var auditScopeKey by rememberSaveable(resolvedChatId) { mutableStateOf(resolvedChatId.orEmpty()) }
    val auditWritable = auditScopeKey == resolvedChatId && audit != null && !isLoading && loadError == null

    val hasExportableMessages = remember(messages) {
        messages.any { it.sender == "user" || it.sender == "ai" }
    }

    val auditToolbarActions: @Composable RowScope.() -> Unit = {
        IconButton(
            onClick = { auditSearchVisible = !auditSearchVisible },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = stringResource(R.string.audit_toggle_search),
                tint = if (auditSearchVisible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Box {
            IconButton(
                onClick = { auditMenuOpen = true },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = stringResource(R.string.more),
                    tint = if (raw) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            KiyoriPopupMenu(
                expanded = auditMenuOpen,
                onDismissRequest = { auditMenuOpen = false },
                modifier = Modifier.widthIn(min = 236.dp, max = 280.dp),
            ) {
                AuditOverflowMenuItem(
                    icon = if (raw) Icons.Outlined.History else Icons.Outlined.DataObject,
                    tone = KiyoriSemanticTone.CYAN,
                    title = stringResource(
                        if (raw) R.string.audit_toggle_timeline_view else R.string.audit_toggle_raw_view
                    ),
                    subtitle = if (raw) "当前：原始事件视图" else "当前：时间线视图",
                    onClick = {
                        auditMenuOpen = false
                        raw = !raw
                    },
                )
                if (auditWritable) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                    AuditOverflowMenuItem(
                        icon = Icons.Outlined.Info,
                        tone = KiyoriSemanticTone.BLUE,
                        title = stringResource(R.string.agent_audit_info),
                        subtitle = completenessLabel(audit.completenessStatus),
                        onClick = {
                            auditMenuOpen = false
                            auditInfo = true
                        },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                    AuditOverflowMenuItem(
                        icon = Icons.AutoMirrored.Outlined.NoteAdd,
                        tone = KiyoriSemanticTone.PURPLE,
                        title = stringResource(R.string.conversation_audit_annotation_content_description),
                        subtitle = stringResource(R.string.conversation_audit_annotation_title),
                        onClick = {
                            auditMenuOpen = false
                            annotationFailed = false
                            showAnnotationDialog = true
                        },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                    AuditOverflowMenuItem(
                        icon = Icons.Outlined.FileDownload,
                        tone = KiyoriSemanticTone.GREEN,
                        title = stringResource(R.string.conversation_audit_export_content_description),
                        subtitle = stringResource(R.string.conversation_audit_export_ai_title),
                        onClick = {
                            auditMenuOpen = false
                            showExportDialog = true
                        },
                    )
                }
            }
        }
    }

    val appContext = LocalContext.current
    val squadCoordinator = remember(appContext) {
        runCatching {
            com.kiyori.runtime.extensions.plugins.subagent.SubagentRuntimeCoordinator.getInstance(appContext)
        }.getOrNull()
    }
    val squadLineage by remember(resolvedChatId, squadCoordinator) {
        squadCoordinator?.repository?.observeLineageForChat(resolvedChatId)
            ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = null)
    val activeSquadSnapshot = squadLineage?.takeIf { it.currentChatId == resolvedChatId }
    val allPendingSquadApprovals by remember(squadCoordinator) {
        squadCoordinator?.pendingApprovals ?: kotlinx.coroutines.flow.MutableStateFlow(emptyList())
    }.collectAsState()
    val hasSquadAttention = remember(activeSquadSnapshot, allPendingSquadApprovals) {
        val snap = activeSquadSnapshot ?: return@remember false
        snap.activeCount > 0 || allPendingSquadApprovals.any { it.rootChatId == snap.rootChatId }
    }
    val squadMemberScopes = remember(activeSquadSnapshot) {
        val snap = activeSquadSnapshot ?: return@remember emptyList<Pair<String, String>>()
        if (snap.totalCount == 0) return@remember emptyList<Pair<String, String>>()
        buildList {
            add(snap.rootChatId to "主控 · ${snap.rootTitle.take(10)}")
            snap.allNodes.forEachIndexed { idx, node ->
                val label = node.entity.agentName?.takeIf { it.isNotBlank() } ?: node.entity.taskLabel
                add(node.childChatId to "${buildSquadMemberBadge(false, node.entity.agentName, node.entity.taskLabel, idx)} · ${label.take(10)}")
            }
        }
    }
    // 「消息 / 审计」跨成员视角（仅在存在子智能体编队时展示，默认指向当前对话）
    var messageScopeChatId by rememberSaveable(resolvedChatId) { mutableStateOf(resolvedChatId ?: "") }
    LaunchedEffect(resolvedChatId) {
        messageScopeChatId = resolvedChatId.orEmpty()
        auditScopeKey = resolvedChatId.orEmpty()
    }
    var scopedExternalMessages by remember(resolvedChatId, messageScopeChatId) { mutableStateOf<List<ChatMessage>?>(null) }
    var scopedExternalMessagesLoading by remember(resolvedChatId, messageScopeChatId) { mutableStateOf(false) }
    LaunchedEffect(resolvedChatId, messageScopeChatId, settledTab) {
        if (settledTab != ConversationDetailsTab.CONVERSATION || messageScopeChatId.isBlank() || messageScopeChatId == resolvedChatId) {
            scopedExternalMessages = null
            scopedExternalMessagesLoading = false
            return@LaunchedEffect
        }
        scopedExternalMessagesLoading = true
        scopedExternalMessages = runCatching {
            withContext(Dispatchers.IO) { ChatHistoryManager.getInstance(appContext).loadChatMessages(messageScopeChatId) }
        }.getOrDefault(emptyList())
        scopedExternalMessagesLoading = false
    }
    var scopedExternalEvents by remember(resolvedChatId, auditScopeKey) { mutableStateOf<List<ConversationAuditEventEntity>?>(null) }
    var scopedExternalEventsLoading by remember(resolvedChatId, auditScopeKey) { mutableStateOf(false) }
    LaunchedEffect(resolvedChatId, auditScopeKey, settledTab, squadMemberScopes) {
        if (settledTab != ConversationDetailsTab.AUDIT || auditScopeKey.isBlank() || auditScopeKey == resolvedChatId) {
            scopedExternalEvents = null
            scopedExternalEventsLoading = false
            return@LaunchedEffect
        }
        scopedExternalEventsLoading = true
        scopedExternalEvents = runCatching {
            val auditRepo = com.kiyori.data.audit.ConversationAuditRepository.from(appContext)
            if (auditScopeKey == "__ALL_SQUAD__") {
                val ids = squadMemberScopes.map { it.first }
                auditRepo.getRecentEventsForChats(ids, limit = 250).sortedBy { it.occurredAt }
            } else {
                auditRepo.getEventPage(auditScopeKey, beforeSequenceExclusive = null, limit = 160)
                    .sortedBy { it.sequenceNumber }
            }
        }.getOrDefault(emptyList())
        scopedExternalEventsLoading = false
    }

    KiyoriSettingsTheme {
        val mistColors = kiyoriMistBackdropColors()
        com.kiyori.design.theme.KiyoriLiquidGlassBackdropBox(
            modifier = modifier.fillMaxSize(),
            content = {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                        .kiyoriMistBackdrop(mistColors, appearance = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current),
                )
            },
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            ) {
            Column(
                modifier = Modifier.fillMaxSize().imePadding(),
            ) {
                // 对话详情覆盖在全屏边到边画布上，顶部 5 页签胶囊必须避让状态栏与横向刘海安全区。
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    com.kiyori.ui.components.KiyoriGlassIconButton(
                        Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.app_content_navigate_back), navigateBack,
                    )
                    Column(
                        modifier =
                            Modifier
                                .weight(1f)
                                .wrapContentWidth()
                                .widthIn(max = 1080.dp)
                                .fillMaxWidth(),
                    ) {
                        WorkspaceTabs(
                            options = tabs,
                            selected = selected,
                            label = { tabLabel(it) },
                            badge = { tab ->
                                (tab == ConversationDetailsTab.AUDIT && hasAuditWarning) ||
                                    (tab == ConversationDetailsTab.SQUAD && hasSquadAttention)
                            },
                        ) { target ->
                            selectedKey = target.name
                            val index = tabs.indexOf(target).coerceAtLeast(0)
                            scope.launch { pagerState.animateScrollToPage(index) }
                        }
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .wrapContentWidth()
                            .widthIn(max = 1080.dp)
                            .fillMaxWidth(),
                ) {
                    val baseChildBack = systemBackEnabled && !showAnnotationDialog && !showExportDialog && !showMessageExportDialog && !auditInfo
                    val viewingExternalMessages = messageScopeChatId.isNotBlank() && messageScopeChatId != resolvedChatId
                    val viewingExternalAudit = auditScopeKey.isNotBlank() && auditScopeKey != resolvedChatId
                    val activeMessagesList = if (viewingExternalMessages) scopedExternalMessages.orEmpty() else messages
                    val activeEventsList = if (viewingExternalAudit) scopedExternalEvents.orEmpty() else events
                    val auditScopeOptions = remember(squadMemberScopes) {
                        if (squadMemberScopes.isEmpty()) emptyList()
                        else listOf("__ALL_SQUAD__" to "全编队时间线") + squadMemberScopes
                    }

                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxSize(),
                        key = { page -> tabs[page].name },
                    ) { page ->
                        val tab = tabs[page]
                        // 仅当前前台页启用子页 BackHandler，防止 beyondViewportPageCount 预加载页抢占返回键。
                        val pageBackEnabled = baseChildBack && pagerState.currentPage == page
                        val stateKey = when (tab) {
                            ConversationDetailsTab.AUDIT -> "audit:$auditScopeKey:$raw"
                            ConversationDetailsTab.CONVERSATION -> "messages:$messageScopeChatId"
                            else -> tab.name
                        }
                        tabState.SaveableStateProvider(stateKey) {
                            when (tab) {
                                ConversationDetailsTab.WORKBENCH ->
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        ConversationWorkbench(
                                            chatId = resolvedChatId,
                                            runtimeCard = runtimeCard,
                                            repository = workspaceRepository,
                                            messages = messages,
                                            model = providerModel,
                                            audit = audit,
                                            chatTitle = chatTitle,
                                            chatCreatedAtMillis = chatCreatedAtMillis,
                                            chatUpdatedAtMillis = chatUpdatedAtMillis,
                                            chatPinned = chatPinned,
                                            chatLocked = chatLocked,
                                            chatArchived = chatArchived,
                                            onRenameChat = onRenameChat,
                                            onOpenWorkspace = onOpenWorkspace,
                                            onUnbindWorkspace = onUnbindWorkspace,
                                            onSwitchWorkspace = onSwitchWorkspace,
                                            onSelectSubagentChat = onSelectSubagentChat,
                                        )
                                    }
                                ConversationDetailsTab.CHANGES ->
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        ConversationChangesTab(
                                            chatId = resolvedChatId,
                                            repository = workspaceRepository,
                                            auditEvents = events,
                                            onOpenWorkspace = onOpenWorkspace,
                                            onSwitchWorkspace = onSwitchWorkspace,
                                            codeEditorSlot = codeEditorSlot,
                                            diffEditorSlot = diffEditorSlot,
                                        )
                                    }
                                ConversationDetailsTab.SQUAD ->
                                    ConversationSquadTab(
                                        chatId = resolvedChatId,
                                        maxContextTokens = maxContextTokens,
                                        onSelectSubagentChat = onSelectSubagentChat,
                                        onLoadPayloads = onLoadPayloads,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                ConversationDetailsTab.CONVERSATION -> {
                                    val msgLoading = if (viewingExternalMessages) scopedExternalMessagesLoading else isLoadingMessages
                                    val msgError = if (viewingExternalMessages) null else messagesLoadError
                                    val msgUnavailable = msgLoading || msgError != null
                                    val noMsgSnapshot = activeMessagesList.none { it.sender == "user" || it.sender == "ai" }
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        if (msgLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                                        if (msgError != null && !msgLoading) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(max = 200.dp)
                                                    .verticalScroll(rememberScrollState())
                                                    .padding(16.dp),
                                            ) {
                                                WorkspaceProblem(msgError, R.string.conversation_audit_retry_payload, onRetryLoading)
                                            }
                                        }
                                        if (squadMemberScopes.isNotEmpty()) {
                                            Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
                                                Column {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        WorkspaceHorizontalFilters(
                                                            options = squadMemberScopes.map { it.first },
                                                            selected = messageScopeChatId.ifBlank { resolvedChatId.orEmpty() },
                                                            label = { id -> squadMemberScopes.firstOrNull { it.first == id }?.second ?: "当前" },
                                                            modifier = Modifier.weight(1f),
                                                            select = { messageScopeChatId = it },
                                                        )
                                                        if (viewingExternalMessages && onSelectSubagentChat != null) {
                                                            TextButton(
                                                                onClick = { onSelectSubagentChat(messageScopeChatId) },
                                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                            ) {
                                                                Text("进入对话", style = MaterialTheme.typography.labelSmall)
                                                            }
                                                        }
                                                    }
                                                    HorizontalDivider(
                                                        thickness = 0.5.dp,
                                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                                    )
                                                }
                                            }
                                        }
                                        if (!(msgUnavailable && noMsgSnapshot)) {
                                            AuditConversation(
                                                messages = activeMessagesList,
                                                isGenerating = isGenerating || msgUnavailable || viewingExternalMessages,
                                                onEditMessage = onEditMessage,
                                                systemBackEnabled = pageBackEnabled,
                                                showLatest = latestMessage,
                                                latestShown = { latestMessage = false },
                                                showSearchBar = messageSearchVisible,
                                                onToggleSearch = { messageSearchVisible = !messageSearchVisible },
                                                canExport = !viewingExternalMessages && hasExportableMessages,
                                                onOpenExport = { showMessageExportDialog = true },
                                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                                ConversationDetailsTab.AUDIT -> {
                                    val auditLoading = if (viewingExternalAudit) scopedExternalEventsLoading else isLoading
                                    val auditError = if (viewingExternalAudit) null else loadError
                                    val auditUnavailable = auditLoading || auditError != null
                                    val noAuditSnapshot = activeEventsList.isEmpty()
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        if (auditLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                                        if (auditError != null && !auditLoading) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(max = 200.dp)
                                                    .verticalScroll(rememberScrollState())
                                                    .padding(16.dp),
                                            ) {
                                                WorkspaceProblem(auditError, R.string.conversation_audit_retry_payload, onRetryLoading)
                                            }
                                        }
                                        if (auditScopeOptions.isNotEmpty()) {
                                            Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
                                                Column {
                                                    WorkspaceHorizontalFilters(
                                                        options = auditScopeOptions.map { it.first },
                                                        selected = auditScopeKey.ifBlank { resolvedChatId.orEmpty() },
                                                        label = { key -> auditScopeOptions.firstOrNull { it.first == key }?.second ?: "当前" },
                                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                                        select = { auditScopeKey = it },
                                                    )
                                                    HorizontalDivider(
                                                        thickness = 0.5.dp,
                                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                                    )
                                                }
                                            }
                                        }
                                        if (!(auditUnavailable && noAuditSnapshot)) {
                                            if (raw) {
                                                AuditRaw(
                                                    events = activeEventsList,
                                                    hasOlderEvents = !viewingExternalAudit && hasOlderEvents,
                                                    isLoadingOlderEvents = !viewingExternalAudit && isLoadingOlderEvents,
                                                    onLoadOlderEvents = onLoadOlderEvents,
                                                    showSearchBar = auditSearchVisible,
                                                    onSwitchToTimeline = { raw = false },
                                                    toolbarActions = auditToolbarActions,
                                                    systemBackEnabled = pageBackEnabled,
                                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                                )
                                            } else {
                                                AuditTimeline(
                                                    events = activeEventsList,
                                                    hasOlderEvents = !viewingExternalAudit && hasOlderEvents,
                                                    isLoadingOlderEvents = !viewingExternalAudit && isLoadingOlderEvents,
                                                    onLoadOlderEvents = onLoadOlderEvents,
                                                    onLoadPayloads = onLoadPayloads,
                                                    // 跨会话预览只搜索已加载事件，避免查询当前对话并混入无关结果。
                                                    onSearchEvents = if (!viewingExternalAudit) onSearchEvents else { query, _ ->
                                                        val search = ConversationAuditSearchQuery(query)
                                                        val hits = activeEventsList.mapNotNull { event ->
                                                            search.match(event.searchFields())?.let { ConversationAuditSearchMatch(event, it) }
                                                        }
                                                        ConversationAuditSearchPage(hits, activeEventsList.size, null)
                                                    },
                                                    showSearchBar = auditSearchVisible,
                                                    toolbarActions = auditToolbarActions,
                                                    systemBackEnabled = pageBackEnabled,
                                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    if (auditInfo && systemBackEnabled && audit != null) {
        KiyoriSettingsTheme {
            KiyoriAlertDialog(
                onDismissRequest = { auditInfo = false },
                title = { Text(stringResource(R.string.agent_audit_info)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        AuditHeader(
                            audit = audit,
                            messageCount = messages.count { it.sender == "user" || it.sender == "ai" },
                            storedPayloadBytes = storedPayloadBytes,
                            providerModel = providerModel,
                        )
                    }
                },
                confirmButton = {
                    TextButton({ auditInfo = false }) { Text(stringResource(R.string.close)) }
                },
            )
        }
    }
    if (showExportDialog && systemBackEnabled) {
        KiyoriSettingsTheme {
            ExportConversationDialog(
                onDismiss = { showExportDialog = false },
                onExport = onExport,
            )
        }
    }
    if (showMessageExportDialog && systemBackEnabled) {
        KiyoriSettingsTheme {
            ExportMessagesDialog(
                chatId = chatId ?: audit?.chatId,
                chatTitle = chatTitle,
                messages = messages,
                onDismiss = { showMessageExportDialog = false },
            )
        }
    }

    if (annotationDiscard && systemBackEnabled) {
        DiscardWorkspaceChanges({
            annotationDiscard = false
            annotationText = ""
            showAnnotationDialog = false
        }) { annotationDiscard = false }
    }
    if (showAnnotationDialog && systemBackEnabled && !annotationDiscard) {
        KiyoriSettingsTheme {
            AuditTextEditor(
                title = R.string.conversation_audit_annotation_title,
                label = R.string.conversation_audit_annotation_content,
                description = R.string.conversation_audit_annotation_description,
                confirmLabel = R.string.conversation_audit_annotation_append,
                value = annotationText,
                onValueChange = {
                    annotationText = it
                    annotationFailed = false
                },
                error =
                    if (annotationFailed) {
                        stringResource(
                            R.string.workspace_save_failed,
                            stringResource(R.string.conversation_audit_annotation_content),
                        )
                    } else null,
                busy = isAddingAnnotation,
                canSubmit = annotationText.isNotBlank(),
                onDismiss = ::closeNote,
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
}

@Composable
private fun AuditHeader(
    audit: ConversationAuditEntity,
    messageCount: Int,
    storedPayloadBytes: Long,
    providerModel: String?,
) {
    val scheme = MaterialTheme.colorScheme
    val status = audit.completenessStatus
    val statusColor =
        when (status) {
            "COMPLETE" -> KiyoriSemanticTone.GREEN.resolveColors().icon
            "IN_PROGRESS" -> scheme.primary
            "PARTIAL", "BASIC" -> KiyoriSemanticTone.ORANGE.resolveColors().icon
            else -> scheme.error
        }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = KiyoriUiShapes.control,
            color = scheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector =
                        when (status) {
                            "COMPLETE" -> Icons.Outlined.CheckCircle
                            "IN_PROGRESS" -> Icons.Outlined.Schedule
                            else -> Icons.Outlined.WarningAmber
                        },
                    contentDescription = null,
                    tint = statusColor,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(completenessLabel(status), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    WorkspaceMeta(
                        stringResource(
                            R.string.conversation_audit_header_counts,
                            audit.eventCount,
                            messageCount,
                            Formatter.formatFileSize(LocalContext.current, storedPayloadBytes),
                        ),
                    )
                }
            }
        }
        HorizontalDivider(color = scheme.outlineVariant)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text =
                        stringResource(
                            R.string.conversation_audit_header_runtime_compact,
                            providerModel ?: stringResource(R.string.conversation_audit_provider_not_recorded),
                            audit.chainHeadSha256.takeIf(String::isNotBlank)
                                ?: stringResource(R.string.conversation_audit_chain_pending),
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                audit.lastFailureCode?.let { failure ->
                    Text(
                        text = stringResource(R.string.conversation_audit_last_failure, failure),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.error,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AuditSectionToolbar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: Int,
    matchingCount: Int?,
    totalCount: Int,
    expanded: Boolean,
    onExpandAll: () -> Unit,
    onCollapseAll: () -> Unit,
    loadedOnly: Boolean = false,
    showSearch: Boolean = true,
    sortDescending: Boolean? = null,
    onToggleSortOrder: (() -> Unit)? = null,
    leadingBadge: (@Composable () -> Unit)? = null,
    trailingActions: (@Composable RowScope.() -> Unit)? = null,
    filters: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showSearch || query.isNotEmpty()) {
            WorkspaceSearch(query, placeholder, limit = Int.MAX_VALUE, change = onQueryChange)
        }
        if (filters != null) {
            filters()
        }
        // 大字号和原始记录模式下，固定按钮会把匹配数挤到零宽。保留完整摘要，操作组整体换行。
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (leadingBadge != null) {
                    leadingBadge()
                }
                if (matchingCount == null) {
                    LinearProgressIndicator(Modifier.width(72.dp))
                } else {
                    Text(
                        text =
                            stringResource(
                                if (loadedOnly) R.string.conversation_audit_loaded_match_count
                                else R.string.conversation_audit_match_count,
                                matchingCount,
                                totalCount,
                            ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (sortDescending != null && onToggleSortOrder != null) {
                    WorkspaceSortOrderPill(
                        descending = sortDescending,
                        onClick = onToggleSortOrder,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                IconButton(
                    onClick = if (expanded) onCollapseAll else onExpandAll,
                    enabled = matchingCount != null && matchingCount > 0,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore,
                        contentDescription =
                            stringResource(
                                if (expanded) R.string.conversation_audit_collapse_all
                                else R.string.conversation_audit_expand_all,
                            ),
                        modifier = Modifier.size(18.dp),
                    )
                }
                trailingActions?.invoke(this)
            }
        }
    }
}

@Composable
internal fun WorkspaceSortOrderPill(
    descending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.pill,
        color = if (descending) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 0.75.dp,
            color = if (descending) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            },
        ),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.SwapVert,
                contentDescription = null,
                tint = if (descending) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(
                    if (descending) R.string.sort_order_descending else R.string.sort_order_ascending
                ),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (descending) FontWeight.SemiBold else FontWeight.Medium,
                color = if (descending) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun AuditExpansionIcon(expanded: Boolean) {
    Icon(
        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
        contentDescription = stringResource(if (expanded) R.string.collapse else R.string.expand),
        modifier = Modifier.size(20.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AuditTimeline(
    events: List<ConversationAuditEventEntity>,
    hasOlderEvents: Boolean,
    isLoadingOlderEvents: Boolean,
    onLoadOlderEvents: () -> Unit,
    onLoadPayloads: suspend (eventId: String) -> List<ConversationAuditLoadedPayload>,
    onSearchEvents: suspend (String, Long?) -> ConversationAuditSearchPage,
    showSearchBar: Boolean,
    toolbarActions: @Composable RowScope.() -> Unit,
    systemBackEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var categoryFilter by rememberSaveable { mutableStateOf(AuditCategoryFilter.ALL) }
    var sortDescending by rememberSaveable { mutableStateOf(false) }
    val search = rememberConversationAuditSearch(query.trim(), onSearchEvents)
    val searching = query.isNotBlank()
    val matches = remember(search.matches) { search.matches.associateBy { it.event.eventId } }
    val baseEvents =
        if (searching) {
            remember(matches) {
                val hits = matches.values.map { it.event }
                if (hits.any { it.chatId != hits.first().chatId }) hits.sortedBy { it.occurredAt }
                else hits.sortedBy { it.sequenceNumber }
            }
        } else {
            events
        }
    val categoryCounts = remember(baseEvents) {
        AuditCategoryFilter.entries.associateWith { filter ->
            baseEvents.count { it.matchesAuditFilter(filter) }
        }
    }
    val visibleFilters = remember(categoryCounts, categoryFilter) {
        val core = setOf(
            AuditCategoryFilter.ALL,
            AuditCategoryFilter.TOOL,
            AuditCategoryFilter.PROVIDER,
            AuditCategoryFilter.MESSAGE,
            AuditCategoryFilter.ERROR,
        )
        AuditCategoryFilter.entries.filter { filter ->
            filter in core || filter == categoryFilter || (categoryCounts[filter] ?: 0) > 0
        }
    }
    val filteredAsc =
        remember(baseEvents, categoryFilter) {
            if (categoryFilter == AuditCategoryFilter.ALL) baseEvents
            else baseEvents.filter { it.matchesAuditFilter(categoryFilter) }
        }
    val filtered = remember(filteredAsc, sortDescending) {
        if (sortDescending) filteredAsc.asReversed() else filteredAsc
    }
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
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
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

    BackHandler(
        enabled =
            systemBackEnabled &&
                (expandedEventIds.isNotEmpty() || query.isNotBlank() || categoryFilter != AuditCategoryFilter.ALL),
    ) {
        when {
            expandedEventIds.isNotEmpty() -> expandedEventIds = emptySet()
            query.isNotBlank() -> query = ""
            else -> categoryFilter = AuditCategoryFilter.ALL
        }
    }

    LaunchedEffect(timeline, sortDescending) {
        snapshotFlow {
            if (sortDescending) timeline.canScrollBackward else timeline.canScrollForward
        }.collect { if (!it) unreadEventCount = 0 }
    }
    LaunchedEffect(searching, categoryFilter, sortDescending, events.lastOrNull()?.sequenceNumber, filtered.size) {
        if (searching || categoryFilter != AuditCategoryFilter.ALL) return@LaunchedEffect
        val currentLastSequence = events.lastOrNull()?.sequenceNumber ?: 0L
        val newCount =
            if (previousLastSequence == 0L) {
                events.size
            } else {
                events.count { event -> event.sequenceNumber > previousLastSequence }
            }
        val newMatchingCount = filtered.count { it.sequenceNumber > previousLastSequence }
        if (sortDescending) {
            val firstVisible = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.index
            val wasAtNewest = previousLastSequence == 0L || firstVisible == null || firstVisible <= newMatchingCount + 1
            if (filtered.isNotEmpty() && (previousLastSequence == 0L || newCount > 0 && wasAtNewest)) {
                listState.scrollToItem(0)
                unreadEventCount = 0
            } else if (newCount > 0) {
                unreadEventCount += newMatchingCount
            }
        } else {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            val lastContentIndex = (filtered.lastIndex + olderItemCount).coerceAtLeast(0)
            val wasAtBottom =
                previousLastSequence == 0L || lastVisible == null || lastVisible >= lastContentIndex - newMatchingCount - 1
            if (filtered.isNotEmpty() && (previousLastSequence == 0L || newCount > 0 && wasAtBottom)) {
                listState.scrollToItem(lastContentIndex)
                unreadEventCount = 0
            } else if (newCount > 0) {
                unreadEventCount += newMatchingCount
            }
        }
        previousLastSequence = currentLastSequence
    }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
            Column {
                AuditSectionToolbar(
                    query = query,
                    onQueryChange = {
                        query = it
                        expandedEventIds = emptySet()
                    },
                    placeholder = R.string.conversation_audit_search_timeline,
                    showSearch = showSearchBar,
                    sortDescending = sortDescending,
                    onToggleSortOrder = {
                        sortDescending = !sortDescending
                        listState.requestScrollToItem(0)
                    },
                    filters = {
                        WorkspaceHorizontalFilters(
                            options = visibleFilters,
                            selected = categoryFilter,
                            label = { filter ->
                                val count = categoryCounts[filter] ?: 0
                                val text = filter.labelText()
                                if (count > 0) "$text ($count)" else text
                            },
                        ) {
                            categoryFilter = it
                            expandedEventIds = emptySet()
                        }
                    },
                    trailingActions = toolbarActions,
                    matchingCount = filtered.size,
                    totalCount = if (searching) search.scannedCount else events.size,
                    loadedOnly = !searching,
                    expanded = filtered.isNotEmpty() && filtered.all { it.eventId in expandedEventIds },
                    onExpandAll = { expandedEventIds = expandedEventIds + filtered.map { it.eventId } },
                    onCollapseAll = { expandedEventIds = expandedEventIds - filtered.map { it.eventId }.toSet() },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
            ) {
                if (searching) {
                    item(key = "search:scope") {
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surface,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text =
                                        stringResource(
                                            if (search.error) R.string.conversation_audit_search_failed
                                            else R.string.conversation_audit_search_scope,
                                        ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color =
                                        if (search.error) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (search.loading) {
                                    Text(
                                        stringResource(R.string.conversation_audit_search_running),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                } else if (search.hasMore || search.error) {
                                    TextButton(onClick = { search.request++ }) {
                                        Text(
                                            stringResource(
                                                if (search.error) R.string.conversation_audit_retry_payload
                                                else R.string.conversation_audit_search_more,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (!sortDescending && !searching && (hasOlderEvents || isLoadingOlderEvents)) {
                    item(key = "older") {
                        LoadOlderEvents(isLoadingOlderEvents, onLoadOlderEvents)
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        Box(Modifier.padding(16.dp)) {
                            when {
                                (searching && !search.error && !search.loading && !search.hasMore) ||
                                    categoryFilter != AuditCategoryFilter.ALL ->
                                    ResetResults {
                                        query = ""
                                        categoryFilter = AuditCategoryFilter.ALL
                                    }
                                !searching && !hasOlderEvents && !isLoadingOlderEvents ->
                                    KiyoriStateMessage(
                                        stringResource(R.string.conversation_audit_empty),
                                        icon = Icons.Outlined.History,
                                    )
                            }
                        }
                    }
                }
                items(filtered, key = { "event:" + it.eventId }) { event ->
                    AuditEventRow(
                        event = event,
                        searchExcerpt = matches[event.eventId]?.excerpt,
                        searchQuery = query.takeIf { searching },
                        expanded = event.eventId in expandedEventIds,
                        loading = loadingPayloads[event.eventId] == true,
                        payloads = loadedPayloads[event.eventId],
                        payloadError = payloadErrors[event.eventId],
                        onRequestPayloads = { requestPayloads(event.eventId) },
                        onReleasePayloads = { releasePayloads(event.eventId) },
                        onClick = {
                            expandedEventIds =
                                if (event.eventId in expandedEventIds) expandedEventIds - event.eventId
                                else expandedEventIds + event.eventId
                        },
                    )
                }
                if (sortDescending && !searching && (hasOlderEvents || isLoadingOlderEvents)) {
                    item(key = "older") {
                        LoadOlderEvents(isLoadingOlderEvents, onLoadOlderEvents)
                    }
                }
            }
            KiyoriLazyListScrollHandle(
                listState = listState,
                modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
            )
            if (unreadEventCount > 0 && !searching) {
                val colors = LocalKiyoriSettingsColors.current
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                    shape = KiyoriUiShapes.pill,
                    color = colors.accent,
                    shadowElevation = 4.dp,
                    onClick = {
                        scope.launch {
                            if (filtered.isNotEmpty()) {
                                listState.animateScrollToItem(
                                    if (sortDescending) 0 else filtered.lastIndex + olderItemCount
                                )
                            }
                            unreadEventCount = 0
                        }
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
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

private fun auditCategoryVisual(event: ConversationAuditEventEntity): Pair<ImageVector, KiyoriSemanticTone> =
    when (event.category) {
        "TOOL" -> Icons.Outlined.Build to KiyoriSemanticTone.CYAN
        "SESSION", "MESSAGE", "REVISION" -> Icons.Outlined.Forum to KiyoriSemanticTone.BLUE
        "PROVIDER", "VARIANT", "HOOK" -> Icons.Outlined.AutoAwesome to KiyoriSemanticTone.PURPLE
        "ERROR" -> Icons.Outlined.ErrorOutline to KiyoriSemanticTone.ORANGE
        "BRANCH" -> Icons.Outlined.AccountTree to KiyoriSemanticTone.CYAN
        "COMPACTION" -> Icons.Outlined.Compress to KiyoriSemanticTone.PURPLE
        "USER_NOTE" -> Icons.Outlined.StickyNote2 to KiyoriSemanticTone.GREEN
        "INTEGRITY" -> Icons.Outlined.VerifiedUser to KiyoriSemanticTone.GREEN
        "IMPORT_EXPORT" -> Icons.Outlined.Inventory2 to KiyoriSemanticTone.BLUE
        else -> Icons.Outlined.History to KiyoriSemanticTone.BLUE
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
    val (icon, tone) = remember(event.category, event.eventType) { auditCategoryVisual(event) }
    WorkspaceExpandableRow(
        expanded = expanded,
        toggle = onClick,
        header = {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 34.dp,
                iconSize = 18.dp,
                shape = KiyoriUiShapes.small,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = auditCategory(event),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatTime(event.occurredAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                WorkspaceCopyButton(
                    textToCopy = event.summary,
                    contentDescription = stringResource(R.string.copy),
                )
            }
            Surface(
                shape = KiyoriUiShapes.small,
                color = scheme.surfaceContainerLow,
            ) {
                Text(
                    text = "#" + event.sequenceNumber,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        },
    ) {
        val summary: @Composable () -> Unit = {
            Text(
                text = event.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (searchExcerpt != null && searchExcerpt != event.summary) {
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = scheme.primaryContainer.copy(alpha = 0.35f),
                ) {
                    Text(
                        text = searchExcerpt,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.primary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                    )
                }
            }
        }
        if (expanded) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { summary() }
            }
        } else {
            summary()
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (event.visibility == "TOMBSTONE") {
                KiyoriStatusBadge(
                    label = stringResource(R.string.removed),
                    containerColor = scheme.errorContainer,
                    contentColor = scheme.onErrorContainer,
                )
            }
            event.terminalState?.let { terminal ->
                val label =
                    when (terminal) {
                        "COMPLETED" -> stringResource(R.string.agent_event_completed)
                        "FAILED" -> stringResource(R.string.failed)
                        "CANCELLED" -> stringResource(R.string.agent_task_cancelled)
                        "INTERRUPTED" -> stringResource(R.string.agent_event_interrupted)
                        else -> terminal
                    }
                val (bg, fg) =
                    when (terminal) {
                        "FAILED", "INTERRUPTED" -> scheme.errorContainer to scheme.onErrorContainer
                        "COMPLETED" -> {
                            val green = KiyoriSemanticTone.GREEN.resolveColors()
                            green.container to green.icon
                        }
                        else -> scheme.surfaceContainerHigh to scheme.onSurfaceVariant
                    }
                KiyoriStatusBadge(label = label, containerColor = bg, contentColor = fg)
            }
        }
        if (expanded) {
            Surface(shape = KiyoriUiShapes.control, color = scheme.surfaceContainerLow) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        loading || (payloads == null && payloadError == null) ->
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        payloadError != null ->
                            WorkspaceProblem(
                                stringResource(R.string.conversation_audit_payload_load_failed, payloadError),
                                R.string.conversation_audit_retry_payload,
                                onRequestPayloads,
                            )
                        payloads.isNullOrEmpty() ->
                            WorkspaceMeta(stringResource(R.string.conversation_audit_no_payload))
                        else ->
                            payloads.forEach { payload ->
                                val decoded =
                                    remember(payload) {
                                        if (payload.encoding == "utf-8") payload.bytes.toString(Charsets.UTF_8) else null
                                    }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text =
                                            stringResource(
                                                R.string.conversation_audit_payload_metadata,
                                                payload.ordinal,
                                                payload.label,
                                                payload.mediaType,
                                                payload.bytes.size,
                                            ),
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (decoded != null) {
                                        WorkspaceCopyButton(
                                            textToCopy = decoded,
                                            contentDescription = stringResource(R.string.copy),
                                        )
                                    }
                                }
                                if (decoded != null) {
                                    SelectionContainer {
                                        AuditPagedText(decoded, searchQuery)
                                    }
                                } else {
                                    WorkspaceMeta(stringResource(R.string.conversation_audit_binary_payload))
                                }
                            }
                    }
                    var identifiers by remember(event.eventId) { mutableStateOf(false) }
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                    TextButton({ identifiers = !identifiers }) {
                        Text(stringResource(R.string.details))
                        AuditExpansionIcon(identifiers)
                    }
                    if (identifiers) {
                        SelectionContainer {
                            Text(
                                text =
                                    "category=${event.category}\n" +
                                        "eventType=${event.eventType}\n" +
                                        "terminalState=${event.terminalState ?: "—"}\n" +
                                        "eventId=${event.eventId}\n" +
                                        "actor=${event.actor}\n" +
                                        "localExecutionId=${event.localExecutionId ?: "—"}\n" +
                                        "providerCallId=${event.providerCallId ?: "—"}\n" +
                                        "parentEventId=${event.parentEventId ?: "—"}\n" +
                                        "occurredAt=${Instant.ofEpochMilli(event.occurredAt)}\n" +
                                        "eventSha256=${event.eventSha256}\n" +
                                        "previousEventSha256=${event.previousEventSha256}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = scheme.onSurfaceVariant,
                            )
                        }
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
    showSearchBar: Boolean,
    onSwitchToTimeline: () -> Unit,
    toolbarActions: @Composable RowScope.() -> Unit,
    systemBackEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var sortDescending by rememberSaveable { mutableStateOf(false) }
    var expandedEventIds by remember { mutableStateOf(emptySet<String>()) }
    val term = query.trim()
    val list = rememberLazyListState()
    // 未搜索时只序列化当前可见事件。全文过滤在后台执行；更换查询时不发布旧结果。
    val filteredAsc =
        if (term.isEmpty()) events
        else key(term, events) {
            produceState<List<ConversationAuditEventEntity>?>(null) {
                value =
                    withContext(Dispatchers.Default) {
                        events.filter { event ->
                            ensureActive()
                            event.summary.contains(term, true) ||
                                event.eventType.contains(term, true) ||
                                eventToJson(event).contains(term, true)
                        }
                    }
            }.value
        }
    val filtered = remember(filteredAsc, sortDescending) {
        filteredAsc?.let { items -> if (sortDescending) items.asReversed() else items }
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
        Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
            Column {
                AuditSectionToolbar(
                    query = query,
                    onQueryChange = ::update,
                    placeholder = R.string.conversation_audit_search_raw,
                    matchingCount = filtered?.size,
                    totalCount = events.size,
                    loadedOnly = true,
                    showSearch = showSearchBar,
                    leadingBadge = {
                        Surface(
                            onClick = onSwitchToTimeline,
                            shape = KiyoriUiShapes.pill,
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        ) {
                            Text(
                                text = "原始 JSON",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    },
                    trailingActions = toolbarActions,
                    sortDescending = sortDescending,
                    onToggleSortOrder = {
                        sortDescending = !sortDescending
                        list.requestScrollToItem(0)
                    },
                    expanded = !filtered.isNullOrEmpty() && filtered.all { it.eventId in expandedEventIds },
                    onExpandAll = { expandedEventIds = filtered.orEmpty().mapTo(mutableSetOf()) { it.eventId } },
                    onCollapseAll = { expandedEventIds = emptySet() },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
        if (filtered == null) return@Column
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
            ) {
                if (!sortDescending && (hasOlderEvents || isLoadingOlderEvents)) {
                    item(key = "older") {
                        LoadOlderEvents(isLoadingOlderEvents, onLoadOlderEvents)
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        Box(Modifier.padding(16.dp)) {
                            when {
                                hasOlderEvents || isLoadingOlderEvents ->
                                    KiyoriStateMessage(stringResource(R.string.conversation_audit_no_loaded_matches))
                                events.isEmpty() ->
                                    KiyoriStateMessage(stringResource(R.string.conversation_audit_empty), icon = Icons.Outlined.History)
                                else -> ResetResults { update("") }
                            }
                        }
                    }
                }
                items(filtered, key = { it.eventId }) { event ->
                    val expanded = event.eventId in expandedEventIds
                    val json = remember(event) { eventToJson(event) }
                    val formatted = remember(json, expanded) { if (expanded) prettyJson(json) else null }
                    WorkspaceExpandableRow(
                        expanded = expanded,
                        toggle = {
                            expandedEventIds =
                                if (expanded) expandedEventIds - event.eventId else expandedEventIds + event.eventId
                        },
                        header = {
                            Surface(
                                shape = KiyoriUiShapes.small,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = "#" + event.sequenceNumber,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                            Text(
                                text = "${event.category} / ${event.eventType}",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (expanded && formatted != null) {
                                WorkspaceCopyButton(
                                    textToCopy = formatted,
                                    contentDescription = stringResource(R.string.copy),
                                )
                            }
                        },
                    ) {
                        if (expanded && formatted != null) {
                            SelectionContainer { AuditPagedText(formatted, term) }
                        } else {
                            Text(
                                text = highlightFirstMatch(messageExcerpt(json, term), term),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (sortDescending && (hasOlderEvents || isLoadingOlderEvents)) {
                    item(key = "older") {
                        LoadOlderEvents(isLoadingOlderEvents, onLoadOlderEvents)
                    }
                }
            }
            KiyoriLazyListScrollHandle(
                listState = list,
                modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun LoadOlderEvents(loading: Boolean, load: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Surface(
            onClick = load,
            enabled = !loading,
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.control,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text =
                        stringResource(
                            if (loading) R.string.conversation_audit_loading_older
                            else R.string.conversation_audit_load_older,
                        ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun AuditOverflowMenuItem(
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.control)
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        KiyoriSemanticIconBadge(
            imageVector = icon,
            tone = tone,
            contentDescription = null,
            containerSize = 32.dp,
            iconSize = 17.dp,
            shape = KiyoriUiShapes.small,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ExportMessagesDialog(
    chatId: String?,
    chatTitle: String?,
    messages: List<ChatMessage>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalKiyoriSettingsColors.current
    var isExporting by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    val visibleMessages = remember(messages) {
        messages.filter { it.sender == "user" || it.sender == "ai" }
    }

    val exportFailed = stringResource(R.string.conversation_audit_export_failed_retry)
    val copiedToClipboard = stringResource(R.string.copied_to_clipboard)

    fun exportToDownloads(format: ExportFormat) {
        val cid = chatId?.takeIf { it.isNotBlank() }
        if (isExporting || cid == null) return
        isExporting = true
        statusText = null
        isError = false
        scope.launch {
            try {
                val result = ChatHistoryManager.getInstance(context).exportChatHistoriesToDownloads(
                    selectedChatIds = setOf(cid),
                    format = format,
                    onProgress = null,
                )
                if (result != null) {
                    statusText = result.filePath
                    isError = false
                } else {
                    statusText = exportFailed
                    isError = true
                }
            } catch (error: Exception) {
                AppLogger.e("ConversationDetails", "Export chat messages failed", error)
                statusText = error.message ?: exportFailed
                isError = true
            } finally {
                isExporting = false
            }
        }
    }

    KiyoriAlertDialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Outlined.FileDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(stringResource(R.string.export)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExportOption(
                    enabled = !isExporting && !chatId.isNullOrBlank(),
                    icon = Icons.Outlined.Description,
                    tone = KiyoriSemanticTone.BLUE,
                    title = "Markdown (.md)",
                    description = chatTitle?.takeIf { it.isNotBlank() } ?: "${visibleMessages.size} 条消息",
                    onClick = { exportToDownloads(ExportFormat.MARKDOWN) },
                )
                ExportOption(
                    enabled = !isExporting && !chatId.isNullOrBlank(),
                    icon = Icons.Outlined.Forum,
                    tone = KiyoriSemanticTone.GREEN,
                    title = "纯文本 (.txt)",
                    description = "简洁纯文本对话记录",
                    onClick = { exportToDownloads(ExportFormat.TXT) },
                )
                ExportOption(
                    enabled = !isExporting && !chatId.isNullOrBlank(),
                    icon = Icons.Outlined.DataObject,
                    tone = KiyoriSemanticTone.ORANGE,
                    title = "JSON (.json)",
                    description = "结构化完整数据，支持备份导入",
                    onClick = { exportToDownloads(ExportFormat.JSON) },
                )
                ExportOption(
                    enabled = !isExporting && !chatId.isNullOrBlank(),
                    icon = Icons.Outlined.Language,
                    tone = KiyoriSemanticTone.PURPLE,
                    title = "HTML (.html)",
                    description = "浏览器直接打开阅读排版",
                    onClick = { exportToDownloads(ExportFormat.HTML) },
                )
                ExportOption(
                    enabled = !isExporting && visibleMessages.isNotEmpty(),
                    icon = Icons.Outlined.ContentCopy,
                    tone = KiyoriSemanticTone.CYAN,
                    title = stringResource(R.string.copy_content),
                    description = "复制 Markdown 对话全文到剪贴板",
                    onClick = {
                        val markdown = buildString {
                            if (!chatTitle.isNullOrBlank()) {
                                appendLine("# $chatTitle")
                                appendLine()
                            }
                            visibleMessages.forEach { msg ->
                                val speaker = if (msg.sender == "user") "User" else (msg.roleName.ifBlank { "AI" })
                                appendLine("## $speaker")
                                appendLine(msg.content)
                                appendLine()
                            }
                        }.trimEnd()
                        context.copyPlainTextToClipboard(chatTitle ?: "Conversation", markdown)
                        statusText = copiedToClipboard
                        isError = false
                    },
                )
                if (isExporting) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                statusText?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) MaterialTheme.colorScheme.error else colors.accent,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !isExporting, onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

@Composable
private fun ExportConversationDialog(
    onDismiss: () -> Unit,
    onExport: suspend (ConversationAuditExportFormat, (ConversationAuditExportProgress) -> Unit) -> Boolean,
) {
    val colors = LocalKiyoriSettingsColors.current
    var isExporting by remember { mutableStateOf(false) }
    var exportFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val updates = remember { MutableStateFlow<ConversationAuditExportProgress>(ConversationAuditExportProgress.Preparing) }
    val progress by updates.collectAsState()
    var job by remember { mutableStateOf<Job?>(null) }
    var cancelling by remember { mutableStateOf(false) }
    fun export(format: ConversationAuditExportFormat) {
        if (isExporting) return
        isExporting = true
        exportFailed = false
        updates.value = ConversationAuditExportProgress.Preparing
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (onExport(format) { updates.value = it }) onDismiss() else exportFailed = true
            } finally {
                isExporting = false
                cancelling = false
            }
        }
    }
    KiyoriAlertDialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Outlined.FileDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(stringResource(R.string.conversation_audit_export_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.conversation_audit_export_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                ExportOption(
                    enabled = !isExporting,
                    icon = Icons.Outlined.Description,
                    tone = KiyoriSemanticTone.BLUE,
                    title = stringResource(R.string.conversation_audit_export_ai_title),
                    description = stringResource(R.string.conversation_audit_export_ai_description),
                    onClick = { export(ConversationAuditExportFormat.AI_DIAGNOSTICS_MARKDOWN) },
                )
                ExportOption(
                    enabled = !isExporting,
                    icon = Icons.Outlined.Inventory2,
                    tone = KiyoriSemanticTone.PURPLE,
                    title = stringResource(R.string.conversation_audit_export_package_title),
                    description = stringResource(R.string.conversation_audit_export_package_description),
                    onClick = { export(ConversationAuditExportFormat.COMPLETE_AUDIT_PACKAGE) },
                )
                if (isExporting) {
                    val phase = progress
                    val label = when (phase) {
                        ConversationAuditExportProgress.Preparing -> stringResource(R.string.conversation_audit_export_preparing)
                        is ConversationAuditExportProgress.Verifying -> stringResource(
                            R.string.conversation_audit_export_verifying, phase.completed, phase.total,
                        )
                        ConversationAuditExportProgress.Writing -> stringResource(R.string.conversation_audit_export_writing)
                        ConversationAuditExportProgress.Publishing -> stringResource(R.string.conversation_audit_export_publishing)
                    }
                    Text(
                        text = if (cancelling) stringResource(R.string.conversation_audit_export_cancelling) else label,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.secondaryText,
                    )
                    if (!cancelling && phase is ConversationAuditExportProgress.Verifying && phase.total > 0) {
                        LinearProgressIndicator(
                            progress = { phase.completed.toFloat() / phase.total },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                if (exportFailed) {
                    Text(
                        text = stringResource(R.string.conversation_audit_export_failed_retry),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isExporting || (!cancelling && progress != ConversationAuditExportProgress.Publishing),
                onClick = {
                    if (isExporting) {
                        // Read the latest value even before the next Compose frame.
                        if (updates.value != ConversationAuditExportProgress.Publishing) {
                            cancelling = true
                            job?.cancel()
                        }
                    } else onDismiss()
                },
            ) {
                Text(stringResource(if (isExporting) R.string.conversation_audit_export_cancel else R.string.cancel))
            }
        },
    )
}

@Composable
private fun ExportOption(
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    title: String,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
        shape = KiyoriUiShapes.control,
        color = colors.pageBackground,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 36.dp,
                iconSize = 18.dp,
                shape = KiyoriUiShapes.small,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.primaryText)
                Text(description, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
            }
        }
    }
}

/** 两种长文输入复用同一独立窗口。键盘改变可用高度时正文可滚动，确认操作始终留在窗口内。 */
@Composable
internal fun AuditTextEditor(
    title: Int,
    label: Int,
    description: Int,
    confirmLabel: Int,
    value: String,
    onValueChange: (String) -> Unit,
    error: String?,
    busy: Boolean,
    canSubmit: Boolean,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    onSubmit: () -> Unit,
) {
    Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = com.kiyori.design.theme.kiyoriMistBackdropColors().sheetFill) {
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .wrapContentWidth()
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
            ) {
                Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(title),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (subtitle != null) WorkspaceMeta(subtitle)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    }
                }
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    WorkspaceSectionCard {
                        WorkspaceMeta(stringResource(description))
                        KiyoriOutlinedTextField(
                            value = value,
                            onValueChange = onValueChange,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 420.dp),
                            enabled = !busy,
                            label = { Text(stringResource(label)) },
                            minLines = 4,
                        )
                        if (error != null) {
                            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                        FlowRow(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        ) {
                            TextButton(onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) }
                            Button(onSubmit, enabled = canSubmit && !busy) {
                                Text(stringResource(if (busy) R.string.processing else confirmLabel))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun tabLabel(tab: ConversationDetailsTab): String =
    when (tab) {
        ConversationDetailsTab.WORKBENCH -> stringResource(R.string.workbench_tab_label)
        ConversationDetailsTab.CHANGES -> stringResource(R.string.changes_tab_label)
        ConversationDetailsTab.SQUAD -> stringResource(R.string.squad_tab_label)
        ConversationDetailsTab.CONVERSATION -> stringResource(R.string.settings_total_messages)
        ConversationDetailsTab.AUDIT -> stringResource(R.string.agent_audit)
    }

@Composable
internal fun completenessLabel(status: String): String =
    when (status) {
        "COMPLETE" -> stringResource(R.string.conversation_audit_completeness_complete)
        "IN_PROGRESS" -> stringResource(R.string.conversation_audit_completeness_in_progress)
        "PARTIAL" -> stringResource(R.string.conversation_audit_completeness_partial)
        "BASIC" -> stringResource(R.string.conversation_audit_completeness_basic)
        "RECORDING_INTERRUPTED" -> stringResource(R.string.conversation_audit_completeness_interrupted)
        "CONTENT_CORRUPTED" -> stringResource(R.string.conversation_audit_completeness_corrupted)
        "SOURCE_UNVERIFIED" -> stringResource(R.string.conversation_audit_completeness_source_unverified)
        "KEY_UNAVAILABLE" -> stringResource(R.string.conversation_audit_completeness_key_unavailable)
        else -> status
    }

@Composable
private fun auditCategory(event: ConversationAuditEventEntity): String =
    when (event.category) {
        "TOOL" ->
            stringResource(
                when (event.eventType) {
                    "TOOL_RESULT_EMITTED", "TOOL_RESULT" -> R.string.tool_result_block
                    else -> R.string.tool_call
                },
            )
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
    remember(timestamp, LocalConfiguration.current.locales) {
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
