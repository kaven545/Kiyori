package com.kiyori.feature.chat.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.CalculationCheck
import com.kiyori.data.agent.TaskDestination
import com.kiyori.data.agent.TaskDraft
import com.kiyori.data.agent.TaskPolicy
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStatusBadge
import java.util.Collections

private enum class EditorPage(val title: Int) {
    GOAL(R.string.agent_task_goal),
    STEPS(R.string.agent_plan),
    MODE(R.string.agent_setup),
    CHECK(R.string.agent_check_plan),
}

/** 一个草稿贯穿四步，只有最后一页可以写入。外层对话框隔离壳返回、页签切换和输入法。 */
@Composable
internal fun TaskEditor(
    task: AgentTask?,
    busy: Boolean,
    onDismiss: () -> Unit,
    error: Int,
    owner: TaskDestination,
    chooseAgain: (() -> Unit)? = null,
    destinationChanged: Boolean = false,
    onSave: (TaskDraft) -> Unit,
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
    val policy =
        if (auto) TaskPolicy(attempts.toIntOrNull() ?: 0, calls.toIntOrNull() ?: 0, minutes.toIntOrNull() ?: 0)
        else plan?.policy?.copy(autonomous = false)
    val draft =
        TaskDraft(
            goal = goal,
            criteria = criteria,
            pending = pending,
            artifact = artifact,
            toolLimit = if (auto) plan?.toolLimit ?: 12 else limit.toIntOrNull() ?: 0,
            policy = policy,
        )
    val lines = draft.lines
    val allSteps = accepted.map { it.text } + lines
    val validSteps =
        lines.isNotEmpty() &&
            allSteps.size <= 12 &&
            allSteps.distinct().size == allSteps.size &&
            lines.all { it.length <= 400 } &&
            pending.length <= 2400
    val dirty =
        goal != plan?.goal.orEmpty() ||
            criteria != plan?.criteria.orEmpty() ||
            pending != template ||
            artifact != plan?.artifact.orEmpty() ||
            limit != (plan?.toolLimit ?: 12).toString() ||
            auto != (plan?.autonomous == true) ||
            attempts != initialPolicy.attemptLimit.toString() ||
            calls != initialPolicy.callLimit.toString() ||
            minutes != initialPolicy.minutes.toString()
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

    Column(Modifier.fillMaxSize()) {
        // 顶部步骤条
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(if (task == null) R.string.agent_task_new else R.string.edit),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    KiyoriStatusBadge(
                        label = "${page.ordinal + 1} / ${EditorPage.entries.size}",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Spacer(Modifier.width(4.dp))
                    IconButton(::close, enabled = !busy) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.close))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EditorPage.entries.forEach { step ->
                        Surface(
                            modifier = Modifier.weight(1f).height(4.dp),
                            shape = KiyoriUiShapes.extraSmall,
                            color =
                                if (step <= page) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {}
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

        key(page) {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text =
                        if (page == EditorPage.GOAL) {
                            stringResource(R.string.agent_task_goal) + " · " + stringResource(R.string.agent_task_criteria)
                        } else {
                            stringResource(page.title)
                        },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (page == EditorPage.GOAL || page == EditorPage.CHECK) {
                    WorkspaceSectionCard {
                        WorkspaceMeta(
                            listOfNotNull(
                                owner.projectTitle ?: stringResource(R.string.agent_center_unbound),
                                owner.title,
                                owner.characterCardName?.takeIf { it.isNotBlank() },
                                owner.workspaceEnv?.takeIf { !owner.workspace.isNullOrBlank() && it.isNotBlank() },
                                owner.workspace?.takeIf { it.isNotBlank() } ?: stringResource(R.string.agent_no_workspace),
                            ).joinToString(" · "),
                        )
                        if (chooseAgain != null) {
                            TextButton(chooseAgain, enabled = !busy) {
                                Text(stringResource(R.string.agent_choose_again))
                            }
                        }
                    }
                }
                when (page) {
                    EditorPage.GOAL -> {
                        WorkspaceSectionCard {
                            KiyoriOutlinedTextField(
                                value = goal,
                                onValueChange = { goal = it },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !busy && !locked,
                                label = { Text(stringResource(R.string.agent_task_goal)) },
                                isError = goal.length > 1200,
                                supportingText = { Text("${goal.length} / 1200") },
                                minLines = 2,
                                maxLines = 5,
                            )
                            KiyoriOutlinedTextField(
                                value = criteria,
                                onValueChange = { criteria = it },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !busy && !locked,
                                label = { Text(stringResource(R.string.agent_task_criteria)) },
                                isError = criteria.length > 800,
                                supportingText = { Text("${criteria.length} / 800") },
                                minLines = 2,
                                maxLines = 5,
                            )
                            WorkspaceMeta(stringResource(R.string.agent_save_only))
                        }
                    }
                    EditorPage.STEPS -> {
                        WorkspaceSectionCard {
                            if (accepted.isNotEmpty()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.control,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        accepted.forEach {
                                            WorkspaceMeta(stringResource(R.string.agent_task_done) + " · " + it.text)
                                        }
                                    }
                                }
                            }
                            if (!perStep) {
                                KiyoriOutlinedTextField(
                                    value = pending,
                                    onValueChange = { pending = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !busy,
                                    isError = !validSteps,
                                    supportingText = { Text("${pending.length} / 2400") },
                                    label = { Text(stringResource(R.string.agent_task_plan)) },
                                    minLines = 4,
                                    maxLines = 12,
                                )
                            }
                            TextButton({ perStep = !perStep }, enabled = !busy && (perStep || pending.lines().size <= 12)) {
                                Text(stringResource(R.string.agent_step_edit))
                            }
                            if (perStep) StepInputs(pending, accepted.size, !busy) { pending = it }
                            if (!validSteps) {
                                Text(
                                    text = stringResource(R.string.agent_step_error),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    EditorPage.MODE -> {
                        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (bounded in listOf(false, true)) {
                                if (bounded && plan?.policy?.autonomous == false) continue
                                val selected = auto == bounded
                                Surface(
                                    shape = KiyoriUiShapes.card,
                                    color =
                                        if (selected) MaterialTheme.colorScheme.secondaryContainer
                                        else MaterialTheme.colorScheme.surface,
                                    border =
                                        BorderStroke(
                                            width = if (selected) 1.dp else 0.5.dp,
                                            color =
                                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                        ),
                                ) {
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .selectable(selected, enabled = !busy, role = Role.RadioButton) {
                                                    auto = bounded
                                                }
                                                .padding(14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(selected, null, enabled = !busy)
                                        KiyoriSemanticIconBadge(
                                            imageVector = if (bounded) Icons.Outlined.AutoMode else Icons.Outlined.Groups,
                                            tone = if (bounded) KiyoriSemanticTone.PURPLE else KiyoriSemanticTone.BLUE,
                                            contentDescription = null,
                                            containerSize = 36.dp,
                                            iconSize = 18.dp,
                                        )
                                        Text(
                                            text = stringResource(if (bounded) R.string.agent_mode_auto else R.string.agent_mode_manual),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                        WorkspaceSectionCard {
                            WorkspaceMeta(stringResource(if (auto) R.string.agent_auto_rules else R.string.agent_task_intro))
                            if (auto) {
                                lines.forEachIndexed { i, line ->
                                    val check = CalculationCheck.parse(line) != null && (i < lines.lastIndex || artifact.isBlank())
                                    Text(
                                        text =
                                            "${i + 1}. $line · " +
                                                stringResource(if (check) R.string.agent_auto_candidate else R.string.agent_auto_review),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            } else if (plan?.autonomous == true) {
                                WorkspaceMeta(stringResource(R.string.agent_auto_manual_lock))
                            }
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
                                } else {
                                    LimitInput(limit, R.string.agent_task_budget, !busy) { limit = it }
                                }
                                KiyoriOutlinedTextField(
                                    value = artifact,
                                    onValueChange = { artifact = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    isError = artifact.length > 240,
                                    supportingText = { Text("${artifact.length} / 240") },
                                    enabled = !busy && !locked,
                                    label = { Text(stringResource(R.string.agent_task_artifact)) },
                                    singleLine = true,
                                )
                            }
                            if (!draft.valid) {
                                Text(
                                    text = stringResource(R.string.agent_task_limits),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    EditorPage.CHECK -> {
                        WorkspaceSectionCard {
                            Text(goal.trim(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            WorkspaceHeading(stringResource(R.string.agent_task_criteria))
                            Text(criteria.trim(), style = MaterialTheme.typography.bodyMedium)
                            WorkspaceHeading(stringResource(R.string.agent_plan))
                            allSteps.forEachIndexed { i, step ->
                                Text("${i + 1}. $step", style = MaterialTheme.typography.bodyMedium)
                            }
                            WorkspaceHeading(stringResource(if (auto) R.string.agent_mode_auto else R.string.agent_mode_manual))
                            val used = plan?.attempts.orEmpty()
                            val remaining = ((policy?.attemptLimit ?: 64) - used.size).coerceAtLeast(0)
                            val callsLeft =
                                policy?.let { p ->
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
                }
                if (stale || error != 0) {
                    Text(
                        text = stringResource(if (stale) R.string.agent_task_conflict else error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                val valid =
                    when (page) {
                        EditorPage.GOAL -> goal.isNotBlank() && goal.length <= 1200 && criteria.isNotBlank() && criteria.length <= 800
                        EditorPage.STEPS -> validSteps
                        else -> draft.valid && validSteps && !stale
                    }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                ) {
                    TextButton(::back, enabled = !busy) {
                        Text(stringResource(if (page == EditorPage.GOAL) R.string.cancel else R.string.agent_prev_page))
                    }
                    Button(
                        onClick = {
                            if (page == EditorPage.CHECK) onSave(draft)
                            else navigate(EditorPage.entries[page.ordinal + 1])
                        },
                        enabled = valid && !busy,
                    ) {
                        Text(stringResource(if (page == EditorPage.CHECK) R.string.save else R.string.agent_next_page))
                    }
                }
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
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.control,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                KiyoriOutlinedTextField(
                    value = line,
                    onValueChange = { value ->
                        if ('\n' !in value && '\r' !in value) edit { this[index] = value }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = enabled,
                    label = { Text(label) },
                    maxLines = 4,
                    isError = line.length > 400,
                    supportingText = { Text("${line.length} / 400") },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (delta in listOf(-1, 1)) {
                        val target = index + delta
                        TextButton(
                            onClick = { edit { Collections.swap(this, index, target) } },
                            enabled = enabled && target in lines.indices && target < 12,
                        ) {
                            Text(stringResource(if (delta < 0) R.string.move_up else R.string.move_down) + " · " + label)
                        }
                    }
                    IconButton({ edit { removeAt(index) } }, enabled = enabled) {
                        Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.delete) + " · " + label)
                    }
                }
            }
        }
    }
    TextButton({ edit { add("") } }, enabled = enabled && lines.size + accepted < 12 && pending.length < 2400) {
        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(stringResource(R.string.agent_add_step))
    }
}

@Composable
private fun LimitInput(value: String, label: Int, enabled: Boolean, onChange: (String) -> Unit) {
    KiyoriOutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) onChange(it) },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        label = { Text(stringResource(label)) },
    )
}
