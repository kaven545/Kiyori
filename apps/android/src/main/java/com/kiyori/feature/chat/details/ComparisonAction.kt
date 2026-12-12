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
    var raw by remember { mutableStateOf(false) }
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
    if (send) WorkspaceMeta(stringResource(R.string.agent_evidence_limits))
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
            if (stage != EvidenceStage.REPORT) {
                val index = if (stage == EvidenceStage.LOCATE_A) 0 else 1
                SelectionContainer { AuditPagedText(window.pages[index].text) }
            } else window.quotes.forEach { Quote(it, window) }
            TextButton({ raw = !raw }) { Text(stringResource(R.string.agent_evidence_send) + " · JSON") }
            if (raw) SelectionContainer { AuditPagedText(checkNotNull(window.request)) }
        } else if (findings.isEmpty()) {
            val side = if (task.plan.next?.stage == EvidenceStage.LOCATE_A) "A" else "B"
            window.quotes.filter { it.id.startsWith(side) }.forEach { Quote(it, window) }
        } else {
            WorkspaceHeading(stringResource(R.string.agent_evidence_report))
            WorkspaceMeta(task.plan.criteria)
            if (edited || comparison.edits != null) Text(stringResource(R.string.agent_human_edit),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            findings.forEachIndexed { i, item ->
                FindingRow(item, window, review && enabled && !busy) { findings[i] = it }
            }
        }
        if (!task.terminal) {
            Button({ confirm = true }, enabled = enabled && !busy && findings.none { it.conclusion.isBlank() } &&
                (!send || !task.needsReconciliation || note.isNotBlank())) {
                Text(stringResource(if (send) R.string.agent_evidence_send else R.string.agent_task_accept))
            }
            if (confirm && enabled) KiyoriConfirmDialog(
                title = stringResource(if (send) R.string.agent_evidence_send else R.string.agent_task_accept),
                message = task.plan.goal + "\n" + task.plan.next?.text + "\n" +
                    if (send) comparison.modelName + "\n" + stringResource(R.string.agent_evidence_privacy) else task.plan.criteria,
                busy = busy, onDismiss = { confirm = false }, onConfirm = { perform {
                    if (send) controller.startComparison(window, note) else
                        controller.repository.acceptComparison(window, if (edited) findings.toList() else null)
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
            WorkspaceMeta(ref.relativePath + " · SHA-256 " + ref.rawSha)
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
        } else SelectionContainer { Text(quote.text, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun FindingRow(item: Finding, window: ComparisonWindow, editable: Boolean, update: (Finding) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val labels = listOf(R.string.agent_finding_change, R.string.agent_finding_same, R.string.agent_finding_check)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider()
        if (editing && editable) {
            WorkspaceTabs(FindingKind.entries, item.kind, { stringResource(labels[it.ordinal]) }) { update(item.copy(kind = it)) }
            KiyoriOutlinedTextField(item.conclusion, {
                if (it.length <= 300 && it.none { c -> c.isISOControl() || c in "<>" }) update(item.copy(conclusion = it))
            }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.agent_human_edit)) })
        } else {
            Text(stringResource(labels[item.kind.ordinal]), color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            Text(item.conclusion, style = MaterialTheme.typography.titleMedium)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val quotes = listOf(item.a, item.b).map { id -> window.quotes.single { it.id == id } }
            if (maxWidth >= 600.dp) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                quotes.forEach { Column(Modifier.weight(1f)) { Quote(it, window) } }
            } else Column { quotes.forEach { Quote(it, window) } }
        }
        if (editable) TextButton({ editing = !editing }, enabled = item.conclusion.isNotBlank()) {
            Text(stringResource(if (editing) R.string.done else R.string.edit))
        }
    }
}
