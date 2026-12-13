package com.kiyori.feature.chat.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.CENTER_PAGE_SIZE
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskDestination
import com.kiyori.data.agent.TaskFilter
import com.kiyori.data.agent.TaskItem
import com.kiyori.data.agent.TaskPhase
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriStatusBadge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** 两个集合分别保存搜索、筛选、页码与滚动位置。进入详情不领取任务或切换对话。 */
@Composable
internal fun ProjectCenter(
    repository: AgentTaskRepository,
    openProject: (String) -> Unit,
    openTask: (TaskItem) -> Unit,
    active: Boolean = true,
) {
    var taskTab by rememberSaveable { mutableStateOf(false) }
    var creating by rememberSaveable { mutableStateOf(false) }
    val state = rememberSaveableStateHolder()
    val create: () -> Unit = { if (taskTab) creating = true else openProject("") }
    if (creating && active) {
        NewTaskDialog(repository, null, { creating = false }) {
            creating = false
            openTask(it)
        }
    }
    val surfaces = kiyoriSurfaceColors()
    Surface(Modifier.fillMaxSize(), color = surfaces.groupedPage) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .wrapContentWidth()
                        .widthIn(max = 1080.dp)
                        .fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(Modifier.weight(1f, fill = false).widthIn(max = 280.dp)) {
                            WorkspaceTabs(
                                options = listOf(false, true),
                                selected = taskTab,
                                label = { stringResource(if (it) R.string.agent_task_tab else R.string.agent_center) },
                            ) { taskTab = it }
                        }
                        FilledIconButton(create) {
                            Icon(
                                Icons.Outlined.Add,
                                stringResource(if (taskTab) R.string.agent_task_new else R.string.agent_center_new),
                            )
                        }
                    }
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .wrapContentWidth()
                    .widthIn(max = 1080.dp)
                    .fillMaxWidth(),
            ) {
                state.SaveableStateProvider(if (taskTab) "tasks" else "projects") {
                    if (taskTab) TaskBrowser(repository, null, create, openTask)
                    else ProjectBrowser(repository, openProject, create)
                }
            }
        }
    }
}

