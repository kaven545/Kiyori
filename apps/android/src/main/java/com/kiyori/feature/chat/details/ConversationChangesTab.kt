package com.kiyori.feature.chat.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Commit
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Difference
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * 顶栏四页签之「变更（Changes）」：
 * 双引擎自适应——Git 仓库环境提供分支/工作树/提交/拉取/推送 + 真实增删行与 Diff；
 * 非 Git 本地或 SAF 目录自动无缝切换为快照追踪模式，支持逐行 Diff 审阅、CodeEditor 人工编辑与单文件撤销。
 */
@Composable
internal fun ConversationChangesTab(
    chatId: String?,
    repository: ConversationWorkspaceRepository?,
    auditEvents: List<ConversationAuditEventEntity>,
    onOpenWorkspace: (() -> Unit)?,
    onSwitchWorkspace: (suspend (workspace: String, env: String?) -> Unit)?,
    codeEditorSlot: (@Composable (code: String, fileName: String, onCodeChange: (String) -> Unit, modifier: Modifier) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val engine = remember(context) { WorkspaceChangesEngine(context) }

    val workspaceSnapshot by remember(chatId, repository) {
        if (chatId.isNullOrBlank() || repository == null) flowOf(null)
        else repository.observeWorkspaceSnapshot(chatId)
    }.collectAsState(initial = null)

    val workspacePath = workspaceSnapshot?.workspace
    val workspaceEnv = workspaceSnapshot?.workspaceEnv

    var refreshTick by remember(chatId, workspacePath, workspaceEnv) { mutableIntStateOf(0) }
    var loading by remember(chatId, workspacePath, workspaceEnv) { mutableStateOf(true) }
    var changes by remember(chatId, workspacePath, workspaceEnv) { mutableStateOf<WorkspaceChangesSnapshot?>(null) }
    var actionBusy by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var gitOutcomeDialog by remember { mutableStateOf<GitCommandOutcome?>(null) }

    var showBranchSheet by remember { mutableStateOf(false) }
    var showCommitSheet by remember { mutableStateOf(false) }
    var showWorktreeSheet by remember { mutableStateOf(false) }
    var inspectingFile by remember { mutableStateOf<Pair<ChangedFileItem, Boolean>?>(null) } // file to openInEditMode
    var revertTargetFile by remember { mutableStateOf<ChangedFileItem?>(null) }

    LaunchedEffect(chatId, workspacePath, workspaceEnv, auditEvents.size, refreshTick) {
        loading = true
        try {
            changes = engine.loadSnapshot(
                chatId = chatId,
                workspacePath = workspacePath,
                workspaceEnv = workspaceEnv,
                auditEvents = auditEvents,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            KiyoriLogger.e("ConversationChangesTab", "Failed to load workspace changes", e)
            statusBanner = false to (e.message ?: resources.getString(R.string.history_project_action_failed))
        } finally {
            loading = false
        }
    }

    fun runGitAction(block: suspend () -> GitCommandOutcome) {
        if (actionBusy) return
        actionBusy = true
        statusBanner = null
        scope.launch {
            try {
                val outcome = block()
                statusBanner = outcome.success to outcome.summary
                if (!outcome.success || outcome.output.isNotBlank()) {
                    if (!outcome.success) {
                        gitOutcomeDialog = outcome
                    }
                }
                refreshTick++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                KiyoriLogger.e("ConversationChangesTab", "Git action failed", e)
                statusBanner = false to (e.message ?: resources.getString(R.string.history_project_action_failed))
            } finally {
                actionBusy = false
            }
        }
    }

    val current = changes
    WorkspaceOverview(
        main = {
            if (loading || actionBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            statusBanner?.let { (ok, msg) ->
                val tone = if (ok) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.RED
                val tc = tone.resolveColors()
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = tc.container,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.icon,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { statusBanner = null },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(stringResource(R.string.close), color = tc.icon)
                        }
                    }
                }
            }

            // 卡片 1：运行环境与 Git 仓库状态卡
            EnvironmentAndGitCard(
                snapshot = current,
                busy = loading || actionBusy,
                onRefresh = { refreshTick++ },
                onOpenWorkspace = onOpenWorkspace,
                onOpenBranches = { showBranchSheet = true },
                onOpenWorktrees = { showWorktreeSheet = true },
                onOpenCommit = { showCommitSheet = true },
                onPull = {
                    val ws = current?.workspacePath ?: return@EnvironmentAndGitCard
                    runGitAction { engine.pull(ws, current.workspaceEnv) }
                },
                onPush = {
                    val ws = current?.workspacePath ?: return@EnvironmentAndGitCard
                    runGitAction { engine.push(ws, current.workspaceEnv) }
                },
                onInitGit = {
                    val ws = current?.workspacePath ?: return@EnvironmentAndGitCard
                    runGitAction { engine.initGitRepository(ws, current.workspaceEnv) }
                },
            )
        },
        related = {
            // 卡片 2：文件更改列表（Codex 风格：A/M/D/R + +added -deleted + 一键 Diff / 人工编辑 / 撤销）
            if (current == null || current.mode == ChangesEngineMode.UNBOUND) {
                WorkspaceSectionCard {
                    KiyoriStateMessage(
                        title = stringResource(R.string.changes_unbound_title),
                        description = stringResource(R.string.changes_unbound_desc),
                        icon = Icons.Outlined.FolderOpen,
                    )
                    if (onOpenWorkspace != null) {
                        Button(
                            onClick = onOpenWorkspace,
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Text(stringResource(R.string.workbench_bind_workspace_action))
                        }
                    }
                }
                val touched = current?.auditTouchedPaths.orEmpty()
                if (touched.isNotEmpty()) {
                    WorkspaceSectionCard {
                        Text(
                            text = stringResource(R.string.changes_audit_touched_section),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        touched.forEach { path ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(KiyoriUiShapes.extraSmall)
                                    .clickable { clipboard.setText(AnnotatedString(path)) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = path,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = stringResource(R.string.copy),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                ChangedFilesListCard(
                    snapshot = current,
                    busy = actionBusy,
                    onInspectDiff = { file -> inspectingFile = file to false },
                    onEditFile = { file -> inspectingFile = file to true },
                    onRequestRevert = { file -> revertTargetFile = file },
                )
            }
        },
    )

    // 全屏 Diff 审阅 + 内置 CodeEditor 人工编辑
    inspectingFile?.let { (file, initialEditMode) ->
        val ws = current?.workspacePath
        if (ws != null) {
            FileDiffAndEditDialog(
                engine = engine,
                mode = current.mode,
                chatId = chatId,
                workspacePath = ws,
                workspaceEnv = current.workspaceEnv,
                file = file,
                initialEditMode = initialEditMode,
                codeEditorSlot = codeEditorSlot,
                onDismiss = { inspectingFile = null },
                onSaved = {
                    statusBanner = true to resources.getString(R.string.changes_saved_toast)
                    refreshTick++
                },
                onRequestRevert = {
                    inspectingFile = null
                    revertTargetFile = file
                },
            )
        }
    }

    // 撤销单文件更改确认弹窗
    revertTargetFile?.let { file ->
        val ws = current?.workspacePath
        if (ws != null) {
            KiyoriConfirmDialog(
                title = stringResource(R.string.changes_revert_confirm_title, file.relativePath.substringAfterLast('/')),
                message = stringResource(R.string.changes_revert_confirm_desc),
                confirmText = stringResource(R.string.changes_revert_file),
                dismissText = stringResource(R.string.cancel),
                destructive = true,
                busy = actionBusy,
                confirmEnabled = !actionBusy,
                onDismiss = { if (!actionBusy) revertTargetFile = null },
                onConfirm = {
                    revertTargetFile = null
                    runGitAction {
                        engine.revertFile(
                            mode = current.mode,
                            chatId = chatId,
                            workspacePath = ws,
                            workspaceEnv = current.workspaceEnv,
                            file = file,
                        )
                    }
                },
            )
        }
    }

    // 分支切换与新建抽屉
    if (showBranchSheet && current?.gitInfo != null && current.workspacePath != null) {
        BranchManagerSheet(
            gitInfo = current.gitInfo,
            busy = actionBusy,
            onDismiss = { if (!actionBusy) showBranchSheet = false },
            onSwitchBranch = { branch, createNew ->
                showBranchSheet = false
                runGitAction {
                    engine.checkoutBranch(current.workspacePath, current.workspaceEnv, branch, createNew)
                }
            },
        )
    }

    // 提交更改抽屉 (Git Commit)
    if (showCommitSheet && current?.mode == ChangesEngineMode.GIT && current.workspacePath != null) {
        CommitChangesSheet(
            files = current.files,
            busy = actionBusy,
            onDismiss = { if (!actionBusy) showCommitSheet = false },
            onCommit = { paths, message ->
                showCommitSheet = false
                runGitAction {
                    engine.commitFiles(current.workspacePath, current.workspaceEnv, paths, message)
                }
            },
        )
    }

    // 工作树抽屉 (Git Worktree)
    if (showWorktreeSheet && current?.gitInfo != null && current.workspacePath != null) {
        WorktreeManagerSheet(
            gitInfo = current.gitInfo,
            canSwitchWorkspace = onSwitchWorkspace != null,
            busy = actionBusy,
            onDismiss = { if (!actionBusy) showWorktreeSheet = false },
            onSwitchToWorktree = { targetPath ->
                showWorktreeSheet = false
                if (onSwitchWorkspace != null) {
                    scope.launch {
                        actionBusy = true
                        try {
                            onSwitchWorkspace(targetPath, current.workspaceEnv)
                            refreshTick++
                        } finally {
                            actionBusy = false
                        }
                    }
                }
            },
            onCreateAndSwitchWorktree = { targetPath, branch ->
                showWorktreeSheet = false
                runGitAction {
                    val created = engine.createWorktree(current.workspacePath, current.workspaceEnv, targetPath, branch)
                    if (created.success && onSwitchWorkspace != null) {
                        onSwitchWorkspace(targetPath.trim(), current.workspaceEnv)
                    }
                    created
                }
            },
        )
    }

    // Git 诊断输出弹窗
    gitOutcomeDialog?.let { outcome ->
        KiyoriAlertDialog(
                onDismissRequest = { gitOutcomeDialog = null },
                title = { Text(stringResource(R.string.changes_git_output_title)) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = outcome.summary,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (outcome.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                        if (outcome.output.isNotBlank()) {
                            Surface(
                                shape = KiyoriUiShapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = outcome.output.take(4000),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { gitOutcomeDialog = null }) {
                        Text(stringResource(R.string.close))
                    }
                },
            )
    }
}

@Composable
private fun EnvironmentAndGitCard(
    snapshot: WorkspaceChangesSnapshot?,
    busy: Boolean,
    onRefresh: () -> Unit,
    onOpenWorkspace: (() -> Unit)?,
    onOpenBranches: () -> Unit,
    onOpenWorktrees: () -> Unit,
    onOpenCommit: () -> Unit,
    onPull: () -> Unit,
    onPush: () -> Unit,
    onInitGit: () -> Unit,
) {
    val envKind = remember(snapshot?.workspaceEnv) {
        val raw = snapshot?.workspaceEnv?.trim().orEmpty()
        when {
            raw.isEmpty() || raw.equals("android", ignoreCase = true) -> 0
            raw.equals("linux", ignoreCase = true) -> 1
            else -> 2
        }
    }
    val envIcon = when (envKind) {
        1 -> Icons.Outlined.Terminal
        2 -> Icons.Outlined.CloudQueue
        else -> Icons.Outlined.PhoneAndroid
    }
    val envLabel = when (envKind) {
        1 -> stringResource(R.string.workspace_env_linux)
        2 -> snapshot?.workspaceEnv?.removePrefix("repo:").orEmpty().ifBlank { stringResource(R.string.workspace_env_remote) }
        else -> stringResource(R.string.workspace_env_android)
    }
    val envTone = when (envKind) {
        1 -> KiyoriSemanticTone.PURPLE
        2 -> KiyoriSemanticTone.CYAN
        else -> KiyoriSemanticTone.GREEN
    }

    WorkspaceSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = envIcon,
                tone = envTone,
                contentDescription = null,
                containerSize = 36.dp,
                iconSize = 19.dp,
                shape = KiyoriUiShapes.small,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.changes_env_section),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (snapshot != null && snapshot.mode != ChangesEngineMode.UNBOUND) {
                        val modeTone = if (snapshot.mode == ChangesEngineMode.GIT) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.CYAN
                        val tc = modeTone.resolveColors()
                        Surface(shape = CircleShape, color = tc.container) {
                            Text(
                                text = stringResource(
                                    if (snapshot.mode == ChangesEngineMode.GIT) R.string.changes_mode_git
                                    else R.string.changes_mode_snapshot
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = tc.icon,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = if (snapshot?.workspacePath.isNullOrBlank()) {
                        stringResource(R.string.workspace_not_bound)
                    } else {
                        "$envLabel · ${snapshot?.workspacePath}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onRefresh, enabled = !busy, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = stringResource(R.string.refresh),
                    modifier = Modifier.size(18.dp),
                )
            }
            if (onOpenWorkspace != null) {
                IconButton(onClick = onOpenWorkspace, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = stringResource(R.string.workbench_open_action),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Git 快捷操作栏（仅在有效 Git 仓库激活）
        val git = snapshot?.gitInfo
        if (snapshot?.mode == ChangesEngineMode.GIT && git != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item {
                    val syncSuffix = buildString {
                        if (git.ahead > 0) append(" ↑${git.ahead}")
                        if (git.behind > 0) append(" ↓${git.behind}")
                    }
                    GitActionPill(
                        icon = Icons.Outlined.AccountTree,
                        label = "${git.branch}$syncSuffix",
                        tone = KiyoriSemanticTone.PURPLE,
                        enabled = !busy,
                        onClick = onOpenBranches,
                    )
                }
                item {
                    GitActionPill(
                        icon = Icons.Outlined.Commit,
                        label = stringResource(R.string.changes_commit_action),
                        tone = KiyoriSemanticTone.BLUE,
                        enabled = !busy && snapshot.files.isNotEmpty(),
                        onClick = onOpenCommit,
                    )
                }
                item {
                    GitActionPill(
                        icon = Icons.Outlined.CloudUpload,
                        label = stringResource(R.string.changes_push_action),
                        tone = KiyoriSemanticTone.GREEN,
                        enabled = !busy,
                        onClick = onPush,
                    )
                }
                item {
                    GitActionPill(
                        icon = Icons.Outlined.CloudDownload,
                        label = stringResource(R.string.changes_pull_action),
                        tone = KiyoriSemanticTone.CYAN,
                        enabled = !busy,
                        onClick = onPull,
                    )
                }
                item {
                    GitActionPill(
                        icon = Icons.Outlined.CompareArrows,
                        label = stringResource(R.string.changes_worktree_action),
                        tone = KiyoriSemanticTone.ORANGE,
                        enabled = !busy,
                        onClick = onOpenWorktrees,
                    )
                }
            }
        } else if (snapshot?.canInitGit == true) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                FilledTonalButton(
                    enabled = !busy,
                    onClick = onInitGit,
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Outlined.AccountTree, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.changes_init_git_action))
                }
            }
        }
    }
}

@Composable
private fun GitActionPill(
    icon: ImageVector,
    label: String,
    tone: KiyoriSemanticTone,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tc = tone.resolveColors()
    val alpha = if (enabled) 1f else 0.42f
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = tc.container.copy(alpha = if (enabled) 0.85f else 0.4f),
        border = BorderStroke(0.6.dp, tc.icon.copy(alpha = 0.35f * alpha)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tc.icon.copy(alpha = alpha),
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = tc.icon.copy(alpha = alpha),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ChangedFilesListCard(
    snapshot: WorkspaceChangesSnapshot,
    busy: Boolean,
    onInspectDiff: (ChangedFileItem) -> Unit,
    onEditFile: (ChangedFileItem) -> Unit,
    onRequestRevert: (ChangedFileItem) -> Unit,
) {
    val green = KiyoriSemanticTone.GREEN.resolveColors().icon
    val red = KiyoriSemanticTone.RED.resolveColors().icon

    WorkspaceSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.changes_files_header, snapshot.files.size),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (snapshot.files.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "+${snapshot.totalAdded}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = green,
                    )
                    Text(
                        text = "-${snapshot.totalDeleted}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = red,
                    )
                }
            }
        }

        if (snapshot.files.isEmpty()) {
            KiyoriStateMessage(
                title = stringResource(R.string.changes_empty_title),
                description = stringResource(
                    if (snapshot.mode == ChangesEngineMode.GIT) R.string.changes_empty_git_desc
                    else R.string.changes_empty_snapshot_desc
                ),
                icon = Icons.Outlined.Difference,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                snapshot.files.forEach { file ->
                    ChangedFileRow(
                        file = file,
                        busy = busy,
                        onInspectDiff = { onInspectDiff(file) },
                        onEditFile = { onEditFile(file) },
                        onRevert = { onRequestRevert(file) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ChangedFileRow(
    file: ChangedFileItem,
    busy: Boolean,
    onInspectDiff: () -> Unit,
    onEditFile: () -> Unit,
    onRevert: () -> Unit,
) {
    val (badgeLetter, badgeTone) = when (file.kind) {
        ChangedFileKind.ADDED -> "A" to KiyoriSemanticTone.GREEN
        ChangedFileKind.MODIFIED -> "M" to KiyoriSemanticTone.BLUE
        ChangedFileKind.DELETED -> "D" to KiyoriSemanticTone.RED
        ChangedFileKind.RENAMED -> "R" to KiyoriSemanticTone.PURPLE
    }
    val badgeColors = badgeTone.resolveColors()
    val green = KiyoriSemanticTone.GREEN.resolveColors().icon
    val red = KiyoriSemanticTone.RED.resolveColors().icon
    val fileName = file.relativePath.substringAfterLast('/')
    val parentDir = file.relativePath.substringBeforeLast('/', "")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.control)
            .clickable(enabled = !busy, onClick = onInspectDiff),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = KiyoriUiShapes.extraSmall,
                color = badgeColors.container,
                modifier = Modifier.size(24.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = badgeLetter,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = badgeColors.icon,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (parentDir.isNotEmpty()) {
                    Text(
                        text = parentDir,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (file.addedLines > 0) {
                    Text(
                        text = "+${file.addedLines}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = green,
                    )
                }
                if (file.deletedLines > 0) {
                    Text(
                        text = "-${file.deletedLines}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = red,
                    )
                }
            }
            if (file.kind != ChangedFileKind.DELETED) {
                IconButton(onClick = onEditFile, enabled = !busy, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.changes_manual_edit),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            IconButton(onClick = onRevert, enabled = !busy, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Restore,
                    contentDescription = stringResource(R.string.changes_revert_file),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun FileDiffAndEditDialog(
    engine: WorkspaceChangesEngine,
    mode: ChangesEngineMode,
    chatId: String?,
    workspacePath: String,
    workspaceEnv: String?,
    file: ChangedFileItem,
    initialEditMode: Boolean,
    codeEditorSlot: (@Composable (code: String, fileName: String, onCodeChange: (String) -> Unit, modifier: Modifier) -> Unit)?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    onRequestRevert: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var editMode by remember(file.relativePath) { mutableStateOf(initialEditMode && file.kind != ChangedFileKind.DELETED) }
    var loading by remember(file.relativePath) { mutableStateOf(true) }
    var loaded by remember(file.relativePath) { mutableStateOf<LoadedFileDiff?>(null) }
    var draftText by remember(file.relativePath) { mutableStateOf("") }
    var dirty by remember(file.relativePath) { mutableStateOf(false) }
    var saving by remember(file.relativePath) { mutableStateOf(false) }
    var saveError by remember(file.relativePath) { mutableStateOf<String?>(null) }

    LaunchedEffect(file.relativePath) {
        loading = true
        val diff = engine.loadFileDiff(mode, chatId, workspacePath, workspaceEnv, file)
        loaded = diff
        draftText = diff.afterText
        dirty = false
        if (editMode && !diff.editable) editMode = false
        loading = false
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val surfaces = kiyoriSurfaceColors()
        Surface(
            modifier = Modifier.fillMaxSize().imePadding(),
            color = surfaces.groupedPage,
        ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 顶部审阅/编辑工具栏
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                IconButton(onClick = { if (!saving) onDismiss() }) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.close))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = file.relativePath.substringAfterLast('/'),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = file.relativePath,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = onRequestRevert, enabled = !saving) {
                                    Icon(
                                        Icons.Outlined.Restore,
                                        contentDescription = stringResource(R.string.changes_revert_file),
                                    )
                                }
                                if (editMode) {
                                    Button(
                                        enabled = dirty && !saving,
                                        onClick = {
                                            saving = true
                                            saveError = null
                                            scope.launch {
                                                try {
                                                    val ok = engine.saveEditedFile(workspaceEnv, file, draftText)
                                                    if (ok) {
                                                        dirty = false
                                                        val refreshed = engine.loadFileDiff(mode, chatId, workspacePath, workspaceEnv, file)
                                                        loaded = refreshed
                                                        onSaved()
                                                    } else {
                                                        saveError = "Save failed"
                                                    }
                                                } finally {
                                                    saving = false
                                                }
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        if (saving) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(Icons.Outlined.Save, null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(stringResource(R.string.changes_save_action))
                                        }
                                    }
                                }
                            }

                            // 差异 | 编辑 两段切换条
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val canEdit = loaded?.editable == true
                                DiffModeSegmentButton(
                                    selected = !editMode,
                                    icon = Icons.Outlined.Difference,
                                    label = stringResource(R.string.changes_diff_mode),
                                    enabled = true,
                                    onClick = { editMode = false },
                                    modifier = Modifier.weight(1f),
                                )
                                DiffModeSegmentButton(
                                    selected = editMode,
                                    icon = Icons.Outlined.Code,
                                    label = stringResource(R.string.changes_edit_mode),
                                    enabled = canEdit,
                                    onClick = { if (canEdit) editMode = true },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }

                    if (saveError != null) {
                        Text(
                            text = saveError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }

                    if (loading) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else {
                        val diff = loaded
                        when {
                            diff == null || diff.isBinaryOrLarge -> {
                                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                    KiyoriStateMessage(
                                        title = stringResource(R.string.changes_binary_or_large_diff),
                                        icon = Icons.Outlined.Description,
                                    )
                                }
                            }
                            editMode -> {
                                if (codeEditorSlot != null) {
                                    codeEditorSlot(
                                        draftText,
                                        file.relativePath,
                                        { updated ->
                                            draftText = updated
                                            dirty = updated != diff.afterText
                                        },
                                        Modifier.weight(1f).fillMaxWidth(),
                                    )
                                } else {
                                    KiyoriOutlinedTextField(
                                        value = draftText,
                                        onValueChange = { updated ->
                                            draftText = updated
                                            dirty = updated != diff.afterText
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    )
                                }
                            }
                            else -> {
                                UnifiedDiffViewer(
                                    rows = diff.diffRows,
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
}

@Composable
private fun DiffModeSegmentButton(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.dp else 0.6.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UnifiedDiffViewer(
    rows: List<DiffLineRow>,
    modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) {
        Box(modifier = modifier.padding(24.dp), contentAlignment = Alignment.Center) {
            KiyoriStateMessage(
                title = stringResource(R.string.changes_empty_title),
                icon = Icons.Outlined.History,
            )
        }
        return
    }
    val greenTone = KiyoriSemanticTone.GREEN.resolveColors()
    val redTone = KiyoriSemanticTone.RED.resolveColors()
    val blueTone = KiyoriSemanticTone.BLUE.resolveColors()
    val hScroll = rememberScrollState()

    LazyColumn(
        modifier = modifier.background(MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(rows) { row ->
            val bg = when (row.kind) {
                DiffLineKind.ADDED -> greenTone.container.copy(alpha = 0.55f)
                DiffLineKind.DELETED -> redTone.container.copy(alpha = 0.55f)
                DiffLineKind.HUNK_HEADER -> blueTone.container.copy(alpha = 0.45f)
                DiffLineKind.CONTEXT -> Color.Transparent
            }
            val marker = when (row.kind) {
                DiffLineKind.ADDED -> "+"
                DiffLineKind.DELETED -> "-"
                DiffLineKind.HUNK_HEADER -> "@"
                DiffLineKind.CONTEXT -> " "
            }
            val fg = when (row.kind) {
                DiffLineKind.ADDED -> greenTone.icon
                DiffLineKind.DELETED -> redTone.icon
                DiffLineKind.HUNK_HEADER -> blueTone.icon
                DiffLineKind.CONTEXT -> MaterialTheme.colorScheme.onSurface
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(bg)
                    .horizontalScroll(hScroll)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = row.oldLineNumber?.toString()?.padStart(4, ' ') ?: "    ",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = row.newLineNumber?.toString()?.padStart(4, ' ') ?: "    ",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$marker ${row.text}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = fg,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun BranchManagerSheet(
    gitInfo: GitRepositoryInfo,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSwitchBranch: (branchName: String, createNew: Boolean) -> Unit,
) {
    var newBranch by remember { mutableStateOf("") }
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        confirmDismiss = { !busy },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.changes_branch_sheet_title),
            onClose = dismissDrawer,
            scrollableContent = false,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KiyoriOutlinedTextField(
                        value = newBranch,
                        onValueChange = { newBranch = it },
                        enabled = !busy,
                        label = { Text(stringResource(R.string.changes_new_branch_label)) },
                        placeholder = { Text(stringResource(R.string.changes_new_branch_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = !busy && newBranch.trim().isNotEmpty(),
                        onClick = { onSwitchBranch(newBranch.trim(), true) },
                    ) {
                        Text(stringResource(R.string.changes_create_switch_action))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                gitInfo.branches.forEach { branch ->
                    val active = branch == gitInfo.branch
                    Surface(
                        onClick = { if (!active) onSwitchBranch(branch, false) },
                        enabled = !busy && !active,
                        shape = KiyoriUiShapes.control,
                        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = branch,
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            if (active) {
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
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun CommitChangesSheet(
    files: List<ChangedFileItem>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCommit: (relativePaths: List<String>, message: String) -> Unit,
) {
    var message by remember { mutableStateOf("") }
    val selectedMap = remember(files) {
        mutableStateMapOf<String, Boolean>().apply {
            files.forEach { put(it.relativePath, true) }
        }
    }
    val selectedPaths = files.map { it.relativePath }.filter { selectedMap[it] == true }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        confirmDismiss = { !busy },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.changes_commit_sheet_title),
            onClose = dismissDrawer,
            scrollableContent = false,
            footer = {
                Button(
                    enabled = !busy && message.trim().isNotEmpty() && selectedPaths.isNotEmpty(),
                    onClick = { onCommit(selectedPaths, message.trim()) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.Commit, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("${stringResource(R.string.changes_commit_submit_action)} (${selectedPaths.size})")
                }
            },
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriOutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    enabled = !busy,
                    label = { Text(stringResource(R.string.changes_commit_message_label)) },
                    placeholder = { Text(stringResource(R.string.changes_commit_message_placeholder)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.changes_files_header, files.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = {
                            val allSelected = selectedPaths.size == files.size
                            files.forEach { selectedMap[it.relativePath] = !allSelected }
                        },
                    ) {
                        Text(stringResource(R.string.changes_commit_select_all))
                    }
                }
                files.forEach { file ->
                    val checked = selectedMap[file.relativePath] == true
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.extraSmall)
                            .clickable(enabled = !busy) { selectedMap[file.relativePath] = !checked }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null, enabled = !busy)
                        Text(
                            text = file.relativePath,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorktreeManagerSheet(
    gitInfo: GitRepositoryInfo,
    canSwitchWorkspace: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSwitchToWorktree: (path: String) -> Unit,
    onCreateAndSwitchWorktree: (targetPath: String, branchName: String) -> Unit,
) {
    var branchInput by remember { mutableStateOf("") }
    var pathInput by remember { mutableStateOf("") }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        confirmDismiss = { !busy },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.changes_worktree_sheet_title),
            onClose = dismissDrawer,
            scrollableContent = false,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.changes_worktree_create_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                KiyoriOutlinedTextField(
                    value = branchInput,
                    onValueChange = { branchInput = it },
                    enabled = !busy,
                    placeholder = { Text(stringResource(R.string.changes_worktree_branch_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                KiyoriOutlinedTextField(
                    value = pathInput,
                    onValueChange = { pathInput = it },
                    enabled = !busy,
                    placeholder = { Text(stringResource(R.string.changes_worktree_path_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = !busy && branchInput.trim().isNotEmpty() && pathInput.trim().startsWith("/"),
                    onClick = { onCreateAndSwitchWorktree(pathInput.trim(), branchInput.trim()) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.changes_worktree_create_action))
                }

                if (gitInfo.worktrees.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    gitInfo.worktrees.forEach { wt ->
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = if (wt.isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = wt.branch,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        if (wt.isCurrent) {
                                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                                                Text(
                                                    text = stringResource(R.string.changes_worktree_current_badge),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = wt.path,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (!wt.isCurrent && canSwitchWorkspace) {
                                    OutlinedButton(
                                        enabled = !busy,
                                        onClick = { onSwitchToWorktree(wt.path) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(stringResource(R.string.changes_worktree_switch_action))
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
