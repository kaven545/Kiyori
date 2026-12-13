package com.kiyori.feature.chat.details

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.TaskDestination
import com.kiyori.data.agent.TaskPhase
import com.kiyori.data.agent.TaskReview
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.ui.components.KiyoriStatusBadge
import kotlinx.coroutines.CancellationException

@Composable
internal fun TaskIdentity(task: AgentTask, source: TaskDestination, locating: Boolean = false) {
    val plan = task.plan
    val colors = MaterialTheme.colorScheme
    WorkspaceSectionCard {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TaskStatus(task)
            val modeText =
                if (plan.comparison != null && !locating) plan.comparison.modelName
                else stringResource(if (plan.autonomous || locating) R.string.agent_mode_auto else R.string.agent_mode_manual)
            KiyoriStatusBadge(
                label = modeText,
                containerColor = colors.surfaceContainerHigh,
                contentColor = colors.onSurfaceVariant,
                leadingIcon = if (plan.autonomous || locating) Icons.Outlined.AutoMode else Icons.Outlined.Groups,
            )
        }
        Text(
            text = plan.goal,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        val ownerTrail =
            listOfNotNull(
                source.projectTitle?.takeIf { source.projectId == task.projectId },
                source.title,
                plan.role?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
        if (ownerTrail.isNotBlank()) {
            WorkspaceMeta(ownerTrail)
        }
        TaskProgress(task)
    }
}

@Composable
internal fun CurrentStep(task: AgentTask, content: @Composable ColumnScope.() -> Unit) {
    val plan = task.plan
    val colors = MaterialTheme.colorScheme
    WorkspaceSectionCard(
        accentBorder = task.phase == TaskPhase.REVIEW || task.running,
        containerColor =
            if (task.phase == TaskPhase.REVIEW) colors.primaryContainer.copy(alpha = 0.22f)
            else colors.surface,
    ) {
        plan.next?.let { step ->
            val stepNum = plan.steps.indexOf(step) + 1
            KiyoriStatusBadge(
                label = "${stringResource(R.string.agent_current_step)} · $stepNum / ${plan.steps.size}",
                containerColor = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
            )
            Text(
                text = step.text,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (task.phase == TaskPhase.REVIEW) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
                color = colors.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.agent_task_criteria),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = plan.criteria,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface,
                    )
                }
            }
        }
        content()
    }
}

@Composable
internal fun ExecutionPlan(
    task: AgentTask,
    repository: AgentTaskRepository,
    enabled: Boolean,
    reopen: ((String) -> Unit)? = null,
) {
    val plan = task.plan
    val acceptedCount = plan.steps.count { it.acceptedRun != null }
    if (reopen != null) {
        var showPlan by rememberSaveable(task.id) { mutableStateOf(false) }
        WorkspaceDisclosureCard(
            title = stringResource(R.string.agent_plan),
            subtitle = stringResource(R.string.agent_center_progress, acceptedCount, plan.steps.size),
            icon = Icons.Outlined.Checklist,
            tone = KiyoriSemanticTone.BLUE,
            expanded = showPlan,
            onToggle = { showPlan = !showPlan },
        ) {
            ExecutionPlanSteps(task, repository, enabled, reopen)
        }
    } else {
        WorkspaceSectionCard {
            WorkspaceHeading(stringResource(R.string.agent_plan))
            ExecutionPlanSteps(task, repository, enabled, null)
        }
    }
}

