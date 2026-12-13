package com.kiyori.feature.chat.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.ArtifactUnavailable
import com.kiyori.data.agent.PlanSuggestion
import com.kiyori.data.agent.ProjectChatRequest
import com.kiyori.data.agent.TaskAcceptance
import com.kiyori.data.agent.TaskAdvice
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskPhase
import com.kiyori.data.agent.TaskReview
import com.kiyori.data.agent.TaskVerification
import com.kiyori.data.agent.WorkspaceConversation
import com.kiyori.data.agent.hasDelivery
import com.kiyori.data.agent.matchesBinding
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.platform.services.core.TaskToolUnavailable
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriStateMessage
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal fun WorkspaceConversation.taskUnavailableReason(): Int? =
    when {
        projectArchived == true -> R.string.agent_project_archived
        groupChat -> R.string.agent_task_unsupported
        else -> null
    }

internal data class TaskFocus(val id: String, val projectId: String?, val current: Boolean)

private sealed interface TaskConfirmation {
    data object Reject : TaskConfirmation
    data object Authorize : TaskConfirmation
    data object Delegate : TaskConfirmation
    data object Cancel : TaskConfirmation
    data class Reopen(val stepId: String) : TaskConfirmation
    data class Accept(val suggestion: PlanSuggestion? = null) : TaskConfirmation
}

