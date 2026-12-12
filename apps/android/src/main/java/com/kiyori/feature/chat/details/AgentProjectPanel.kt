package com.kiyori.feature.chat.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentProject
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.ArtifactUnavailable
import com.kiyori.data.agent.ProjectBusy
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskPhase
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AgentProjectPanel(
    chatId: String?,
    tasks: AgentTaskRepository,
    backEnabled: Boolean,
    createChat: suspend (AgentProject) -> String,
    switchChat: suspend (String) -> Boolean,
    onConversation: () -> Unit,
    onBack: () -> Unit,
    initialProjectId: String? = null,
    openTask: ((AgentTask) -> Unit)? = null,
) {
    val projects = tasks.projects
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }
    val standalone = initialProjectId != null
    var selectedId by rememberSaveable(initialProjectId) { mutableStateOf(initialProjectId?.ifEmpty { null }) }
    var editing by rememberSaveable(initialProjectId) { mutableStateOf(initialProjectId == "") }
    var detach by remember(chatId) { mutableStateOf<AgentProject?>(null) }

    fun back() {
        if (busy) return
        error = 0
        when {
            standalone && (selectedId == null || !editing) -> onBack()
            editing -> editing = false
            selectedId != null -> selectedId = null
            else -> onBack()
        }
    }
    BackHandler(enabled = backEnabled && detach == null) { back() }

    fun <T> Flow<T>.checked() = catch {
        AgentTaskController.reportFailure("project load", it)
        loadFailed = true
    }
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
                AgentTaskController.reportFailure("project change", failure)
                error = when (failure) {
                    is TaskConflict -> R.string.agent_task_conflict
                    is ProjectBusy -> R.string.agent_project_busy
                    is IllegalArgumentException -> R.string.agent_project_invalid
                    else -> R.string.agent_task_error
                }
            } finally {
                detach = null
                busy = false
            }
        }
    }
    suspend fun open(id: String) {
        if (id == chatId) onConversation()
        else if (!switchChat(id)) error = R.string.chat_selection_failed
    }

    val detail = selectedId.takeIf { standalone }
    val model by key(chatId, detail, refresh) {
        remember {
            val source: Flow<List<AgentProject>> = when {
                detail != null -> projects.project(detail).map { listOfNotNull(it) }
                standalone -> flowOf(emptyList())
                else -> projects.observe()
            }
            combine(source, chatId?.let(projects::membership) ?: flowOf(null)) { all, member -> all to member }.checked()
        }.collectAsState(initial = null)
    }
    val selected = model?.first?.firstOrNull { it.projectId == selectedId }
    val member = model?.second
    Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
        if (!standalone || (editing && selectedId != null)) {
            TextButton(onClick = ::back, enabled = !busy) { Text(stringResource(if (standalone) R.string.cancel else R.string.back)) }
        }
        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
        if (loadFailed) {
            Text(stringResource(R.string.agent_task_error), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { loadFailed = false; refresh++ }) { Text(stringResource(R.string.refresh)) }
            return@Column
        }
        if (model == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        if (selectedId != null && selected == null) {
            Text(stringResource(R.string.agent_task_conflict), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.refresh)) }
            return@Column
        }
        if (editing) {
            ProjectEditor(selected, busy) { title, instructions ->
                perform {
                    selectedId = if (selected == null) projects.create(if (standalone) null else chatId, title, instructions).projectId
                    else projects.change(selected, title, instructions).projectId
                }
            }
        } else if (selected == null) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text(stringResource(R.string.agent_project_section), style = MaterialTheme.typography.titleLarge) }
                item { Text(stringResource(R.string.agent_project_privacy), style = MaterialTheme.typography.bodyMedium) }
                if (member == null) item {
                    Button(onClick = { editing = true }, enabled = !busy) {
                        Text(stringResource(R.string.agent_project_create))
                    }
                }
                items(model?.first.orEmpty(), key = { it.projectId }) { project ->
                    OutlinedCard(onClick = { selectedId = project.projectId; error = 0 }, enabled = !busy) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(project.title, style = MaterialTheme.typography.titleMedium)
                            if (member?.projectId == project.projectId) Text(stringResource(R.string.agent_project_current))
                            if (project.archived) Text(stringResource(R.string.agent_project_archived))
                        }
                    }
                }
            }
        } else key(selected.projectId) {
            val id = selected.projectId
            val chats by remember(id, refresh) { projects.chats(id).checked() }.collectAsState(initial = null)
            val recent by remember(id, refresh) { tasks.recent(id).checked() }.collectAsState(initial = null)
            val isMember = member?.projectId == id
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item { Text(selected.title, style = MaterialTheme.typography.titleLarge) }
                if (standalone) item {
                    Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(selected.updatedAt)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (selected.archived) item { Text(stringResource(R.string.agent_project_archived)) }
                if (selected.instructions.isNotEmpty()) item { Text(selected.instructions) }
                item { Text(stringResource(R.string.agent_project_privacy), style = MaterialTheme.typography.bodySmall) }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isMember) {
                            if (!standalone) OutlinedButton(onClick = onBack, enabled = !busy) { Text(stringResource(R.string.agent_task_tab)) }
                            TextButton(onClick = { detach = selected }, enabled = !busy) {
                                Text(stringResource(R.string.agent_project_detach))
                            }
                        } else if (chatId != null && member == null && !selected.archived) {
                            Button(onClick = { perform { projects.link(chatId, selected) } }, enabled = !busy) {
                                Text(stringResource(R.string.agent_project_link))
                            }
                        }
                        if (!selected.archived) {
                            TextButton(onClick = { editing = true }, enabled = !busy) { Text(stringResource(R.string.edit)) }
                        }
                        TextButton(
                            onClick = { perform { projects.change(selected, archived = !selected.archived) } },
                            enabled = !busy,
                        ) {
                            Text(stringResource(if (selected.archived) R.string.agent_project_restore else R.string.agent_project_archive))
                        }
                    }
                }
                item { HorizontalDivider() }
                item { Text(stringResource(R.string.agent_project_chats), style = MaterialTheme.typography.titleMedium) }
                if (!selected.archived) item {
                    Button(onClick = { perform { open(createChat(selected)) } }, enabled = !busy) {
                        Text(stringResource(R.string.new_conversation))
                    }
                }
                if (chats == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                items(chats.orEmpty(), key = { "chat:" + it.id }) { chat ->
                    OutlinedCard(onClick = { perform { open(chat.id) } }, enabled = !busy) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Text(chat.title, style = MaterialTheme.typography.titleSmall)
                            if (chat.id == chatId) Text(stringResource(R.string.agent_project_current))
                            if (chat.workspace != null) Text(
                                listOfNotNull(chat.workspaceEnv, chat.workspace).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                if (recent == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (!recent.isNullOrEmpty()) item {
                    Text(stringResource(R.string.agent_project_recent), style = MaterialTheme.typography.titleMedium)
                }
                items(recent.orEmpty(), key = { "task:" + it.id }) { task ->
                    ProjectTaskItem(task, tasks, chats?.firstOrNull { it.id == task.chatId }?.title) {
                        perform { open(task.chatId) }
                    }
                    if (openTask != null) TextButton({ openTask(task) }, enabled = !busy) {
                        Text(stringResource(R.string.agent_task_tab))
                    }
                }
            }
        }
    }
    if (backEnabled && chatId != null) detach?.let { project ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.agent_project_detach),
            message = stringResource(R.string.agent_project_detach_hint),
            destructive = false,
            busy = busy,
            onDismiss = { detach = null },
            onConfirm = { perform { projects.detach(chatId, project); if (!standalone) selectedId = null } },
        )
    }
}

