package com.kiyori.feature.chat.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.ArtifactUnavailable
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskPhase
import com.kiyori.data.agent.TaskAcceptance
import com.kiyori.data.agent.hasDelivery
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
    val source by key(controller, chatId, refresh) {
        remember { controller.repository.conversation(chatId).catch {
            AgentTaskController.reportFailure("conversation", it)
            loadFailure = true
        } }.collectAsState(initial = null)
    }
    val tasks by key(controller, chatId, focus?.id, focus?.projectId, refresh) { remember {
        val records = if (focus == null) controller.observe(chatId) else
            controller.repository.detail(focus.id, chatId, focus.projectId).map { listOfNotNull(it) }
        records.catch {
            AgentTaskController.reportFailure("load", it)
            loadFailure = true
        }
    }.collectAsState(initial = null) }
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
    val member by remember(controller, chatId, refresh) {
        controller.repository.projects.membership(chatId).catch {
            AgentTaskController.reportFailure("membership", it)
            loadFailure = true
        }
    }.collectAsState(initial = null)
    if (showProjects && createChat != null && switchChat != null) {
        EmbeddedProjects(chatId, controller, systemBackEnabled, createChat, switchChat, onConversation) {
            showProjects = false
        }
        return
    }
    var editing by rememberSaveable(task?.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var rejecting by remember(task?.id, task?.revision) { mutableStateOf(false) }
    var confirm by remember(task?.id, task?.revision) { mutableStateOf<TaskPhase?>(null) }
    var authorize by remember(task?.id, task?.revision) { mutableStateOf(false) }
    var delegate by remember(task?.id, task?.revision) { mutableStateOf(false) }
    val activeReview by controller.reviewing.collectAsState()
    var reopen by remember(task?.id, task?.revision) { mutableStateOf<String?>(null) }
    var review by remember(task?.id, task?.revision) { mutableStateOf<com.kiyori.data.agent.TaskReview?>(null) }
    var proposed by remember(task?.id, task?.revision) { mutableStateOf<com.kiyori.data.agent.PlanSuggestion?>(null) }
    var reviewRetry by remember { mutableIntStateOf(0) }
    LaunchedEffect(task?.id, task?.revision, reviewRetry) {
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
                rejecting = false
                authorize = false
                delegate = false
                reopen = null
            }
        }
    }
    if (editing && systemBackEnabled) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = {}, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 640.dp).fillMaxWidth()) {
                    TaskEditor(task, busy, { editing = false; error = 0 }, error = error, owner = listOfNotNull(member?.title, source?.title, source?.workspace).joinToString(" · ")) { draft ->
                        perform {
                            if (task == null) controller.repository.create(chatId, draft)
                            else controller.repository.revise(task, draft)
                        }
                    }
                }
            }
        }
    }
    Column(
        Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 760.dp).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
        if (createChat != null && switchChat != null) {
            OutlinedButton(onClick = { showProjects = true }, enabled = !busy) {
                Text(listOfNotNull(
                    stringResource(R.string.agent_project_section), member?.title,
                    if (member?.archived == true) stringResource(R.string.agent_project_archived) else null,
                ).joinToString(" · "))
            }
        }
        val displayed = task ?: list.singleOrNull()?.takeIf { focus != null }
        val session by controller.locationSession.collectAsState()
        val locating = session != null && session == displayed?.plan?.attempts?.lastOrNull()?.sessionId
        if (displayed != null) TaskIdentity(displayed, source, locating)
        if (focus != null) {
            if (!focus.current && task != null) WorkspaceMeta(stringResource(R.string.agent_center_select))
            val go: () -> Unit = {
                perform {
                    if (focus.current || switchChat?.invoke(chatId) == true) onConversation()
                    else error = R.string.chat_selection_failed
                }
            }
            if (focus.current) TextButton(go, enabled = !busy) { Text(stringResource(R.string.agent_center_open_chat)) }
            else Button(go, enabled = !busy) { Text(stringResource(R.string.agent_center_open_chat)) }
        }
        if (task == null && focus != null) {
            val closed = list.single()
            WorkspaceMeta(stringResource(R.string.agent_updated, workspaceTime(closed.updatedAt)))
            if (closed.plan.comparison != null && closed.phase == TaskPhase.COMPLETED) {
                ComparisonAction(closed, controller, true, "", null)
            }
            ExecutionPlan(closed, controller.repository, false)
            if (closed.hasDelivery && closed.projectId != null) {
                WorkspaceHeading(stringResource(if (closed.plan.comparison == null) R.string.agent_deliveries else R.string.agent_report_records))
                DeliveryActions(closed, controller.repository, com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory.current)
            }
            TaskSettings(closed, null)
            AttemptHistory(closed)
        } else if (task == null && member?.archived == true) {
            Text(stringResource(R.string.agent_project_archived))
        } else if (task == null) {
            com.kiyori.ui.components.KiyoriStateMessage(stringResource(R.string.agent_empty_tasks),
                stringResource(R.string.agent_task_intro), action = {
                    Button(onClick = { error = 0; editing = true }) { Text(stringResource(R.string.agent_task_new)) }
                })
        } else {
            val plan = task.plan
            val run = plan.attempts.lastOrNull()
            val reviewing = activeReview == task.id
            val progress = controller.progress(task)?.collectAsState()?.value
            CurrentStep(task) {
                if (progress?.checkingPermission == true) Text(stringResource(R.string.agent_task_permission))
                if (task.running) {
                    if (task.phase == TaskPhase.RUNNING) {
                        Button(onClick = { perform { controller.stop(task, false) } }, enabled = !busy) {
                            Text(stringResource(R.string.pause))
                        }
                    }
                    WorkspaceMeta(stringResource(R.string.agent_task_usage, plan.planVersion,
                        progress?.calls ?: run?.calls ?: 0, run?.authorizedCalls(plan) ?: plan.runLimit))
                }
                if (!task.running) {
                    if (locating) {
                        WorkspaceMeta(stringResource(R.string.agent_locating))
                        Button(onClick = { perform { controller.stop(task, false) } }, enabled = !busy) {
                            Text(stringResource(R.string.pause))
                        }
                    } else if (plan.comparison != null) {
                        if (task.needsReconciliation && task.phase != TaskPhase.REVIEW) {
                            WorkspaceMeta(stringResource(R.string.agent_task_resume_hint))
                            KiyoriOutlinedTextField(note, { if (it.length <= 500) note = it }, Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.agent_task_handoff)) }, enabled = !busy)
                        }
                        ComparisonAction(task, controller, !busy && focus?.current != false, note, review?.reply)
                        if (task.phase == TaskPhase.REVIEW) {
                            TextButton({ rejecting = true }, enabled = !busy && focus?.current != false) {
                                Text(stringResource(R.string.agent_reject))
                            }
                        }
                    } else if (task.phase == TaskPhase.REVIEW) {
                        if (review == null && error == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (review == null && error != 0) TextButton({ error = 0; reviewRetry++ }) {
                            Text(stringResource(R.string.refresh))
                        }
                        review?.let {
                            WorkspaceHeading(stringResource(R.string.agent_reply))
                            androidx.compose.foundation.text.selection.SelectionContainer { AuditPagedText(it.reply) }
                        }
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
                                            onClick = { proposed = suggestion; confirm = TaskPhase.REVIEW }, enabled = !busy && !reviewing && focus?.current != false,
                                        ) { Text(stringResource(R.string.agent_task_adopt)) }
                                    }
                                }
                            }
                        }
                        Text(stringResource(R.string.agent_task_review_hint))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { proposed = null; confirm = TaskPhase.REVIEW },
                                enabled = !busy && !reviewing && review != null && focus?.current != false) {
                                Text(stringResource(R.string.agent_task_accept))
                            }
                            TextButton({ rejecting = true }, enabled = !busy && !reviewing && focus?.current != false) {
                                Text(stringResource(R.string.agent_reject))
                            }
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
                    if (!task.running && plan.comparison == null) {
                        TextButton(onClick = { error = 0; editing = true }, enabled = !busy && !reviewing) { Text(stringResource(R.string.edit)) }
                    }
                    TextButton(onClick = { confirm = TaskPhase.CANCELLED }, enabled = !busy && !plan.cancelRequested) {
                        Text(stringResource(R.string.agent_task_cancel))
                    }
                }
            }
            ExecutionPlan(task, controller.repository, !busy && !reviewing && focus?.current != false) { reopen = it }
            TaskSettings(task, progress?.calls)
            AttemptHistory(task)
            if (rejecting && systemBackEnabled) KiyoriConfirmDialog(
                title = stringResource(R.string.agent_reject), message = stringResource(R.string.agent_reject_hint),
                busy = busy, onDismiss = { rejecting = false },
                onConfirm = { perform { controller.repository.reject(task) } },
            )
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
                    message = stringResource(if (plan.comparison != null) R.string.agent_relocate_hint else R.string.agent_task_reopen_hint),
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
        if (focus == null && list.any { it.terminal }) {
            WorkspaceHeading(stringResource(R.string.agent_queue_history))
            list.filter { it.terminal }.forEach { previous ->
                key(previous.id) {
                    var show by rememberSaveable { mutableStateOf(false) }
                    WorkspaceTaskRow(previous, source?.title.orEmpty()) { show = !show }
                    if (show) {
                        if (previous.plan.comparison != null && previous.phase == TaskPhase.COMPLETED) {
                            ComparisonAction(previous, controller, true, "", null)
                        }
                        ExecutionPlan(previous, controller.repository, false)
                        TaskSettings(previous, null)
                        AttemptHistory(previous)
                        if (previous.hasDelivery && previous.projectId != null) {
                            DeliveryActions(previous, controller.repository, com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory.current)
                        }
                    }
                }
            }
        }
    }
}

