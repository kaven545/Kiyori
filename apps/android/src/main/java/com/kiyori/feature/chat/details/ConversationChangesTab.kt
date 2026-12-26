package com.kiyori.feature.chat.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Clear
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
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.storage.WorkspaceEnvironment
import com.kiyori.platform.storage.WorkspaceEnvironmentKind
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import kotlin.math.roundToInt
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
    diffEditorSlot: (@Composable (fileName: String, diffCode: String, diffRowsEncoded: List<String>, modifier: Modifier) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val engine = remember(context) { WorkspaceChangesEngine(context) }
    val patchRepo = remember(context) {
        runCatching { com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context).patchProposalRepository }
            .getOrNull()
    }
    val allPatchProposals by remember(patchRepo) {
        patchRepo?.allProposals ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val chatPatchProposals = remember(chatId, allPatchProposals) {
        if (chatId.isNullOrBlank()) emptyList() else allPatchProposals.filter { it.chatId == chatId }
    }

    val workspaceSnapshot by remember(chatId, repository) {
        if (chatId.isNullOrBlank() || repository == null) flowOf(null)
        else repository.observeWorkspaceSnapshot(chatId)
    }.collectAsState(initial = null)

    val workspacePath = workspaceSnapshot?.workspace
    val workspaceEnv = workspaceSnapshot?.workspaceEnv
    val projectFolders = workspaceSnapshot?.projectWithFolders?.folders.orEmpty()
    val defaultAndroidRoot = remember(context) {
        runCatching { KiyoriArtifactStoragePolicy.root(context, "android") }
            .getOrDefault("/storage/emulated/0/Download/Kiyori/workspace")
    }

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
    var fileFilterQuery by rememberSaveable(chatId) { mutableStateOf("") }
    var kindFilter by rememberSaveable(chatId) { mutableStateOf<ChangedFileKind?>(null) }
    var sortField by rememberSaveable(chatId) { mutableStateOf(ChangesSortField.PATH) }
    var sortDescending by rememberSaveable(chatId) { mutableStateOf(false) }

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
    val orderedFiles = remember(current?.files, fileFilterQuery, kindFilter, sortField, sortDescending) {
        val files = current?.files.orEmpty()
        val q = fileFilterQuery.trim()
        val byKind = if (kindFilter == null) files else files.filter { it.kind == kindFilter }
        val filtered = if (q.isEmpty()) byKind else byKind.filter {
            it.relativePath.contains(q, ignoreCase = true)
        }
        val sorted = when (sortField) {
            ChangesSortField.PATH -> filtered.sortedBy { it.relativePath.lowercase() }
            ChangesSortField.DELTA -> filtered.sortedWith(
                compareByDescending<ChangedFileItem> { it.addedLines + it.deletedLines }
                    .thenBy { it.relativePath.lowercase() }
            )
            ChangesSortField.KIND -> filtered.sortedWith(
                compareBy<ChangedFileItem> { it.kind.ordinal }
                    .thenBy { it.relativePath.lowercase() }
            )
        }
        if (sortDescending) sorted.asReversed() else sorted
    }

    val listState = rememberLazyListState()

    // 继承宿主 ConversationDetailsScreen 的全屏晨雾玻璃背景，不再二次铺平底色。
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loading || actionBusy) {
                item(key = "changes_loading") {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            statusBanner?.let { (ok, msg) ->
                item(key = "changes_banner") {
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
            }

            if (chatPatchProposals.isNotEmpty() && patchRepo != null) {
                item(key = "codex_patch_proposals") {
                    EnginePatchReviewSection(
                        proposals = chatPatchProposals,
                        onApplySelected = { selected ->
                            scope.launch {
                                var applied = 0
                                var failed = 0
                                for (proposal in selected) {
                                    when (
                                        patchRepo.approveAndApply(
                                            proposalId = proposal.proposalId,
                                            expectedBaseDigest = proposal.baseDigest,
                                            expectedTargetDigest = proposal.targetDigest,
                                            expectedGrantEpoch = proposal.grantEpoch,
                                        )
                                    ) {
                                        is com.kiyori.data.engines.WritebackResult.Applied,
                                        is com.kiyori.data.engines.WritebackResult.AlreadyApplied,
                                        -> applied++
                                        else -> failed++
                                    }
                                }
                                statusBanner = (failed == 0) to if (failed == 0) {
                                    "已应用 $applied 项修改"
                                } else {
                                    "已应用 $applied 项，冲突或失败 $failed 项"
                                }
                                refreshTick++
                            }
                        },
                        onReject = { proposal ->
                            patchRepo.reject(proposal.proposalId)
                        },
                        onUndoApplied = { proposal ->
                            scope.launch {
                                val res = patchRepo.undoApplied(proposal.proposalId)
                                val msg = when (res) {
                                    is com.kiyori.data.engines.WritebackResult.Applied -> "已撤销本次写回"
                                    is com.kiyori.data.engines.WritebackResult.AlreadyApplied -> "已处于目标状态"
                                    is com.kiyori.data.engines.WritebackResult.Conflict -> "目标文件已变化或已删除，无法撤销（${res.reason}）"
                                    is com.kiyori.data.engines.WritebackResult.Rejected -> "撤销被拒绝（${res.reason}）"
                                    is com.kiyori.data.engines.WritebackResult.Uncertain -> "撤销状态未确认（${res.reason}），请刷新核对"
                                }
                                statusBanner = (res is com.kiyori.data.engines.WritebackResult.Applied) to msg
                                refreshTick++
                            }
                        },
                    )
                }
            }

            // 卡片 1：运行环境与 Git 仓库状态卡（多目录项目支持直接切换检视目录）
            item(key = "changes_env_git") {
                EnvironmentAndGitCard(
                    snapshot = current,
                    projectFolders = projectFolders.map { it.path },
                    busy = loading || actionBusy,
                    onRefresh = { refreshTick++ },
                    onOpenWorkspace = onOpenWorkspace,
                    onSwitchProjectFolder = if (onSwitchWorkspace != null) {
                        { folderPath ->
                            scope.launch {
                                actionBusy = true
                                try {
                                    onSwitchWorkspace(folderPath, WorkspaceEnvironment.inferForPath(folderPath))
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    statusBanner = false to (e.message ?: "切换目录失败")
                                } finally {
                                    actionBusy = false
                                }
                            }
                        }
                    } else null,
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
            }

            // 卡片 2：文件更改控制与懒加载列表（大仓库百余文件零掉帧）
            if (current == null || current.mode == ChangesEngineMode.UNBOUND) {
                item(key = "changes_unbound") {
                    WorkspaceSectionCard {
                        KiyoriStateMessage(
                            title = stringResource(R.string.changes_unbound_title),
                            description = "项目外对话默认使用 $defaultAndroidRoot，也可直接查看默认目录变更或选择其他目录。",
                            icon = Icons.Outlined.FolderOpen,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (onSwitchWorkspace != null) {
                                FilledTonalButton(
                                    onClick = {
                                        scope.launch {
                                            actionBusy = true
                                            try {
                                                onSwitchWorkspace(defaultAndroidRoot, null)
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                statusBanner = false to (e.message ?: "打开默认目录失败")
                                            } finally {
                                                actionBusy = false
                                            }
                                        }
                                    },
                                    enabled = !actionBusy,
                                    modifier = Modifier.weight(1f),
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text("查看默认目录", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (onOpenWorkspace != null) {
                                OutlinedButton(
                                    onClick = onOpenWorkspace,
                                    enabled = !actionBusy,
                                    modifier = Modifier.weight(1f),
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text("选择其他目录", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                val touched = current?.auditTouchedPaths.orEmpty()
                if (touched.isNotEmpty()) {
                    item(key = "changes_audit_touched_header") {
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
                }
            } else {
                item(key = "changes_files_controls") {
                    ChangedFilesControlsCard(
                        snapshot = current,
                        hasDisplayedFiles = orderedFiles.isNotEmpty(),
                        filterQuery = fileFilterQuery,
                        onFilterQueryChange = { fileFilterQuery = it },
                        kindFilter = kindFilter,
                        onKindFilterChange = { kindFilter = it },
                        sortField = sortField,
                        onSortFieldChange = { sortField = it },
                        sortDescending = sortDescending,
                        onToggleSortOrder = { sortDescending = !sortDescending },
                    )
                }
                items(
                    items = orderedFiles,
                    key = { file -> "${file.kind.name}:${file.relativePath}" },
                ) { file ->
                    ChangedFileRow(
                        file = file,
                        busy = actionBusy,
                        onInspectDiff = { inspectingFile = file to false },
                        onEditFile = { inspectingFile = file to true },
                        onRevert = { revertTargetFile = file },
                    )
                }
            }
        }
        KiyoriLazyListScrollHandle(
            listState = listState,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }

    // 全屏 Diff 审阅 + 内置 CodeEditor 人工编辑
    inspectingFile?.let { (file, initialEditMode) ->
        val ws = current?.workspacePath
        if (ws != null) {
            val allFiles = current.files
            FileDiffAndEditDialog(
                engine = engine,
                mode = current.mode,
                chatId = chatId,
                workspacePath = ws,
                workspaceEnv = current.workspaceEnv,
                file = file,
                allFiles = allFiles,
                initialEditMode = initialEditMode,
                codeEditorSlot = codeEditorSlot,
                diffEditorSlot = diffEditorSlot,
                onSwitchFile = { nextFile, keepEditMode ->
                    inspectingFile = nextFile to (keepEditMode && nextFile.kind != ChangedFileKind.DELETED)
                },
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
    projectFolders: List<String> = emptyList(),
    busy: Boolean,
    onRefresh: () -> Unit,
    onOpenWorkspace: (() -> Unit)?,
    onSwitchProjectFolder: ((String) -> Unit)? = null,
    onOpenBranches: () -> Unit,
    onOpenWorktrees: () -> Unit,
    onOpenCommit: () -> Unit,
    onPull: () -> Unit,
    onPush: () -> Unit,
    onInitGit: () -> Unit,
) {
    val envKind = remember(snapshot?.workspacePath, snapshot?.workspaceEnv) {
        WorkspaceEnvironment.classify(snapshot?.workspacePath, snapshot?.workspaceEnv)
    }
    val envIcon = when (envKind) {
        WorkspaceEnvironmentKind.LINUX -> Icons.Outlined.Terminal
        WorkspaceEnvironmentKind.REMOTE_SSH, WorkspaceEnvironmentKind.SAF_BOOKMARK -> Icons.Outlined.CloudQueue
        WorkspaceEnvironmentKind.ANDROID_LOCAL -> Icons.Outlined.PhoneAndroid
    }
    val envLabel = when (envKind) {
        WorkspaceEnvironmentKind.LINUX -> stringResource(R.string.workspace_env_linux)
        WorkspaceEnvironmentKind.REMOTE_SSH -> "远程 SSH"
        WorkspaceEnvironmentKind.SAF_BOOKMARK -> snapshot?.workspaceEnv?.removePrefix("repo:").orEmpty().ifBlank { "SAF 书签" }
        WorkspaceEnvironmentKind.ANDROID_LOCAL -> stringResource(R.string.workspace_env_android)
    }
    val envTone = when (envKind) {
        WorkspaceEnvironmentKind.LINUX -> KiyoriSemanticTone.ORANGE
        WorkspaceEnvironmentKind.REMOTE_SSH -> KiyoriSemanticTone.PURPLE
        WorkspaceEnvironmentKind.SAF_BOOKMARK -> KiyoriSemanticTone.CYAN
        WorkspaceEnvironmentKind.ANDROID_LOCAL -> KiyoriSemanticTone.GREEN
    }

    WorkspaceSectionCard {
        if (projectFolders.size > 1 && onSwitchProjectFolder != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                projectFolders.forEach { folder ->
                    val isCurrent = snapshot?.workspacePath?.trimEnd('/') == folder.trimEnd('/')
                    val label = folder.trimEnd('/').substringAfterLast('/').ifBlank { folder }
                    Surface(
                        onClick = { if (!isCurrent && !busy) onSwitchProjectFolder(folder) },
                        shape = KiyoriUiShapes.pill,
                        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = if (isCurrent) 1.dp else 0.75.dp,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (isCurrent) Icons.Outlined.Check else Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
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

private enum class ChangesSortField(val labelRes: Int) {
    PATH(R.string.changes_sort_by_path),
    DELTA(R.string.changes_sort_by_delta),
    KIND(R.string.changes_sort_by_kind),
}

@Composable
private fun ChangedFilesControlsCard(
    snapshot: WorkspaceChangesSnapshot,
    hasDisplayedFiles: Boolean,
    filterQuery: String,
    onFilterQueryChange: (String) -> Unit,
    kindFilter: ChangedFileKind?,
    onKindFilterChange: (ChangedFileKind?) -> Unit,
    sortField: ChangesSortField,
    onSortFieldChange: (ChangesSortField) -> Unit,
    sortDescending: Boolean,
    onToggleSortOrder: () -> Unit,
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

        val presentKinds = remember(snapshot.files) {
            ChangedFileKind.entries.filter { k -> snapshot.files.any { it.kind == k } }
        }
        if (presentKinds.size > 1 || kindFilter != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val options: List<ChangedFileKind?> = listOf(null) + presentKinds
                options.forEach { kind ->
                    val selected = kind == kindFilter
                    val count = if (kind == null) snapshot.files.size else snapshot.files.count { it.kind == kind }
                    val label = when (kind) {
                        null -> "全部 ($count)"
                        ChangedFileKind.MODIFIED -> "修改 ($count)"
                        ChangedFileKind.ADDED -> "新增 ($count)"
                        ChangedFileKind.DELETED -> "删除 ($count)"
                        ChangedFileKind.RENAMED -> "重命名 ($count)"
                    }
                    Surface(
                        onClick = { onKindFilterChange(kind) },
                        shape = KiyoriUiShapes.pill,
                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = if (selected) 1.dp else 0.6.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        ),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        if (snapshot.files.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChangesSortField.entries.forEach { field ->
                        val selected = field == sortField
                        Surface(
                            onClick = { onSortFieldChange(field) },
                            shape = KiyoriUiShapes.pill,
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                width = if (selected) 1.dp else 0.6.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                            ),
                        ) {
                            Text(
                                text = stringResource(field.labelRes),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                WorkspaceSortOrderPill(
                    descending = sortDescending,
                    onClick = onToggleSortOrder,
                )
            }
        }

        if (snapshot.files.size >= 4 || filterQuery.isNotEmpty()) {
            KiyoriSearchField(
                value = filterQuery,
                onValueChange = onFilterQueryChange,
                singleLine = true,
                placeholder = stringResource(R.string.changes_filter_search_hint),
                leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (filterQuery.isNotEmpty()) {
                        IconButton(onClick = { onFilterQueryChange("") }) {
                            Icon(Icons.Outlined.Clear, stringResource(R.string.clear_search), modifier = Modifier.size(18.dp))
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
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
        } else if (!hasDisplayedFiles) {
            ResetResults {
                onFilterQueryChange("")
                onKindFilterChange(null)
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
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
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
    allFiles: List<ChangedFileItem>,
    initialEditMode: Boolean,
    codeEditorSlot: (@Composable (code: String, fileName: String, onCodeChange: (String) -> Unit, modifier: Modifier) -> Unit)?,
    diffEditorSlot: (@Composable (fileName: String, diffCode: String, diffRowsEncoded: List<String>, modifier: Modifier) -> Unit)? = null,
    onSwitchFile: (ChangedFileItem, Boolean) -> Unit,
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
    var saveConflict by remember(file.relativePath) { mutableStateOf<com.kiyori.capability.engines.WorkspaceMutationOutcome.Conflict?>(null) }
    var pendingDiscardAction by remember(file.relativePath) { mutableStateOf<(() -> Unit)?>(null) }
    var showFileSwitcher by remember(file.relativePath) { mutableStateOf(false) }

    val currentIndex = remember(allFiles, file.relativePath) {
        allFiles.indexOfFirst { it.relativePath == file.relativePath }
    }
    val hasPrevFile = currentIndex > 0
    val hasNextFile = currentIndex in 0 until allFiles.lastIndex

    fun requestProtectedAction(action: () -> Unit) {
        if (saving) return
        if (dirty) {
            pendingDiscardAction = action
        } else {
            action()
        }
    }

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
        onDismissRequest = { requestProtectedAction(onDismiss) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = com.kiyori.design.theme.kiyoriMistBackdropColors().sheetFill,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                // 顶部审阅/编辑工具栏：严格通过 statusBarsPadding() 避让状态栏，背景色自然延伸至顶部安全区
                Surface(color = com.kiyori.design.theme.kiyoriMistBackdropColors().chromeFill) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            IconButton(onClick = { requestProtectedAction(onDismiss) }) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.close))
                            }
                            if (allFiles.size > 1) {
                                IconButton(
                                    onClick = { showFileSwitcher = true },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Menu,
                                        contentDescription = "变更文件列表",
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = file.relativePath.substringAfterLast('/'),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (dirty) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary)
                                        )
                                    }
                                }
                                Text(
                                    text = if (allFiles.size > 1 && currentIndex >= 0) {
                                        "${currentIndex + 1}/${allFiles.size} · ${file.relativePath}"
                                    } else {
                                        file.relativePath
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (allFiles.size > 1) {
                                IconButton(
                                    onClick = {
                                        if (hasPrevFile) {
                                            val target = allFiles[currentIndex - 1]
                                            requestProtectedAction { onSwitchFile(target, editMode) }
                                        }
                                    },
                                    enabled = hasPrevFile && !saving,
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.ChevronLeft,
                                        contentDescription = stringResource(R.string.changes_diff_prev_file),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (hasNextFile) {
                                            val target = allFiles[currentIndex + 1]
                                            requestProtectedAction { onSwitchFile(target, editMode) }
                                        }
                                    },
                                    enabled = hasNextFile && !saving,
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.ChevronRight,
                                        contentDescription = stringResource(R.string.changes_diff_next_file),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            IconButton(onClick = onRequestRevert, enabled = !saving, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    Icons.Outlined.Restore,
                                    contentDescription = stringResource(R.string.changes_revert_file),
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            if (editMode) {
                                Button(
                                    enabled = dirty && !saving,
                                    onClick = {
                                        saving = true
                                        saveError = null
                                        saveConflict = null
                                        scope.launch {
                                            try {
                                                val currentDiff = loaded
                                                val outcome = engine.saveEditedFileVerified(
                                                    workspaceEnv = workspaceEnv,
                                                    file = file,
                                                    newContent = draftText,
                                                    expectedBaseDigest = currentDiff?.baseDigestForEdit,
                                                    preserveBom = currentDiff?.preserveBomForEdit ?: false,
                                                    lineEnding = currentDiff?.lineEndingForEdit ?: "\n",
                                                )
                                                when (outcome) {
                                                    is com.kiyori.capability.engines.WorkspaceMutationOutcome.Applied -> {
                                                        dirty = false
                                                        val refreshed = engine.loadFileDiff(mode, chatId, workspacePath, workspaceEnv, file)
                                                        loaded = refreshed
                                                        onSaved()
                                                    }
                                                    is com.kiyori.capability.engines.WorkspaceMutationOutcome.Conflict -> {
                                                        saveConflict = outcome
                                                    }
                                                    is com.kiyori.capability.engines.WorkspaceMutationOutcome.Rejected -> {
                                                        saveError = "无法保存（${outcome.reasonCode}）"
                                                    }
                                                    is com.kiyori.capability.engines.WorkspaceMutationOutcome.Uncertain -> {
                                                        saveError = "保存结果未确认（${outcome.reasonCode}），请重新加载核对"
                                                    }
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
                            WorkspaceTextEditorPanel(
                                fileName = file.relativePath,
                                draftText = draftText,
                                onDraftChange = { updated ->
                                    draftText = updated
                                    dirty = updated != diff.afterText
                                },
                                conflictOutcome = saveConflict,
                                saveErrorMessage = saveError,
                                onReloadLatest = {
                                    saveConflict = null
                                    saveError = null
                                    scope.launch {
                                        loading = true
                                        val refreshed = engine.loadFileDiff(mode, chatId, workspacePath, workspaceEnv, file)
                                        loaded = refreshed
                                        draftText = refreshed.afterText
                                        dirty = false
                                        loading = false
                                    }
                                },
                                onDismissError = { saveError = null },
                                codeEditorSlot = codeEditorSlot,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        }
                        else -> {
                            if (diffEditorSlot != null && diff.diffRows.isNotEmpty()) {
                                val diffCode = remember(diff.diffRows) {
                                    diff.diffRows.joinToString("\n") { it.text }
                                }
                                val diffRowsEncoded = remember(diff.diffRows) {
                                    diff.diffRows.map { row ->
                                        val prefix = when (row.kind) {
                                            DiffLineKind.ADDED -> "A"
                                            DiffLineKind.DELETED -> "R"
                                            DiffLineKind.HUNK_HEADER -> "H"
                                            DiffLineKind.CONTEXT -> "C"
                                        }
                                        "$prefix|${row.oldLineNumber?.toString().orEmpty()}|${row.newLineNumber?.toString().orEmpty()}"
                                    }
                                }
                                diffEditorSlot(
                                    file.relativePath,
                                    diffCode,
                                    diffRowsEncoded,
                                    Modifier.weight(1f).fillMaxWidth(),
                                )
                            } else {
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

    if (showFileSwitcher && allFiles.size > 1) {
        KiyoriModalBottomDrawer(
            onDismissRequest = { showFileSwitcher = false },
        ) { dismissDrawer ->
            val switcherListState = rememberLazyListState()
            KiyoriDrawerScaffold(
                title = "变更文件（${allFiles.size}）",
                onClose = dismissDrawer,
                scrollableContent = false,
                compact = true,
            ) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = switcherListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(allFiles, key = { it.relativePath }) { candidate ->
                            val isCurrent = candidate.relativePath == file.relativePath
                            Surface(
                                onClick = {
                                    dismissDrawer()
                                    if (!isCurrent) {
                                        requestProtectedAction { onSwitchFile(candidate, editMode) }
                                    }
                                },
                                shape = KiyoriUiShapes.control,
                                color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = when {
                                            candidate.untracked || candidate.kind == ChangedFileKind.ADDED -> "A"
                                            candidate.kind == ChangedFileKind.DELETED -> "D"
                                            candidate.kind == ChangedFileKind.RENAMED -> "R"
                                            else -> "M"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            candidate.untracked || candidate.kind == ChangedFileKind.ADDED -> Color(0xFF16A34A)
                                            candidate.kind == ChangedFileKind.DELETED -> Color(0xFFDC2626)
                                            else -> MaterialTheme.colorScheme.primary
                                        },
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = candidate.relativePath.substringAfterLast('/'),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = candidate.relativePath,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (candidate.addedLines > 0 || candidate.deletedLines > 0) {
                                        Text(
                                            text = "+${candidate.addedLines} -${candidate.deletedLines}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (allFiles.size > 5) {
                        KiyoriLazyListScrollHandle(
                            listState = switcherListState,
                            modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }

    pendingDiscardAction?.let { discard ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.changes_unsaved_title),
            message = stringResource(R.string.changes_unsaved_desc),
            confirmText = stringResource(R.string.changes_discard_close),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            onDismiss = { pendingDiscardAction = null },
            onConfirm = {
                pendingDiscardAction = null
                dirty = false
                discard()
            },
        )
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
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // 双指捏合缩放字号（8sp ~ 22sp，默认 12sp），仅在 2+ 指按下时消费事件，绝不阻断单指上下/横向滚动
    var fontSizeSp by rememberSaveable { mutableFloatStateOf(12f) }
    var softWrap by rememberSaveable { mutableStateOf(false) }

    val hunkAnchorIndices = remember(rows) {
        val anchors = mutableListOf<Int>()
        rows.forEachIndexed { idx, row ->
            val isChange = row.kind == DiffLineKind.HUNK_HEADER ||
                row.kind == DiffLineKind.ADDED ||
                row.kind == DiffLineKind.DELETED
            val prevIsChange = idx > 0 && (
                rows[idx - 1].kind == DiffLineKind.HUNK_HEADER ||
                    rows[idx - 1].kind == DiffLineKind.ADDED ||
                    rows[idx - 1].kind == DiffLineKind.DELETED
                )
            if (row.kind == DiffLineKind.HUNK_HEADER || (isChange && !prevIsChange)) {
                anchors.add(idx)
            }
        }
        anchors
    }
    var activeHunkCursor by remember(rows) { mutableIntStateOf(-1) }
    val zoomPercent = ((fontSizeSp / 12f) * 100f).roundToInt()

    Column(modifier = modifier.background(MaterialTheme.colorScheme.surface)) {
        // 紧凑差异控制栏：缩放（A- / %复位 / A+）、变更块上下跳转、自动换行
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = { fontSizeSp = (fontSizeSp - 1.5f).coerceIn(8f, 22f) },
                    enabled = fontSizeSp > 8.1f,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Outlined.ZoomOut, contentDescription = null, modifier = Modifier.size(17.dp))
                }
                Surface(
                    onClick = { fontSizeSp = 12f },
                    shape = KiyoriUiShapes.pill,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Text(
                        text = "$zoomPercent%",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                IconButton(
                    onClick = { fontSizeSp = (fontSizeSp + 1.5f).coerceIn(8f, 22f) },
                    enabled = fontSizeSp < 21.9f,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Outlined.ZoomIn, contentDescription = null, modifier = Modifier.size(17.dp))
                }

                Spacer(Modifier.weight(1f))

                if (hunkAnchorIndices.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            val nextIdx = if (activeHunkCursor <= 0) hunkAnchorIndices.lastIndex else activeHunkCursor - 1
                            activeHunkCursor = nextIdx
                            scope.launch { listState.animateScrollToItem(hunkAnchorIndices[nextIdx]) }
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            Icons.Outlined.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.changes_diff_prev_hunk),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Text(
                        text = "${if (activeHunkCursor >= 0) activeHunkCursor + 1 else 0}/${hunkAnchorIndices.size}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    IconButton(
                        onClick = {
                            val nextIdx = if (activeHunkCursor >= hunkAnchorIndices.lastIndex) 0 else activeHunkCursor + 1
                            activeHunkCursor = nextIdx
                            scope.launch { listState.animateScrollToItem(hunkAnchorIndices[nextIdx]) }
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            Icons.Outlined.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.changes_diff_next_hunk),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                Surface(
                    onClick = { softWrap = !softWrap },
                    shape = KiyoriUiShapes.pill,
                    color = if (softWrap) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = 0.6.dp,
                        color = if (softWrap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.WrapText,
                            contentDescription = stringResource(R.string.changes_diff_wrap_toggle),
                            tint = if (softWrap) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.changes_diff_wrap_toggle),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (softWrap) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) {
                                val zoom = event.calculateZoom()
                                if (zoom != 1f && zoom.isFinite()) {
                                    fontSizeSp = (fontSizeSp * zoom).coerceIn(8f, 22f)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                            if (pressedCount == 0) break
                        }
                    }
                },
        ) {
            val codeFontSize = fontSizeSp.sp
            val lineNumberFontSize = (fontSizeSp * 0.86f).coerceIn(7.5f, 18f).sp
            val lineHeightSp = (fontSizeSp * 1.42f).sp

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                itemsIndexed(rows, key = { index, _ -> index }) { _, row ->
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
                    val rowModifier = Modifier
                        .fillMaxWidth()
                        .background(bg)
                        .then(if (!softWrap) Modifier.horizontalScroll(hScroll) else Modifier)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                    Row(
                        modifier = rowModifier,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = row.oldLineNumber?.toString()?.padStart(4, ' ') ?: "    ",
                            fontSize = lineNumberFontSize,
                            lineHeight = lineHeightSp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = row.newLineNumber?.toString()?.padStart(4, ' ') ?: "    ",
                            fontSize = lineNumberFontSize,
                            lineHeight = lineHeightSp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "$marker ${row.text}",
                            fontSize = codeFontSize,
                            lineHeight = lineHeightSp,
                            fontFamily = FontFamily.Monospace,
                            color = fg,
                            softWrap = softWrap,
                            modifier = if (softWrap) Modifier.weight(1f) else Modifier,
                        )
                    }
                }
            }
            KiyoriLazyListScrollHandle(
                listState = listState,
                modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
            )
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
