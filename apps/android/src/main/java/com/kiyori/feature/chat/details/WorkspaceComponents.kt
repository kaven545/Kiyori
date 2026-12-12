package com.kiyori.feature.chat.details

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.TaskPhase
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriSearchField
import java.text.DateFormat
import java.util.Date

@Composable
internal fun workspaceTime(timestamp: Long): String =
    remember(timestamp, androidx.compose.ui.platform.LocalConfiguration.current.locales) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp))
    }

@Composable
internal fun WorkspaceHeading(title: String) {
    Text(title, Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun WorkspaceMeta(value: String) {
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun WorkspaceSearch(query: String, label: Int, change: (String) -> Unit) {
    KiyoriSearchField(query, { if (it.length <= 80) change(it) }, Modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(label)) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton({ change("") }) { Icon(Icons.Outlined.Close, stringResource(R.string.clear_search)) }
        }))
}

@Composable
internal fun <T> WorkspaceTabs(options: List<T>, selected: T, label: @Composable (T) -> String, select: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val active = option == selected
            Surface(shape = MaterialTheme.shapes.medium,
                color = if (active) colors.secondaryContainer else colors.surface,
                contentColor = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant) {
                Box(Modifier.selectable(active, role = Role.Tab) { select(option) }
                    .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), Alignment.Center) {
                    Text(label(option), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

@Composable
internal fun WorkspaceRow(
    title: String, icon: ImageVector, updated: Long?, onClick: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerHigh) {
            Icon(icon, null, Modifier.padding(9.dp).size(22.dp), tint = colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            content()
            if (updated != null) Text(workspaceTime(updated), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        }
    }
    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))
}

@Composable
internal fun TaskStatus(task: AgentTask) {
    val colors = MaterialTheme.colorScheme
    val (image, tone) = when (task.phase) {
        TaskPhase.UNKNOWN, TaskPhase.BLOCKED -> Icons.Outlined.ErrorOutline to colors.error
        TaskPhase.REVIEW -> Icons.Outlined.RateReview to colors.tertiary
        TaskPhase.COMPLETED -> Icons.Outlined.CheckCircle to colors.primary
        TaskPhase.CANCELLED -> Icons.Outlined.Cancel to colors.onSurfaceVariant
        TaskPhase.PAUSED, TaskPhase.STOPPING -> Icons.Outlined.PauseCircle to colors.onSurfaceVariant
        TaskPhase.READY -> Icons.Outlined.Schedule to colors.onSurfaceVariant
        TaskPhase.RUNNING -> Icons.Outlined.PlayCircle to colors.primary
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(image, null, Modifier.size(18.dp), tint = tone)
        Text(stringResource(task.statusText()), color = tone, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun TaskProgress(task: AgentTask) {
    val steps = task.plan.steps
    val accepted = steps.count { it.acceptedRun != null }
    Text(stringResource(R.string.agent_center_progress, accepted, steps.size),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (steps.isNotEmpty()) LinearProgressIndicator(progress = { accepted.toFloat() / steps.size },
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small))
}

@Composable
internal fun WorkspaceTaskRow(task: AgentTask, owner: String, prominent: Boolean = false, open: () -> Unit) {
    if (prominent) {
        Surface(onClick = open, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkspaceMeta(owner)
                Text(task.plan.goal, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                task.plan.next?.let { Text(it.text, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                TaskProgress(task)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TaskStatus(task)
                    Text(workspaceTime(task.updatedAt), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        return
    }
    WorkspaceRow(task.plan.goal, Icons.AutoMirrored.Outlined.Assignment, task.updatedAt, open) {
        WorkspaceMeta(owner)
        TaskStatus(task)
        if (task.terminal) {
            val steps = task.plan.steps
            WorkspaceMeta(stringResource(R.string.agent_center_progress, steps.count { it.acceptedRun != null }, steps.size))
        } else TaskProgress(task)
        if (task.plan.exhausted && !task.running && !task.terminal && task.phase != TaskPhase.REVIEW) {
            WorkspaceMeta(stringResource(if (task.plan.policy == null) R.string.agent_task_exhausted else R.string.agent_auto_exhausted))
        } else if (task.needsReconciliation && !task.running && !task.terminal && task.phase != TaskPhase.REVIEW) {
            WorkspaceMeta(stringResource(R.string.agent_task_resume_hint))
        } else if (!task.terminal) task.plan.next?.let {
            Text(it.text, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun DiscardWorkspaceChanges(discard: () -> Unit, stay: () -> Unit) {
    KiyoriConfirmDialog(title = stringResource(R.string.pkg_env_discard_title),
        message = stringResource(R.string.agent_discard_hint), destructive = true,
        confirmText = stringResource(R.string.pkg_env_discard), onConfirm = discard, onDismiss = stay)
}
