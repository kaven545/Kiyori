package com.kiyori.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentProject
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.ProjectBusy
import com.kiyori.data.agent.ProjectCardSummary
import com.kiyori.data.agent.ProjectChatMember
import com.kiyori.data.agent.ProjectChatRequest
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskFilter
import com.kiyori.data.agent.TaskItem
import com.kiyori.data.agent.TaskPhase
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriStatusBadge
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

/** 历史抽屉双模式：日常对话（Chat）与项目空间（Codex 风格协作工作区）。 */
internal enum class HistoryDrawerMode {
    CHATS,
    PROJECTS,
}

private enum class ProjectDrawerSubView {
    WORKSPACE_TREE,
    TASK_QUEUE,
}

private val PROJECT_CARD_TONES =
    listOf(
        KiyoriSemanticTone.BLUE,
        KiyoriSemanticTone.PURPLE,
        KiyoriSemanticTone.CYAN,
        KiyoriSemanticTone.GREEN,
        KiyoriSemanticTone.ORANGE,
        KiyoriSemanticTone.PINK,
    )

internal fun projectToneForId(projectId: String): KiyoriSemanticTone {
    val index = (projectId.hashCode() and Int.MAX_VALUE) % PROJECT_CARD_TONES.size
    return PROJECT_CARD_TONES[index]
}

