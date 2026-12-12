package com.kiyori.feature.chat.details

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import com.kiyori.ui.components.KiyoriStateMessage
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.*
import com.kiyori.platform.services.core.AgentTaskController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch

/** 列表只读当前页。离开根页面可以丢弃订阅，分页、筛选和滚动位置由页面持有。 */
@Composable
internal fun ProjectCenter(
    repository: AgentTaskRepository,
    openProject: (String) -> Unit,
    openTask: (TaskItem) -> Unit,
) {
    var taskTab by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var archived by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(TaskFilter.ALL) }
    var projectsPage by rememberSaveable { mutableIntStateOf(0) }
    var tasksPage by rememberSaveable { mutableIntStateOf(0) }
    var sourceQuery by rememberSaveable { mutableStateOf("") }
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) NewTaskDialog(repository, null, { creating = false }) {
        creating = false
        openTask(it)
    }
    val projectScroll = key(query, archived, projectsPage) { rememberLazyListState() }
    val taskScroll = key(sourceQuery, filter, tasksPage) { rememberLazyListState() }
    Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 720.dp).fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                WorkspaceTabs(listOf(false, true), taskTab,
                    { stringResource(if (it) R.string.agent_task_tab else R.string.agent_center_projects) }) { taskTab = it }
            }
            FilledTonalIconButton({ if (taskTab) creating = true else openProject("") }) {
                Icon(Icons.Outlined.Add, stringResource(if (taskTab) R.string.agent_task_new else R.string.agent_center_new))
            }
        }
        Box(Modifier.padding(horizontal = 16.dp)) {
            if (taskTab) WorkspaceSearch(sourceQuery, R.string.agent_search_task) { sourceQuery = it; tasksPage = 0 }
            else WorkspaceSearch(query, R.string.agent_center_search) { query = it; projectsPage = 0 }
        }
        if (taskTab) key(sourceQuery, filter, tasksPage) {
            CenterPage(
                source = { repository.page(filter, tasksPage, sourceQuery) },
                state = taskScroll, page = tasksPage, onPage = { tasksPage = it },
                empty = if (sourceQuery.isBlank() && filter == TaskFilter.ALL) R.string.agent_none
                    else R.string.conversation_audit_no_matches,
                header = {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (option in listOf(TaskFilter.ALL, TaskFilter.REVIEW, TaskFilter.ACTION, TaskFilter.RUNNING, TaskFilter.CLOSED)) {
                            FilterChip(filter == option, { filter = option; tasksPage = 0 },
                                label = { Text(stringResource(option.label())) })
                        }
                    }
                },
                id = { it.task.id },
                group = if (filter == TaskFilter.ALL || filter == TaskFilter.ACTION) ({ it.task.queueTitle() }) else null,
                emptyContent = {
                    if (sourceQuery.isNotBlank() || filter != TaskFilter.ALL) {
                        ResetResults { filter = TaskFilter.ALL; sourceQuery = ""; tasksPage = 0 }
                    } else KiyoriStateMessage(stringResource(R.string.agent_empty_tasks),
                        stringResource(R.string.agent_task_intro), icon = Icons.AutoMirrored.Outlined.Assignment,
                        action = { Button({ creating = true }) { Text(stringResource(R.string.agent_task_new)) } })
                },
            ) { item ->
                WorkspaceTaskRow(item.task, listOf(item.projectTitle ?: stringResource(R.string.agent_center_unbound),
                    item.chatTitle).joinToString(" · "), prominent = item.task.phase == TaskPhase.REVIEW) { openTask(item) }
            }
        } else key(query, archived, projectsPage) {
            CenterPage(
                source = { repository.projects.page(query, archived, projectsPage) },
                state = projectScroll, page = projectsPage, onPage = { projectsPage = it },
                empty = when {
                    query.isNotBlank() -> R.string.conversation_audit_no_matches
                    archived -> R.string.agent_none
                    else -> R.string.agent_center_empty
                },
                header = {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!archived, { archived = false; projectsPage = 0 },
                            label = { Text(stringResource(R.string.agent_center_active)) })
                        FilterChip(archived, { archived = true; projectsPage = 0 },
                            label = { Text(stringResource(R.string.agent_project_archived)) })
                    }
                },
                id = { it.projectId },
                emptyContent = {
                    if (query.isNotBlank() || archived) ResetResults { query = ""; archived = false; projectsPage = 0 }
                    else KiyoriStateMessage(stringResource(R.string.agent_empty_projects),
                        stringResource(R.string.agent_center_empty), icon = Icons.Outlined.FolderOpen,
                        action = { Button({ openProject("") }) { Text(stringResource(R.string.agent_center_new)) } })
                },
            ) { project ->
                WorkspaceRow(project.title, if (archived) Icons.Outlined.Archive else Icons.Outlined.Folder,
                    project.updatedAt, { openProject(project.projectId) }) {
                    WorkspaceMeta(stringResource(R.string.agent_center_counts, project.chats, project.pending))
                }
            }
        }
    }
}