@Composable
internal fun ProjectBrowser(
    repository: AgentTaskRepository,
    open: (String) -> Unit,
    create: (() -> Unit)?,
    memberId: String? = null,
    embedded: Boolean = false,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var archived by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    BrowserLayout(
        search = {
            WorkspaceSearch(query, R.string.agent_center_search) {
                query = it
                page = 0
            }
        },
        filters = {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WorkspaceFilters(
                    listOf(false, true),
                    archived,
                    { stringResource(if (it) R.string.agent_project_archived else R.string.agent_center_active) },
                ) {
                    archived = it
                    page = 0
                }
                if (embedded && create != null && !archived) {
                    FilledTonalButton(create) { Text(stringResource(R.string.agent_project_create)) }
                }
            }
        },
    ) { header ->
        key(query, archived, page) {
            CenterPage(
                source = { repository.projects.page(query, archived, page) },
                state = rememberLazyListState(),
                page = page,
                onPage = { page = it },
                header = header,
                id = { it.projectId },
                emptyContent = {
                    when {
                        query.isNotBlank() -> ResetResults { query = ""; page = 0 }
                        archived ->
                            KiyoriStateMessage(
                                stringResource(R.string.agent_archive_empty),
                                icon = Icons.Outlined.Archive,
                                action = {
                                    TextButton({ archived = false }) { Text(stringResource(R.string.agent_center_active)) }
                                },
                            )
                        else ->
                            KiyoriStateMessage(
                                stringResource(R.string.agent_empty_projects),
                                stringResource(R.string.agent_center_empty),
                                icon = Icons.Outlined.FolderOpen,
                                action =
                                    if (embedded || create == null) null
                                    else ({ Button(create) { Text(stringResource(R.string.agent_center_new)) } }),
                            )
                    }
                },
            ) { project ->
                WorkspaceRow(
                    title = project.title,
                    icon = if (archived) Icons.Outlined.Archive else Icons.Outlined.Folder,
                    updated = project.updatedAt,
                    onClick = { open(project.projectId) },
                    emphasis = project.projectId == memberId || (!archived && project.pending > 0),
                    tone = if (archived) null else detailsProjectTone(project.projectId),
                ) {
                    if (project.projectId == memberId) {
                        KiyoriStatusBadge(
                            label = stringResource(R.string.agent_project_current),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    WorkspaceMeta(stringResource(R.string.agent_center_counts, project.chats, project.pending))
                }
            }
        }
    }
}

private val queueFilters = listOf(TaskFilter.ALL, TaskFilter.REVIEW, TaskFilter.ACTION, TaskFilter.RUNNING, TaskFilter.CLOSED)

@Composable
internal fun TaskBrowser(
    repository: AgentTaskRepository,
    projectId: String?,
    create: (() -> Unit)?,
    open: (TaskItem) -> Unit,
    addChat: (() -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(TaskFilter.ALL) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    BrowserLayout(
        search = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    WorkspaceSearch(
                        query,
                        if (projectId == null) R.string.agent_search_task else R.string.agent_project_tasks_search,
                    ) {
                        query = it
                        page = 0
                    }
                }
                if (projectId != null && create != null) {
                    FilledTonalIconButton(create) {
                        Icon(Icons.Outlined.Add, stringResource(R.string.agent_task_new))
                    }
                }
            }
        },
        filters = {
            WorkspaceFilters(queueFilters, filter, { stringResource(it.label()) }) {
                filter = it
                page = 0
            }
        },
    ) { header ->
        key(query, filter, page, projectId) {
            CenterPage(
                source = { repository.page(filter, page, query, projectId) },
                state = rememberLazyListState(),
                page = page,
                onPage = { page = it },
                header = header,
                id = { it.task.id },
                group = if (filter == TaskFilter.ALL || filter == TaskFilter.ACTION) ({ it.task.queueTitle() }) else null,
                emptyContent = {
                    when {
                        query.isNotBlank() || filter != TaskFilter.ALL ->
                            ResetResults {
                                filter = TaskFilter.ALL
                                query = ""
                                page = 0
                            }
                        addChat != null ->
                            KiyoriStateMessage(
                                stringResource(R.string.chat_history_empty_title),
                                stringResource(R.string.agent_chat_needed),
                                icon = Icons.Outlined.ChatBubbleOutline,
                                action = { Button(addChat) { Text(stringResource(R.string.agent_project_chats)) } },
                            )
                        create == null -> KiyoriStateMessage(stringResource(R.string.agent_no_project_tasks))
                        else ->
                            KiyoriStateMessage(
                                stringResource(R.string.agent_empty_tasks),
                                stringResource(R.string.agent_task_intro),
                                icon = Icons.AutoMirrored.Outlined.Assignment,
                                action = { Button(create) { Text(stringResource(R.string.agent_task_new)) } },
                            )
                    }
                },
            ) { item ->
                val owner =
                    if (projectId != null) item.chatTitle
                    else listOf(item.projectTitle ?: stringResource(R.string.agent_center_unbound), item.chatTitle).joinToString(" · ")
                WorkspaceTaskRow(item.task, owner, prominent = item.task.phase == TaskPhase.REVIEW) { open(item) }
            }
        }
    }
}

