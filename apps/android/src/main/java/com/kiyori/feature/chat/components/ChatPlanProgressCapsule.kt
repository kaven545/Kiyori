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
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Pending
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.ChatPlanSnapshot
import com.kiyori.data.agent.ChatTask
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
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
        "${p.goal?.updatedAt}:${p.goal?.status}:" + p.tasks.joinToString { "${it.taskId}:${it.updatedAt}:${it.status}" }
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
                onExpandChange = { expanded = it },
                onDismissCompleted = {
                    expanded = false
                    dismissedCompletedSig = completionSignature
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
    onExpandChange: (Boolean) -> Unit,
    onDismissCompleted: () -> Unit,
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
    val headlineText = plan.inProgressTask?.title
        ?: plan.goal?.title
        ?: plan.nextPendingTask?.title
        ?: plan.tasks.lastOrNull()?.title.orEmpty()

    val leadingIcon = when {
        isCompleted -> Icons.Outlined.CheckCircle
        plan.blockedCount > 0 -> Icons.Outlined.ErrorOutline
        plan.inProgressTask != null -> Icons.Outlined.Pending
        else -> Icons.Outlined.Flag
    }

    val status = stringResource(when {
        isCompleted -> R.string.task_status_done
        plan.blockedCount > 0 -> R.string.task_status_blocked
        plan.inProgressTask != null -> R.string.task_status_in_progress
        else -> R.string.task_status_pending
    })
    val count = if (plan.totalTasks > 0) " ${plan.resolvedTasks}/${plan.totalTasks}" else ""
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .clickable(onClickLabel = stringResource(R.string.workbench_tasks_section), onClick = { onExpandChange(true) })
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(leadingIcon, null, Modifier.size(18.dp), tint = toneColors.icon)
                Text(status + count, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                Text(if (isCompleted) "" else headlineText, Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
            }
            if (isCompleted) {
                androidx.compose.material3.IconButton(onClick = onDismissCompleted, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.close), Modifier.size(18.dp))
                }
            }
        }
    }

    if (expanded) {
        KiyoriModalBottomDrawer(onDismissRequest = { onExpandChange(false) }) { dismiss ->
            KiyoriDrawerScaffold(
                title = stringResource(R.string.workbench_tasks_section),
                onClose = dismiss,
                scrollableContent = false,
                footer = {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onOpenWorkbench) {
                            Text(stringResource(R.string.plan_capsule_open_workbench))
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
                        }
                    }
                },
            ) {
                // 只在打开时定位。任务状态更新时保留用户当前阅读位置。
                val first = plan.inProgressTask ?: plan.nextPendingTask
                val list = rememberLazyListState(initialFirstVisibleItemIndex =
                    plan.tasks.indexOfFirst { it.taskId == first?.taskId }.coerceAtLeast(0))
                plan.goal?.let {
                    Text(it.title, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (plan.totalTasks > 0) {
                    LinearProgressIndicator(
                        progress = { plan.progressFraction },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                        color = toneColors.icon,
                    )
                    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                        items(plan.tasks, key = { it.taskId }) { task ->
                            CapsuleTaskRow(task) { onToggleTaskDone(task) }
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
            .heightIn(min = 48.dp)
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
            modifier = Modifier.weight(1f),
        )
    }
}
