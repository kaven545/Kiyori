package com.kiyori.feature.chat.details

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.ConversationTurnStepRepository
import com.kiyori.data.agent.SubagentApprovalMode
import com.kiyori.data.agent.SubagentLineageNode
import com.kiyori.data.agent.SubagentLineageSnapshot
import com.kiyori.data.agent.SubagentLivePhase
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.data.agent.SubagentRunStatus
import com.kiyori.data.agent.SubagentSpawnType
import com.kiyori.data.audit.ConversationAuditLoadedPayload
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSubagentIcons
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.chat.components.SubagentPermissionDialog
import com.kiyori.feature.chat.components.SubagentSettingsDrawer
import com.kiyori.runtime.extensions.plugins.subagent.NativeSubagentPlugin
import com.kiyori.runtime.extensions.plugins.subagent.PendingSubagentApproval
import com.kiyori.runtime.extensions.plugins.subagent.SubagentApprovalDecision
import com.kiyori.runtime.extensions.plugins.subagent.SubagentRuntimeCoordinator
import com.kiyori.ui.chat.SubagentUiStatus
import com.kiyori.ui.chat.formatCompactTokens
import com.kiyori.ui.chat.formatDurationCompact
import com.kiyori.ui.chat.subagentPermissionLabel
import com.kiyori.ui.chat.subagentPermissionTone
import com.kiyori.ui.chat.subagentStatusCounts
import com.kiyori.ui.chat.subagentUiStatus
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.markdown.StreamMarkdownRenderer
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private enum class SquadEventFilter(val label: String) {
    ALL("全部"),
    DELEGATE("委派"),
    REPORT("回报"),
    MESSAGE("续聊"),
    APPROVAL("审批"),
    ERROR("异常"),
}

private data class SquadMemberMeta(
    val chatId: String,
    val badge: String,
    val title: String,
    val isRoot: Boolean,
    val tone: KiyoriSemanticTone,
)

private val SQUAD_MEMBER_TONES = listOf(
    KiyoriSemanticTone.BLUE,
    KiyoriSemanticTone.GREEN,
    KiyoriSemanticTone.PURPLE,
    KiyoriSemanticTone.ORANGE,
    KiyoriSemanticTone.CYAN,
    KiyoriSemanticTone.PINK,
)

internal fun buildSquadMemberBadge(
    isRoot: Boolean,
    alias: String?,
    title: String,
    index: Int,
): String {
    if (isRoot) return "主控"
    val cleanAlias = alias?.trim().orEmpty()
    if (cleanAlias.isNotEmpty()) {
        val parts = cleanAlias.split("-", "_", " ").filter { it.isNotBlank() }
        if (parts.size >= 2) {
            return (parts[0].first().uppercaseChar().toString() + parts[1].first().uppercaseChar().toString())
        }
        return cleanAlias.take(2).uppercase(Locale.ROOT)
    }
    val latinWords = Regex("[A-Za-z0-9]+").findAll(title).map { it.value }.toList()
    if (latinWords.size >= 2) {
        return (latinWords[0].first().uppercaseChar().toString() + latinWords[1].first().uppercaseChar().toString())
    }
    return "S${index + 1}"
}

private fun eventFilterCategory(event: ConversationAuditEventEntity): SquadEventFilter = when (event.eventType) {
    "SUBAGENT_SPAWNED", "SUBAGENT_FORKED", "SUBAGENT_CREATED" -> SquadEventFilter.DELEGATE
    "SUBAGENT_SETTLED" -> if (event.terminalState == "FAILED") SquadEventFilter.ERROR else SquadEventFilter.REPORT
    "SUBAGENT_MESSAGED", "SUBAGENT_PROMOTED_ON_USER_REPLY" -> SquadEventFilter.MESSAGE
    "SUBAGENT_APPROVAL_RESOLVED", "SUBAGENT_PERMISSION_UPDATED" -> SquadEventFilter.APPROVAL
    "SUBAGENT_INTERRUPTED" -> SquadEventFilter.ERROR
    else -> if (event.category == "ERROR" || event.terminalState == "FAILED") SquadEventFilter.ERROR else SquadEventFilter.ALL
}

private fun isSquadOrchestrationEvent(event: ConversationAuditEventEntity): Boolean =
    event.eventType in setOf(
        "SUBAGENT_SPAWNED",
        "SUBAGENT_FORKED",
        "SUBAGENT_MESSAGED",
        "SUBAGENT_SETTLED",
        "SUBAGENT_INTERRUPTED",
        "SUBAGENT_APPROVAL_RESOLVED",
        "SUBAGENT_PERMISSION_UPDATED",
        "SUBAGENT_PROMOTED_ON_USER_REPLY",
    )

/**
 * 对话详情页「编队」Tab（参考 DeepSeek Harness 多 Agent 编队面板的移动端卡片化重构）：
 * 1. 顶部 4 格编队态势 KPI 卡 + 一键全部中止 / 编队设置；
 * 2. Agent 网络拓扑树卡片（含主控锚点、上下文窗口占比进度条、步数/Token、权限盾牌实时调权、原位待审批）；
 * 3. 跨 Agent 协作泳道图（Canvas 精准连线 + 最早/最新切换 + 点击联动过滤）；
 * 4. 编队事件检查流 + 0.75f 底部详情抽屉（支持 Markdown / 原文切换与一键复制）。
 */
