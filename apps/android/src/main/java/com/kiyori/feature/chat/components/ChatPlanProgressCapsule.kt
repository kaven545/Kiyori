package com.kiyori.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Pending
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.ChatPlanSnapshot
import com.kiyori.data.agent.ChatTask
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * 聊天界面顶栏下方的「目标与任务进度胶囊」（参考 Antigravity 实时步骤条 × Codex Goal）。
 * 仅在当前对话存在 Goal 或 AI 规划 Tasks 时显示；日常无计划对话或刚开启计划模式尚未生成计划时 0 占位、完全静默。
 */
@Composable
internal fun ChatPlanProgressCapsule(
    chatId: String?,
    repository: ConversationWorkspaceRepository,
    onOpenWorkbench: () -> Unit,
    isArchived: Boolean = false,
    onRestoreArchived: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val observedPlan by remember(chatId, repository) {
        if (chatId.isNullOrBlank()) flowOf(null)
        else repository.observePlan(chatId)
    }.collectAsState(initial = null)

    // collectAsState 在切换对话后可能暂时保留上一条快照，不能把旧计划操作绑定到新会话。
    val plan = observedPlan?.takeIf { it.chatId == chatId }
    var expanded by rememberSaveable(chatId) { mutableStateOf(false) }
    val isPlanCompleted = plan?.isCompleted == true
    val completionSignature = remember(plan) {
        val p = plan ?: return@remember ""
        "${p.goal?.updatedAt ?: 0L}:${p.tasks.size}:${p.resolvedTasks}:${p.goal?.status.orEmpty()}"
    }
    var dismissedCompletedSig by rememberSaveable(chatId) { mutableStateOf<String?>(null) }
    val showPlanCapsule = plan?.hasContent == true &&
        !(isPlanCompleted && dismissedCompletedSig == completionSignature)
    val scope = rememberCoroutineScope()

    Column(modifier = modifier.fillMaxWidth()) {
        // 归档对话顶部柔和提示条（支持 1 键还原回「最近」及原项目，对齐 0.5dp 发丝边与 48dp 触控区）
        AnimatedVisibility(
            visible = isArchived && !chatId.isNullOrBlank(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            val orange = KiyoriSemanticTone.ORANGE.resolveColors()
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = KiyoriUiShapes.pill,
                color = orange.container.copy(alpha = 0.9f),
                border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, orange.icon.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Archive,
                        contentDescription = null,
                        tint = orange.icon,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.chat_archived_banner),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = orange.icon,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onRestoreArchived != null) {
                        TextButton(
                            onClick = onRestoreArchived,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Unarchive,
                                contentDescription = null,
                                tint = orange.icon,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.chat_unarchive_action),
                                style = MaterialTheme.typography.labelMedium,
                                color = orange.icon,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showPlanCapsule,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            val snapshot = plan ?: return@AnimatedVisibility
            ChatPlanCapsuleBody(
                plan = snapshot,
                isCompleted = isPlanCompleted,
                expanded = expanded,
                onToggleExpand = { expanded = !expanded },
                onDismissCompleted = {
                    expanded = false
                    dismissedCompletedSig = completionSignature
                },
                onClearCompletedPlan = {
                    expanded = false
                    scope.launch {
                        runCatching { repository.clearPlan(snapshot.chatId) }
                    }
                },
                onToggleTaskDone = { task ->
                    val next = if (task.taskStatus == ChatTaskStatus.DONE) {
                        ChatTaskStatus.PENDING
                    } else {
                        ChatTaskStatus.DONE
                    }
                    scope.launch {
                        runCatching { repository.updateTask(task.taskId, status = next) }
                    }
                },
                onOpenWorkbench = {
                    expanded = false
                    onOpenWorkbench()
                },
            )
        }
    }
}

