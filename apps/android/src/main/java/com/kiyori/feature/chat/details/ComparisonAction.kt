package com.kiyori.feature.chat.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentProject
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.ComparisonWindow
import com.kiyori.data.agent.EvidenceQuote
import com.kiyori.data.agent.EvidenceStage
import com.kiyori.data.agent.Finding
import com.kiyori.data.agent.FindingKind
import com.kiyori.data.agent.ProjectMaterial
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskDestination
import com.kiyori.data.agent.TaskPhase
import com.kiyori.data.agent.TaskPolicy
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.platform.services.core.TaskToolUnavailable
import com.kiyori.platform.services.core.UnsupportedTaskChat
import com.kiyori.runtime.tools.projectFileAccess
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriStatusBadge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ComparisonAction(
    task: AgentTask,
    controller: AgentTaskController,
    enabled: Boolean,
    note: String,
    reply: String?,
) = key(task.id, task.revision) {
    val comparison = checkNotNull(task.plan.comparison)
    val review = task.phase == TaskPhase.REVIEW
    val send = !task.terminal && !review
    var preview by remember { mutableStateOf<ComparisonWindow?>(null) }
    var revision by remember { mutableStateOf<Triple<AgentProject, List<ProjectMaterial>, TaskDestination>?>(null) }
    var raw by remember { mutableStateOf(false) }
    var locate by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = 0
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                preview = null
                error =
                    when (failure) {
                        is UnsupportedTaskChat -> R.string.agent_evidence_unsupported
                        is TaskToolUnavailable -> R.string.agent_locate_access
                        is TaskConflict -> R.string.agent_task_conflict
                        is IllegalArgumentException -> R.string.agent_evidence_invalid
                        else -> failure.sourceError()
                    }
            } finally {
                busy = false
                confirm = false
            }
        }
    }

    val stage = task.plan.next?.stage
    if (send && preview != null && stage != EvidenceStage.REPORT && task.plan.remainingAttempts > 1) {
        WorkspaceTabs(
            listOf(false, true),
            locate,
            { stringResource(if (it) R.string.agent_mode_auto else R.string.agent_mode_manual) },
        ) { locate = it }
    }
    if (send) {
        WorkspaceMeta(stringResource(R.string.agent_auto_limits, TaskPolicy.COMPARISON_MINUTES, task.plan.remainingAttempts, 0))
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        comparison.sources.forEachIndexed { index, version ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = "AB"[index] + " · " + version.relativePath + " · L" + version.first + "–" + version.last + " · " + version.rawSha.take(12),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }
        }
    }
    if (reply != null) {
        TextButton({ raw = !raw }) {
            Text(stringResource(R.string.agent_reply))
            Icon(if (raw) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        if (raw) SelectionContainer { AuditPagedText(reply) }
    }
    if (!task.terminal && !task.running && !task.plan.exhausted) {
        TextButton(
            onClick = {
                perform {
                    preview = null
                    locate = false
                    revision = controller.repository.revisionTarget(task)
                }
            },
            enabled = enabled && !busy,
        ) {
            Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.agent_revise_sources))
        }
        revision?.let { (project, links, destination) ->
            if (enabled) {
                CompareSources(
                    project,
                    links,
                    emptyMap(),
                    controller.repository,
                    controller,
                    dismiss = { revision = null },
                    created = { revision = null },
                    revision = task,
                    destination = destination,
                )
            }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
    val window = preview
    if (send && task.plan.exhausted) {
        Text(stringResource(R.string.agent_task_exhausted), color = MaterialTheme.colorScheme.error)
    } else if (window == null) {
        Button(
            onClick = {
                perform {
                    if (send && controller.comparisonPlan(task.chatId, comparison.sources) != comparison) throw TaskConflict()
                    preview = controller.repository.comparisonWindow(task, projectFileAccess(context))
                }
            },
            enabled = enabled && !busy,
        ) { Text(stringResource(R.string.agent_evidence_check)) }
    } else {
        val findings = remember(window) { window.findings.toMutableStateList() }
        // SnapshotStateList 不覆盖结构相等，需转普通列表再比对，避免未修改也被标成人工修订。
        val edited = findings.toList() != window.findings
        if (send) {
            Text(stringResource(R.string.agent_evidence_privacy), style = MaterialTheme.typography.bodySmall)
            if (locate) {
                Text(stringResource(R.string.agent_locate_scope), style = MaterialTheme.typography.bodySmall)
                task.plan.steps.forEachIndexed { i, step ->
                    WorkspaceHeading(step.text)
                    if (i < 2) {
                        val page = window.pages[i]
                        WorkspaceMeta(page.version.relativePath + " · L" + page.version.first + "–" + page.version.last)
                        if (step.acceptedRun == null) SelectionContainer { AuditPagedText(page.text) }
                        else window.quotes.filter { it.id.startsWith("AB"[i]) }.forEach { Quote(it, window) }
                    }
                }
            } else if (stage != EvidenceStage.REPORT) {
                val index = if (stage == EvidenceStage.LOCATE_A) 0 else 1
                SelectionContainer { AuditPagedText(window.pages[index].text) }
            } else {
                window.quotes.forEach { Quote(it, window) }
            }
            TextButton({ raw = !raw }) { Text(stringResource(R.string.agent_evidence_send) + " · JSON") }
            if (raw) SelectionContainer { AuditPagedText(checkNotNull(window.request)) }
        } else if (findings.isEmpty()) {
            val side = if (task.plan.next?.stage == EvidenceStage.LOCATE_A) "A" else "B"
            if (window.missingCurrent) {
                WorkspaceMeta(stringResource(if (window.bothMissing) R.string.agent_missing_both else R.string.agent_missing_side))
                SelectionContainer { AuditPagedText(window.pages[if (side == "A") 0 else 1].text) }
            } else {
                window.quotes.filter { it.id.startsWith(side) }.forEach { Quote(it, window) }
            }
        } else {
            WorkspaceHeading(stringResource(R.string.agent_report_title))
            if (!review) WorkspaceMeta(task.plan.criteria)
            if (edited || comparison.edits != null) {
                KiyoriStatusBadge(
                    label = stringResource(R.string.agent_human_edit),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            for (kind in FindingKind.entries) {
                val indices = findings.indices.filter { findings[it].kind == kind }
                if (indices.isEmpty()) continue
                val kindTone =
                    when (kind) {
                        FindingKind.CHANGE -> KiyoriSemanticTone.ORANGE
                        FindingKind.SAME -> KiyoriSemanticTone.GREEN
                        FindingKind.CHECK -> KiyoriSemanticTone.BLUE
                    }.resolveColors()
                KiyoriStatusBadge(
                    label = stringResource(findingLabel(kind)) + " · " + indices.size,
                    containerColor = kindTone.container,
                    contentColor = kindTone.icon,
                )
                for (i in indices) key(i) {
                    FindingRow(findings[i], window, review && enabled && !busy) { findings[i] = it }
                }
            }
        }
        if (task.phase == TaskPhase.COMPLETED) ReportExport(window, controller, enabled && !busy)
        if (!task.terminal && !window.bothMissing) {
            val action =
                when {
                    locate -> R.string.agent_auto_start
                    send -> R.string.agent_evidence_send
                    window.missingCurrent -> R.string.agent_missing_ack
                    else -> R.string.agent_task_accept
                }
            Button(
                onClick = { confirm = true },
                enabled =
                    enabled &&
                        !busy &&
                        findings.none { it.conclusion.isBlank() } &&
                        (!send || !task.needsReconciliation || note.isNotBlank()),
            ) {
                Text(stringResource(action))
            }
            if (confirm && enabled) {
                KiyoriConfirmDialog(
                    title = stringResource(action),
                    message =
                        task.plan.goal + "\n" + task.plan.next?.text + "\n" +
                            if (send) {
                                comparison.modelName + "\n" + stringResource(R.string.agent_evidence_privacy) +
                                    if (locate) "\n" + stringResource(R.string.agent_locate_scope) else ""
                            } else {
                                task.plan.criteria
                            },
                    busy = busy,
                    onDismiss = { confirm = false },
                    onConfirm = {
                        perform {
                            if (send) {
                                controller.startComparison(window, note, locate)
                            } else {
                                if (controller.comparisonPlan(task.chatId, comparison.sources) != comparison) throw TaskConflict()
                                controller.repository.acceptComparison(window, if (edited) findings.toList() else null, window.missingCurrent)
                            }
                            preview = null
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun Quote(quote: EvidenceQuote, window: ComparisonWindow) {
    var expanded by remember(quote) { mutableStateOf(false) }
    val page = window.pages[if (quote.id.startsWith("A")) 0 else 1]
    val ref = page.version
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({ expanded = !expanded }) {
                Text(quote.id + " · L" + quote.first + "–" + quote.last)
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            if (expanded) {
                WorkspaceMeta(ref.relativePath + " · " + workspaceTime(ref.observedAt) + " · SHA-256 " + ref.rawSha)
                page.text.lines().forEachIndexed { i, line ->
                    val n = ref.first + i
                    if (n in (quote.first - 2)..(quote.last + 2)) {
                        val highlight = n in quote.first..quote.last
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color =
                                if (highlight) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surface,
                        ) {
                            Text(
                                text = "$n   $line",
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = quote.text,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun findingLabel(kind: FindingKind) =
    when (kind) {
        FindingKind.CHANGE -> R.string.agent_finding_change
        FindingKind.SAME -> R.string.agent_finding_same
        FindingKind.CHECK -> R.string.agent_finding_check
    }

@Composable
private fun FindingRow(item: Finding, window: ComparisonWindow, editable: Boolean, update: (Finding) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (editing && editable) {
                if (item.a.isNotEmpty() && item.b.isNotEmpty()) {
                    WorkspaceTabs(FindingKind.entries, item.kind, { stringResource(findingLabel(it)) }) {
                        update(item.copy(kind = it))
                    }
                }
                KiyoriOutlinedTextField(
                    value = item.conclusion,
                    onValueChange = {
                        if (it.length <= 300 && it.none { c -> c.isISOControl() || c in "<>" }) {
                            update(item.copy(conclusion = it))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.agent_human_edit)) },
                )
            } else {
                Text(item.conclusion, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                @Composable
                fun side(index: Int, id: String) {
                    if (id.isEmpty()) WorkspaceMeta("AB"[index] + " · " + stringResource(R.string.agent_missing_side))
                    else Quote(window.quotes.single { it.id == id }, window)
                }
                val quotes = listOf(item.a, item.b)
                if (maxWidth >= 600.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        quotes.forEachIndexed { index, id ->
                            Column(Modifier.weight(1f)) { side(index, id) }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        quotes.forEachIndexed { index, id -> side(index, id) }
                    }
                }
            }
            if (editable) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                TextButton({ editing = !editing }, enabled = item.conclusion.isNotBlank()) {
                    Text(stringResource(if (editing) R.string.done else R.string.edit))
                }
            }
        }
    }
}
