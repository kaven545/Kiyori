package com.kiyori.feature.chat.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Pending
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TipsAndUpdates
import androidx.compose.material.icons.outlined.Token
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ConversationAuditEntity
import com.ai.assistance.operit.ui.features.chat.webview.workspace.FileBrowser
import com.kiyori.data.agent.AgentProjectFolder
import com.kiyori.data.agent.ChatGoal
import com.kiyori.data.agent.ChatPlanSnapshot
import com.kiyori.data.agent.ChatTask
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.ConversationWorkspaceSnapshot
import com.kiyori.data.agent.GOAL_DETAILS_LIMIT
import com.kiyori.data.agent.GOAL_TITLE_LIMIT
import com.kiyori.data.agent.GoalStatus
import com.kiyori.data.agent.PROJECT_DESCRIPTION_LIMIT
import com.kiyori.data.agent.PROJECT_MAX_FOLDERS
import com.kiyori.data.agent.PROJECT_TITLE_LIMIT
import com.kiyori.data.agent.PlanAuthor
import com.kiyori.data.agent.TASK_NOTE_LIMIT
import com.kiyori.data.agent.TASK_TITLE_LIMIT
import com.kiyori.data.agent.normalizeProjectFolderPath
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.storage.WorkspaceEnvironment
import com.kiyori.platform.storage.WorkspaceEnvironmentKind
import com.kiyori.ui.chat.SubagentUiStatus
import com.kiyori.ui.chat.subagentActivitySummary
import com.kiyori.ui.chat.subagentStatusCounts
import com.kiyori.ui.chat.subagentUiStatus
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStatusBadge
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * 顶栏「对话详情」中的工作台首页。
 * 严格绑定当前对话，将「项目 · 工作区 · 目标（Goal） · 任务（AI 规划）」凝聚为 3 张洁净的现代卡片。
 */
