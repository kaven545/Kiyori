package com.kiyori.feature.chat.components

import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.ui.chat.receiptStatusLabel
import com.kiyori.ui.chat.screenObservationLabel
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSubagentIcons
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.session.AutomationSessionSnapshot
import com.kiyori.runtime.tools.agent.session.AutomationStepSummary
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.PreviewState
import com.kiyori.runtime.tools.agent.session.ReceiptStatus
import com.kiyori.runtime.tools.agent.session.StopReason
import com.kiyori.runtime.tools.agent.session.TaskState
import com.kiyori.runtime.tools.agent.session.VirtualDisplayAppCatalog
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import com.kiyori.ui.common.displays.AutomationControlBar
import com.kiyori.ui.common.displays.VirtualDisplayOverlay
import com.kiyori.ui.common.displays.VirtualDisplayPreviewHost
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 聊天页顶栏手机自动化实时状态区：
 * - 当前对话存在活跃任务时，展示清透分层的实况接管卡片（应用真图标、单层状态副标题、平滑进度条、可点实时状态条与等宽控制栏）；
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

    var inspectedStepsRunId by remember(currentChatId) { mutableStateOf<String?>(null) }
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
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PhoneAutomationLiveActivityCard(
                        snapshot = active,
                        onInspectSteps = { inspectedStepsRunId = active.runId },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                    // 同对话存在多个活跃控屏任务时提供精致水平切换胶囊条
                    if (currentActive.size > 1) {
                        val headerTokens = rememberKiyoriUiTokens()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "活跃任务 (${currentActive.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            currentActive.forEach { item ->
                                val isCurrent = item.runId == active.runId
                                val dotColor = when {
                                    item.controlState == ControlState.HUMAN -> headerTokens.colors.success
                                    item.controlState == ControlState.PAUSED -> MaterialTheme.colorScheme.secondary
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                val chipMist = com.kiyori.design.theme.kiyoriMistBackdropColors()
                                Surface(
                                    onClick = { selectedActiveRunId = item.runId },
                                    shape = KiyoriUiShapes.pill,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        chipMist.pillFill
                                    },
                                    border = BorderStroke(
                                        width = com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                        } else {
                                            chipMist.pillHairline
                                        },
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(dotColor),
                                        )
                                        Text(
                                            text = item.targetAppLabel?.takeIf { it.isNotBlank() }
                                                ?: if (item.isHostedDisplay) "小窗任务" else "主屏任务",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isCurrent) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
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
 * 聊天实时控屏卡片（小窗接管与主屏接管共享统一优雅层级，通过柔和语义色与真实应用图标自然区分）：
 * - 清透白/暗表层 + 极细语义描边，与聊天页气泡、思考胶囊视觉完全融合；
 * - 左：真实应用图标 + 呼吸态角标圆点；中：应用名 + 单行「小窗/主屏 · 当前掌控者」；右：小窗显隐 + 步骤抽屉入口；
 * - 中段：2.5dp 细腻进度条 + 可点实时动作条（展示当前动作与步数）；
 * - 底栏：等宽平衡的控制按钮轨道（暂停/继续 · 接管/交还 · 补充 · 停止）。
 */
@Composable
private fun PhoneAutomationLiveActivityCard(
    snapshot: AutomationSessionSnapshot,
    onInspectSteps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val tokens = rememberKiyoriUiTokens()
    val isDark = isSystemInDarkTheme()

    val isHosted = snapshot.isHostedDisplay
    val isHuman = snapshot.controlState == ControlState.HUMAN
    val isPaused = snapshot.controlState == ControlState.PAUSED || snapshot.controlState == ControlState.REVOKING
    val isWaiting = snapshot.taskState == TaskState.WAITING_USER
    val isPulsing = snapshot.controlState == ControlState.AI && !isWaiting

    val amberAccent = if (isDark) Color(0xFFFFB74D) else Color(0xFFD97706)
    val accentColor = when {
        isWaiting -> tokens.colors.warning
        isHuman -> tokens.colors.success
        isPaused -> colors.secondary
        !isHosted -> amberAccent
        else -> colors.primary
    }

    val cardBorderColor = when {
        isWaiting -> tokens.colors.warning.copy(alpha = 0.42f)
        isHuman -> tokens.colors.success.copy(alpha = 0.42f)
        !isHosted -> amberAccent.copy(alpha = 0.36f)
        else -> colors.outlineVariant.copy(alpha = if (isDark) 0.7f else 0.72f)
    }

    val ownerStateLabel = when {
        isWaiting -> "等待你确认"
        isHuman -> "由你操作"
        snapshot.controlState == ControlState.PAUSED -> "已暂停"
        snapshot.controlState == ControlState.REVOKING -> "正在暂停"
        snapshot.taskState == TaskState.VERIFYING -> "核验结果中"
        else -> "AI 执行中"
    }

    val modeSubtitle = buildString {
        append(if (isHosted) "小窗" else "主屏")
        append(" · ")
        append(ownerStateLabel)
        if (!isHosted && snapshot.controlState == ControlState.AI) {
            append(" · 请勿误触")
        }
    }

    val appTitle = snapshot.targetAppLabel?.takeIf { it.isNotBlank() }
        ?: if (isHosted) "AI 小窗控屏" else "AI 主屏控屏"

    val appIconBmp = remember(snapshot.targetAppPackage) {
        snapshot.targetAppPackage?.takeIf { it.isNotBlank() }?.let { pkg ->
            VirtualDisplayAppCatalog.loadAppIconBitmap(context, pkg, 96)
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = colors.surfaceContainerLowest,
        tonalElevation = if (isDark) 2.dp else 0.dp,
        shadowElevation = if (isDark) 0.dp else 1.dp,
        border = BorderStroke(0.85.dp, cardBorderColor),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 1. 顶部主体行：真实应用图标 + 标题/单行状态副标题 + 快捷胶囊操作
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 10.dp, top = 11.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiveAppIconBadge(
                    iconBitmap = appIconBmp,
                    accentColor = accentColor,
                    isPulsing = isPulsing,
                    surfaceColor = colors.surfaceContainerLowest,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = appTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        LiveStatusPulseDot(
                            color = accentColor,
                            pulsing = isPulsing,
                        )
                        Text(
                            text = modeSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (isHuman || isWaiting || !isHosted) accentColor else colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // 小窗显隐切换胶囊
                if (isHosted && snapshot.displayId != null && snapshot.previewState != PreviewState.INLINE) {
                    val isDocked = snapshot.previewState == PreviewState.DOCKED
                    Surface(
                        onClick = {
                            if (isDocked) {
                                VirtualDisplayRegistry.focusFloatingDisplay(context, snapshot.owner.legacyAgentId)
                                PhoneAutomationCoordinator.updatePreviewState(snapshot.runId, PreviewState.FLOATING)
                            } else {
                                VirtualDisplayRegistry.dockDisplay(context, snapshot.owner.legacyAgentId)
                                PhoneAutomationCoordinator.updatePreviewState(snapshot.runId, PreviewState.DOCKED)
                            }
                        },
                        shape = KiyoriUiShapes.pill,
                        color = if (isDocked) colors.primaryContainer.copy(alpha = 0.85f) else colors.surfaceContainerLow,
                        border = BorderStroke(
                            width = 0.7.dp,
                            color = if (isDocked) colors.primary.copy(alpha = 0.28f) else colors.outlineVariant.copy(alpha = 0.6f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PictureInPictureAlt,
                                contentDescription = null,
                                tint = if (isDocked) colors.onPrimaryContainer else colors.primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = if (isDocked) "展开" else "收起",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (isDocked) colors.onPrimaryContainer else colors.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // 实时步骤抽屉入口胶囊
                Surface(
                    onClick = onInspectSteps,
                    shape = KiyoriUiShapes.pill,
                    color = colors.surfaceContainerLow,
                    border = BorderStroke(0.7.dp, colors.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                            contentDescription = "查看实时操作步骤",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (snapshot.steps.isNotEmpty()) "${snapshot.steps.size} 步" else "步骤",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (snapshot.observationChannel != null || snapshot.confirmedKeys != null) {
                Text(
                    text = listOfNotNull(
                        snapshot.observationChannel?.let { screenObservationLabel(it) },
                        snapshot.confirmedKeys?.let { stringResource(R.string.screen_control_keys, it) },
                    ).joinToString("  ·  "),
                    modifier = Modifier.padding(horizontal = 12.dp),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            // 2. 细腻 2.5dp 进度轨道
            val isIndeterminate = (snapshot.taskState == TaskState.PREPARING || snapshot.taskState == TaskState.OPENING) &&
                snapshot.executedSteps == 0 && snapshot.controlState == ControlState.AI
            val rawProgress = if (snapshot.maxSteps > 0) {
                (snapshot.executedSteps.toFloat() / snapshot.maxSteps.toFloat()).coerceIn(0.04f, 1f)
            } else 0.08f
            val animatedProgress by animateFloatAsState(
                targetValue = rawProgress,
                animationSpec = tween(durationMillis = 280),
                label = "ScreenControlProgress",
            )
            if (isIndeterminate) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .height(2.5.dp)
                        .clip(KiyoriUiShapes.pill),
                    color = accentColor,
                    trackColor = accentColor.copy(alpha = 0.14f),
                    strokeCap = StrokeCap.Round,
                )
            } else {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .height(2.5.dp)
                        .clip(KiyoriUiShapes.pill),
                    color = accentColor,
                    trackColor = accentColor.copy(alpha = 0.14f),
                    strokeCap = StrokeCap.Round,
                    drawStopIndicator = {},
                )
            }

            // 3. 可点实时动作条（展示 AI 刚刚在做什么 + 步数进度 + 点击进入步骤抽屉）
            Surface(
                onClick = onInspectSteps,
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceContainerLow.copy(alpha = if (isDark) 0.72f else 0.78f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = snapshot.currentStatusText.ifBlank { "正在观察屏幕…" },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${snapshot.executedSteps}/${snapshot.maxSteps}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(15.dp),
                    )
                }
            }

            // 4. 统一平衡控制栏（不重复渲染状态行）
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
                showStatusHeader = false,
            )
        }
    }
}

@Composable
private fun LiveAppIconBadge(
    iconBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    accentColor: Color,
    isPulsing: Boolean,
    surfaceColor: Color,
) {
    val colors = MaterialTheme.colorScheme
    Box(modifier = Modifier.size(38.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.primaryContainer.copy(alpha = 0.52f))
                .border(0.6.dp, colors.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = KiyoriSubagentIcons.ScreenControl,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(11.dp)
                .clip(CircleShape)
                .background(surfaceColor)
                .padding(2.dp),
            contentAlignment = Alignment.Center,
        ) {
            LiveStatusPulseDot(
                color = accentColor,
                pulsing = isPulsing,
                sizeDp = 7,
            )
        }
    }
}

@Composable
private fun LiveStatusPulseDot(
    color: Color,
    pulsing: Boolean,
    sizeDp: Int = 6,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val dotAlpha = if (!pulsing || reducedMotion) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "LiveStatusDotPulse")
        val v by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "LiveStatusDotAlpha",
        )
        v
    }
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .alpha(dotAlpha)
            .clip(CircleShape)
            .background(color),
    )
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
        color = colors.surfaceContainerLowest,
        border = BorderStroke(0.8.dp, colors.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiveStatusPulseDot(
                color = colors.primary,
                pulsing = snapshot.controlState == ControlState.AI,
                sizeDp = 7,
            )
            // 不跨会话泄露其他对话的任务详情，仅显示最小运行标识与进度
            Text(
                text = "另一对话正在执行手机操作 · ${snapshot.executedSteps}/${snapshot.maxSteps} 步",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface,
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
            Surface(
                onClick = onStop,
                shape = KiyoriUiShapes.pill,
                color = colors.errorContainer.copy(alpha = 0.8f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, tint = colors.error, modifier = Modifier.size(13.dp))
                    Text("停止", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = colors.onErrorContainer)
                }
            }
        }
    }
}

private enum class LiveDrawerTab(val label: String) {
    STEPS("操作步骤"),
    DETAILS("运行详情"),
}

@Composable
private fun PhoneAutomationLiveStepsDrawer(
    snapshot: AutomationSessionSnapshot,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val tokens = rememberKiyoriUiTokens()
    var selectedTab by rememberSaveable(snapshot.runId) { mutableStateOf(LiveDrawerTab.STEPS) }

    val appTitle = snapshot.targetAppLabel?.takeIf { it.isNotBlank() }
        ?: if (snapshot.isHostedDisplay) "小窗任务" else "主屏任务"
    val appIconBmp = remember(snapshot.targetAppPackage) {
        snapshot.targetAppPackage?.takeIf { it.isNotBlank() }?.let { pkg ->
            VirtualDisplayAppCatalog.loadAppIconBitmap(context, pkg, 84)
        }
    }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "$appTitle · ${if (snapshot.isHostedDisplay) "小窗" else "主屏"}",
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            showScrollHandle = false,
        ) {
            // 固定头部：应用摘要 + 分段标签栏（操作步骤 | 运行详情）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(com.kiyori.design.theme.KiyoriUiShapes.small)
                            .background(colors.primaryContainer.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (appIconBmp != null) {
                            Image(bitmap = appIconBmp, contentDescription = null, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(
                                imageVector = KiyoriSubagentIcons.ScreenControl,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Text(
                        text = listOf(
                            snapshot.controlState.displayLabel,
                            stringResource(R.string.screen_control_actions, snapshot.executedActionCount),
                            stringResource(R.string.screen_control_rounds, snapshot.executedSteps, snapshot.maxSteps),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                // 精致分段切换条
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = colors.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        LiveDrawerTab.entries.forEach { tab ->
                            val active = tab == selectedTab
                            val tabTitle = if (tab == LiveDrawerTab.STEPS && snapshot.steps.isNotEmpty()) {
                                "${tab.label} (${snapshot.steps.size})"
                            } else tab.label
                            Surface(
                                onClick = { selectedTab = tab },
                                shape = RoundedCornerShape(8.dp),
                                color = if (active) colors.surfaceContainerLowest else Color.Transparent,
                                shadowElevation = if (active) 1.dp else 0.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(32.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = tabTitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (active) colors.onSurface else colors.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))

            // 动态填充剩余视口区域（半展开 / 全展开均自然扩展无多余留白）
            when (selectedTab) {
                LiveDrawerTab.STEPS -> {
                    if (snapshot.steps.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.2.dp,
                                    color = colors.primary,
                                )
                                Text(
                                    text = snapshot.currentStatusText.ifBlank { "正在观察屏幕并规划第一步…" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        val reversedSteps = remember(snapshot.steps) { snapshot.steps.reversed() }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            itemsIndexed(
                                items = reversedSteps,
                                key = { _, step -> "${step.stepNumber}_${step.timestampMs}" },
                            ) { index, step ->
                                LiveStepTimelineRow(
                                    step = step,
                                    isLatest = index == 0,
                                    isLast = index == reversedSteps.lastIndex,
                                    successColor = tokens.colors.success,
                                    warningColor = tokens.colors.warning,
                                )
                            }
                        }
                    }
                }

                LiveDrawerTab.DETAILS -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "intent_card") {
                            LiveDetailInfoCard(
                                label = "当前任务目标",
                                value = snapshot.intentSummary.ifBlank { "正在执行手机控屏任务" },
                            )
                        }
                        item(key = "runtime_meta") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainerLow,
                                border = BorderStroke(0.7.dp, colors.outlineVariant.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    LiveKeyValueRow("控制权", snapshot.controlState.displayLabel)
                                    LiveKeyValueRow(
                                        "执行通道",
                                        if (snapshot.isHostedDisplay) {
                                            "独立小窗${snapshot.displayId?.let { " (#$it)" }.orEmpty()}"
                                        } else "手机主屏",
                                    )
                                    LiveKeyValueRow(
                                        "定位能力",
                                        if (snapshot.capabilities.inspectTree) "语义节点树 + 视觉双通道" else "纯视觉坐标定位",
                                    )
                                    LiveKeyValueRow(
                                        "进度统计",
                                        "已执行 ${snapshot.executedActionCount} 次真实操作 · 第 ${snapshot.executedSteps}/${snapshot.maxSteps} 轮",
                                    )
                                    snapshot.targetAppPackage?.takeIf { it.isNotBlank() }?.let { pkg ->
                                        LiveKeyValueRow("目标包名", pkg)
                                    }
                                }
                            }
                        }
                        if (!snapshot.lastVerifiedFact.isNullOrBlank()) {
                            item(key = "verified_fact") {
                                LiveDetailInfoCard(
                                    label = "已核验事实",
                                    value = snapshot.lastVerifiedFact,
                                    accent = tokens.colors.success,
                                )
                            }
                        }
                    }
                }
            }

            // 固定底部操作栏：抽屉内可直接暂停/接管/补充/停止
            if (snapshot.isActive) {
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))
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
                    showStatusHeader = false,
                )
            }
        }
    }
}

