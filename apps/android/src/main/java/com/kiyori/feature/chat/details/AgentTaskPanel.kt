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
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

@Composable
internal fun AgentTaskPanel(
    chatId: String?,
    controller: AgentTaskController,
    onConversation: () -> Unit,
    systemBackEnabled: Boolean,
    createChat: (suspend (com.kiyori.data.agent.AgentProject) -> String)? = null,
    switchChat: (suspend (String) -> Boolean)? = null,
) {
    if (chatId == null) {
        Text(stringResource(R.string.chat_no_active_conversation), Modifier.padding(16.dp))
        return
    }
    var refresh by remember { mutableIntStateOf(0) }
    var loadFailure by remember { mutableStateOf(false) }
    val tasks by remember(chatId, refresh) {
        controller.observe(chatId).catch {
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
    var showProjects by rememberSaveable(chatId) { mutableStateOf(false) }
    val member by remember(chatId, refresh) {
        controller.repository.projects.membership(chatId).catch {
            AgentTaskController.reportFailure("membership", it)
            loadFailure = true
        }
    }.collectAsState(initial = null)
    if (showProjects && createChat != null && switchChat != null) {
        AgentProjectPanel(
            chatId, controller.repository, systemBackEnabled,
            createChat, switchChat, onConversation, onBack = { showProjects = false },
        )
        return
    }
    var editing by rememberSaveable(task?.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var confirm by remember(task?.id, task?.revision) { mutableStateOf<TaskPhase?>(null) }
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
                    is TaskConflict -> R.string.agent_task_conflict
                    is IllegalArgumentException -> R.string.agent_task_limits
                    else -> R.string.agent_task_error
                }
            } finally {
                busy = false
                confirm = null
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
        if (task == null && member?.archived == true) {
            Text(stringResource(R.string.agent_project_archived))
        } else if (task == null) {
            Text(stringResource(R.string.agent_task_intro), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { error = 0; editing = true }) { Text(stringResource(R.string.agent_task_new)) }
        } else {
            val plan = task.plan
            val run = plan.attempts.lastOrNull()
            val progress = controller.progress(task)?.collectAsState()?.value
            Text(plan.goal, style = MaterialTheme.typography.titleLarge)
            Text(plan.criteria, style = MaterialTheme.typography.bodyMedium)
            plan.attempts.lastOrNull { it.acceptedChangeReason != null }?.acceptedChangeReason?.let {
                Text(stringResource(R.string.agent_task_revision_reason, it), style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(task.statusText()), color = MaterialTheme.colorScheme.primary)
            if (plan.workspace != null) Text(
                listOfNotNull(plan.environment, plan.workspace, plan.artifact).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                stringResource(R.string.agent_task_usage, plan.planVersion, progress?.calls ?: run?.calls ?: 0, plan.toolLimit),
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
                if (step.acceptedRun != null && !task.running && plan.attempts.size < 64) {
                    val receipt = plan.attempts.firstOrNull { it.id == step.acceptedRun }
                    TextButton(onClick = { reopen = step.id }, enabled = !busy) {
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
                    review?.let { evidence ->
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
                                        onClick = { proposed = suggestion; confirm = TaskPhase.REVIEW }, enabled = !busy,
                                    ) { Text(stringResource(R.string.agent_task_adopt)) }
                                }
                            }
                        }
                    }
                    Text(stringResource(R.string.agent_task_review_hint))
                    Button(onClick = { proposed = null; confirm = TaskPhase.REVIEW }, enabled = !busy) {
                        Text(stringResource(R.string.agent_task_accept))
                    }
                } else if (plan.attempts.size >= 64) {
                    Text(stringResource(R.string.agent_task_exhausted), color = MaterialTheme.colorScheme.error)
                } else {
                    if (task.needsReconciliation) {
                        Text(stringResource(R.string.agent_task_resume_hint))
                        KiyoriOutlinedTextField(
                            note, { if (it.length <= 500) note = it }, Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.agent_task_handoff)) }, enabled = !busy,
                        )
                    }
                    Button(
                        onClick = { perform { controller.start(task, note) } },
                        enabled = !busy && (!task.needsReconciliation || note.isNotBlank()),
                    ) { Text(stringResource(R.string.agent_task_run)) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onConversation) { Text(stringResource(R.string.conversation_audit_tab_conversation)) }
                if (!task.running) {
                    TextButton(onClick = { error = 0; editing = true }, enabled = !busy) { Text(stringResource(R.string.edit)) }
                } else if (task.phase == TaskPhase.RUNNING) {
                    TextButton(onClick = { perform { controller.stop(task, false) } }, enabled = !busy) {
                        Text(stringResource(R.string.pause))
                    }
                }
                TextButton(onClick = { confirm = TaskPhase.CANCELLED }, enabled = !busy && !plan.cancelRequested) {
                    Text(stringResource(R.string.agent_task_cancel))
                }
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
                        change != null -> plan.criteria + "\n\n" + stringResource(R.string.agent_task_adopt_hint)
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
        }
    }
}

@Composable
private fun TaskEditor(task: AgentTask?, busy: Boolean, onDismiss: () -> Unit, onSave: (TaskDraft) -> Unit) {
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
    val draft = TaskDraft(goal, criteria, pending, artifact, limit.toIntOrNull() ?: 0)
    Text(stringResource(R.string.agent_task_limits), style = MaterialTheme.typography.bodySmall)
    KiyoriOutlinedTextField(goal, { if (it.length <= 1200) goal = it }, Modifier.fillMaxWidth(), enabled = !busy && !locked,
        label = { Text(stringResource(R.string.agent_task_goal)) }, maxLines = 4)
    KiyoriOutlinedTextField(criteria, { if (it.length <= 800) criteria = it }, Modifier.fillMaxWidth(), enabled = !busy && !locked,
        label = { Text(stringResource(R.string.agent_task_criteria)) }, maxLines = 4)
    KiyoriOutlinedTextField(pending, { if (it.length <= 2400) pending = it }, Modifier.fillMaxWidth(), enabled = !busy,
        label = { Text(stringResource(R.string.agent_task_plan)) }, minLines = 3, maxLines = 10)
    KiyoriOutlinedTextField(artifact, { if (it.length <= 240) artifact = it }, Modifier.fillMaxWidth(), enabled = !busy && !locked,
        label = { Text(stringResource(R.string.agent_task_artifact)) }, singleLine = true)
    KiyoriOutlinedTextField(limit, { if (it.length <= 2) limit = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        label = { Text(stringResource(R.string.agent_task_budget)) })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onSave(draft) }, enabled = !busy && draft.valid) { Text(stringResource(R.string.save)) }
        TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) }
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
    TaskPhase.BLOCKED -> when (plan.attempts.lastOrNull()?.outcome) {
        "PERMISSION" -> R.string.agent_task_denied
        "BUDGET" -> R.string.agent_task_budget_stop
        "CONTEXT" -> R.string.agent_task_context_stop
        "TOOL_ERROR" -> R.string.agent_task_tool_error
        "UNSUPPORTED" -> R.string.agent_task_unsupported
        else -> R.string.agent_task_blocked
    }
}