@Composable
internal fun ConversationSquadTab(
    chatId: String?,
    maxContextTokens: Long,
    onSelectSubagentChat: ((String) -> Unit)?,
    onLoadPayloads: suspend (eventId: String) -> List<ConversationAuditLoadedPayload>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coordinator = remember(context) { SubagentRuntimeCoordinator.getInstance(context) }
    val apiPreferences = remember(context) { ApiPreferences.getInstance(context.applicationContext) }
    val auditRepo = remember(context) { ConversationAuditRepository.from(context) }
    val stepRepo = remember(context) { ConversationTurnStepRepository(AppDatabase.getDatabase(context.applicationContext)) }

    val lineage by remember(chatId, coordinator) {
        coordinator.repository.observeLineageForChat(chatId)
    }.collectAsState(initial = null)
    val allApprovals by coordinator.pendingApprovals.collectAsState()
    val livePhases by coordinator.livePhaseByChatId.collectAsState()
    val concurrencySnapshot by coordinator.concurrencySnapshot.collectAsState()
    val maxDepth by apiPreferences.subagentMaxDepthFlow.collectAsState(initial = ApiPreferences.DEFAULT_SUBAGENT_MAX_DEPTH)
    val maxConcurrent by apiPreferences.subagentMaxConcurrentFlow.collectAsState(initial = ApiPreferences.DEFAULT_SUBAGENT_MAX_CONCURRENT)
    val defaultPermWire by apiPreferences.subagentDefaultPermissionProfileFlow.collectAsState(initial = ApiPreferences.DEFAULT_SUBAGENT_PERMISSION_PROFILE)

    val snapshot = lineage?.takeIf { it.currentChatId == chatId }
    val pendingForTree = remember(allApprovals, snapshot?.rootChatId) {
        val rootId = snapshot?.rootChatId ?: return@remember emptyList()
        allApprovals.filter { it.rootChatId == rootId }
    }

    val scope = rememberCoroutineScope()
    var showSettings by rememberSaveable(chatId) { mutableStateOf(false) }
    var confirmStopAll by remember { mutableStateOf(false) }
    var confirmAlwaysAllow by remember { mutableStateOf<PendingSubagentApproval?>(null) }
    var editingPermissionNode by remember { mutableStateOf<SubagentLineageNode?>(null) }
    var onlyRunningNodes by rememberSaveable(chatId) { mutableStateOf(false) }
    var swimlaneExpanded by rememberSaveable(chatId) { mutableStateOf(true) }
    var swimlaneNewestFirst by rememberSaveable(chatId) { mutableStateOf(false) }
    var selectedMemberFilter by rememberSaveable(chatId) { mutableStateOf<String?>(null) }
    var eventFilter by rememberSaveable(chatId) { mutableStateOf(SquadEventFilter.ALL) }
    var eventSearchQuery by rememberSaveable(chatId) { mutableStateOf("") }
    var inspectingEvent by remember { mutableStateOf<ConversationAuditEventEntity?>(null) }

    val allTreeChatIds = remember(snapshot?.rootChatId, snapshot?.allNodes) {
        if (snapshot == null) emptyList()
        else listOf(snapshot.rootChatId) + snapshot.allNodes.map { it.childChatId }
    }

    var stepCountsByChat by remember(snapshot?.rootChatId) { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var squadEvents by remember(snapshot?.rootChatId) { mutableStateOf<List<ConversationAuditEventEntity>>(emptyList()) }
    var eventsLoading by remember(snapshot?.rootChatId) { mutableStateOf(false) }

    // 实时时钟，驱动活跃成员秒级耗时更新
    val hasActive = (snapshot?.activeCount ?: 0) > 0
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(hasActive) {
        if (!hasActive) return@LaunchedEffect
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    // 拉取编队步数与跨会话编排事件
    val eventRefreshKey = remember(allTreeChatIds, snapshot?.totalCount, snapshot?.activeCount, snapshot?.completedCount, snapshot?.failedCount, pendingForTree.size) {
        "${allTreeChatIds.joinToString(",")}|${snapshot?.activeCount}|${snapshot?.completedCount}|${snapshot?.failedCount}|${pendingForTree.size}"
    }
    LaunchedEffect(eventRefreshKey) {
        if (allTreeChatIds.isEmpty()) {
            stepCountsByChat = emptyMap()
            squadEvents = emptyList()
            return@LaunchedEffect
        }
        eventsLoading = true
        runCatching {
            val counts = stepRepo.getStepCountsByChatIds(allTreeChatIds)
            val recent = auditRepo.getRecentEventsForChats(allTreeChatIds, limit = 240)
                .filter(::isSquadOrchestrationEvent)
            stepCountsByChat = counts
            squadEvents = recent
        }
        eventsLoading = false
    }

    val members = remember(snapshot?.rootChatId, snapshot?.rootTitle, snapshot?.allNodes) {
        if (snapshot == null) emptyList()
        else buildList {
            add(
                SquadMemberMeta(
                    chatId = snapshot.rootChatId,
                    badge = "主控",
                    title = snapshot.rootTitle,
                    isRoot = true,
                    tone = KiyoriSemanticTone.BLUE,
                )
            )
            snapshot.allNodes.forEachIndexed { idx, node ->
                add(
                    SquadMemberMeta(
                        chatId = node.childChatId,
                        badge = buildSquadMemberBadge(false, node.entity.agentName, node.entity.taskLabel, idx),
                        title = node.entity.agentName?.takeIf { it.isNotBlank() } ?: node.entity.taskLabel,
                        isRoot = false,
                        tone = SQUAD_MEMBER_TONES[(idx + 1) % SQUAD_MEMBER_TONES.size],
                    )
                )
            }
        }
    }
    val memberById = remember(members) { members.associateBy { it.chatId } }

    val filteredEvents = remember(squadEvents, eventFilter, selectedMemberFilter, eventSearchQuery) {
        val q = eventSearchQuery.trim()
        squadEvents.filter { ev ->
            val matchType = eventFilter == SquadEventFilter.ALL || eventFilterCategory(ev) == eventFilter
            val matchMember = selectedMemberFilter == null ||
                ev.chatId == selectedMemberFilter ||
                ev.sourceChatId == selectedMemberFilter
            val matchQuery = q.isEmpty() ||
                ev.summary.contains(q, ignoreCase = true) ||
                ev.eventType.contains(q, ignoreCase = true)
            matchType && matchMember && matchQuery
        }
    }

    val listState = rememberLazyListState()

    // 继承宿主 ConversationDetailsScreen 的全屏晨雾玻璃背景，不再二次铺平底色。
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (snapshot == null || (snapshot.nodes.isEmpty() && !snapshot.subagentModeEnabled)) {
                item(key = "squad_empty") {
                    SquadEmptyGuideCard(
                        chatId = chatId,
                        modeEnabled = snapshot?.subagentModeEnabled == true,
                        maxDepth = maxDepth,
                        maxConcurrent = maxConcurrent,
                        defaultProfile = SubagentPermissionProfile.parse(defaultPermWire),
                        onEnableMode = {
                            val cid = chatId ?: return@SquadEmptyGuideCard
                            scope.launch { NativeSubagentPlugin.setSubagentModeEnabled(context, cid, true) }
                        },
                        onOpenSettings = { showSettings = true },
                    )
                }
            } else {
                // 1. 顶部编队态势 KPI 总览卡
                item(key = "squad_kpi") {
                    val memberCount = 1 + snapshot.totalCount
                    val totalTreeTokens = snapshot.rootInputTokens + snapshot.rootOutputTokens + snapshot.totalTokens
                    val totalSteps = stepCountsByChat.values.sum()
                    val statusCounts = remember(snapshot.allNodes, livePhases) {
                        subagentStatusCounts(snapshot.allNodes, livePhases)
                    }
                    val activeRunCount = (statusCounts[SubagentUiStatus.RUNNING] ?: 0) +
                        (statusCounts[SubagentUiStatus.QUEUED] ?: 0)
                    val alertCount = pendingForTree.size + snapshot.failedCount

                    WorkspaceSectionCard(contentPadding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = KiyoriUiShapes.small,
                                color = KiyoriSemanticTone.PURPLE.resolveColors().container,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = KiyoriSubagentIcons.SubagentSquad,
                                        contentDescription = null,
                                        tint = KiyoriSemanticTone.PURPLE.resolveColors().icon,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "多 Agent 编队",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "并发上限 $maxConcurrent · 深度 ≤ $maxDepth · ${squadEvents.size} 条协作记录",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (snapshot.activeCount > 0) {
                                TextButton(
                                    onClick = { confirmStopAll = true },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text("全部中止", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            IconButton(
                                onClick = { showSettings = true },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Tune,
                                    contentDescription = "编队规则设置",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SquadKpiCell(
                                label = "Agent",
                                value = memberCount.toString(),
                                accent = KiyoriSemanticTone.BLUE.resolveColors().icon,
                                modifier = Modifier.weight(1f),
                            )
                            SquadKpiCell(
                                label = "运行中",
                                value = activeRunCount.toString(),
                                accent = if (activeRunCount > 0) KiyoriSemanticTone.CYAN.resolveColors().icon else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            SquadKpiCell(
                                label = if (pendingForTree.isNotEmpty()) "待审批" else "步数",
                                value = if (pendingForTree.isNotEmpty()) pendingForTree.size.toString() else totalSteps.toString(),
                                accent = if (alertCount > 0) KiyoriSemanticTone.ORANGE.resolveColors().icon else KiyoriSemanticTone.GREEN.resolveColors().icon,
                                modifier = Modifier.weight(1f),
                            )
                            SquadKpiCell(
                                label = "总 Token",
                                value = if (totalTreeTokens > 0L) formatCompactTokens(totalTreeTokens).removeSuffix(" tok") else "0",
                                accent = KiyoriSemanticTone.PURPLE.resolveColors().icon,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // 2. Agent 网络拓扑与实时上下文卡片组
                item(key = "squad_network") {
                    val flatNodes = remember(snapshot.nodes, onlyRunningNodes) {
                        val rows = mutableListOf<Pair<SubagentLineageNode, Int>>()
                        fun walk(node: SubagentLineageNode, depth: Int) {
                            if (!onlyRunningNodes || node.isActive) {
                                rows += node to depth
                            }
                            node.children.forEach { walk(it, depth + 1) }
                        }
                        snapshot.nodes.forEach { walk(it, 0) }
                        rows
                    }

                    WorkspaceSectionCard(contentPadding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Agent 网络与上下文",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                SquadCompactToggleChip(
                                    label = "全部 ${snapshot.totalCount + 1}",
                                    selected = !onlyRunningNodes,
                                    onClick = { onlyRunningNodes = false },
                                )
                                SquadCompactToggleChip(
                                    label = "运行中 ${snapshot.activeCount}",
                                    selected = onlyRunningNodes,
                                    onClick = { onlyRunningNodes = true },
                                )
                            }
                        }

                        // 主控根锚点卡
                        SquadRootNodeCard(
                            rootChatId = snapshot.rootChatId,
                            title = snapshot.rootTitle,
                            isCurrent = snapshot.currentChatId == snapshot.rootChatId,
                            isSelectedFilter = selectedMemberFilter == snapshot.rootChatId,
                            totalTokens = snapshot.rootInputTokens + snapshot.rootOutputTokens,
                            windowSize = snapshot.rootWindowSize,
                            maxContextTokens = maxContextTokens,
                            stepCount = stepCountsByChat[snapshot.rootChatId] ?: 0,
                            onOpen = { onSelectSubagentChat?.invoke(snapshot.rootChatId) },
                            onToggleFilter = {
                                selectedMemberFilter = if (selectedMemberFilter == snapshot.rootChatId) null else snapshot.rootChatId
                            },
                        )

                        if (flatNodes.isEmpty()) {
                            Text(
                                text = if (onlyRunningNodes) "当前没有正在运行的子智能体" else "当前对话已开启子智能体模式，尚未派出成员。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                flatNodes.forEach { (node, depth) ->
                                    val meta = memberById[node.childChatId]
                                    val pending = pendingForTree.firstOrNull { it.childChatId == node.childChatId }
                                    SquadChildNodeCard(
                                        node = node,
                                        meta = meta,
                                        visualDepth = depth,
                                        isCurrent = node.childChatId == snapshot.currentChatId,
                                        isSelectedFilter = selectedMemberFilter == node.childChatId,
                                        livePhase = livePhases[node.childChatId] ?: SubagentLivePhase.IDLE,
                                        queuePosition = concurrencySnapshot.queuePositionOf(node.childChatId),
                                        nowMillis = nowMillis,
                                        maxContextTokens = maxContextTokens,
                                        stepCount = stepCountsByChat[node.childChatId] ?: 0,
                                        pendingApproval = pending,
                                        onOpen = { onSelectSubagentChat?.invoke(node.childChatId) },
                                        onStop = {
                                            scope.launch { coordinator.interruptSubagent(null, node.childChatId) }
                                        },
                                        onEditPermission = { editingPermissionNode = node },
                                        onToggleFilter = {
                                            selectedMemberFilter = if (selectedMemberFilter == node.childChatId) null else node.childChatId
                                        },
                                        onApprovalDecision = { approval, decision ->
                                            if (decision == SubagentApprovalDecision.ALWAYS_ALLOW) {
                                                confirmAlwaysAllow = approval
                                            } else {
                                                val resolved = coordinator.resolveBackgroundApproval(approval.requestId, decision)
                                                if (!resolved) {
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        context.getString(R.string.subagent_approval_expired),
                                                        android.widget.Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. 跨 Agent 协作泳道图（参考 DeepSeek Harness 右上角）
                if (members.size >= 2 && squadEvents.isNotEmpty()) {
                    item(key = "squad_swimlane") {
                        SquadSwimlaneCard(
                            members = members,
                            events = if (swimlaneNewestFirst) squadEvents else squadEvents.asReversed(),
                            expanded = swimlaneExpanded,
                            newestFirst = swimlaneNewestFirst,
                            selectedMemberId = selectedMemberFilter,
                            onToggleExpand = { swimlaneExpanded = !swimlaneExpanded },
                            onToggleOrder = { swimlaneNewestFirst = !swimlaneNewestFirst },
                            onSelectMember = { id ->
                                selectedMemberFilter = if (selectedMemberFilter == id) null else id
                            },
                            onSelectEvent = { inspectingEvent = it },
                        )
                    }
                }

                // 4. 编队事件检查流（参考 DeepSeek Harness 底部）
                item(key = "squad_events_header") {
                    WorkspaceSectionCard(contentPadding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "事件检查",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "显示 ${filteredEvents.size} / ${squadEvents.size}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (selectedMemberFilter != null) {
                            val member = memberById[selectedMemberFilter]
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    onClick = { selectedMemberFilter = null },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(Icons.Outlined.FilterList, null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Text(
                                            text = "仅看：${member?.title?.take(16) ?: "成员"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        Icon(Icons.Outlined.Close, null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                }
                            }
                        }

                        WorkspaceSearch(
                            query = eventSearchQuery,
                            label = R.string.squad_event_search_hint,
                        ) { eventSearchQuery = it }

                        WorkspaceHorizontalFilters(
                            options = SquadEventFilter.entries,
                            selected = eventFilter,
                            label = { filter ->
                                val count = if (filter == SquadEventFilter.ALL) squadEvents.size
                                else squadEvents.count { eventFilterCategory(it) == filter }
                                "${filter.label} ($count)"
                            },
                            select = { eventFilter = it },
                        )

                        if (eventsLoading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        } else if (filteredEvents.isEmpty()) {
                            Text(
                                text = "暂无匹配的编队协作事件。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                filteredEvents.take(60).forEach { ev ->
                                    SquadEventRowCard(
                                        event = ev,
                                        memberById = memberById,
                                        onClick = { inspectingEvent = ev },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        KiyoriLazyListScrollHandle(
            listState = listState,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }

    if (showSettings) {
        SubagentSettingsDrawer(onDismiss = { showSettings = false })
    }

    editingPermissionNode?.let { targetNode ->
        var effectiveProfile by remember(targetNode.childChatId, targetNode.entity.effectivePermissionProfile) {
            mutableStateOf<SubagentPermissionProfile?>(null)
        }
        LaunchedEffect(targetNode.childChatId, targetNode.entity.effectivePermissionProfile) {
            effectiveProfile = runCatching {
                coordinator.getEffectivePolicy(targetNode.childChatId)?.profile
            }.getOrNull()
        }
        SubagentPermissionDialog(
            childChatId = targetNode.childChatId,
            taskLabel = targetNode.entity.taskLabel,
            currentProfile = targetNode.entity.effectivePermissionProfile,
            currentApproval = targetNode.entity.effectiveApprovalMode,
            effectiveProfile = effectiveProfile,
            onDismiss = { editingPermissionNode = null },
            onSave = { nextProfile, nextApproval ->
                coordinator.updateSubagentPermission(
                    childChatId = targetNode.childChatId,
                    permissionProfile = nextProfile,
                    approvalMode = nextApproval,
                )
            },
        )
    }

    inspectingEvent?.let { ev ->
        SquadEventDetailDrawer(
            event = ev,
            memberById = memberById,
            onLoadPayloads = onLoadPayloads,
            onFilterMember = { memberId ->
                selectedMemberFilter = memberId
                inspectingEvent = null
            },
            onJumpChat = { targetId ->
                inspectingEvent = null
                onSelectSubagentChat?.invoke(targetId)
            },
            onDismiss = { inspectingEvent = null },
        )
    }

    if (confirmStopAll && snapshot != null) {
        KiyoriAlertDialog(
            onDismissRequest = { confirmStopAll = false },
            title = { Text(stringResource(R.string.subagent_stop_all_title)) },
            text = { Text(stringResource(R.string.subagent_stop_all_message, snapshot.activeCount)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmStopAll = false
                        scope.launch { coordinator.cancelAllForRoot(snapshot.rootChatId) }
                    },
                ) {
                    Text(stringResource(R.string.subagent_stop_all_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmStopAll = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    confirmAlwaysAllow?.let { approval ->
        KiyoriAlertDialog(
            onDismissRequest = { confirmAlwaysAllow = null },
            title = { Text(stringResource(R.string.subagent_approval_always_allow_title, approval.tool.name)) },
            text = { Text(stringResource(R.string.subagent_approval_always_allow_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val resolved = coordinator.resolveBackgroundApproval(approval.requestId, SubagentApprovalDecision.ALWAYS_ALLOW)
                        if (!resolved) {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.subagent_approval_expired),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                        confirmAlwaysAllow = null
                    },
                ) { Text(stringResource(R.string.subagent_approval_always_allow_confirm)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmAlwaysAllow = null }) { Text(stringResource(R.string.cancel)) }
                    TextButton(
                        onClick = {
                            val resolved = coordinator.resolveBackgroundApproval(approval.requestId, SubagentApprovalDecision.ALLOW)
                            if (!resolved) {
                                android.widget.Toast.makeText(
                                    context,
                                    context.getString(R.string.subagent_approval_expired),
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            }
                            confirmAlwaysAllow = null
                        },
                    ) { Text(stringResource(R.string.subagent_approval_allow_once)) }
                }
            },
        )
    }
}

@Composable
private fun SquadEmptyGuideCard(
    chatId: String?,
    modeEnabled: Boolean,
    maxDepth: Int,
    maxConcurrent: Int,
    defaultProfile: SubagentPermissionProfile,
    onEnableMode: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val purple = KiyoriSemanticTone.PURPLE.resolveColors()
    WorkspaceSectionCard(contentPadding = PaddingValues(20.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = purple.container,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = KiyoriSubagentIcons.SubagentSquad,
                        contentDescription = null,
                        tint = purple.icon,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Text(
                text = if (modeEnabled) "编队已就绪，等待派出成员" else "开启多 Agent 编队协作",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "面对复杂调研、多模块重构或并行验证任务时，主智能体可按最小权限原则并行派出子智能体，并在此实时可视化上下文占比、跨 Agent 泳道与回报事件。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SquadInfoPill("深度 ≤ $maxDepth")
                SquadInfoPill("并发 ≤ $maxConcurrent")
                SquadInfoPill("默认：${subagentPermissionLabel(defaultProfile)}")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!modeEnabled && !chatId.isNullOrBlank()) {
                    Button(onClick = onEnableMode) {
                        Text("开启子智能体模式")
                    }
                }
                OutlinedButton(onClick = onOpenSettings) {
                    Text("编队规则设置")
                }
            }
        }
    }
}

@Composable
private fun SquadKpiCell(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = com.kiyori.design.theme.kiyoriMistBackdropColors().cardFill,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = accent,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SquadRootNodeCard(
    rootChatId: String,
    title: String,
    isCurrent: Boolean,
    isSelectedFilter: Boolean,
    totalTokens: Long,
    windowSize: Long,
    maxContextTokens: Long,
    stepCount: Int,
    onOpen: () -> Unit,
    onToggleFilter: () -> Unit,
) {
    val blue = KiyoriSemanticTone.BLUE.resolveColors()
    val ratio = if (maxContextTokens > 0L && windowSize > 0L) {
        (windowSize.toFloat() / maxContextTokens.toFloat()).coerceIn(0f, 1f)
    } else 0f
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.control)
            .clickable(enabled = !isCurrent, onClick = onOpen),
        shape = KiyoriUiShapes.control,
        color = if (isSelectedFilter) blue.container.copy(alpha = 0.55f) else com.kiyori.design.theme.kiyoriMistBackdropColors().cardFill,
        border = BorderStroke(
            width = if (isSelectedFilter || isCurrent) 1.dp else 0.75.dp,
            color = if (isSelectedFilter || isCurrent) blue.icon.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SquadAvatarBadge("主控", blue.container, blue.icon)
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isCurrent) {
                            SquadInfoPill("当前", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    val metaText = buildList {
                        if (totalTokens > 0L) add(formatCompactTokens(totalTokens))
                        if (stepCount > 0) add("$stepCount 步")
                        if (maxContextTokens > 0L && windowSize > 0L) {
                            add("上下文 ${String.format(Locale.US, "%.1f%%", ratio * 100f)}")
                        }
                    }.joinToString(" · ").ifBlank { "主控协调节点" }
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onToggleFilter, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.FilterList,
                        contentDescription = "按主控过滤事件",
                        tint = if (isSelectedFilter) blue.icon else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (!isCurrent) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (maxContextTokens > 0L) {
                SquadContextBar(ratio = ratio, accent = blue.icon)
            }
        }
    }
}

@Composable
private fun SquadChildNodeCard(
    node: SubagentLineageNode,
    meta: SquadMemberMeta?,
    visualDepth: Int,
    isCurrent: Boolean,
    isSelectedFilter: Boolean,
    livePhase: SubagentLivePhase,
    queuePosition: Int,
    nowMillis: Long,
    maxContextTokens: Long,
    stepCount: Int,
    pendingApproval: PendingSubagentApproval?,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    onEditPermission: () -> Unit,
    onToggleFilter: () -> Unit,
    onApprovalDecision: (PendingSubagentApproval, SubagentApprovalDecision) -> Unit,
) {
    val uiStatus = subagentUiStatus(node.status, livePhase)
    val statusColors = uiStatus.tone.resolveColors()
    val memberColors = (meta?.tone ?: uiStatus.tone).resolveColors()
    val permProfile = node.entity.effectivePermissionProfile
    val permColors = subagentPermissionTone(permProfile).resolveColors()

    val elapsedMs = node.entity.settledDurationMs + if (node.isActive) {
        node.entity.activeTurnStartedAt?.let { (nowMillis - it).coerceAtLeast(0L) } ?: 0L
    } else 0L
    val windowRatio = if (maxContextTokens > 0L && node.currentWindowSize > 0L) {
        (node.currentWindowSize.toFloat() / maxContextTokens.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Row(
        modifier = Modifier.fillMaxWidth().padding(start = (visualDepth * 14).dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 12.dp)
                .width(2.dp)
                .height(32.dp)
                .clip(CircleShape)
                .background(memberColors.icon.copy(alpha = 0.45f)),
        )
        Surface(
            modifier = Modifier
                .weight(1f)
                .clip(KiyoriUiShapes.control)
                .clickable(enabled = !isCurrent, onClick = onOpen),
            shape = KiyoriUiShapes.control,
            color = if (isSelectedFilter) memberColors.container.copy(alpha = 0.42f) else com.kiyori.design.theme.kiyoriMistBackdropColors().cardFill,
            border = BorderStroke(
                width = if (pendingApproval != null || isSelectedFilter || isCurrent) 1.dp else 0.75.dp,
                color = when {
                    pendingApproval != null -> KiyoriSemanticTone.ORANGE.resolveColors().icon.copy(alpha = 0.7f)
                    isSelectedFilter || isCurrent -> memberColors.icon.copy(alpha = 0.65f)
                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.48f)
                },
            ),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(11.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SquadAvatarBadge(
                        text = meta?.badge ?: "S",
                        container = memberColors.container,
                        content = memberColors.icon,
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = node.entity.agentName?.takeIf { it.isNotBlank() } ?: node.entity.taskLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (isCurrent) {
                                SquadInfoPill("当前", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        if (!node.entity.agentName.isNullOrBlank()) {
                            Text(
                                text = node.entity.taskLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    val statusBadgeText = if (uiStatus == SubagentUiStatus.QUEUED && queuePosition > 0) {
                        "排队中 · 第 ${queuePosition} 位"
                    } else {
                        stringResource(uiStatus.label)
                    }
                    SquadInfoPill(statusBadgeText, statusColors.container, statusColors.content)
                    if (node.isActive) {
                        IconButton(
                            onClick = onStop,
                            enabled = uiStatus != SubagentUiStatus.CANCELLING,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.StopCircle,
                                contentDescription = stringResource(R.string.subagent_stop),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }

                // 第二行：模型 · Token · 步数 · 耗时 + 可点击权限盾牌 + 过滤
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val statsText = buildList {
                        if (node.spawnType == SubagentSpawnType.FORK) add("分叉")
                        node.entity.assignedModelLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
                        if (node.totalTokens > 0L) add(formatCompactTokens(node.totalTokens))
                        node.cacheHitRate?.let { rate ->
                            add("缓存 ${(rate * 100.0).toInt()}%")
                        }
                        if (stepCount > 0) add("$stepCount 步")
                        if (elapsedMs > 0L) add(formatDurationCompact(elapsedMs))
                    }.joinToString(" · ").ifBlank { "就绪" }
                    Text(
                        text = statsText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        onClick = onEditPermission,
                        shape = CircleShape,
                        color = permColors.container.copy(alpha = 0.85f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Security,
                                contentDescription = "调整权限",
                                tint = permColors.icon,
                                modifier = Modifier.size(11.dp),
                            )
                            Text(
                                text = subagentPermissionLabel(permProfile),
                                style = MaterialTheme.typography.labelSmall,
                                color = permColors.content,
                            )
                        }
                    }
                    IconButton(onClick = onToggleFilter, modifier = Modifier.size(24.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.FilterList,
                            contentDescription = "过滤此成员事件",
                            tint = if (isSelectedFilter) memberColors.icon else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }

                // 上下文窗口进度条
                if (maxContextTokens > 0L && node.currentWindowSize > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            SquadContextBar(ratio = windowRatio, accent = memberColors.icon)
                        }
                        Text(
                            text = String.format(Locale.US, "%.1f%%", windowRatio * 100f),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 原位内嵌待审批操作条（免跳转秒批）
                if (pendingApproval != null) {
                    val orange = KiyoriSemanticTone.ORANGE.resolveColors()
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = orange.container.copy(alpha = 0.72f),
                        border = BorderStroke(0.8.dp, orange.icon.copy(alpha = 0.5f)),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(Icons.Outlined.NotificationsActive, null, tint = orange.icon, modifier = Modifier.size(14.dp))
                                Text(
                                    text = "请求执行 ${pendingApproval.tool.name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = orange.content,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = pendingApproval.operationDescription,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilledTonalButton(
                                    onClick = { onApprovalDecision(pendingApproval, SubagentApprovalDecision.ALLOW) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp),
                                ) { Text("允许", style = MaterialTheme.typography.labelSmall) }
                                OutlinedButton(
                                    onClick = { onApprovalDecision(pendingApproval, SubagentApprovalDecision.ALWAYS_ALLOW) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp),
                                ) { Text("始终允许", style = MaterialTheme.typography.labelSmall) }
                                TextButton(
                                    onClick = { onApprovalDecision(pendingApproval, SubagentApprovalDecision.DENY) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp),
                                ) { Text("拒绝", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SquadSwimlaneCard(
    members: List<SquadMemberMeta>,
    events: List<ConversationAuditEventEntity>,
    expanded: Boolean,
    newestFirst: Boolean,
    selectedMemberId: String?,
    onToggleExpand: () -> Unit,
    onToggleOrder: () -> Unit,
    onSelectMember: (String) -> Unit,
    onSelectEvent: (ConversationAuditEventEntity) -> Unit,
) {
    val memberIndexById = remember(members) {
        members.mapIndexed { idx, m -> m.chatId to idx }.toMap()
    }
    var showAllEvents by rememberSaveable { mutableStateOf(false) }
    val visibleEvents = remember(events, showAllEvents) {
        if (showAllEvents) events else events.take(24)
    }
    val outlineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val delegateColor = KiyoriSemanticTone.PURPLE.resolveColors().icon
    val reportColor = KiyoriSemanticTone.GREEN.resolveColors().icon
    val msgColor = KiyoriSemanticTone.BLUE.resolveColors().icon
    val approvalColor = KiyoriSemanticTone.ORANGE.resolveColors().icon
    val errorColor = KiyoriSemanticTone.RED.resolveColors().icon

    WorkspaceSectionCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KiyoriUiShapes.small)
                .clickable(onClick = onToggleExpand),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "跨 Agent 协作泳道",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${events.size} 条记录 · ${members.size} 条泳道",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                onClick = onToggleOrder,
                shape = CircleShape,
                color = com.kiyori.design.theme.kiyoriMistBackdropColors().cardFill,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Outlined.SwapVert, null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = if (newestFirst) "最新" else "最早",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            AuditExpansionIcon(expanded)
        }

        AnimatedVisibility(visible = expanded) {
            val laneWidthDp = 52.dp
            val rowHeightDp = 28.dp
            val scrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .horizontalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // 顶部成员列头
                Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                    members.forEach { m ->
                        val colors = m.tone.resolveColors()
                        val isSel = selectedMemberId == m.chatId
                        Column(
                            modifier = Modifier
                                .width(laneWidthDp)
                                .clip(KiyoriUiShapes.small)
                                .clickable { onSelectMember(m.chatId) }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            SquadAvatarBadge(
                                text = m.badge,
                                container = if (isSel) colors.icon else colors.container,
                                content = if (isSel) MaterialTheme.colorScheme.onPrimary else colors.icon,
                            )
                            Text(
                                text = m.title.take(5),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // 泳道连线画布
                val totalWidth = laneWidthDp * members.size
                val totalHeight = rowHeightDp * visibleEvents.size.coerceAtLeast(1)
                Box(modifier = Modifier.width(totalWidth).height(totalHeight)) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val colWidthPx = laneWidthDp.toPx()
                        val rowHeightPx = rowHeightDp.toPx()
                        // 绘制每条成员垂直生命线
                        members.indices.forEach { col ->
                            val x = col * colWidthPx + colWidthPx / 2f
                            drawLine(
                                color = outlineColor,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1.5.dp.toPx(),
                            )
                        }
                        // 绘制跨成员事件连线与节点圆点
                        visibleEvents.forEachIndexed { rowIdx, ev ->
                            val y = rowIdx * rowHeightPx + rowHeightPx / 2f
                            val cat = eventFilterCategory(ev)
                            val color = when (cat) {
                                SquadEventFilter.DELEGATE -> delegateColor
                                SquadEventFilter.REPORT -> reportColor
                                SquadEventFilter.MESSAGE -> msgColor
                                SquadEventFilter.APPROVAL -> approvalColor
                                SquadEventFilter.ERROR -> errorColor
                                SquadEventFilter.ALL -> msgColor
                            }
                            val (fromIdx, toIdx) = resolveEventLaneIndices(ev, memberIndexById)
                            val fromX = fromIdx * colWidthPx + colWidthPx / 2f
                            val toX = toIdx * colWidthPx + colWidthPx / 2f
                            if (fromIdx != toIdx) {
                                drawLine(
                                    color = color,
                                    start = Offset(fromX, y),
                                    end = Offset(toX, y),
                                    strokeWidth = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                                // 箭头尖
                                val dir = if (toX > fromX) 1f else -1f
                                val arrowPath = Path().apply {
                                    moveTo(toX - dir * 5.dp.toPx(), y)
                                    lineTo(toX - dir * 10.dp.toPx(), y - 3.5.dp.toPx())
                                    lineTo(toX - dir * 10.dp.toPx(), y + 3.5.dp.toPx())
                                    close()
                                }
                                drawPath(arrowPath, color = color)
                            }
                            drawCircle(color = color, radius = 4.5.dp.toPx(), center = Offset(fromX, y))
                            drawCircle(
                                color = color,
                                radius = 4.5.dp.toPx(),
                                center = Offset(toX, y),
                                style = Stroke(width = 2.dp.toPx()),
                            )
                        }
                    }
                    // 每行可点击热点，直接打开对应事件详情
                    Column(modifier = Modifier.fillMaxSize()) {
                        visibleEvents.forEach { ev ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(rowHeightDp)
                                    .clickable { onSelectEvent(ev) },
                            )
                        }
                    }
                }
                if (events.size > 24) {
                    TextButton(
                        onClick = { showAllEvents = !showAllEvents },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (showAllEvents) stringResource(R.string.subagent_collapse)
                            else stringResource(R.string.subagent_expand, events.size),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

private fun resolveEventLaneIndices(
    event: ConversationAuditEventEntity,
    memberIndexById: Map<String, Int>,
): Pair<Int, Int> {
    val hostIdx = memberIndexById[event.chatId] ?: 0
    val peerIdx = event.sourceChatId?.let { memberIndexById[it] } ?: hostIdx
    return when (event.eventType) {
        "SUBAGENT_SETTLED" -> peerIdx to hostIdx
        "SUBAGENT_SPAWNED", "SUBAGENT_FORKED", "SUBAGENT_MESSAGED", "SUBAGENT_INTERRUPTED" -> hostIdx to peerIdx
        else -> hostIdx to peerIdx
    }
}

@Composable
private fun squadEventTime(timestamp: Long, pattern: String): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(timestamp, pattern, locale) {
        SimpleDateFormat(pattern, locale).format(Date(timestamp))
    }
}

@Composable
private fun SquadEventRowCard(
    event: ConversationAuditEventEntity,
    memberById: Map<String, SquadMemberMeta>,
    onClick: () -> Unit,
) {
    val cat = eventFilterCategory(event)
    val tone = when (cat) {
        SquadEventFilter.DELEGATE -> KiyoriSemanticTone.PURPLE
        SquadEventFilter.REPORT -> KiyoriSemanticTone.GREEN
        SquadEventFilter.MESSAGE -> KiyoriSemanticTone.BLUE
        SquadEventFilter.APPROVAL -> KiyoriSemanticTone.ORANGE
        SquadEventFilter.ERROR -> KiyoriSemanticTone.RED
        SquadEventFilter.ALL -> KiyoriSemanticTone.CYAN
    }
    val colors = tone.resolveColors()
    val host = memberById[event.chatId]
    val peer = event.sourceChatId?.let { memberById[it] }
    val (fromMeta, toMeta) = when (event.eventType) {
        "SUBAGENT_SETTLED" -> peer to host
        else -> host to peer
    }
    val timeText = squadEventTime(event.occurredAt, "HH:mm:ss")

    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.control,
        color = com.kiyori.design.theme.kiyoriMistBackdropColors().cardFill,
        border = BorderStroke(0.75.dp, colors.icon.copy(alpha = 0.28f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (fromMeta != null) {
                    val fc = fromMeta.tone.resolveColors()
                    SquadInfoPill(fromMeta.badge, fc.container, fc.icon)
                }
                if (toMeta != null && toMeta.chatId != fromMeta?.chatId) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(12.dp),
                    )
                    val tc = toMeta.tone.resolveColors()
                    SquadInfoPill(toMeta.badge, tc.container, tc.icon)
                }
                Spacer(modifier = Modifier.weight(1f))
                SquadInfoPill(cat.label, colors.container, colors.content)
            }
            Text(
                text = event.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SquadEventDetailDrawer(
    event: ConversationAuditEventEntity,
    memberById: Map<String, SquadMemberMeta>,
    onLoadPayloads: suspend (eventId: String) -> List<ConversationAuditLoadedPayload>,
    onFilterMember: (String) -> Unit,
    onJumpChat: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var payloads by remember(event.eventId) { mutableStateOf<List<ConversationAuditLoadedPayload>?>(null) }
    var loading by remember(event.eventId) { mutableStateOf(true) }
    var renderMarkdown by rememberSaveable(event.eventId) { mutableStateOf(true) }
    var copied by remember(event.eventId) { mutableStateOf(false) }

    LaunchedEffect(event.eventId) {
        loading = true
        payloads = runCatching { withContext(Dispatchers.IO) { onLoadPayloads(event.eventId) } }.getOrDefault(emptyList())
        loading = false
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600L)
            copied = false
        }
    }

    val host = memberById[event.chatId]
    val peer = event.sourceChatId?.let { memberById[it] }
    val (fromMeta, toMeta) = when (event.eventType) {
        "SUBAGENT_SETTLED" -> peer to host
        else -> host to peer
    }
    val reportBody = remember(payloads) {
        payloads.orEmpty()
            .firstOrNull { it.label == "report" }
            ?.bytes?.toString(Charsets.UTF_8)
            ?.takeIf { it.isNotBlank() }
    }
    val metaBody = remember(payloads) {
        payloads.orEmpty()
            .firstOrNull { it.label == "subagent_event" }
            ?.bytes?.toString(Charsets.UTF_8)
            ?.let { raw -> runCatching { JSONObject(raw).toString(2) }.getOrDefault(raw) }
    }
    val fullDisplayText = reportBody ?: metaBody ?: event.summary

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = eventFilterCategory(event).label + "详情",
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            headerAction = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SquadCompactToggleChip(
                        label = if (renderMarkdown) "Markdown" else "原文",
                        selected = renderMarkdown,
                        onClick = { renderMarkdown = !renderMarkdown },
                    )
                    IconButton(
                        onClick = {
                            context.copyPlainTextToClipboard("编队事件", fullDisplayText)
                            copied = true
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = "复制正文",
                            tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 参与者流向卡
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = com.kiyori.design.theme.kiyoriMistBackdropColors().cardFill,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${squadEventTime(event.occurredAt, "yyyy-MM-dd HH:mm:ss")} · #${event.sequenceNumber}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (fromMeta != null) {
                                val fc = fromMeta.tone.resolveColors()
                                SquadAvatarBadge(fromMeta.badge, fc.container, fc.icon)
                                Text(
                                    text = fromMeta.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                            if (toMeta != null && toMeta.chatId != fromMeta?.chatId) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                val tc = toMeta.tone.resolveColors()
                                SquadAvatarBadge(toMeta.badge, tc.container, tc.icon)
                                Text(
                                    text = toMeta.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        }
                        val targetMember = peer ?: host
                        if (targetMember != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onFilterMember(targetMember.chatId) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp),
                                ) {
                                    Text("只看该 Agent", style = MaterialTheme.typography.labelSmall)
                                }
                                FilledTonalButton(
                                    onClick = { onJumpChat(targetMember.chatId) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp),
                                ) {
                                    Text("直达该对话", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                // 事件正文区
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (renderMarkdown && !reportBody.isNullOrBlank()) {
                                StreamMarkdownRenderer(
                                    content = reportBody,
                                    textColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                SelectionContainer {
                                    Text(
                                        text = fullDisplayText,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = if (!renderMarkdown || reportBody == null) FontFamily.Monospace else FontFamily.Default,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            if (!reportBody.isNullOrBlank() && !metaBody.isNullOrBlank() && !renderMarkdown) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                SelectionContainer {
                                    Text(
                                        text = metaBody,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun SquadContextBar(ratio: Float, accent: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        val clamped = ratio.coerceIn(0f, 1f)
        if (clamped > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(accent),
            )
        }
    }
}

@Composable
private fun SquadAvatarBadge(text: String, container: Color, content: Color) {
    Surface(
        shape = CircleShape,
        color = container,
        modifier = Modifier.size(26.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = content,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SquadInfoPill(
    text: String,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f),
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Surface(shape = CircleShape, color = container) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = content,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun SquadCompactToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else com.kiyori.design.theme.kiyoriMistBackdropColors().cardFill,
        border = BorderStroke(
            0.75.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        ),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}