/** ChatGPT × Codex 风格的顶部双模式切换胶囊。 */
@Composable
internal fun HistoryDrawerModeSwitcher(
    mode: HistoryDrawerMode,
    projectCount: Int,
    pendingReviewCount: Int,
    onModeChange: (HistoryDrawerMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = colors.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ModeSegmentItem(
                label = stringResource(R.string.history_mode_daily_chats),
                icon = Icons.Outlined.Forum,
                selected = mode == HistoryDrawerMode.CHATS,
                badgeCount = 0,
                highlightBadge = false,
                onClick = { onModeChange(HistoryDrawerMode.CHATS) },
                modifier = Modifier.weight(1f),
            )
            ModeSegmentItem(
                label = stringResource(R.string.history_mode_projects),
                icon = Icons.Outlined.Workspaces,
                selected = mode == HistoryDrawerMode.PROJECTS,
                badgeCount = if (pendingReviewCount > 0) pendingReviewCount else projectCount,
                highlightBadge = pendingReviewCount > 0,
                onClick = { onModeChange(HistoryDrawerMode.PROJECTS) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ModeSegmentItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badgeCount: Int,
    highlightBadge: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val containerColor = if (selected) colors.surface else Color.Transparent
    val contentColor = if (selected) colors.primary else colors.onSurfaceVariant
    Surface(
        modifier =
            modifier
                .heightIn(min = 40.dp)
                .clip(KiyoriUiShapes.small)
                .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        shape = KiyoriUiShapes.small,
        color = containerColor,
        shadowElevation = if (selected) 1.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp).clearAndSetSemantics {},
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (badgeCount > 0) {
                Spacer(modifier = Modifier.width(5.dp))
                Surface(
                    shape = CircleShape,
                    color =
                        if (highlightBadge) colors.primary
                        else if (selected) colors.primaryContainer
                        else colors.surfaceContainerHighest,
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color =
                            if (highlightBadge) colors.onPrimary
                            else if (selected) colors.onPrimaryContainer
                            else colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

/** 抽屉内的 Codex 风格项目空间视图：支持手风琴式展开对话、快速建项、任务队列与文件管理直达。 */
@Composable
internal fun ChatHistoryProjectsPane(
    repository: AgentTaskRepository,
    currentChatId: String?,
    currentChatBoundToProject: Boolean,
    activeStreamingChatIds: Set<String>,
    nowMillis: Long,
    searchQuery: String,
    onSelectChat: suspend (String) -> Boolean,
    onCreateProjectChat: suspend (ProjectChatRequest) -> String,
    onOpenProjectCenter: () -> Unit,
    onOpenProjectDetails: (String) -> Unit,
    onOpenTaskDetails: (taskId: String, chatId: String, projectId: String?) -> Unit,
    onCloseDrawer: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val openDirectory = LocalOpenProjectDirectory.current
    var subView by rememberSaveable { mutableStateOf(ProjectDrawerSubView.WORKSPACE_TREE) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var expandedProjectIds by rememberSaveable { mutableStateOf(setOf<String>()) }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var pendingWorkspaceConfirm by remember { mutableStateOf<Pair<AgentProject, ProjectChatMember>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var inlineError by remember { mutableIntStateOf(0) }

    val projectCards by
        remember(repository, searchQuery, showArchived) {
            repository.projects
                .projectCards(searchQuery, showArchived)
                .catch { AgentTaskController.reportFailure("drawer projects", it) }
        }.collectAsState(initial = null)

    val allMembers by
        remember(repository) {
            repository.projects
                .allProjectChats()
                .catch { AgentTaskController.reportFailure("drawer project chats", it) }
        }.collectAsState(initial = emptyList())

    val openTasks by
        remember(repository, searchQuery) {
            repository
                .page(TaskFilter.ACTION, 0, searchQuery, null)
                .catch { AgentTaskController.reportFailure("drawer tasks", it) }
        }.collectAsState(initial = emptyList())

    val chatsByProject = remember(allMembers) { allMembers.groupBy { it.projectId } }
    val currentProjectId =
        remember(allMembers, currentChatId) {
            if (currentChatId.isNullOrBlank()) null
            else allMembers.firstOrNull { it.id == currentChatId }?.projectId
        }

    fun launchAction(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        inlineError = 0
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AgentTaskController.reportFailure("drawer project action", failure)
                inlineError =
                    when (failure) {
                        is TaskConflict -> R.string.agent_task_conflict
                        is ProjectBusy -> R.string.agent_project_busy
                        else -> R.string.agent_task_error
                    }
            } finally {
                busy = false
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 顶部快捷操作栏：新建项目 + 项目中心 / 任务队列切换
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    inlineError = 0
                    showCreateDialog = true
                },
                enabled = !busy,
                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                shape = KiyoriUiShapes.control,
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(Icons.Outlined.CreateNewFolder, null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.history_new_project_short),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalIconButton(
                onClick = {
                    onCloseDrawer()
                    onOpenProjectCenter()
                },
                modifier = Modifier.size(44.dp),
                shape = KiyoriUiShapes.control,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = stringResource(R.string.history_open_project_hub),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 子视图与状态筛选芯片
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = subView == ProjectDrawerSubView.WORKSPACE_TREE && !showArchived,
                onClick = {
                    subView = ProjectDrawerSubView.WORKSPACE_TREE
                    showArchived = false
                },
                label = { Text(stringResource(R.string.agent_center_active)) },
                leadingIcon =
                    if (subView == ProjectDrawerSubView.WORKSPACE_TREE && !showArchived) {
                        { Icon(Icons.Outlined.Folder, null, Modifier.size(16.dp)) }
                    } else null,
            )
            FilterChip(
                selected = subView == ProjectDrawerSubView.TASK_QUEUE,
                onClick = { subView = ProjectDrawerSubView.TASK_QUEUE },
                label = {
                    val count = openTasks.size
                    Text(
                        if (count > 0) {
                            "${stringResource(R.string.agent_task_tab)} · $count"
                        } else {
                            stringResource(R.string.agent_task_tab)
                        }
                    )
                },
                leadingIcon =
                    if (subView == ProjectDrawerSubView.TASK_QUEUE) {
                        { Icon(Icons.Outlined.Checklist, null, Modifier.size(16.dp)) }
                    } else null,
            )
            FilterChip(
                selected = subView == ProjectDrawerSubView.WORKSPACE_TREE && showArchived,
                onClick = {
                    subView = ProjectDrawerSubView.WORKSPACE_TREE
                    showArchived = true
                },
                label = { Text(stringResource(R.string.agent_project_archived)) },
                leadingIcon =
                    if (subView == ProjectDrawerSubView.WORKSPACE_TREE && showArchived) {
                        { Icon(Icons.Outlined.Archive, null, Modifier.size(16.dp)) }
                    } else null,
            )
        }

        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        if (inlineError != 0) {
            HistoryInlineBanner(
                message = stringResource(inlineError),
                onDismiss = { inlineError = 0 },
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        if (subView == ProjectDrawerSubView.TASK_QUEUE) {
            DrawerTaskQueueList(
                tasks = openTasks,
                onOpenTask = { item ->
                    onCloseDrawer()
                    onOpenTaskDetails(item.task.id, item.task.chatId, item.linkedId)
                },
                onOpenHub = {
                    onCloseDrawer()
                    onOpenProjectCenter()
                },
                modifier = Modifier.weight(1f),
            )
        } else {
            val cards = projectCards
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    cards == null -> {
                        item(key = "projects-loading") {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    cards.isEmpty() -> {
                        item(key = "projects-empty") {
                            KiyoriStateMessage(
                                title =
                                    stringResource(
                                        if (showArchived) R.string.agent_archive_empty
                                        else R.string.agent_empty_projects,
                                    ),
                                description =
                                    if (showArchived) ""
                                    else stringResource(R.string.history_projects_empty_hint),
                                icon =
                                    if (showArchived) Icons.Outlined.Archive
                                    else Icons.Outlined.Workspaces,
                                action =
                                    if (showArchived) {
                                        {
                                            TextButton(onClick = { showArchived = false }) {
                                                Text(stringResource(R.string.agent_center_active))
                                            }
                                        }
                                    } else {
                                        {
                                            Button(onClick = { showCreateDialog = true }) {
                                                Text(stringResource(R.string.history_new_project_short))
                                            }
                                        }
                                    },
                            )
                        }
                    }
                    else -> {
                        items(cards, key = { it.projectId }) { card ->
                            val members = chatsByProject[card.projectId].orEmpty()
                            val defaultWorkspace =
                                members.firstOrNull {
                                    it.id == card.workspaceSource &&
                                        !it.workspace.isNullOrBlank() &&
                                        (it.workspaceEnv.isNullOrBlank() || it.workspaceEnv.equals("android", true))
                                }
                            val isCurrentProject = card.projectId == currentProjectId
                            val isExpanded = card.projectId in expandedProjectIds || isCurrentProject
                            DrawerProjectCard(
                                card = card,
                                members = members,
                                defaultWorkspace = defaultWorkspace,
                                currentChatId = currentChatId,
                                isCurrentProject = isCurrentProject,
                                expanded = isExpanded,
                                activeStreamingChatIds = activeStreamingChatIds,
                                nowMillis = nowMillis,
                                busy = busy,
                                onToggleExpand = {
                                    expandedProjectIds =
                                        if (card.projectId in expandedProjectIds) {
                                            expandedProjectIds - card.projectId
                                        } else {
                                            expandedProjectIds + card.projectId
                                        }
                                },
                                onOpenStudio = {
                                    onCloseDrawer()
                                    onOpenProjectDetails(card.projectId)
                                },
                                onSelectChat = { chatId ->
                                    launchAction {
                                        val ok = onSelectChat(chatId)
                                        if (!ok) inlineError = R.string.chat_selection_failed
                                    }
                                },
                                onNewBlankChat = {
                                    launchAction {
                                        val project = repository.projects.getOrThrow(card.projectId)
                                        val newId = onCreateProjectChat(ProjectChatRequest(project, null))
                                        val ok = onSelectChat(newId)
                                        if (!ok) inlineError = R.string.chat_selection_failed
                                    }
                                },
                                onNewWorkspaceChat =
                                    defaultWorkspace?.let { source ->
                                        {
                                            launchAction {
                                                val project = repository.projects.getOrThrow(card.projectId)
                                                pendingWorkspaceConfirm = project to source
                                            }
                                        }
                                    },
                                onOpenDirectory =
                                    defaultWorkspace?.workspace?.let { dir ->
                                        openDirectory?.let { openDir ->
                                            {
                                                onCloseDrawer()
                                                openDir(dir)
                                            }
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        QuickCreateProjectDialog(
            canLinkCurrentChat = !currentChatId.isNullOrBlank() && !currentChatBoundToProject,
            busy = busy,
            onDismiss = { if (!busy) showCreateDialog = false },
            onCreate = { title, instructions, linkCurrent ->
                launchAction {
                    val created =
                        repository.projects.create(
                            chatId = if (linkCurrent) currentChatId else null,
                            title = title,
                            instructions = instructions,
                        )
                    showCreateDialog = false
                    expandedProjectIds = expandedProjectIds + created.projectId
                    onNotify(created.title)
                }
            },
        )
    }

    pendingWorkspaceConfirm?.let { (project, source) ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.agent_workspace_use),
            message =
                stringResource(R.string.agent_workspace_hint) +
                    "\n\n" +
                    source.title +
                    "\n" +
                    source.workspace.orEmpty(),
            busy = busy,
            onDismiss = { if (!busy) pendingWorkspaceConfirm = null },
            onConfirm = {
                launchAction {
                    val newId = onCreateProjectChat(ProjectChatRequest(project, source.toSummary()))
                    pendingWorkspaceConfirm = null
                    val ok = onSelectChat(newId)
                    if (!ok) inlineError = R.string.chat_selection_failed
                }
            },
        )
    }
}

private suspend fun com.kiyori.data.agent.AgentProjectRepository.getOrThrow(projectId: String): AgentProject =
    project(projectId).firstOrNull() ?: throw TaskConflict()

@Composable
private fun DrawerProjectCard(
    card: ProjectCardSummary,
    members: List<ProjectChatMember>,
    defaultWorkspace: ProjectChatMember?,
    currentChatId: String?,
    isCurrentProject: Boolean,
    expanded: Boolean,
    activeStreamingChatIds: Set<String>,
    nowMillis: Long,
    busy: Boolean,
    onToggleExpand: () -> Unit,
    onOpenStudio: () -> Unit,
    onSelectChat: (String) -> Unit,
    onNewBlankChat: () -> Unit,
    onNewWorkspaceChat: (() -> Unit)?,
    onOpenDirectory: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val tone = remember(card.projectId) { projectToneForId(card.projectId) }
    val toneColors = tone.resolveColors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = if (isCurrentProject) colors.surface else colors.surfaceContainerLow,
        border =
            BorderStroke(
                width = if (isCurrentProject) 1.dp else 0.5.dp,
                color = if (isCurrentProject) colors.primary.copy(alpha = 0.45f) else colors.outlineVariant.copy(alpha = 0.7f),
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 项目头部行
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleExpand)
                        .padding(start = 12.dp, end = 6.dp, top = 11.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = if (card.archived) Icons.Outlined.Archive else Icons.Outlined.FolderOpen,
                    tone = tone,
                    contentDescription = null,
                    containerSize = 36.dp,
                    iconSize = 19.dp,
                    shape = KiyoriUiShapes.control,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = card.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (card.review > 0) {
                            KiyoriStatusBadge(
                                label = stringResource(R.string.agent_center_review) + " ${card.review}",
                                containerColor = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer,
                                leadingIcon = Icons.Outlined.RateReview,
                            )
                        }
                    }
                    Text(
                        text =
                            buildString {
                                append(stringResource(R.string.agent_center_counts, card.chats, card.pending))
                                if (card.materials > 0) {
                                    append(" · ")
                                    append(stringResource(R.string.history_project_materials_short, card.materials))
                                }
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (defaultWorkspace?.workspace != null) {
                        val folderName = remember(defaultWorkspace.workspace) {
                            File(defaultWorkspace.workspace).name.ifBlank { defaultWorkspace.workspace }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Code,
                                contentDescription = null,
                                tint = toneColors.icon,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = folderName,
                                style = MaterialTheme.typography.labelSmall,
                                color = toneColors.icon,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onOpenStudio,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.history_open_project_studio),
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.padding(end = 6.dp).size(18.dp),
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))

                    if (card.instructions.isNotBlank()) {
                        Text(
                            text = card.instructions,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }

                    // 项目内对话树
                    if (members.isEmpty()) {
                        Text(
                            text = stringResource(R.string.agent_chat_needed),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    } else {
                        members.take(6).forEach { member ->
                            val selected = member.id == currentChatId
                            val streaming = member.id in activeStreamingChatIds
                            Surface(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(KiyoriUiShapes.small)
                                        .clickable(enabled = !busy) { onSelectChat(member.id) },
                                shape = KiyoriUiShapes.small,
                                color = if (selected) colors.secondaryContainer else colors.surfaceContainer,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ChatBubbleOutline,
                                        contentDescription = null,
                                        tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Text(
                                                text = member.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (streaming) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(10.dp),
                                                    strokeWidth = 1.5.dp,
                                                    color = colors.primary,
                                                )
                                            }
                                        }
                                        val workspaceTag =
                                            member.workspace?.let { File(it).name.ifBlank { it } }
                                        val metaText =
                                            listOfNotNull(
                                                if (member.updatedAt > 0) {
                                                    historyEpochRelativeTimeLabel(member.updatedAt, nowMillis)
                                                } else null,
                                                workspaceTag,
                                            ).joinToString(" · ")
                                        if (metaText.isNotEmpty()) {
                                            Text(
                                                text = metaText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color =
                                                    if (selected) colors.onSecondaryContainer.copy(alpha = 0.78f)
                                                    else colors.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (members.size > 6) {
                            TextButton(
                                onClick = onOpenStudio,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.history_project_more_chats, members.size - 6),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }

                    // 项目快捷操作条
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (!card.archived) {
                            FilledTonalButton(
                                onClick = onNewBlankChat,
                                enabled = !busy,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 34.dp),
                            ) {
                                Icon(Icons.Outlined.Add, null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.new_conversation),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            if (onNewWorkspaceChat != null) {
                                TextButton(
                                    onClick = onNewWorkspaceChat,
                                    enabled = !busy,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.heightIn(min = 34.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.history_new_workspace_chat_short),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                        }
                        if (onOpenDirectory != null) {
                            TextButton(
                                onClick = onOpenDirectory,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 34.dp),
                            ) {
                                Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.history_open_files_short),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                        TextButton(
                            onClick = onOpenStudio,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 34.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.history_open_project_studio),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerTaskQueueList(
    tasks: List<TaskItem>,
    onOpenTask: (TaskItem) -> Unit,
    onOpenHub: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (tasks.isEmpty()) {
            item(key = "drawer-tasks-empty") {
                KiyoriStateMessage(
                    title = stringResource(R.string.agent_no_project_tasks),
                    description = stringResource(R.string.agent_task_intro),
                    icon = Icons.AutoMirrored.Outlined.Assignment,
                    action = {
                        FilledTonalButton(onClick = onOpenHub) {
                            Text(stringResource(R.string.history_open_project_hub))
                        }
                    },
                )
            }
        } else {
            items(tasks, key = { it.task.id }) { item ->
                val task = item.task
                val isReview = task.phase == TaskPhase.REVIEW
                val accepted = task.plan.steps.count { it.acceptedRun != null }
                val total = task.plan.steps.size.coerceAtLeast(1)
                Surface(
                    onClick = { onOpenTask(item) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.card,
                    color = if (isReview) colors.primaryContainer.copy(alpha = 0.35f) else colors.surfaceContainerLow,
                    border =
                        BorderStroke(
                            width = if (isReview) 1.dp else 0.5.dp,
                            color = if (isReview) colors.primary.copy(alpha = 0.45f) else colors.outlineVariant.copy(alpha = 0.7f),
                        ),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            KiyoriStatusBadge(
                                label = stringResource(task.drawerStatusText()),
                                containerColor =
                                    when (task.phase) {
                                        TaskPhase.REVIEW, TaskPhase.RUNNING -> colors.primaryContainer
                                        TaskPhase.BLOCKED, TaskPhase.UNKNOWN -> colors.errorContainer
                                        else -> colors.secondaryContainer
                                    },
                                contentColor =
                                    when (task.phase) {
                                        TaskPhase.REVIEW, TaskPhase.RUNNING -> colors.onPrimaryContainer
                                        TaskPhase.BLOCKED, TaskPhase.UNKNOWN -> colors.onErrorContainer
                                        else -> colors.onSecondaryContainer
                                    },
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = "$accepted / ${task.plan.steps.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = task.plan.goal,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        LinearProgressIndicator(
                            progress = { accepted.toFloat() / total },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(KiyoriUiShapes.extraSmall),
                        )
                        Text(
                            text =
                                listOfNotNull(
                                    item.projectTitle ?: stringResource(R.string.agent_center_unbound),
                                    item.chatTitle,
                                ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 抽屉内快速新建项目底部抽屉，支持可选将当前对话同步归入该项目。 */
@Composable
private fun QuickCreateProjectDialog(
    canLinkCurrentChat: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (title: String, instructions: String, linkCurrent: Boolean) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var instructions by rememberSaveable { mutableStateOf("") }
    var linkCurrent by rememberSaveable { mutableStateOf(canLinkCurrentChat) }
    val valid = title.isNotBlank() && title.length <= 80 && instructions.length <= 1600

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        confirmDismiss = { !busy },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.history_new_project_short),
            onClose = dismissDrawer,
            scrollableContent = false,
            footer = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = dismissDrawer, enabled = !busy) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(
                        onClick = { onCreate(title, instructions, linkCurrent && canLinkCurrentChat) },
                        enabled = valid && !busy,
                    ) {
                        Text(stringResource(R.string.create))
                    }
                }
            },
        ) {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KiyoriOutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 80) title = it },
                    label = { Text(stringResource(R.string.agent_project_title)) },
                    singleLine = true,
                    enabled = !busy,
                    supportingText = { Text("${title.length} / 80") },
                    modifier = Modifier.fillMaxWidth(),
                )
                KiyoriOutlinedTextField(
                    value = instructions,
                    onValueChange = { if (it.length <= 1600) instructions = it },
                    label = { Text(stringResource(R.string.agent_project_instructions)) },
                    minLines = 2,
                    maxLines = 5,
                    enabled = !busy,
                    supportingText = { Text("${instructions.length} / 1600") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (canLinkCurrentChat) {
                    Surface(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .toggleable(
                                    value = linkCurrent,
                                    enabled = !busy,
                                    role = Role.Checkbox,
                                    onValueChange = { linkCurrent = it },
                                ),
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Checkbox(checked = linkCurrent, onCheckedChange = null, enabled = !busy)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.history_link_current_chat_on_create),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = stringResource(R.string.history_link_current_chat_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.agent_project_privacy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** 从日常对话管理菜单直接把某条对话归入项目。 */
@Composable
internal fun AssignChatToProjectSheet(
    chatId: String,
    chatTitle: String,
    repository: AgentTaskRepository,
    onDismiss: () -> Unit,
    onLinked: (projectTitle: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val activeProjects by
        remember(repository) {
            repository.projects
                .observe()
                .catch { AgentTaskController.reportFailure("assign project list", it) }
        }.collectAsState(initial = emptyList())
    val selectable = remember(activeProjects) { activeProjects.filterNot { it.archived } }
    var busy by remember { mutableStateOf(false) }
    var errorRes by remember { mutableIntStateOf(0) }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        confirmDismiss = { !busy },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.history_assign_to_project),
            onClose = dismissDrawer,
            scrollableContent = false,
        ) {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = chatTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (errorRes != 0) {
                    Text(
                        text = stringResource(errorRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (selectable.isEmpty()) {
                    KiyoriStateMessage(
                        title = stringResource(R.string.agent_empty_projects),
                        description = stringResource(R.string.agent_center_empty),
                        icon = Icons.Outlined.FolderOpen,
                    )
                } else {
                    selectable.forEach { project ->
                        val tone = projectToneForId(project.projectId)
                        Surface(
                            onClick = {
                                if (busy) return@Surface
                                busy = true
                                errorRes = 0
                                scope.launch {
                                    try {
                                        repository.projects.link(chatId, project)
                                        onLinked(project.title)
                                        dismissDrawer()
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        AgentTaskController.reportFailure("assign chat project", failure)
                                        errorRes =
                                            when (failure) {
                                                is ProjectBusy -> R.string.agent_project_busy
                                                is TaskConflict -> R.string.agent_task_conflict
                                                else -> R.string.agent_task_error
                                            }
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy,
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                KiyoriSemanticIconBadge(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    tone = tone,
                                    contentDescription = null,
                                    containerSize = 36.dp,
                                    iconSize = 18.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = project.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (project.instructions.isNotBlank()) {
                                        Text(
                                            text = project.instructions,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun AgentTask.drawerStatusText(): Int =
    when (phase) {
        TaskPhase.READY -> R.string.agent_task_ready
        TaskPhase.RUNNING -> R.string.agent_task_running
        TaskPhase.STOPPING -> R.string.agent_task_stopping
        TaskPhase.PAUSED -> R.string.agent_task_paused
        TaskPhase.REVIEW -> R.string.agent_task_review
        TaskPhase.COMPLETED -> R.string.agent_task_done
        TaskPhase.CANCELLED -> R.string.agent_task_cancelled
        TaskPhase.UNKNOWN -> R.string.agent_task_unknown
        TaskPhase.BLOCKED -> R.string.agent_task_blocked
    }

internal fun historyEpochRelativeTimeLabel(epochMillis: Long, nowMillis: Long): String {
    val diffMinutes = ((nowMillis - epochMillis) / 60_000L).coerceAtLeast(0L)
    return when {
        diffMinutes < 1 -> "刚刚"
        diffMinutes < 60 -> "${diffMinutes} 分钟前"
        diffMinutes < 24 * 60 -> "${diffMinutes / 60} 小时前"
        diffMinutes < 7 * 24 * 60 -> "${diffMinutes / (24 * 60)} 天前"
        else -> "${diffMinutes / (24 * 60)} 天前"
    }
}
