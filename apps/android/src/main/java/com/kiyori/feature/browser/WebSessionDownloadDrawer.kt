package com.kiyori.feature.browser

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadItem
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadUiState
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionDirectoryPickerCoordinator
import com.kiyori.design.theme.KiyoriAccentTheme
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.BrowserDownloadBatchAction
import com.kiyori.runtime.browser.browser.BrowserDownloadDrawerActionType
import com.kiyori.runtime.browser.browser.BrowserDownloadDrawerTab
import com.kiyori.runtime.browser.browser.BrowserDownloadEngine
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.browser.browser.BrowserDownloadRenameMode
import com.kiyori.runtime.browser.browser.BrowserDownloadSection
import com.kiyori.runtime.browser.browser.BrowserDownloadSettingsStore
import com.kiyori.runtime.browser.browser.BrowserDownloadSortMode
import com.kiyori.runtime.browser.browser.BrowserDownloadStatusFilter
import com.kiyori.runtime.browser.browser.browserDownloadBatchEligibleTaskIds
import com.kiyori.runtime.browser.browser.browserDownloadBatchSelectionEligible
import com.kiyori.runtime.browser.browser.browserDownloadCategory
import com.kiyori.runtime.browser.browser.browserDownloadDisplayUrl
import com.kiyori.runtime.browser.browser.browserDownloadDrawerActions
import com.kiyori.runtime.browser.browser.buildBrowserDownloadSections
import com.kiyori.runtime.browser.browser.confirmedBrowserDownloadTargets
import com.kiyori.runtime.browser.browser.filterBrowserDownloadDrawerItems
import com.kiyori.runtime.browser.browser.isBrowserDownloadPlayWhileDownloadingEligible
import com.kiyori.runtime.browser.browser.sortBrowserDownloadDrawerItems
import com.kiyori.runtime.browser.browser.toggleAllBrowserDownloadSelections
import com.kiyori.runtime.browser.browser.toggleBrowserDownloadSelection
import com.kiyori.ui.components.KiyoriSegmentedOption
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriSheetBackHandler
import com.kiyori.ui.components.KiyoriSheetNavigator
import com.kiyori.ui.components.rememberKiyoriSheetBackStack
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.launch

private const val DOWNLOAD_DRAWER_TAG = "WebSessionDownloadDrawer"

private sealed interface DownloadSheetStep {
    data object List : DownloadSheetStep
    data class Detail(val taskId: String) : DownloadSheetStep
}

