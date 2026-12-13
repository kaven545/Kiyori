package com.kiyori.feature.chat.details

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.data.agent.*
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriStateMessage

@Composable
internal fun ProjectOverview(
    project: AgentProject, pending: TaskItem?, chats: List<ProjectChatSummary>?, fileCount: Int?,
    workspace: ProjectChatSummary?, currentChatId: String?, loading: Boolean,
    openTask: (AgentTask) -> Unit, openChat: (String) -> Unit, openFiles: () -> Unit,
    actions: @Composable () -> Unit,
) {
    WorkspaceOverview(main = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (project.archived) R.string.agent_project_archived else R.string.agent_center_active),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            WorkspaceMeta(stringResource(R.string.agent_updated, workspaceTime(project.updatedAt)))
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (pending != null) {
            WorkspaceTaskRow(pending.task, pending.chatTitle, prominent = true) { openTask(pending.task) }
        }
        if (chats?.isEmpty() == true && !project.archived) WorkspaceMeta(stringResource(R.string.agent_chat_needed))
        actions()
        if (project.instructions.isNotBlank()) {
            var expanded by rememberSaveable(project.revision) { mutableStateOf(false) }
            var overflow by remember { mutableStateOf(false) }
            WorkspaceHeading(stringResource(R.string.agent_project_guidance))
            SelectionContainer {
                Text(project.instructions, style = MaterialTheme.typography.bodyLarge,
                    maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
            }
            if (expanded || overflow) TextButton({ expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.collapse else R.string.expand))
            }
        }
    }, related = {
        if (!chats.isNullOrEmpty()) {
            WorkspaceHeading(stringResource(R.string.agent_project_chats) + " · " + chats.size)
            chats.take(3).forEach { chat ->
                WorkspaceRow(chat.title, Icons.Outlined.ChatBubbleOutline, chat.updatedAt, { openChat(chat.id) },
                    emphasis = chat.id == currentChatId) {
                    if (chat.id == currentChatId) WorkspaceMeta(stringResource(R.string.agent_project_current))
                }
            }
        }
        if (fileCount != null && chats != null) {
            WorkspaceHeading(stringResource(R.string.workspace))
            WorkspaceRow(stringResource(R.string.agent_materials) + " · " + fileCount,
                Icons.Outlined.FolderOpen, null, openFiles, emphasis = fileCount > 0) {
                WorkspaceMeta(projectWorkspaceLabel(project, workspace))
            }
        }
    })
}

@Composable
private fun projectWorkspaceLabel(project: AgentProject, workspace: ProjectChatSummary?) = when {
    project.workspaceSource == null -> stringResource(R.string.agent_no_workspace)
    workspace == null -> stringResource(R.string.agent_workspace_gone)
    else -> workspace.title + " · " + workspace.workspace
}

@Composable
internal fun ProjectSettings(
    project: AgentProject, workspace: ProjectChatSummary?, busy: Boolean,
    edit: () -> Unit, choose: () -> Unit, clear: () -> Unit, toggleArchive: () -> Unit,
) {
    Column(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 700.dp).fillMaxWidth()
        .verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        WorkspaceHeading(stringResource(R.string.agent_project_section))
        WorkspaceMeta(stringResource(R.string.agent_project_privacy))
        if (!project.archived) {
            FilledTonalButton(edit, enabled = !busy) {
                Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.edit))
            }
            HorizontalDivider()
            WorkspaceHeading(stringResource(R.string.workspace))
            Text(projectWorkspaceLabel(project, workspace))
            WorkspaceMeta(stringResource(R.string.agent_change_source))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(choose, enabled = !busy) { Text(stringResource(R.string.agent_workspace_default)) }
                if (project.workspaceSource != null) TextButton(clear, enabled = !busy) {
                    Text(stringResource(R.string.agent_workspace_clear))
                }
            }
        }
        HorizontalDivider()
        WorkspaceMeta(stringResource(R.string.agent_archive_hint))
        OutlinedButton(toggleArchive, enabled = !busy) {
            Icon(if (project.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (project.archived) R.string.agent_project_restore else R.string.agent_project_archive))
        }
    }
}

