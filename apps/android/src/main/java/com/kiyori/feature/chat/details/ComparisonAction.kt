package com.kiyori.feature.chat.details

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.*
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.platform.services.core.UnsupportedTaskChat
import com.kiyori.runtime.tools.projectFileAccess
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ComparisonAction(
    task: AgentTask, controller: AgentTaskController, enabled: Boolean, note: String, reply: String?,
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
                error = when (failure) {
                    is UnsupportedTaskChat -> R.string.agent_evidence_unsupported
                    is com.kiyori.platform.services.core.TaskToolUnavailable -> R.string.agent_locate_access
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

    WorkspaceMeta(comparison.modelName + " · " + stringResource(R.string.agent_auto_remaining, task.plan.remainingAttempts, 0))
    if (send && !locate) WorkspaceMeta(stringResource(R.string.agent_evidence_limits))
    comparison.sources.forEachIndexed { index, version ->
        WorkspaceMeta("AB"[index] + " · " + version.relativePath + " · L" + version.first + "–" + version.last +
            " · " + version.rawSha.take(12))
    }
    if (reply != null) {
        TextButton({ raw = !raw }) {
            Text(stringResource(R.string.agent_reply))
            Icon(if (raw) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        if (raw) SelectionContainer { AuditPagedText(reply) }
    }
    if (!task.terminal && !task.running && !task.plan.exhausted) {
        TextButton({ perform {
            preview = null
            revision = controller.repository.revisionTarget(task)
        } }, enabled = enabled && !busy) {
            Icon(Icons.Outlined.Edit, null)
            Text(stringResource(R.string.agent_revise_sources))
        }
        revision?.let { (project, links, destination) ->
            if (enabled) CompareSources(project, links, emptyMap(), controller.repository, controller,
                dismiss = { revision = null }, created = { revision = null }, revision = task, destination = destination)
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
    val window = preview
    if (send && task.plan.exhausted) {
        Text(stringResource(R.string.agent_task_exhausted), color = MaterialTheme.colorScheme.error)
    } else if (window == null) {
        Button({ perform {
            if (send && controller.comparisonPlan(task.chatId, comparison.sources) != comparison) throw TaskConflict()
            preview = controller.repository.comparisonWindow(task, projectFileAccess(context))
        } }, enabled = enabled && !busy) { Text(stringResource(R.string.agent_evidence_check)) }
    } else {
        val findings = remember(window) { window.findings.toMutableStateList() }
        val edited = findings != window.findings
        WorkspaceMeta(window.originals.joinToString(" · ") { it.rawSha.take(12) } + " · " +
            workspaceTime(window.originals.last().observedAt))
        if (send) {
            Text(stringResource(R.string.agent_evidence_privacy))
            val stage = task.plan.next?.stage
            if (stage != EvidenceStage.REPORT && task.plan.remainingAttempts > 1) {
                WorkspaceTabs(listOf(false, true), locate,
                    { stringResource(if (it) R.string.agent_mode_auto else R.string.agent_mode_manual) }) { locate = it }
            }
            if (locate) {
                WorkspaceMeta(stringResource(R.string.agent_auto_limits, TaskPolicy.COMPARISON_MINUTES, task.plan.remainingAttempts, 0))
                Text(stringResource(R.string.agent_locate_scope))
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
            } else window.quotes.forEach { Quote(it, window) }
            TextButton({ raw = !raw }) { Text(stringResource(R.string.agent_evidence_send) + " · JSON") }
            if (raw) SelectionContainer { AuditPagedText(checkNotNull(window.request)) }
        } else if (findings.isEmpty()) {
            val side = if (task.plan.next?.stage == EvidenceStage.LOCATE_A) "A" else "B"
            if (window.missingCurrent) {
                WorkspaceMeta(stringResource(if (window.bothMissing) R.string.agent_missing_both else R.string.agent_missing_side))
                SelectionContainer { AuditPagedText(window.pages[if (side == "A") 0 else 1].text) }
            } else window.quotes.filter { it.id.startsWith(side) }.forEach { Quote(it, window) }
        } else {
            WorkspaceHeading(stringResource(R.string.agent_evidence_report))
            WorkspaceMeta(task.plan.criteria)
            if (edited || comparison.edits != null) Text(stringResource(R.string.agent_human_edit),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            for (kind in FindingKind.entries) {
                val indices = findings.indices.filter { findings[it].kind == kind }
                if (indices.isEmpty()) continue
                WorkspaceHeading(stringResource(findingLabel(kind)) + " · " + indices.size)
                for (i in indices) key(i) {
                    FindingRow(findings[i], window, review && enabled && !busy) { findings[i] = it }
                }
            }
        }
        if (!task.terminal && !window.bothMissing) {
            val action = when {
                locate -> R.string.agent_auto_start
                send -> R.string.agent_evidence_send
                window.missingCurrent -> R.string.agent_missing_ack
                else -> R.string.agent_task_accept
            }
            Button({ confirm = true }, enabled = enabled && !busy && findings.none { it.conclusion.isBlank() } &&
                (!send || !task.needsReconciliation || note.isNotBlank())) {
                Text(stringResource(action))
            }
            if (confirm && enabled) KiyoriConfirmDialog(
                title = stringResource(action),
                message = task.plan.goal + "\n" + task.plan.next?.text + "\n" +
                    if (send) comparison.modelName + "\n" + stringResource(R.string.agent_evidence_privacy) +
                        if (locate) "\n" + stringResource(R.string.agent_locate_scope) else "" else task.plan.criteria,
                busy = busy, onDismiss = { confirm = false }, onConfirm = { perform {
                    if (send) controller.startComparison(window, note, locate) else {
                        if (controller.comparisonPlan(task.chatId, comparison.sources) != comparison) throw TaskConflict()
                        controller.repository.acceptComparison(window, if (edited) findings.toList() else null, window.missingCurrent)
                    }
                    preview = null
                } },
            )
        }
    }
}

@Composable
private fun Quote(quote: EvidenceQuote, window: ComparisonWindow) {
    var expanded by remember(quote) { mutableStateOf(false) }
    val page = window.pages[if (quote.id.startsWith("A")) 0 else 1]
    val ref = page.version
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                    Surface(shape = MaterialTheme.shapes.small, color = if (highlight)
                        MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
                        Text("$n   " + line, Modifier.fillMaxWidth().padding(8.dp))
                    }
                }
            }
        } else Text(quote.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

internal fun findingLabel(kind: FindingKind) = when (kind) {
    FindingKind.CHANGE -> R.string.agent_finding_change
    FindingKind.SAME -> R.string.agent_finding_same
    FindingKind.CHECK -> R.string.agent_finding_check
}

@Composable
private fun FindingRow(item: Finding, window: ComparisonWindow, editable: Boolean, update: (Finding) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider()
        if (editing && editable) {
            if (item.a.isNotEmpty() && item.b.isNotEmpty()) {
                WorkspaceTabs(FindingKind.entries, item.kind, { stringResource(findingLabel(it)) }) { update(item.copy(kind = it)) }
            }
            KiyoriOutlinedTextField(item.conclusion, {
                if (it.length <= 300 && it.none { c -> c.isISOControl() || c in "<>" }) update(item.copy(conclusion = it))
            }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.agent_human_edit)) })
        } else {
            Text(item.conclusion, style = MaterialTheme.typography.titleMedium)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            @Composable fun side(index: Int, id: String) {
                if (id.isEmpty()) WorkspaceMeta("AB"[index] + " · " + stringResource(R.string.agent_missing_side))
                else Quote(window.quotes.single { it.id == id }, window)
            }
            val quotes = listOf(item.a, item.b)
            if (maxWidth >= 600.dp) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                quotes.forEachIndexed { index, id -> Column(Modifier.weight(1f)) { side(index, id) } }
            } else Column { quotes.forEachIndexed { index, id -> side(index, id) } }
        }
        if (editable) TextButton({ editing = !editing }, enabled = item.conclusion.isNotBlank()) {
            Text(stringResource(if (editing) R.string.done else R.string.edit))
        }
    }
}