private data class BrowserDownloadDeleteRequest(
    val items: List<BrowserDownloadItem>,
    val message: String,
    val forceRecordsOnly: Boolean = false,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WebSessionDownloadSheet(
    uiState: BrowserDownloadUiState,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Unit,
    onDeleteDownload: (String, Boolean) -> Unit,
    onOpenDownloadedFile: (String) -> Unit,
    onOpenDownloadFileManager: () -> Unit,
    onStartManualDownload: (String, String, String, BrowserDownloadEngine) -> Boolean,
    onRedownload: (String) -> Unit,
    onRenameDownload: (String, String, BrowserDownloadRenameMode) -> Unit,
    onMoveDownload: (String, String) -> Unit,
    onCopyDownloadUrl: (String) -> Unit,
    onShareDownload: (String) -> Unit,
    onCopyDownloadLocation: (String) -> Unit,
    onTransferDownload: (String) -> Unit,
    onMergeDownloadToMp4: (String) -> Unit,
    onOpenDownloadSettings: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onPlayWhileDownloading: (String) -> Unit = {},
    onSwitchBrowserSection: ((BrowserSecondarySection) -> Unit)? = null,
    systemBackEnabled: Boolean = true,
) = KiyoriAccentTheme {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val settingsStore = remember(context) { BrowserDownloadSettingsStore.getInstance(context) }
    val settings by settingsStore.state.collectAsState()
    val navigatorBackStack = rememberKiyoriSheetBackStack<DownloadSheetStep>(DownloadSheetStep.List)
    val tabs = remember { BrowserDownloadDrawerTab.entries.toList() }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val selectedTab = tabs[pagerState.currentPage]
    var sortMode by remember { mutableStateOf(BrowserDownloadSortMode.NEWEST) }
    var batchAction by remember { mutableStateOf<BrowserDownloadBatchAction?>(null) }
    val batchMode = batchAction != null
    var showTime by remember { mutableStateOf(false) }
    var classify by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf(BrowserDownloadStatusFilter.ALL) }
    var selectedTaskIds by remember { mutableStateOf(emptySet<String>()) }
    var showTopMenu by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var deleteRequest by remember { mutableStateOf<BrowserDownloadDeleteRequest?>(null) }
    var cancelRequest by remember { mutableStateOf<List<BrowserDownloadItem>?>(null) }
    var actionItem by remember { mutableStateOf<BrowserDownloadItem?>(null) }
    var renameItem by remember { mutableStateOf<BrowserDownloadItem?>(null) }
    var renameMode by remember { mutableStateOf(BrowserDownloadRenameMode.RENAME) }
    val pageBackground = Color.Transparent

    val visibleItems =
        remember(uiState.tasks, selectedTab, sortMode, statusFilter, searchQuery) {
            sortBrowserDownloadDrawerItems(
                filterBrowserDownloadDrawerItems(
                    items = uiState.tasks,
                    tab = selectedTab,
                    statusFilter = statusFilter,
                    query = searchQuery,
                ),
                sortMode,
            )
        }
    val eligibleVisibleTaskIds =
        remember(visibleItems, batchAction) {
            batchAction
                ?.let { action ->
                    browserDownloadBatchEligibleTaskIds(visibleItems, action)
                }
                .orEmpty()
        }
    val allEligibleVisibleItemsSelected =
        eligibleVisibleTaskIds.isNotEmpty() &&
            eligibleVisibleTaskIds.all(selectedTaskIds::contains)
    val selectedVisibleItems =
        remember(visibleItems, selectedTaskIds, batchAction) {
            visibleItems.filter { item ->
                item.id in selectedTaskIds &&
                    batchAction?.let { action ->
                        browserDownloadBatchSelectionEligible(item, action)
                    } != false
            }
        }

    fun launchMoveDirectoryPicker(taskId: String) {
        WebSessionDirectoryPickerCoordinator.launch(context) { treeUriString ->
            if (treeUriString != null) {
                val uri = treeUriString.toUri()
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                    onMoveDownload(taskId, treeUriString)
                } catch (error: Exception) {
                    BrowserDownloadManager.getInstance(context)
                        .releasePersistedDirectoryPermissionIfUnused(treeUriString)
                    AppLogger.e(DOWNLOAD_DRAWER_TAG, "Failed to persist selected download directory", error)
                    snackbarFeedback.show(error.message ?: "无法使用所选目录")
                }
            }
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        selectedTaskIds = emptySet()
        batchAction = null
        if (selectedTab == BrowserDownloadDrawerTab.DOWNLOADED) {
            statusFilter = BrowserDownloadStatusFilter.ALL
        }
    }

    LaunchedEffect(visibleItems, batchAction) {
        selectedTaskIds =
            selectedTaskIds.intersect(
                browserDownloadBatchEligibleTaskIds(
                    items = visibleItems,
                    action = batchAction ?: return@LaunchedEffect,
                ),
            )
    }

    LaunchedEffect(uiState.tasks) {
        val activeDetail = navigatorBackStack.current as? DownloadSheetStep.Detail
        if (activeDetail != null && uiState.tasks.none { it.id == activeDetail.taskId }) {
            navigatorBackStack.pop()
        }
    }

    fun enterBatchMode(
        action: BrowserDownloadBatchAction,
        item: BrowserDownloadItem? = null,
    ) {
        // Batch cancel must retain cancellation semantics. Reusing delete mode here would remove
        // records and partial files when the user explicitly selected the reference "批量取消" action.
        batchAction = action
        selectedTaskIds =
            item
                ?.takeIf { candidate -> browserDownloadBatchSelectionEligible(candidate, action) }
                ?.let { candidate -> setOf(candidate.id) }
                .orEmpty()
    }

    fun leaveBatchMode() {
        selectedTaskIds = emptySet()
        batchAction = null
    }

    Box(modifier = modifier.fillMaxSize()) {
        KiyoriSheetNavigator(
            backStack = navigatorBackStack,
            modifier = Modifier.fillMaxSize(),
        ) { step ->
            when (step) {
                DownloadSheetStep.List -> {
                    // 按 LIFO 注册顺序：先退出批量选择 -> 再清空搜索词 -> 最后交给外层关闭抽屉。
                    KiyoriSheetBackHandler(enabled = systemBackEnabled && searchQuery.isNotBlank()) {
                        searchQuery = ""
                    }
                    KiyoriSheetBackHandler(enabled = systemBackEnabled && batchMode) {
                        leaveBatchMode()
                    }
                    Column(
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        WebSessionDrawerHeader(
                            title = if (batchMode) "已选 ${selectedVisibleItems.size} 项" else "我的下载",
                            leadingIcon = Icons.Outlined.Download,
                            tone = WebSessionBrowserMenuTone.DOWNLOADS,
                            keepActionsWithTitle = true,
                            titleActions = {
                                Box(
                                    modifier =
                                        Modifier
                                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                            .clip(WebSessionDrawerTitleActionShape)
                                            .semantics { contentDescription = "下载管理菜单" }
                                            .clickable { showTopMenu = true },
                                    contentAlignment = WebSessionDrawerTitleActionContentAlignment,
                                ) {
                                    DownloadMenuTrigger()
                                    DownloadTopMenu(
                                        expanded = showTopMenu,
                                        tab = selectedTab,
                                        batchAction = batchAction,
                                        showTime = showTime,
                                        classify = classify,
                                        onDismiss = { showTopMenu = false },
                                        onSort = {
                                            showTopMenu = false
                                            showSortDialog = true
                                        },
                                        onStartBatchDelete = {
                                            showTopMenu = false
                                            enterBatchMode(BrowserDownloadBatchAction.DELETE)
                                        },
                                        onStartBatchCancel = {
                                            showTopMenu = false
                                            enterBatchMode(BrowserDownloadBatchAction.CANCEL)
                                        },
                                        onExitBatch = {
                                            showTopMenu = false
                                            leaveBatchMode()
                                        },
                                        onOpenFileManager = {
                                            showTopMenu = false
                                            onOpenDownloadFileManager()
                                        },
                                        onToggleTime = {
                                            showTopMenu = false
                                            showTime = !showTime
                                        },
                                        onToggleClassify = {
                                            showTopMenu = false
                                            classify = !classify
                                        },
                                        onOpenSettings = onOpenDownloadSettings?.let { openSettings ->
                                            {
                                                showTopMenu = false
                                                openSettings()
                                            }
                                        },
                                    )
                                }
                            },
                            actions = {
                                if (batchMode) {
                                    WebSessionHeaderOutlinedActionButton(
                                        title = if (allEligibleVisibleItemsSelected) "取消全选" else "全选",
                                        enabled = eligibleVisibleTaskIds.isNotEmpty(),
                                        onClick = {
                                            selectedTaskIds =
                                                toggleAllBrowserDownloadSelections(
                                                    selectedTaskIds = selectedTaskIds,
                                                    eligibleTaskIds = eligibleVisibleTaskIds,
                                                )
                                        },
                                    )
                                } else {
                                    WebSessionHeaderOutlinedActionButton(title = "新增", onClick = { showAddDialog = true })
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                WebSessionHeaderOutlinedActionButton(
                                    tone = if (batchAction != BrowserDownloadBatchAction.CANCEL) KiyoriSemanticTone.RED else null,
                                    title =
                                        when (batchAction) {
                                            BrowserDownloadBatchAction.DELETE -> "删除"
                                            BrowserDownloadBatchAction.CANCEL -> "取消"
                                            null -> "清理"
                                        },
                                    enabled =
                                        if (batchMode) {
                                            selectedVisibleItems.isNotEmpty()
                                        } else {
                                            visibleItems.any { item ->
                                                selectedTab == BrowserDownloadDrawerTab.DOWNLOADED ||
                                                    item.status == "failed" ||
                                                    item.status == "canceled"
                                            }
                                        },
                                    onClick = {
                                        val targets =
                                            if (batchMode) {
                                                selectedVisibleItems
                                            } else if (selectedTab == BrowserDownloadDrawerTab.DOWNLOADED) {
                                                visibleItems
                                            } else {
                                                visibleItems.filter { item ->
                                                    item.status == "failed" || item.status == "canceled"
                                                }
                                            }
                                        if (targets.isNotEmpty()) {
                                            when (batchAction) {
                                                BrowserDownloadBatchAction.CANCEL -> cancelRequest = targets
                                                BrowserDownloadBatchAction.DELETE,
                                                null ->
                                                    deleteRequest =
                                                        BrowserDownloadDeleteRequest(
                                                            items = targets,
                                                            message =
                                                                if (batchMode) {
                                                                    "确认删除已选择的 ${targets.size} 项下载吗？"
                                                                } else if (selectedTab == BrowserDownloadDrawerTab.DOWNLOADED) {
                                                                    "确认清理当前列表中的 ${targets.size} 条下载记录吗？"
                                                                } else {
                                                                    "确认清理 ${targets.size} 条失败或已取消任务吗？"
                                                                },
                                                        )
                                            }
                                        }
                                    },
                                )
                            },
                        )

                        if (onSwitchBrowserSection != null && !batchMode) {
                            BrowserSecondarySectionTabs(
                                current = BrowserSecondarySection.DOWNLOADS,
                                onSelect = onSwitchBrowserSection,
                            )
                        }

                        val downloadedCount = remember(uiState.tasks) { uiState.tasks.count { it.status == "completed" } }
                        val downloadingCount = remember(uiState.tasks) { uiState.tasks.count { it.status != "completed" } }
                        KiyoriSegmentedPill(
                            options = tabs.map { tab ->
                                val count = if (tab == BrowserDownloadDrawerTab.DOWNLOADED) downloadedCount else downloadingCount
                                val baseLabel = if (tab == BrowserDownloadDrawerTab.DOWNLOADED) "已下载" else "下载中"
                                KiyoriSegmentedOption(
                                    value = tab,
                                    label = if (count > 0) "$baseLabel ($count)" else baseLabel,
                                )
                            },
                            selectedValue = selectedTab,
                            onSelect = { tab ->
                                val targetIndex = tabs.indexOf(tab)
                                if (targetIndex >= 0) {
                                    scope.launch { pagerState.animateScrollToPage(targetIndex) }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        )

                        DownloadSearchAndFilterBar(
                            query = searchQuery,
                            onQueryChange = { value -> searchQuery = value },
                            tab = selectedTab,
                            statusFilter = statusFilter,
                            onStatusFilterChange = { value -> statusFilter = value },
                        )

                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize().background(pageBackground),
                        ) { page ->
                            val tab = tabs[page]
                            val pageItems =
                                remember(uiState.tasks, tab, sortMode, statusFilter, searchQuery) {
                                    sortBrowserDownloadDrawerItems(
                                        filterBrowserDownloadDrawerItems(
                                            items = uiState.tasks,
                                            tab = tab,
                                            statusFilter = statusFilter,
                                            query = searchQuery,
                                        ),
                                        sortMode,
                                    )
                                }
                            val sections =
                                remember(pageItems, classify) {
                                    buildBrowserDownloadSections(pageItems, classify)
                                }
                            DownloadRecordsPage(
                                tab = tab,
                                sections = sections,
                                batchAction = batchAction,
                                selectedTaskIds = selectedTaskIds,
                                showTime = showTime,
                                hasActiveFilters =
                                    searchQuery.isNotBlank() ||
                                        (
                                            tab == BrowserDownloadDrawerTab.DOWNLOADING &&
                                                statusFilter != BrowserDownloadStatusFilter.ALL
                                        ),
                                pageBackground = pageBackground,
                                onToggleSelection = { item ->
                                    selectedTaskIds = toggleBrowserDownloadSelection(selectedTaskIds, item.id)
                                },
                                onOpenItem = onOpenDownloadedFile,
                                onOpenDetail = { item ->
                                    navigatorBackStack.push(DownloadSheetStep.Detail(item.id))
                                },
                                onPlayWhileDownloading = onPlayWhileDownloading,
                                onShowActions = { item -> actionItem = item },
                                onPauseDownload = onPauseDownload,
                                onResumeDownload = onResumeDownload,
                                onCancelDownload = onCancelDownload,
                                onRetryDownload = onRetryDownload,
                                onDeleteItem = { item ->
                                    deleteRequest =
                                        BrowserDownloadDeleteRequest(
                                            items = listOf(item),
                                            message = "确认删除“${item.fileName}”吗？",
                                        )
                                },
                            )
                        }
                    }
                }

                is DownloadSheetStep.Detail -> {
                    val liveItem = uiState.tasks.firstOrNull { it.id == step.taskId }
                    if (liveItem != null) {
                        DownloadTaskDetailStep(
                            item = liveItem,
                            onBack = { navigatorBackStack.pop() },
                            onOpenFile = { onOpenDownloadedFile(liveItem.id) },
                            onPlayWhileDownloading = { onPlayWhileDownloading(liveItem.id) },
                            onPause = { onPauseDownload(liveItem.id) },
                            onResume = { onResumeDownload(liveItem.id) },
                            onCancel = { onCancelDownload(liveItem.id) },
                            onRetry = { onRetryDownload(liveItem.id) },
                            onRename = {
                                renameItem = liveItem
                                renameMode = BrowserDownloadRenameMode.RENAME
                            },
                            onChangeSuffix = {
                                renameItem = liveItem
                                renameMode = BrowserDownloadRenameMode.SUFFIX
                            },
                            onMoveFolder = { launchMoveDirectoryPicker(liveItem.id) },
                            onCopyUrl = { onCopyDownloadUrl(liveItem.id) },
                            onCopyLocation = { onCopyDownloadLocation(liveItem.id) },
                            onShareFile = { onShareDownload(liveItem.id) },
                            onRedownload = { onRedownload(liveItem.id) },
                            onTransferToPublic = { onTransferDownload(liveItem.id) },
                            onMergeToMp4 = { onMergeDownloadToMp4(liveItem.id) },
                            onDeleteRecordOnly = {
                                deleteRequest =
                                    BrowserDownloadDeleteRequest(
                                        items = listOf(liveItem),
                                        message = "仅删除“${liveItem.fileName}”的下载记录，保留已保存的本地文件。",
                                        forceRecordsOnly = true,
                                    )
                            },
                            onDeleteWithLocalFile = {
                                deleteRequest =
                                    BrowserDownloadDeleteRequest(
                                        items = listOf(liveItem),
                                        message = "确认同时删除“${liveItem.fileName}”的下载记录和磁盘本地文件吗？",
                                        forceRecordsOnly = false,
                                    )
                            },
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarFeedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 10.dp),
        )

        if (showTopMenu) {
            WebSessionBrowserPopupScrim(onDismissRequest = { showTopMenu = false })
        }
    }

    if (showSortDialog) {
        DownloadSortDialog(
            currentMode = sortMode,
            onDismiss = { showSortDialog = false },
            onSelect = { selectedMode ->
                sortMode = selectedMode
                showSortDialog = false
            },
        )
    }

    if (showAddDialog) {
        AddBrowserDownloadDialog(
            settings = settings,
            onDismiss = { showAddDialog = false },
            onConfirm = { fileName, url, suffix, engine ->
                val accepted = onStartManualDownload(fileName, url, suffix, engine)
                if (accepted) {
                    showAddDialog = false
                    // 系统任务由 Android 管理，跳到内置列表会误导用户以为创建失败。
                    if (engine == BrowserDownloadEngine.INTERNAL) {
                        scope.launch {
                            pagerState.animateScrollToPage(
                                tabs.indexOf(BrowserDownloadDrawerTab.DOWNLOADING),
                            )
                        }
                    }
                }
                accepted
            },
        )
    }

    deleteRequest?.let { request ->
        fun confirmDelete(withFiles: Boolean) {
            if (deleteRequest !== request) return
            deleteRequest = null
            val targets = confirmedBrowserDownloadTargets(request.items, uiState.tasks, BrowserDownloadBatchAction.DELETE)
            if (targets == null) {
                snackbarFeedback.show("任务状态或保存位置已变化，请重新确认删除范围")
                return
            }
            targets.forEach { item ->
                onDeleteDownload(item.id, withFiles && item.status == "completed" && item.canDeleteFile)
            }
            leaveBatchMode()
            if (navigatorBackStack.canPop) {
                navigatorBackStack.pop()
            }
        }
        val fileCount =
            if (request.forceRecordsOnly) 0
            else request.items.count { it.status == "completed" && it.canDeleteFile }
        DownloadConfirmationDialog(
            title = if (request.forceRecordsOnly) "仅删除记录" else "删除下载记录",
            message = request.message + when {
                request.forceRecordsOnly -> ""
                fileCount > 0 -> " 请选择仅移除列表记录，或同时删除其中 $fileCount 个本地文件。"
                else -> " 未完成的下载将停止并清除临时分片。"
            },
            confirmLabel = if (fileCount > 0) "删除记录与本地文件" else "仅删除记录",
            onDismiss = { deleteRequest = null },
            onRecordsOnly = if (fileCount > 0) ({ confirmDelete(false) }) else null,
            onConfirm = { confirmDelete(fileCount > 0) },
        )
    }

    cancelRequest?.let { items ->
        DownloadConfirmationDialog(
            title = "取消下载",
            message = "停止已选择的 ${items.size} 项下载并保留任务记录？",
            confirmLabel = "取消下载",
            onDismiss = { cancelRequest = null },
            onConfirm = {
                if (cancelRequest === items) {
                    cancelRequest = null
                    val targets = confirmedBrowserDownloadTargets(items, uiState.tasks, BrowserDownloadBatchAction.CANCEL)
                    if (targets == null) {
                        snackbarFeedback.show("任务状态已变化，请重新选择要取消的下载")
                    } else {
                        targets.forEach { onCancelDownload(it.id) }
                        leaveBatchMode()
                    }
                }
            },
        )
    }

    actionItem?.let { item ->
        val actions =
            buildList {
                add(
                    BrowserDownloadDrawerAction("任务详情") {
                        actionItem = null
                        navigatorBackStack.push(DownloadSheetStep.Detail(item.id))
                    },
                )
                browserDownloadDrawerActions(item).forEach { actionType ->
                    add(
                        when (actionType) {
                            BrowserDownloadDrawerActionType.PLAY_WHILE_DOWNLOADING ->
                                BrowserDownloadDrawerAction("边下边播") {
                                    actionItem = null
                                    onPlayWhileDownloading(item.id)
                                }
                            BrowserDownloadDrawerActionType.DELETE ->
                                BrowserDownloadDrawerAction("删除下载") {
                                    actionItem = null
                                    deleteRequest =
                                        BrowserDownloadDeleteRequest(
                                            items = listOf(item),
                                            message = "确认删除“${item.fileName}”吗？",
                                        )
                                }
                            BrowserDownloadDrawerActionType.BATCH_DELETE ->
                                BrowserDownloadDrawerAction("批量删除") {
                                    actionItem = null
                                    enterBatchMode(BrowserDownloadBatchAction.DELETE, item)
                                }
                            BrowserDownloadDrawerActionType.REDOWNLOAD ->
                                BrowserDownloadDrawerAction("重新下载") {
                                    actionItem = null
                                    onRedownload(item.id)
                                }
                            BrowserDownloadDrawerActionType.RENAME ->
                                BrowserDownloadDrawerAction("重命名") {
                                    actionItem = null
                                    renameItem = item
                                    renameMode = BrowserDownloadRenameMode.RENAME
                                }
                            BrowserDownloadDrawerActionType.CHANGE_SUFFIX ->
                                BrowserDownloadDrawerAction("修改后缀") {
                                    actionItem = null
                                    renameItem = item
                                    renameMode = BrowserDownloadRenameMode.SUFFIX
                                }
                            BrowserDownloadDrawerActionType.MOVE_FOLDER ->
                                BrowserDownloadDrawerAction("移动到文件夹") {
                                    actionItem = null
                                    launchMoveDirectoryPicker(item.id)
                                }
                            BrowserDownloadDrawerActionType.COPY_URL ->
                                BrowserDownloadDrawerAction("复制下载链接") {
                                    actionItem = null
                                    onCopyDownloadUrl(item.id)
                                }
                            BrowserDownloadDrawerActionType.SHARE_FILE ->
                                BrowserDownloadDrawerAction("分享本地文件") {
                                    actionItem = null
                                    onShareDownload(item.id)
                                }
                            BrowserDownloadDrawerActionType.COPY_LOCATION ->
                                BrowserDownloadDrawerAction("复制文件路径") {
                                    actionItem = null
                                    onCopyDownloadLocation(item.id)
                                }
                            BrowserDownloadDrawerActionType.TRANSFER_TO_PUBLIC ->
                                BrowserDownloadDrawerAction("转存到公开目录") {
                                    actionItem = null
                                    onTransferDownload(item.id)
                                }
                            BrowserDownloadDrawerActionType.MERGE_TO_MP4 ->
                                BrowserDownloadDrawerAction("合并为 MP4") {
                                    actionItem = null
                                    onMergeDownloadToMp4(item.id)
                                }
                            BrowserDownloadDrawerActionType.PAUSE ->
                                BrowserDownloadDrawerAction("暂停下载") {
                                    actionItem = null
                                    onPauseDownload(item.id)
                                }
                            BrowserDownloadDrawerActionType.RESUME ->
                                BrowserDownloadDrawerAction("继续下载") {
                                    actionItem = null
                                    onResumeDownload(item.id)
                                }
                            BrowserDownloadDrawerActionType.CANCEL ->
                                BrowserDownloadDrawerAction("取消下载") {
                                    actionItem = null
                                    onCancelDownload(item.id)
                                }
                            BrowserDownloadDrawerActionType.RETRY ->
                                BrowserDownloadDrawerAction("重试下载") {
                                    actionItem = null
                                    onRetryDownload(item.id)
                                }
                            BrowserDownloadDrawerActionType.BATCH_CANCEL ->
                                BrowserDownloadDrawerAction("批量取消") {
                                    actionItem = null
                                    enterBatchMode(BrowserDownloadBatchAction.CANCEL, item)
                                }
                        },
                    )
                }
            }
        DownloadActionDialog(
            actions = actions,
            columns = if (item.status == "completed") 2 else 1,
            onDismiss = { actionItem = null },
        )
    }

    renameItem?.let { item ->
        RenameBrowserDownloadDialog(
            item = item,
            mode = renameMode,
            onDismiss = { renameItem = null },
            onConfirm = { targetName ->
                onRenameDownload(item.id, targetName, renameMode)
                renameItem = null
            },
        )
    }
}

@Composable
private fun DownloadMenuTrigger(modifier: Modifier = Modifier) {
    val iconColor = WebSessionBrowserMenuTone.DOWNLOADS.resolveColors().icon
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(11.dp, 16.dp, 16.dp, 11.dp).forEach { height ->
            Box(
                modifier =
                    Modifier
                        .width(2.dp)
                        .height(height)
                        .background(iconColor, KiyoriUiShapes.pill),
            )
        }
    }
}

@Composable
private fun DownloadSearchAndFilterBar(
    query: String,
    onQueryChange: (String) -> Unit,
    tab: BrowserDownloadDrawerTab,
    statusFilter: BrowserDownloadStatusFilter,
    onStatusFilterChange: (BrowserDownloadStatusFilter) -> Unit,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    // 直接继承外层 KiyoriAccentTheme 晨雾画布，不再套用不透明 KiyoriBrowserTheme 阻断主题一致性。
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        WebSessionSearchField(
            value = query,
            onValueChange = onQueryChange,
            onClear = { onQueryChange("") },
            placeholder = "搜索文件名、来源或错误",
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
        )
        AnimatedVisibility(
            visible = tab == BrowserDownloadDrawerTab.DOWNLOADING,
            enter = KiyoriMotion.panelEnter(reducedMotion),
            exit = KiyoriMotion.panelExit(reducedMotion),
        ) {
            Column {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BrowserDownloadStatusFilter.entries.forEach { filter ->
                        val selected = statusFilter == filter
                        WebSessionFilterChip(
                            label = downloadStatusFilterLabel(filter),
                            selected = selected,
                            tone = WebSessionBrowserMenuTone.DOWNLOADS,
                            onClick = { onStatusFilterChange(filter) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadRecordsPage(
    tab: BrowserDownloadDrawerTab,
    sections: List<BrowserDownloadSection>,
    batchAction: BrowserDownloadBatchAction?,
    selectedTaskIds: Set<String>,
    showTime: Boolean,
    hasActiveFilters: Boolean,
    pageBackground: Color,
    onToggleSelection: (BrowserDownloadItem) -> Unit,
    onOpenItem: (String) -> Unit,
    onOpenDetail: (BrowserDownloadItem) -> Unit,
    onPlayWhileDownloading: (String) -> Unit,
    onShowActions: (BrowserDownloadItem) -> Unit,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Unit,
    onDeleteItem: (BrowserDownloadItem) -> Unit,
) {
    val batchMode = batchAction != null
    val hasItems = sections.any { section -> section.items.isNotEmpty() }
    if (!hasItems) {
        Box(
            modifier = Modifier.fillMaxSize().background(pageBackground).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            WebSessionEmptyState(
                icon = Icons.Outlined.Download,
                title =
                    if (hasActiveFilters) {
                        "没有匹配的下载任务"
                    } else if (tab == BrowserDownloadDrawerTab.DOWNLOADING) {
                        "当前没有下载任务"
                    } else {
                        "当前没有已下载文件"
                    },
                message =
                    if (hasActiveFilters) {
                        "可清空关键词或切换筛选状态"
                    } else if (tab == BrowserDownloadDrawerTab.DOWNLOADING) {
                        "点击右上角“新增”可创建手动下载任务"
                    } else {
                        "下载完成的文件会显示在这里"
                    },
                tone = WebSessionBrowserMenuTone.DOWNLOADS,
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(pageBackground).padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Spacer(modifier = Modifier.height(6.dp)) }
        sections.forEach { section ->
            section.category?.let { category ->
                item(key = "header_${tab.name}_${category.name}") {
                    WebSessionSectionLabel(
                        text = downloadCategoryLabel(category),
                        tone = WebSessionBrowserMenuTone.DOWNLOADS,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp).semantics { heading() },
                    )
                }
            }
            items(section.items, key = { item -> "${tab.name}_${item.id}" }) { item ->
                val batchSelectionEnabled =
                    batchAction?.let { action ->
                        browserDownloadBatchSelectionEligible(item, action)
                    } == true
                DownloadDrawerTaskCard(
                    item = item,
                    batchMode = batchMode,
                    batchSelectionEnabled = batchSelectionEnabled,
                    selected = batchSelectionEnabled && item.id in selectedTaskIds,
                    showTime = showTime,
                    onClick = {
                        if (batchMode) {
                            if (batchSelectionEnabled) onToggleSelection(item)
                        } else if (item.status == "completed") {
                            onOpenItem(item.id)
                        } else {
                            onOpenDetail(item)
                        }
                    },
                    onLongClick = {
                        if (batchMode) {
                            if (batchSelectionEnabled) onToggleSelection(item)
                        } else {
                            onShowActions(item)
                        }
                    },
                    onOpenDetail = { onOpenDetail(item) },
                    onShowActions = { onShowActions(item) },
                    onPlayWhileDownloading = { onPlayWhileDownloading(item.id) },
                    onPause = { onPauseDownload(item.id) },
                    onResume = { onResumeDownload(item.id) },
                    onCancel = { onCancelDownload(item.id) },
                    onRetry = { onRetryDownload(item.id) },
                    onDelete = { onDeleteItem(item) },
                )
            }
        }
        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadDrawerTaskCard(
    item: BrowserDownloadItem,
    batchMode: Boolean,
    batchSelectionEnabled: Boolean,
    selected: Boolean,
    showTime: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpenDetail: () -> Unit,
    onShowActions: () -> Unit,
    onPlayWhileDownloading: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val category = remember(item.fileName, item.mimeType) { browserDownloadCategory(item) }
    val (categoryIcon, categoryTone) = downloadCategoryVisual(category)
    val canPlayWhileDownloading =
        remember(item.status, item.sourceUrl, item.fileName, item.mimeType) {
            isBrowserDownloadPlayWhileDownloadingEligible(item)
        }
    val greenTone = KiyoriSemanticTone.GREEN.resolveColors()
    val statusColor = drawerStatusColor(item.status)
    val highlighted = batchMode && selected
    val interaction = remember { MutableInteractionSource() }
    Surface(
        color = if (highlighted) greenTone.container else mist.cardFill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = KiyoriUiShapes.card,
        border = if (highlighted) {
            BorderStroke(1.dp, greenTone.icon.copy(alpha = 0.50f))
        } else {
            null
        },
        modifier = Modifier
            .fillMaxWidth()
            .kiyoriPressScale(interaction)
            .clip(KiyoriUiShapes.card)
            .then(
                if (highlighted) Modifier
                else Modifier.kiyoriGlassCardEdge(cornerRadius = 14.dp, colors = mist),
            ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (batchMode) {
                            Modifier.toggleable(
                                value = selected,
                                enabled = batchSelectionEnabled,
                                role = Role.Checkbox,
                                onValueChange = { onClick() },
                            )
                        } else {
                            Modifier.combinedClickable(
                                interactionSource = interaction,
                                indication = ripple(),
                                onClick = onClick,
                                onLongClick = onLongClick,
                            )
                        },
                    )
                    .padding(horizontal = 13.dp, vertical = 11.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (batchMode) {
                    Icon(
                        imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                        contentDescription = null,
                        tint =
                            when {
                                selected -> DownloadAccentColor
                                batchSelectionEnabled -> MaterialTheme.colorScheme.outline
                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                            },
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                } else {
                    KiyoriSemanticIconBadge(
                        imageVector = categoryIcon,
                        tone = categoryTone,
                        contentDescription = null,
                        containerSize = 34.dp,
                        iconSize = 18.dp,
                        shape = KiyoriUiShapes.small,
                        toneIsAuthoritative = true,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Text(
                    text = item.fileName,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!batchMode) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = statusColor.copy(alpha = 0.12f),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Text(
                            text = drawerStatusLabel(item.status),
                            color = statusColor,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            item.sourceUrl?.takeIf { value -> value.isNotBlank() }?.let { sourceUrl ->
                Text(
                    text = browserDownloadDisplayUrl(sourceUrl),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            val meta = drawerMetaText(item, showTime)
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (!item.errorMessage.isNullOrBlank()) {
                Text(
                    text = item.errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (item.status in setOf("queued", "connecting", "downloading", "paused")) {
                if (item.progress == null) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .height(4.dp)
                            .clip(KiyoriUiShapes.pill),
                        color = DownloadAccentColor,
                        trackColor = mist.sunkenFill,
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { item.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .height(4.dp)
                            .clip(KiyoriUiShapes.pill),
                        color = DownloadAccentColor,
                        trackColor = mist.sunkenFill,
                    )
                }
                Text(
                    text = drawerProgressText(item),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (!batchMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canPlayWhileDownloading) {
                        DownloadInlineAction(
                            title = "边下边播",
                            onClick = onPlayWhileDownloading,
                            accentColor = KiyoriSemanticTone.BLUE.resolveColors().content,
                        )
                    }
                    val destructiveColor = KiyoriSemanticTone.RED.resolveColors().content
                    when {
                        item.status == "completed" -> {
                            DownloadInlineAction("打开", onClick)
                            DownloadInlineAction("删除", onDelete, accentColor = destructiveColor)
                        }
                        item.canPause -> {
                            DownloadInlineAction("暂停", onPause)
                            DownloadInlineAction("取消", onCancel, accentColor = destructiveColor)
                        }
                        item.canResume -> {
                            DownloadInlineAction("继续", onResume)
                            DownloadInlineAction("取消", onCancel, accentColor = destructiveColor)
                        }
                        item.canRetry -> {
                            DownloadInlineAction("重试", onRetry)
                            DownloadInlineAction("删除", onDelete, accentColor = destructiveColor)
                        }
                        else -> DownloadInlineAction("删除", onDelete, accentColor = destructiveColor)
                    }
                    DownloadInlineAction("详情", onOpenDetail)
                    DownloadInlineAction("更多", onShowActions)
                }
            }
        }
    }
}

/**
 * 保证外层 >= 48dp 完整无障碍触控热区，内层收束为 34dp 晨雾胶囊视觉目标与有界按压反馈。
 */
@Composable
private fun DownloadInlineAction(
    title: String,
    onClick: () -> Unit,
    accentColor: Color = DownloadAccentColor,
) {
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier =
            Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier =
                Modifier
                    .defaultMinSize(minWidth = 44.dp, minHeight = 34.dp)
                    .kiyoriPressScale(interaction)
                    .clip(KiyoriUiShapes.pill)
                    .clickable(
                        interactionSource = interaction,
                        indication = ripple(bounded = true, color = accentColor),
                        role = Role.Button,
                        onClick = onClick,
                    ),
            shape = KiyoriUiShapes.pill,
            color = mist.pillFill,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, accentColor.copy(alpha = 0.32f)),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = title,
                    color = accentColor,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DownloadTopMenu(
    expanded: Boolean,
    tab: BrowserDownloadDrawerTab,
    batchAction: BrowserDownloadBatchAction?,
    showTime: Boolean,
    classify: Boolean,
    onDismiss: () -> Unit,
    onSort: () -> Unit,
    onStartBatchDelete: () -> Unit,
    onStartBatchCancel: () -> Unit,
    onExitBatch: () -> Unit,
    onOpenFileManager: () -> Unit,
    onToggleTime: () -> Unit,
    onToggleClassify: () -> Unit,
    onOpenSettings: (() -> Unit)?,
) {
    val mist = kiyoriMistBackdropColors()
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = WebSessionBrowserPopupShape,
        containerColor = mist.sheetFallbackFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.sheetHairline),
        tonalElevation = 0.dp,
        shadowElevation = WebSessionBrowserPopupElevation,
    ) {
        WebSessionBrowserDropdownItem("排序方式", onSort)
        if (batchAction == null) {
            WebSessionBrowserDropdownItem("批量删除", onStartBatchDelete)
            if (tab == BrowserDownloadDrawerTab.DOWNLOADING) {
                WebSessionBrowserDropdownItem("批量取消", onStartBatchCancel)
            }
        } else {
            WebSessionBrowserDropdownItem("退出批量操作", onExitBatch)
        }
        WebSessionBrowserDropdownItem("文件管理", onOpenFileManager)
        WebSessionBrowserDropdownItem(if (showTime) "隐藏时间" else "显示时间", onToggleTime)
        WebSessionBrowserDropdownItem(if (classify) "关闭分类显示" else "分类显示", onToggleClassify)
        onOpenSettings?.let { WebSessionBrowserDropdownItem("更多设置", it) }
    }
}
