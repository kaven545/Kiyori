package com.kiyori.feature.chat.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.SaveAs
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.ComparisonWindow
import com.kiyori.data.agent.FindingKind
import com.kiyori.data.agent.MAX_REPORTS
import com.kiyori.data.agent.ReportDelivery
import com.kiyori.data.agent.ReportLabels
import com.kiyori.data.agent.ReportPreview
import com.kiyori.data.agent.SourceIssue
import com.kiyori.data.agent.SourceProblem
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.validReportName
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.runtime.tools.projectFileAccess
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriStatusBadge
import java.io.FileNotFoundException
import java.nio.file.AccessDeniedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.NoSuchFileException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Exception.reportError() =
    when (this) {
        is TaskConflict -> R.string.agent_task_conflict
        is FileAlreadyExistsException -> R.string.agent_report_exists
        is NoSuchFileException, is FileNotFoundException -> R.string.agent_report_deleted
        is SecurityException, is AccessDeniedException -> R.string.agent_report_access
        is SourceProblem ->
            when (issue) {
                SourceIssue.ACCESS -> R.string.agent_report_access
                SourceIssue.SENSITIVE -> R.string.agent_pair_sensitive
                else -> R.string.agent_report_changed
            }
        else -> R.string.agent_report_error
    }

@Composable
internal fun ReportExport(window: ComparisonWindow, controller: AgentTaskController, enabled: Boolean) {
    val plan = window.task.plan
    val comparison = checkNotNull(plan.comparison)
    val root = plan.workspace
    if (root.isNullOrBlank() || (!plan.environment.isNullOrBlank() && !plan.environment.equals("android", true))) {
        WorkspaceMeta(stringResource(R.string.agent_report_local))
        return
    }
    val labels =
        ReportLabels(
            stringResource(R.string.agent_report_title),
            stringResource(R.string.agent_task_goal),
            stringResource(R.string.agent_materials),
            FindingKind.entries.map { stringResource(findingLabel(it)) },
            stringResource(R.string.agent_missing_side),
            stringResource(R.string.agent_report_reviewed),
            stringResource(R.string.agent_human_edit),
        )
    val count = comparison.deliveries.size
    if (count >= MAX_REPORTS) {
        WorkspaceMeta(stringResource(R.string.agent_report_limit))
        return
    }
    var name by remember(window) { mutableStateOf("Report-v${plan.planVersion}-${count + 1}.md") }
    var open by remember(window) { mutableStateOf(false) }
    var preview by remember(window) { mutableStateOf<ReportPreview?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        error = 0
        busy = true
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AgentTaskController.reportFailure("report export", failure)
                error = failure.reportError()
            } finally {
                busy = false
            }
        }
    }
    if (!open) {
        FilledTonalButton({ open = true }, enabled = enabled) {
            Icon(Icons.Outlined.SaveAs, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.agent_report_save))
        }
        return
    }
    val ready = preview
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WorkspaceHeading(stringResource(R.string.agent_report_save))
            WorkspaceMeta(root)
            KiyoriOutlinedTextField(
                value = name,
                onValueChange = {
                    if (it.length <= 100) {
                        name = it
                        preview = null
                        error = 0
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                singleLine = true,
                label = { Text(stringResource(R.string.agent_report_name)) },
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
            if (ready != null) {
                SelectionContainer { AuditPagedText(ready.markdown) }
                WorkspaceMeta(stringResource(R.string.agent_report_privacy))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ready == null) {
                    Button(
                        onClick = {
                            perform {
                                preview = withContext(Dispatchers.Default) { ReportPreview.create(window, name, labels) }
                            }
                        },
                        enabled = enabled && !busy && validReportName(name),
                    ) { Text(stringResource(R.string.agent_report_preview)) }
                } else {
                    Button({ confirm = true }, enabled = enabled && !busy) {
                        Text(stringResource(R.string.agent_report_save))
                    }
                }
                TextButton(
                    onClick = {
                        open = false
                        preview = null
                        error = 0
                    },
                    enabled = !busy,
                ) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
    if (confirm && enabled && ready != null) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.agent_report_save),
            message = root + "/" + ready.name + "\n\n" + stringResource(R.string.agent_report_privacy),
            busy = busy,
            onDismiss = { confirm = false },
            onConfirm = {
                confirm = false
                perform { controller.saveReport(ready, projectFileAccess(context.applicationContext)) }
            },
        )
    }
}

@Composable
internal fun ReportFile(task: AgentTask, record: ReportDelivery, tasks: AgentTaskRepository, directory: ((String) -> Unit)?) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var error by remember(task.revision) { mutableIntStateOf(0) }
    fun checkFile(open: Boolean) {
        if (busy) return
        busy = true
        error = 0
        scope.launch {
            try {
                val checked = tasks.recheckReport(task, record, projectFileAccess(context))
                if (open) directory?.invoke(checkNotNull(checked.plan.workspace))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AgentTaskController.reportFailure("report verification", failure)
                error = failure.reportError()
            } finally {
                busy = false
            }
        }
    }
    val green = KiyoriSemanticTone.GREEN.resolveColors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WorkspaceGlyph(Icons.Outlined.Description, tone = KiyoriSemanticTone.GREEN)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(record.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    WorkspaceMeta("v" + record.planVersion + " · " + workspaceTime(record.startedAt))
                }
            }
            Text(
                text = "SHA-256 " + record.sha,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (record.verifiedAt == null) {
                Text(stringResource(R.string.agent_report_pending), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            } else if (error == 0) {
                if (record.fileId == null) WorkspaceMeta(stringResource(R.string.agent_report_recovered))
                KiyoriStatusBadge(
                    label = stringResource(R.string.agent_report_verified) + " · " + workspaceTime(record.verifiedAt),
                    containerColor = green.container,
                    contentColor = green.icon,
                    leadingIcon = Icons.Outlined.Verified,
                )
            }
            if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ checkFile(false) }, enabled = !busy) { Text(stringResource(R.string.agent_project_check)) }
                if (directory != null) {
                    TextButton({ checkFile(true) }, enabled = !busy) {
                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.agent_material_directory))
                    }
                }
            }
        }
    }
}
