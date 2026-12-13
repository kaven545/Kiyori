package com.kiyori.feature.chat.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.*
import com.kiyori.design.theme.KiyoriLayoutTokens
import com.kiyori.ui.components.KiyoriOutlinedTextField

private enum class EditorPage(val title: Int) {
    GOAL(R.string.agent_task_goal), STEPS(R.string.agent_plan), MODE(R.string.agent_setup), CHECK(R.string.agent_check_plan)
}

/** 一个草稿贯穿四步，只有最后一页可以写入。外层对话框隔离壳返回、页签切换和输入法。 */
@Composable
internal fun TaskEditor(
    task: AgentTask?, busy: Boolean, onDismiss: () -> Unit, error: Int, owner: TaskDestination,
    chooseAgain: (() -> Unit)? = null, destinationChanged: Boolean = false, onSave: (TaskDraft) -> Unit,
) {
    val plan = task?.plan
    val accepted = plan?.steps.orEmpty().filter { it.acceptedRun != null }
    val locked = accepted.isNotEmpty()
    val initial = stringResource(R.string.agent_task_template)
    var page by rememberSaveable { mutableStateOf(EditorPage.GOAL) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var perStep by rememberSaveable { mutableStateOf(false) }
    val revision by rememberSaveable { mutableStateOf(task?.revision) }
    val stale = revision != task?.revision || destinationChanged
    var goal by rememberSaveable { mutableStateOf(plan?.goal.orEmpty()) }
    var criteria by rememberSaveable { mutableStateOf(plan?.criteria.orEmpty()) }
    val template = plan?.steps?.filter { it.acceptedRun == null }?.joinToString("\n") { it.text } ?: initial
    var pending by rememberSaveable { mutableStateOf(template) }
    var artifact by rememberSaveable { mutableStateOf(plan?.artifact.orEmpty()) }
    var limit by rememberSaveable { mutableStateOf((plan?.toolLimit ?: 12).toString()) }
    var auto by rememberSaveable { mutableStateOf(plan?.autonomous == true) }
    val initialPolicy = plan?.policy ?: TaskPolicy()
    var attempts by rememberSaveable { mutableStateOf(initialPolicy.attemptLimit.toString()) }
    var calls by rememberSaveable { mutableStateOf(initialPolicy.callLimit.toString()) }
    var minutes by rememberSaveable { mutableStateOf(initialPolicy.minutes.toString()) }
    val policy = if (auto) TaskPolicy(attempts.toIntOrNull() ?: 0, calls.toIntOrNull() ?: 0, minutes.toIntOrNull() ?: 0)
        else plan?.policy?.copy(autonomous = false)
    val draft = TaskDraft(goal, criteria, pending, artifact, if (auto) plan?.toolLimit ?: 12 else limit.toIntOrNull() ?: 0, policy)
    val lines = draft.lines
    val allSteps = accepted.map { it.text } + lines
    val validSteps = lines.isNotEmpty() && allSteps.size <= 12 && allSteps.distinct().size == allSteps.size &&
        lines.all { it.length <= 400 } && pending.length <= 2400
    val dirty = goal != plan?.goal.orEmpty() || criteria != plan?.criteria.orEmpty() || pending != template ||
        artifact != plan?.artifact.orEmpty() || limit != (plan?.toolLimit ?: 12).toString() ||
        auto != (plan?.autonomous == true) || attempts != initialPolicy.attemptLimit.toString() ||
        calls != initialPolicy.callLimit.toString() || minutes != initialPolicy.minutes.toString()
    val focus = LocalFocusManager.current
    fun navigate(to: EditorPage) {
        focus.clearFocus()
        page = to
    }
    fun close() {
        if (!busy) {
            if (dirty) discard = true else onDismiss()
        }
    }
    fun back() {
        if (busy) return
        if (page == EditorPage.GOAL) close() else navigate(EditorPage.entries[page.ordinal - 1])
    }
    BackHandler { back() }
    if (discard) DiscardWorkspaceChanges(onDismiss) { discard = false }

    Column(Modifier.fillMaxSize().padding(horizontal = KiyoriLayoutTokens.pagePadding)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (task == null) R.string.agent_task_new else R.string.edit),
                Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text("${page.ordinal + 1} / ${EditorPage.entries.size}", style = MaterialTheme.typography.labelLarge)
            IconButton(::close, enabled = !busy) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            EditorPage.entries.forEach { step ->
                Surface(Modifier.weight(1f).height(3.dp), shape = MaterialTheme.shapes.small,
                    color = if (step <= page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest) {}
            }
        }
        key(page) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (page == EditorPage.GOAL) stringResource(R.string.agent_task_goal) + " · " +
                    stringResource(R.string.agent_task_criteria) else stringResource(page.title), style = MaterialTheme.typography.headlineSmall)
                if (page == EditorPage.GOAL || page == EditorPage.CHECK) {
                    WorkspaceMeta(listOfNotNull(
                        owner.projectTitle ?: stringResource(R.string.agent_center_unbound),
                        owner.title, owner.characterCardName?.takeIf { it.isNotBlank() },
                        owner.workspaceEnv?.takeIf { !owner.workspace.isNullOrBlank() && it.isNotBlank() },
                        owner.workspace?.takeIf { it.isNotBlank() } ?: stringResource(R.string.agent_no_workspace),
                    ).joinToString(" · "))
                    if (chooseAgain != null) TextButton(chooseAgain, enabled = !busy) {
                        Text(stringResource(R.string.agent_choose_again))
                    }
                }
                when (page) {
                    EditorPage.GOAL -> {
                        KiyoriOutlinedTextField(goal, { goal = it }, Modifier.fillMaxWidth(),
                            enabled = !busy && !locked, label = { Text(stringResource(R.string.agent_task_goal)) },
                            isError = goal.length > 1200, supportingText = { Text("${goal.length} / 1200") },
                            minLines = 2, maxLines = 5)
                        KiyoriOutlinedTextField(criteria, { criteria = it }, Modifier.fillMaxWidth(),
                            enabled = !busy && !locked, label = { Text(stringResource(R.string.agent_task_criteria)) },
                            isError = criteria.length > 800, supportingText = { Text("${criteria.length} / 800") },
                            minLines = 2, maxLines = 5)
                        WorkspaceMeta(stringResource(R.string.agent_save_only))
                    }
                    EditorPage.STEPS -> {
                        accepted.forEach { WorkspaceMeta(stringResource(R.string.agent_task_done) + " · " + it.text) }
                        if (!perStep) KiyoriOutlinedTextField(pending, { pending = it },
                            Modifier.fillMaxWidth(), enabled = !busy, isError = !validSteps,
                            supportingText = { Text("${pending.length} / 2400") },
                            label = { Text(stringResource(R.string.agent_task_plan)) }, minLines = 4, maxLines = 12)
                        TextButton({ perStep = !perStep }, enabled = !busy && (perStep || pending.lines().size <= 12)) {
                            Text(stringResource(R.string.agent_step_edit))
                        }
                        if (perStep) StepInputs(pending, accepted.size, !busy) { pending = it }
                        if (!validSteps) Text(stringResource(R.string.agent_step_error), color = MaterialTheme.colorScheme.error)
                    }
                    EditorPage.MODE -> {
                        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (bounded in listOf(false, true)) {
                                if (bounded && plan?.policy?.autonomous == false) continue
                                val selected = auto == bounded
                                Surface(shape = MaterialTheme.shapes.large, color = if (selected)
                                    MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
                                    Row(Modifier.fillMaxWidth().selectable(selected, enabled = !busy, role = Role.RadioButton) {
                                        auto = bounded
                                    }.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        RadioButton(selected, null, enabled = !busy)
                                        Text(stringResource(if (bounded) R.string.agent_mode_auto else R.string.agent_mode_manual),
                                            style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                            }
                        }
                        WorkspaceMeta(stringResource(if (auto) R.string.agent_auto_rules else R.string.agent_task_intro))
                        if (auto) {
                            lines.forEachIndexed { i, line ->
                                val check = CalculationCheck.parse(line) != null && (i < lines.lastIndex || artifact.isBlank())
                                Text("${i + 1}. $line · " + stringResource(if (check) R.string.agent_auto_candidate else R.string.agent_auto_review))
                            }
                        } else if (plan?.autonomous == true) WorkspaceMeta(stringResource(R.string.agent_auto_manual_lock))
                        TextButton({ advanced = !advanced }, enabled = !busy) {
                            Text(stringResource(R.string.advanced_settings))
                            Icon(if (advanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                        }
                        if (advanced) {
                            if (auto) {
                                val editable = !busy && plan?.policy == null
                                LimitInput(attempts, R.string.agent_auto_attempts, editable) { attempts = it }
                                LimitInput(calls, R.string.agent_auto_calls, editable) { calls = it }
                                LimitInput(minutes, R.string.agent_auto_minutes, editable) { minutes = it }
                                WorkspaceMeta(stringResource(R.string.agent_auto_usage))
                            } else LimitInput(limit, R.string.agent_task_budget, !busy) { limit = it }
                            KiyoriOutlinedTextField(artifact, { artifact = it }, Modifier.fillMaxWidth(),
                                isError = artifact.length > 240, supportingText = { Text("${artifact.length} / 240") },
                                enabled = !busy && !locked, label = { Text(stringResource(R.string.agent_task_artifact)) }, singleLine = true)
                        }
                        if (!draft.valid) Text(stringResource(R.string.agent_task_limits), color = MaterialTheme.colorScheme.error)
                    }
                    EditorPage.CHECK -> {
                        Text(goal.trim(), style = MaterialTheme.typography.titleLarge)
                        WorkspaceHeading(stringResource(R.string.agent_task_criteria))
                        Text(criteria.trim())
                        WorkspaceHeading(stringResource(R.string.agent_plan))
                        allSteps.forEachIndexed { i, step -> Text("${i + 1}. $step") }
                        WorkspaceHeading(stringResource(if (auto) R.string.agent_mode_auto else R.string.agent_mode_manual))
                        val used = plan?.attempts.orEmpty()
                        val remaining = ((policy?.attemptLimit ?: 64) - used.size).coerceAtLeast(0)
                        val callsLeft = policy?.let { p ->
                            (p.callLimit - used.sumOf { maxOf(it.calls, it.reservedCalls) }).coerceAtLeast(0)
                        }
                        if (auto && policy != null) {
                            WorkspaceMeta(stringResource(R.string.agent_auto_limits, policy.minutes, remaining, checkNotNull(callsLeft)))
                        } else {
                            WorkspaceMeta(stringResource(R.string.agent_task_budget) + " · " + draft.toolLimit)
                            if (callsLeft != null) WorkspaceMeta(stringResource(R.string.agent_auto_remaining, remaining, callsLeft))
                        }
                        if (artifact.isNotBlank()) WorkspaceMeta(artifact.trim())
                        WorkspaceMeta(stringResource(R.string.agent_save_only))
                    }
                }
                if (stale || error != 0) Text(stringResource(if (stale) R.string.agent_task_conflict else error),
                    color = MaterialTheme.colorScheme.error)
            }
        }
        HorizontalDivider()
        val valid = when (page) {
            EditorPage.GOAL -> goal.isNotBlank() && goal.length <= 1200 && criteria.isNotBlank() && criteria.length <= 800
            EditorPage.STEPS -> validSteps
            else -> draft.valid && validSteps && !stale
        }
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            TextButton(::back, enabled = !busy) {
                Text(stringResource(if (page == EditorPage.GOAL) R.string.cancel else R.string.agent_prev_page))
            }
            Button({
                if (page == EditorPage.CHECK) onSave(draft) else navigate(EditorPage.entries[page.ordinal + 1])
            }, enabled = valid && !busy) {
                Text(stringResource(if (page == EditorPage.CHECK) R.string.save else R.string.agent_next_page))
            }
        }
    }
}

