package com.kiyori.feature.chat.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentApprovalMode
import com.kiyori.data.agent.SubagentBusyReason
import com.kiyori.data.agent.SubagentLineageNode
import com.kiyori.data.agent.SubagentLineageSnapshot
import com.kiyori.data.agent.SubagentLivePhase
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.data.agent.SubagentRunStatus
import com.kiyori.data.agent.SubagentSpawnType
import com.kiyori.design.theme.KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSubagentIcons
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.runtime.extensions.plugins.subagent.NativeSubagentPlugin
import com.kiyori.runtime.extensions.plugins.subagent.PendingSubagentApproval
import com.kiyori.runtime.extensions.plugins.subagent.SubagentApprovalDecision
import com.kiyori.runtime.extensions.plugins.subagent.SubagentRuntimeCoordinator
import com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames
import com.kiyori.ui.chat.SubagentToolCardData
import com.kiyori.ui.chat.SubagentUiStatus
import com.kiyori.ui.chat.formatCompactTokens
import com.kiyori.ui.chat.formatDurationCompact
import com.kiyori.ui.chat.subagentActivitySummary
import com.kiyori.ui.chat.subagentPermissionLabel
import com.kiyori.ui.chat.subagentPermissionTone
import com.kiyori.ui.chat.subagentStatusCounts
import com.kiyori.ui.chat.subagentUiStatus
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 顶栏第二行数据统计圆环左侧的「子智能体实时胶囊」。
 * - 关闭且无历史子智能体时：零占位；
 * - 模式开启但未派发：32dp 柔和语义图标按钮；
 * - 存在子智能体时：32dp 紧凑计数胶囊，运行中/待审批/排队中附带节能脉冲点；
 * - 点击打开标准 0.64f 谱系底部抽屉。
 */
@Composable
fun SubagentHeaderCapsule(
    chatId: String?,
    onSelectChat: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coordinator = remember(context) { SubagentRuntimeCoordinator.getInstance(context) }
    val repository = coordinator.repository
    val lineage by remember(chatId, repository) {
        repository.observeLineageForChat(chatId)
    }.collectAsState(initial = null)
    val allPendingApprovals by coordinator.pendingApprovals.collectAsState()
    val livePhases by coordinator.livePhaseByChatId.collectAsState()
    val pendingForTree = remember(allPendingApprovals, lineage?.rootChatId) {
        val rootId = lineage?.rootChatId ?: return@remember emptyList()
        allPendingApprovals.filter { it.rootChatId == rootId }
    }

    val snapshot = lineage?.takeIf { it.currentChatId == chatId }
    if (snapshot == null || !snapshot.shouldShowHeaderEntry) return

    var drawerOpen by rememberSaveable(chatId) { mutableStateOf(false) }
    var settingsOpen by rememberSaveable(chatId) { mutableStateOf(false) }

    val count = snapshot.totalCount
    val counts = remember(snapshot.allNodes, livePhases) {
        subagentStatusCounts(snapshot.allNodes, livePhases)
    }
    val activity = subagentActivitySummary(counts, pendingForTree.size)
    val hasPendingApproval = pendingForTree.isNotEmpty() || SubagentUiStatus.AWAITING_APPROVAL in counts
    val prominent = if (hasPendingApproval) {
        SubagentUiStatus.AWAITING_APPROVAL
    } else {
        SubagentUiStatus.entries.firstOrNull { it in counts }
    }
    val colors = (prominent?.tone ?: KiyoriSemanticTone.PURPLE).resolveColors()
    val description = if (count == 0) {
        stringResource(R.string.subagent_ready_description)
    } else {
        listOf(stringResource(R.string.subagent_count, count), activity).filter { it.isNotBlank() }.joinToString(" · ")
    }

    if (count == 0) {
        val resolvedAppearance = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
        val useSemanticColor = resolvedAppearance?.config?.topBarIconTintMode == com.kiyori.design.theme.KiyoriTopBarIconTintMode.SEMANTIC_COLOR
        val idleColors = resolveKiyoriIconColors(KiyoriIconRole.BACKUP, MaterialTheme.colorScheme)
        val idleInk = if (useSemanticColor) idleColors.icon else com.kiyori.design.theme.kiyoriTopBarIconSecondary()
        com.kiyori.ui.components.KiyoriActionTooltip(description) {
            Surface(
                onClick = { drawerOpen = true },
                modifier = modifier
                    .requiredSize(KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp)
                    .semantics {
                        contentDescription = description
                        role = Role.Button
                    },
                shape = KiyoriUiShapes.control,
                color = Color.Transparent,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = KiyoriSubagentIcons.SubagentSquad,
                        contentDescription = null,
                        tint = idleInk,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    } else {
        Surface(
            onClick = { drawerOpen = true },
            modifier = modifier
                .height(KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp)
                .semantics {
                    contentDescription = description
                    role = Role.Button
                },
            shape = KiyoriUiShapes.control,
            color = colors.container.copy(alpha = if (activity.isNotEmpty()) 0.92f else 0.76f),
            border = if (hasPendingApproval) {
                BorderStroke(1.dp, colors.icon.copy(alpha = 0.55f))
            } else null,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = when (prominent) {
                            SubagentUiStatus.AWAITING_APPROVAL -> Icons.Outlined.NotificationsActive
                            SubagentUiStatus.CANCELLING -> Icons.Outlined.StopCircle
                            SubagentUiStatus.QUEUED -> Icons.Outlined.Schedule
                            else -> KiyoriSubagentIcons.SubagentSquad
                        },
                        contentDescription = null,
                        tint = colors.icon,
                        modifier = Modifier.size(16.dp),
                    )
                    if (activity.isNotEmpty()) {
                        PulsingStatusDot(
                            color = colors.icon,
                            modifier = Modifier.align(Alignment.TopEnd),
                        )
                    }
                }
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.content,
                    maxLines = 1,
                )
            }
        }
    }

    if (drawerOpen) {
        SubagentLineageDrawer(
            snapshot = snapshot,
            pendingApprovals = pendingForTree,
            onDismiss = { drawerOpen = false },
            onSelectChat = { targetId ->
                drawerOpen = false
                onSelectChat(targetId)
            },
            onOpenSettings = {
                drawerOpen = false
                settingsOpen = true
            },
            livePhases = livePhases,
        )
    }

    if (settingsOpen) {
        SubagentSettingsDrawer(onDismiss = { settingsOpen = false })
    }
}