@Composable
private fun ChatPlanCapsuleBody(
    plan: ChatPlanSnapshot,
    isCompleted: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onDismissCompleted: () -> Unit,
    onClearCompletedPlan: () -> Unit,
    onToggleTaskDone: (ChatTask) -> Unit,
    onOpenWorkbench: () -> Unit,
) {
    val tone = when {
        isCompleted -> KiyoriSemanticTone.GREEN
        plan.blockedCount > 0 -> KiyoriSemanticTone.RED
        plan.inProgressTask != null -> KiyoriSemanticTone.BLUE
        else -> KiyoriSemanticTone.PURPLE
    }
    val toneColors = tone.resolveColors()
    val headlineText = plan.goal?.title?.takeIf { isCompleted }
        ?: plan.inProgressTask?.title
        ?: plan.goal?.title
        ?: plan.nextPendingTask?.title
        ?: plan.tasks.lastOrNull()?.title.orEmpty()

    val leadingIcon = when {
        isCompleted -> Icons.Outlined.CheckCircle
        plan.blockedCount > 0 -> Icons.Outlined.ErrorOutline
        plan.inProgressTask != null -> Icons.Outlined.Pending
        else -> Icons.Outlined.Flag
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = if (expanded) KiyoriUiShapes.card else CircleShape,
        color = if (isCompleted) toneColors.container.copy(alpha = 0.55f) else kiyoriSurfaceColors().card.copy(alpha = 0.96f),
        tonalElevation = 1.dp,
        shadowElevation = if (expanded) 2.dp else 1.dp,
        border = BorderStroke(
            width = 1.dp,
            color = if (plan.inProgressTask != null || plan.blockedCount > 0 || isCompleted) {
                toneColors.icon.copy(alpha = 0.38f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            },
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 收起态药丸条：一眼看到当前推进项与进度比
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = toneColors.container,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = toneColors.icon,
                        modifier = Modifier.padding(4.dp),
                    )
                }

                Text(
                    text = headlineText,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                if (plan.totalTasks > 0) {
                    Surface(
                        shape = CircleShape,
                        color = toneColors.container,
                    ) {
                        Text(
                            text = "${plan.resolvedTasks}/${plan.totalTasks}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = toneColors.icon,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                } else if (plan.goal != null) {
                    Surface(
                        shape = CircleShape,
                        color = toneColors.container,
                    ) {
                        Text(
                            text = stringResource(R.string.plan_goal_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = toneColors.icon,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }

                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                if (isCompleted) {
                    Surface(
                        onClick = onDismissCompleted,
                        shape = CircleShape,
                        color = toneColors.icon.copy(alpha = 0.14f),
                        modifier = Modifier.size(22.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.close),
                            tint = toneColors.icon,
                            modifier = Modifier.padding(4.dp),
                        )
                    }
                }
            }

            if (plan.totalTasks > 0 && !expanded) {
                LinearProgressIndicator(
                    progress = { plan.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .height(2.dp)
                        .clip(CircleShape),
                    color = toneColors.icon,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Spacer(modifier = Modifier.height(2.dp))
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        plan.goal?.let { goal ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Flag,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = goal.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        if (plan.totalTasks > 0) {
                            LinearProgressIndicator(
                                progress = { plan.progressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape),
                                color = toneColors.icon,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            )
                            val previewTasks = plan.tasks.take(6)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                previewTasks.forEach { task ->
                                    CapsuleTaskRow(
                                        task = task,
                                        onToggle = { onToggleTaskDone(task) },
                                    )
                                }
                                if (plan.tasks.size > previewTasks.size) {
                                    Text(
                                        text = stringResource(
                                            R.string.plan_capsule_more_tasks,
                                            plan.tasks.size - previewTasks.size,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 26.dp, top = 2.dp),
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (isCompleted) {
                                TextButton(
                                    onClick = onClearCompletedPlan,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteSweep,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.workbench_clear_action),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            TextButton(
                                onClick = onOpenWorkbench,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.plan_capsule_open_workbench),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapsuleTaskRow(
    task: ChatTask,
    onToggle: () -> Unit,
) {
    val status = task.taskStatus
    val isDone = status == ChatTaskStatus.DONE || status == ChatTaskStatus.SKIPPED
    val icon = when (status) {
        ChatTaskStatus.DONE -> Icons.Outlined.CheckCircle
        ChatTaskStatus.IN_PROGRESS -> Icons.Outlined.Pending
        ChatTaskStatus.BLOCKED -> Icons.Outlined.ErrorOutline
        ChatTaskStatus.SKIPPED -> Icons.Outlined.Block
        ChatTaskStatus.PENDING -> Icons.Outlined.RadioButtonUnchecked
    }
    val tint = when (status) {
        ChatTaskStatus.DONE -> KiyoriSemanticTone.GREEN.resolveColors().icon
        ChatTaskStatus.IN_PROGRESS -> KiyoriSemanticTone.BLUE.resolveColors().icon
        ChatTaskStatus.BLOCKED -> KiyoriSemanticTone.RED.resolveColors().icon
        ChatTaskStatus.SKIPPED -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        ChatTaskStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.extraSmall)
            .clickable(onClick = onToggle)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(17.dp),
        )
        Text(
            text = task.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (status == ChatTaskStatus.IN_PROGRESS) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
