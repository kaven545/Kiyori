package com.kiyori.feature.chat.details

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.services.core.AgentTaskController
import kotlinx.coroutines.CancellationException

@Composable
internal fun TaskIdentity(task: AgentTask, source: TaskDestination, locating: Boolean = false) {
    val plan = task.plan
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(plan.goal, style = MaterialTheme.typography.headlineSmall)
        WorkspaceMeta(listOfNotNull(source.projectTitle?.takeIf { source.projectId == task.projectId }, source.title,
            plan.role?.takeIf { it.isNotBlank() })
            .joinToString(" / "))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TaskStatus(task)
            if (plan.comparison != null && !locating) WorkspaceMeta(plan.comparison.modelName)
            else WorkspaceMeta(stringResource(if (plan.autonomous || locating) R.string.agent_mode_auto else R.string.agent_mode_manual))
        }
        TaskProgress(task)
    }
}

@Composable
internal fun CurrentStep(task: AgentTask, content: @Composable ColumnScope.() -> Unit) {
    val plan = task.plan
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = KiyoriUiShapes.card, color = colors.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            plan.next?.let { step ->
                Text(stringResource(R.string.agent_current_step) + "  ·  " + (plan.steps.indexOf(step) + 1) + " / " + plan.steps.size,
                    color = colors.primary, style = MaterialTheme.typography.labelLarge)
                Text(step.text, style = MaterialTheme.typography.titleLarge)
            }
            if (task.phase == TaskPhase.REVIEW) {
                Text(stringResource(R.string.agent_task_criteria), style = MaterialTheme.typography.labelLarge)
                Text(plan.criteria)
            }
            content()
        }
    }
}

@Composable
internal fun ExecutionPlan(
    task: AgentTask, repository: AgentTaskRepository, enabled: Boolean, reopen: ((String) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable(task.id, task.revision) { mutableStateOf<String?>(null) }
    val plan = task.plan
    // 当前可执行的步骤已在上方独立呈现。只读预览和历史任务则直接展示计划与验收证据。
    if (reopen == null) WorkspaceHeading(stringResource(R.string.agent_plan))
    else {
        var showPlan by rememberSaveable(task.id) { mutableStateOf(false) }
        TextButton({ showPlan = !showPlan }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.agent_plan), Modifier.weight(1f))
            AuditExpansionIcon(showPlan)
        }
        if (!showPlan) return
    }
    plan.steps.forEachIndexed { index, step ->
        key(step.id) {
            val current = !task.terminal && step == plan.next
            val receipt = plan.attempts.firstOrNull { it.id == step.acceptedRun }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val color = when {
                    current -> colors.primary
                    receipt != null -> colors.tertiary
                    else -> colors.onSurfaceVariant
                }
                Column(Modifier.widthIn(min = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(when {
                        receipt != null -> Icons.Outlined.CheckCircle
                        current -> Icons.Outlined.RadioButtonChecked
                        else -> Icons.Outlined.RadioButtonUnchecked
                    }, contentDescription = when {
                        receipt != null -> stringResource(R.string.agent_task_done)
                        current -> stringResource(task.statusText())
                        else -> null
                    }, tint = color, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.agent_step_label, index + 1), color = color, style = MaterialTheme.typography.labelLarge)
                    Text(step.text, style = if (current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
                    if (plan.autonomous && step.acceptedRun == null && !task.terminal) {
                        WorkspaceMeta(stringResource(if (step.calculation != null && (step != plan.steps.last() || plan.artifact == null))
                            R.string.agent_auto_candidate else R.string.agent_auto_review))
                    }
                    if (receipt != null) {
                        receipt.acceptedAt?.let { WorkspaceMeta(workspaceTime(it)) }
                        TextButton({ expanded = if (expanded == step.id) null else step.id }) {
                            Text(stringResource(if (expanded == step.id) R.string.close else R.string.agent_show_reply))
                        }
                        if (expanded == step.id) {
                            var text by remember(task.revision) { mutableStateOf<String?>(null) }
                            var retry by remember { mutableIntStateOf(0) }
                            var failed by remember(task.revision, retry) { mutableStateOf(false) }
                            LaunchedEffect(task.revision, retry) {
                                try {
                                    text = repository.acceptedReply(task, step.id)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    AgentTaskController.reportFailure("step evidence", failure)
                                    failed = true
                                }
                            }
                            when {
                                failed -> WorkspaceProblem(stringResource(R.string.agent_task_conflict)) { retry++ }
                                text == null -> LinearProgressIndicator()
                                else -> SelectionContainer { AuditPagedText(text.orEmpty(), prose = true) }
                            }
                            if (reopen != null && !task.running && !plan.exhausted) {
                                TextButton({ reopen(step.id) }, enabled = enabled) {
                                    Text(stringResource(R.string.agent_task_restart_step))
                                }
                            }
                        }
                    }
                    if (index < plan.steps.lastIndex) HorizontalDivider(Modifier.padding(top = 8.dp),
                        color = colors.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

@Composable
internal fun TaskSettings(task: AgentTask, calls: Int?, review: TaskReview? = null) {
    var expanded by rememberSaveable(task.id) { mutableStateOf(false) }
    val plan = task.plan
    val run = plan.attempts.lastOrNull()
    HorizontalDivider()
    TextButton({ expanded = !expanded }, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.agent_budget), Modifier.weight(1f))
        AuditExpansionIcon(expanded)
    }
    if (expanded) {
        WorkspaceHeading(stringResource(R.string.agent_task_criteria))
        Text(plan.criteria)
        plan.policy?.let { policy ->
            WorkspaceMeta(if (plan.autonomous) stringResource(R.string.agent_auto_limits, policy.minutes, plan.remainingAttempts, plan.remainingCalls)
                else stringResource(R.string.agent_auto_remaining, plan.remainingAttempts, plan.remainingCalls))
        }
        WorkspaceMeta(stringResource(R.string.agent_task_usage, plan.planVersion, calls ?: run?.calls ?: 0,
            run?.authorizedCalls(plan) ?: plan.runLimit))
        if (review != null) {
            WorkspaceMeta(if (review.reportedInput != null && review.reportedOutput != null) {
                stringResource(R.string.agent_task_reported, review.reportedInput, review.reportedOutput)
            } else stringResource(R.string.agent_task_usage_missing))
        }
        plan.workspace?.let { WorkspaceMeta(listOfNotNull(plan.environment, it).joinToString(" · ")) }
        plan.artifact?.let { WorkspaceMeta(stringResource(R.string.agent_deliveries) + " · " + it) }
        plan.attempts.lastOrNull { it.acceptedChangeReason != null }?.acceptedChangeReason?.let {
            WorkspaceMeta(stringResource(R.string.agent_task_revision_reason, it))
        }
    }
}
