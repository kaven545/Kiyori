package com.kiyori.feature.browser

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.ui.graphics.vector.ImageVector
import com.kiyori.runtime.browser.browser.isBrowserDownloadPlayWhileDownloadingEligible
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.luminance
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
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.BrowserDownloadBatchAction
import com.kiyori.runtime.browser.browser.BrowserDownloadCategory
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
import com.kiyori.runtime.browser.browser.browserDownloadRenameError
import com.kiyori.runtime.browser.browser.browserDownloadRenameInput
import com.kiyori.runtime.browser.browser.buildBrowserDownloadRenameTarget
import com.kiyori.runtime.browser.browser.buildBrowserDownloadSections
import com.kiyori.runtime.browser.browser.confirmedBrowserDownloadTargets
import com.kiyori.runtime.browser.browser.filterBrowserDownloadDrawerItems
import com.kiyori.runtime.browser.browser.formatBytes
import com.kiyori.runtime.browser.browser.isBrowserDownloadNetworkUrl
import com.kiyori.runtime.browser.browser.sortBrowserDownloadDrawerItems
import com.kiyori.runtime.browser.browser.toggleAllBrowserDownloadSelections
import com.kiyori.runtime.browser.browser.toggleBrowserDownloadSelection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 下载抽屉强调色。浅色保留既定的下载绿（其他抽屉以此为视觉基准）；深色改用语义绿色，
 * 固定浅色绿在深色表面上过亮且与其余深色功能色不成套。
 */
private val DownloadAccentColor: Color
    @Composable get() = com.kiyori.design.theme.KiyoriSemanticTone.GREEN.resolveColors().icon
private const val DOWNLOAD_DRAWER_TAG = "WebSessionDownloadDrawer"

private data class BrowserDownloadDeleteRequest(
    val items: List<BrowserDownloadItem>,
    val message: String,
)