@Composable
private fun LiveStepTimelineRow(
    step: AutomationStepSummary,
    isLatest: Boolean,
    isLast: Boolean,
    successColor: Color,
    warningColor: Color,
) {
    val colors = MaterialTheme.colorScheme
    val statusLabel = receiptStatusLabel(step.status)
    val (stepIcon, stepTint, badgeBg) = when (step.status) {
        ReceiptStatus.EFFECT_OBSERVED -> Triple(
            Icons.Filled.CheckCircle,
            successColor,
            successColor.copy(alpha = 0.13f),
        )
        ReceiptStatus.ACCEPTED -> Triple(
            Icons.Filled.HourglassTop,
            colors.primary,
            colors.primaryContainer.copy(alpha = 0.72f),
        )
        ReceiptStatus.OUTCOME_UNKNOWN -> Triple(
            Icons.Filled.WarningAmber,
            warningColor,
            warningColor.copy(alpha = 0.14f),
        )
        ReceiptStatus.NO_EFFECT -> Triple(
            Icons.Filled.WarningAmber,
            warningColor,
            warningColor.copy(alpha = 0.14f),
        )
        else -> Triple(
            Icons.Filled.ErrorOutline,
            colors.error,
            colors.errorContainer.copy(alpha = 0.75f),
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 左侧垂直时间轴节点与连线
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(20.dp),
        ) {
            Spacer(modifier = Modifier.height(6.dp))
            Icon(
                imageVector = stepIcon,
                contentDescription = statusLabel,
                tint = stepTint,
                modifier = Modifier.size(16.dp),
            )
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .weight(1f)
                        .padding(vertical = 3.dp)
                        .background(colors.outlineVariant.copy(alpha = 0.65f)),
                )
            }
        }

        // 右侧步骤内容卡
        Surface(
            shape = com.kiyori.design.theme.KiyoriUiShapes.card,
            color = if (isLatest) colors.surfaceContainerLow else colors.surfaceContainerLowest,
            border = BorderStroke(
                width = 0.7.dp,
                color = if (isLatest) stepTint.copy(alpha = 0.35f) else colors.outlineVariant.copy(alpha = 0.55f),
            ),
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 2.dp else 10.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "#${step.stepNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurfaceVariant,
                    )
                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = badgeBg,
                    ) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = stepTint,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                val detailLine = buildString {
                    if (step.elapsedMs > 0L) {
                        append(String.format(Locale.US, "%.1fs", step.elapsedMs / 1000.0))
                    }
                    step.reasonCode?.takeIf { it.isNotBlank() }?.let {
                        if (isNotEmpty()) append(" · ")
                        append(it)
                    }
                    if (step.message.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(step.message)
                    }
                }
                if (detailLine.isNotEmpty()) {
                    Text(
                        text = detailLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveDetailInfoCard(
    label: String,
    value: String,
    accent: Color? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = accent?.copy(alpha = 0.08f) ?: colors.surfaceContainerLow,
        border = BorderStroke(0.7.dp, accent?.copy(alpha = 0.28f) ?: colors.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent ?: colors.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface,
            )
        }
    }
}

