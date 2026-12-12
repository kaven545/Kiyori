package com.kiyori.feature.chat.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kiyori.data.agent.TaskFilter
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
import com.kiyori.data.agent.ProjectChatSummary
import com.kiyori.data.agent.ProjectChatRequest
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.hasDelivery
import com.kiyori.data.agent.ArtifactUnavailable
import com.kiyori.data.agent.ProjectBusy
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskPhase
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class ProjectArea(val label: Int) {
    HOME(R.string.agent_overview), CHATS(R.string.conversation_audit_tab_conversation),
    TASKS(R.string.agent_task_tab), FILES(R.string.agent_sources),
}

@Composable
internal fun AgentProjectPanel(
    chatId: String?,
    tasks: AgentTaskRepository,
    backEnabled: Boolean,
    createChat: suspend (ProjectChatRequest) -> String,
    switchChat: suspend (String) -> Boolean,
    onConversation: () -> Unit,
    onBack: () -> Unit,
    initialProjectId: String? = null,
    openTask: ((AgentTask) -> Unit)? = null,
    controller: AgentTaskController? = null,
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
    var detach by remember(chatId, selectedId) { mutableStateOf<Pair<AgentProject, ProjectChatSummary>?>(null) }
    var discarded by remember { mutableStateOf(false) }

    fun back() {
        if (busy) return
        error = 0
        when {
            standalone && (selectedId == null || !editing) -> onBack()
            editing -> discarded = true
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
                    is ArtifactUnavailable -> R.string.agent_task_missing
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
        if (!standalone && !editing) {
            TextButton(onClick = ::back, enabled = !busy) { Text(stringResource(R.string.back)) }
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
            fun closeEditor() {
                discarded = false
                editing = false
                error = 0
                if (standalone && selectedId == null) onBack()
            }
            Dialog({ if (!busy) discarded = true }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.imePadding().wrapContentWidth().widthIn(max = 640.dp).fillMaxWidth().padding(16.dp)) {
                        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                        ProjectEditor(selected, busy, { discarded = true }) { title, instructions ->
                            perform {
                                selectedId = if (selected == null) projects.create(if (standalone) null else chatId, title, instructions).projectId
                                else projects.change(selected, title, instructions).projectId
                            }
                        }
                    }
                }
                if (discarded) DiscardWorkspaceChanges(::closeEditor) { discarded = false }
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
            val materials by remember(id, refresh) { projects.materials(id).checked() }.collectAsState(initial = null)
            val workspace = chats?.firstOrNull { it.id == selected.workspaceSource && it.androidDirectory }
            var confirmSource by remember(selected.revision) { mutableStateOf<ProjectChatSummary?>(null) }
            var adding by rememberSaveable(selected.revision) { mutableStateOf<ProjectChatSummary?>(null) }
            var path by rememberSaveable(adding?.id) { mutableStateOf("") }
            val directory = com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory.current
            val isMember = member?.projectId == id
            var area by rememberSaveable(id) { mutableStateOf(ProjectArea.HOME) }
            val areaState = rememberSaveableStateHolder()
            var creating by rememberSaveable(id) { mutableStateOf(false) }
            var settings by rememberSaveable(id) { mutableStateOf(false) }
            var archive by remember(selected) { mutableStateOf(false) }
            var removing by remember(selected) { mutableStateOf<com.kiyori.data.agent.ProjectMaterial?>(null) }
            var comparing by remember(selected) { mutableStateOf(false) }
            val byChat = remember(chats) { chats.orEmpty().associateBy { it.id } }
            val pending = remember(recent) { recent.orEmpty().filterNot { it.terminal }.sortedBy { it.phase != TaskPhase.REVIEW } }
            fun view(task: AgentTask) {
                if (busy) return
                if (openTask != null) openTask(task) else perform { open(task.chatId) }
            }
            @Composable fun newChat() {
                if (!selected.archived) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ perform { open(createChat(ProjectChatRequest(selected))) } }, enabled = !busy) {
                        Text(stringResource(R.string.new_conversation))
                    }
                    if (workspace != null) OutlinedButton({ confirmSource = workspace }, enabled = !busy) {
                        Text(stringResource(R.string.agent_workspace_use))
                    }
                }
            }
            @Composable fun newTask() {
                if (!selected.archived && openTask != null) {
                    TextButton({ creating = true }, enabled = !busy && !chats.isNullOrEmpty()) {
                        Icon(Icons.Outlined.Add, null)
                        Text(stringResource(R.string.agent_task_new))
                    }
                }
            }
            if (area != ProjectArea.HOME) {
                Text(selected.title, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (selected.archived) WorkspaceMeta(stringResource(R.string.agent_project_archived))
            }
            WorkspaceTabs(ProjectArea.entries, area, { stringResource(it.label) }) { area = it }
            areaState.SaveableStateProvider(area.name) {
                if (area == ProjectArea.TASKS) {
                    var page by rememberSaveable { mutableIntStateOf(0) }
                    var filter by rememberSaveable { mutableStateOf(TaskFilter.ALL) }
                    key(filter, page, id) {
                        CenterPage(source = { tasks.page(filter, page, projectId = id) },
                            state = rememberLazyListState(), page = page, onPage = { page = it },
                            empty = R.string.agent_none, id = { it.task.id }, contentPadding = PaddingValues(vertical = 12.dp),
                            header = {
                                Column {
                                    newTask()
                                    Row(Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TaskFilter.entries.forEach { option ->
                                            FilterChip(filter == option, { filter = option; page = 0 },
                                                label = { Text(stringResource(option.label())) })
                                        }
                                    }
                                }
                            }) { entry ->
                            WorkspaceTaskRow(entry.task, entry.chatTitle) { view(entry.task) }
                        }
                    }
                } else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp)) {
                    when (area) {
                        ProjectArea.HOME -> {
                            item {
                                Row(Modifier.fillMaxWidth()) {
                                    Column(Modifier.weight(1f)) {
                                        Text(selected.title, style = MaterialTheme.typography.headlineSmall)
                                        WorkspaceMeta(stringResource(if (selected.archived) R.string.agent_project_archived
                                            else R.string.agent_center_active) + " · " + workspaceTime(selected.updatedAt))
                                    }
                                    IconToggleButton(settings, { settings = it }) {
                                        Icon(Icons.Outlined.Settings, stringResource(R.string.settings))
                                    }
                                }
                            }
                            if (settings) item {
                                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        WorkspaceMeta(stringResource(R.string.agent_project_privacy))
                                        if (!selected.archived) {
                                            TextButton({ editing = true }, enabled = !busy) { Text(stringResource(R.string.edit)) }
                                            WorkspaceMeta(stringResource(R.string.agent_change_source))
                                            if (selected.workspaceSource != null) {
                                                TextButton({ perform { projects.setWorkspaceSource(selected, null) } }, enabled = !busy) {
                                                    Text(stringResource(R.string.agent_workspace_clear))
                                                }
                                            }
                                            TextButton({ area = ProjectArea.CHATS }, enabled = !busy) {
                                                Text(stringResource(R.string.agent_workspace_default))
                                            }
                                        }
                                        TextButton({
                                            if (selected.archived) perform { projects.change(selected, archived = false) }
                                            else archive = true
                                        }, enabled = !busy) {
                                            Text(stringResource(if (selected.archived) R.string.agent_project_restore else R.string.agent_project_archive))
                                        }
                                    }
                                }
                            }
                            if (selected.instructions.isNotEmpty()) item {
                                WorkspaceHeading(stringResource(R.string.agent_project_instructions))
                                Text(selected.instructions, style = MaterialTheme.typography.bodyLarge)
                            }
                            item {
                                newChat()
                                FlowRow {
                                    newTask()
                                    if (isMember && !standalone) TextButton(onBack, enabled = !busy) {
                                        Text(stringResource(R.string.agent_task_tab))
                                    }
                                    if (chatId != null && member == null && !selected.archived) {
                                        TextButton({ perform { projects.link(chatId, selected) } }, enabled = !busy) {
                                            Text(stringResource(R.string.agent_project_link))
                                        }
                                    }
                                }
                            }
                            if (chats == null || recent == null || materials == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            if (pending.isNotEmpty()) item {
                                WorkspaceHeading(stringResource(R.string.agent_recent))
                                val task = pending.first()
                                WorkspaceTaskRow(task, byChat[task.chatId]?.title.orEmpty()) { view(task) }
                            }
                            item {
                                WorkspaceHeading(stringResource(R.string.agent_project_chats))
                                val latest = chats?.firstOrNull()
                                if (latest != null) {
                                    WorkspaceRow(latest.title, Icons.Outlined.ChatBubbleOutline, latest.updatedAt,
                                        { perform { open(latest.id) } }) {
                                        if (latest.id == chatId) WorkspaceMeta(stringResource(R.string.agent_project_current))
                                    }
                                } else if (chats != null) WorkspaceMeta(stringResource(R.string.chat_history_empty_title))
                            }
                            item {
                                WorkspaceHeading(stringResource(R.string.workspace))
                                if (chats != null) WorkspaceMeta(when {
                                    selected.workspaceSource == null -> stringResource(R.string.agent_no_workspace)
                                    workspace == null -> stringResource(R.string.agent_workspace_gone)
                                    else -> workspace.title + " · " + workspace.workspace
                                })
                                materials?.let {
                                    TextButton({ area = ProjectArea.FILES }) {
                                        Text(stringResource(R.string.agent_materials) + " · " + it.size)
                                    }
                                }
                            }
                        }
                        ProjectArea.CHATS -> {
                            item {
                                newChat()
                                if (chatId != null && member == null && !selected.archived) {
                                    TextButton({ perform { projects.link(chatId, selected) } }, enabled = !busy) {
                                        Text(stringResource(R.string.agent_project_link))
                                    }
                                }
                                WorkspaceMeta(stringResource(R.string.agent_change_source))
                            }
                            if (chats == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            if (chats?.isEmpty() == true) item { WorkspaceMeta(stringResource(R.string.chat_history_empty_title)) }
                            items(chats.orEmpty(), key = { "chat:" + it.id }) { chat ->
                                WorkspaceRow(chat.title, Icons.Outlined.ChatBubbleOutline, chat.updatedAt,
                                    { perform { open(chat.id) } }) {
                                    if (chat.id == chatId) Text(stringResource(R.string.agent_project_current))
                                    WorkspaceMeta(chat.workspace ?: stringResource(R.string.agent_no_workspace))
                                    if (chat == workspace) Text(stringResource(R.string.workspace), color = MaterialTheme.colorScheme.primary)
                                }
                                FlowRow {
                                    if (chat.androidDirectory && !selected.archived) {
                                        if (chat != workspace) TextButton({ perform { projects.setWorkspaceSource(selected, chat) } }, enabled = !busy) {
                                            Text(stringResource(R.string.agent_workspace_default))
                                        }
                                        TextButton({ adding = chat }, enabled = !busy && materials.orEmpty().size < 40) {
                                            Text(stringResource(R.string.agent_material_add))
                                        }
                                    }
                                    TextButton({ detach = selected to chat }, enabled = !busy) {
                                        Text(stringResource(if (chat.id == chatId) R.string.agent_project_detach else R.string.agent_unlink))
                                    }
                                }
                            }
                        }
                        ProjectArea.FILES -> {
                            item {
                                WorkspaceHeading(stringResource(R.string.agent_materials))
                                WorkspaceMeta(stringResource(R.string.agent_material_info))
                                if (!selected.archived) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (materials.orEmpty().size >= 2) Button({ comparing = true }, enabled = !busy) {
                                        Text(stringResource(R.string.agent_compare))
                                    }
                                    TextButton({ area = ProjectArea.CHATS }) { Text(stringResource(R.string.agent_material_add)) }
                                }
                            }
                            if (materials == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            if (materials?.isEmpty() == true) item { WorkspaceMeta(stringResource(R.string.agent_none)) }
                            items(materials.orEmpty(), key = { "material:${it.chatId.length}:${it.chatId}:${it.relativePath}" }) { material ->
                                val chat = byChat[material.chatId]
                                var result by remember(material, chat) { mutableIntStateOf(0) }
                                Text(material.relativePath, style = MaterialTheme.typography.titleSmall)
                                Text(listOfNotNull(chat?.title, material.environment?.ifBlank { null } ?: "Android", material.relativePath.substringAfterLast('.', "").uppercase(),
                                    workspaceTime(material.observedAt))
                                    .joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton({
                                        result = 0
                                        perform {
                                            result = if (tasks.materialMatches(material)) R.string.agent_project_same
                                                else R.string.agent_project_changed
                                        }
                                    }, enabled = !busy) { Text(stringResource(R.string.agent_project_check)) }
                                    if (directory != null) TextButton({
                                        perform {
                                            // 文件可能已经改变，打开前仍要复核对话绑定与本地路径。
                                            val parent = tasks.materialDirectory(material)
                                            directory(parent)
                                        }
                                    }, enabled = !busy) { Text(stringResource(R.string.agent_material_directory)) }
                                    if (!selected.archived) TextButton(
                                        { removing = material }, enabled = !busy,
                                    ) { Text(stringResource(R.string.agent_material_remove)) }
                                }
                                if (result != 0) Text(stringResource(result), style = MaterialTheme.typography.bodySmall)
                            }
                            val deliveries = recent.orEmpty().filter { it.hasDelivery }
                            if (deliveries.isNotEmpty()) item {
                                WorkspaceHeading(stringResource(R.string.agent_report_records))
                                WorkspaceMeta(stringResource(R.string.agent_project_recent))
                            }
                            items(deliveries, key = { "delivery:" + it.id }) { task ->
                                ProjectTaskItem(task, tasks, byChat[task.chatId]?.title, directory) { perform { open(task.chatId) } }
                                if (openTask != null) TextButton({ view(task) }) { Text(stringResource(R.string.agent_task_tab)) }
                            }
                        }
                        ProjectArea.TASKS -> Unit
                    }
                }
            }
            if (backEnabled && comparing) {
                key(materials, selected) {
                    CompareSources(selected, materials.orEmpty(), byChat, tasks, controller,
                        dismiss = { comparing = false }, created = { comparing = false; view(it) })
                }
            }
            if (backEnabled && creating && !selected.archived && openTask != null) {
                NewTaskDialog(tasks, id, { creating = false }) { creating = false; view(it.task) }
            }
            if (backEnabled && archive) KiyoriConfirmDialog(
                title = stringResource(R.string.agent_project_archive), message = stringResource(R.string.agent_archive_hint),
                busy = busy, onDismiss = { archive = false }, onConfirm = {
                    perform { projects.change(selected, archived = true); archive = false }
                }, extraContent = { if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error) },
            )
            if (backEnabled) removing?.let { entry ->
                KiyoriConfirmDialog(title = stringResource(R.string.agent_material_remove), message = entry.relativePath,
                    busy = busy, destructive = true, onDismiss = { removing = null },
                    onConfirm = { perform { projects.removeMaterial(selected, entry); removing = null } },
                    extraContent = { if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error) })
            }
            if (backEnabled) confirmSource?.let { source ->
                KiyoriConfirmDialog(
                    title = stringResource(R.string.agent_workspace_use),
                    message = stringResource(R.string.agent_workspace_hint) + "\n\n" + source.title + "\n" + source.workspace,
                    busy = busy, onDismiss = { confirmSource = null },
                    extraContent = { if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error) },
                    onConfirm = {
                        perform {
                            val created = createChat(ProjectChatRequest(selected, source))
                            confirmSource = null
                            open(created)
                        }
                    },
                )
            }
            if (backEnabled) adding?.let { source ->
                KiyoriConfirmDialog(
                    title = stringResource(R.string.agent_material_add),
                    message = stringResource(R.string.agent_material_info) + "\n\n" + source.title + "\n" + source.workspace,
                    busy = busy, confirmEnabled = path.isNotBlank(), onDismiss = { adding = null },
                    extraContent = {
                        KiyoriOutlinedTextField(path, { if (it.length <= 240) path = it }, Modifier.fillMaxWidth(),
                            singleLine = true, enabled = !busy, label = { Text(stringResource(R.string.agent_material_path)) })
                        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                    },
                    onConfirm = { perform { tasks.attachMaterial(selected, source, path); adding = null } },
                )
            }
        }
    }
    if (backEnabled) detach?.let { (project, target) ->
        KiyoriConfirmDialog(
            title = target.title,
            message = stringResource(R.string.agent_project_detach_hint) + "\n" + stringResource(R.string.agent_material_info),
            destructive = false,
            busy = busy,
            onDismiss = { detach = null },
            onConfirm = { perform { projects.detach(target.id, project); if (!standalone && target.id == chatId) selectedId = null } },
        )
    }
}

