package com.kiyori.feature.chat.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.kiyori.ui.components.KiyoriStateMessage
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
    linkedProjectId: String? = null,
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
    var selectedId by rememberSaveable(initialProjectId) { mutableStateOf((initialProjectId ?: linkedProjectId)?.ifEmpty { null }) }
    var settings by rememberSaveable(selectedId) { mutableStateOf(false) }
    var editing by rememberSaveable(initialProjectId) { mutableStateOf(initialProjectId == "") }
    var detach by remember(chatId, selectedId) { mutableStateOf<Pair<AgentProject, ProjectChatSummary>?>(null) }

    fun back() {
        if (busy) return
        error = 0
        when {
            editing -> Unit // 编辑弹窗单独处理草稿与返回。
            settings -> settings = false
            standalone -> onBack()
            selectedId != null && selectedId != linkedProjectId -> selectedId = null
            else -> onBack()
        }
    }
    BackHandler(enabled = backEnabled && detach == null) { back() }
    if (standalone && backEnabled && (settings || busy || editing)) {
        com.kiyori.ui.components.RegisterRouteBackGuard {
            when {
                busy || editing -> false
                settings -> { settings = false; false }
                else -> true
            }
        }
    }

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

    val detail = selectedId
    val model by key(chatId, detail, refresh) {
        remember {
            val source = detail?.let(projects::project) ?: flowOf(null)
            combine(source, chatId?.let(projects::membership) ?: flowOf(null)) { project, member ->
                project to member
            }.checked()
        }.collectAsState(initial = null)
    }
    val selected = model?.first
    val member = model?.second
    val browserState = rememberSaveableStateHolder()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 1080.dp).fillMaxWidth()) {
            if (!standalone || selected != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!standalone) IconButton(::back, enabled = !busy) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                    }
                    Text(selected?.title ?: stringResource(R.string.agent_project_section),
                        Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (selected != null) IconToggleButton(settings, { settings = it }, enabled = !busy) {
                        Icon(if (settings) Icons.Outlined.Close else Icons.Outlined.Settings, stringResource(R.string.settings))
                    }
                }
            }
            if (error != 0 && !editing) Text(stringResource(error), Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.error)
            if (loadFailed || (model != null && detail != null && selected == null)) {
                Box(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                    WorkspaceProblem(stringResource(if (loadFailed) R.string.agent_task_error else R.string.agent_task_conflict)) {
                        loadFailed = false
                        refresh++
                    }
                }
                return@Column
            }
            if (model == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            if (editing && backEnabled) {
                ProjectEditor(selected, standalone, busy, error, cancel = {
                    editing = false
                    error = 0
                    if (standalone && selectedId == null) onBack()
                }) { title, instructions ->
                    perform {
                        selectedId = if (selected == null) projects.create(if (standalone) null else chatId, title, instructions).projectId
                        else projects.change(selected, title, instructions).projectId
                        settings = false
                    }
                }
            }
            if (selected == null) {
                if (!standalone) browserState.SaveableStateProvider("chooser") {
                    ProjectBrowser(tasks, open = { selectedId = it; error = 0 },
                        create = if (member == null && chatId != null) ({ editing = true }) else null,
                        memberId = member?.projectId, embedded = true)
                }
                return@Column
            }
            key(selected.projectId) {
                val id = selected.projectId
                val chats by remember(id, refresh) { projects.chats(id).checked() }.collectAsState(initial = null)
                val materials by remember(id, refresh) { projects.materials(id).checked() }.collectAsState(initial = null)
                val workspace = chats?.firstOrNull { it.id == selected.workspaceSource && it.androidDirectory }
                var confirmSource by remember(selected.revision) { mutableStateOf<ProjectChatSummary?>(null) }
                var choosingSource by rememberSaveable(selected.revision) { mutableStateOf(false) }
                var adding by rememberSaveable(selected.revision) { mutableStateOf<ProjectChatSummary?>(null) }
                var path by rememberSaveable(adding?.id) { mutableStateOf("") }
                val directory = com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory.current
                var area by rememberSaveable(id) { mutableStateOf(ProjectArea.HOME) }
                val areaState = rememberSaveableStateHolder()
                var creating by rememberSaveable(id) { mutableStateOf(false) }
                var linking by rememberSaveable(selected.revision) { mutableStateOf(false) }
                var query by rememberSaveable(id) { mutableStateOf("") }
                var linkedChat by rememberSaveable(id) { mutableStateOf<String?>(null) }
                var archive by remember(selected) { mutableStateOf(false) }
                var removing by remember(selected) { mutableStateOf<com.kiyori.data.agent.ProjectMaterial?>(null) }
                var comparing by remember(selected) { mutableStateOf(false) }
                val byChat = remember(chats) { chats.orEmpty().associateBy { it.id } }
                fun view(task: AgentTask) {
                    if (busy) return
                    if (openTask != null) openTask(task) else perform { open(task.chatId) }
                }
                val canCreate = !selected.archived && openTask != null && !chats.isNullOrEmpty()
                val link: (() -> Unit)? = if (chatId != null && member == null && !selected.archived) ({
                    perform { projects.link(chatId, selected) }
                }) else null

                @Composable fun chatActions(includeTask: Boolean = false) {
                    if (selected.archived) return
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Button({ perform { open(createChat(ProjectChatRequest(selected))) } }, enabled = !busy) {
                            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.new_conversation))
                        }
                        if (includeTask && canCreate) FilledTonalButton({ creating = true }, enabled = !busy) {
                            Icon(Icons.Outlined.Checklist, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.agent_task_new))
                        }
                        if (workspace != null) OutlinedButton({ confirmSource = workspace }, enabled = !busy) {
                            Text(stringResource(R.string.agent_workspace_use))
                        }
                        if (includeTask && link != null) TextButton(link, enabled = !busy) {
                            Text(stringResource(R.string.agent_project_link))
                        }
                        if (!includeTask || (chats?.isEmpty() == true && link == null)) {
                            OutlinedButton({ error = 0; linking = true }, enabled = !busy) {
                                Icon(Icons.Outlined.AddLink, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.agent_link_existing))
                            }
                        }
                    }
                }

                if (!settings) WorkspaceTabs(ProjectArea.entries, area, { stringResource(it.label) }) { area = it }
                areaState.SaveableStateProvider(if (settings) "settings" else area.name) {
                    when {
                        settings -> ProjectSettings(selected, workspace, busy,
                            edit = { editing = true },
                            choose = { settings = false; area = ProjectArea.CHATS },
                            clear = { perform { projects.setWorkspaceSource(selected, null) } },
                            toggleArchive = {
                                if (selected.archived) perform { projects.change(selected, archived = false) }
                                else archive = true
                            })
                        area == ProjectArea.HOME -> {
                            // 最近 40 项只用于资料页的交付记录。概览与全队列按同一优先级查找，避免旧待验收被新历史挤掉。
                            val queue by remember(id, refresh) {
                                tasks.projectPriority(id).checked()
                            }.collectAsState(initial = null)
                            val pending = queue?.firstOrNull()?.takeUnless { it.task.terminal }
                            ProjectOverview(selected, pending, chats, materials?.size, workspace, chatId,
                                loading = chats == null || queue == null || materials == null,
                                openTask = ::view, openChat = { perform { open(it) } },
                                openFiles = { area = ProjectArea.FILES },
                                actions = { chatActions(includeTask = true) })
                        }
                        area == ProjectArea.TASKS -> TaskBrowser(tasks, id,
                            create = if (canCreate && !busy) ({ creating = true }) else null,
                            open = { view(it.task) },
                            addChat = if (!selected.archived && chats?.isEmpty() == true) ({ area = ProjectArea.CHATS }) else null)
                        area == ProjectArea.CHATS -> {
                            val entries = remember(chats, query) {
                                val term = query.trim()
                                chats.orEmpty().filter { it.title.contains(term, ignoreCase = true) ||
                                    it.workspace?.contains(term, ignoreCase = true) == true }
                            }
                            Column(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
                                if (!chats.isNullOrEmpty() || query.isNotEmpty()) {
                                    Box(Modifier.padding(top = 8.dp)) { WorkspaceSearch(query, R.string.agent_chat_search) { query = it } }
                                }
                                val state = key(query) { rememberLazyListState() }
                                LaunchedEffect(linkedChat, entries) {
                                    val target = linkedChat ?: return@LaunchedEffect
                                    val index = entries.indexOfFirst { it.id == target }
                                    if (index >= 0) {
                                        // 列表第零项是新建与关联操作，等待 Room 返回实际成员后再定位。
                                        state.scrollToItem(index + 1)
                                        linkedChat = null
                                    }
                                }
                                LazyColumn(state = state,
                                    contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
                                    item { chatActions() }
                                    if (chats == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                                    else if (entries.isEmpty()) item {
                                        if (query.isNotBlank()) ResetResults { query = "" }
                                        else KiyoriStateMessage(stringResource(R.string.chat_history_empty_title), icon = Icons.Outlined.ChatBubbleOutline)
                                    }
                                    items(entries, key = { "chat:" + it.id }) { chat ->
                                        ProjectChatRow(chat, chat.id == chatId, chat == workspace, selected.archived,
                                            busy, canAttach = materials?.size?.let { it < 40 } == true,
                                            open = { perform { open(chat.id) } },
                                            setDefault = { perform { projects.setWorkspaceSource(selected, chat) } },
                                            attach = { adding = chat }, unlink = { detach = selected to chat })
                                    }
                                }
                            }
                        }
                        else -> {
                            val recent by remember(id, refresh) { tasks.recent(id).checked() }.collectAsState(initial = null)
                            ProjectFiles(selected.archived, materials, recent, byChat, tasks, directory, busy,
                                add = { choosingSource = true }, compare = { comparing = true }, remove = { removing = it },
                                openTask = ::view, openChat = { perform { open(it) } }, perform = ::perform)
                        }
                    }
                }
                if (backEnabled && choosingSource && !selected.archived) {
                    ProjectSourcePicker(chats?.filter { it.androidDirectory }, dismiss = { choosingSource = false },
                        choose = { choosingSource = false; adding = it },
                        manageChats = { choosingSource = false; area = ProjectArea.CHATS })
                }
                if (backEnabled && comparing && !selected.archived) {
                    key(materials, selected) {
                        CompareSources(selected, materials.orEmpty(), byChat, tasks, controller,
                            dismiss = { comparing = false }, created = { comparing = false; view(it) })
                    }
                }
                if (backEnabled && creating && !selected.archived && openTask != null) {
                    NewTaskDialog(tasks, id, { creating = false }) { creating = false; view(it.task) }
                }
                if (backEnabled && linking && !selected.archived) {
                    LinkConversationDialog(selected, projects, chatId, busy, error,
                        clearError = { error = 0 }, close = { linking = false; error = 0 }) { target ->
                        perform {
                            projects.link(target.id, selected, target)
                            linking = false
                            query = ""
                            linkedChat = target.id
                            area = ProjectArea.CHATS
                        }
                    }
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
    }
    if (backEnabled) detach?.let { (project, target) ->
        KiyoriConfirmDialog(
            title = target.title,
            message = stringResource(R.string.agent_project_detach_hint) + "\n" + stringResource(R.string.agent_material_info),
            destructive = true,
            busy = busy,
            onDismiss = { detach = null },
            onConfirm = { perform { projects.detach(target.id, project); if (!standalone && target.id == chatId) selectedId = null } },
        )
    }
}