@Composable
private fun LiveKeyValueRow(
    key: String,
    value: String,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}


/**
 * 平板/折叠屏大屏双栏内嵌预览面板（>= 840dp 激活）：
 * - 与悬浮小窗通过 [PreviewState.INLINE] / [PreviewState.FLOATING] 严格互斥，同一时刻只挂载一个 Surface；
 * - 内置多点触控接管、实时动作反馈波纹、一键弹出独立小窗及统一平衡控制栏。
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
    val tokens = rememberKiyoriUiTokens()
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
    val appIconBmp = remember(snapshot.targetAppPackage) {
        snapshot.targetAppPackage?.takeIf { it.isNotBlank() }?.let { pkg ->
            VirtualDisplayAppCatalog.loadAppIconBitmap(context, pkg, 84)
        }
    }
    val accent = when (snapshot.controlState) {
        ControlState.HUMAN -> tokens.colors.success
        ControlState.PAUSED, ControlState.REVOKING -> colors.secondary
        else -> colors.primary
    }

    Surface(
        modifier = modifier
            .width(348.dp)
            .fillMaxHeight()
            .padding(top = 8.dp, bottom = 8.dp, end = 12.dp),
        shape = KiyoriUiShapes.card,
        color = colors.surfaceContainerLowest,
        tonalElevation = 1.dp,
        border = BorderStroke(0.85.dp, colors.outlineVariant.copy(alpha = 0.72f)),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 面板顶栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiveAppIconBadge(
                    iconBitmap = appIconBmp,
                    accentColor = accent,
                    isPulsing = snapshot.controlState == ControlState.AI,
                    surfaceColor = colors.surfaceContainerLowest,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = snapshot.targetAppLabel?.takeIf { it.isNotBlank() } ?: "独立小窗",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "实时预览 · ${snapshot.controlState.displayLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                IconButton(
                    onClick = {
                        onPopOutToFloating()
                        PhoneAutomationCoordinator.updatePreviewState(snapshot.runId, PreviewState.FLOATING)
                        VirtualDisplayOverlay.getInstance(context, agentId).show(displayId)
                    },
                    modifier = Modifier.size(34.dp),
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
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "移回主屏继续",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))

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

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))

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
                },
                compact = true,
                showVirtualBack = true,
                onVirtualBack = {
                    scope.launch(Dispatchers.IO) {
                        val sessionClient = ShowerController.getSessionClient(agentId)
                        if (sessionClient != null) sessionClient.injectBackKey()
                        else ShowerController.key(agentId, KeyEvent.KEYCODE_BACK)
                    }
                },
            )
        }
    }
}