@Composable
private fun ProjectEditor(project: AgentProject?, busy: Boolean, cancel: () -> Unit, onSave: (String, String) -> Unit) {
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
            FlowRow {
                Button(onClick = { onSave(title, instructions) }, enabled = !busy && title.isNotBlank() && !stale) {
                    Text(stringResource(R.string.save))
                }
                TextButton(cancel, enabled = !busy) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

private val ProjectChatSummary.androidDirectory: Boolean
    get() = !workspace.isNullOrBlank() && (workspaceEnv.isNullOrBlank() || workspaceEnv.equals("android", true))

@Composable
internal fun ProjectTaskItem(task: AgentTask, tasks: AgentTaskRepository, title: String?,
    directory: ((String) -> Unit)?, onOpen: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider()
        Text(task.plan.goal, style = MaterialTheme.typography.titleSmall)
        Text(stringResource(task.statusText()), color = MaterialTheme.colorScheme.primary)
        if (title != null) TextButton(onClick = onOpen) { Text(title) }
        DeliveryActions(task, tasks, directory)
    }
}

@Composable
internal fun DeliveryActions(task: AgentTask, tasks: AgentTaskRepository, directory: ((String) -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val plan = task.plan
        if (task.phase == TaskPhase.COMPLETED) plan.comparison?.deliveries?.asReversed()?.forEach { record ->
            key(task.id, record.name) { ReportFile(task, record, tasks, directory) }
        }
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
                        result = if (tasks.deliveryMatches(task)) R.string.agent_project_same else R.string.agent_project_changed
                    } catch (_: ArtifactUnavailable) {
                        result = R.string.agent_task_missing
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        AgentTaskController.reportFailure("delivery check", failure)
                        result = if (failure is TaskConflict) R.string.agent_task_conflict else R.string.agent_task_error
                    } finally {
                        busy = false
                    }
                }
            }) { Text(stringResource(R.string.agent_project_check)) }
            if (directory != null) TextButton(enabled = !busy, onClick = {
                busy = true
                result = 0
                scope.launch {
                    try {
                        directory(tasks.deliveryDirectory(task))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        AgentTaskController.reportFailure("delivery", failure)
                        result = if (failure is TaskConflict) R.string.agent_task_conflict else R.string.agent_task_missing
                    } finally {
                        busy = false
                    }
                }
            }) { Text(stringResource(R.string.agent_material_directory)) }
            if (result != 0) Text(stringResource(result), style = MaterialTheme.typography.bodySmall)
        }
    }
}