private data class BrowserDownloadDrawerAction(
    val title: String,
    val onClick: () -> Unit,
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
) = com.kiyori.design.theme.KiyoriAccentTheme {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val settingsStore = remember(context) { BrowserDownloadSettingsStore.getInstance(context) }
    val settings by settingsStore.state.collectAsState()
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
    val pageBackground = MaterialTheme.colorScheme.surfaceContainerLow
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
        Column(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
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
                            onOpenSettings = onOpenDownloadSettings?.let { openSettings -> {
                                showTopMenu = false
                                openSettings()
                            } },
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

            val downloadedCount = remember(uiState.tasks) { uiState.tasks.count { it.status == "completed" } }
            val downloadingCount = remember(uiState.tasks) { uiState.tasks.count { it.status != "completed" } }
            Row(
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface),
            verticalAlignment = Alignment.Bottom,
        ) {
            tabs.forEachIndexed { index, tab ->
                val count = if (tab == BrowserDownloadDrawerTab.DOWNLOADED) downloadedCount else downloadingCount
                val baseLabel = if (tab == BrowserDownloadDrawerTab.DOWNLOADED) "已下载" else "下载中"
                DownloadTab(
                    label = if (count > 0) "$baseLabel ($count)" else baseLabel,
                    selected = selectedTab == tab,
                    modifier = Modifier.weight(1f),
                    onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                )
            }
        }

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
        }
        val fileCount = request.items.count { it.status == "completed" && it.canDeleteFile }
        DownloadConfirmationDialog(
            title = "删除下载记录",
            message = request.message + when {
                fileCount > 0 -> " 可同时删除其中 $fileCount 个已保存文件。"
                else -> " 未完成的下载将停止并清除临时分片。"
            },
            confirmLabel = if (fileCount > 0) "同时删除文件" else "删除记录",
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
            browserDownloadDrawerActions(item).map { actionType ->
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
private fun DownloadTab(
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val indicatorColor by animateColorAsState(
        targetValue = if (selected) DownloadAccentColor else Color.Transparent,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "download_tab_indicator",
    )
    Column(
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .clickable(onClick = onClick)
                .padding(top = 6.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            color = if (selected) DownloadAccentColor else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier =
                Modifier
                    .width(28.dp)
                    .height(3.dp)
                    .background(
                        indicatorColor,
                        KiyoriUiShapes.pill,
                    ),
        )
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
    KiyoriBrowserTheme {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            WebSessionSearchField(query, onQueryChange, { onQueryChange("") }, "搜索文件名、来源或错误", WebSessionBrowserMenuTone.DOWNLOADS)
            AnimatedVisibility(
                visible = tab == BrowserDownloadDrawerTab.DOWNLOADING,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                Column {
                    Spacer(modifier = Modifier.height(7.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        BrowserDownloadStatusFilter.entries.forEach { filter ->
                            val selected = statusFilter == filter
                            WebSessionFilterChip(downloadStatusFilterLabel(filter), selected, WebSessionBrowserMenuTone.DOWNLOADS,
                                { onStatusFilterChange(filter) })
                        }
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
            modifier = Modifier.fillMaxSize().background(pageBackground),
            contentAlignment = Alignment.Center,
        ) {
            KiyoriStateMessage(
                title =
                    if (hasActiveFilters) {
                        "没有匹配的下载任务"
                    } else if (tab == BrowserDownloadDrawerTab.DOWNLOADING) {
                        "当前没有下载任务"
                    } else {
                        "当前没有已下载文件"
                    },
                icon = Icons.Outlined.Download,
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(pageBackground).padding(horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        item { Spacer(modifier = Modifier.height(8.dp)) }
        sections.forEach { section ->
            section.category?.let { category ->
                item(key = "header_${tab.name}_${category.name}") {
                    Text(
                        text = downloadCategoryLabel(category),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 4.dp, bottom = 1.dp).semantics { heading() },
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
                        }
                    },
                    onLongClick = {
                        if (batchMode) {
                            if (batchSelectionEnabled) onToggleSelection(item)
                        } else {
                            onShowActions(item)
                        }
                    },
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
        item { Spacer(modifier = Modifier.height(18.dp)) }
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
    onShowActions: () -> Unit,
    onPlayWhileDownloading: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val category = remember(item.fileName, item.mimeType) { browserDownloadCategory(item) }
    val (categoryIcon, categoryTone) = downloadCategoryVisual(category)
    val canPlayWhileDownloading =
        remember(item.status, item.sourceUrl, item.fileName, item.mimeType) {
            isBrowserDownloadPlayWhileDownloadingEligible(item)
        }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = KiyoriUiShapes.card,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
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
                            Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                        },
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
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
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    KiyoriSemanticIconBadge(
                        imageVector = categoryIcon,
                        tone = categoryTone,
                        contentDescription = null,
                        containerSize = 30.dp,
                        iconSize = 17.dp,
                        shape = KiyoriUiShapes.small,
                        toneIsAuthoritative = true,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Text(
                    text = item.fileName,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!batchMode) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = drawerStatusLabel(item.status),
                        color = drawerStatusColor(item.status),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            item.sourceUrl?.takeIf { value -> value.isNotBlank() }?.let { sourceUrl ->
                Text(
                    text = browserDownloadDisplayUrl(sourceUrl),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            val meta = drawerMetaText(item, showTime)
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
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
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (item.status in setOf("queued", "connecting", "downloading", "paused")) {
                if (item.progress == null) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().padding(top = 7.dp).height(3.dp),
                        color = DownloadAccentColor,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { item.progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 7.dp).height(3.dp),
                        color = DownloadAccentColor,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }
                Text(
                    text = drawerProgressText(item),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (!batchMode) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canPlayWhileDownloading) {
                        DownloadInlineAction(
                            title = "边下边播",
                            onClick = onPlayWhileDownloading,
                            accentColor = KiyoriSemanticTone.BLUE.resolveColors().icon,
                        )
                    }
                    val destructiveColor = KiyoriSemanticTone.RED.resolveColors().icon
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
                    DownloadInlineAction("更多", onShowActions)
                }
            }
        }
    }
}

private fun downloadCategoryVisual(category: BrowserDownloadCategory): Pair<ImageVector, KiyoriSemanticTone> =
    when (category) {
        BrowserDownloadCategory.VIDEO -> Icons.Outlined.VideoFile to KiyoriSemanticTone.BLUE
        BrowserDownloadCategory.AUDIO -> Icons.Outlined.AudioFile to KiyoriSemanticTone.PINK
        BrowserDownloadCategory.IMAGE -> Icons.Outlined.Image to KiyoriSemanticTone.ORANGE
        BrowserDownloadCategory.APPLICATION -> Icons.Outlined.Android to KiyoriSemanticTone.GREEN
        BrowserDownloadCategory.ARCHIVE -> Icons.Outlined.FolderZip to KiyoriSemanticTone.PURPLE
        BrowserDownloadCategory.DOCUMENT -> Icons.Outlined.Description to KiyoriSemanticTone.CYAN
        BrowserDownloadCategory.OTHER -> Icons.Outlined.InsertDriveFile to KiyoriSemanticTone.BLUE
    }

@Composable
private fun DownloadInlineAction(
    title: String,
    onClick: () -> Unit,
    accentColor: Color = DownloadAccentColor,
) {
    Box(
        modifier =
            Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(KiyoriUiShapes.small)
                .clickable(onClick = onClick)
                .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            color = accentColor,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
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
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = WebSessionBrowserPopupShape,
        containerColor = MaterialTheme.colorScheme.surface,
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

@Composable
private fun DownloadSortDialog(
    currentMode: BrowserDownloadSortMode,
    onDismiss: () -> Unit,
    onSelect: (BrowserDownloadSortMode) -> Unit,
) {
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Outlined.Download,
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
            title = "排序方式",
            modifier = Modifier.widthIn(min = 280.dp, max = 360.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                BrowserDownloadSortMode.entries.forEachIndexed { index, mode ->
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(WebSessionBrowserPopupItemHeight)
                                .clickable { onSelect(mode) }
                                .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = downloadSortModeLabel(mode),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        if (mode == currentMode) {
                            Box(modifier = Modifier.size(8.dp).background(DownloadAccentColor, CircleShape))
                        }
                    }
                    if (index != BrowserDownloadSortMode.entries.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadConfirmationDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onRecordsOnly: (() -> Unit)? = null,
    onConfirm: () -> Unit,
) {
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Filled.Warning,
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
            title = title,
            modifier = Modifier.fillMaxWidth(0.86f),
        ) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                onRecordsOnly?.let { action ->
                    DialogActionCell("仅删除记录", MaterialTheme.colorScheme.onSurface, action)
                }
                DialogActionCell(confirmLabel, MaterialTheme.colorScheme.error, onConfirm)
                DialogActionCell("返回", MaterialTheme.colorScheme.onSurfaceVariant, onDismiss)
            }
        }
    }
}

@Composable
private fun DialogActionCell(title: String, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick).padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, color = color, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun DownloadActionDialog(
    actions: List<BrowserDownloadDrawerAction>,
    columns: Int,
    onDismiss: () -> Unit,
) {
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Outlined.Download,
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
            title = "请选择操作",
            modifier = Modifier.fillMaxWidth(if (columns == 1) 0.74f else 0.84f),
        ) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    actions.chunked(columns).forEach { rowActions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            rowActions.forEach { action ->
                                Box(
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .height(WebSessionBrowserPopupItemHeight)
                                            .background(
                                                MaterialTheme.colorScheme.surfaceContainer,
                                                KiyoriUiShapes.control,
                                            )
                                            .clickable(onClick = action.onClick),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(action.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                }
                            }
                            repeat(columns - rowActions.size) { Spacer(modifier = Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameBrowserDownloadDialog(
    item: BrowserDownloadItem,
    mode: BrowserDownloadRenameMode,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by rememberSaveable(item.id, item.fileName, mode) {
        mutableStateOf(browserDownloadRenameInput(item.fileName, mode))
    }
    val error = remember(item.fileName, mode, input) { browserDownloadRenameError(item.fileName, mode, input) }
    val target = buildBrowserDownloadRenameTarget(item.fileName, mode, input)
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Outlined.Download,
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
            title = if (mode == BrowserDownloadRenameMode.SUFFIX) "修改后缀" else "重命名",
            modifier = Modifier.widthIn(min = 300.dp, max = 380.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth().imePadding().padding(18.dp)) {
                KiyoriOutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = error != null,
                    supportingText = {
                        Text(error ?: "保存为 $target")
                    },
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
                    TextButton(
                        enabled = error == null && target != item.fileName,
                        onClick = { onConfirm(target) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("确定")
                    }
                }
            }
        }
    }
}

private fun downloadSortModeLabel(mode: BrowserDownloadSortMode): String =
    when (mode) {
        BrowserDownloadSortMode.NEWEST -> "最新优先"
        BrowserDownloadSortMode.OLDEST -> "最早优先"
        BrowserDownloadSortMode.NAME -> "按名称"
    }

private fun downloadStatusFilterLabel(filter: BrowserDownloadStatusFilter): String =
    when (filter) {
        BrowserDownloadStatusFilter.ALL -> "全部"
        BrowserDownloadStatusFilter.ACTIVE -> "进行中"
        BrowserDownloadStatusFilter.QUEUED -> "等待中"
        BrowserDownloadStatusFilter.PAUSED -> "已暂停"
        BrowserDownloadStatusFilter.FAILED -> "失败"
        BrowserDownloadStatusFilter.CANCELED -> "已取消"
    }

private fun downloadCategoryLabel(category: BrowserDownloadCategory): String =
    when (category) {
        BrowserDownloadCategory.VIDEO -> "视频"
        BrowserDownloadCategory.AUDIO -> "音频"
        BrowserDownloadCategory.IMAGE -> "图片"
        BrowserDownloadCategory.APPLICATION -> "应用"
        BrowserDownloadCategory.ARCHIVE -> "压缩包"
        BrowserDownloadCategory.DOCUMENT -> "文档"
        BrowserDownloadCategory.OTHER -> "其他"
    }

private fun drawerStatusLabel(status: String): String =
    when (status) {
        "queued" -> "等待中"
        "connecting" -> "连接中"
        "downloading" -> "下载中"
        "paused" -> "已暂停"
        "completed" -> "已完成"
        "failed" -> "下载失败"
        "canceled" -> "已取消"
        else -> error("Unsupported browser download status: $status")
    }

@Composable
private fun drawerStatusColor(status: String): Color =
    when (status) {
        "completed" -> DownloadAccentColor
        "failed" -> MaterialTheme.colorScheme.error
        "downloading", "connecting" -> com.kiyori.design.theme.KiyoriSemanticTone.BLUE.resolveColors().icon
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

private fun drawerProgressText(item: BrowserDownloadItem): String {
    val sizeText =
        if (item.totalBytes > 0L) {
            "${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)}"
        } else {
            formatBytes(item.downloadedBytes)
        }
    val percentText =
        if (item.progress == null) {
            ""
        } else {
            "${(item.progress * 100f).toInt()}% · "
        }
    val speedText =
        if (item.speedBytesPerSecond > 0L) {
            " · ${formatBytes(item.speedBytesPerSecond)}/s"
        } else {
            ""
        }
    return "$percentText$sizeText$speedText"
}

private fun drawerMetaText(item: BrowserDownloadItem, showTime: Boolean): String {
    val values = mutableListOf<String>()
    val size = if (item.totalBytes > 0L) item.totalBytes else item.downloadedBytes
    if (size > 0L) {
        values += formatBytes(size)
    }
    values += downloadCategoryLabel(browserDownloadCategory(item))
    if (showTime) {
        values += formatBrowserDownloadTime(item.completedAt ?: item.createdAt)
    }
    return values.joinToString(" · ")
}

private fun formatBrowserDownloadTime(timestamp: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