@Composable
private fun PulsingStatusDot(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val alpha = if (reducedMotion) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "SubagentDotPulse")
        val value by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "SubagentDotAlpha",
        )
        value
    }
    Box(
        modifier = modifier
            .size(6.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(color),
    )
}

/**
 * 标准 0.64f 子智能体谱系抽屉：置顶审批卡 + 根对话锚点 + 缩进层级树 + 秒级实时计时 + 快捷中止/设置。
 */
@Composable
fun SubagentLineageDrawer(
    snapshot: SubagentLineageSnapshot,
    pendingApprovals: List<PendingSubagentApproval>,
    onDismiss: () -> Unit,
    onSelectChat: (String) -> Unit,
    onOpenSettings: () -> Unit,
    livePhases: Map<String, SubagentLivePhase> = emptyMap(),
) {
    val context = LocalContext.current
    val coordinator = remember(context) { SubagentRuntimeCoordinator.getInstance(context) }
    val concurrencySnapshot by coordinator.concurrencySnapshot.collectAsState()
    val apiPreferences = remember(context) { ApiPreferences.getInstance(context.applicationContext) }
    val maxDepth by apiPreferences.subagentMaxDepthFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MAX_DEPTH,
    )
    val maxConcurrent by apiPreferences.subagentMaxConcurrentFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MAX_CONCURRENT,
    )
    val modelSelectionEnabled by apiPreferences.subagentModelSelectionEnabledFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MODEL_SELECTION_ENABLED,
    )
    val scope = rememberCoroutineScope()
    var confirmStopAll by remember { mutableStateOf(false) }
    var confirmAlwaysAllow by remember { mutableStateOf<PendingSubagentApproval?>(null) }

    // 与 check_subagent 一致，排队和审批等待也计入本轮总耗时。
    val hasActiveTimer = snapshot.activeCount > 0
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(hasActiveTimer) {
        if (!hasActiveTimer) return@LaunchedEffect
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val counts = remember(snapshot.allNodes, livePhases) {
        subagentStatusCounts(snapshot.allNodes, livePhases)
    }
    val activity = subagentActivitySummary(counts, pendingApprovals.size)
    val subtitle = buildList {
        if (activity.isNotEmpty()) add(activity)
        if (snapshot.failedCount > 0) add("${snapshot.failedCount} ${stringResource(R.string.subagent_status_failed)}")
        if (snapshot.cancelledCount > 0) add("${snapshot.cancelledCount} ${stringResource(R.string.subagent_status_cancelled)}")
        if (snapshot.completedCount > 0) add("${snapshot.completedCount} ${stringResource(R.string.subagent_status_completed)}")
        // 排队与等待后代的回合均不占用并发许可，界面只显示配置上限。
        add(stringResource(R.string.subagent_concurrency_limit, maxConcurrent))
        if (snapshot.totalTokens > 0L) add(formatCompactTokens(snapshot.totalTokens))
    }.joinToString(" · ")

    val listState = rememberLazyListState()
    val reducedMotion = rememberKiyoriReducedMotion()
    var previousRequests by remember(snapshot.rootChatId) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(pendingApprovals) {
        val requestIds = pendingApprovals.mapTo(mutableSetOf()) { it.requestId }
        val newRequest = requestIds.any { it !in previousRequests }
        previousRequests = requestIds
        confirmAlwaysAllow?.let { if (it.requestId !in requestIds) confirmAlwaysAllow = null }
        if (newRequest) {
            // 按稳定键插入首项时，LazyColumn 可能保留原首项，须显式定位到新请求。
            if (reducedMotion || listState.firstVisibleItemIndex == 0) {
                listState.scrollToItem(0)
            } else {
                listState.animateScrollToItem(0)
            }
        }
    }
    val surfaces = kiyoriSurfaceColors()

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = if (snapshot.totalCount > 0) "子智能体（${snapshot.totalCount}）" else "子智能体",
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            showScrollHandle = false,
            headerAction = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (snapshot.activeCount > 0) {
                        TextButton(
                            onClick = { confirmStopAll = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "全部中止",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = "子智能体设置",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                )
                Box(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        // 1. 置顶后台待审批区
                        items(pendingApprovals.asReversed(), key = { it.requestId }) { approval ->
                            PendingApprovalCard(
                                approval = approval,
                                onDecision = { decision ->
                                    if (decision == SubagentApprovalDecision.ALWAYS_ALLOW) {
                                        confirmAlwaysAllow = approval
                                    } else {
                                        val resolved = coordinator.resolveBackgroundApproval(approval.requestId, decision)
                                        if (!resolved) {
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.subagent_approval_expired),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                },
                                onJump = { onSelectChat(approval.childChatId) },
                            )
                        }

                        // 2. 谱系树主体或空态
                        if (snapshot.nodes.isEmpty()) {
                            item(key = "empty_lineage") {
                                Surface(
                                    shape = KiyoriUiShapes.card,
                                    color = surfaces.card,
                                    border = BorderStroke(
                                        0.8.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    ),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        val purple = KiyoriSemanticTone.PURPLE.resolveColors()
                                        Surface(
                                            shape = CircleShape,
                                            color = purple.container,
                                            modifier = Modifier.size(44.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = KiyoriSubagentIcons.SubagentSquad,
                                                    contentDescription = null,
                                                    tint = purple.icon,
                                                    modifier = Modifier.size(22.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            text = "尚未派出子智能体",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "当前对话已开启子智能体模式。面对复杂多模块调研或并行分析任务时，AI 会自动拆分子任务并在此实时展示谱系与进度。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            PolicyChip("深度 ≤ $maxDepth")
                                            PolicyChip("并发 ≤ $maxConcurrent")
                                            PolicyChip(if (modelSelectionEnabled) "白名单选模" else "继承主模型")
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedButton(onClick = onOpenSettings) {
                                                Text("引擎设置")
                                            }
                                            if (snapshot.subagentModeEnabled && !snapshot.isViewingSubagent) {
                                                TextButton(
                                                    onClick = {
                                                        scope.launch {
                                                            NativeSubagentPlugin.setSubagentModeEnabled(
                                                                context,
                                                                snapshot.rootChatId,
                                                                false,
                                                            )
                                                            onDismiss()
                                                        }
                                                    },
                                                ) {
                                                    Text("关闭模式")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // 根对话锚点行 + 递归谱系树卡片
                            item(key = "lineage_tree_card") {
                                val flatRows = remember(snapshot.nodes) {
                                    val rows = mutableListOf<Pair<SubagentLineageNode, Int>>()
                                    fun collect(node: SubagentLineageNode, depth: Int) {
                                        rows += node to depth
                                        node.children.forEach { collect(it, depth + 1) }
                                    }
                                    snapshot.nodes.forEach { collect(it, 0) }
                                    rows
                                }
                                Surface(
                                    shape = KiyoriUiShapes.card,
                                    color = surfaces.card,
                                    border = BorderStroke(
                                        0.8.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.48f),
                                    ),
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        RootConversationRow(
                                            title = snapshot.rootTitle,
                                            isCurrent = snapshot.currentChatId == snapshot.rootChatId,
                                            onClick = { onSelectChat(snapshot.rootChatId) },
                                        )
                                        flatRows.forEach { (node, visualDepth) ->
                                            HorizontalDivider(
                                                modifier = Modifier.padding(
                                                    start = (14 + visualDepth * 16).dp,
                                                    end = 14.dp,
                                                ),
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f),
                                            )
                                            SubagentLineageRow(
                                                node = node,
                                                visualDepth = visualDepth,
                                                isCurrent = node.childChatId == snapshot.currentChatId,
                                                livePhase = livePhases[node.childChatId] ?: SubagentLivePhase.IDLE,
                                                queuePosition = concurrencySnapshot.queuePositionOf(node.childChatId),
                                                nowMillis = nowMillis,
                                                onOpen = { onSelectChat(node.childChatId) },
                                                onStop = {
                                                    scope.launch {
                                                        coordinator.interruptSubagent(null, node.childChatId)
                                                    }
                                                },
                                            )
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
            }
        }
    }

    if (confirmStopAll) {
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
                TextButton(onClick = { confirmStopAll = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    confirmAlwaysAllow?.let { approval ->
        KiyoriAlertDialog(
            onDismissRequest = { confirmAlwaysAllow = null },
            title = { Text(stringResource(R.string.subagent_approval_always_allow_title, approval.tool.name)) },
            text = {
                Text(stringResource(R.string.subagent_approval_always_allow_message))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val resolved = coordinator.resolveBackgroundApproval(
                            approval.requestId,
                            SubagentApprovalDecision.ALWAYS_ALLOW,
                        )
                        if (!resolved) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.subagent_approval_expired),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        confirmAlwaysAllow = null
                    },
                ) {
                    Text(stringResource(R.string.subagent_approval_always_allow_confirm))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmAlwaysAllow = null }) { Text(stringResource(R.string.cancel)) }
                    TextButton(
                        onClick = {
                            val resolved = coordinator.resolveBackgroundApproval(
                                approval.requestId,
                                SubagentApprovalDecision.ALLOW,
                            )
                            if (!resolved) {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.subagent_approval_expired),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                            confirmAlwaysAllow = null
                        },
                    ) {
                        Text(stringResource(R.string.subagent_approval_allow_once))
                    }
                }
            },
        )
    }
}

@Composable
private fun PendingApprovalCard(
    approval: PendingSubagentApproval,
    onDecision: (SubagentApprovalDecision) -> Unit,
    onJump: () -> Unit,
) {
    val orange = KiyoriSemanticTone.ORANGE.resolveColors()
    var detailsExpanded by rememberSaveable(approval.requestId) { mutableStateOf(false) }
    var hasOverflow by remember(approval.requestId) { mutableStateOf(false) }
    Surface(
        shape = KiyoriUiShapes.card,
        color = orange.container.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, orange.icon.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsActive,
                    contentDescription = null,
                    tint = orange.icon,
                    modifier = Modifier.padding(top = 2.dp).size(18.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.subagent_approval_card_title, approval.taskLabel),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${approval.tool.name}：${approval.operationDescription}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (detailsExpanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { layout ->
                            if (!detailsExpanded && layout.hasVisualOverflow) {
                                hasOverflow = true
                            }
                        },
                    )
                    if (hasOverflow || detailsExpanded || approval.operationDescription.length > 80) {
                        TextButton(
                            onClick = { detailsExpanded = !detailsExpanded },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 32.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (detailsExpanded) R.string.subagent_approval_collapse_details
                                    else R.string.subagent_approval_expand_details
                                ),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
                TextButton(
                    onClick = onJump,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 40.dp),
                ) {
                    Text(stringResource(R.string.subagent_approval_view), style = MaterialTheme.typography.labelSmall)
                }
            }
            // ACT-06：主操作行只放安全默认值（拒绝 / 允许一次）并满足 48dp 触控高度；永久「始终允许」降级为次级入口。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onDecision(SubagentApprovalDecision.DENY) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(stringResource(R.string.subagent_approval_deny), style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = { onDecision(SubagentApprovalDecision.ALLOW) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(stringResource(R.string.subagent_approval_allow_once), style = MaterialTheme.typography.labelMedium)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = { onDecision(SubagentApprovalDecision.ALWAYS_ALLOW) },
                    modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.subagent_approval_always_allow),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun RootConversationRow(
    title: String,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val blue = KiyoriSemanticTone.BLUE.resolveColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (!isCurrent) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = blue.container,
            modifier = Modifier.size(28.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Forum,
                    contentDescription = null,
                    tint = blue.icon,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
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
                MiniTagBadge("主对话", blue.container, blue.icon)
                if (isCurrent) {
                    MiniTagBadge("当前", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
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
}

@Composable
private fun SubagentLineageRow(
    node: SubagentLineageNode,
    visualDepth: Int,
    isCurrent: Boolean,
    livePhase: SubagentLivePhase,
    queuePosition: Int = 0,
    nowMillis: Long,
    onOpen: () -> Unit,
    onStop: () -> Unit,
) {
    val status = subagentUiStatus(node.status, livePhase)
    val statusColors = status.tone.resolveColors()
    val elapsedMs = node.entity.settledDurationMs + if (node.isActive) {
        node.entity.activeTurnStartedAt?.let { (nowMillis - it).coerceAtLeast(0L) } ?: 0L
    } else 0L
    val metaParts = buildList {
        add(subagentPermissionLabel(node.entity.effectivePermissionProfile))
        if (node.spawnType == SubagentSpawnType.FORK) add(stringResource(R.string.subagent_fork))
        if (elapsedMs > 0L) add(formatDurationCompact(elapsedMs))
        node.entity.assignedModelLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
        if (node.totalTokens > 0L) add(formatCompactTokens(node.totalTokens))
        node.cacheHitRate?.let { rate ->
            add("缓存 ${(rate * 100.0).toInt()}%")
        }
        if (node.children.isNotEmpty()) add(stringResource(R.string.subagent_children, node.children.size))
    }.joinToString(" · ")
    val settledNote = remember(node.status, node.entity.lastTurnSummary, node.entity.lastError) {
        when (node.status) {
            SubagentRunStatus.COMPLETED -> node.entity.lastTurnSummary?.takeIf { it.isNotBlank() }
            SubagentRunStatus.FAILED -> node.entity.lastError?.takeIf { it.isNotBlank() }
            else -> null
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (!isCurrent) Modifier.clickable(onClick = onOpen) else Modifier)
            .heightIn(min = 60.dp)
            .padding(
                start = (14 + visualDepth * 16).dp,
                end = 10.dp,
                top = 9.dp,
                bottom = 9.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (visualDepth > 0) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            )
        }

        // 状态图标徽标
        Surface(
            shape = CircleShape,
            color = statusColors.container,
            modifier = Modifier.size(28.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                SubagentStatusIcon(status, statusColors.icon)
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = node.entity.taskLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isCurrent) {
                    MiniTagBadge("当前", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Text(
                text = metaParts,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!settledNote.isNullOrBlank()) {
                Text(
                    text = settledNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (node.status == SubagentRunStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val statusBadgeText = if (status == SubagentUiStatus.QUEUED && queuePosition > 0) {
            "排队中 · 第 ${queuePosition} 位"
        } else {
            stringResource(status.label)
        }
        MiniTagBadge(statusBadgeText, statusColors.container, statusColors.content)

        if (node.isActive) {
            IconButton(
                onClick = onStop,
                enabled = status != SubagentUiStatus.CANCELLING,
            ) {
                Icon(
                    imageVector = Icons.Outlined.StopCircle,
                    contentDescription = stringResource(R.string.subagent_stop),
                    tint = if (status == SubagentUiStatus.CANCELLING) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    } else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else if (!isCurrent) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Spacer(modifier = Modifier.width(18.dp))
        }
    }
}

/**
 * 子智能体视角专属顶栏面包屑返回胶囊（位于顶栏第二行下方，与 ChatPlanProgressCapsule 同层）。
 */
@Composable
fun SubagentBreadcrumbBar(
    chatId: String?,
    onNavigateToChat: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { SubagentRuntimeCoordinator.getInstance(context).repository }
    val lineage by remember(chatId, repository) {
        repository.observeLineageForChat(chatId)
    }.collectAsState(initial = null)
    val record = lineage?.currentRecord
    val parentId = lineage?.parentChatId

    AnimatedVisibility(
        visible = record != null && !parentId.isNullOrBlank(),
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier,
    ) {
        if (record != null && !parentId.isNullOrBlank()) {
            val cyan = KiyoriSemanticTone.CYAN.resolveColors()
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                shape = CircleShape,
                color = cyan.container.copy(alpha = 0.88f),
                border = BorderStroke(0.8.dp, cyan.icon.copy(alpha = 0.38f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = { onNavigateToChat(parentId) },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.subagent_back_to_parent),
                                tint = cyan.icon,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = lineage?.parentTitle?.take(12) ?: stringResource(R.string.subagent_parent_fallback),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 92.dp),
                            )
                        }
                    }

                    Text(
                        text = record.taskLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    val coordinator = remember(context) { SubagentRuntimeCoordinator.getInstance(context) }
                    var showPermissionDialog by remember(record.childChatId) { mutableStateOf(false) }
                    val profile = record.effectivePermissionProfile
                    val permColors = subagentPermissionTone(profile).resolveColors()
                    Surface(
                        onClick = { showPermissionDialog = true },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Security,
                                contentDescription = stringResource(R.string.subagent_edit_permission),
                                tint = permColors.icon,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = subagentPermissionLabel(profile),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = permColors.icon,
                                maxLines = 1,
                            )
                        }
                    }

                    if (showPermissionDialog) {
                        var effectiveProfile by remember(record.childChatId, profile) { mutableStateOf<SubagentPermissionProfile?>(null) }
                        LaunchedEffect(record.childChatId, profile) {
                            effectiveProfile = runCatching {
                                coordinator.getEffectivePolicy(record.childChatId)?.profile
                            }.getOrNull()
                        }
                        SubagentPermissionDialog(
                            childChatId = record.childChatId,
                            taskLabel = record.taskLabel,
                            currentProfile = profile,
                            currentApproval = record.effectiveApprovalMode,
                            effectiveProfile = effectiveProfile,
                            onDismiss = { showPermissionDialog = false },
                            onSave = { nextProfile, nextApproval ->
                                coordinator.updateSubagentPermission(
                                    childChatId = record.childChatId,
                                    permissionProfile = nextProfile,
                                    approvalMode = nextApproval,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * ACT-07：单子智能体权限与审批策略微调弹窗（展示配置值与实际生效差异；等待真实落盘结果，失败时保留弹窗并提示）。
 */
@Composable
internal fun SubagentPermissionDialog(
    childChatId: String,
    taskLabel: String,
    currentProfile: SubagentPermissionProfile,
    currentApproval: SubagentApprovalMode,
    effectiveProfile: SubagentPermissionProfile? = null,
    onDismiss: () -> Unit,
    onSave: suspend (SubagentPermissionProfile, SubagentApprovalMode) -> Boolean,
) {
    var selectedProfile by remember(childChatId, currentProfile) { mutableStateOf(currentProfile) }
    var selectedApproval by remember(childChatId, currentApproval) { mutableStateOf(currentApproval) }
    var saving by remember(childChatId) { mutableStateOf(false) }
    var saveFailed by remember(childChatId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    KiyoriAlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.subagent_permission_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = taskLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (effectiveProfile != null && effectiveProfile != currentProfile) {
                    Text(
                        text = stringResource(
                            R.string.subagent_permission_effective_notice,
                            subagentPermissionLabel(effectiveProfile),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.subagent_policy), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    SubagentPermissionProfile.entries.chunked(2).forEach { rowProfiles ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowProfiles.forEach { profile ->
                                val label = subagentPermissionLabel(profile)
                                val active = selectedProfile == profile
                                Surface(
                                    onClick = {
                                        if (!saving) {
                                            selectedProfile = profile
                                            saveFailed = false
                                        }
                                    },
                                    shape = KiyoriUiShapes.control,
                                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        if (active) 1.dp else 0.75.dp,
                                        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    ),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.subagent_approval), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    val approvalOptions = listOf(
                        SubagentApprovalMode.INHERIT to stringResource(R.string.subagent_approval_inherit),
                        SubagentApprovalMode.ASK_WRITES_ONLY to stringResource(R.string.subagent_approval_ask_writes_only),
                        SubagentApprovalMode.AUTO_ALLOW to stringResource(R.string.subagent_approval_auto_allow),
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        approvalOptions.forEach { (mode, label) ->
                            val active = selectedApproval == mode
                            Surface(
                                onClick = {
                                    if (!saving) {
                                        selectedApproval = mode
                                        saveFailed = false
                                    }
                                },
                                shape = KiyoriUiShapes.control,
                                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    if (active) 1.dp else 0.75.dp,
                                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    if (selectedApproval == SubagentApprovalMode.AUTO_ALLOW) {
                        Text(
                            text = stringResource(R.string.subagent_auto_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (saveFailed) {
                    Text(
                        text = stringResource(R.string.subagent_permission_save_failed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    saving = true
                    saveFailed = false
                    scope.launch {
                        val saved = runCatching { onSave(selectedProfile, selectedApproval) }.getOrDefault(false)
                        saving = false
                        if (saved) {
                            onDismiss()
                        } else {
                            saveFailed = true
                        }
                    }
                },
            ) {
                Text(stringResource(if (saving) R.string.subagent_saving else R.string.save))
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun SubagentStatusIcon(status: SubagentUiStatus, tint: Color) {
    if (status == SubagentUiStatus.RUNNING && !rememberKiyoriReducedMotion()) {
        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = tint)
        return
    }
    Icon(
        imageVector = when (status) {
            SubagentUiStatus.AWAITING_APPROVAL -> Icons.Outlined.NotificationsActive
            SubagentUiStatus.CANCELLING -> Icons.Outlined.StopCircle
            SubagentUiStatus.COMPLETED -> Icons.Outlined.CheckCircle
            SubagentUiStatus.FAILED -> Icons.Outlined.ErrorOutline
            SubagentUiStatus.CANCELLED -> Icons.Outlined.Cancel
            SubagentUiStatus.QUEUED -> Icons.Outlined.Schedule
            else -> KiyoriSubagentIcons.SubagentSquad
        },
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(15.dp),
    )
}

/** 续发冲突属于这次工具调用，后续子对话的真实运行状态不能把该次失败改写成成功。 */
@Composable
internal fun SubagentToolResultCard(
    toolName: String,
    data: SubagentToolCardData,
    onOpenSubagentChat: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coordinator = remember(context) { SubagentRuntimeCoordinator.getInstance(context) }
    val subagentId = data.subagentId
    val observed by remember(subagentId, coordinator) {
        coordinator.repository.observeSubagent(subagentId)
    }.collectAsState(initial = null)
    val liveEntity = observed?.takeIf { it.childChatId == subagentId && data.stopReason == null }
    val livePhase by remember(subagentId, coordinator) {
        coordinator.livePhaseByChatId.map { it[subagentId] }.distinctUntilChanged()
    }.collectAsState(initial = coordinator.getLivePhase(subagentId))
    val taskTitle = liveEntity?.taskLabel ?: data.task ?: stringResource(
        when (toolName) {
            SubagentToolNames.FORK -> R.string.subagent_fork_title
            SubagentToolNames.MESSAGE -> R.string.subagent_message_title
            else -> R.string.subagent_task_title
        }
    )
    val mode = liveEntity?.subagentMode ?: data.mode
    val durationMs = liveEntity?.settledDurationMs ?: data.durationMs
    val status = if (data.busyReason != null) {
        SubagentUiStatus.FAILED
    } else {
        subagentUiStatus(liveEntity?.runStatus ?: data.status, livePhase)
    }
    val colors = status.tone.resolveColors()
    val summary = when (data.busyReason) {
        SubagentBusyReason.QUEUED -> stringResource(R.string.subagent_busy_queued)
        SubagentBusyReason.AWAITING_APPROVAL -> stringResource(R.string.subagent_busy_approval)
        SubagentBusyReason.USER_INTERACTING -> stringResource(R.string.subagent_busy_user)
        SubagentBusyReason.RUNNING -> stringResource(R.string.subagent_busy_running)
        null -> when (liveEntity?.runStatus) {
            SubagentRunStatus.COMPLETED -> liveEntity.lastTurnSummary
            SubagentRunStatus.FAILED, SubagentRunStatus.CANCELLED -> liveEntity.lastError
            null -> data.summary
            else -> null
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .then(
                if (liveEntity != null) {
                    Modifier.clickable { onOpenSubagentChat(subagentId) }
                } else Modifier
            ),
        shape = KiyoriUiShapes.card,
        color = colors.container.copy(alpha = 0.42f),
        border = BorderStroke(0.9.dp, colors.icon.copy(alpha = 0.38f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.container,
                    modifier = Modifier.size(26.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SubagentStatusIcon(status, colors.icon)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = taskTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val effectivePerm = liveEntity?.effectivePermissionProfile ?: data.permissionProfile
                    val meta = buildList {
                        add(stringResource(when (toolName) {
                            SubagentToolNames.FORK -> R.string.subagent_fork
                            SubagentToolNames.MESSAGE -> R.string.subagent_message
                            else -> R.string.subagent_spawn
                        }))
                        if (effectivePerm != null) {
                            add(subagentPermissionLabel(effectivePerm))
                        }
                        if (mode != null) {
                            add(stringResource(if (mode == SubagentMode.CONTINUABLE) R.string.subagent_continuable else R.string.subagent_one_shot))
                        }
                        if (data.consumedSteps > 0) add(stringResource(R.string.subagent_steps, data.consumedSteps))
                        if (data.totalTokens > 0L) add(formatCompactTokens(data.totalTokens))
                        if (durationMs > 0L) add(formatDurationCompact(durationMs))
                    }.joinToString(" · ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val stopLabel = when (data.stopReason) {
                    "missing_workspace" -> stringResource(R.string.subagent_stop_missing_workspace)
                    "required_capability_unavailable" -> stringResource(R.string.subagent_stop_capability_unavailable)
                    "sandbox_violation" -> stringResource(R.string.subagent_stop_sandbox_violation)
                    "max_steps" -> stringResource(R.string.subagent_stop_step_limit)
                    "max_tokens" -> stringResource(R.string.subagent_stop_token_budget)
                    "timeout" -> stringResource(R.string.subagent_stop_timeout)
                    "circuit_breaker_repeated_call",
                    "circuit_breaker_permission_denied",
                    "circuit_breaker_repeated_error" -> stringResource(R.string.subagent_stop_loop_breaker)
                    else -> null
                }
                if (stopLabel != null) {
                    val red = KiyoriSemanticTone.RED.resolveColors()
                    MiniTagBadge(stopLabel, red.container, red.content)
                }
                MiniTagBadge(stringResource(status.label), colors.container, colors.content)
                if (liveEntity != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.subagent_open),
                        tint = colors.icon,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            // 派发时的权限决定不会因用户稍后修改子会话权限而改变。
            val effectivePermForBanner = data.permissionProfile
            val requestedPerm = data.requestedPermissionProfile
            if (requestedPerm != null && effectivePermForBanner != null && requestedPerm.rank > effectivePermForBanner.rank) {
                val amber = KiyoriSemanticTone.ORANGE.resolveColors()
                val reasonLabels = data.restrictionReasons.map { reasonCode ->
                    when (reasonCode) {
                        "parent_plan_mode" -> stringResource(R.string.subagent_restrict_parent_plan_mode)
                        "legacy_read_only" -> stringResource(R.string.subagent_restrict_legacy_read_only)
                        "parent_session_ceiling" -> stringResource(R.string.subagent_restrict_parent_ceiling)
                        "global_tools_disabled" -> stringResource(R.string.subagent_restrict_global_disabled)
                        "empty_allowed_intersection" -> stringResource(R.string.subagent_restrict_empty_intersection)
                        else -> reasonCode
                    }
                }.joinToString(" · ")
                val bannerText = if (reasonLabels.isNotBlank()) {
                    stringResource(
                        R.string.subagent_permission_restricted_with_reason,
                        subagentPermissionLabel(requestedPerm),
                        subagentPermissionLabel(effectivePermForBanner),
                        reasonLabels,
                    )
                } else {
                    stringResource(
                        R.string.subagent_permission_restricted,
                        subagentPermissionLabel(requestedPerm),
                        subagentPermissionLabel(effectivePermForBanner),
                    )
                }
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = amber.container.copy(alpha = 0.55f),
                    border = BorderStroke(0.75.dp, amber.icon.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = amber.icon,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = bannerText,
                            style = MaterialTheme.typography.labelSmall,
                            color = amber.content,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PolicyChip(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun MiniTagBadge(
    text: String,
    container: Color,
    content: Color,
) {
    Surface(
        shape = CircleShape,
        color = container,
    ) {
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
