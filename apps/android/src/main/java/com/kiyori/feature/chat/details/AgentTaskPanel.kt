package com.kiyori.feature.chat.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.ArtifactUnavailable
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskDraft
import com.kiyori.data.agent.TaskPhase
import com.kiyori.data.agent.CalculationCheck
import com.kiyori.data.agent.TaskAcceptance
import com.kiyori.data.agent.TaskPolicy
import com.kiyori.data.agent.TaskVerification
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal data class TaskFocus(val id: String, val projectId: String?, val current: Boolean)

@Composable
internal fun AgentTaskPanel(
    chatId: String?,
    controller: AgentTaskController,
    onConversation: () -> Unit,
    systemBackEnabled: Boolean,
    createChat: (suspend (com.kiyori.data.agent.ProjectChatRequest) -> String)? = null,
    switchChat: (suspend (String) -> Boolean)? = null,
    focus: TaskFocus? = null,
) {
    if (chatId == null) {
        Text(stringResource(R.string.chat_no_active_conversation), Modifier.padding(16.dp))
        return
    }
    var refresh by remember { mutableIntStateOf(0) }
    var loadFailure by remember { mutableStateOf(false) }
    val tasks by remember(chatId, focus?.id, focus?.projectId, refresh) {
        val records = if (focus == null) controller.observe(chatId) else
            controller.repository.detail(focus.id, chatId, focus.projectId).map { listOfNotNull(it) }
        records.catch {
            AgentTaskController.reportFailure("load", it)
            loadFailure = true
        }
    }.collectAsState(initial = null)
    val list = tasks
    if (loadFailure) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.agent_task_error), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { loadFailure = false; refresh++ }) {
                Text(stringResource(R.string.conversation_audit_retry_payload))
            }
        }
        return
    }
    if (list == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val task = list.firstOrNull { !it.terminal }
    if (focus != null && list.isEmpty()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.agent_task_conflict), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.refresh)) }
        }
        return
    }
    var showProjects by rememberSaveable(chatId) { mutableStateOf(false) }
    val member by remember(chatId, refresh) {
        controller.repository.projects.membership(chatId).catch {
            AgentTaskController.reportFailure("membership", it)
            loadFailure = true
        }
    }.collectAsState(initial = null)
    if (showProjects && createChat != null && switchChat != null) {
        var projectTask by rememberSaveable(chatId) { mutableStateOf<ArrayList<String>?>(null) }
        val projectState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        val target = projectTask
        if (target == null) projectState.SaveableStateProvider("project") {
            AgentProjectPanel(
                chatId, controller.repository, systemBackEnabled,
                createChat, switchChat, onConversation, onBack = { showProjects = false },
                openTask = { projectTask = arrayListOf(it.id, it.chatId, it.projectId.orEmpty()) },
            )
        } else {
            BackHandler(enabled = systemBackEnabled) { projectTask = null }
            Column(Modifier.fillMaxSize()) {
                TextButton({ projectTask = null }) { Text(stringResource(R.string.back)) }
                AgentTaskPanel(target[1], controller, onConversation, systemBackEnabled, switchChat = switchChat,
                    focus = TaskFocus(target[0], target[2].ifEmpty { null }, target[1] == chatId))
            }
        }
        return
    }
    var editing by rememberSaveable(task?.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var confirm by remember(task?.id, task?.revision) { mutableStateOf<TaskPhase?>(null) }
    var authorize by remember(task?.id, task?.revision) { mutableStateOf(false) }
    var delegate by remember(task?.id, task?.revision) { mutableStateOf(false) }
    val activeReview by controller.reviewing.collectAsState()
    var reopen by remember(task?.id, task?.revision) { mutableStateOf<String?>(null) }
    var review by remember(task?.id, task?.revision) { mutableStateOf<com.kiyori.data.agent.TaskReview?>(null) }
    var proposed by remember(task?.id, task?.revision) { mutableStateOf<com.kiyori.data.agent.PlanSuggestion?>(null) }
    LaunchedEffect(task?.id, task?.revision) {
        if (task?.phase == TaskPhase.REVIEW) {
            try {
                review = controller.repository.review(task)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AgentTaskController.reportFailure("review", failure)
                error = if (failure is TaskConflict) R.string.agent_task_conflict else R.string.agent_task_error
            }
        }
    }
    var note by rememberSaveable(task?.id, task?.revision) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = 0
        scope.launch {
            try {
                block()
                editing = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AgentTaskController.reportFailure("update", failure)
                error = when (failure) {
                    is ArtifactUnavailable -> R.string.agent_task_missing
                    is com.kiyori.platform.services.core.TaskToolUnavailable -> R.string.agent_auto_unavailable
                    is TaskConflict -> R.string.agent_task_conflict
                    is IllegalArgumentException -> R.string.agent_task_limits
                    else -> R.string.agent_task_error
                }
            } finally {
                busy = false
                confirm = null
                authorize = false
                delegate = false
                reopen = null
            }
        }
    }
    BackHandler(enabled = systemBackEnabled && editing) { if (!busy) editing = false }
    Column(
        Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 760.dp).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
        if (editing) {
            TaskEditor(task, busy, onDismiss = { editing = false; error = 0 }) { draft ->
                perform {
                    if (task == null) controller.repository.create(chatId, draft)
                    else controller.repository.revise(task, draft)
                }
            }
            return@Column
        }
        if (createChat != null && switchChat != null) {
            OutlinedButton(onClick = { showProjects = true }, enabled = !busy) {
                Text(listOfNotNull(
                    stringResource(R.string.agent_project_section), member?.title,
                    if (member?.archived == true) stringResource(R.string.agent_project_archived) else null,
                ).joinToString(" · "))
            }
        }
        if (focus != null) {
            if (!focus.current && task != null) Text(stringResource(R.string.agent_center_select))
            OutlinedButton(onClick = {
                perform {
                    if (focus.current || switchChat?.invoke(chatId) == true) onConversation()
                    else error = R.string.chat_selection_failed
                }
            }, enabled = !busy) { Text(stringResource(R.string.agent_center_open_chat)) }
        }
        if (task == null && focus != null) {
            val closed = list.single()
            Text(closed.plan.criteria, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(if (closed.plan.autonomous) R.string.agent_mode_auto else R.string.agent_mode_manual))
            Text(listOfNotNull(closed.plan.environment, closed.plan.workspace).joinToString(" · "))
            closed.plan.steps.forEachIndexed { index, step ->
                Text((if (step.acceptedRun != null) "✓" else "○") + "  ${index + 1}. ${step.text}")
            }
        } else if (task == null && member?.archived == true) {
            Text(stringResource(R.string.agent_project_archived))
        } else if (task == null) {
            Text(stringResource(R.string.agent_task_intro), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { error = 0; editing = true }) { Text(stringResource(R.string.agent_task_new)) }
        } else {
            val plan = task.plan
            val run = plan.attempts.lastOrNull()
            val reviewing = activeReview == task.id
            val progress = controller.progress(task)?.collectAsState()?.value
            Text(plan.goal, style = MaterialTheme.typography.titleLarge)
            Text(plan.criteria, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(if (plan.autonomous) R.string.agent_mode_auto else R.string.agent_mode_manual),
                style = MaterialTheme.typography.labelLarge)
            plan.policy?.let { policy ->
                Text(if (plan.autonomous) stringResource(R.string.agent_auto_limits, policy.minutes, plan.remainingAttempts, plan.remainingCalls)
                    else stringResource(R.string.agent_auto_remaining, plan.remainingAttempts, plan.remainingCalls),
                    style = MaterialTheme.typography.bodySmall)
            }
            plan.attempts.lastOrNull { it.acceptedChangeReason != null }?.acceptedChangeReason?.let {
                Text(stringResource(R.string.agent_task_revision_reason, it), style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(task.statusText()), color = MaterialTheme.colorScheme.primary)
            if (plan.workspace != null) Text(
                listOfNotNull(plan.environment, plan.workspace, plan.artifact).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                stringResource(R.string.agent_task_usage, plan.planVersion, progress?.calls ?: run?.calls ?: 0,
                    run?.authorizedCalls(plan) ?: plan.runLimit),
                style = MaterialTheme.typography.labelLarge,
            )
            if (progress?.checkingPermission == true) Text(stringResource(R.string.agent_task_permission))
            if (task.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            plan.steps.forEachIndexed { index, step ->
                val mark = when {
                    step.acceptedRun != null -> "✓"
                    step == plan.next -> "→"
                    else -> "○"
                }
                Text("$mark  ${index + 1}. ${step.text}", color = if (step == plan.next) {
                    MaterialTheme.colorScheme.primary
                } else MaterialTheme.colorScheme.onSurface)
                if (plan.autonomous && step.acceptedRun == null) {
                    Text(stringResource(if (step.calculation != null && (step != plan.steps.last() || plan.artifact == null))
                        R.string.agent_auto_candidate else R.string.agent_auto_review),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (step.acceptedRun != null && !task.running && !plan.exhausted) {
                    val receipt = plan.attempts.firstOrNull { it.id == step.acceptedRun }
                    TextButton(onClick = { reopen = step.id }, enabled = !busy && !reviewing) {
                        Text(stringResource(R.string.agent_task_reopen, index + 1, receipt?.timestamp?.toString().orEmpty()))
                    }
                }
            }
            if (run != null) {
                Text(
                    listOfNotNull(
                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(run.startedAt)),
                        run.timestamp?.toString(), run.submissionId?.take(8),
                    ).joinToString("  ·  "), style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!task.running) {
                if (task.phase == TaskPhase.REVIEW) {
                    run?.advice?.let { ReviewReceipt(it, reviewing) }
                    if (reviewing) TextButton(onClick = { controller.cancelReview(task) }, enabled = !busy) {
                        Text(stringResource(R.string.agent_review_stop))
                    }
                    review?.let { evidence ->
                        evidence.reviewInput?.let { preview ->
                            OutlinedButton(onClick = { delegate = true },
                                enabled = !busy && activeReview == null && focus?.current != false) {
                                Text(stringResource(R.string.agent_review_action))
                            }
                            if (delegate && systemBackEnabled && focus?.current != false) {
                                KiyoriConfirmDialog(
                                    title = stringResource(R.string.agent_review_action),
                                    message = stringResource(R.string.agent_review_notice),
                                    extraContent = { Text(preview, style = MaterialTheme.typography.bodySmall) },
                                    busy = busy,
                                    onDismiss = { delegate = false },
                                    onConfirm = { perform { controller.delegate(task, preview) } },
                                )
                            }
                        }
                        if (plan.autonomous) Text(stringResource(evidence.verification.label()),
                            color = if (evidence.verification == TaskVerification.FAILED) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (evidence.reportedInput == null || evidence.reportedOutput == null) {
                                stringResource(R.string.agent_task_usage_missing)
                            } else {
                                stringResource(R.string.agent_task_reported, evidence.reportedInput, evidence.reportedOutput)
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        evidence.suggestion?.let { suggestion ->
                            OutlinedCard {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(R.string.agent_task_replan), style = MaterialTheme.typography.titleMedium)
                                    Text(suggestion.reason)
                                    suggestion.pending.forEachIndexed { i, step -> Text("${i + 1}. $step") }
                                    OutlinedButton(
                                        onClick = { proposed = suggestion; confirm = TaskPhase.REVIEW }, enabled = !busy && !reviewing,
                                    ) { Text(stringResource(R.string.agent_task_adopt)) }
                                }
                            }
                        }
                    }
                    Text(stringResource(R.string.agent_task_review_hint))
                    Button(onClick = { proposed = null; confirm = TaskPhase.REVIEW }, enabled = !busy && !reviewing) {
                        Text(stringResource(R.string.agent_task_accept))
                    }
                } else if (plan.exhausted) {
                    Text(stringResource(if (plan.policy == null) R.string.agent_task_exhausted
                        else R.string.agent_auto_exhausted), color = MaterialTheme.colorScheme.error)
                } else {
                    if (task.needsReconciliation) {
                        Text(stringResource(R.string.agent_task_resume_hint))
                        KiyoriOutlinedTextField(
                            note, { if (it.length <= 500) note = it }, Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.agent_task_handoff)) }, enabled = !busy,
                        )
                    }
                    Button(
                        onClick = { if (plan.autonomous) authorize = true else perform { controller.start(task, note) } },
                        enabled = !busy && focus?.current != false && (!task.needsReconciliation || note.isNotBlank()),
                    ) { Text(stringResource(if (plan.autonomous) R.string.agent_auto_start else R.string.agent_task_run)) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (focus == null) TextButton(onClick = onConversation) { Text(stringResource(R.string.conversation_audit_tab_conversation)) }
                if (!task.running) {
                    TextButton(onClick = { error = 0; editing = true }, enabled = !busy && !reviewing) { Text(stringResource(R.string.edit)) }
                } else if (task.phase == TaskPhase.RUNNING) {
                    TextButton(onClick = { perform { controller.stop(task, false) } }, enabled = !busy) {
                        Text(stringResource(R.string.pause))
                    }
                }
                TextButton(onClick = { confirm = TaskPhase.CANCELLED }, enabled = !busy && !plan.cancelRequested) {
                    Text(stringResource(R.string.agent_task_cancel))
                }
            }
            AttemptHistory(task)
            if (authorize && systemBackEnabled && focus?.current != false) {
                KiyoriConfirmDialog(
                    title = stringResource(R.string.agent_auto_start),
                    message = plan.goal + "\n" + plan.criteria,
                    busy = busy,
                    onDismiss = { authorize = false },
                    onConfirm = { perform { controller.start(task, note) } },
                    extraContent = {
                        Text(stringResource(R.string.agent_auto_rules))
                        plan.steps.filter { it.acceptedRun == null }.forEach {
                            val check = it.calculation != null && (it != plan.steps.last() || plan.artifact == null)
                            Text(it.text + " · " + stringResource(if (check) R.string.agent_auto_candidate else R.string.agent_auto_review))
                        }
                        Text(stringResource(R.string.agent_auto_limits, checkNotNull(plan.policy).minutes,
                            plan.remainingAttempts, plan.remainingCalls))
                        Text(stringResource(R.string.agent_auto_usage), style = MaterialTheme.typography.bodySmall)
                    },
                )
            }
            if (reopen != null && systemBackEnabled) {
                val from = checkNotNull(reopen)
                KiyoriConfirmDialog(
                    title = stringResource(R.string.agent_task_restart_step),
                    message = stringResource(R.string.agent_task_reopen_hint),
                    destructive = false,
                    busy = busy,
                    onDismiss = { reopen = null },
                    onConfirm = { perform { controller.repository.reopen(task, from) } },
                )
            }
            if (confirm != null && systemBackEnabled) {
                val cancelTask = confirm == TaskPhase.CANCELLED
                val change = proposed?.takeUnless { cancelTask }
                KiyoriConfirmDialog(
                    title = stringResource(when {
                        cancelTask -> R.string.agent_task_cancel
                        change != null -> R.string.agent_task_adopt
                        else -> R.string.agent_task_accept
                    }),
                    message = when {
                        cancelTask -> stringResource(R.string.agent_task_cancel_hint)
                        change != null -> plan.criteria + "\n\n" + stringResource(R.string.agent_task_adopt_hint) +
                            if (plan.autonomous) "\n" + stringResource(R.string.agent_auto_manual_lock) else ""
                        else -> plan.criteria
                    },
                    destructive = cancelTask,
                    busy = busy,
                    onDismiss = { confirm = null },
                    onConfirm = {
                        perform {
                            if (cancelTask) controller.stop(task, true) else controller.repository.accept(task, change)
                        }
                    },
                )
            }
        }
        list.filter { it.terminal }.forEach { previous ->
            HorizontalDivider()
            Text(previous.plan.goal, style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(previous.statusText()) + " · " +
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(previous.updatedAt)),
                style = MaterialTheme.typography.bodySmall,
            )
            previous.plan.artifact?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            AttemptHistory(previous)
        }
    }
}