@Composable
private fun ProjectEditor(
    project: AgentProject?, standalone: Boolean, busy: Boolean, error: Int,
    cancel: () -> Unit, onSave: (String, String) -> Unit,
) {
    val initialTitle = rememberSaveable { project?.title.orEmpty() }
    val initialInstructions = rememberSaveable { project?.instructions.orEmpty() }
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var instructions by rememberSaveable { mutableStateOf(initialInstructions) }
    var discard by rememberSaveable { mutableStateOf(false) }
    val dirty = title != initialTitle || instructions != initialInstructions
    // 保存时仍比较打开编辑器时的版本，不允许观察流刷新后覆盖别人已提交的修订。
    val originalRevision by rememberSaveable { mutableStateOf(project?.revision) }
    val stale = originalRevision != project?.revision
    fun close() {
        if (busy) return
        if (dirty) discard = true else cancel()
    }
    Dialog(::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 640.dp).fillMaxWidth()
                .padding(horizontal = 16.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(when {
                        project != null -> R.string.edit
                        standalone -> R.string.agent_center_new
                        else -> R.string.agent_project_create
                    }), style = MaterialTheme.typography.headlineSmall)
                    KiyoriOutlinedTextField(
                        title, { title = it }, Modifier.fillMaxWidth(),
                        singleLine = true, enabled = !busy, label = { Text(stringResource(R.string.agent_project_title)) },
                        isError = title.length > 80, supportingText = { Text("${title.length} / 80") },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Next),
                    )
                    KiyoriOutlinedTextField(
                        instructions, { instructions = it }, Modifier.fillMaxWidth(),
                        minLines = 4, maxLines = 8, enabled = !busy,
                        isError = instructions.length > 1600, supportingText = { Text("${instructions.length} / 1600") },
                        label = { Text(stringResource(R.string.agent_project_instructions)) },
                    )
                    WorkspaceMeta(stringResource(R.string.agent_project_privacy))
                    if (stale || error != 0) Text(stringResource(if (stale) R.string.agent_task_conflict else error),
                        color = MaterialTheme.colorScheme.error)
                }
                HorizontalDivider()
                FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                    TextButton(::close, enabled = !busy) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = { onSave(title, instructions) },
                        enabled = !busy && title.isNotBlank() && title.length <= 80 &&
                            instructions.length <= 1600 && dirty && !stale) {
                        Text(stringResource(if (busy) R.string.processing else R.string.save))
                    }
                }
            }
        }
        if (discard) DiscardWorkspaceChanges(cancel) { discard = false }
    }
}

internal val ProjectChatSummary.androidDirectory: Boolean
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
