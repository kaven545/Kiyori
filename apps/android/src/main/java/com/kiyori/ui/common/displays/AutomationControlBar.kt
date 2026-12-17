package com.kiyori.ui.common.displays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.tools.agent.session.AutomationSessionSnapshot
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.TaskState
import com.kiyori.ui.components.KiyoriOutlinedTextField

/**
 * 手机自动化 2.0 统一控制栏（悬浮小窗、平板内嵌预览、聊天实时卡片共用）：
 * - 统一直连单一状态快照与操作回调，无双轨状态；
 * - 使用 FlowRow 与 >=40dp 触控热区，在 200% 字体缩放和窄小窗下绝不重叠或截断；
 * - 红色 error 语义的「停止」始终一级可见，绝不藏进折叠菜单。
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
) {
    val colors = MaterialTheme.colorScheme
    var supplementText by rememberSaveable(snapshot.runId) { mutableStateOf("") }

    val statusDotColor = when {
        snapshot.controlState == ControlState.HUMAN -> colors.tertiary
        snapshot.controlState == ControlState.PAUSED || snapshot.controlState == ControlState.REVOKING -> colors.secondary
        snapshot.taskState == TaskState.WAITING_USER -> colors.error
        else -> colors.primary
    }

    val controlBadgeText = when {
        snapshot.taskState == TaskState.WAITING_USER -> "等待确认"
        snapshot.controlState == ControlState.HUMAN -> "由你操作"
        snapshot.controlState == ControlState.PAUSED -> "已暂停"
        snapshot.controlState == ControlState.REVOKING -> "正在暂停"
        snapshot.taskState == TaskState.VERIFYING -> "核验中"
        else -> "AI 执行中"
    }

    val controlBadgeContainer: Color = when {
        snapshot.taskState == TaskState.WAITING_USER -> colors.errorContainer
        snapshot.controlState == ControlState.HUMAN -> colors.tertiaryContainer
        snapshot.controlState == ControlState.PAUSED || snapshot.controlState == ControlState.REVOKING -> colors.secondaryContainer
        else -> colors.primaryContainer
    }

    val controlBadgeContent: Color = when {
        snapshot.taskState == TaskState.WAITING_USER -> colors.onErrorContainer
        snapshot.controlState == ControlState.HUMAN -> colors.onTertiaryContainer
        snapshot.controlState == ControlState.PAUSED || snapshot.controlState == ControlState.REVOKING -> colors.onSecondaryContainer
        else -> colors.onPrimaryContainer
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 8.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 状态行：实时语义状态 + 步数计数
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(statusDotColor),
            )
            Surface(
                shape = KiyoriUiShapes.pill,
                color = controlBadgeContainer,
            ) {
                Text(
                    text = controlBadgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = controlBadgeContent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    maxLines = 1,
                )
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
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }

        // 内联补充指令编辑器（打开时自动暂停或保持接管，提交后若原本为接管态仍保持由用户操作）
        AnimatedVisibility(
            visible = snapshot.supplementDraftOpen,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                KiyoriOutlinedTextField(
                    value = supplementText,
                    onValueChange = { supplementText = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            text = if (snapshot.controlState == ControlState.HUMAN) {
                                "写下补充说明（提交后仍保持由你操作）"
                            } else {
                                "补充要求，例如：只看价格不要下单…"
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
                    ) {
                        Text("取消")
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
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("发送补充", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // 统一控制动作行（大字号/窄小窗自动折行，绝不裁切）
        val buttonPadding = if (compact) PaddingValues(horizontal = 10.dp, vertical = 6.dp) else PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        val minButtonHeight = if (compact) 36.dp else 40.dp
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 暂停 / 继续
            if (snapshot.controlState == ControlState.AI) {
                FilledTonalButton(
                    onClick = onPause,
                    shape = KiyoriUiShapes.control,
                    contentPadding = buttonPadding,
                    modifier = Modifier.heightIn(min = minButtonHeight),
                ) {
                    Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("暂停", style = MaterialTheme.typography.labelMedium)
                }
            } else if (snapshot.controlState == ControlState.PAUSED) {
                FilledTonalButton(
                    onClick = onResumeOrHandBack,
                    shape = KiyoriUiShapes.control,
                    contentPadding = buttonPadding,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ),
                    modifier = Modifier.heightIn(min = minButtonHeight),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("继续", style = MaterialTheme.typography.labelMedium)
                }
            }

            // 接管 / 交还 AI
            if (snapshot.controlState == ControlState.HUMAN) {
                FilledTonalButton(
                    onClick = onResumeOrHandBack,
                    shape = KiyoriUiShapes.control,
                    contentPadding = buttonPadding,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ),
                    modifier = Modifier.heightIn(min = minButtonHeight),
                ) {
                    Icon(Icons.Filled.SmartToy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("交还 AI", style = MaterialTheme.typography.labelMedium)
                }
            } else {
                FilledTonalButton(
                    onClick = onTakeOver,
                    shape = KiyoriUiShapes.control,
                    contentPadding = buttonPadding,
                    modifier = Modifier.heightIn(min = minButtonHeight),
                ) {
                    Icon(Icons.Filled.PanTool, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("接管", style = MaterialTheme.typography.labelMedium)
                }
            }

            // 补充
            FilledTonalButton(
                onClick = {
                    if (snapshot.supplementDraftOpen) onCancelSupplement() else onOpenSupplement()
                },
                shape = KiyoriUiShapes.control,
                contentPadding = buttonPadding,
                modifier = Modifier.heightIn(min = minButtonHeight),
            ) {
                Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("补充", style = MaterialTheme.typography.labelMedium)
            }

            // 虚拟屏人工接管时的返回键
            if (showVirtualBack && snapshot.controlState == ControlState.HUMAN && onVirtualBack != null) {
                IconButton(
                    onClick = onVirtualBack,
                    modifier = Modifier.size(minButtonHeight),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "虚拟屏返回",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // 停止（始终一级暴露，errorContainer 语义）
            FilledTonalButton(
                onClick = onStop,
                shape = KiyoriUiShapes.control,
                contentPadding = buttonPadding,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                ),
                modifier = Modifier.heightIn(min = minButtonHeight),
            ) {
                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("停止", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