@Composable
private fun ExecutionPlanSteps(
    task: AgentTask,
    repository: AgentTaskRepository,
    enabled: Boolean,
    reopen: ((String) -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val green = KiyoriSemanticTone.GREEN.resolveColors()
    var expanded by rememberSaveable(task.id, task.revision) { mutableStateOf<String?>(null) }
    val plan = task.plan
    plan.steps.forEachIndexed { index, step ->
        key(step.id) {
            val current = !task.terminal && step == plan.next
            val receipt = plan.attempts.firstOrNull { it.id == step.acceptedRun }
            val stepColor =
                when {
                    current -> colors.primary
                    receipt != null -> green.icon
                    else -> colors.onSurfaceVariant
                }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.width(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector =
                            when {
                                receipt != null -> Icons.Outlined.CheckCircle
                                current -> Icons.Outlined.RadioButtonChecked
                                else -> Icons.Outlined.RadioButtonUnchecked
                            },
                        contentDescription =
                            when {
                                receipt != null -> stringResource(R.string.agent_task_done)
                                current -> stringResource(task.statusText())
                                else -> null
                            },
                        tint = stepColor,
                        modifier = Modifier.padding(top = 2.dp).size(20.dp),
                    )
                    if (index < plan.steps.lastIndex) {
                        Box(
                            modifier =
                                Modifier
                                    .padding(vertical = 4.dp)
                                    .width(2.dp)
                                    .height(22.dp)
                                    .background(
                                        if (receipt != null) green.icon.copy(alpha = 0.45f)
                                        else colors.outlineVariant.copy(alpha = 0.6f),
                                    ),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = stringResource(R.string.agent_step_label, index + 1),
                        color = stepColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = step.text,
                        style = if (current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    if (plan.autonomous && step.acceptedRun == null && !task.terminal) {
                        WorkspaceMeta(
                            stringResource(
                                if (step.calculation != null && (step != plan.steps.last() || plan.artifact == null)) {
                                    R.string.agent_auto_candidate
                                } else {
                                    R.string.agent_auto_review
                                },
                            ),
                        )
                    }
                    if (receipt != null) {
                        receipt.acceptedAt?.let {
                            Text(
                                text = workspaceTime(it),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { expanded = if (expanded == step.id) null else step.id },
                        ) {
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
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.control,
                                color = colors.surfaceContainerLow,
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    when {
                                        failed -> WorkspaceProblem(stringResource(R.string.agent_task_conflict)) { retry++ }
                                        text == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                                        else -> {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.End,
                                            ) {
                                                WorkspaceCopyButton(
                                                    textToCopy = text.orEmpty(),
                                                    contentDescription = stringResource(R.string.copy),
                                                )
                                            }
                                            SelectionContainer { AuditPagedText(text.orEmpty(), prose = true) }
                                        }
                                    }
                                    if (reopen != null && !task.running && !plan.exhausted) {
                                        TextButton({ reopen(step.id) }, enabled = enabled) {
                                            Text(stringResource(R.string.agent_task_restart_step))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (index < plan.steps.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(top = 6.dp),
                            color = colors.outlineVariant.copy(alpha = 0.45f),
                        )
                    }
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
    WorkspaceDisclosureCard(
        title = stringResource(R.string.agent_budget),
        subtitle =
            stringResource(
                R.string.agent_task_usage,
                plan.planVersion,
                calls ?: run?.calls ?: 0,
                run?.authorizedCalls(plan) ?: plan.runLimit,
            ),
        icon = Icons.Outlined.Tune,
        tone = KiyoriSemanticTone.CYAN,
        expanded = expanded,
        onToggle = { expanded = !expanded },
    ) {
        WorkspaceHeading(stringResource(R.string.agent_task_criteria))
        Text(plan.criteria, style = MaterialTheme.typography.bodyMedium)
        plan.policy?.let { policy ->
            WorkspaceMeta(
                if (plan.autonomous) {
                    stringResource(R.string.agent_auto_limits, policy.minutes, plan.remainingAttempts, plan.remainingCalls)
                } else {
                    stringResource(R.string.agent_auto_remaining, plan.remainingAttempts, plan.remainingCalls)
                },
            )
        }
        WorkspaceMeta(
            stringResource(
                R.string.agent_task_usage,
                plan.planVersion,
                calls ?: run?.calls ?: 0,
                run?.authorizedCalls(plan) ?: plan.runLimit,
            ),
        )
        if (review != null) {
            WorkspaceMeta(
                if (review.reportedInput != null && review.reportedOutput != null) {
                    stringResource(R.string.agent_task_reported, review.reportedInput, review.reportedOutput)
                } else {
                    stringResource(R.string.agent_task_usage_missing)
                },
            )
        }
        plan.workspace?.let {
            WorkspaceMeta(listOfNotNull(plan.environment, it).joinToString(" · "))
        }
        plan.artifact?.let {
            WorkspaceMeta(stringResource(R.string.agent_deliveries) + " · " + it)
        }
        plan.attempts.lastOrNull { it.acceptedChangeReason != null }?.acceptedChangeReason?.let {
            WorkspaceMeta(stringResource(R.string.agent_task_revision_reason, it))
        }
    }
}
