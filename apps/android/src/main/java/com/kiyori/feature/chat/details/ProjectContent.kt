package com.kiyori.feature.chat.details

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentProject
import com.kiyori.data.agent.AgentProjectRepository
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.ProjectChatSummary
import com.kiyori.data.agent.ProjectMaterial
import com.kiyori.data.agent.TaskItem
import com.kiyori.data.agent.hasDelivery
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriStatusBadge

@Composable
internal fun ProjectOverview(
    project: AgentProject,
    pending: TaskItem?,
    chats: List<ProjectChatSummary>?,
    fileCount: Int?,
    workspace: ProjectChatSummary?,
    currentChatId: String?,
    loading: Boolean,
    openTask: (AgentTask) -> Unit,
    openChat: (String) -> Unit,
    openFiles: () -> Unit,
    actions: @Composable () -> Unit,
) {
    val openDirectory = LocalOpenProjectDirectory.current
    val green = KiyoriSemanticTone.GREEN.resolveColors()
    WorkspaceOverview(
        main = {
            WorkspaceSectionCard {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    KiyoriStatusBadge(
                        label = stringResource(if (project.archived) R.string.agent_project_archived else R.string.agent_center_active),
                        containerColor =
                            if (project.archived) MaterialTheme.colorScheme.surfaceContainerHighest
                            else green.container,
                        contentColor =
                            if (project.archived) MaterialTheme.colorScheme.onSurfaceVariant
                            else green.icon,
                    )
                    WorkspaceMeta(stringResource(R.string.agent_updated, workspaceTime(project.updatedAt)))
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WorkspaceMetricTile(
                        label = stringResource(R.string.agent_project_chats),
                        value = (chats?.size ?: 0).toString(),
                        icon = Icons.Outlined.Forum,
                        tone = KiyoriSemanticTone.BLUE,
                        modifier = Modifier.weight(1f),
                    )
                    WorkspaceMetricTile(
                        label = stringResource(R.string.agent_materials),
                        value = (fileCount ?: 0).toString(),
                        icon = Icons.Outlined.Description,
                        tone = KiyoriSemanticTone.PURPLE,
                        onClick = openFiles,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (chats?.isEmpty() == true && !project.archived) {
                    WorkspaceMeta(stringResource(R.string.agent_chat_needed))
                }
                actions()
            }

            if (pending != null) {
                WorkspaceHeading(stringResource(R.string.details_priority_task_section))
                WorkspaceTaskRow(pending.task, pending.chatTitle, prominent = true) { openTask(pending.task) }
            }

            if (project.instructions.isNotBlank()) {
                var expanded by rememberSaveable(project.revision) { mutableStateOf(false) }
                var overflow by remember { mutableStateOf(false) }
                WorkspaceHeading(stringResource(R.string.agent_project_guidance))
                WorkspaceSectionCard {
                    SelectionContainer {
                        Text(
                            text = project.instructions,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (expanded) Int.MAX_VALUE else 5,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow },
                        )
                    }
                    if (expanded || overflow) {
                        TextButton({ expanded = !expanded }) {
                            Text(stringResource(if (expanded) R.string.collapse else R.string.expand))
                        }
                    }
                }
            }
        },
        related = {
            if (!chats.isNullOrEmpty()) {
                WorkspaceHeading(stringResource(R.string.agent_project_chats) + " · " + chats.size)
                chats.take(3).forEach { chat ->
                    WorkspaceRow(
                        title = chat.title,
                        icon = Icons.Outlined.ChatBubbleOutline,
                        updated = chat.updatedAt,
                        onClick = { openChat(chat.id) },
                        emphasis = chat.id == currentChatId,
                        tone = if (chat.id == currentChatId) KiyoriSemanticTone.BLUE else null,
                    ) {
                        if (chat.id == currentChatId) {
                            KiyoriStatusBadge(
                                label = stringResource(R.string.agent_project_current),
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        chat.workspace?.let { WorkspaceMeta(it) }
                    }
                }
            }
            if (fileCount != null && chats != null) {
                WorkspaceHeading(stringResource(R.string.workspace))
                WorkspaceSectionCard {
                    WorkspaceRow(
                        title = stringResource(R.string.agent_materials) + " · " + fileCount,
                        icon = Icons.Outlined.FolderOpen,
                        updated = null,
                        onClick = openFiles,
                        emphasis = fileCount > 0,
                        tone = KiyoriSemanticTone.CYAN,
                    ) {
                        WorkspaceMeta(projectWorkspaceLabel(project, workspace))
                    }
                    if (openDirectory != null && workspace?.workspace != null) {
                        FilledTonalButton(onClick = { openDirectory(workspace.workspace) }) {
                            Icon(Icons.Outlined.FolderOpen, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.agent_material_directory))
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun projectWorkspaceLabel(project: AgentProject, workspace: ProjectChatSummary?) =
    when {
        project.workspaceSource == null -> stringResource(R.string.agent_no_workspace)
        workspace == null -> stringResource(R.string.agent_workspace_gone)
        else -> workspace.title + " · " + workspace.workspace
    }

@Composable
internal fun ProjectSettings(
    project: AgentProject,
    workspace: ProjectChatSummary?,
    busy: Boolean,
    edit: () -> Unit,
    choose: () -> Unit,
    clear: () -> Unit,
    toggleArchive: () -> Unit,
) {
    val surfaces = kiyoriSurfaceColors()
    val openDirectory = LocalOpenProjectDirectory.current
    Box(Modifier.fillMaxSize().background(surfaces.groupedPage)) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .wrapContentWidth()
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            WorkspaceSectionCard {
                WorkspaceHeading(stringResource(R.string.agent_project_section))
                WorkspaceMeta(stringResource(R.string.agent_project_privacy))
                if (!project.archived) {
                    FilledTonalButton(edit, enabled = !busy) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.edit))
                    }
                }
            }
            if (!project.archived) {
                WorkspaceSectionCard {
                    WorkspaceHeading(stringResource(R.string.workspace))
                    Text(
                        text = projectWorkspaceLabel(project, workspace),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    WorkspaceMeta(stringResource(R.string.agent_change_source))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(choose, enabled = !busy) {
                            Text(stringResource(R.string.agent_workspace_default))
                        }
                        if (openDirectory != null && workspace?.workspace != null) {
                            FilledTonalButton({ openDirectory(workspace.workspace) }, enabled = !busy) {
                                Icon(Icons.Outlined.FolderOpen, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.agent_material_directory))
                            }
                        }
                        if (project.workspaceSource != null) {
                            TextButton(clear, enabled = !busy) {
                                Text(stringResource(R.string.agent_workspace_clear))
                            }
                        }
                    }
                }
            }
            WorkspaceSectionCard {
                WorkspaceHeading(stringResource(R.string.details_archive_section))
                WorkspaceMeta(stringResource(R.string.agent_archive_hint))
                OutlinedButton(toggleArchive, enabled = !busy) {
                    Icon(
                        if (project.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                        null,
                        Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (project.archived) R.string.agent_project_restore else R.string.agent_project_archive))
                }
            }
        }
    }
}

@Composable
internal fun ProjectChatRow(
    chat: ProjectChatSummary,
    current: Boolean,
    workspace: Boolean,
    archived: Boolean,
    busy: Boolean,
    canAttach: Boolean,
    open: () -> Unit,
    setDefault: () -> Unit,
    attach: () -> Unit,
    unlink: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val openDirectory = LocalOpenProjectDirectory.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        WorkspaceRow(
            title = chat.title,
            icon = Icons.Outlined.ChatBubbleOutline,
            updated = chat.updatedAt,
            onClick = open,
            emphasis = current,
            tone = if (current) KiyoriSemanticTone.BLUE else null,
            trailing = {
                Box {
                    IconButton({ menu = true }, enabled = !busy) {
                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.more) + " · " + chat.title)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (chat.androidDirectory && openDirectory != null && chat.workspace != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.agent_material_directory)) },
                                leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) },
                                enabled = !busy,
                                onClick = {
                                    menu = false
                                    openDirectory(chat.workspace)
                                },
                            )
                        }
                        if (chat.androidDirectory && !archived) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.agent_material_add)) },
                                leadingIcon = { Icon(Icons.Outlined.AttachFile, null) },
                                enabled = canAttach && !busy,
                                onClick = {
                                    menu = false
                                    attach()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(if (current) R.string.agent_project_detach else R.string.agent_unlink))
                            },
                            leadingIcon = { Icon(Icons.Outlined.LinkOff, null) },
                            enabled = !busy,
                            onClick = {
                                menu = false
                                unlink()
                            },
                        )
                    }
                }
            },
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (current) {
                    KiyoriStatusBadge(
                        label = stringResource(R.string.agent_project_current),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                if (workspace) {
                    KiyoriStatusBadge(
                        label = stringResource(R.string.workspace),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Text(
                text = chat.workspace ?: stringResource(R.string.agent_no_workspace),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (chat.androidDirectory && !archived && !workspace) {
                TextButton(
                    onClick = setDefault,
                    enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text(stringResource(R.string.agent_workspace_default))
                }
            }
        }
    }
}

@Composable
internal fun LinkConversationDialog(
    project: AgentProject,
    projects: AgentProjectRepository,
    currentChatId: String?,
    busy: Boolean,
    error: Int,
    clearError: () -> Unit,
    close: () -> Unit,
    link: (ProjectChatSummary) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<ProjectChatSummary?>(null) }
    Dialog({ if (!busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val surfaces = kiyoriSurfaceColors()
        Surface(Modifier.fillMaxSize(), color = surfaces.groupedPage) {
            Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 680.dp).fillMaxWidth()) {
                ConversationPicker(
                    title = R.string.agent_link_existing,
                    prompt = R.string.agent_chat_search,
                    hint = R.string.agent_link_scope,
                    empty = R.string.agent_link_empty,
                    close = close,
                    source = projects::availableChats,
                    id = { it.id },
                ) { chat ->
                    WorkspaceRow(chat.title, Icons.Outlined.ChatBubbleOutline, chat.updatedAt, { selected = chat }) {
                        if (chat.id == currentChatId) WorkspaceMeta(stringResource(R.string.agent_project_current))
                        WorkspaceMeta(chat.workspace ?: stringResource(R.string.agent_no_workspace))
                    }
                }
            }
        }
        selected?.let { chat ->
            KiyoriConfirmDialog(
                title = stringResource(R.string.agent_link_existing),
                message = stringResource(R.string.agent_link_confirm, chat.title, project.title),
                busy = busy,
                onDismiss = {
                    selected = null
                    clearError()
                },
                onConfirm = { link(chat) },
                extraContent = {
                    WorkspaceMeta(chat.workspace ?: stringResource(R.string.agent_no_workspace))
                    if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                },
            )
        }
    }
}

@Composable
internal fun ProjectSourcePicker(
    chats: List<ProjectChatSummary>?,
    dismiss: () -> Unit,
    choose: (ProjectChatSummary) -> Unit,
    manageChats: () -> Unit,
) {
    KiyoriAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.agent_file_source)) },
        text = {
            when {
                chats == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                chats.isEmpty() -> Text(stringResource(R.string.agent_file_source_empty))
                else ->
                    LazyColumn(Modifier.heightIn(max = 400.dp)) {
                        items(chats, key = { it.id }) { chat ->
                            WorkspaceRow(chat.title, Icons.Outlined.FolderOpen, null, { choose(chat) }) {
                                WorkspaceMeta(chat.workspace.orEmpty())
                            }
                        }
                    }
            }
        },
        confirmButton = {
            if (chats?.isEmpty() == true) {
                TextButton(manageChats) { Text(stringResource(R.string.agent_project_chats)) }
            }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun ProjectFiles(
    archived: Boolean,
    materials: List<ProjectMaterial>?,
    recent: List<AgentTask>?,
    byChat: Map<String, ProjectChatSummary>,
    tasks: AgentTaskRepository,
    directory: ((String) -> Unit)?,
    busy: Boolean,
    add: () -> Unit,
    compare: () -> Unit,
    remove: (ProjectMaterial) -> Unit,
    openTask: (AgentTask) -> Unit,
    openChat: (String) -> Unit,
    perform: (suspend () -> Unit) -> Unit,
) {
    val deliveries = remember(recent) { recent.orEmpty().filter { it.hasDelivery } }
    val surfaces = kiyoriSurfaceColors()
    val green = KiyoriSemanticTone.GREEN.resolveColors()
    val orange = KiyoriSemanticTone.ORANGE.resolveColors()
    Box(Modifier.fillMaxSize().background(surfaces.groupedPage)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 780.dp).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                WorkspaceSectionCard {
                    WorkspaceHeading(stringResource(R.string.agent_materials) + (materials?.let { " · " + it.size } ?: ""))
                    WorkspaceMeta(stringResource(R.string.agent_material_info))
                    if (!archived && materials != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (materials.size >= 2) {
                                Button(compare, enabled = !busy) {
                                    Icon(Icons.Outlined.CompareArrows, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.agent_compare))
                                }
                            }
                            if (materials.size < 40) {
                                FilledTonalButton(add, enabled = !busy) {
                                    Icon(Icons.Outlined.AttachFile, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.agent_material_add))
                                }
                            }
                        }
                        if (materials.size >= 40) WorkspaceMeta(stringResource(R.string.agent_material_limit))
                    }
                }
            }
            if (materials == null || recent == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (materials?.isEmpty() == true) {
                item {
                    WorkspaceSectionCard {
                        KiyoriStateMessage(stringResource(R.string.agent_project_no_files), icon = Icons.Outlined.FolderOpen)
                    }
                }
            }
            items(materials.orEmpty(), key = { "material:${it.chatId.length}:${it.chatId}:${it.relativePath}" }) { material ->
                val chat = byChat[material.chatId]
                var result by remember(material, chat) { mutableIntStateOf(0) }
                WorkspaceSectionCard {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WorkspaceGlyph(Icons.Outlined.Description, tone = KiyoriSemanticTone.PURPLE)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(material.relativePath, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            WorkspaceMeta(
                                listOfNotNull(
                                    chat?.title,
                                    material.environment?.ifBlank { null } ?: "Android",
                                    workspaceTime(material.observedAt),
                                ).joinToString(" · "),
                            )
                        }
                    }
                    if (result != 0) {
                        val same = result == R.string.agent_project_same
                        KiyoriStatusBadge(
                            label = stringResource(result),
                            containerColor = if (same) green.container else orange.container,
                            contentColor = if (same) green.icon else orange.icon,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                result = 0
                                perform {
                                    result =
                                        if (tasks.materialMatches(material)) R.string.agent_project_same
                                        else R.string.agent_project_changed
                                }
                            },
                            enabled = !busy,
                        ) { Text(stringResource(R.string.agent_project_check)) }
                        if (directory != null) {
                            TextButton(
                                onClick = { perform { directory(tasks.materialDirectory(material)) } },
                                enabled = !busy,
                            ) {
                                Icon(Icons.Outlined.FolderOpen, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.agent_material_directory))
                            }
                        }
                        if (!archived) {
                            IconButton({ remove(material) }, enabled = !busy) {
                                Icon(Icons.Outlined.LinkOff, stringResource(R.string.agent_material_remove))
                            }
                        }
                    }
                }
            }
            if (deliveries.isNotEmpty()) {
                item {
                    WorkspaceHeading(stringResource(R.string.agent_report_records))
                    WorkspaceMeta(stringResource(R.string.agent_project_recent))
                }
                items(deliveries, key = { "delivery:" + it.id }) { task ->
                    WorkspaceSectionCard {
                        ProjectTaskItem(task, tasks, byChat[task.chatId]?.title, directory) { openChat(task.chatId) }
                        TextButton({ openTask(task) }) { Text(stringResource(R.string.agent_task_tab)) }
                    }
                }
            }
        }
    }
}
