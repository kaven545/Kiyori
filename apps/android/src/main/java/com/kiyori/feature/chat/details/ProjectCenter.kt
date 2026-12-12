package com.kiyori.feature.chat.details

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.*
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.text.DateFormat
import java.util.Date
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
    val projectScroll = key(query, archived, projectsPage) { rememberLazyListState() }
    val taskScroll = key(filter, tasksPage) { rememberLazyListState() }
    val time = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 760.dp).fillMaxWidth()) {
        PrimaryTabRow(selectedTabIndex = if (taskTab) 1 else 0) {
            Tab(!taskTab, { taskTab = false }, text = { Text(stringResource(R.string.agent_center_projects)) })
            Tab(taskTab, { taskTab = true }, text = { Text(stringResource(R.string.agent_task_tab)) })
        }
        if (taskTab) key(filter, tasksPage) {
            CenterPage(
                source = { repository.page(filter, tasksPage) },
                state = taskScroll,
                page = tasksPage,
                onPage = { tasksPage = it },
                empty = R.string.agent_center_no_tasks,
                header = {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TaskFilter.entries.forEach { option ->
                            FilterChip(filter == option, { filter = option; tasksPage = 0 },
                                label = { Text(stringResource(option.label())) })
                        }
                    }
                },
                id = { it.task.id },
            ) { item ->
                val task = item.task
                val plan = task.plan
                CenterRow(plan.goal, time.format(Date(task.updatedAt)), { openTask(item) }) {
                    Text(item.projectTitle ?: stringResource(R.string.agent_center_unbound),
                        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    Text(stringResource(task.statusText()), color = task.phase.tone(), style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(R.string.agent_center_progress, plan.steps.count { it.acceptedRun != null },
                        plan.steps.size), style = MaterialTheme.typography.bodySmall)
                    plan.next?.takeUnless { task.terminal }?.let { step ->
                        Text(step.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            // 搜索框不跟随结果重建，连续键入时保留输入焦点。
            KiyoriOutlinedTextField(query, { if (it.length <= 80) { query = it; projectsPage = 0 } },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true, label = { Text(stringResource(R.string.agent_center_search)) })
            key(query, archived, projectsPage) {
                CenterPage(
                    source = { repository.projects.page(query, archived, projectsPage) },
                    state = projectScroll,
                    page = projectsPage,
                    onPage = { projectsPage = it },
                    empty = R.string.agent_center_empty,
                    header = {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!archived, { archived = false; projectsPage = 0 },
                                label = { Text(stringResource(R.string.agent_center_active)) })
                            FilterChip(archived, { archived = true; projectsPage = 0 },
                                label = { Text(stringResource(R.string.agent_project_archived)) })
                            Button({ openProject("") }) { Text(stringResource(R.string.agent_center_new)) }
                        }
                    },
                    id = { it.projectId },
                ) { project ->
                    CenterRow(project.title, time.format(Date(project.updatedAt)), { openProject(project.projectId) }) {
                        Text(stringResource(R.string.agent_center_counts, project.chats, project.pending),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> CenterPage(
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

@Composable
private fun CenterRow(title: String, time: String, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        content()
        Text(time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

private fun TaskFilter.label() = when (this) {
    TaskFilter.ALL -> R.string.agent_center_all
    TaskFilter.RUNNING -> R.string.agent_task_running
    TaskFilter.REVIEW -> R.string.agent_center_review
    TaskFilter.ACTION -> R.string.agent_center_open
    TaskFilter.CLOSED -> R.string.agent_center_closed
}

@Composable
private fun TaskPhase.tone() = when (this) {
    TaskPhase.BLOCKED, TaskPhase.UNKNOWN -> MaterialTheme.colorScheme.error
    TaskPhase.RUNNING, TaskPhase.STOPPING -> MaterialTheme.colorScheme.primary
    TaskPhase.COMPLETED, TaskPhase.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
    else -> MaterialTheme.colorScheme.tertiary
}