@Composable
private fun StepInputs(pending: String, accepted: Int, enabled: Boolean, update: (String) -> Unit) {
    val lines = pending.lines()
    fun edit(change: MutableList<String>.() -> Unit) {
        update(lines.toMutableList().apply(change).joinToString("\n"))
    }
    lines.take(12).forEachIndexed { index, line ->
        val label = stringResource(R.string.agent_step_label, accepted + index + 1)
        KiyoriOutlinedTextField(line, { value ->
            if ('\n' !in value && '\r' !in value) edit { this[index] = value }
        }, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) }, maxLines = 4,
            isError = line.length > 400, supportingText = { Text("${line.length} / 400") })
        FlowRow {
            for (delta in listOf(-1, 1)) {
                val target = index + delta
                TextButton({ edit { java.util.Collections.swap(this, index, target) } },
                    enabled = enabled && target in lines.indices && target < 12) {
                    Text(stringResource(if (delta < 0) R.string.move_up else R.string.move_down) + " · " + label)
                }
            }
            IconButton({ edit { removeAt(index) } }, enabled = enabled) {
                Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.delete) + " · " + label)
            }
        }
    }
    TextButton({ edit { add("") } }, enabled = enabled && lines.size + accepted < 12 && pending.length < 2400) {
        Text(stringResource(R.string.agent_add_step))
    }
}

@Composable
private fun LimitInput(value: String, label: Int, enabled: Boolean, onChange: (String) -> Unit) {
    KiyoriOutlinedTextField(value, { if (it.length <= 2 && it.all(Char::isDigit)) onChange(it) },
        Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
        label = { Text(stringResource(label)) })
}
