package com.kiyori.ui.common.displays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.runtime.tools.agent.session.AutomationSessionSnapshot
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.TaskState
import com.kiyori.ui.components.KiyoriOutlinedTextField

private val QUICK_SUPPLEMENT_SUGGESTIONS = listOf(
    "先不要修改，只查看当前状态",
    "返回上一页",
    "停在这里等我确认",
)

/**
 * 手机自动化 2.0 统一控制栏（悬浮小窗、平板内嵌预览、聊天实时卡片、实时抽屉共用）：
 * - 常规宽度采用等宽精致按钮轨道，窄屏或大字号自动平滑退回 FlowRow，确保 >=38dp 触控热区零裁切；
 * - 顶部状态条可通过 [showStatusHeader] 按需关闭，避免与外层实时卡片重复堆叠双层胶囊；
 * - 内置人工接管/等待确认语义提示条，以及带快捷芯片的实时补充指令输入区；
 * - 柔红语义的「停止」始终一级可见，绝不藏进折叠菜单。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutomationControlBar(
    snapshot: AutomationSessionSnapshot,
    onPause: () -> Unit,
    onResumeOrHandBack: () -> Unit,
    onTakeOver: () -> Unit,
    onOpenSupplement: () -> Unit,
    onSubmitSupplement: (String) -> Unit,
    onCancelSupplement: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showVirtualBack: Boolean = false,
    onVirtualBack: (() -> Unit)? = null,
    showStatusHeader: Boolean = true,
    showStopButton: Boolean = true,
    autoFocusSupplement: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = rememberKiyoriUiTokens()
    val fontScale = LocalDensity.current.fontScale
    var supplementText by rememberSaveable(snapshot.runId) { mutableStateOf("") }

    val statusAccent = when {
        snapshot.taskState == TaskState.WAITING_USER -> tokens.colors.warning
        snapshot.controlState == ControlState.HUMAN -> tokens.colors.success
        snapshot.controlState == ControlState.PAUSED || snapshot.controlState == ControlState.REVOKING -> colors.secondary
        else -> colors.primary
    }

    val controlBadgeText = when {
        snapshot.taskState == TaskState.WAITING_USER -> "等待确认"
        snapshot.controlState == ControlState.HUMAN -> "由你操作"
        snapshot.controlState == ControlState.PAUSED -> "已暂停"
        snapshot.controlState == ControlState.REVOKING -> "暂停中"
        snapshot.taskState == TaskState.VERIFYING -> "核验中"
        else -> "AI 执行中"
    }

    val controlBadgeContainer = when {
        snapshot.taskState == TaskState.WAITING_USER -> tokens.colors.warningContainer
        snapshot.controlState == ControlState.HUMAN -> tokens.colors.successContainer
        snapshot.controlState == ControlState.PAUSED || snapshot.controlState == ControlState.REVOKING -> colors.secondaryContainer
        else -> colors.primaryContainer
    }

    val controlBadgeContent = when {
        snapshot.taskState == TaskState.WAITING_USER -> tokens.colors.warning
        snapshot.controlState == ControlState.HUMAN -> tokens.colors.success
        snapshot.controlState == ControlState.PAUSED || snapshot.controlState == ControlState.REVOKING -> colors.onSecondaryContainer
        else -> colors.onPrimaryContainer
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (compact) 12.dp else 14.dp,
                vertical = if (compact) 8.dp else 10.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 可选状态行（供平板面板或独立容器展示；聊天实时卡片由自身承载更精致的主标题行）
        if (showStatusHeader) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = controlBadgeContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(statusAccent),
                        )
                        Text(
                            text = controlBadgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = controlBadgeContent,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = snapshot.currentStatusText,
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
            }
        }

        // 人工接管或等待用户确认时的清晰语义提示条
        AnimatedVisibility(
            visible = snapshot.controlState == ControlState.HUMAN || snapshot.taskState == TaskState.WAITING_USER,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            val isWaiting = snapshot.taskState == TaskState.WAITING_USER
            val bannerBg = if (isWaiting) tokens.colors.warningContainer else tokens.colors.successContainer
            val bannerFg = if (isWaiting) tokens.colors.warning else tokens.colors.success
            val bannerText = if (isWaiting) {
                snapshot.waitingReason?.takeIf { it.isNotBlank() } ?: "需要你先确认当前页面后再继续。"
            } else {
                "当前由你直接操控屏幕，完成后点击「交还 AI」继续任务。"
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = bannerBg.copy(alpha = 0.78f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (isWaiting) Icons.Filled.WarningAmber else Icons.Filled.PanTool,
                        contentDescription = null,
                        tint = bannerFg,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = bannerText,
                        style = MaterialTheme.typography.labelSmall,
                        color = bannerFg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // 内联补充指令编辑器（带快捷建议芯片，打开时自动暂停或保持接管）
        AnimatedVisibility(
            visible = snapshot.supplementDraftOpen,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceContainerLow,
                border = BorderStroke(0.75.dp, colors.outlineVariant.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QUICK_SUPPLEMENT_SUGGESTIONS.forEach { preset ->
                            Surface(
                                onClick = { supplementText = preset },
                                shape = KiyoriUiShapes.pill,
                                color = colors.surfaceContainerLowest,
                                border = BorderStroke(0.7.dp, colors.outlineVariant.copy(alpha = 0.6f)),
                            ) {
                                Text(
                                    text = preset,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                    val supplementFocusRequester = remember { FocusRequester() }
                    LaunchedEffect(autoFocusSupplement) {
                        if (autoFocusSupplement) {
                            runCatching { supplementFocusRequester.requestFocus() }
                        }
                    }
                    KiyoriOutlinedTextField(
                        value = supplementText,
                        onValueChange = { supplementText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(supplementFocusRequester),
                        placeholder = {
                            Text(
                                text = if (snapshot.controlState == ControlState.HUMAN) {
                                    "补充说明（提交后仍保持由你操作）"
                                } else {
                                    "输入补充要求，例如：只看价格不要下单…"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                val trimmed = supplementText.trim()
                                if (trimmed.isNotEmpty()) {
                                    onSubmitSupplement(trimmed)
                                    supplementText = ""
                                }
                            },
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                supplementText = ""
                                onCancelSupplement()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text("取消", style = MaterialTheme.typography.labelMedium)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        FilledTonalButton(
                            onClick = {
                                val trimmed = supplementText.trim()
                                if (trimmed.isNotEmpty()) {
                                    onSubmitSupplement(trimmed)
                                    supplementText = ""
                                }
                            },
                            enabled = supplementText.isNotBlank(),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("发送补充", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // 统一控制动作轨道：常规宽度下精致等宽排布，窄屏/大字号自动折行零截断
        val actionItems = buildList {
            if (snapshot.controlState == ControlState.AI) {
                add(
                    ControlActionSpec(
                        label = "暂停",
                        icon = Icons.Filled.Pause,
                        tone = ControlActionTone.NEUTRAL,
                        onClick = onPause,
                    ),
                )
            } else if (snapshot.controlState == ControlState.PAUSED) {
                add(
                    ControlActionSpec(
                        label = "继续",
                        icon = Icons.Filled.PlayArrow,
                        tone = ControlActionTone.PRIMARY,
                        onClick = onResumeOrHandBack,
                    ),
                )
            }

            if (snapshot.controlState == ControlState.HUMAN) {
                add(
                    ControlActionSpec(
                        label = "交还 AI",
                        icon = Icons.Filled.SmartToy,
                        tone = ControlActionTone.PRIMARY,
                        onClick = onResumeOrHandBack,
                    ),
                )
            } else {
                add(
                    ControlActionSpec(
                        label = "接管",
                        icon = Icons.Filled.PanTool,
                        tone = ControlActionTone.NEUTRAL,
                        onClick = onTakeOver,
                    ),
                )
            }

            add(
                ControlActionSpec(
                    label = if (snapshot.supplementDraftOpen) "收起" else "补充",
                    icon = Icons.Filled.EditNote,
                    tone = if (snapshot.supplementDraftOpen) ControlActionTone.PRIMARY else ControlActionTone.NEUTRAL,
                    onClick = {
                        if (snapshot.supplementDraftOpen) onCancelSupplement() else onOpenSupplement()
                    },
                ),
            )

            if (showVirtualBack && snapshot.controlState == ControlState.HUMAN && onVirtualBack != null) {
                add(
                    ControlActionSpec(
                        label = "返回",
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        tone = ControlActionTone.NEUTRAL,
                        onClick = onVirtualBack,
                    ),
                )
            }

            if (showStopButton) {
                add(
                    ControlActionSpec(
                        label = "停止",
                        icon = Icons.Filled.Stop,
                        tone = ControlActionTone.DANGER,
                        onClick = onStop,
                    ),
                )
            }
        }

        val btnHeight = if (compact) 36.dp else 40.dp
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useBalancedRow = maxWidth >= 286.dp && fontScale <= 1.25f && actionItems.size <= 4
            if (useBalancedRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actionItems.forEach { item ->
                        ControlRailButton(
                            spec = item,
                            modifier = Modifier
                                .weight(1f)
                                .height(btnHeight),
                        )
                    }
                }
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    actionItems.forEach { item ->
                        ControlRailButton(
                            spec = item,
                            modifier = Modifier.heightIn(min = btnHeight),
                        )
                    }
                }
            }
        }
    }
}

private enum class ControlActionTone {
    NEUTRAL,
    PRIMARY,
    DANGER,
}

private data class ControlActionSpec(
    val label: String,
    val icon: ImageVector,
    val tone: ControlActionTone,
    val onClick: () -> Unit,
)

@Composable
private fun ControlRailButton(
    spec: ControlActionSpec,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val (bg, fg, borderColor) = when (spec.tone) {
        ControlActionTone.PRIMARY -> Triple(
            colors.primaryContainer.copy(alpha = 0.88f),
            colors.onPrimaryContainer,
            colors.primary.copy(alpha = 0.25f),
        )
        ControlActionTone.DANGER -> Triple(
            colors.errorContainer.copy(alpha = 0.72f),
            colors.onErrorContainer,
            colors.error.copy(alpha = 0.20f),
        )
        ControlActionTone.NEUTRAL -> Triple(
            colors.surfaceContainerLow,
            colors.onSurface,
            colors.outlineVariant.copy(alpha = 0.65f),
        )
    }

    Surface(
        onClick = spec.onClick,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                tint = if (spec.tone == ControlActionTone.DANGER) colors.error else fg.copy(alpha = 0.9f),
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (spec.tone == ControlActionTone.NEUTRAL) FontWeight.Medium else FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