private fun TaskVerification.label() = when (this) {
    TaskVerification.VERIFIED -> R.string.agent_auto_pass
    TaskVerification.MANUAL -> R.string.agent_auto_review
    TaskVerification.FAILED -> R.string.agent_auto_fail
    TaskVerification.INSUFFICIENT -> R.string.agent_auto_missing
}

/** 两个嵌入入口都以任务 ID 打开只读详情，切换会话仍须用户另行选择。 */
@Composable
internal fun EmbeddedProjects(
    chatId: String?, controller: AgentTaskController, systemBackEnabled: Boolean,
    createChat: suspend (com.kiyori.data.agent.ProjectChatRequest) -> String,
    switchChat: suspend (String) -> Boolean, onConversation: () -> Unit, close: () -> Unit,
) {
    var projectTask by rememberSaveable(
        chatId,
        stateSaver = androidx.compose.runtime.saveable.listSaver(save = { it.orEmpty() }, restore = { it.ifEmpty { null } }),
    ) { mutableStateOf<List<String>?>(null) }
    val projectState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val target = projectTask
    if (target == null) projectState.SaveableStateProvider("project") {
        AgentProjectPanel(
            chatId, controller.repository, systemBackEnabled,
            createChat, switchChat, onConversation, onBack = close, controller = controller,
            openTask = { projectTask = listOf(it.id, it.chatId, it.projectId.orEmpty()) },
        )
    } else {
        BackHandler(enabled = systemBackEnabled) { projectTask = null }
        AgentTaskPanel(target[1], controller, onConversation, systemBackEnabled, switchChat = switchChat,
            focus = TaskFocus(target[0], target[2].ifEmpty { null }, target[1] == chatId))
    }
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
                TaskAcceptance.LOCATION_V1 -> R.string.agent_located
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
            attempt.evidence?.let { evidence ->
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text((evidence.executions + evidence.operations).joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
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
