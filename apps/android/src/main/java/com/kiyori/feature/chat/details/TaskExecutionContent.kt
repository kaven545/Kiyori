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
internal fun TaskIdentity(task: AgentTask, source: WorkspaceConversation?, locating: Boolean = false) {
    val plan = task.plan
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        source?.let { chat ->
            WorkspaceMeta(listOfNotNull(chat.projectTitle?.takeIf { chat.projectId == task.projectId }, chat.title)
                .joinToString(" / "))
        }
        Text(plan.goal, style = MaterialTheme.typography.headlineSmall)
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
    Surface(Modifier.fillMaxWidth(), shape = KiyoriUiShapes.card, color = colors.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            plan.next?.let { step ->
                Text(stringResource(R.string.agent_step_label, plan.steps.indexOf(step) + 1),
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
    WorkspaceHeading(stringResource(R.string.agent_plan))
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
                            var failed by remember(task.revision) { mutableStateOf(false) }
                            LaunchedEffect(task.revision) {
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
                                failed -> Text(stringResource(R.string.agent_task_conflict), color = colors.error)
                                text == null -> LinearProgressIndicator()
                                else -> SelectionContainer { AuditPagedText(text.orEmpty()) }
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
internal fun TaskSettings(task: AgentTask, calls: Int?) {
    var expanded by rememberSaveable(task.id) { mutableStateOf(false) }
    val plan = task.plan
    val run = plan.attempts.lastOrNull()
    HorizontalDivider()
    TextButton({ expanded = !expanded }) {
        Text(stringResource(R.string.agent_budget))
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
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
        plan.workspace?.let { WorkspaceMeta(listOfNotNull(plan.environment, it).joinToString(" · ")) }
        plan.artifact?.let { WorkspaceMeta(stringResource(R.string.agent_deliveries) + " · " + it) }
        plan.attempts.lastOrNull { it.acceptedChangeReason != null }?.acceptedChangeReason?.let {
            WorkspaceMeta(stringResource(R.string.agent_task_revision_reason, it))
        }
    }
}