/** 宽窗把检索与浏览并排，窄窗让筛选随列表滚走，给正文和输入法留空间。 */
@Composable
private fun BrowserLayout(
    search: @Composable () -> Unit,
    filters: @Composable () -> Unit,
    results: @Composable (@Composable () -> Unit) -> Unit,
) {
    val surfaces = kiyoriSurfaceColors()
    BoxWithConstraints(Modifier.fillMaxSize().background(surfaces.groupedPage)) {
        val wide = maxWidth >= 840.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                Surface(
                    modifier = Modifier.width(328.dp).padding(start = 16.dp, top = 14.dp, bottom = 16.dp),
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        search()
                        filters()
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                if (!wide) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { search() }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
                results {
                    if (!wide) {
                        Box(Modifier.padding(top = 6.dp, bottom = 4.dp)) { filters() }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NewTaskDialog(
    repository: AgentTaskRepository,
    projectId: String?,
    dismiss: () -> Unit,
    created: (TaskItem) -> Unit,
) {
    var target by rememberSaveable(projectId) { mutableStateOf<TaskDestination?>(null) }
    var busy by remember { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(true) }
    val editor = rememberSaveableStateHolder()
    var error by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    fun leave() {
        if (!busy) {
            if (target == null) dismiss() else choosing = false
        }
    }
    Dialog(::leave, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val surfaces = kiyoriSurfaceColors()
        Surface(Modifier.fillMaxSize(), color = surfaces.groupedPage) {
            Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 680.dp).fillMaxWidth()) {
                val choice = target
                if (choosing || choice == null) {
                    editor.SaveableStateProvider("chooser") {
                        ConversationPicker(
                            title = R.string.agent_pick_chat,
                            prompt = R.string.agent_search_source,
                            hint = R.string.agent_pick_hint,
                            empty = R.string.agent_task_source_empty,
                            close = ::leave,
                            source = { query, page -> repository.destinations(query, projectId, page) },
                            id = { it.id },
                        ) { chat ->
                            WorkspaceRow(
                                title = chat.title,
                                icon = Icons.Outlined.ChatBubbleOutline,
                                updated = null,
                                onClick = {
                                    target = chat
                                    error = 0
                                    choosing = false
                                },
                            ) {
                                WorkspaceMeta(
                                    listOfNotNull(
                                        chat.projectTitle ?: stringResource(R.string.agent_center_unbound),
                                        chat.characterCardName?.takeIf { it.isNotBlank() },
                                    ).joinToString(" · "),
                                )
                                chat.workspace?.let { WorkspaceMeta(it) }
                            }
                        }
                    }
                } else {
                    editor.SaveableStateProvider("draft") {
                        TaskEditor(
                            task = null,
                            busy = busy,
                            onDismiss = dismiss,
                            error = error,
                            owner = choice,
                            chooseAgain = { choosing = true },
                        ) { draft ->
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
                                        error =
                                            when (failure) {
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
internal fun <T> ConversationPicker(
    title: Int,
    prompt: Int,
    hint: Int,
    empty: Int,
    close: () -> Unit,
    source: (String, Int) -> Flow<List<T>>,
    id: (T) -> String,
    row: @Composable (T) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(0) }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(close) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
            }
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                WorkspaceSearch(query, prompt) {
                    query = it
                    page = 0
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        }
    }
    key(query, page) {
        CenterPage(
            source = { source(query, page) },
            state = rememberLazyListState(),
            page = page,
            onPage = { page = it },
            empty = if (query.isBlank()) empty else R.string.no_matching_chats_adjust_filter,
            header = { Box(Modifier.padding(vertical = 8.dp)) { WorkspaceMeta(stringResource(hint)) } },
            id = id,
            row = row,
        )
    }
}

@Composable
internal fun <T> CenterPage(
    source: () -> Flow<List<T>>,
    state: LazyListState,
    page: Int,
    onPage: (Int) -> Unit,
    empty: Int = R.string.agent_none,
    header: @Composable () -> Unit,
    id: (T) -> String,
    group: ((T) -> Int)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp, top = 6.dp),
    row: @Composable (T) -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    var failed by remember(reload) { mutableStateOf(false) }
    val list =
        key(reload) {
            remember {
                source().catch {
                    AgentTaskController.reportFailure("center", it)
                    failed = true
                }
            }.collectAsState(initial = null).value
        }
    LaunchedEffect(page, list?.isEmpty(), failed) {
        if (!failed && page > 0 && list?.isEmpty() == true) onPage(page - 1)
    }
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        item { header() }
        if (failed) {
            item {
                WorkspaceProblem(stringResource(R.string.agent_task_error)) { reload++ }
            }
        }
        when {
            list == null && !failed -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            list == null -> Unit
            list.isEmpty() && (failed || page > 0) -> Unit
            list.isEmpty() ->
                item {
                    if (emptyContent != null) emptyContent() else KiyoriStateMessage(stringResource(empty))
                }
            else ->
                itemsIndexed(list.take(CENTER_PAGE_SIZE), key = { _, item -> id(item) }) { index, item ->
                    if (group != null && list.size > 1 && (index == 0 || group(item) != group(list[index - 1]))) {
                        WorkspaceHeading(stringResource(group(item)))
                    }
                    row(item)
                }
        }
        if (page > 0 || list.orEmpty().size > CENTER_PAGE_SIZE) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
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
    }
}

@Composable
internal fun ResetResults(reset: () -> Unit) {
    KiyoriStateMessage(
        stringResource(R.string.no_matching_chats_adjust_filter),
        action = { TextButton(reset) { Text(stringResource(R.string.agent_see_all)) } },
    )
}

private fun TaskFilter.label() =
    when (this) {
        TaskFilter.ALL -> R.string.agent_center_all
        TaskFilter.REVIEW -> R.string.agent_center_review
        TaskFilter.ACTION -> R.string.agent_center_open
        TaskFilter.RUNNING -> R.string.agent_task_running
        TaskFilter.CLOSED -> R.string.agent_center_closed
    }

private fun com.kiyori.data.agent.AgentTask.queueTitle() =
    when {
        phase == TaskPhase.REVIEW -> R.string.agent_queue_check
        terminal -> R.string.agent_queue_history
        else -> R.string.agent_queue_resume
    }