@Composable
internal fun NewTaskDialog(
    repository: AgentTaskRepository, projectId: String?, dismiss: () -> Unit, created: (TaskItem) -> Unit,
) {
    var target by rememberSaveable(projectId) { mutableStateOf<TaskDestination?>(null) }
    var busy by remember { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(true) }
    val editor = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var error by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    fun leave() {
        if (!busy) {
            if (target == null) dismiss() else choosing = false
        }
    }
    Dialog(::leave, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 640.dp).fillMaxWidth()) {
                val choice = target
                if (choosing || choice == null) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(stringResource(R.string.agent_pick_chat), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        IconButton(::leave, enabled = !busy) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
                    }
                    var query by rememberSaveable { mutableStateOf("") }
                    var page by rememberSaveable { mutableIntStateOf(0) }
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        WorkspaceSearch(query, R.string.agent_search_source) { query = it; page = 0 }
                    }
                    key(projectId, query, page) {
                        CenterPage(source = { repository.destinations(query, projectId, page) },
                            state = rememberLazyListState(), page = page, onPage = { page = it },
                            empty = R.string.no_matching_chats_adjust_filter,
                            header = { WorkspaceMeta(stringResource(R.string.agent_pick_hint)) }, id = { it.id }) {
                            WorkspaceRow(it.title, Icons.Outlined.ChatBubbleOutline, null, { target = it; error = 0; choosing = false }) {
                                WorkspaceMeta(it.projectTitle ?: stringResource(R.string.agent_center_unbound))
                            }
                        }
                    }
                } else {
                    editor.SaveableStateProvider("draft") {
                        TaskEditor(null, busy, dismiss, error = error,
                            owner = listOf(choice.projectTitle ?: stringResource(R.string.agent_center_unbound), choice.title,
                                choice.workspace ?: stringResource(R.string.agent_no_workspace)).joinToString(" · "),
                            chooseAgain = { choosing = true }) { draft ->
                            if (!busy) {
                                busy = true
                                error = 0
                                scope.launch {
                                    try {
                                        val task = repository.create(choice.id, draft, choice)
                                        created(TaskItem(task, task.projectId, choice.projectTitle, choice.title))
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        AgentTaskController.reportFailure("create task", failure)
                                        error = when (failure) {
                                            is TaskConflict -> R.string.agent_task_conflict
                                            is IllegalArgumentException -> R.string.agent_task_limits
                                            else -> R.string.agent_task_error
                                        }
                                    } finally {
                                        busy = false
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

@Composable
internal fun <T> CenterPage(
    source: () -> Flow<List<T>>,
    state: androidx.compose.foundation.lazy.LazyListState,
    page: Int,
    onPage: (Int) -> Unit,
    empty: Int,
    header: @Composable () -> Unit,
    id: (T) -> String,
    group: ((T) -> Int)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    row: @Composable (T) -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val rows by remember(reload) {
        source().catch { AgentTaskController.reportFailure("center", it); failed = true }
    }.collectAsState(initial = null)
    val list = rows
    LaunchedEffect(page, list?.isEmpty(), failed) {
        if (!failed && page > 0 && list?.isEmpty() == true) onPage(page - 1)
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item { header() }
        if (failed) {
            item {
                Text(stringResource(R.string.agent_task_error), color = MaterialTheme.colorScheme.error)
                TextButton({ failed = false; reload++ }) { Text(stringResource(R.string.refresh)) }
            }
        }
        when {
            list == null && !failed -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            list == null -> Unit
            list.isEmpty() && !failed -> item {
                if (emptyContent != null) emptyContent() else KiyoriStateMessage(stringResource(empty))
            }
            else -> itemsIndexed(list.take(CENTER_PAGE_SIZE), key = { _, item -> id(item) }) { index, item ->
                if (group != null && (index == 0 || group(item) != group(list[index - 1]))) {
                    WorkspaceHeading(stringResource(group(item)))
                }
                row(item)
            }
        }
        if (page > 0 || list.orEmpty().size > CENTER_PAGE_SIZE) item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton({ onPage(page - 1) }, enabled = page > 0) {
                    Text(stringResource(R.string.conversation_audit_previous_page))
                }
                TextButton({ onPage(page + 1) }, enabled = !failed && list.orEmpty().size > CENTER_PAGE_SIZE) {
                    Text(stringResource(R.string.conversation_audit_next_page))
                }
            }
        }
    }
}

@Composable
private fun ResetResults(reset: () -> Unit) {
    KiyoriStateMessage(stringResource(R.string.conversation_audit_no_matches),
        icon = Icons.Outlined.SearchOff,
        action = { TextButton(reset) { Text(stringResource(R.string.agent_see_all)) } })
}

internal fun AgentTask.queueTitle() = when (phase) {
    TaskPhase.REVIEW -> R.string.agent_center_review
    TaskPhase.BLOCKED, TaskPhase.UNKNOWN -> R.string.agent_queue_check
    TaskPhase.READY, TaskPhase.PAUSED -> R.string.agent_queue_resume
    TaskPhase.RUNNING, TaskPhase.STOPPING -> R.string.agent_task_running
    TaskPhase.COMPLETED, TaskPhase.CANCELLED -> R.string.agent_queue_history
}

internal fun TaskFilter.label() = when (this) {
    TaskFilter.ALL -> R.string.agent_center_all
    TaskFilter.RUNNING -> R.string.agent_task_running
    TaskFilter.REVIEW -> R.string.agent_center_review
    TaskFilter.ACTION -> R.string.agent_center_open
    TaskFilter.CLOSED -> R.string.agent_center_closed
}
