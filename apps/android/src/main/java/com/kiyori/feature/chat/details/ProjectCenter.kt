package com.kiyori.feature.chat.details

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
            IconButton({ if (taskTab) creating = true else openProject("") }) {
                Icon(Icons.Outlined.Add, stringResource(if (taskTab) R.string.agent_task_new else R.string.agent_center_new))
            }
        }
        Box(Modifier.padding(horizontal = 16.dp)) {
            if (taskTab) WorkspaceSearch(sourceQuery, R.string.agent_search_source) { sourceQuery = it; tasksPage = 0 }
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
            ) { item ->
                WorkspaceTaskRow(item.task, listOf(item.projectTitle ?: stringResource(R.string.agent_center_unbound),
                    item.chatTitle).joinToString(" · ")) { openTask(item) }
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
    var discard by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    fun leave() {
        if (!busy) {
            if (target == null) dismiss() else discard = true
        }
    }
    Dialog(::leave, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 640.dp).fillMaxWidth()) {
                val choice = target
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(stringResource(if (choice == null) R.string.agent_pick_chat else R.string.agent_task_new),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(::leave, enabled = !busy) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
                }
                if (choice == null) {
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
                            WorkspaceRow(it.title, Icons.Outlined.ChatBubbleOutline, null, { target = it }) {
                                WorkspaceMeta(it.projectTitle ?: stringResource(R.string.agent_center_unbound))
                            }
                        }
                    }
                } else {
                    if (error != 0) Text(stringResource(error), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        WorkspaceMeta(listOf(choice.projectTitle ?: stringResource(R.string.agent_center_unbound),
                            choice.title).joinToString(" · "))
                        WorkspaceMeta(stringResource(R.string.agent_pick_hint))
                        TaskEditor(null, busy, ::leave) { draft ->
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
        if (discard) DiscardWorkspaceChanges(dismiss) { discard = false }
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
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item { header() }
        when {
            failed -> item {
                Text(stringResource(R.string.agent_task_error), color = MaterialTheme.colorScheme.error)
                TextButton({ failed = false; reload++ }) { Text(stringResource(R.string.refresh)) }
            }
            list == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            list.isEmpty() -> item {
                Text(stringResource(empty), Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> items(list.take(CENTER_PAGE_SIZE), key = id) { row(it) }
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

internal fun TaskFilter.label() = when (this) {
    TaskFilter.ALL -> R.string.agent_center_all
    TaskFilter.RUNNING -> R.string.agent_task_running
    TaskFilter.REVIEW -> R.string.agent_center_review
    TaskFilter.ACTION -> R.string.agent_center_open
    TaskFilter.CLOSED -> R.string.agent_center_closed
}