@Composable
internal fun TaskEditor(task: AgentTask?, busy: Boolean, onDismiss: () -> Unit, onSave: (TaskDraft) -> Unit) {
    val plan = task?.plan
    val locked = plan?.steps?.any { it.acceptedRun != null } == true
    val initial = stringResource(R.string.agent_task_template)
    var goal by rememberSaveable { mutableStateOf(plan?.goal.orEmpty()) }
    var criteria by rememberSaveable { mutableStateOf(plan?.criteria.orEmpty()) }
    var pending by rememberSaveable {
        mutableStateOf(plan?.steps?.filter { it.acceptedRun == null }?.joinToString("\n") { it.text } ?: initial)
    }
    var artifact by rememberSaveable { mutableStateOf(plan?.artifact.orEmpty()) }
    var limit by rememberSaveable { mutableStateOf((plan?.toolLimit ?: 12).toString()) }
    var auto by rememberSaveable { mutableStateOf(plan?.autonomous == true) }
    val initialPolicy = plan?.policy ?: TaskPolicy()
    var attempts by rememberSaveable { mutableStateOf(initialPolicy.attemptLimit.toString()) }
    var calls by rememberSaveable { mutableStateOf(initialPolicy.callLimit.toString()) }
    var minutes by rememberSaveable { mutableStateOf(initialPolicy.minutes.toString()) }
    val policy = if (auto) TaskPolicy(attempts.toIntOrNull() ?: 0, calls.toIntOrNull() ?: 0, minutes.toIntOrNull() ?: 0)
        else plan?.policy?.copy(autonomous = false)
    val draft = TaskDraft(goal, criteria, pending, artifact, limit.toIntOrNull() ?: 0, policy)
    Text(stringResource(R.string.agent_task_limits), style = MaterialTheme.typography.bodySmall)
    KiyoriOutlinedTextField(goal, { if (it.length <= 1200) goal = it }, Modifier.fillMaxWidth(), enabled = !busy && !locked,
        label = { Text(stringResource(R.string.agent_task_goal)) }, maxLines = 4)
    KiyoriOutlinedTextField(criteria, { if (it.length <= 800) criteria = it }, Modifier.fillMaxWidth(), enabled = !busy && !locked,
        label = { Text(stringResource(R.string.agent_task_criteria)) }, maxLines = 4)
    KiyoriOutlinedTextField(pending, { if (it.length <= 2400) pending = it }, Modifier.fillMaxWidth(), enabled = !busy,
        label = { Text(stringResource(R.string.agent_task_plan)) }, minLines = 3, maxLines = 10)
    var perStep by rememberSaveable { mutableStateOf(false) }
    TextButton({ perStep = !perStep }, enabled = !busy) { Text(stringResource(R.string.agent_step_edit)) }
    if (perStep) {
        // 多行输入和逐项编辑共享 pending。保留空行，避免编辑一个步骤时改动其他步骤。
        val lines = pending.lines()
        val indices = lines.indices.take(12)
        indices.forEachIndexed { position, index ->
            val label = stringResource(R.string.agent_step_label, position + 1)
            KiyoriOutlinedTextField(lines[index], { value ->
                if ('\n' !in value && '\r' !in value && value.length <= 400 &&
                    pending.length - lines[index].length + value.length <= 2400) {
                    pending = lines.toMutableList().apply { this[index] = value }.joinToString("\n")
                }
            }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text(label) }, maxLines = 3)
            FlowRow {
                for (delta in listOf(-1, 1)) {
                    val target = indices.getOrNull(position + delta)
                    TextButton(onClick = {
                        if (target != null) {
                            pending = lines.toMutableList().apply {
                                java.util.Collections.swap(this, index, target)
                            }.joinToString("\n")
                        }
                    }, enabled = !busy && target != null) {
                        Text(stringResource(if (delta < 0) R.string.move_up else R.string.move_down) + " · " + label)
                    }
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!auto, { auto = false }, label = { Text(stringResource(R.string.agent_mode_manual)) }, enabled = !busy)
        if (plan?.policy?.autonomous != false) FilterChip(auto, { auto = true },
            label = { Text(stringResource(R.string.agent_mode_auto)) }, enabled = !busy)
    }
    if (auto) {
        Text(stringResource(R.string.agent_auto_rules), style = MaterialTheme.typography.bodyMedium)
        draft.lines.take(12).forEachIndexed { i, line ->
            val check = CalculationCheck.parse(line) != null && (i < draft.lines.lastIndex || artifact.isBlank())
            Text("${i + 1}. $line · " + stringResource(if (check) R.string.agent_auto_candidate else R.string.agent_auto_review),
                style = MaterialTheme.typography.bodySmall)
        }
        val editable = !busy && plan?.policy == null
        LimitInput(attempts, R.string.agent_auto_attempts, editable) { attempts = it }
        LimitInput(calls, R.string.agent_auto_calls, editable) { calls = it }
        LimitInput(minutes, R.string.agent_auto_minutes, editable) { minutes = it }
        Text(stringResource(R.string.agent_auto_usage), style = MaterialTheme.typography.bodySmall)
    } else {
        if (plan?.autonomous == true) Text(stringResource(R.string.agent_auto_manual_lock))
        LimitInput(limit, R.string.agent_task_budget, !busy) { limit = it }
    }
    KiyoriOutlinedTextField(artifact, { if (it.length <= 240) artifact = it }, Modifier.fillMaxWidth(), enabled = !busy && !locked,
        label = { Text(stringResource(R.string.agent_task_artifact)) }, singleLine = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onSave(draft) }, enabled = !busy && draft.valid) { Text(stringResource(R.string.save)) }
        TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun LimitInput(value: String, label: Int, enabled: Boolean, onChange: (String) -> Unit) {
    KiyoriOutlinedTextField(value, { if (it.length <= 2 && it.all(Char::isDigit)) onChange(it) },
        Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        label = { Text(stringResource(label)) })
}

private fun TaskVerification.label() = when (this) {
    TaskVerification.VERIFIED -> R.string.agent_auto_pass
    TaskVerification.MANUAL -> R.string.agent_auto_review
    TaskVerification.FAILED -> R.string.agent_auto_fail
    TaskVerification.INSUFFICIENT -> R.string.agent_auto_missing
}

@Composable
internal fun AttemptHistory(task: AgentTask) {
    val attempts = task.plan.attempts
    if (attempts.isEmpty()) return
    var expanded by rememberSaveable(task.id) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) { Text(stringResource(R.string.agent_auto_history, attempts.size)) }
    if (!expanded) return
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Text(if (attempts.all { it.reportedInput != null && it.reportedOutput != null })
        stringResource(R.string.agent_auto_totals, attempts.sumOf { checkNotNull(it.reportedInput) },
            attempts.sumOf { checkNotNull(it.reportedOutput) })
    else stringResource(R.string.agent_auto_usage_unknown), style = MaterialTheme.typography.labelMedium)
    attempts.asReversed().forEach { attempt ->
        key(attempt.id) {
            val accepted = when (attempt.acceptance) {
                TaskAcceptance.HOST_V1 -> R.string.agent_auto_pass
                TaskAcceptance.USER -> R.string.agent_auto_user
                null -> attempt.verification?.label()
            }
            Text(listOfNotNull(format.format(Date(attempt.startedAt)), "v${attempt.planVersion}",
                attempt.stepId.take(8), attempt.submissionId?.take(8), attempt.timestamp?.toString(),
                stringResource(attemptResult(attempt.outcome)), accepted?.let { stringResource(it) },
                attempt.acceptedAt?.let { format.format(Date(it)) }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall)
            Text(if (attempt.reportedInput != null && attempt.reportedOutput != null)
                stringResource(R.string.agent_task_reported, attempt.reportedInput, attempt.reportedOutput)
            else stringResource(R.string.agent_task_usage_missing), style = MaterialTheme.typography.labelSmall)
            if (task.phase != TaskPhase.REVIEW || attempt.id != attempts.last().id) {
                attempt.advice?.let { ReviewReceipt(it, false) }
            }
        }
    }
}

@Composable
private fun ReviewReceipt(advice: com.kiyori.data.agent.TaskAdvice, active: Boolean) {
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.agent_review_title), style = MaterialTheme.typography.titleSmall)
            Text(listOfNotNull(format.format(Date(advice.startedAt)), advice.endedAt?.let { format.format(Date(it)) },
                advice.scopeId?.removePrefix("subtask_")?.take(8)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall)
            Text(stringResource(when (advice.reason) {
                "MODEL_FINISHED" -> R.string.agent_review_done
                "CANCELLED" -> R.string.agent_review_stopped
                "TIMEOUT" -> R.string.agent_review_timeout
                null -> if (active) R.string.agent_review_live else R.string.agent_review_unknown
                else -> R.string.agent_review_failed
            }))
            advice.text?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

internal fun AgentTask.statusText() = when (phase) {
    TaskPhase.READY -> R.string.agent_task_ready
    TaskPhase.RUNNING -> R.string.agent_task_running
    TaskPhase.STOPPING -> R.string.agent_task_stopping
    TaskPhase.PAUSED -> R.string.agent_task_paused
    TaskPhase.REVIEW -> R.string.agent_task_review
    TaskPhase.COMPLETED -> R.string.agent_task_done
    TaskPhase.CANCELLED -> R.string.agent_task_cancelled
    TaskPhase.UNKNOWN -> R.string.agent_task_unknown
    TaskPhase.BLOCKED -> attemptResult(plan.attempts.lastOrNull()?.outcome)
}

private fun attemptResult(outcome: String?) = when (outcome) {
    null -> R.string.agent_task_running
    "BUSY" -> R.string.agent_auto_busy
    "COMPLETED" -> R.string.agent_auto_finished
    "USER" -> R.string.agent_task_paused
    "CANCELLED" -> R.string.agent_task_cancelled
    "FAILED" -> R.string.operation_failed
    "INTERRUPTED", "UNVERIFIED" -> R.string.agent_task_unknown
    "PERMISSION" -> R.string.agent_task_denied
    "BUDGET" -> R.string.agent_task_budget_stop
    "CONTEXT" -> R.string.agent_task_context_stop
    "TOOL_ERROR" -> R.string.agent_task_tool_error
    "UNSUPPORTED" -> R.string.agent_task_unsupported
    "TIMEOUT" -> R.string.agent_auto_time
    "CHANGED" -> R.string.agent_auto_changed
    "SCOPE" -> R.string.agent_auto_scope
    else -> R.string.agent_task_blocked
}