@Composable
internal fun AgentTaskPanel(
    chatId: String?,
    controller: AgentTaskController,
    onConversation: () -> Unit,
    systemBackEnabled: Boolean,
    switchChat: (suspend (String) -> Boolean)? = null,
    focus: TaskFocus? = null,
    onShowProject: ((String?) -> Unit)? = null,
    startCreation: Boolean = false,
    creationHandled: () -> Unit = {},
) {
    val surfaces = kiyoriSurfaceColors()
    if (chatId == null) {
        Box(Modifier.fillMaxSize().background(surfaces.groupedPage).padding(16.dp)) {
            KiyoriStateMessage(stringResource(R.string.chat_no_active_conversation), icon = Icons.Outlined.Checklist)
        }
        return
    }
    var refresh by remember { mutableIntStateOf(0) }
    var loadFailure by remember { mutableStateOf(false) }
    // 一次会话投影包含角色、工作区和项目版本，避免两条订阅短时拼出错误的任务归属。
    val snapshot by key(controller, chatId, focus?.id, focus?.projectId, refresh) {
        remember {
            val records =
                if (focus == null) controller.observe(chatId)
                else controller.repository.detail(focus.id, chatId, focus.projectId).map { listOfNotNull(it) }
            combine(controller.repository.conversation(chatId), records) { chat, list -> chat to list }.catch {
                AgentTaskController.reportFailure("task panel", it)
                loadFailure = true
            }
        }.collectAsState(initial = null)
    }
    val chat = snapshot?.first
    val list = snapshot?.second
    if (loadFailure || (focus != null && list?.isEmpty() == true) || (snapshot != null && chat == null)) {
        Box(Modifier.fillMaxSize().background(surfaces.groupedPage).padding(16.dp).verticalScroll(rememberScrollState())) {
            WorkspaceProblem(stringResource(if (loadFailure) R.string.agent_task_error else R.string.agent_task_conflict)) {
                loadFailure = false
                refresh++
            }
        }
        return
    }
    if (list == null || chat == null) {
        Box(Modifier.fillMaxSize().background(surfaces.groupedPage)) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        return
    }
    val source = chat.destination
    val unavailable = chat.taskUnavailableReason()
    val task = list.firstOrNull { !it.terminal }
    val bindingChanged = task != null && (unavailable != null || !task.matchesBinding(source))
    var editing by rememberSaveable(task?.id) { mutableStateOf(false) }
    LaunchedEffect(startCreation, task?.id, unavailable) {
        if (startCreation) {
            if (focus == null && task == null && unavailable == null) editing = true
            creationHandled()
        }
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    // 同时只能确认一个动作。切走所属对话或绑定失效都要撤销旧确认，切回时也不能自动恢复。
    var confirmation by remember(task?.id, task?.revision, bindingChanged, focus?.current) {
        mutableStateOf<TaskConfirmation?>(null)
    }
    val activeReview by controller.reviewing.collectAsState()
    var review by remember(task?.id, task?.revision, bindingChanged) { mutableStateOf<TaskReview?>(null) }
    var reviewError by remember(task?.id, task?.revision, bindingChanged) { mutableIntStateOf(0) }
    var reviewRetry by remember { mutableIntStateOf(0) }
    LaunchedEffect(task?.id, task?.revision, bindingChanged, reviewRetry) {
        if (task?.phase == TaskPhase.REVIEW && !bindingChanged) {
            try {
                review = controller.repository.review(task)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AgentTaskController.reportFailure("review", failure)
                reviewError = if (failure is TaskConflict) R.string.agent_task_conflict else R.string.agent_task_error
            }
        }
    }
    @Composable
    fun reviewPending() {
        if (reviewError == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
        else WorkspaceProblem(stringResource(reviewError)) {
            reviewError = 0
            reviewRetry++
        }
    }
    @Composable
    fun replyPreview(evidence: TaskReview) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.control,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.agent_reply),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    WorkspaceCopyButton(
                        textToCopy = evidence.reply,
                        contentDescription = stringResource(R.string.copy),
                    )
                }
                SelectionContainer { AuditPagedText(evidence.reply, prose = true) }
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
                error =
                    when (failure) {
                        is ArtifactUnavailable -> R.string.agent_task_missing
                        is TaskToolUnavailable -> R.string.agent_auto_unavailable
                        is TaskConflict -> R.string.agent_task_conflict
                        is IllegalArgumentException -> R.string.agent_task_limits
                        else -> R.string.agent_task_error
                    }
            } finally {
                busy = false
                confirmation = null
            }
        }
    }
    if (editing && systemBackEnabled && focus?.current != false) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = surfaces.groupedPage) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .imePadding()
                        .wrapContentWidth()
                        .widthIn(max = 680.dp)
                        .fillMaxWidth(),
                ) {
                    // 归属在打开编辑器时固定下来。即使保存前一瞬间又有变化，事务也会校验同一份快照。
                    val original = rememberSaveable { source }
                    TaskEditor(
                        task = task,
                        busy = busy,
                        onDismiss = {
                            editing = false
                            error = 0
                        },
                        error = error,
                        owner = original,
                        destinationChanged = original != source || unavailable != null || bindingChanged,
                    ) { draft ->
                        perform {
                            if (task == null) controller.repository.create(chatId, draft, original)
                            else controller.repository.revise(task, draft)
                        }
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(surfaces.groupedPage)) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .wrapContentWidth()
                    .widthIn(max = 780.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (error != 0) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp))
                        Text(stringResource(error), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (onShowProject != null) {
                WorkspaceRow(
                    title =
                        listOfNotNull(
                            stringResource(R.string.agent_project_section),
                            source.projectTitle,
                            if (chat.projectArchived == true) stringResource(R.string.agent_project_archived) else null,
                        ).joinToString(" · "),
                    icon = Icons.Outlined.FolderOpen,
                    updated = null,
                    onClick = if (busy) null else ({ onShowProject(source.projectId) }),
                    tone = KiyoriSemanticTone.BLUE,
                ) {
                    WorkspaceMeta(
                        source.workspace?.let { listOfNotNull(source.workspaceEnv, it).joinToString(" · ") }
                            ?: stringResource(R.string.agent_no_workspace),
                    )
                }
            }
            val displayed = task ?: list.singleOrNull()?.takeIf { focus != null }
            val session by controller.locationSession.collectAsState()
            val locating = session != null && session == displayed?.plan?.attempts?.lastOrNull()?.sessionId
            if (displayed != null) TaskIdentity(displayed, source, locating)
            if (bindingChanged) {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.agent_task_binding_changed),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text =
                                listOfNotNull(
                                    task.plan.environment,
                                    task.plan.workspace ?: stringResource(R.string.agent_no_workspace),
                                ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (focus != null) {
                WorkspaceSectionCard {
                    if (!focus.current && task != null) {
                        WorkspaceMeta(stringResource(R.string.agent_center_select))
                    }
                    val go: () -> Unit = {
                        perform {
                            if (focus.current || switchChat?.invoke(chatId) == true) onConversation()
                            else error = R.string.chat_selection_failed
                        }
                    }
                    if (focus.current) {
                        FilledTonalButton(go, enabled = !busy) { Text(stringResource(R.string.agent_center_open_chat)) }
                    } else {
                        Button(go, enabled = !busy) { Text(stringResource(R.string.agent_center_open_chat)) }
                    }
                }
            }
            // 切到别的会话前只读计划与证据。隔离整组操作，避免单独禁用执行按钮却仍能修改或取消。
            if (focus?.current == false && task != null) {
                if (task.phase == TaskPhase.REVIEW && !bindingChanged) {
                    CurrentStep(task) {
                        val evidence = review
                        if (evidence == null) reviewPending() else replyPreview(evidence)
                    }
                }
                ExecutionPlan(task, controller.repository, false)
                TaskSettings(task, null)
                AttemptHistory(task)
            } else if (task == null && focus != null) {
                val closed = list.single()
                WorkspaceMeta(stringResource(R.string.agent_updated, workspaceTime(closed.updatedAt)))
                if (closed.plan.comparison != null && closed.phase == TaskPhase.COMPLETED) {
                    WorkspaceSectionCard {
                        ComparisonAction(closed, controller, !busy, "", null)
                    }
                }
                ExecutionPlan(closed, controller.repository, false)
                if (closed.hasDelivery && closed.projectId != null) {
                    WorkspaceSectionCard {
                        WorkspaceHeading(
                            stringResource(
                                if (closed.plan.comparison == null) R.string.agent_deliveries
                                else R.string.agent_report_records,
                            ),
                        )
                        DeliveryActions(closed, controller.repository, LocalOpenProjectDirectory.current)
                    }
                }
                TaskSettings(closed, null)
                AttemptHistory(closed)
            } else if (task == null && unavailable != null) {
                WorkspaceSectionCard {
                    WorkspaceMeta(stringResource(unavailable))
                }
            } else if (task == null) {
                WorkspaceSectionCard {
                    KiyoriStateMessage(
                        title = stringResource(R.string.agent_empty_tasks),
                        description = stringResource(R.string.agent_task_intro),
                        icon = Icons.Outlined.Checklist,
                        action = {
                            Button(onClick = {
                                error = 0
                                editing = true
                            }) {
                                Text(stringResource(R.string.agent_task_new))
                            }
                        },
                    )
                }
            } else {
                val plan = task.plan
                val run = plan.attempts.lastOrNull()
                val reviewing = activeReview == task.id
                val progress = controller.progress(task)?.collectAsState()?.value
                CurrentStep(task) {
                    if (progress?.checkingPermission == true) {
                        Text(
                            text = stringResource(R.string.agent_task_permission),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (task.running) {
                        if (task.phase == TaskPhase.RUNNING) {
                            FilledTonalButton(
                                onClick = { perform { controller.stop(task, false) } },
                                enabled = !busy,
                            ) {
                                Icon(Icons.Outlined.Pause, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.pause))
                            }
                        }
                        WorkspaceMeta(
                            stringResource(
                                R.string.agent_task_usage,
                                plan.planVersion,
                                progress?.calls ?: run?.calls ?: 0,
                                run?.authorizedCalls(plan) ?: plan.runLimit,
                            ),
                        )
                    }
                    if (!task.running && (!bindingChanged || locating)) {
                        if (locating) {
                            WorkspaceMeta(stringResource(R.string.agent_locating))
                            FilledTonalButton(
                                onClick = { perform { controller.stop(task, false) } },
                                enabled = !busy,
                            ) {
                                Icon(Icons.Outlined.Pause, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.pause))
                            }
                        } else if (task.phase == TaskPhase.REVIEW && review == null) {
                            reviewPending()
                        } else if (plan.comparison != null) {
                            if (task.needsReconciliation && task.phase != TaskPhase.REVIEW) {
                                WorkspaceMeta(stringResource(R.string.agent_task_resume_hint))
                                KiyoriOutlinedTextField(
                                    value = note,
                                    onValueChange = { if (it.length <= 500) note = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(stringResource(R.string.agent_task_handoff)) },
                                    enabled = !busy,
                                )
                            }
                            ComparisonAction(task, controller, !busy, note, review?.reply)
                            if (task.phase == TaskPhase.REVIEW) {
                                OutlinedButton({ confirmation = TaskConfirmation.Reject }, enabled = !busy) {
                                    Text(stringResource(R.string.agent_reject))
                                }
                            }
                        } else if (task.phase == TaskPhase.REVIEW) {
                            review?.let { replyPreview(it) }
                            run?.advice?.let { ReviewReceipt(it, reviewing) }
                            if (reviewing) {
                                TextButton(onClick = { controller.cancelReview(task) }, enabled = !busy) {
                                    Text(stringResource(R.string.agent_review_stop))
                                }
                            }
                            review?.let { evidence ->
                                evidence.reviewInput?.let { preview ->
                                    OutlinedButton(
                                        onClick = { confirmation = TaskConfirmation.Delegate },
                                        enabled = !busy && activeReview == null,
                                    ) {
                                        Icon(Icons.Outlined.RateReview, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.agent_review_action))
                                    }
                                    if (confirmation == TaskConfirmation.Delegate && systemBackEnabled) {
                                        KiyoriConfirmDialog(
                                            title = stringResource(R.string.agent_review_action),
                                            message = stringResource(R.string.agent_review_notice),
                                            extraContent = { Text(preview, style = MaterialTheme.typography.bodySmall) },
                                            busy = busy,
                                            onDismiss = { confirmation = null },
                                            onConfirm = { perform { controller.delegate(task, preview) } },
                                        )
                                    }
                                }
                                if (plan.autonomous) {
                                    Text(
                                        text = stringResource(evidence.verification.label()),
                                        style = MaterialTheme.typography.labelLarge,
                                        color =
                                            if (evidence.verification == TaskVerification.FAILED) MaterialTheme.colorScheme.error
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                evidence.suggestion?.let { suggestion ->
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = KiyoriUiShapes.control,
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                    ) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                text = stringResource(R.string.agent_task_replan),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(suggestion.reason, style = MaterialTheme.typography.bodyMedium)
                                            suggestion.pending.forEachIndexed { i, step ->
                                                Text("${i + 1}. $step", style = MaterialTheme.typography.bodySmall)
                                            }
                                            OutlinedButton(
                                                onClick = { confirmation = TaskConfirmation.Accept(suggestion) },
                                                enabled = !busy && !reviewing,
                                            ) {
                                                Text(stringResource(R.string.agent_task_adopt))
                                            }
                                        }
                                    }
                                }
                            }
                            if (plan.artifact != null) WorkspaceMeta(stringResource(R.string.agent_task_review_hint))
                            else WorkspaceMeta(stringResource(R.string.agent_review_step_hint))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Button(
                                    onClick = { confirmation = TaskConfirmation.Accept() },
                                    enabled = !busy && !reviewing && review != null,
                                ) {
                                    Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.agent_task_accept))
                                }
                                OutlinedButton(
                                    onClick = { confirmation = TaskConfirmation.Reject },
                                    enabled = !busy && !reviewing,
                                ) {
                                    Text(stringResource(R.string.agent_reject))
                                }
                            }
                        } else if (plan.exhausted) {
                            Text(
                                text =
                                    stringResource(
                                        if (plan.policy == null) R.string.agent_task_exhausted
                                        else R.string.agent_auto_exhausted,
                                    ),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        } else {
                            if (task.needsReconciliation) {
                                WorkspaceMeta(stringResource(R.string.agent_task_resume_hint))
                                KiyoriOutlinedTextField(
                                    value = note,
                                    onValueChange = { if (it.length <= 500) note = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(stringResource(R.string.agent_task_handoff)) },
                                    enabled = !busy,
                                )
                            }
                            Button(
                                onClick = {
                                    if (plan.autonomous) confirmation = TaskConfirmation.Authorize
                                    else perform { controller.start(task, note) }
                                },
                                enabled = !busy && (!task.needsReconciliation || note.isNotBlank()),
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(if (plan.autonomous) R.string.agent_auto_start else R.string.agent_task_run))
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (focus == null) {
                            TextButton(onClick = onConversation, enabled = !busy) {
                                Text(stringResource(R.string.agent_back_chat))
                            }
                        }
                        if (!task.running && plan.comparison == null && !bindingChanged) {
                            TextButton(
                                onClick = {
                                    error = 0
                                    editing = true
                                },
                                enabled = !busy && !reviewing,
                            ) {
                                Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.edit))
                            }
                        }
                        TextButton(
                            onClick = { confirmation = TaskConfirmation.Cancel },
                            enabled = !busy && !plan.cancelRequested,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text(stringResource(R.string.agent_task_cancel))
                        }
                    }
                }
                ExecutionPlan(task, controller.repository, !busy && !reviewing && !bindingChanged) {
                    confirmation = TaskConfirmation.Reopen(it)
                }
                TaskSettings(task, progress?.calls, review)
                AttemptHistory(task)
                val action = confirmation.takeIf { systemBackEnabled }
                if (action == TaskConfirmation.Reject) {
                    KiyoriConfirmDialog(
                        title = stringResource(R.string.agent_reject),
                        message = stringResource(R.string.agent_reject_hint),
                        busy = busy,
                        onDismiss = { confirmation = null },
                        onConfirm = { perform { controller.repository.reject(task) } },
                    )
                }
                if (action == TaskConfirmation.Authorize) {
                    KiyoriConfirmDialog(
                        title = stringResource(R.string.agent_auto_start),
                        message = plan.goal + "\n" + plan.criteria,
                        busy = busy,
                        onDismiss = { confirmation = null },
                        onConfirm = { perform { controller.start(task, note) } },
                        extraContent = {
                            Text(stringResource(R.string.agent_auto_rules))
                            plan.steps.filter { it.acceptedRun == null }.forEach {
                                val check = it.calculation != null && (it != plan.steps.last() || plan.artifact == null)
                                Text(
                                    it.text + " · " +
                                        stringResource(if (check) R.string.agent_auto_candidate else R.string.agent_auto_review),
                                )
                            }
                            Text(
                                stringResource(
                                    R.string.agent_auto_limits,
                                    checkNotNull(plan.policy).minutes,
                                    plan.remainingAttempts,
                                    plan.remainingCalls,
                                ),
                            )
                            Text(stringResource(R.string.agent_auto_usage), style = MaterialTheme.typography.bodySmall)
                        },
                    )
                }
                if (action is TaskConfirmation.Reopen) {
                    KiyoriConfirmDialog(
                        title = stringResource(R.string.agent_task_restart_step),
                        message =
                            stringResource(
                                if (plan.comparison != null) R.string.agent_relocate_hint
                                else R.string.agent_task_reopen_hint,
                            ),
                        destructive = false,
                        busy = busy,
                        onDismiss = { confirmation = null },
                        onConfirm = { perform { controller.repository.reopen(task, action.stepId) } },
                    )
                }
                if (action == TaskConfirmation.Cancel || action is TaskConfirmation.Accept) {
                    val cancelTask = action == TaskConfirmation.Cancel
                    val change = (action as? TaskConfirmation.Accept)?.suggestion
                    KiyoriConfirmDialog(
                        title =
                            stringResource(
                                when {
                                    cancelTask -> R.string.agent_task_cancel
                                    change != null -> R.string.agent_task_adopt
                                    else -> R.string.agent_task_accept
                                },
                            ),
                        message =
                            when {
                                cancelTask -> stringResource(R.string.agent_task_cancel_hint)
                                change != null ->
                                    plan.criteria + "\n\n" + stringResource(R.string.agent_task_adopt_hint) +
                                        if (plan.autonomous) "\n" + stringResource(R.string.agent_auto_manual_lock) else ""
                                else -> plan.criteria
                            },
                        destructive = cancelTask,
                        busy = busy,
                        onDismiss = { confirmation = null },
                        onConfirm = {
                            perform {
                                if (cancelTask) controller.stop(task, true)
                                else controller.repository.accept(task, change)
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
                        WorkspaceTaskRow(previous, source.title, expanded = show) { show = !show }
                        if (show) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (previous.plan.comparison != null && previous.phase == TaskPhase.COMPLETED) {
                                    WorkspaceSectionCard {
                                        ComparisonAction(previous, controller, true, "", null)
                                    }
                                }
                                ExecutionPlan(previous, controller.repository, false)
                                TaskSettings(previous, null)
                                AttemptHistory(previous)
                                if (previous.hasDelivery && previous.projectId != null) {
                                    WorkspaceSectionCard {
                                        DeliveryActions(
                                            previous,
                                            controller.repository,
                                            LocalOpenProjectDirectory.current,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun TaskVerification.label() =
    when (this) {
        TaskVerification.VERIFIED -> R.string.agent_auto_pass
        TaskVerification.MANUAL -> R.string.agent_auto_review
        TaskVerification.FAILED -> R.string.agent_auto_fail
        TaskVerification.INSUFFICIENT -> R.string.agent_auto_missing
    }

/** 两个嵌入入口都以任务 ID 打开只读详情，切换会话仍须用户另行选择。 */
@Composable
internal fun EmbeddedProjects(
    chatId: String?,
    controller: AgentTaskController,
    systemBackEnabled: Boolean,
    createChat: suspend (ProjectChatRequest) -> String,
    switchChat: suspend (String) -> Boolean,
    onConversation: () -> Unit,
    linkedProjectId: String?,
    close: () -> Unit,
) {
    var projectTask by rememberSaveable(
        chatId,
        stateSaver = listSaver(save = { it.orEmpty() }, restore = { it.ifEmpty { null } }),
    ) { mutableStateOf<List<String>?>(null) }
    val projectState = rememberSaveableStateHolder()
    val target = projectTask
    if (target == null) {
        projectState.SaveableStateProvider("project") {
            AgentProjectPanel(
                chatId = chatId,
                tasks = controller.repository,
                backEnabled = systemBackEnabled,
                createChat = createChat,
                switchChat = switchChat,
                onConversation = onConversation,
                onBack = close,
                controller = controller,
                linkedProjectId = linkedProjectId,
                openTask = { projectTask = listOf(it.id, it.chatId, it.projectId.orEmpty()) },
            )
        }
    } else {
        BackHandler(enabled = systemBackEnabled) { projectTask = null }
        Column(Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton({ projectTask = null }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                        }
                        Text(
                            text = stringResource(R.string.agent_task_tab),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                }
            }
            AgentTaskPanel(
                chatId = target[1],
                controller = controller,
                onConversation = onConversation,
                systemBackEnabled = systemBackEnabled,
                switchChat = switchChat,
                focus = TaskFocus(target[0], target[2].ifEmpty { null }, target[1] == chatId),
            )
        }
    }
}

@Composable
internal fun AttemptHistory(task: AgentTask) {
    val attempts = task.plan.attempts
    if (attempts.isEmpty()) return
    var expanded by rememberSaveable(task.id) { mutableStateOf(false) }
    val totalsSummary =
        if (attempts.all { it.reportedInput != null && it.reportedOutput != null }) {
            stringResource(
                R.string.agent_auto_totals,
                attempts.sumOf { checkNotNull(it.reportedInput) },
                attempts.sumOf { checkNotNull(it.reportedOutput) },
            )
        } else {
            stringResource(R.string.agent_auto_usage_unknown)
        }
    WorkspaceDisclosureCard(
        title = stringResource(R.string.agent_auto_history, attempts.size),
        subtitle = totalsSummary,
        icon = Icons.Outlined.History,
        tone = KiyoriSemanticTone.PURPLE,
        expanded = expanded,
        onToggle = { expanded = !expanded },
    ) {
        Text(
            text = totalsSummary,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        attempts.asReversed().forEach { attempt ->
            key(attempt.id) {
                val accepted =
                    when (attempt.acceptance) {
                        TaskAcceptance.HOST_V1 -> R.string.agent_auto_pass
                        TaskAcceptance.LOCATION_V1 -> R.string.agent_located
                        TaskAcceptance.USER -> R.string.agent_auto_user
                        null -> attempt.verification?.label()
                    }
                var showDetails by rememberSaveable { mutableStateOf(false) }
                Surface(
                    onClick = { showDetails = !showDetails },
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text =
                                        listOfNotNull(
                                            stringResource(attemptResult(attempt.outcome)),
                                            accepted?.let { stringResource(it) },
                                        ).joinToString(" · "),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = workspaceTime(attempt.startedAt) + " · v" + attempt.planVersion,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            AuditExpansionIcon(showDetails)
                        }
                        if (showDetails) {
                            attempt.acceptedAt?.let {
                                WorkspaceMeta(stringResource(R.string.agent_task_done) + " · " + workspaceTime(it))
                            }
                            WorkspaceMeta(
                                if (attempt.reportedInput != null && attempt.reportedOutput != null) {
                                    stringResource(R.string.agent_task_reported, attempt.reportedInput, attempt.reportedOutput)
                                } else {
                                    stringResource(R.string.agent_task_usage_missing)
                                },
                            )
                            val telemetry =
                                remember(attempt) {
                                    buildString {
                                        appendLine("stepId=${attempt.stepId}")
                                        attempt.submissionId?.let { appendLine("submissionId=$it") }
                                        attempt.timestamp?.let { appendLine("timestamp=$it") }
                                        attempt.evidence?.let { append((it.executions + it.operations).joinToString("\n")) }
                                    }.trimEnd()
                                }
                            SelectionContainer {
                                Text(
                                    text = telemetry,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (task.phase != TaskPhase.REVIEW || attempt.id != attempts.last().id) {
                                attempt.advice?.let { ReviewReceipt(it, false) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewReceipt(advice: TaskAdvice, active: Boolean) {
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.agent_review_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text =
                    listOfNotNull(
                        format.format(Date(advice.startedAt)),
                        advice.endedAt?.let { format.format(Date(it)) },
                        advice.scopeId?.removePrefix("subtask_")?.take(8),
                    ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text =
                    stringResource(
                        when (advice.reason) {
                            "MODEL_FINISHED" -> R.string.agent_review_done
                            "CANCELLED" -> R.string.agent_review_stopped
                            "TIMEOUT" -> R.string.agent_review_timeout
                            null -> if (active) R.string.agent_review_live else R.string.agent_review_unknown
                            else -> R.string.agent_review_failed
                        },
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            advice.text?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

internal fun AgentTask.statusText() =
    when (phase) {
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

private fun attemptResult(outcome: String?) =
    when (outcome) {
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
