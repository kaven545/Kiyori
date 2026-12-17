package com.kiyori.feature.chat.components

import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.session.AutomationSessionSnapshot
import com.kiyori.runtime.tools.agent.session.ClosePolicy
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.PreviewState
import com.kiyori.runtime.tools.agent.session.ReceiptStatus
import com.kiyori.runtime.tools.agent.session.StopReason
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import com.kiyori.ui.common.displays.AutomationControlBar
import com.kiyori.ui.common.displays.VirtualDisplayOverlay
import com.kiyori.ui.common.displays.VirtualDisplayPreviewHost
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 聊天页顶栏手机自动化实时状态区：
 * - 当前对话存在活跃任务时，展示完整的 [PhoneAutomationLiveCard]（含统一控制栏、只读步骤抽屉、小窗显隐切换）；
 * - 仅其他对话存在活跃任务时，展示克制的全局状态条（绝不泄露其他对话的任务正文或屏幕内容），支持跳转或直接停止。
 */
@Composable
fun PhoneAutomationChatHeaderSection(
    currentChatId: String?,
    onSwitchToChat: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sessions by PhoneAutomationCoordinator.sessions.collectAsState()
    val currentActive = remember(sessions, currentChatId) {
        if (currentChatId.isNullOrBlank()) emptyList()
        else sessions.values.filter { it.isActive && it.owner.callerChatId == currentChatId }
            .sortedByDescending { it.startedAtUptimeMs }
    }
    val otherActive = remember(sessions, currentChatId) {
        sessions.values.filter { it.isActive && it.owner.callerChatId != currentChatId }
            .sortedByDescending { it.startedAtUptimeMs }
    }

    var inspectedStepsRunId by remember { mutableStateOf<String?>(null) }
    var selectedActiveRunId by remember(currentChatId) { mutableStateOf<String?>(null) }
    val selectedActive = remember(currentActive, selectedActiveRunId) {
        currentActive.firstOrNull { it.runId == selectedActiveRunId } ?: currentActive.firstOrNull()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(
            visible = selectedActive != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            val active = selectedActive
            if (active != null) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (active.isHostedDisplay) {
                        SmallWindowTakeoverChatCard(
                            snapshot = active,
                            onInspectSteps = { inspectedStepsRunId = active.runId },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    } else {
                        PrimaryScreenTakeoverChatCard(
                            snapshot = active,
                            onInspectSteps = { inspectedStepsRunId = active.runId },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                    // 同对话存在多个活跃控屏任务时提供显式切换条，避免其余任务被隐藏
                    if (currentActive.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "另有 ${currentActive.size - 1} 项：",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            currentActive.forEach { item ->
                                val isCurrent = item.runId == active.runId
                                Surface(
                                    onClick = { selectedActiveRunId = item.runId },
                                    shape = KiyoriUiShapes.pill,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                ) {
                                    Text(
                                        text = item.targetAppLabel?.takeIf { it.isNotBlank() } ?: if (item.isHostedDisplay) "小窗" else "主屏",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = otherActive.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            val other = otherActive.firstOrNull()
            if (other != null) {
                PhoneAutomationGlobalStrip(
                    snapshot = other,
                    onJumpToChat = {
                        other.owner.callerChatId?.let(onSwitchToChat)
                    },
                    onStop = {
                        PhoneAutomationCoordinator.stop(other.runId, StopReason.USER_STOPPED)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }
        }
    }

    val drawerSnapshot = inspectedStepsRunId?.let { sessions[it] }
    if (inspectedStepsRunId != null && drawerSnapshot != null) {
        PhoneAutomationLiveStepsDrawer(
            snapshot = drawerSnapshot,
            onDismiss = { inspectedStepsRunId = null },
        )
    }
}

/**
 * 模式一：「小窗接管」专属聊天实时卡片（靛蓝主色，紧凑双行，聚焦小窗显隐切换与快捷控制）。
 */
@Composable
private fun SmallWindowTakeoverChatCard(
    snapshot: AutomationSessionSnapshot,
    onInspectSteps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val displayTag = "小窗接管${snapshot.displayId?.let { " #$it" }.orEmpty()}"

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = colors.surfaceContainerLow,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = colors.primaryContainer,
                ) {
                    Text(
                        text = displayTag,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = snapshot.targetAppLabel?.takeIf { it.isNotBlank() } ?: "AI 控屏",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (snapshot.capabilities.inspectTree) {
                    Text(
                        text = "语义",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                    )
                }
                if (snapshot.displayId != null && snapshot.previewState != PreviewState.INLINE) {
                    val isDocked = snapshot.previewState == PreviewState.DOCKED
                    TextButton(
                        onClick = {
                            if (isDocked) {
                                VirtualDisplayRegistry.focusFloatingDisplay(context, snapshot.owner.legacyAgentId)
                                PhoneAutomationCoordinator.updatePreviewState(snapshot.runId, PreviewState.FLOATING)
                            } else {
                                VirtualDisplayRegistry.dockDisplay(context, snapshot.owner.legacyAgentId)
                                PhoneAutomationCoordinator.updatePreviewState(snapshot.runId, PreviewState.DOCKED)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PictureInPictureAlt,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = if (isDocked) "显示小窗" else "收起小窗",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                IconButton(
                    onClick = onInspectSteps,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.FormatListBulleted,
                        contentDescription = "查看执行步骤",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            AutomationControlBar(
                snapshot = snapshot,
                onPause = { PhoneAutomationCoordinator.pause(snapshot.runId) },
                onResumeOrHandBack = { PhoneAutomationCoordinator.resumeOrHandBack(snapshot.runId) },
                onTakeOver = { PhoneAutomationCoordinator.takeOver(snapshot.runId) },
                onOpenSupplement = { PhoneAutomationCoordinator.openSupplement(snapshot.runId) },
                onSubmitSupplement = { text ->
                    PhoneAutomationCoordinator.submitSupplement(snapshot.runId, text, resumeIfPaused = true)
                },
                onCancelSupplement = { PhoneAutomationCoordinator.cancelSupplement(snapshot.runId) },
                onStop = {
                    PhoneAutomationCoordinator.stop(snapshot.runId, StopReason.USER_STOPPED)
                },
                compact = true,
            )
        }
    }
}

/**
 * 模式二：「主屏接管」专属聊天实时卡片（暖琥珀语义色，明确区分正在直接操作物理主屏，不含任何小窗按钮）。
 */
@Composable
private fun PrimaryScreenTakeoverChatCard(
    snapshot: AutomationSessionSnapshot,
    onInspectSteps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = isSystemInDarkTheme()
    val colors = MaterialTheme.colorScheme
    val amberAccent = if (dark) androidx.compose.ui.graphics.Color(0xFFFFB74D) else androidx.compose.ui.graphics.Color(0xFFD97706)
    val amberBg = if (dark) androidx.compose.ui.graphics.Color(0xFF452C0A) else androidx.compose.ui.graphics.Color(0xFFFEF3C7)
    val amberFg = if (dark) androidx.compose.ui.graphics.Color(0xFFFFD699) else androidx.compose.ui.graphics.Color(0xFF92400E)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = colors.surfaceContainerLow,
        tonalElevation = 2.dp,
        border = BorderStroke(1.2.dp, amberAccent.copy(alpha = 0.5f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = amberBg,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(amberAccent),
                        )
                        Text(
                            text = "主屏接管",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = amberFg,
                        )
                    }
                }
                Text(
                    text = snapshot.targetAppLabel?.takeIf { it.isNotBlank() } ?: "当前屏幕",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "请勿误触屏幕",
                    style = MaterialTheme.typography.labelSmall,
                    color = amberAccent,
                )
                IconButton(
                    onClick = onInspectSteps,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.FormatListBulleted,
                        contentDescription = "查看执行步骤",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            AutomationControlBar(
                snapshot = snapshot,
                onPause = { PhoneAutomationCoordinator.pause(snapshot.runId) },
                onResumeOrHandBack = { PhoneAutomationCoordinator.resumeOrHandBack(snapshot.runId) },
                onTakeOver = { PhoneAutomationCoordinator.takeOver(snapshot.runId) },
                onOpenSupplement = { PhoneAutomationCoordinator.openSupplement(snapshot.runId) },
                onSubmitSupplement = { text ->
                    PhoneAutomationCoordinator.submitSupplement(snapshot.runId, text, resumeIfPaused = true)
                },
                onCancelSupplement = { PhoneAutomationCoordinator.cancelSupplement(snapshot.runId) },
                onStop = {
                    PhoneAutomationCoordinator.stop(snapshot.runId, StopReason.USER_STOPPED)
                },
                compact = true,
            )
        }
    }
}

@Composable
private fun PhoneAutomationGlobalStrip(
    snapshot: AutomationSessionSnapshot,
    onJumpToChat: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = colors.secondaryContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
            )
            // 不跨会话泄露其他对话的任务详情，仅显示最小运行标识与进度
            Text(
                text = "另一对话正在执行手机操作 · ${snapshot.executedSteps}/${snapshot.maxSteps} 步",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!snapshot.owner.callerChatId.isNullOrBlank()) {
                TextButton(
                    onClick = onJumpToChat,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("查看", style = MaterialTheme.typography.labelMedium)
                }
            }
            FilledTonalButton(
                onClick = onStop,
                shape = KiyoriUiShapes.control,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                ),
            ) {
                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(2.dp))
                Text("停止", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun PhoneAutomationLiveStepsDrawer(
    snapshot: AutomationSessionSnapshot,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.58f,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "实时操作步骤",
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            showScrollHandle = false,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "${snapshot.targetAppLabel ?: "AI 控屏"} · 已执行 ${snapshot.executedActionCount} 动作（第 ${snapshot.executedSteps}/${snapshot.maxSteps} 轮）",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                HorizontalDivider(color = colors.outlineVariant)
            }

            if (snapshot.steps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                ) {
                    Text(
                        text = snapshot.currentStatusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(snapshot.steps.reversed(), key = { "${it.stepNumber}_${it.timestampMs}" }) { step ->
                        val (stepIcon, stepTint, statusNote) = when (step.status) {
                            ReceiptStatus.EFFECT_OBSERVED -> Triple(Icons.Filled.CheckCircle, colors.primary, "已确认生效")
                            ReceiptStatus.ACCEPTED -> Triple(Icons.Filled.HourglassTop, colors.secondary, "已发送，正在查看结果")
                            ReceiptStatus.OUTCOME_UNKNOWN -> Triple(Icons.Filled.WarningAmber, colors.tertiary, "结果待确认")
                            ReceiptStatus.NO_EFFECT -> Triple(Icons.Filled.WarningAmber, colors.error, "未看到预期变化")
                            else -> Triple(Icons.Filled.ErrorOutline, colors.error, "未执行")
                        }
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = colors.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = stepIcon,
                                    contentDescription = statusNote,
                                    tint = stepTint,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(16.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "第 ${step.stepNumber} 步 · ${step.title}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onSurface,
                                    )
                                    val detailLine = buildString {
                                        append(statusNote)
                                        step.reasonCode?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                                        if (step.message.isNotBlank()) append(" · ").append(step.message)
                                    }
                                    Text(
                                        text = detailLine,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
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

/**
 * 平板/折叠屏大屏双栏内嵌预览面板（>= 840dp 激活）：
 * - 与悬浮小窗通过 [PreviewState.INLINE] / [PreviewState.FLOATING] 严格互斥，同一时刻只挂载一个 Surface；
 * - 内置多点触控接管、实时动作反馈波纹、一键弹出独立小窗及实时步骤流。
 */
@Composable
fun PhoneAutomationTabletPreviewPane(
    snapshot: AutomationSessionSnapshot,
    onPopOutToFloating: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val displayId = snapshot.displayId ?: return
    val agentId = snapshot.owner.legacyAgentId

    val previewEpoch = remember(snapshot.runId, agentId, displayId) {
        ShowerController.nextPreviewEpoch(agentId)
    }
    var blockedHintVisible by remember { mutableStateOf(false) }

    LaunchedEffect(blockedHintVisible) {
        if (blockedHintVisible) {
            delay(1_600L)
            blockedHintVisible = false
        }
    }

    // 进入大屏内嵌面板时声明 INLINE（悬浮小窗自动隐身）；离开时切回 FLOATING
    DisposableEffect(snapshot.runId) {
        PhoneAutomationCoordinator.updatePreviewState(snapshot.runId, PreviewState.INLINE)
        onDispose {
            val latest = PhoneAutomationCoordinator.findSession(snapshot.runId)
            if (latest?.isActive == true && latest.previewState == PreviewState.INLINE) {
                PhoneAutomationCoordinator.updatePreviewState(snapshot.runId, PreviewState.FLOATING)
            }
        }
    }

    val videoSize = remember(agentId, displayId, snapshot.currentGeometryRevision) {
        ShowerController.getVideoSize(agentId)
    }
    val dispW = videoSize?.first?.takeIf { it > 0 } ?: 720
    val dispH = videoSize?.second?.takeIf { it > 0 } ?: 1600

    Surface(
        modifier = modifier
            .width(340.dp)
            .fillMaxHeight()
            .padding(top = 8.dp, bottom = 8.dp, end = 12.dp),
        shape = KiyoriUiShapes.card,
        color = colors.surfaceContainerLow,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 面板顶栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Smartphone,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = snapshot.targetAppLabel?.takeIf { it.isNotBlank() } ?: "独立虚拟屏 #$displayId",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "实时预览 · #${displayId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = {
                        onPopOutToFloating()
                        PhoneAutomationCoordinator.updatePreviewState(snapshot.runId, PreviewState.FLOATING)
                        VirtualDisplayOverlay.getInstance(context, agentId).show(displayId)
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PictureInPictureAlt,
                        contentDescription = "弹出为悬浮小窗",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = {
                        PhoneAutomationCoordinator.requestMoveTaskToMain(snapshot.runId) {}
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.OpenInNew,
                        contentDescription = "移回主屏继续",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            HorizontalDivider(color = colors.outlineVariant)

            // 预览画面主体
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                VirtualDisplayPreviewHost(
                    agentId = agentId,
                    displayId = displayId,
                    displayWidth = dispW,
                    displayHeight = dispH,
                    controlState = snapshot.controlState,
                    previewEpoch = previewEpoch,
                    activeFeedback = snapshot.activeFeedback,
                    onBlockedTouchHint = { blockedHintVisible = true },
                    currentPageKey = snapshot.currentPageKey,
                    currentControlEpoch = snapshot.controlEpoch,
                    currentGeometryRevision = snapshot.currentGeometryRevision,
                )

                androidx.compose.animation.AnimatedVisibility(
                    visible = blockedHintVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp),
                ) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = colors.inverseSurface.copy(alpha = 0.9f),
                    ) {
                        Text(
                            text = "AI 执行中，先点下方「接管」即可直接操作",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inverseOnSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.outlineVariant)

            // 共享统一控制栏
            AutomationControlBar(
                snapshot = snapshot,
                onPause = { PhoneAutomationCoordinator.pause(snapshot.runId) },
                onResumeOrHandBack = { PhoneAutomationCoordinator.resumeOrHandBack(snapshot.runId) },
                onTakeOver = { PhoneAutomationCoordinator.takeOver(snapshot.runId) },
                onOpenSupplement = { PhoneAutomationCoordinator.openSupplement(snapshot.runId) },
                onSubmitSupplement = { text ->
                    PhoneAutomationCoordinator.submitSupplement(snapshot.runId, text, resumeIfPaused = true)
                },
                onCancelSupplement = { PhoneAutomationCoordinator.cancelSupplement(snapshot.runId) },
                onStop = {
                    PhoneAutomationCoordinator.stop(snapshot.runId, StopReason.USER_STOPPED)
                    PhoneAutomationCoordinator.releaseDisplay(snapshot.runId, ClosePolicy.RELEASE_DISPLAY)
                },
                compact = true,
                showVirtualBack = true,
                onVirtualBack = {
                    scope.launch(Dispatchers.IO) {
                        val v2 = ShowerController.getV2Client(agentId)
                        if (v2 != null) v2.injectBackKey()
                        else ShowerController.key(agentId, KeyEvent.KEYCODE_BACK)
                    }
                },
            )
        }
    }
}