@Composable
internal fun ConversationWorkbench(
    chatId: String?,
    runtimeCard: @Composable (String) -> Unit,
    repository: ConversationWorkspaceRepository?,
    messages: List<ChatMessage>,
    model: String?,
    audit: ConversationAuditEntity?,
    chatTitle: String? = null,
    chatCreatedAtMillis: Long? = null,
    chatUpdatedAtMillis: Long? = null,
    chatPinned: Boolean = false,
    chatLocked: Boolean = false,
    chatArchived: Boolean = false,
    onRenameChat: (suspend (String) -> Unit)? = null,
    onOpenWorkspace: (() -> Unit)?,
    onUnbindWorkspace: (suspend (workspace: String, env: String?) -> Unit)?,
    onSwitchWorkspace: (suspend (workspace: String, env: String?) -> Unit)? = null,
    onSelectSubagentChat: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val clipboard = LocalClipboardManager.current
    val openDirectory = LocalOpenProjectDirectory.current

    var actionError by remember(chatId) { mutableStateOf<String?>(null) }
    var copiedFeedback by remember(chatId) { mutableStateOf(false) }
    var busy by remember(chatId) { mutableStateOf(false) }

    var showRenameDialog by remember(chatId) { mutableStateOf(false) }
    var showProjectPicker by remember(chatId) { mutableStateOf(false) }
    var showGoalEditor by remember(chatId) { mutableStateOf(false) }
    var editingTask by remember(chatId) { mutableStateOf<ChatTask?>(null) }
    var showAddTaskSheet by remember(chatId) { mutableStateOf(false) }
    var confirmClearGoal by remember(chatId) { mutableStateOf(false) }
    var confirmClearPlan by remember(chatId) { mutableStateOf(false) }
    var confirmUnbindWorkspace by remember(chatId) { mutableStateOf<Pair<String, String?>?>(null) }

    val observedSnapshot by remember(chatId, repository) {
        if (chatId.isNullOrBlank() || repository == null) flowOf(null)
        else repository.observeWorkspaceSnapshot(chatId).catch {
            KiyoriLogger.e("ConversationWorkbench", "Failed to observe workspace snapshot", it)
            actionError = resources.getString(R.string.workbench_load_failed)
        }
    }.collectAsState(initial = null)
    val snapshot = observedSnapshot?.takeIf { it.chatId == chatId }
    val planModeEnabled by remember(chatId, repository) {
        if (chatId.isNullOrBlank() || repository == null) flowOf(false)
        else repository.observePlanModeEnabled(chatId).catch { emit(false) }
    }.collectAsState(initial = false)
    LaunchedEffect(chatId, planModeEnabled) {
        if (!chatId.isNullOrBlank()) {
            com.kiyori.runtime.extensions.plugins.planmode.NativePlanModePlugin
                .updateCachedState(chatId, planModeEnabled)
        }
    }

    fun runMutation(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        actionError = null
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                KiyoriLogger.e("ConversationWorkbench", "Workbench mutation failed", e)
                actionError = e.message?.takeIf { it.isNotBlank() }
                    ?: resources.getString(R.string.history_project_action_failed)
            } finally {
                busy = false
            }
        }
    }

    val totalMessages = remember(messages) { messages.count { it.sender == "user" || it.sender == "ai" } }
    val totalTokens = remember(messages) { resolveConversationTotalTokens(messages) }

    val defaultRoots = remember(context) {
        runCatching { KiyoriArtifactStoragePolicy.roots(context) }
            .getOrElse {
                KiyoriArtifactStoragePolicy.Roots(
                    android = "/storage/emulated/0/Download/Kiyori/workspace",
                    linux = "/workspace",
                )
            }
    }

    WorkspaceOverview(
        main = {
            if (actionError != null) {
                WorkspaceProblem(actionError!!, R.string.close) { actionError = null }
            }

            // 卡片 1：对话概览（标题点击即改名 + 状态标识 + 核心元信息胶囊）
            ConversationInfoHeaderCard(
                title = chatTitle?.takeIf { it.isNotBlank() } ?: stringResource(R.string.new_conversation),
                model = model,
                totalMessages = totalMessages,
                totalTokens = totalTokens,
                audit = audit,
                createdAtMillis = chatCreatedAtMillis,
                updatedAtMillis = chatUpdatedAtMillis,
                pinned = chatPinned,
                locked = chatLocked,
                archived = chatArchived,
                canRename = onRenameChat != null && !busy,
                onEditTitle = { showRenameDialog = true },
            )

            // 卡片 1.5：Codex 引擎运行态与线程控制卡（仅当前对话启用/绑定 Codex 时呈现）
            if (!chatId.isNullOrBlank()) {
                runtimeCard(chatId)
            }

            WorkspaceSectionCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                // 卡片 2：项目与路径（聚焦项目归属与绑定目录，右上角仅保留 1 个轻量入口）
                ProjectPathsCard(
                    snapshot = snapshot,
                    defaultAndroidRoot = defaultRoots.android,
                    canEditProject = !chatId.isNullOrBlank() && repository != null,
                    busy = busy,
                    copiedFeedback = copiedFeedback,
                    onPickProject = { showProjectPicker = true },
                    openDirectory = openDirectory,
                    onCopyPath = { path ->
                        clipboard.setText(AnnotatedString(path))
                        copiedFeedback = true
                    },
                    onSwitchWorkspace = if (onSwitchWorkspace != null) {
                        { targetPath, targetEnv ->
                            runMutation {
                                copiedFeedback = false
                                onSwitchWorkspace(targetPath, WorkspaceEnvironment.normalize(targetEnv))
                            }
                        }
                    } else null,
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f))
                RuntimeEnvironmentCard(
                    snapshot = snapshot,
                    defaultAndroidRoot = defaultRoots.android,
                    defaultLinuxRoot = defaultRoots.linux,
                    busy = busy,
                    onOpenWorkspace = onOpenWorkspace,
                    onSwitchWorkspace = if (onSwitchWorkspace != null) {
                        { targetPath, targetEnv ->
                            runMutation {
                                copiedFeedback = false
                                onSwitchWorkspace(targetPath, WorkspaceEnvironment.normalize(targetEnv))
                            }
                        }
                    } else null,
                    onRequestUnbindWorkspace = { ws, env ->
                        confirmUnbindWorkspace = ws to env
                    },
                    canUnbindWorkspace = onUnbindWorkspace != null,
                )
            }

            // 卡片 4：计划模式（独立紧凑单行开关卡，零多余按键）
            if (!chatId.isNullOrBlank() && repository != null) {
                WorkspaceSectionCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    PlanModeCard(
                        enabled = planModeEnabled,
                        busy = busy,
                        onToggle = { next ->
                            runMutation {
                                com.kiyori.runtime.extensions.plugins.planmode.NativePlanModePlugin
                                    .setPlanModeEnabled(context, chatId, next)
                            }
                        },
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f))
                    WorkbenchSubagentCard(
                        chatId = chatId,
                        busy = busy,
                        onToggle = { next ->
                            runMutation {
                                com.kiyori.runtime.extensions.plugins.subagent.NativeSubagentPlugin
                                    .setSubagentModeEnabled(context, chatId, next)
                            }
                        },
                        onSelectChat = onSelectSubagentChat,
                    )
                }
            }
        },
        related = {
            // 卡片 5：任务目标（Goal）—— 空态自动折叠为单行轻卡，有目标时点击正文即可编辑
            GoalCard(
                goal = snapshot?.plan?.goal,
                hasTasks = (snapshot?.plan?.totalTasks ?: 0) > 0,
                editable = !chatId.isNullOrBlank() && repository != null,
                busy = busy,
                onEditGoal = { showGoalEditor = true },
                onToggleComplete = { goal ->
                    val cid = chatId ?: return@GoalCard
                    val repo = repository ?: return@GoalCard
                    val next = if (goal.goalStatus == GoalStatus.COMPLETED) GoalStatus.ACTIVE else GoalStatus.COMPLETED
                    runMutation { repo.updateGoalStatus(cid, next, PlanAuthor.USER) }
                },
                onClearGoal = { confirmClearGoal = true },
                onClearCompletedPlan = { confirmClearPlan = true },
            )

            // 卡片 6：任务规划（Tasks）—— 只绑定当前对话，由 AI 自主拆解与动态更新
            TasksPlanCard(
                plan = snapshot?.plan ?: ChatPlanSnapshot(chatId.orEmpty()),
                editable = !chatId.isNullOrBlank() && repository != null,
                busy = busy,
                onAddTask = { showAddTaskSheet = true },
                onCycleStatus = { task ->
                    val repo = repository ?: return@TasksPlanCard
                    val next = when (task.taskStatus) {
                        ChatTaskStatus.PENDING -> ChatTaskStatus.IN_PROGRESS
                        ChatTaskStatus.IN_PROGRESS -> ChatTaskStatus.DONE
                        ChatTaskStatus.DONE -> ChatTaskStatus.PENDING
                        ChatTaskStatus.BLOCKED -> ChatTaskStatus.IN_PROGRESS
                        ChatTaskStatus.SKIPPED -> ChatTaskStatus.PENDING
                    }
                    runMutation { repo.updateTask(task.taskId, status = next) }
                },
                onEditTask = { editingTask = it },
                onDeleteTask = { task ->
                    val repo = repository ?: return@TasksPlanCard
                    runMutation { repo.deleteTask(task.taskId) }
                },
                onClearFinished = {
                    val cid = chatId ?: return@TasksPlanCard
                    val repo = repository ?: return@TasksPlanCard
                    runMutation { repo.clearFinishedTasks(cid) }
                },
            )
        },
    )

    if (showRenameDialog && onRenameChat != null) {
        var titleDraft by remember(chatId, chatTitle) { mutableStateOf(chatTitle.orEmpty()) }
        KiyoriAlertDialog(
            onDismissRequest = { if (!busy) showRenameDialog = false },
            title = { Text(stringResource(R.string.edit_title)) },
            text = {
                KiyoriOutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    enabled = !busy,
                    label = { Text(stringResource(R.string.edit_title)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = !busy && titleDraft.trim().isNotEmpty(),
                    onClick = {
                        val trimmed = titleDraft.trim()
                        showRenameDialog = false
                        if (trimmed != chatTitle?.trim()) {
                            runMutation { onRenameChat(trimmed) }
                        }
                    },
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showRenameDialog = false },
                    enabled = !busy,
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // 选择/切换/新建项目底部抽屉
    if (showProjectPicker && !chatId.isNullOrBlank() && repository != null) {
        WorkbenchProjectPickerSheet(
            chatId = chatId,
            currentProjectId = snapshot?.projectWithFolders?.project?.projectId,
            currentWorkspace = snapshot?.workspace,
            repository = repository,
            onDismiss = { showProjectPicker = false },
        )
    }

    // 设定 / 编辑目标（Goal）底部抽屉
    if (showGoalEditor && !chatId.isNullOrBlank() && repository != null) {
        GoalEditorSheet(
            existing = snapshot?.plan?.goal,
            busy = busy,
            onDismiss = { if (!busy) showGoalEditor = false },
            onSave = { title, details, status ->
                runMutation {
                    repository.setGoal(
                        chatId = chatId,
                        title = title,
                        details = details,
                        status = status,
                        author = PlanAuthor.USER,
                    )
                    showGoalEditor = false
                }
            },
        )
    }

    // 添加任务底部抽屉
    if (showAddTaskSheet && !chatId.isNullOrBlank() && repository != null) {
        TaskItemEditorSheet(
            existing = null,
            busy = busy,
            onDismiss = { if (!busy) showAddTaskSheet = false },
            onSave = { title, note, status ->
                runMutation {
                    repository.addTask(
                        chatId = chatId,
                        title = title,
                        note = note,
                        status = status,
                        author = PlanAuthor.USER,
                    )
                    showAddTaskSheet = false
                }
            },
            onDelete = null,
        )
    }

    // 编辑单个任务底部抽屉
    editingTask?.let { task ->
        if (repository != null) {
            TaskItemEditorSheet(
                existing = task,
                busy = busy,
                onDismiss = { if (!busy) editingTask = null },
                onSave = { title, note, status ->
                    runMutation {
                        repository.updateTask(
                            taskId = task.taskId,
                            title = title,
                            note = note,
                            status = status,
                        )
                        editingTask = null
                    }
                },
                onDelete = {
                    runMutation {
                        repository.deleteTask(task.taskId)
                        editingTask = null
                    }
                },
            )
        }
    }

    if (confirmClearGoal && !chatId.isNullOrBlank() && repository != null) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.workbench_goal_clear_title),
            message = stringResource(R.string.workbench_goal_clear_message),
            confirmText = stringResource(R.string.workbench_clear_action),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            onDismiss = { confirmClearGoal = false },
            onConfirm = {
                confirmClearGoal = false
                runMutation { repository.clearGoal(chatId) }
            },
        )
    }

    if (confirmClearPlan && !chatId.isNullOrBlank() && repository != null) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.workbench_clear_action),
            message = stringResource(R.string.workbench_goal_clear_message),
            confirmText = stringResource(R.string.workbench_clear_action),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            onDismiss = { confirmClearPlan = false },
            onConfirm = {
                confirmClearPlan = false
                runMutation { repository.clearPlan(chatId) }
            },
        )
    }

    confirmUnbindWorkspace?.let { (ws, env) ->
        if (onUnbindWorkspace != null) {
            KiyoriConfirmDialog(
                title = stringResource(R.string.workbench_workspace_unbind_title),
                message = stringResource(R.string.workbench_workspace_unbind_message, ws),
                confirmText = stringResource(R.string.workbench_unbind_action),
                dismissText = stringResource(R.string.cancel),
                onDismiss = { confirmUnbindWorkspace = null },
                onConfirm = {
                    confirmUnbindWorkspace = null
                    runMutation { onUnbindWorkspace(ws, env) }
                },
            )
        }
    }
}