@Composable
private fun ProjectEditor(project: AgentProject?, busy: Boolean, onSave: (String, String) -> Unit) {
    var title by rememberSaveable { mutableStateOf(project?.title.orEmpty()) }
    var instructions by rememberSaveable { mutableStateOf(project?.instructions.orEmpty()) }
    // 保存时仍比较打开编辑器时的版本，不允许观察流刚好刷新后覆盖别人已提交的修订。
    val originalRevision by rememberSaveable { mutableStateOf(project?.revision) }
    val stale = originalRevision != project?.revision
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            KiyoriOutlinedTextField(
                title, { if (it.length <= 80) title = it }, Modifier.fillMaxWidth(),
                singleLine = true, enabled = !busy, label = { Text(stringResource(R.string.agent_project_title)) },
            )
        }
        item {
            KiyoriOutlinedTextField(
                instructions, { if (it.length <= 1600) instructions = it }, Modifier.fillMaxWidth(),
                minLines = 3, maxLines = 8, enabled = !busy,
                label = { Text(stringResource(R.string.agent_project_instructions)) },
            )
        }
        item { Text(stringResource(R.string.agent_project_privacy), style = MaterialTheme.typography.bodyMedium) }
        if (stale) item { Text(stringResource(R.string.agent_task_conflict), color = MaterialTheme.colorScheme.error) }
        item {
            Button(onClick = { onSave(title, instructions) }, enabled = !busy && title.isNotBlank() && !stale) {
                Text(stringResource(R.string.save))
            }
        }
    }
}

@Composable
private fun ProjectTaskItem(task: AgentTask, tasks: AgentTaskRepository, title: String?, onOpen: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider()
        Text(task.plan.goal, style = MaterialTheme.typography.titleSmall)
        Text(stringResource(task.statusText()), color = MaterialTheme.colorScheme.primary)
        if (title != null) TextButton(onClick = onOpen) { Text(title) }
        val plan = task.plan
        if (task.phase == TaskPhase.COMPLETED && plan.artifactDigest != null) {
            Text(listOfNotNull(plan.workspace, plan.artifact).joinToString(" / "), style = MaterialTheme.typography.bodySmall)
            var result by remember(task.revision) { mutableIntStateOf(0) }
            var busy by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            OutlinedButton(enabled = !busy, onClick = {
                busy = true
                result = 0
                scope.launch {
                    try {
                        val digest = withContext(Dispatchers.IO) { tasks.verifyArtifact(plan) }
                        result = if (digest == plan.artifactDigest) R.string.agent_project_same else R.string.agent_project_changed
                    } catch (_: ArtifactUnavailable) {
                        result = R.string.agent_task_missing
                    } finally {
                        busy = false
                    }
                }
            }) { Text(stringResource(R.string.agent_project_check)) }
            if (result != 0) Text(stringResource(result), style = MaterialTheme.typography.bodySmall)
        }
    }
}
