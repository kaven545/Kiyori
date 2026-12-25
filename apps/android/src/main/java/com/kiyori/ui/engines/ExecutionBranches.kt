package com.kiyori.ui.engines

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.platform.engines.DefaultEnginePreference
import kotlinx.coroutines.launch

import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerTextExtractor

/**
 * Strips `<think>`, `<tool>`, `<tool_result>` envelopes using code-fence-aware extraction
 * so code examples and user-requested JSON remain intact in branch previews, copy, and exports.
 */
internal fun stripTraceMarkup(content: String): String =
    VisualAnswerTextExtractor.cleanMessageForCopy(content, includeVisualMarkdownTables = true)
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

internal fun branchDraft(messages: List<ChatMessage>, mode: Int): String {
    if (mode == 0) return ""
    val candidates = messages.filter { it.sender == "user" || it.sender == "ai" }
    val selected = if (mode == 1) candidates.takeLast(10) else candidates.filter { it.sender == "user" }.takeLast(5)
    return selected.joinToString("\n\n") {
        val clean = stripTraceMarkup(it.content)
        val text = if (mode == 1) clean.take(1800) else clean.lineSequence().firstOrNull().orEmpty().take(240)
        "${it.sender} · $text"
    }.takeLast(12000)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BranchButton(execution: ConversationExecution, next: DefaultEnginePreference, close: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    val label = stringResource(R.string.ex_branch, when (next.engineId) {
        "codex" -> "Codex"
        com.kiyori.capability.engines.EngineId.DEEPSEEK_HARNESS.value -> "DSH"
        com.kiyori.capability.engines.EngineId.ANTIGRAVITY.value -> "Antigravity"
        else -> "Kiyori"
    })
    OutlinedButton(onClick = { show = true }, enabled = execution.editable, modifier = Modifier.fillMaxWidth()) {
        Text(label)
    }
    if (!show) return
    var mode by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf("") }
    KiyoriAlertDialog(onDismissRequest = { show = false }, title = { Text(label) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ex_branch_notice), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(R.string.ex_empty, R.string.ex_recent, R.string.ex_excerpt).forEachIndexed { idx, id ->
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = stringResource(id),
                        selected = idx == mode,
                        onClick = {
                            mode = idx
                            draft = branchDraft(execution.messages, idx)
                        },
                    )
                }
            }
            KiyoriOutlinedTextField(draft, { if (it.length <= 12000) draft = it },
                label = { Text(stringResource(R.string.ex_preview)) }, maxLines = 6)
        }
    }, confirmButton = {
        Button(enabled = execution.editable, onClick = {
            show = false
            execution.branch?.invoke(next, draft)
            close()
        }) { Text(stringResource(R.string.ex_create)) }
    }, dismissButton = {
        TextButton(onClick = { show = false }) { Text(stringResource(android.R.string.cancel)) }
    })
}

@Composable
internal fun RunningChats(execution: ConversationExecution, close: () -> Unit) {
    val context = LocalContext.current
    val runner = remember(context) { EngineAssembly.getInstance(context).externalTurnRunner }
    val activity by runner.activityByChat.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    activity.values.filter { !it.phase.isTerminal }.sortedBy { it.startedAtMillis }.forEach { run ->
        Row(Modifier.fillMaxWidth()) {
            TextButton(modifier = Modifier.weight(1f), onClick = {
                execution.navigate?.invoke(run.chatId)
                close()
            }) {
                val fallbackEngineName = when (run.engineId) {
                    com.kiyori.capability.engines.EngineId.ANTIGRAVITY.value -> "Antigravity"
                    com.kiyori.capability.engines.EngineId.DEEPSEEK_HARNESS.value -> "DSH"
                    else -> "Codex"
                }
                Text(stringResource(if (run.queued) R.string.ex_wait else R.string.ex_running,
                    execution.titles[run.chatId].orEmpty().ifBlank { fallbackEngineName }), maxLines = 2)
            }
            TextButton(enabled = !run.stopping, onClick = {
                scope.launch { runner.interrupt(run.chatId, expectedRun = run.runId) }
            }) { Text(stringResource(R.string.ex_stop)) }
        }
    }
}
