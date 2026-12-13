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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.ui.features.chat.webview.workspace.FileBrowser
import com.kiyori.data.agent.AgentProjectFolder
import com.kiyori.data.agent.ChatPlanBadgeRow
import com.kiyori.data.agent.ChatProjectLink
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.PROJECT_DESCRIPTION_LIMIT
import com.kiyori.data.agent.PROJECT_MAX_FOLDERS
import com.kiyori.data.agent.PROJECT_TITLE_LIMIT
import com.kiyori.data.agent.ProjectCardSummary
import com.kiyori.data.agent.ProjectChatMember
import com.kiyori.data.agent.normalizeProjectFolderPath
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

internal enum class HistoryDrawerMode {
    RECENT,
    PROJECTS,
    ARCHIVED;

    companion object {
        fun parse(raw: String?): HistoryDrawerMode = when (raw?.trim()?.uppercase()) {
            "PROJECTS" -> PROJECTS
            "ARCHIVED" -> ARCHIVED
            else -> RECENT
        }
    }
}

private val PROJECT_TONES = listOf(
    KiyoriSemanticTone.BLUE,
    KiyoriSemanticTone.PURPLE,
    KiyoriSemanticTone.CYAN,
    KiyoriSemanticTone.ORANGE,
    KiyoriSemanticTone.PINK,
    KiyoriSemanticTone.GREEN,
)

internal fun projectToneForId(projectId: String): KiyoriSemanticTone =
    PROJECT_TONES[abs(projectId.hashCode()) % PROJECT_TONES.size]

internal fun workspaceEnvironmentKind(workspaceEnv: String?): WorkspaceEnvKind {
    val env = workspaceEnv?.trim().orEmpty()
    return when {
        env.isEmpty() || env.equals("android", ignoreCase = true) -> WorkspaceEnvKind.ANDROID
        env.equals("linux", ignoreCase = true) -> WorkspaceEnvKind.LINUX
        else -> WorkspaceEnvKind.REMOTE
    }
}

internal enum class WorkspaceEnvKind {
    ANDROID,
    LINUX,
    REMOTE,
}

internal fun WorkspaceEnvKind.icon(): ImageVector = when (this) {
    WorkspaceEnvKind.ANDROID -> Icons.Outlined.PhoneAndroid
    WorkspaceEnvKind.LINUX -> Icons.Outlined.Terminal
    WorkspaceEnvKind.REMOTE -> Icons.Outlined.CloudQueue
}

@Composable
internal fun WorkspaceEnvKind.label(): String = when (this) {
    WorkspaceEnvKind.ANDROID -> stringResource(R.string.workspace_env_android)
    WorkspaceEnvKind.LINUX -> stringResource(R.string.workspace_env_linux)
    WorkspaceEnvKind.REMOTE -> stringResource(R.string.workspace_env_remote)
}

internal fun isLikelyLocalAndroidDirectory(path: String): Boolean {
    val file = File(path)
    return file.isAbsolute && file.exists() && file.isDirectory
}

/**
 * 顶部「最近 | 项目 | 归档」三段式极简切换胶囊（参考 ChatGPT × Codex × Linear）。
 */