@Composable
private fun ConversationInfoHeaderCard(
    title: String,
    model: String?,
    totalMessages: Int,
    totalTokens: Long,
    audit: ConversationAuditEntity?,
    createdAtMillis: Long?,
    updatedAtMillis: Long?,
    pinned: Boolean,
    locked: Boolean,
    archived: Boolean,
    canRename: Boolean,
    onEditTitle: () -> Unit,
) {
    val hasAuditWarning =
        audit != null && audit.completenessStatus !in setOf("COMPLETE", "IN_PROGRESS")

    WorkspaceSectionCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KiyoriUiShapes.small)
                .then(if (canRename) Modifier.clickable(onClick = onEditTitle) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.Forum,
                tone = KiyoriSemanticTone.BLUE,
                contentDescription = null,
                containerSize = 36.dp,
                iconSize = 19.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (pinned || locked || archived) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (pinned) {
                            val c = KiyoriSemanticTone.PURPLE.resolveColors()
                            KiyoriStatusBadge(
                                label = stringResource(R.string.chat_history_pinned_state),
                                containerColor = c.container,
                                contentColor = c.icon,
                            )
                        }
                        if (locked) {
                            val c = KiyoriSemanticTone.ORANGE.resolveColors()
                            KiyoriStatusBadge(
                                label = stringResource(R.string.chat_history_locked_state),
                                containerColor = c.container,
                                contentColor = c.icon,
                            )
                        }
                        if (archived) {
                            val c = KiyoriSemanticTone.CYAN.resolveColors()
                            KiyoriStatusBadge(
                                label = stringResource(R.string.history_mode_archived),
                                containerColor = c.container,
                                contentColor = c.icon,
                            )
                        }
                    }
                }
            }
            if (canRename) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = stringResource(R.string.edit_title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        val hasAnyMeta = !model.isNullOrBlank() ||
            totalMessages > 0 ||
            totalTokens > 0L ||
            (audit != null && audit.eventCount > 0) ||
            updatedAtMillis != null ||
            createdAtMillis != null
        if (hasAnyMeta) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!model.isNullOrBlank()) {
                    WorkbenchInfoPill(
                        icon = Icons.Outlined.AutoAwesome,
                        label = model,
                        tone = KiyoriSemanticTone.PURPLE,
                    )
                }
                if (totalMessages > 0) {
                    WorkbenchInfoPill(
                        icon = Icons.Outlined.Forum,
                        label = stringResource(R.string.workbench_meta_messages, totalMessages),
                        tone = KiyoriSemanticTone.BLUE,
                    )
                }
                if (totalTokens > 0L) {
                    WorkbenchInfoPill(
                        icon = Icons.Outlined.Token,
                        label = stringResource(R.string.workbench_meta_tokens, formatCompactNumber(totalTokens)),
                        tone = KiyoriSemanticTone.CYAN,
                    )
                }
                if (audit != null && audit.eventCount > 0) {
                    WorkbenchInfoPill(
                        icon = if (hasAuditWarning) Icons.Outlined.ErrorOutline else Icons.Outlined.History,
                        label = stringResource(R.string.workbench_meta_audit_events, audit.eventCount),
                        tone = if (hasAuditWarning) KiyoriSemanticTone.RED else KiyoriSemanticTone.GREEN,
                    )
                }
                val timestamp = updatedAtMillis ?: createdAtMillis
                if (timestamp != null && timestamp > 0L) {
                    WorkbenchInfoPill(
                        icon = Icons.Outlined.Schedule,
                        label = workspaceTime(timestamp),
                        tone = null,
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkbenchInfoPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tone: KiyoriSemanticTone?,
) {
    val containerColor = tone?.resolveColors()?.container ?: androidx.compose.ui.graphics.Color.Transparent
    val contentColor = tone?.resolveColors()?.icon ?: MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = KiyoriUiShapes.pill,
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ProjectPathsCard(
    snapshot: ConversationWorkspaceSnapshot?,
    defaultAndroidRoot: String,
    canEditProject: Boolean,
    busy: Boolean,
    copiedFeedback: Boolean,
    onPickProject: () -> Unit,
    openDirectory: ((String) -> Unit)?,
    onCopyPath: (String) -> Unit,
    onSwitchWorkspace: ((path: String, env: String?) -> Unit)?,
) {
    val projectWithFolders = snapshot?.projectWithFolders
    val projectFolders = projectWithFolders?.folders.orEmpty()
    val workspacePath = snapshot?.workspace?.takeIf { it.isNotBlank() }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = if (projectWithFolders != null) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                tone = projectWithFolders?.let { detailsProjectTone(it.project.projectId) } ?: KiyoriSemanticTone.BLUE,
                contentDescription = null,
                containerSize = 34.dp,
                iconSize = 18.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = projectWithFolders?.project?.title ?: "项目路径",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        projectWithFolders != null -> "已绑定 ${projectFolders.size} 个目录 · 点击切换当前焦点"
                        workspacePath != null -> "项目外临时工作目录"
                        else -> "未关联项目 · 使用默认工作区"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (canEditProject) {
                TextButton(
                    onClick = onPickProject,
                    enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = when {
                            projectWithFolders != null -> stringResource(R.string.workbench_switch_action)
                            workspacePath != null -> "关联项目"
                            else -> stringResource(R.string.workbench_bind_project_action)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        if (projectFolders.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                projectFolders.forEachIndexed { index, folder ->
                    val isActive = workspacePath != null &&
                        workspacePath.trimEnd('/') == folder.path.trimEnd('/')
                    WorkbenchProjectFolderRow(
                        folder = folder,
                        projectTitle = projectWithFolders?.project?.title.orEmpty(),
                        isSingleFolder = projectFolders.size == 1,
                        isPrimary = index == 0,
                        isActive = isActive,
                        enabled = !busy,
                        onSelectFocus = {
                            if (!isActive && onSwitchWorkspace != null) {
                                onSwitchWorkspace(folder.path, WorkspaceEnvironment.inferForPath(folder.path))
                            }
                        },
                        folderNumber = index + 1,
                        openDirectory = openDirectory,
                        onCopyPath = onCopyPath,
                    )
                }
            }
        } else {
            val shownPath = workspacePath ?: defaultAndroidRoot
            Surface(
                shape = KiyoriUiShapes.control,
                color = com.kiyori.design.theme.kiyoriMistBackdropColors().sunkenFill,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onCopyPath(shownPath) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = shownPath,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = if (workspacePath != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (copiedFeedback) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.workbench_workspace_copy_path),
                        tint = if (copiedFeedback) KiyoriSemanticTone.GREEN.resolveColors().icon else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RuntimeEnvironmentCard(
    snapshot: ConversationWorkspaceSnapshot?,
    defaultAndroidRoot: String,
    defaultLinuxRoot: String,
    busy: Boolean,
    onOpenWorkspace: (() -> Unit)?,
    onSwitchWorkspace: ((path: String, env: String?) -> Unit)?,
    onRequestUnbindWorkspace: (String, String?) -> Unit,
    canUnbindWorkspace: Boolean,
) {
    val workspacePath = snapshot?.workspace?.takeIf { it.isNotBlank() }
    val workspaceEnv = snapshot?.workspaceEnv
    val envKind = remember(workspacePath, workspaceEnv) {
        WorkspaceEnvironment.classify(workspacePath, workspaceEnv)
    }
    val localReady = remember(workspacePath, envKind) {
        if (workspacePath == null || envKind != WorkspaceEnvironmentKind.ANDROID_LOCAL) null
        else File(workspacePath).let { it.exists() && it.isDirectory }
    }
    val envBadgeTone = when (envKind) {
        WorkspaceEnvironmentKind.LINUX -> KiyoriSemanticTone.ORANGE
        WorkspaceEnvironmentKind.REMOTE_SSH -> KiyoriSemanticTone.PURPLE
        WorkspaceEnvironmentKind.SAF_BOOKMARK -> KiyoriSemanticTone.CYAN
        WorkspaceEnvironmentKind.ANDROID_LOCAL -> KiyoriSemanticTone.GREEN
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = when (envKind) {
                    WorkspaceEnvironmentKind.LINUX -> Icons.Outlined.Terminal
                    WorkspaceEnvironmentKind.REMOTE_SSH, WorkspaceEnvironmentKind.SAF_BOOKMARK -> Icons.Outlined.CloudQueue
                    WorkspaceEnvironmentKind.ANDROID_LOCAL -> Icons.Outlined.PhoneAndroid
                },
                tone = envBadgeTone,
                contentDescription = null,
                containerSize = 34.dp,
                iconSize = 18.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "运行环境",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (localReady != null) {
                        val healthTone = if (localReady) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.RED
                        val hc = healthTone.resolveColors()
                        KiyoriStatusBadge(
                            label = stringResource(
                                if (localReady) R.string.workbench_workspace_status_ready
                                else R.string.workbench_workspace_status_missing,
                            ),
                            containerColor = hc.container,
                            contentColor = hc.icon,
                        )
                    } else if (envKind == WorkspaceEnvironmentKind.SAF_BOOKMARK) {
                        val c = KiyoriSemanticTone.CYAN.resolveColors()
                        KiyoriStatusBadge(
                            label = "SAF 授权目录",
                            containerColor = c.container,
                            contentColor = c.icon,
                        )
                    }
                }
            }
            if (onOpenWorkspace != null) {
                TextButton(
                    onClick = onOpenWorkspace,
                    enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (workspacePath != null) "浏览文件" else "选择目录",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            if (workspacePath != null && canUnbindWorkspace && snapshot?.projectWithFolders == null) {
                IconButton(
                    onClick = { onRequestUnbindWorkspace(workspacePath, workspaceEnv) },
                    enabled = !busy,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LinkOff,
                        contentDescription = stringResource(R.string.workbench_unbind_action),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }

        if (onSwitchWorkspace != null) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = com.kiyori.design.theme.kiyoriMistBackdropColors().sunkenFill,
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val envOptions = listOf(
                        Triple(WorkspaceEnvironmentKind.ANDROID_LOCAL, "Android", Icons.Outlined.PhoneAndroid),
                        Triple(WorkspaceEnvironmentKind.LINUX, "Linux 终端", Icons.Outlined.Terminal),
                    )
                    envOptions.forEach { (kind, label, icon) ->
                        val selected = snapshot != null && envKind == kind
                        val tintColor = when (kind) {
                            WorkspaceEnvironmentKind.LINUX -> KiyoriSemanticTone.ORANGE.resolveColors().icon
                            WorkspaceEnvironmentKind.REMOTE_SSH -> KiyoriSemanticTone.PURPLE.resolveColors().icon
                            else -> KiyoriSemanticTone.GREEN.resolveColors().icon
                        }
                        Surface(
                            onClick = {
                                if (!busy) {
                                    val targetEnv = when (kind) {
                                        WorkspaceEnvironmentKind.ANDROID_LOCAL -> null
                                        WorkspaceEnvironmentKind.LINUX -> WorkspaceEnvironment.ENV_LINUX
                                        WorkspaceEnvironmentKind.REMOTE_SSH -> WorkspaceEnvironment.ENV_LINUX
                                        WorkspaceEnvironmentKind.SAF_BOOKMARK -> workspaceEnv
                                    }
                                    val targetPath = when {
                                        workspacePath != null && kind == WorkspaceEnvironmentKind.LINUX -> workspacePath
                                        workspacePath != null && kind == WorkspaceEnvironmentKind.ANDROID_LOCAL &&
                                            (workspacePath.startsWith("/storage/") || workspacePath.startsWith("/sdcard") || workspacePath.startsWith("/data/")) -> workspacePath
                                        workspacePath != null && kind == WorkspaceEnvironmentKind.REMOTE_SSH -> workspacePath
                                        kind == WorkspaceEnvironmentKind.LINUX -> defaultLinuxRoot
                                        kind == WorkspaceEnvironmentKind.REMOTE_SSH -> defaultLinuxRoot
                                        else -> defaultAndroidRoot
                                    }
                                    onSwitchWorkspace(targetPath, targetEnv)
                                }
                            },
                            shape = KiyoriUiShapes.small,
                            color = if (selected) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent,
                            shadowElevation = 0.dp,
                            modifier = Modifier.weight(1f).semantics { this.selected = selected },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) tintColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (selected && workspacePath == null && kind == WorkspaceEnvironmentKind.ANDROID_LOCAL) "$label · ${stringResource(R.string.default_option)}" else label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
private fun PlanModeCard(
    enabled: Boolean,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KiyoriUiShapes.small)
                .clickable(enabled = !busy) { onToggle(!enabled) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.TipsAndUpdates,
                tone = if (enabled) KiyoriSemanticTone.PURPLE else KiyoriSemanticTone.BLUE,
                contentDescription = null,
                containerSize = 34.dp,
                iconSize = 18.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.workbench_plan_mode_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.workbench_plan_mode_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            com.kiyori.ui.components.KiyoriSwitch(
                checked = enabled,
                onCheckedChange = onToggle,
                enabled = !busy,
            )
        }
    }
}

@Composable
private fun WorkbenchSubagentCard(
    chatId: String,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onSelectChat: ((String) -> Unit)?,
) {
    val context = LocalContext.current
    val coordinator = remember(context) {
        com.kiyori.runtime.extensions.plugins.subagent.SubagentRuntimeCoordinator.getInstance(context)
    }
    val apiPreferences = remember(context) {
        com.ai.assistance.operit.data.preferences.ApiPreferences.getInstance(context.applicationContext)
    }
    val observedLineage by remember(chatId, coordinator) {
        coordinator.repository.observeLineageForChat(chatId)
    }.collectAsState(initial = null)
    val lineage = observedLineage?.takeIf { it.currentChatId == chatId }
    val allApprovals by coordinator.pendingApprovals.collectAsState()
    val livePhases by coordinator.livePhaseByChatId.collectAsState()
    val counts = remember(lineage?.allNodes, livePhases) {
        subagentStatusCounts(lineage?.allNodes.orEmpty(), livePhases)
    }
    val pendingForTree = remember(allApprovals, lineage?.rootChatId) {
        val rootId = lineage?.rootChatId ?: return@remember emptyList()
        allApprovals.filter { it.rootChatId == rootId }
    }
    val maxDepth by apiPreferences.subagentMaxDepthFlow.collectAsState(
        initial = com.ai.assistance.operit.data.preferences.ApiPreferences.DEFAULT_SUBAGENT_MAX_DEPTH,
    )
    val maxConcurrent by apiPreferences.subagentMaxConcurrentFlow.collectAsState(
        initial = com.ai.assistance.operit.data.preferences.ApiPreferences.DEFAULT_SUBAGENT_MAX_CONCURRENT,
    )

    var showLineageDrawer by remember(chatId) { mutableStateOf(false) }
    var showSettingsDrawer by remember(chatId) { mutableStateOf(false) }

    val enabled = lineage?.currentChatModeEnabled == true
    val totalCount = lineage?.totalCount ?: 0

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KiyoriUiShapes.small)
                    .clickable(enabled = !busy) { onToggle(!enabled) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = com.kiyori.design.theme.KiyoriSubagentIcons.SubagentSquad,
                    tone = when {
                        pendingForTree.isNotEmpty() -> KiyoriSemanticTone.ORANGE
                        SubagentUiStatus.AWAITING_APPROVAL in counts || SubagentUiStatus.CANCELLING in counts -> KiyoriSemanticTone.ORANGE
                        SubagentUiStatus.RUNNING in counts -> KiyoriSemanticTone.CYAN
                        SubagentUiStatus.QUEUED in counts -> KiyoriSemanticTone.PURPLE
                        enabled -> KiyoriSemanticTone.PURPLE
                        else -> KiyoriSemanticTone.BLUE
                    },
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "子智能体模式",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = when {
                            totalCount > 0 -> listOf(
                                stringResource(R.string.subagent_count, totalCount),
                                subagentActivitySummary(counts, pendingForTree.size),
                                "深度≤$maxDepth / 并发≤$maxConcurrent",
                            ).filter { it.isNotBlank() }.joinToString(" · ")
                            enabled -> "已开启 · 深度≤$maxDepth · 并发≤$maxConcurrent"
                            else -> "允许 AI 并行派发独立子智能体协同拆解复杂任务"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                com.kiyori.ui.components.KiyoriSwitch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    enabled = !busy,
                )
            }

            if (enabled || totalCount > 0) {
                val previewNodes = remember(lineage?.allNodes) {
                    lineage?.allNodes.orEmpty().takeLast(3).asReversed()
                }
                if (previewNodes.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        previewNodes.forEach { node ->
                            val isCurrent = node.childChatId == chatId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(KiyoriUiShapes.small)
                                    .then(
                                        if (!isCurrent && onSelectChat != null) {
                                            Modifier.clickable { onSelectChat(node.childChatId) }
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(vertical = 4.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val status = subagentUiStatus(node.status, livePhases[node.childChatId])
                                val badgeColors = status.tone.resolveColors()
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(badgeColors.icon),
                                )
                                Text(
                                    text = node.entity.taskLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (isCurrent) "当前 · ${stringResource(status.label)}" else stringResource(status.label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColors.content,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { showLineageDrawer = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (totalCount > 0) "查看完整谱系（$totalCount）" else "打开子智能体面板",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    TextButton(
                        onClick = { showSettingsDrawer = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "引擎设置",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    val currentSnapshot = lineage
    if (showLineageDrawer && currentSnapshot != null) {
        com.kiyori.feature.chat.components.SubagentLineageDrawer(
            snapshot = currentSnapshot,
            pendingApprovals = pendingForTree,
            livePhases = livePhases,
            onDismiss = { showLineageDrawer = false },
            onSelectChat = { targetId ->
                showLineageDrawer = false
                onSelectChat?.invoke(targetId)
            },
            onOpenSettings = {
                showLineageDrawer = false
                showSettingsDrawer = true
            },
        )
    }

    if (showSettingsDrawer) {
        com.kiyori.feature.chat.components.SubagentSettingsDrawer(
            onDismiss = { showSettingsDrawer = false },
        )
    }
}

@Composable
internal fun WorkbenchProjectFolderRow(
    folder: AgentProjectFolder,
    projectTitle: String,
    isSingleFolder: Boolean,
    isPrimary: Boolean,
    isActive: Boolean,
    enabled: Boolean,
    onSelectFocus: () -> Unit,
    folderNumber: Int,
    openDirectory: ((String) -> Unit)?,
    onCopyPath: (String) -> Unit,
) {
    fun canOpen(): Boolean {
        if (openDirectory == null) return false
        val directory = File(folder.path)
        return directory.isAbsolute && directory.isDirectory
    }
    var opensFolder by remember(folder.path, openDirectory != null) {
        mutableStateOf(canOpen())
    }
    val shortName = remember(folder.path) {
        folder.path.trimEnd('/').substringAfterLast('/').ifBlank { folder.path }
    }
    val showShortNameHeader = !(isSingleFolder && shortName.equals(projectTitle.trim(), ignoreCase = true))
    Surface(
        onClick = onSelectFocus,
        enabled = enabled,
        shape = KiyoriUiShapes.control,
        color = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (isActive) 1.dp else 0.75.dp,
            color = if (isActive) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (isActive) Icons.Outlined.CheckCircle else Icons.Outlined.Folder,
                contentDescription = null,
                tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (showShortNameHeader || isActive || isPrimary) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (showShortNameHeader) {
                            Text(
                                text = shortName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isActive) {
                            val c = KiyoriSemanticTone.BLUE.resolveColors()
                            KiyoriStatusBadge(label = "当前焦点", containerColor = c.container, contentColor = c.icon)
                        } else if (isPrimary) {
                            val c = KiyoriSemanticTone.GREEN.resolveColors()
                            KiyoriStatusBadge(label = "主目录", containerColor = c.container, contentColor = c.icon)
                        }
                    }
                }
                Text(
                    text = folder.path,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = {
                    if (!enabled) return@IconButton
                    // 宿主能力由组合提供，目录在展示后仍可能变化。点击时复核并同步后续提示。
                    opensFolder = canOpen()
                    if (opensFolder && openDirectory != null) openDirectory(folder.path)
                    else onCopyPath(folder.path)
                },
                enabled = enabled,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (opensFolder) Icons.AutoMirrored.Outlined.OpenInNew else Icons.Outlined.ContentCopy,
                    contentDescription = stringResource(
                        if (opensFolder) R.string.workbench_open_project_folder else R.string.workbench_copy_project_folder,
                        folderNumber,
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun GoalCard(
    goal: ChatGoal?,
    hasTasks: Boolean = false,
    editable: Boolean,
    busy: Boolean,
    onEditGoal: () -> Unit,
    onToggleComplete: (ChatGoal) -> Unit,
    onClearGoal: () -> Unit,
    onClearCompletedPlan: () -> Unit = onClearGoal,
) {
    val statusTone = when (goal?.goalStatus) {
        GoalStatus.COMPLETED -> KiyoriSemanticTone.GREEN
        GoalStatus.PAUSED -> KiyoriSemanticTone.ORANGE
        GoalStatus.ACTIVE -> KiyoriSemanticTone.PURPLE
        null -> KiyoriSemanticTone.PURPLE
    }

    WorkspaceSectionCard(
        accentBorder = goal != null && goal.goalStatus == GoalStatus.ACTIVE,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = if (goal == null) 12.dp else 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.Flag,
                tone = statusTone,
                contentDescription = null,
                containerSize = 34.dp,
                iconSize = 18.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.workbench_goal_section),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (goal != null) {
                        val c = statusTone.resolveColors()
                        KiyoriStatusBadge(
                            label = stringResource(
                                when (goal.goalStatus) {
                                    GoalStatus.ACTIVE -> R.string.goal_status_active
                                    GoalStatus.COMPLETED -> R.string.goal_status_completed
                                    GoalStatus.PAUSED -> R.string.goal_status_paused
                                }
                            ),
                            containerColor = c.container,
                            contentColor = c.icon,
                        )
                    }
                }
                if (goal == null) {
                    Text(
                        text = "暂未设定 · AI 开启计划时会自动填写",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (editable) {
                if (goal == null) {
                    TextButton(
                        onClick = onEditGoal,
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(stringResource(R.string.workbench_set_goal_action))
                    }
                } else {
                    IconButton(onClick = { onToggleComplete(goal) }, enabled = !busy, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (goal.goalStatus == GoalStatus.COMPLETED) Icons.Outlined.PlayArrow else Icons.Outlined.CheckCircle,
                            contentDescription = stringResource(
                                if (goal.goalStatus == GoalStatus.COMPLETED) R.string.workbench_goal_reopen
                                else R.string.workbench_goal_mark_done
                            ),
                            tint = if (goal.goalStatus == GoalStatus.COMPLETED) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                KiyoriSemanticTone.GREEN.resolveColors().icon
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = onClearGoal, enabled = !busy, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.workbench_clear_action),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }

        if (goal != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KiyoriUiShapes.small)
                    .then(if (editable && !busy) Modifier.clickable(onClick = onEditGoal) else Modifier),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = goal.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (goal.details.isNotBlank()) {
                    Text(
                        text = goal.details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (editable && goal.goalStatus == GoalStatus.COMPLETED) {
                val green = KiyoriSemanticTone.GREEN.resolveColors()
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = green.container.copy(alpha = 0.65f),
                    border = BorderStroke(0.75.dp, green.icon.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = green.icon,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.goal_status_completed),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = green.icon,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = if (hasTasks) onClearCompletedPlan else onClearGoal,
                            enabled = !busy,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.workbench_clear_action),
                                style = MaterialTheme.typography.labelMedium,
                                color = green.icon,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TasksPlanCard(
    plan: ChatPlanSnapshot,
    editable: Boolean,
    busy: Boolean,
    onAddTask: () -> Unit,
    onCycleStatus: (ChatTask) -> Unit,
    onEditTask: (ChatTask) -> Unit,
    onDeleteTask: (ChatTask) -> Unit,
    onClearFinished: () -> Unit,
) {
    val hasFinished = plan.resolvedTasks > 0
    val progressTone = when {
        plan.blockedCount > 0 -> KiyoriSemanticTone.RED
        plan.allTasksFinished -> KiyoriSemanticTone.GREEN
        else -> KiyoriSemanticTone.BLUE
    }

    WorkspaceSectionCard(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = if (plan.totalTasks == 0) 12.dp else 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.Checklist,
                tone = progressTone,
                contentDescription = null,
                containerSize = 34.dp,
                iconSize = 18.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = stringResource(R.string.workbench_tasks_section),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (plan.totalTasks > 0) {
                        stringResource(R.string.workbench_tasks_progress, plan.resolvedTasks, plan.totalTasks)
                    } else {
                        "暂无步骤 · 可手动添加或由 AI 拆解"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (editable) {
                if (hasFinished) {
                    IconButton(onClick = onClearFinished, enabled = !busy, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = stringResource(R.string.workbench_tasks_clear_done),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                TextButton(
                    onClick = onAddTask,
                    enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(stringResource(R.string.workbench_add_task_action))
                }
            }
        }

        if (plan.totalTasks > 0) {
            var activeOnly by rememberSaveable(plan.chatId) { mutableStateOf(false) }
            val visibleTasks = remember(plan.tasks, activeOnly) {
                if (!activeOnly) plan.tasks
                else plan.tasks.filter {
                    it.taskStatus != ChatTaskStatus.DONE && it.taskStatus != ChatTaskStatus.SKIPPED
                }
            }
            LinearProgressIndicator(
                progress = { plan.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape),
                color = progressTone.resolveColors().icon,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
            if (hasFinished && plan.resolvedTasks < plan.totalTasks) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = { activeOnly = !activeOnly },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (activeOnly) R.string.workbench_tasks_filter_all
                                else R.string.workbench_tasks_filter_active
                            ),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                visibleTasks.forEach { task ->
                    WorkbenchTaskRow(
                        task = task,
                        enabled = editable && !busy,
                        onCycleStatus = { onCycleStatus(task) },
                        onEdit = { onEditTask(task) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkbenchTaskRow(
    task: ChatTask,
    enabled: Boolean,
    onCycleStatus: () -> Unit,
    onEdit: () -> Unit,
) {
    val status = task.taskStatus
    val isFinished = status == ChatTaskStatus.DONE || status == ChatTaskStatus.SKIPPED
    val isInProgress = status == ChatTaskStatus.IN_PROGRESS
    val statusIcon = when (status) {
        ChatTaskStatus.DONE -> Icons.Outlined.CheckCircle
        ChatTaskStatus.IN_PROGRESS -> Icons.Outlined.Pending
        ChatTaskStatus.BLOCKED -> Icons.Outlined.ErrorOutline
        ChatTaskStatus.SKIPPED -> Icons.Outlined.Block
        ChatTaskStatus.PENDING -> Icons.Outlined.RadioButtonUnchecked
    }
    val statusColor = when (status) {
        ChatTaskStatus.DONE -> KiyoriSemanticTone.GREEN.resolveColors().icon
        ChatTaskStatus.IN_PROGRESS -> KiyoriSemanticTone.BLUE.resolveColors().icon
        ChatTaskStatus.BLOCKED -> KiyoriSemanticTone.RED.resolveColors().icon
        ChatTaskStatus.SKIPPED -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        ChatTaskStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.control)
            .clickable(enabled = enabled, onClick = onEdit),
        shape = KiyoriUiShapes.control,
        color = if (isInProgress) {
            KiyoriSemanticTone.BLUE.resolveColors().container.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (isInProgress) {
            BorderStroke(1.dp, KiyoriSemanticTone.BLUE.resolveColors().icon.copy(alpha = 0.35f))
        } else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = onCycleStatus,
                enabled = enabled,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = stringResource(status.labelRes()),
                    tint = statusColor,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isInProgress) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isFinished) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (isFinished) TextDecoration.LineThrough else TextDecoration.None,
                )
                if (task.note.isNotBlank()) {
                    Text(
                        text = task.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(status.labelRes()),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.Medium,
                    )
                    if (task.author == PlanAuthor.AI) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(11.dp),
                            )
                            Text(
                                text = stringResource(R.string.workbench_planned_by_ai),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier
                    .padding(top = 8.dp)
                    .size(16.dp),
            )
        }
    }
}

private fun ChatTaskStatus.labelRes(): Int = when (this) {
    ChatTaskStatus.PENDING -> R.string.task_status_pending
    ChatTaskStatus.IN_PROGRESS -> R.string.task_status_in_progress
    ChatTaskStatus.DONE -> R.string.task_status_done
    ChatTaskStatus.BLOCKED -> R.string.task_status_blocked
    ChatTaskStatus.SKIPPED -> R.string.task_status_skipped
}

@Composable
private fun GoalEditorSheet(
    existing: ChatGoal?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (title: String, details: String, status: GoalStatus) -> Unit,
) {
    var title by rememberSaveable(existing?.chatId) { mutableStateOf(existing?.title.orEmpty()) }
    var details by rememberSaveable(existing?.chatId) { mutableStateOf(existing?.details.orEmpty()) }
    var status by rememberSaveable(existing?.chatId) { mutableStateOf(existing?.goalStatus ?: GoalStatus.ACTIVE) }

    KiyoriModalBottomDrawer(
        onDismissRequest = { if (!busy) onDismiss() },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(
                if (existing == null) R.string.workbench_set_goal_action
                else R.string.workbench_edit_goal_action
            ),
            onClose = { if (!busy) dismissDrawer() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.workbench_goal_editor_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KiyoriOutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= GOAL_TITLE_LIMIT) title = it },
                    label = { Text(stringResource(R.string.workbench_goal_title_label)) },
                    placeholder = { Text(stringResource(R.string.workbench_goal_title_placeholder)) },
                    singleLine = false,
                    minLines = 2,
                    maxLines = 3,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )

                KiyoriOutlinedTextField(
                    value = details,
                    onValueChange = { if (it.length <= GOAL_DETAILS_LIMIT) details = it },
                    label = { Text(stringResource(R.string.workbench_goal_details_label)) },
                    minLines = 2,
                    maxLines = 5,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (existing != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GoalStatus.entries.forEach { option ->
                            com.kiyori.ui.components.KiyoriCapsuleChip(
                                label = stringResource(
                                    when (option) {
                                        GoalStatus.ACTIVE -> R.string.goal_status_active
                                        GoalStatus.COMPLETED -> R.string.goal_status_completed
                                        GoalStatus.PAUSED -> R.string.goal_status_paused
                                    }
                                ),
                                selected = status == option,
                                enabled = !busy,
                                onClick = { status = option },
                            )
                        }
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
                        onClick = { onSave(title.trim(), details.trim(), status) },
                        enabled = !busy && title.trim().isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Text(stringResource(R.string.save))
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskItemEditorSheet(
    existing: ChatTask?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (title: String, note: String, status: ChatTaskStatus) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var title by rememberSaveable(existing?.taskId) { mutableStateOf(existing?.title.orEmpty()) }
    var note by rememberSaveable(existing?.taskId) { mutableStateOf(existing?.note.orEmpty()) }
    var status by rememberSaveable(existing?.taskId) { mutableStateOf(existing?.taskStatus ?: ChatTaskStatus.PENDING) }

    KiyoriModalBottomDrawer(
        onDismissRequest = { if (!busy) onDismiss() },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(
                if (existing == null) R.string.workbench_add_task_action
                else R.string.workbench_edit_task_title
            ),
            onClose = { if (!busy) dismissDrawer() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KiyoriOutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= TASK_TITLE_LIMIT) title = it },
                    label = { Text(stringResource(R.string.workbench_task_title_label)) },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )

                KiyoriOutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= TASK_NOTE_LIMIT) note = it },
                    label = { Text(stringResource(R.string.workbench_task_note_label)) },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChatTaskStatus.entries.forEach { option ->
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = stringResource(option.labelRes()),
                            selected = status == option,
                            enabled = !busy,
                            onClick = { status = option },
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onDelete != null) {
                        IconButton(
                            onClick = onDelete,
                            enabled = !busy,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.delete),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(
                        onClick = { onSave(title.trim(), note.trim(), status) },
                        enabled = !busy && title.trim().isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Text(stringResource(R.string.save))
                    }
                }
            }
        }
    }
}

/**
 * 工作台内绑定的项目选择器（支持选择已有项目或直接新建项目并绑定 1..N 个绝对路径）。
 */
internal fun Modifier.workbenchProjectChoice(selected: Boolean, busy: Boolean, onSelect: () -> Unit): Modifier {
    val available = !busy && !selected
    return selectable(selected = selected, enabled = available, role = Role.RadioButton) {
        if (available) onSelect()
    }
}

@Composable
internal fun WorkbenchDraftFolderRemoval(paths: MutableList<String>, index: Int, path: String, busy: Boolean) {
    IconButton(
        onClick = {
            // 重组前连续触发旧节点，不能把补到同一位置的下一条草稿也删掉。
            if (!busy && paths.getOrNull(index) == path) paths.removeAt(index)
        },
        enabled = !busy,
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            Icons.Outlined.Close,
            contentDescription = stringResource(R.string.workbench_remove_draft_folder, index + 1),
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun WorkbenchProjectPickerSheet(
    chatId: String,
    currentProjectId: String?,
    currentWorkspace: String?,
    repository: ConversationWorkspaceRepository,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }

    val projects by remember(repository) {
        repository.projects.observeProjectSummaries("")
            .catch { KiyoriLogger.e("WorkbenchProjectPicker", "Failed to load projects", it) }
    }.collectAsState(initial = emptyList())

    if (!creating) {
        KiyoriModalBottomDrawer(
            onDismissRequest = { if (!busy) onDismiss() },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = stringResource(R.string.workbench_bind_project_action),
                onClose = { if (!busy) dismissDrawer() },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (error != null) {
                        WorkspaceProblem(error!!, R.string.close) { error = null }
                    }

                    if (currentProjectId != null) {
                        OutlinedButton(
                            onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        repository.projects.unlinkChatFromProject(chatId)
                                        onDismiss()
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

                    projects.forEach { project ->
                        val selected = project.projectId == currentProjectId
                        val tone = detailsProjectTone(project.projectId)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .workbenchProjectChoice(selected, busy) {
                                    if (busy) return@workbenchProjectChoice
                                    busy = true
                                    scope.launch {
                                        try {
                                            repository.projects.assignChatToProject(chatId, project.projectId)
                                            onDismiss()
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
                            color = if (selected) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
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
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(R.string.project_card_meta, project.folderCount, project.chatCount),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (selected) {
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

                    FilledTonalButton(
                        onClick = { creating = true },
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 10.dp),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.project_create_and_assign))
                    }
                }
            }
        }
    } else {
        var title by rememberSaveable { mutableStateOf("") }
        var description by rememberSaveable { mutableStateOf("") }
        val paths = remember {
            mutableStateListOf<String>().apply {
                currentWorkspace?.let(::normalizeProjectFolderPath)?.let(::add)
            }
        }
        var pathDraft by rememberSaveable { mutableStateOf("") }
        var pathError by remember { mutableStateOf<String?>(null) }
        var showBrowser by remember { mutableStateOf(false) }

        fun addDraft(raw: String) {
            val normalized = normalizeProjectFolderPath(raw)
            if (normalized == null) {
                pathError = resources.getString(R.string.project_path_invalid_hint)
            } else if (normalized in paths) {
                pathError = resources.getString(R.string.project_path_duplicate_hint)
            } else if (paths.size >= PROJECT_MAX_FOLDERS) {
                pathError = resources.getString(R.string.project_path_limit_hint, PROJECT_MAX_FOLDERS)
            } else {
                paths.add(normalized)
                pathDraft = ""
                pathError = null
            }
        }

        val effectivePaths = remember(paths.toList(), pathDraft) {
            val pending = normalizeProjectFolderPath(pathDraft)
            if (pending != null && pending !in paths && paths.size < PROJECT_MAX_FOLDERS) paths + pending
            else paths.toList()
        }

        KiyoriModalBottomDrawer(
            onDismissRequest = { if (!busy) creating = false },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = stringResource(R.string.project_create_action),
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
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.project_folders_label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        TextButton(onClick = { showBrowser = true }, enabled = !busy) {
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
                            onClick = { addDraft(pathDraft) },
                            enabled = !busy && pathDraft.trim().isNotEmpty(),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Text(stringResource(R.string.project_add_path_action))
                        }
                    }
                    if (pathError != null) {
                        Text(pathError!!, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    paths.forEachIndexed { idx, p ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.extraSmall,
                            color = com.kiyori.design.theme.kiyoriMistBackdropColors().sunkenFill,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = p,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    modifier = Modifier.weight(1f),
                                )
                                WorkbenchDraftFolderRemoval(paths, idx, p, busy)
                            }
                        }
                    }
                    KiyoriOutlinedTextField(
                        value = description,
                        onValueChange = { if (it.length <= PROJECT_DESCRIPTION_LIMIT) description = it },
                        label = { Text(stringResource(R.string.project_description_optional)) },
                        minLines = 2,
                        maxLines = 3,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { creating = false },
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
                                busy = true
                                scope.launch {
                                    try {
                                        repository.projects.createProject(
                                            title = title.trim(),
                                            folderPaths = effectivePaths,
                                            description = description.trim(),
                                            linkChatId = chatId,
                                        )
                                        onDismiss()
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        error = e.message ?: resources.getString(R.string.history_project_action_failed)
                                        creating = false
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy && title.trim().isNotEmpty() && effectivePaths.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Text(stringResource(R.string.create))
                        }
                    }
                }
            }
        }

        if (showBrowser) {
            Dialog(
                onDismissRequest = { showBrowser = false },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    FileBrowser(
                        initialPath = context.filesDir.absolutePath,
                        onBindWorkspace = { selectedPath, _ ->
                            addDraft(selectedPath)
                            showBrowser = false
                        },
                        onCancel = { showBrowser = false },
                    )
                }
            }
        }
    }
}

internal fun resolveConversationTotalTokens(messages: List<ChatMessage>): Long =
    messages.sumOf { msg ->
        val input = if (msg.providerTotalInputTokens > 0L) {
            msg.providerTotalInputTokens
        } else {
            msg.inputTokens.toLong().coerceAtLeast(0L)
        }
        val output = if (msg.providerOutputTokens > 0L) {
            msg.providerOutputTokens
        } else {
            msg.outputTokens.toLong().coerceAtLeast(0L)
        }
        input + output
    }

private fun formatCompactNumber(value: Long): String = when {
    value >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM", value / 1_000_000.0)
    value >= 1_000L -> String.format(java.util.Locale.US, "%.1fK", value / 1_000.0)
    else -> value.toString()
}