@Composable
internal fun ProjectChatRow(
    chat: ProjectChatSummary, current: Boolean, workspace: Boolean, archived: Boolean, busy: Boolean,
    canAttach: Boolean, open: () -> Unit, setDefault: () -> Unit, attach: () -> Unit, unlink: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    WorkspaceRow(chat.title, Icons.Outlined.ChatBubbleOutline, chat.updatedAt, open, emphasis = current, trailing = {
        Box {
            IconButton({ menu = true }, enabled = !busy) {
                Icon(Icons.Outlined.MoreVert, stringResource(R.string.more) + " · " + chat.title)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (chat.androidDirectory && !archived) DropdownMenuItem(
                    text = { Text(stringResource(R.string.agent_material_add)) },
                    leadingIcon = { Icon(Icons.Outlined.AttachFile, null) },
                    enabled = canAttach && !busy, onClick = { menu = false; attach() })
                DropdownMenuItem(text = {
                    Text(stringResource(if (current) R.string.agent_project_detach else R.string.agent_unlink))
                }, leadingIcon = { Icon(Icons.Outlined.LinkOff, null) }, enabled = !busy, onClick = { menu = false; unlink() })
            }
        }
    }) {
        if (current) Text(stringResource(R.string.agent_project_current), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary)
        Text(chat.workspace ?: stringResource(R.string.agent_no_workspace), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (workspace) Text(stringResource(R.string.workspace), color = MaterialTheme.colorScheme.primary)
    }
    if (chat.androidDirectory && !archived && !workspace) {
        TextButton(setDefault, enabled = !busy, modifier = Modifier.padding(start = 42.dp)) {
            Text(stringResource(R.string.agent_workspace_default))
        }
    }
}

@Composable
internal fun LinkConversationDialog(
    project: AgentProject, projects: AgentProjectRepository, currentChatId: String?, busy: Boolean,
    error: Int, clearError: () -> Unit, close: () -> Unit, link: (ProjectChatSummary) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<ProjectChatSummary?>(null) }
    Dialog({ if (!busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 640.dp).fillMaxWidth()) {
                ConversationPicker(
                    R.string.agent_link_existing, R.string.agent_chat_search, R.string.agent_link_scope,
                    R.string.agent_link_empty, close, source = projects::availableChats, id = { it.id },
                ) { chat ->
                    WorkspaceRow(chat.title, Icons.Outlined.ChatBubbleOutline, chat.updatedAt, { selected = chat }) {
                        if (chat.id == currentChatId) WorkspaceMeta(stringResource(R.string.agent_project_current))
                        WorkspaceMeta(chat.workspace ?: stringResource(R.string.agent_no_workspace))
                    }
                }
            }
        }
        selected?.let { chat ->
            KiyoriConfirmDialog(title = stringResource(R.string.agent_link_existing),
                message = stringResource(R.string.agent_link_confirm, chat.title, project.title),
                busy = busy, onDismiss = { selected = null; clearError() }, onConfirm = { link(chat) },
                extraContent = {
                    WorkspaceMeta(chat.workspace ?: stringResource(R.string.agent_no_workspace))
                    if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                })
        }
    }
}

@Composable
internal fun ProjectSourcePicker(
    chats: List<ProjectChatSummary>?, dismiss: () -> Unit, choose: (ProjectChatSummary) -> Unit, manageChats: () -> Unit,
) {
    KiyoriAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.agent_file_source)) },
        text = {
            when {
                chats == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                chats.isEmpty() -> Text(stringResource(R.string.agent_file_source_empty))
                else -> LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(chats, key = { it.id }) { chat ->
                        WorkspaceRow(chat.title, Icons.Outlined.FolderOpen, null, { choose(chat) }) {
                            WorkspaceMeta(chat.workspace.orEmpty())
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (chats?.isEmpty() == true) TextButton(manageChats) { Text(stringResource(R.string.agent_project_chats)) }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun ProjectFiles(
    archived: Boolean, materials: List<ProjectMaterial>?, recent: List<AgentTask>?, byChat: Map<String, ProjectChatSummary>,
    tasks: AgentTaskRepository, directory: ((String) -> Unit)?, busy: Boolean,
    add: () -> Unit, compare: () -> Unit, remove: (ProjectMaterial) -> Unit,
    openTask: (AgentTask) -> Unit, openChat: (String) -> Unit, perform: (suspend () -> Unit) -> Unit,
) {
    val deliveries = remember(recent) { recent.orEmpty().filter { it.hasDelivery } }
    LazyColumn(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 760.dp).fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            WorkspaceHeading(stringResource(R.string.agent_materials) + (materials?.let { " · " + it.size } ?: ""))
            WorkspaceMeta(stringResource(R.string.agent_material_info))
        }
        if (!archived && materials != null) item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (materials.size >= 2) Button(compare, enabled = !busy) { Text(stringResource(R.string.agent_compare)) }
                if (materials.size < 40) FilledTonalButton(add, enabled = !busy) {
                    Icon(Icons.Outlined.AttachFile, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.agent_material_add))
                }
            }
            if (materials.size >= 40) WorkspaceMeta(stringResource(R.string.agent_material_limit))
        }
        if (materials == null || recent == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (materials?.isEmpty() == true) item {
            KiyoriStateMessage(stringResource(R.string.agent_project_no_files), icon = Icons.Outlined.FolderOpen)
        }
        items(materials.orEmpty(), key = { "material:${it.chatId.length}:${it.chatId}:${it.relativePath}" }) { material ->
            val chat = byChat[material.chatId]
            var result by remember(material, chat) { mutableIntStateOf(0) }
            HorizontalDivider()
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                WorkspaceGlyph(Icons.Outlined.Description)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(material.relativePath, style = MaterialTheme.typography.titleMedium)
                    WorkspaceMeta(listOfNotNull(chat?.title, material.environment?.ifBlank { null } ?: "Android",
                        workspaceTime(material.observedAt)).joinToString(" · "))
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton({
                    result = 0
                    perform {
                        result = if (tasks.materialMatches(material)) R.string.agent_project_same
                            else R.string.agent_project_changed
                    }
                }, enabled = !busy) { Text(stringResource(R.string.agent_project_check)) }
                if (directory != null) TextButton({
                    perform { directory(tasks.materialDirectory(material)) }
                }, enabled = !busy) { Text(stringResource(R.string.agent_material_directory)) }
                if (!archived) IconButton({ remove(material) }, enabled = !busy) {
                    Icon(Icons.Outlined.LinkOff, stringResource(R.string.agent_material_remove))
                }
            }
            if (result != 0) Text(stringResource(result), style = MaterialTheme.typography.bodySmall)
        }
        if (deliveries.isNotEmpty()) item {
            WorkspaceHeading(stringResource(R.string.agent_report_records))
            WorkspaceMeta(stringResource(R.string.agent_project_recent))
        }
        items(deliveries, key = { "delivery:" + it.id }) { task ->
            ProjectTaskItem(task, tasks, byChat[task.chatId]?.title, directory) { openChat(task.chatId) }
            TextButton({ openTask(task) }) { Text(stringResource(R.string.agent_task_tab)) }
        }
    }
}