@Composable
internal fun HistoryDrawerModeSwitcher(
    mode: HistoryDrawerMode,
    projectCount: Int,
    archivedCount: Int = 0,
    showProjects: Boolean = true,
    onModeChange: (HistoryDrawerMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModeSegment(
                selected = mode == HistoryDrawerMode.RECENT,
                icon = Icons.Outlined.History,
                label = stringResource(R.string.history_mode_recent),
                badgeText = null,
                onClick = { onModeChange(HistoryDrawerMode.RECENT) },
                modifier = Modifier.weight(1f),
            )
            if (showProjects) {
                ModeSegment(
                    selected = mode == HistoryDrawerMode.PROJECTS,
                    icon = Icons.Outlined.FolderOpen,
                    label = stringResource(R.string.history_mode_projects),
                    badgeText = projectCount.takeIf { it > 0 }?.toString(),
                    onClick = { onModeChange(HistoryDrawerMode.PROJECTS) },
                    modifier = Modifier.weight(1f),
                )
            }
            ModeSegment(
                selected = mode == HistoryDrawerMode.ARCHIVED,
                icon = Icons.Outlined.Archive,
                label = stringResource(R.string.history_mode_archived),
                badgeText = archivedCount.takeIf { it > 0 }?.toString(),
                onClick = { onModeChange(HistoryDrawerMode.ARCHIVED) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ModeSegment(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    badgeText: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(KiyoriUiShapes.extraSmall)
            .semantics { this.selected = selected }
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        shape = KiyoriUiShapes.extraSmall,
        color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
        shadowElevation = if (selected) 1.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (badgeText != null) {
                Spacer(modifier = Modifier.width(4.dp))
                Surface(
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

/**
 * 左侧抽屉「项目」视图：
 * 零二级全屏跳转；直接在抽屉内新建/编辑/删除项目（每个项目绑定 1..N 个文件夹绝对路径），
 * 并在每个项目下直接查看、切换、新建或删除对话。
 */
@Composable
internal fun ChatHistoryProjectsPane(
    repository: ConversationWorkspaceRepository,
    currentChatId: String?,
    currentChatWorkspace: String?,
    currentChatBoundToProject: Boolean,
    activeStreamingChatIds: Set<String>,
    planBadgesByChatId: Map<String, ChatPlanBadgeRow>,
    nowMillis: Long,
    searchQuery: String,
    onSelectChat: suspend (String) -> Boolean,
    onCreateProjectChat: suspend (projectId: String) -> String,
    onDeleteChat: suspend (chatId: String) -> Boolean,
    onDeleteProject: suspend (projectId: String, deleteChats: Boolean) -> Boolean,
    onCloseDrawer: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenChatActionSheet: ((member: ProjectChatMember, siblings: List<ProjectChatMember>) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val clipboard = LocalClipboardManager.current
    val openDirectory = LocalOpenProjectDirectory.current

    var expandedProjectIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var editingProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreateSheet by rememberSaveable { mutableStateOf(false) }
    var actionTargetProject by remember { mutableStateOf<ProjectCardSummary?>(null) }
    var deleteTargetProject by remember { mutableStateOf<ProjectCardSummary?>(null) }
    var deleteTargetChat by remember { mutableStateOf<ProjectChatMember?>(null) }
    var chatMenuTarget by remember { mutableStateOf<ProjectChatMember?>(null) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val projectCards by remember(repository, searchQuery) {
        repository.projects.observeProjectSummaries(searchQuery)
            .catch { error ->
                KiyoriLogger.e("ChatHistoryProjectsPane", "Failed to observe projects", error)
                errorMessage = resources.getString(R.string.history_projects_load_failed)
            }
    }.collectAsState(initial = emptyList())

    val foldersByProject by remember(repository) {
        repository.projects.observeAllFolders()
            .catch { KiyoriLogger.e("ChatHistoryProjectsPane", "Failed to observe project folders", it) }
    }.collectAsState(initial = emptyMap())

    val chatsByProject by remember(repository) {
        repository.projects.observeAllProjectChats()
            .catch { KiyoriLogger.e("ChatHistoryProjectsPane", "Failed to observe project chats", it) }
    }.collectAsState(initial = emptyMap())

    // 默认自动展开当前对话所属的项目，或仅有 1 个项目时自动展开
    LaunchedEffect(projectCards, chatsByProject, currentChatId) {
        if (expandedProjectIds.isEmpty() && projectCards.isNotEmpty()) {
            val currentOwner = currentChatId?.let { cid ->
                chatsByProject.entries.firstOrNull { entry -> entry.value.any { it.id == cid } }?.key
            }
            expandedProjectIds = listOfNotNull(currentOwner ?: projectCards.singleOrNull()?.projectId)
        }
    }

    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        errorMessage = null
        scope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                KiyoriLogger.e("ChatHistoryProjectsPane", "Project drawer action failed", error)
                errorMessage = error.message?.takeIf { it.isNotBlank() }
                    ?: resources.getString(R.string.history_project_action_failed)
            } finally {
                busy = false
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 顶部单一主操作：新建项目（保持克制，不堆叠按钮）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { showCreateSheet = true },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CreateNewFolder,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.project_create_action),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (errorMessage != null) {
            HistoryInlineBanner(
                message = errorMessage!!,
                onDismiss = { errorMessage = null },
            )
        }

        if (projectCards.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                KiyoriStateMessage(
                    title = stringResource(
                        if (searchQuery.isNotBlank()) R.string.history_projects_empty_search
                        else R.string.history_projects_empty_title
                    ),
                    description = stringResource(
                        if (searchQuery.isNotBlank()) R.string.history_projects_empty_search_desc
                        else R.string.project_empty_hint
                    ),
                    icon = Icons.Outlined.FolderOpen,
                    action = if (searchQuery.isBlank()) {
                        {
                            FilledTonalButton(
                                onClick = { showCreateSheet = true },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.project_create_action))
                            }
                        }
                    } else null,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(projectCards, key = { it.projectId }) { card ->
                    val expanded = card.projectId in expandedProjectIds
                    val folders = foldersByProject[card.projectId].orEmpty()
                    val members = chatsByProject[card.projectId].orEmpty()
                    DrawerProjectCard(
                        card = card,
                        folders = folders,
                        chats = members,
                        expanded = expanded,
                        currentChatId = currentChatId,
                        activeStreamingChatIds = activeStreamingChatIds,
                        planBadgesByChatId = planBadgesByChatId,
                        nowMillis = nowMillis,
                        busy = busy,
                        onToggleExpand = {
                            expandedProjectIds = if (expanded) {
                                expandedProjectIds - card.projectId
                            } else {
                                expandedProjectIds + card.projectId
                            }
                        },
                        onCreateChat = {
                            runAction {
                                val createdId = onCreateProjectChat(card.projectId)
                                if (card.projectId !in expandedProjectIds) {
                                    expandedProjectIds = expandedProjectIds + card.projectId
                                }
                                if (onSelectChat(createdId)) {
                                    onCloseDrawer()
                                }
                            }
                        },
                        onMoreActions = { actionTargetProject = card },
                        onOpenFolder = { path ->
                            if (openDirectory != null && isLikelyLocalAndroidDirectory(path)) {
                                onCloseDrawer()
                                openDirectory(path)
                            } else {
                                clipboard.setText(AnnotatedString(path))
                                onNotify(resources.getString(R.string.project_path_copied, path))
                            }
                        },
                        onSelectChat = { chatId ->
                            runAction {
                                if (onSelectChat(chatId)) {
                                    onCloseDrawer()
                                }
                            }
                        },
                        onChatMoreActions = { member ->
                            if (onOpenChatActionSheet != null) {
                                onOpenChatActionSheet(member, members)
                            } else {
                                chatMenuTarget = member
                            }
                        },
                    )
                }
            }
        }
    }

    // 新建项目底部抽屉
    if (showCreateSheet) {
        ProjectEditorSheet(
            mode = ProjectEditorMode.Create(
                linkCurrentChatId = currentChatId?.takeIf { !currentChatBoundToProject },
                suggestedPath = currentChatWorkspace,
            ),
            busy = busy,
            onDismiss = { if (!busy) showCreateSheet = false },
            onSubmit = { title, paths, description, linkCurrent ->
                runAction {
                    val created = repository.projects.createProject(
                        title = title,
                        folderPaths = paths,
                        description = description,
                        linkChatId = if (linkCurrent) currentChatId else null,
                    )
                    showCreateSheet = false
                    expandedProjectIds = (expandedProjectIds + created.projectId).distinct()
                    onNotify(resources.getString(R.string.history_project_created, created.title))
                }
            },
        )
    }

    // 编辑项目底部抽屉
    val editingId = editingProjectId
    if (editingId != null) {
        val editingCard = projectCards.firstOrNull { it.projectId == editingId }
        val editingFolders = foldersByProject[editingId].orEmpty().map { it.path }
        if (editingCard != null) {
            ProjectEditorSheet(
                mode = ProjectEditorMode.Edit(
                    projectId = editingCard.projectId,
                    initialTitle = editingCard.title,
                    initialPaths = editingFolders,
                    initialDescription = editingCard.description,
                ),
                busy = busy,
                onDismiss = { if (!busy) editingProjectId = null },
                onSubmit = { title, paths, description, _ ->
                    runAction {
                        val updated = repository.projects.updateProject(
                            projectId = editingCard.projectId,
                            title = title,
                            folderPaths = paths,
                            description = description,
                        )
                        editingProjectId = null
                        onNotify(resources.getString(R.string.project_updated, updated.title))
                    }
                },
            )
        } else {
            LaunchedEffect(editingId) { editingProjectId = null }
        }
    }

    // 项目操作菜单（编辑 / 删除）
    actionTargetProject?.let { target ->
        KiyoriModalBottomDrawer(
            onDismissRequest = { actionTargetProject = null },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = target.title,
                onClose = dismissDrawer,
            ) {
                Text(
                    text = stringResource(R.string.project_card_meta, target.folderCount, target.chatCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    DrawerMenuActionRow(
                        icon = Icons.Outlined.Edit,
                        label = stringResource(R.string.project_edit_action),
                        tone = projectToneForId(target.projectId),
                        onClick = {
                            actionTargetProject = null
                            editingProjectId = target.projectId
                        },
                    )
                    DrawerMenuActionRow(
                        icon = Icons.Outlined.Delete,
                        label = stringResource(R.string.project_delete_action),
                        destructive = true,
                        onClick = {
                            actionTargetProject = null
                            deleteTargetProject = target
                        },
                    )
                }
            }
        }
    }

    // 项目内对话操作菜单（移出项目 / 删除对话）
    chatMenuTarget?.let { member ->
        KiyoriModalBottomDrawer(
            onDismissRequest = { chatMenuTarget = null },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = member.title,
                onClose = dismissDrawer,
            ) {
                Text(
                    text = member.workspace ?: stringResource(R.string.workspace_not_bound),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    DrawerMenuActionRow(
                        icon = Icons.Outlined.LinkOff,
                        label = stringResource(R.string.project_remove_chat_from_project),
                        tone = KiyoriSemanticTone.ORANGE,
                        onClick = {
                            chatMenuTarget = null
                            runAction {
                                repository.projects.unlinkChatFromProject(member.id)
                                onNotify(resources.getString(R.string.project_chat_unlinked))
                            }
                        },
                    )
                    DrawerMenuActionRow(
                        icon = Icons.Outlined.Delete,
                        label = stringResource(R.string.chat_history_delete_chat),
                        destructive = true,
                        enabled = !member.locked,
                        supportingText = if (member.locked) stringResource(R.string.chat_locked_cannot_delete) else null,
                        onClick = {
                            chatMenuTarget = null
                            deleteTargetChat = member
                        },
                    )
                }
            }
        }
    }

    // 删除项目确认弹窗（默认仅删项目与路径绑定，不删真实文件；可选同步删除关联对话）
    deleteTargetProject?.let { target ->
        val projectChats = chatsByProject[target.projectId].orEmpty()
        val deletableCount = projectChats.count { !it.locked }
        var alsoDeleteChats by remember(target.projectId) { mutableStateOf(false) }

        KiyoriConfirmDialog(
            title = stringResource(R.string.project_delete_confirm_title, target.title),
            message = stringResource(R.string.project_delete_confirm_message),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            busy = busy,
            confirmEnabled = !busy,
            extraContent = if (deletableCount > 0) {
                {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.extraSmall)
                            .toggleable(
                                value = alsoDeleteChats,
                                enabled = !busy,
                                role = Role.Checkbox,
                                onValueChange = { alsoDeleteChats = it },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = alsoDeleteChats, onCheckedChange = null, enabled = !busy)
                        Text(
                            text = stringResource(R.string.project_delete_with_chats_option, deletableCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            } else null,
            onDismiss = { if (!busy) deleteTargetProject = null },
            onConfirm = {
                val id = target.projectId
                val title = target.title
                val deleteMembers = alsoDeleteChats
                deleteTargetProject = null
                runAction {
                    onDeleteProject(id, deleteMembers)
                    expandedProjectIds = expandedProjectIds - id
                    onNotify(resources.getString(R.string.project_deleted, title))
                }
            },
        )
    }

    // 删除项目下单个对话确认弹窗
    deleteTargetChat?.let { member ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.chat_history_delete_chat),
            message = stringResource(R.string.project_delete_chat_confirm, member.title),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            busy = busy,
            confirmEnabled = !busy,
            onDismiss = { if (!busy) deleteTargetChat = null },
            onConfirm = {
                val id = member.id
                deleteTargetChat = null
                runAction {
                    onDeleteChat(id)
                }
            },
        )
    }
}

@Composable
private fun DrawerProjectCard(
    card: ProjectCardSummary,
    folders: List<AgentProjectFolder>,
    chats: List<ProjectChatMember>,
    expanded: Boolean,
    currentChatId: String?,
    activeStreamingChatIds: Set<String>,
    planBadgesByChatId: Map<String, ChatPlanBadgeRow>,
    nowMillis: Long,
    busy: Boolean,
    onToggleExpand: () -> Unit,
    onCreateChat: () -> Unit,
    onMoreActions: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onSelectChat: (String) -> Unit,
    onChatMoreActions: (ProjectChatMember) -> Unit,
) {
    val tone = remember(card.projectId) { projectToneForId(card.projectId) }
    val containsCurrent = remember(chats, currentChatId) { currentChatId != null && chats.any { it.id == currentChatId } }
    val borderColor = if (containsCurrent) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = kiyoriSurfaceColors().card,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 卡片头：清晰层级 + 极简 2 个动作（新建对话 + 更多）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = if (expanded) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                    tone = tone,
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.project_card_meta, folders.size, chats.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalIconButton(
                    onClick = onCreateChat,
                    enabled = !busy,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = stringResource(R.string.project_new_chat_in_project, card.title),
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onMoreActions,
                    enabled = !busy,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.project_more_actions, card.title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(18.dp),
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // 项目说明（可选）
                    if (card.description.isNotBlank()) {
                        Text(
                            text = card.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }

                    // 绑定的文件夹绝对路径列表
                    if (folders.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            folders.forEach { folder ->
                                ProjectFolderPathPill(
                                    path = folder.path,
                                    onClick = { onOpenFolder(folder.path) },
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )

                    // 项目下对话列表
                    if (chats.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy, onClick = onCreateChat)
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.project_empty_chats_cta),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            chats.forEach { member ->
                                ProjectDrawerChatRow(
                                    member = member,
                                    selected = member.id == currentChatId,
                                    streaming = member.id in activeStreamingChatIds,
                                    planBadge = planBadgesByChatId[member.id],
                                    nowMillis = nowMillis,
                                    onClick = { onSelectChat(member.id) },
                                    onMore = { onChatMoreActions(member) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectFolderPathPill(
    path: String,
    onClick: () -> Unit,
) {
    val isLocalDir = remember(path) { isLikelyLocalAndroidDirectory(path) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.extraSmall)
            .clickable(onClick = onClick),
        shape = KiyoriUiShapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = path,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (isLocalDir) Icons.AutoMirrored.Outlined.OpenInNew else Icons.Outlined.ContentCopy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

@Composable
private fun ProjectDrawerChatRow(
    member: ProjectChatMember,
    selected: Boolean,
    streaming: Boolean,
    planBadge: ChatPlanBadgeRow?,
    nowMillis: Long,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    val relativeTime = remember(member.updatedAt, nowMillis) {
        if (member.updatedAt <= 0L) ""
        else formatDrawerRelativeTime(member.updatedAt, nowMillis)
    }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0f)
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.extraSmall)
            .clickable(onClick = onClick),
        shape = KiyoriUiShapes.extraSmall,
        color = containerColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (streaming) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = member.title,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (member.pinned) {
                        Icon(
                            imageVector = Icons.Outlined.PushPin,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    if (member.locked) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (relativeTime.isNotEmpty()) {
                        Text(
                            text = relativeTime,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    if (!member.workspace.isNullOrBlank()) {
                        val envKind = workspaceEnvironmentKind(member.workspaceEnv)
                        Icon(
                            imageVector = envKind.icon(),
                            contentDescription = envKind.label(),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    if (planBadge != null && planBadge.totalTasks > 0) {
                        val badgeColors = when {
                            planBadge.blockedCount > 0 -> KiyoriSemanticTone.RED.resolveColors()
                            planBadge.doneTasks >= planBadge.totalTasks -> KiyoriSemanticTone.GREEN.resolveColors()
                            planBadge.inProgressCount > 0 -> KiyoriSemanticTone.BLUE.resolveColors()
                            else -> KiyoriSemanticTone.PURPLE.resolveColors()
                        }
                        Surface(shape = KiyoriUiShapes.extraSmall, color = badgeColors.container) {
                            Text(
                                text = "${planBadge.doneTasks}/${planBadge.totalTasks}",
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColors.icon,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
            IconButton(
                onClick = onMore,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = stringResource(R.string.chat_history_more_actions, member.title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private sealed interface ProjectEditorMode {
    data class Create(
        val linkCurrentChatId: String?,
        val suggestedPath: String?,
    ) : ProjectEditorMode

    data class Edit(
        val projectId: String,
        val initialTitle: String,
        val initialPaths: List<String>,
        val initialDescription: String,
    ) : ProjectEditorMode
}

/**
 * 新建 / 编辑项目底部抽屉：
 * 要求绑定至少一个文件夹绝对路径，支持可视化目录浏览与手动输入任意绝对路径。
 */
@Composable
private fun ProjectEditorSheet(
    mode: ProjectEditorMode,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (title: String, paths: List<String>, description: String, linkCurrentChat: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val initialTitle = when (mode) {
        is ProjectEditorMode.Create -> ""
        is ProjectEditorMode.Edit -> mode.initialTitle
    }
    val initialDescription = when (mode) {
        is ProjectEditorMode.Create -> ""
        is ProjectEditorMode.Edit -> mode.initialDescription
    }
    val initialPaths = when (mode) {
        is ProjectEditorMode.Create -> listOfNotNull(mode.suggestedPath?.let(::normalizeProjectFolderPath))
        is ProjectEditorMode.Edit -> mode.initialPaths
    }

    var title by rememberSaveable(mode) { mutableStateOf(initialTitle) }
    var description by rememberSaveable(mode) { mutableStateOf(initialDescription) }
    val folderPaths = remember(mode) { mutableStateListOf<String>().apply { addAll(initialPaths) } }
    var pathDraft by rememberSaveable(mode) { mutableStateOf("") }
    var pathError by remember { mutableStateOf<String?>(null) }
    var linkCurrent by rememberSaveable(mode) {
        mutableStateOf(mode is ProjectEditorMode.Create && mode.linkCurrentChatId != null)
    }
    var showFolderBrowser by remember { mutableStateOf(false) }

    fun tryAddPath(raw: String): Boolean {
        val normalized = normalizeProjectFolderPath(raw)
        if (normalized == null) {
            pathError = resources.getString(R.string.project_path_invalid_hint)
            return false
        }
        if (normalized in folderPaths) {
            pathError = resources.getString(R.string.project_path_duplicate_hint)
            return false
        }
        if (folderPaths.size >= PROJECT_MAX_FOLDERS) {
            pathError = resources.getString(R.string.project_path_limit_hint, PROJECT_MAX_FOLDERS)
            return false
        }
        folderPaths.add(normalized)
        pathDraft = ""
        pathError = null
        return true
    }

    // 提交时若路径输入框里还有未点击「添加」的合法路径，自动合并加入，减少一次点击摩擦。
    val effectivePaths = remember(folderPaths.toList(), pathDraft) {
        val pending = normalizeProjectFolderPath(pathDraft)
        if (pending != null && pending !in folderPaths && folderPaths.size < PROJECT_MAX_FOLDERS) {
            folderPaths + pending
        } else {
            folderPaths.toList()
        }
    }
    val canSubmit = !busy && title.trim().isNotEmpty() && effectivePaths.isNotEmpty()

    KiyoriModalBottomDrawer(
        onDismissRequest = { if (!busy) onDismiss() },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(
                if (mode is ProjectEditorMode.Create) R.string.project_create_action
                else R.string.project_edit_action
            ),
            onClose = { if (!busy) dismissDrawer() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.project_editor_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KiyoriOutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= PROJECT_TITLE_LIMIT) title = it },
                    label = { Text(stringResource(R.string.project_name_label)) },
                    placeholder = { Text(stringResource(R.string.project_name_placeholder)) },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )

                // 文件夹绝对路径管理区
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.project_folders_label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        TextButton(
                            onClick = { showFolderBrowser = true },
                            enabled = !busy && folderPaths.size < PROJECT_MAX_FOLDERS,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.project_browse_folder))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KiyoriOutlinedTextField(
                            value = pathDraft,
                            onValueChange = {
                                pathDraft = it
                                pathError = null
                            },
                            placeholder = { Text(stringResource(R.string.project_path_placeholder)) },
                            singleLine = true,
                            isError = pathError != null,
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            onClick = { tryAddPath(pathDraft) },
                            enabled = !busy && pathDraft.trim().isNotEmpty(),
                            shape = KiyoriUiShapes.control,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Text(stringResource(R.string.project_add_path_action))
                        }
                    }

                    if (pathError != null) {
                        Text(
                            text = pathError!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else if (folderPaths.isEmpty()) {
                        Text(
                            text = stringResource(R.string.project_folders_required_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (folderPaths.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            folderPaths.forEachIndexed { index, path ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.extraSmall,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = path,
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(
                                            onClick = { folderPaths.removeAt(index) },
                                            enabled = !busy,
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = stringResource(R.string.project_remove_path),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                KiyoriOutlinedTextField(
                    value = description,
                    onValueChange = { if (it.length <= PROJECT_DESCRIPTION_LIMIT) description = it },
                    label = { Text(stringResource(R.string.project_description_optional)) },
                    placeholder = { Text(stringResource(R.string.project_description_placeholder)) },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (mode is ProjectEditorMode.Create && mode.linkCurrentChatId != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.extraSmall)
                            .toggleable(
                                value = linkCurrent,
                                enabled = !busy,
                                role = Role.Checkbox,
                                onValueChange = { linkCurrent = it },
                            )
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = linkCurrent, onCheckedChange = null, enabled = !busy)
                        Text(
                            text = stringResource(R.string.history_create_project_link_current),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(
                        onClick = {
                            if (pathDraft.trim().isNotEmpty() && normalizeProjectFolderPath(pathDraft) == null) {
                                pathError = resources.getString(R.string.project_path_invalid_hint)
                                return@Button
                            }
                            onSubmit(title.trim(), effectivePaths, description.trim(), linkCurrent)
                        },
                        enabled = canSubmit,
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Text(
                            stringResource(
                                if (mode is ProjectEditorMode.Create) R.string.create
                                else R.string.save
                            )
                        )
                    }
                }
            }
        }
    }

    if (showFolderBrowser) {
        Dialog(
            onDismissRequest = { showFolderBrowser = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                FileBrowser(
                    initialPath = folderPaths.lastOrNull()
                        ?.takeIf { isLikelyLocalAndroidDirectory(it) }
                        ?: context.filesDir.absolutePath,
                    onBindWorkspace = { selectedPath, _ ->
                        tryAddPath(selectedPath)
                        showFolderBrowser = false
                    },
                    onCancel = { showFolderBrowser = false },
                )
            }
        }
    }
}

/**
 * 将对话归入项目 / 切换所属项目 / 移出项目的底部抽屉。
 */
@Composable
internal fun AssignChatToProjectSheet(
    chatId: String,
    chatTitle: String,
    currentProjectId: String?,
    currentChatWorkspace: String?,
    repository: ConversationWorkspaceRepository,
    onDismiss: () -> Unit,
    onAssigned: (String) -> Unit,
    onUnlinked: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showQuickCreate by remember { mutableStateOf(false) }

    val projects by remember(repository) {
        repository.projects.observeProjectSummaries("")
            .catch { KiyoriLogger.e("AssignChatToProjectSheet", "Failed to load projects", it) }
    }.collectAsState(initial = emptyList())

    KiyoriModalBottomDrawer(
        onDismissRequest = { if (!busy) onDismiss() },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.history_assign_to_project),
            onClose = { if (!busy) dismissDrawer() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = chatTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (error != null) {
                    HistoryInlineBanner(message = error!!, onDismiss = { error = null })
                }

                if (currentProjectId != null) {
                    OutlinedButton(
                        onClick = {
                            if (busy) return@OutlinedButton
                            busy = true
                            scope.launch {
                                try {
                                    repository.projects.unlinkChatFromProject(chatId)
                                    onDismiss()
                                    onUnlinked()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = e.message ?: resources.getString(R.string.history_project_action_failed)
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.project_remove_chat_from_project))
                    }
                }

                if (projects.isEmpty()) {
                    KiyoriStateMessage(
                        title = stringResource(R.string.history_projects_empty_title),
                        description = stringResource(R.string.project_empty_hint),
                        icon = Icons.Outlined.FolderOpen,
                    )
                } else {
                    projects.forEach { project ->
                        val isCurrent = project.projectId == currentProjectId
                        val tone = projectToneForId(project.projectId)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .clickable(enabled = !busy && !isCurrent) {
                                    busy = true
                                    error = null
                                    scope.launch {
                                        try {
                                            repository.projects.assignChatToProject(chatId, project.projectId)
                                            onDismiss()
                                            onAssigned(project.title)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            error = e.message ?: resources.getString(R.string.history_project_action_failed)
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                            shape = KiyoriUiShapes.control,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                KiyoriSemanticIconBadge(
                                    imageVector = Icons.Outlined.Folder,
                                    tone = tone,
                                    contentDescription = null,
                                    containerSize = 32.dp,
                                    iconSize = 16.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = project.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(R.string.project_card_meta, project.folderCount, project.chatCount),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (isCurrent) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                FilledTonalButton(
                    onClick = { showQuickCreate = true },
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 8.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.project_create_and_assign))
                }
            }
        }
    }

    if (showQuickCreate) {
        ProjectEditorSheet(
            mode = ProjectEditorMode.Create(
                linkCurrentChatId = null,
                suggestedPath = currentChatWorkspace,
            ),
            busy = busy,
            onDismiss = { if (!busy) showQuickCreate = false },
            onSubmit = { title, paths, description, _ ->
                busy = true
                scope.launch {
                    try {
                        val created = repository.projects.createProject(
                            title = title,
                            folderPaths = paths,
                            description = description,
                            linkChatId = chatId,
                        )
                        showQuickCreate = false
                        onDismiss()
                        onAssigned(created.title)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: resources.getString(R.string.history_project_action_failed)
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }
}

private fun formatDrawerRelativeTime(timestampMillis: Long, nowMillis: Long): String {
    val diffSeconds = ((nowMillis - timestampMillis) / 1000L).coerceAtLeast(0L)
    val ldt = LocalDateTime.ofInstant(Instant.ofEpochMilli(timestampMillis), ZoneId.systemDefault())
    val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault())
    return when {
        diffSeconds < 60L -> "${ldt.hour.toString().padStart(2, '0')}:${ldt.minute.toString().padStart(2, '0')}"
        diffSeconds < 3600L -> "${diffSeconds / 60L}m"
        ldt.toLocalDate() == now.toLocalDate() -> "${ldt.hour.toString().padStart(2, '0')}:${ldt.minute.toString().padStart(2, '0')}"
        ldt.year == now.year -> "${ldt.monthValue}/${ldt.dayOfMonth}"
        else -> "${ldt.year}/${ldt.monthValue}/${ldt.dayOfMonth}"
    }
}

@Composable
private fun DrawerMenuActionRow(
    icon: ImageVector,
    label: String,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    destructive: Boolean = false,
    enabled: Boolean = true,
    supportingText: String? = null,
    onClick: () -> Unit,
) {
    val contentAlpha = if (enabled) 1f else 0.45f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KiyoriSemanticIconBadge(
            imageVector = icon,
            tone = if (destructive) KiyoriSemanticTone.RED else tone,
            contentDescription = null,
            containerSize = 34.dp,
            iconSize = 18.dp,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = (if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    .copy(alpha = contentAlpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!supportingText.isNullOrBlank()) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                )
            }
        }
    }
}

/**
 * 左侧抽屉「归档」视图：
 * 集中收纳已归档对话（不污染「最近」和「项目」），支持搜索、一键还原回原项目与原分组、
 * 单条彻底删除以及安全清空所有未锁定归档。
 */
@Composable
internal fun ChatHistoryArchivedPane(
    archivedHistories: List<ChatHistory>,
    currentChatId: String?,
    projectLinksByChatId: Map<String, ChatProjectLink>,
    planBadgesByChatId: Map<String, ChatPlanBadgeRow>,
    nowMillis: Long,
    searchQuery: String,
    onSelectChat: (String) -> Unit,
    onRestoreChat: (ChatHistory) -> Unit,
    onOpenChatActions: (ChatHistory) -> Unit,
    onClearArchived: suspend () -> Pair<Int, Int>,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    var showClearConfirm by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }

    val filtered = remember(archivedHistories, searchQuery, projectLinksByChatId) {
        val term = searchQuery.trim()
        val base = archivedHistories.sortedByDescending {
            it.archivedAt ?: it.updatedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        if (term.isEmpty()) base
        else base.filter { chat ->
            chat.title.contains(term, ignoreCase = true) ||
                projectLinksByChatId[chat.id]?.projectTitle?.contains(term, ignoreCase = true) == true
        }
    }
    val unlockedCount = remember(archivedHistories) { archivedHistories.count { !it.locked } }

    Column(modifier = modifier.fillMaxWidth()) {
        if (archivedHistories.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.chat_history_total_count, filtered.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (unlockedCount > 0) {
                    TextButton(
                        enabled = !clearing,
                        onClick = { showClearConfirm = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.chat_archived_clear_action),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                KiyoriStateMessage(
                    title = if (searchQuery.isNotBlank()) {
                        stringResource(R.string.agent_none)
                    } else {
                        stringResource(R.string.chat_archived_empty_title)
                    },
                    description = if (searchQuery.isNotBlank()) "" else stringResource(R.string.chat_archived_empty_desc),
                    icon = Icons.Outlined.Archive,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { it.id }) { chat ->
                    val projectLink = projectLinksByChatId[chat.id]
                    val planBadge = planBadgesByChatId[chat.id]
                    val selected = chat.id == currentChatId
                    val archivedTs = chat.archivedAt
                        ?: chat.updatedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.control)
                            .clickable { onSelectChat(chat.id) },
                        shape = KiyoriUiShapes.control,
                        color = if (selected) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                        } else {
                            kiyoriSurfaceColors().card
                        },
                        border = BorderStroke(
                            width = 0.6.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = chat.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (chat.locked) {
                                        Icon(
                                            imageVector = Icons.Outlined.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.chat_archived_at_meta,
                                            formatDrawerRelativeTime(archivedTs, nowMillis),
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (projectLink != null) {
                                        val tc = projectToneForId(projectLink.projectId).resolveColors()
                                        Surface(shape = CircleShape, color = tc.container) {
                                            Text(
                                                text = projectLink.projectTitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = tc.icon,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .widthIn(max = 96.dp)
                                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                    if (planBadge != null && planBadge.totalTasks > 0) {
                                        Text(
                                            text = "${planBadge.doneTasks}/${planBadge.totalTasks}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = { onRestoreChat(chat) },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Unarchive,
                                    contentDescription = stringResource(R.string.chat_unarchive_action),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { onOpenChatActions(chat) },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreVert,
                                    contentDescription = stringResource(R.string.chat_history_manage_chat),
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

    if (showClearConfirm) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.chat_archived_clear_confirm_title),
            message = stringResource(R.string.chat_archived_clear_confirm_desc, unlockedCount),
            confirmText = stringResource(R.string.chat_permanent_delete_action),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            busy = clearing,
            confirmEnabled = !clearing,
            onDismiss = { if (!clearing) showClearConfirm = false },
            onConfirm = {
                clearing = true
                scope.launch {
                    try {
                        val (deleted, skippedLocked) = onClearArchived()
                        showClearConfirm = false
                        val msg = if (skippedLocked > 0) {
                            resources.getString(R.string.chat_archived_cleared_with_locked_toast, deleted, skippedLocked)
                        } else {
                            resources.getString(R.string.chat_archived_cleared_toast, deleted)
                        }
                        onNotify(msg)
                    } finally {
                        clearing = false
                    }
                }
            },
        )
    }
}
