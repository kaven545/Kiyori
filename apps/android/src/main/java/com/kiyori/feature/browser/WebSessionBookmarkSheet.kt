package com.kiyori.feature.browser

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriPopupMenu
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.SwapVert
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BookmarkAddressConflict
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BookmarkRemoval
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmark
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkArchive
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkCollection
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkDraft
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkFolder
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkMutation
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.bookmarkCount
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.buildBookmarkArchive
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.canMoveFolder
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.descendantFolderIds
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.folderRemoval
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.treeEntries
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.BookmarkArchiveIO
import com.kiyori.runtime.browser.browser.BookmarkReadState
import com.kiyori.runtime.browser.browser.normalizeWebSessionBookmarkUrl
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriSheetBackHandler
import com.kiyori.ui.components.KiyoriSheetNavigator
import com.kiyori.ui.components.rememberKiyoriSheetBackStack
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private enum class BookmarkSortMode {
    MANUAL,
    TITLE,
    TIME,
}

private sealed interface BookmarkSheetStep {
    data object Browse : BookmarkSheetStep
    data class Detail(val bookmarkId: Long) : BookmarkSheetStep
    data class Edit(val bookmarkId: Long?, val draft: WebSessionBookmarkDraft) : BookmarkSheetStep
}

private sealed interface BookmarkDrawerRow {
    val key: String

    data class Folder(val value: WebSessionBookmarkFolder, val count: Int) : BookmarkDrawerRow {
        override val key: String = "folder_${value.id}"
    }

    data class Bookmark(val value: WebSessionBookmark) : BookmarkDrawerRow {
        override val key: String = "bookmark_${value.id}_${value.url}"
    }
}

private data class BookmarkBreadcrumb(val folderId: Long?, val title: String)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WebSessionBookmarkSheet(
    bookmarkState: BookmarkReadState,
    systemBackEnabled: Boolean,
    onMutation: suspend (WebSessionBookmarkMutation) -> Unit,
    onOpenBookmark: (String) -> Unit,
    onOpenBookmarkInTab: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mutationScope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()
    val navigatorBackStack = rememberKiyoriSheetBackStack<BookmarkSheetStep>(BookmarkSheetStep.Browse)
    // 必须在 Loading/Unreadable 早退之前注册状态与 SAF 启动器，避免 Activity 重建回传导入/导出结果时丢失。
    var currentFolderId by rememberSaveable { mutableStateOf<Long?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var secretMode by rememberSaveable { mutableStateOf(false) }
    var sortMode by rememberSaveable { mutableStateOf(BookmarkSortMode.MANUAL) }
    var dragSortMode by rememberSaveable { mutableStateOf(false) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedBookmarkIds by remember { mutableStateOf(emptySet<Long>()) }
    var topMenuExpanded by remember { mutableStateOf(false) }
    var folderMenuId by remember { mutableStateOf<Long?>(null) }
    var bookmarkMenuId by remember { mutableStateOf<Long?>(null) }
    var textDialog by remember { mutableStateOf<BookmarkTextDialogState?>(null) }
    var optionDialog by remember { mutableStateOf<BookmarkOptionDialogState?>(null) }
    var confirmDialog by remember { mutableStateOf<BookmarkConfirmDialogState?>(null) }
    val archiveFiles = rememberBrowserBookmarkFiles(notify = feedback::show) { archive, secret ->
        onMutation(WebSessionBookmarkMutation.ImportArchive(archive, secret))
    }
    val collection = bookmarkState.collection
    if (collection == null) {
        val mist = kiyoriMistBackdropColors()
        Box(modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
            if (bookmarkState == BookmarkReadState.Loading) {
                androidx.compose.material3.CircularProgressIndicator()
            } else {
                Surface(
                    shape = KiyoriUiShapes.groupCard,
                    color = mist.cardFill,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(KiyoriUiShapes.groupCard)
                        .kiyoriGlassCardEdge(cornerRadius = 20.dp, colors = mist),
                ) {
                    Text(
                        text = "无法读取书签，原数据已保留。请检查备份和存储状态。",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                    )
                }
            }
        }
        return
    }
    val folders = collection.folders
    val bookmarks = collection.bookmarks
    fun dispatchMutation(
        mutation: WebSessionBookmarkMutation,
        successMessage: String? = null,
        onRejected: () -> Unit = {},
    ) {
        // 先把确认操作交给书签存储，再让抽屉独立结束界面等待。
        mutationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                onMutation(mutation)
                ensureActive()
                successMessage?.let(feedback::show)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                onRejected()
                AppLogger.e("WebSessionBookmarkSheet", "Bookmark mutation failed: ${failure.javaClass.simpleName}")
                feedback.show(if (failure is BookmarkAddressConflict) failure.message.orEmpty() else "无法保存书签变更，请重试")
            }
        }
    }

    fun leaveSelectionMode() {
        selectionMode = false
        selectedBookmarkIds = emptySet()
    }

    val folderOptions = remember(collection, secretMode) {
        collection.index.treeEntries(secretMode).map { entry ->
            WebSessionBookmarkFolderOption(entry.id, entry.title, entry.depth)
        }
    }
    val visibleFolderIds = remember(folderOptions) { folderOptions.mapTo(hashSetOf()) { it.id } }
    LaunchedEffect(currentFolderId, visibleFolderIds) {
        if (currentFolderId != null && currentFolderId !in visibleFolderIds) currentFolderId = null
    }
    val currentFolder = folders.firstOrNull { it.id == currentFolderId && it.id in visibleFolderIds }
    fun newBookmark() {
        topMenuExpanded = false
        navigatorBackStack.push(
            BookmarkSheetStep.Edit(
                bookmarkId = null,
                draft = WebSessionBookmarkDraft("", "", "", currentFolderId),
            ),
        )
    }

    val breadcrumbs = remember(collection, currentFolder, secretMode) {
        listOf(BookmarkBreadcrumb(null, "根目录")) +
            collection.index.ancestorsIncludingSelf(currentFolder?.id).map { BookmarkBreadcrumb(it.id, it.title) }
    }
    fun archiveSnapshot(): () -> WebSessionBookmarkArchive {
        val frozenFolder = currentFolderId
        val frozenSecret = secretMode
        return { collection.buildBookmarkArchive(frozenFolder, frozenSecret) }
    }
    val normalizedQuery = searchQuery.trim()
    val shownFolders =
        remember(folders, currentFolderId, visibleFolderIds, normalizedQuery, sortMode) {
            val source =
                if (normalizedQuery.isBlank()) {
                    folders.filter { it.parentId == currentFolderId && it.id in visibleFolderIds }
                } else {
                    folders.filter { it.id in visibleFolderIds && it.title.contains(normalizedQuery, true) }
                }
            sortFolders(source, sortMode)
        }
    val shownBookmarks =
        remember(bookmarks, currentFolderId, secretMode, normalizedQuery, sortMode) {
            val source =
                bookmarks.filter { bookmark ->
                    bookmark.secret == secretMode &&
                        if (normalizedQuery.isBlank()) {
                            bookmark.folderId == currentFolderId
                        } else {
                            bookmark.title.contains(normalizedQuery, true) ||
                                bookmark.url.contains(normalizedQuery, true)
                        }
                }
            sortBookmarks(source, sortMode)
        }
    val shownBookmarkIds = remember(shownBookmarks) { shownBookmarks.mapTo(hashSetOf()) { it.id } }
    val allShownBookmarksSelected =
        shownBookmarkIds.isNotEmpty() && shownBookmarkIds.all(selectedBookmarkIds::contains)
    LaunchedEffect(shownBookmarkIds, selectionMode) {
        if (selectionMode) {
            selectedBookmarkIds = selectedBookmarkIds.intersect(shownBookmarkIds)
        }
    }
    LaunchedEffect(bookmarks) {
        val activeDetail = navigatorBackStack.current as? BookmarkSheetStep.Detail
        if (activeDetail != null && bookmarks.none { it.id == activeDetail.bookmarkId }) {
            navigatorBackStack.pop()
        }
    }

    val sourceRows =
        remember(shownFolders, shownBookmarks, collection, secretMode) {
            buildList {
                shownFolders.forEach { folder ->
                    add(BookmarkDrawerRow.Folder(folder, collection.bookmarkCount(folder.id, secretMode)))
                }
                shownBookmarks.forEach { add(BookmarkDrawerRow.Bookmark(it)) }
            }
        }
    var orderedRows by remember(sourceRows) { mutableStateOf(sourceRows) }
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        if (!dragSortMode || normalizedQuery.isNotBlank()) return@rememberReorderableLazyListState
        val moving = orderedRows.getOrNull(from.index) ?: return@rememberReorderableLazyListState
        val target = orderedRows.getOrNull(to.index) ?: return@rememberReorderableLazyListState
        if (moving::class != target::class) return@rememberReorderableLazyListState
        val proposed = orderedRows.toMutableList().apply { add(to.index, removeAt(from.index)) }
        orderedRows = proposed
        val mutation = when (moving) {
            is BookmarkDrawerRow.Folder -> WebSessionBookmarkMutation.SetFolderOrder(
                parentId = currentFolderId,
                secret = secretMode,
                orderedIds = proposed.filterIsInstance<BookmarkDrawerRow.Folder>().map { it.value.id },
            )
            is BookmarkDrawerRow.Bookmark -> WebSessionBookmarkMutation.SetBookmarkOrder(
                folderId = currentFolderId,
                secret = secretMode,
                orderedIds = proposed.filterIsInstance<BookmarkDrawerRow.Bookmark>().map { it.value.id },
            )
        }
        dispatchMutation(mutation, onRejected = {
            // 只回滚仍在显示的这次拖动，不撤销随后发起的另一轮排序。
            if (orderedRows === proposed) orderedRows = sourceRows
        })
    }

    val hasAnchoredPopup = topMenuExpanded || folderMenuId != null || bookmarkMenuId != null
    LaunchedEffect(currentFolderId, normalizedQuery, secretMode, sortMode) {
        lazyListState.scrollToItem(0)
        folderMenuId = null
        bookmarkMenuId = null
    }

    Box(modifier = modifier.fillMaxSize()) {
        KiyoriSheetNavigator(
            backStack = navigatorBackStack,
            modifier = Modifier.fillMaxSize(),
        ) { step ->
            when (step) {
                BookmarkSheetStep.Browse -> {
                    // 按 LIFO 注册顺序逐级退栈：
                    // 1. 清除搜索 -> 2. 退出多选 -> 3. 退出拖拽排序 -> 4. 返回上级文件夹 -> 5. 交由外层关闭抽屉。
                    KiyoriSheetBackHandler(enabled = systemBackEnabled && currentFolderId != null) {
                        currentFolderId = currentFolder?.parentId
                    }
                    KiyoriSheetBackHandler(enabled = systemBackEnabled && dragSortMode) {
                        dragSortMode = false
                    }
                    KiyoriSheetBackHandler(enabled = systemBackEnabled && selectionMode) {
                        leaveSelectionMode()
                    }
                    KiyoriSheetBackHandler(enabled = systemBackEnabled && normalizedQuery.isNotBlank()) {
                        searchQuery = ""
                    }

                    val bookmarkTone = WebSessionBrowserMenuTone.BOOKMARKS.resolveColors()
                    Column(modifier = Modifier.fillMaxSize()) {
                        WebSessionDrawerHeader(
                            title = when {
                                selectionMode -> "已选 ${selectedBookmarkIds.size} 项"
                                else -> currentFolder?.title ?: "我的书签"
                            },
                            leadingIcon = KiyoriActionIcons.bookmarks,
                            tone = WebSessionBrowserMenuTone.BOOKMARKS,
                            keepActionsWithTitle = true,
                            navigationIcon =
                                when {
                                    selectionMode -> {
                                        {
                                            IconButton(onClick = ::leaveSelectionMode, modifier = Modifier.size(48.dp)) {
                                                Icon(Icons.Outlined.Close, "取消书签选择")
                                            }
                                        }
                                    }
                                    currentFolderId != null -> {
                                        {
                                            IconButton(
                                                onClick = { currentFolderId = currentFolder?.parentId },
                                                modifier = Modifier.size(48.dp),
                                            ) {
                                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回上级文件夹")
                                            }
                                        }
                                    }
                                    else -> null
                                },
                            actions = {
                                if (selectionMode) {
                                    WebSessionHeaderOutlinedActionButton(
                                        title = if (allShownBookmarksSelected) "取消全选" else "全选",
                                        enabled = shownBookmarkIds.isNotEmpty(),
                                        onClick = {
                                            selectedBookmarkIds =
                                                if (allShownBookmarksSelected) {
                                                    selectedBookmarkIds - shownBookmarkIds
                                                } else {
                                                    selectedBookmarkIds + shownBookmarkIds
                                                }
                                        },
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    WebSessionHeaderOutlinedActionButton(
                                        title = "删除",
                                        tone = KiyoriSemanticTone.RED,
                                        enabled = selectedBookmarkIds.isNotEmpty(),
                                        onClick = {
                                            val chosen = shownBookmarks.filter { it.id in selectedBookmarkIds }
                                            if (chosen.isNotEmpty()) {
                                                confirmDialog = BookmarkConfirmDialogState(
                                                    title = "批量删除书签",
                                                    message = "确定删除已选择的 ${chosen.size} 条书签吗？",
                                                    removal = BookmarkRemoval(emptyMap(), chosen.associateBy { it.id }, true),
                                                )
                                            }
                                        },
                                    )
                                } else {
                                    IconButton(onClick = ::newBookmark, modifier = Modifier.size(48.dp)) {
                                        Icon(Icons.Outlined.Add, "新建书签")
                                    }
                                    IconButton(
                                        onClick = { topMenuExpanded = true },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(Icons.Outlined.MoreVert, contentDescription = "书签更多操作")
                                    }
                                    if (topMenuExpanded) {
                                        // 书签管理包含 10 项重操作，超过轻量菜单 6-7 项上限，统一改用带图标分组底部动作面板，避免溢出抽屉顶边。
                                        KiyoriModalBottomDrawer(
                                            onDismissRequest = { topMenuExpanded = false },
                                            partialVisibleFraction = 0.72f,
                                        ) { dismissActions ->
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .verticalScroll(rememberScrollState())
                                                    .navigationBarsPadding()
                                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = "整理与排序",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                )
                                                KiyoriMenuItem(
                                                    text = { Text("新建文件夹") },
                                                    leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null, Modifier.size(20.dp)) },
                                                    onClick = {
                                                        dismissActions()
                                                        textDialog = BookmarkTextDialogState.NewFolder
                                                    },
                                                )
                                                KiyoriMenuItem(
                                                    text = { Text("批量选择") },
                                                    leadingIcon = { Icon(Icons.Outlined.Checklist, null, Modifier.size(20.dp)) },
                                                    enabled = shownBookmarks.isNotEmpty(),
                                                    onClick = {
                                                        dismissActions()
                                                        dragSortMode = false
                                                        selectionMode = true
                                                        selectedBookmarkIds = emptySet()
                                                    },
                                                )
                                                KiyoriMenuItem(
                                                    text = { Text("排序方式") },
                                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, null, Modifier.size(20.dp)) },
                                                    onClick = {
                                                        dismissActions()
                                                        optionDialog = BookmarkOptionDialogState.Sort
                                                    },
                                                )
                                                KiyoriMenuItem(
                                                    text = { Text("拖拽排序") },
                                                    leadingIcon = { Icon(Icons.Outlined.SwapVert, null, Modifier.size(20.dp)) },
                                                    checked = dragSortMode,
                                                    onClick = {
                                                        dismissActions()
                                                        searchQuery = ""
                                                        sortMode = BookmarkSortMode.MANUAL
                                                        dragSortMode = !dragSortMode
                                                    },
                                                )
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(vertical = 6.dp),
                                                    thickness = KiyoriSurfaceTokens.outlineWidth,
                                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                                )
                                                Text(
                                                    text = "备份与迁移",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                )
                                                KiyoriMenuItem(
                                                    text = { Text("导出书签文件") },
                                                    leadingIcon = { Icon(Icons.Outlined.FileUpload, null, Modifier.size(20.dp)) },
                                                    enabled = !archiveFiles.busy,
                                                    onClick = {
                                                        dismissActions()
                                                        archiveFiles.export(archiveSnapshot())
                                                    },
                                                )
                                                KiyoriMenuItem(
                                                    text = { Text("导入书签文件") },
                                                    leadingIcon = { Icon(Icons.Outlined.FileDownload, null, Modifier.size(20.dp)) },
                                                    enabled = !archiveFiles.busy,
                                                    onClick = {
                                                        dismissActions()
                                                        archiveFiles.importFromFile(secretMode)
                                                    },
                                                )
                                                KiyoriMenuItem(
                                                    text = { Text("复制书签备份") },
                                                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(20.dp)) },
                                                    enabled = !archiveFiles.busy,
                                                    onClick = {
                                                        dismissActions()
                                                        archiveFiles.copy(archiveSnapshot()) { text ->
                                                            copyBookmarkText(context, "Kiyori bookmarks", text)
                                                        }
                                                    },
                                                )
                                                KiyoriMenuItem(
                                                    text = { Text("从文本导入") },
                                                    leadingIcon = { Icon(Icons.Outlined.ContentPaste, null, Modifier.size(20.dp)) },
                                                    onClick = {
                                                        dismissActions()
                                                        try {
                                                            val clipboard = readClipboardText(context)
                                                            val initial = if (clipboard.length <= BookmarkArchiveIO.CLIPBOARD_CHARS) clipboard else ""
                                                            if (initial.isEmpty() && clipboard.isNotEmpty()) feedback.show("剪贴板内容过长，请从文件导入")
                                                            textDialog = BookmarkTextDialogState.Import(initial)
                                                        } catch (failure: RuntimeException) {
                                                            feedback.show("无法读取剪贴板，请手动粘贴")
                                                            textDialog = BookmarkTextDialogState.Import("")
                                                        }
                                                    },
                                                )
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(vertical = 6.dp),
                                                    thickness = KiyoriSurfaceTokens.outlineWidth,
                                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                                )
                                                Text(
                                                    text = "空间与维护",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                )
                                                KiyoriMenuItem(
                                                    text = { Text("秘密空间") },
                                                    leadingIcon = { Icon(Icons.Outlined.Lock, null, Modifier.size(20.dp)) },
                                                    checked = secretMode,
                                                    onClick = {
                                                        dismissActions()
                                                        secretMode = !secretMode
                                                        currentFolderId = null
                                                        searchQuery = ""
                                                        dragSortMode = false
                                                        leaveSelectionMode()
                                                        feedback.show(if (secretMode) "已进入秘密空间" else "已返回普通书签")
                                                    },
                                                )
                                                KiyoriMenuItem(
                                                    text = { Text("检查地址格式") },
                                                    leadingIcon = { Icon(Icons.Outlined.Link, null, Modifier.size(20.dp)) },
                                                    onClick = {
                                                        dismissActions()
                                                        val space = secretMode
                                                        mutationScope.launch {
                                                            val (total, invalid) = withContext(Dispatchers.Default) {
                                                                var total = 0
                                                                var invalid = 0
                                                                for (item in bookmarks) {
                                                                    ensureActive()
                                                                    if (item.secret == space) {
                                                                        total++
                                                                        if (normalizeWebSessionBookmarkUrl(item.url) == null) invalid++
                                                                    }
                                                                }
                                                                total to invalid
                                                            }
                                                            feedback.show("已检查 $total 个地址，$invalid 个格式无效，未检测网站可用性")
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                        )

                        BookmarkSearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            onClear = { searchQuery = "" },
                        )
                        if (currentFolder != null) BookmarkBreadcrumbRow(breadcrumbs) { folderId ->
                            currentFolderId = folderId
                            searchQuery = ""
                            dragSortMode = false
                            leaveSelectionMode()
                        }
                        if (secretMode || dragSortMode) {
                            val bannerTone = if (dragSortMode) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.PURPLE
                            val bannerColors = bannerTone.resolveColors()
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = bannerColors.container,
                                border = BorderStroke(
                                    KiyoriSurfaceTokens.outlineWidth,
                                    bannerColors.icon.copy(alpha = 0.35f),
                                ),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = if (dragSortMode) Icons.Outlined.Edit else Icons.Outlined.Lock,
                                        contentDescription = null,
                                        tint = bannerColors.icon,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = if (dragSortMode) {
                                            "长按条目拖动排序；仅在同类条目间调整。返回键退出排序。"
                                        } else {
                                            "秘密空间 · 仅隐藏普通列表中的书签，不提供加密或身份验证。"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = bannerColors.content,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        if (orderedRows.isEmpty()) {
                            Box(
                                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                WebSessionEmptyState(
                                    icon = Icons.Filled.Bookmark,
                                    title = if (normalizedQuery.isBlank()) "当前没有书签" else "没有匹配的书签",
                                    message = if (normalizedQuery.isBlank()) {
                                        "收藏常用网页，方便下次访问"
                                    } else {
                                        "尝试更换关键词或返回上级目录"
                                    },
                                    tone = WebSessionBrowserMenuTone.BOOKMARKS,
                                    action = if (normalizedQuery.isBlank() && !selectionMode && !dragSortMode) {
                                        { KiyoriPrimaryButton(text = "新建书签", onClick = ::newBookmark) }
                                    } else null,
                                )
                            }
                        } else {
                            LazyColumn(
                                state = lazyListState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    top = 4.dp,
                                    end = 12.dp,
                                    bottom = if (dragSortMode) 84.dp else 24.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(orderedRows, key = { it.key }) { row ->
                                    ReorderableItem(reorderableState, key = row.key) { isDragging ->
                                        val dragModifier = if (dragSortMode) Modifier.longPressDraggableHandle() else Modifier
                                        Surface(
                                            shape = KiyoriUiShapes.card,
                                            color = if (isDragging) bookmarkTone.container else Color.Transparent,
                                            border = if (isDragging) {
                                                BorderStroke(1.dp, bookmarkTone.icon.copy(alpha = 0.55f))
                                            } else {
                                                null
                                            },
                                            tonalElevation = 0.dp,
                                            shadowElevation = 0.dp,
                                        ) {
                                            when (row) {
                                                is BookmarkDrawerRow.Folder ->
                                                    BookmarkFolderRow(
                                                        folder = row.value,
                                                        count = row.count,
                                                        modifier = dragModifier,
                                                        menuExpanded = folderMenuId == row.value.id,
                                                        menuEnabled = !dragSortMode && !selectionMode,
                                                        onClick = {
                                                            currentFolderId = row.value.id
                                                            searchQuery = ""
                                                            leaveSelectionMode()
                                                        },
                                                        onLongClick = {
                                                            folderMenuId = row.value.id
                                                            bookmarkMenuId = null
                                                        },
                                                        onDismissMenu = { folderMenuId = null },
                                                        onAction = { action ->
                                                            folderMenuId = null
                                                            handleFolderAction(
                                                                action = action,
                                                                folder = row.value,
                                                                collection = collection,
                                                                secretMode = secretMode,
                                                                notify = feedback::show,
                                                                onMutation = { mutation, message -> dispatchMutation(mutation, message) },
                                                                onTextDialog = { textDialog = it },
                                                                onOptionDialog = { optionDialog = it },
                                                                onConfirmDialog = { confirmDialog = it },
                                                            )
                                                        },
                                                    )
                                                is BookmarkDrawerRow.Bookmark -> {
                                                    val isSelected = row.value.id in selectedBookmarkIds
                                                    BookmarkItemRow(
                                                        bookmark = row.value,
                                                        modifier = dragModifier,
                                                        selectionMode = selectionMode,
                                                        selected = isSelected,
                                                        menuExpanded = bookmarkMenuId == row.value.id,
                                                        menuEnabled = !dragSortMode && !selectionMode,
                                                        onClick = {
                                                            if (selectionMode) {
                                                                selectedBookmarkIds =
                                                                    if (isSelected) selectedBookmarkIds - row.value.id
                                                                    else selectedBookmarkIds + row.value.id
                                                            } else {
                                                                onOpenBookmark(row.value.url)
                                                            }
                                                        },
                                                        onLongClick = {
                                                            if (!selectionMode) {
                                                                bookmarkMenuId = row.value.id
                                                                folderMenuId = null
                                                            }
                                                        },
                                                        onOpenDetail =
                                                            if (!selectionMode && !dragSortMode) {
                                                                {
                                                                    navigatorBackStack.push(BookmarkSheetStep.Detail(row.value.id))
                                                                }
                                                            } else {
                                                                null
                                                            },
                                                        onDismissMenu = { bookmarkMenuId = null },
                                                        onAction = { action ->
                                                            bookmarkMenuId = null
                                                            when (action) {
                                                                "查看详情" ->
                                                                    navigatorBackStack.push(BookmarkSheetStep.Detail(row.value.id))
                                                                "后台打开" -> {
                                                                    onOpenBookmarkInTab(row.value.url, false)
                                                                    feedback.show("已在后台打开")
                                                                }
                                                                "新窗口打开" -> {
                                                                    onOpenBookmarkInTab(row.value.url, true)
                                                                }
                                                                "编辑书签" ->
                                                                    navigatorBackStack.push(
                                                                        BookmarkSheetStep.Edit(
                                                                            bookmarkId = row.value.id,
                                                                            draft = WebSessionBookmarkDraft(
                                                                                row.value.title,
                                                                                row.value.url,
                                                                                row.value.iconUrl,
                                                                                row.value.folderId,
                                                                            ),
                                                                        ),
                                                                    )
                                                                "拖拽排序" -> {
                                                                    searchQuery = ""
                                                                    sortMode = BookmarkSortMode.MANUAL
                                                                    dragSortMode = true
                                                                }
                                                                "加到主页" -> {
                                                                    if (row.value.secret) {
                                                                        feedback.show("秘密书签不能发送到主页")
                                                                    } else {
                                                                        dispatchMutation(
                                                                            WebSessionBookmarkMutation.AddBookmarkToHome(row.value.id),
                                                                            "已添加到主页导航",
                                                                        )
                                                                    }
                                                                }
                                                                "删除书签" -> confirmDialog = BookmarkConfirmDialogState(
                                                                    "删除书签",
                                                                    "确定删除“${row.value.title}”吗？",
                                                                    BookmarkRemoval(emptyMap(), mapOf(row.value.id to row.value), true),
                                                                )
                                                                "批量选择" -> {
                                                                    selectionMode = true
                                                                    selectedBookmarkIds = setOf(row.value.id)
                                                                }
                                                                "批量操作" -> optionDialog = BookmarkOptionDialogState.BookmarkBatch(row.value)
                                                                "复制分享" -> shareBookmark(context, row.value)
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                is BookmarkSheetStep.Detail -> {
                    val liveBookmark = bookmarks.firstOrNull { it.id == step.bookmarkId }
                    if (liveBookmark != null) {
                        val folderPathLabel = remember(collection, liveBookmark.folderId) {
                            liveBookmark.folderId?.let { id ->
                                collection.index.ancestorsIncludingSelf(id)
                                    .joinToString(" › ") { it.title }
                                    .ifBlank { "根目录" }
                            } ?: "根目录"
                        }
                        BookmarkDetailStep(
                            bookmark = liveBookmark,
                            folderPathLabel = folderPathLabel,
                            onBack = { navigatorBackStack.pop() },
                            onOpen = { onOpenBookmark(liveBookmark.url) },
                            onOpenNewTab = { onOpenBookmarkInTab(liveBookmark.url, true) },
                            onOpenBackgroundTab = {
                                onOpenBookmarkInTab(liveBookmark.url, false)
                                feedback.show("已在后台打开")
                            },
                            onEdit = {
                                navigatorBackStack.push(
                                    BookmarkSheetStep.Edit(
                                        bookmarkId = liveBookmark.id,
                                        draft = WebSessionBookmarkDraft(
                                            liveBookmark.title,
                                            liveBookmark.url,
                                            liveBookmark.iconUrl,
                                            liveBookmark.folderId,
                                        ),
                                    ),
                                )
                            },
                            onMove = {
                                optionDialog = BookmarkOptionDialogState.MoveBookmark(
                                    bookmark = liveBookmark,
                                    targets = collection.moveTargets(liveBookmark.secret),
                                )
                            },
                            onToggleSecret = {
                                dispatchMutation(
                                    WebSessionBookmarkMutation.SetBookmarkSecret(liveBookmark.id, !liveBookmark.secret),
                                    if (liveBookmark.secret) "已移出秘密空间" else "已移入秘密空间",
                                )
                            },
                            onAddToHome = {
                                if (liveBookmark.secret) {
                                    feedback.show("秘密书签不能发送到主页")
                                } else {
                                    dispatchMutation(
                                        WebSessionBookmarkMutation.AddBookmarkToHome(liveBookmark.id),
                                        "已添加到主页导航",
                                    )
                                }
                            },
                            onCopyUrl = {
                                copyBookmarkText(context, liveBookmark.title, liveBookmark.url)
                                feedback.show("已复制书签链接")
                            },
                            onShare = { shareBookmark(context, liveBookmark) },
                            onDelete = {
                                confirmDialog = BookmarkConfirmDialogState(
                                    "删除书签",
                                    "确定删除“${liveBookmark.title}”吗？",
                                    BookmarkRemoval(emptyMap(), mapOf(liveBookmark.id to liveBookmark), true),
                                )
                            },
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }

                is BookmarkSheetStep.Edit -> {
                    BookmarkEditorStep(
                        bookmarkId = step.bookmarkId,
                        initialDraft = step.draft,
                        folderOptions = folderOptions,
                        onBack = { navigatorBackStack.pop() },
                        onSave = { confirmed ->
                            onMutation(
                                if (step.bookmarkId == null) {
                                    WebSessionBookmarkMutation.SaveBookmark(confirmed, secretMode)
                                } else {
                                    WebSessionBookmarkMutation.UpdateBookmark(step.bookmarkId, confirmed)
                                },
                            )
                            feedback.show(if (step.bookmarkId == null) "已新增书签" else "已保存书签修改")
                            navigatorBackStack.pop()
                        },
                    )
                }
            }
        }

        SnackbarHost(feedback.hostState, Modifier.align(Alignment.BottomCenter))
        if (hasAnchoredPopup) {
            WebSessionBrowserPopupScrim(
                onDismissRequest = {
                    topMenuExpanded = false
                    folderMenuId = null
                    bookmarkMenuId = null
                },
            )
        }
    }

    textDialog?.let { state ->
        WebSessionBookmarkTextDialog(
            title = state.title,
            initialValue = state.initialValue,
            confirmText = state.confirmText,
            multiline = state is BookmarkTextDialogState.Import,
            onDismiss = { textDialog = null },
            onConfirm = { value ->
                when (state) {
                    BookmarkTextDialogState.NewFolder -> {
                        onMutation(WebSessionBookmarkMutation.CreateFolder(value, currentFolderId, secretMode))
                        null
                    }
                    is BookmarkTextDialogState.RenameFolder -> {
                        onMutation(WebSessionBookmarkMutation.RenameFolder(state.folder.id, value))
                        null
                    }
                    is BookmarkTextDialogState.Import -> {
                        val space = secretMode
                        try {
                            val archive = withContext(Dispatchers.Default) { decodeBookmarkArchive(value) }
                            onMutation(WebSessionBookmarkMutation.ImportArchive(archive, space))
                            currentCoroutineContext().ensureActive()
                            feedback.show(if (space) "书签已导入秘密空间" else "书签已导入普通空间")
                            null
                        } catch (limit: BookmarkArchiveIO.LimitExceeded) {
                            "备份超过 16 MiB，请分文件夹导入"
                        } catch (invalid: IllegalArgumentException) {
                            "书签数据格式或目录结构无效"
                        }
                    }
                }
            },
        )
    }

    optionDialog?.let { state ->
        WebSessionBookmarkOptionsDialog(
            title = state.title,
            options = state.options,
            onDismiss = { optionDialog = null },
            onSelect = { optionIndex ->
                optionDialog = null
                val option = state.options[optionIndex]
                when (state) {
                    BookmarkOptionDialogState.Sort -> {
                        sortMode =
                            when (option) {
                                "标题排序" -> BookmarkSortMode.TITLE
                                "时间排序" -> BookmarkSortMode.TIME
                                else -> BookmarkSortMode.MANUAL
                            }
                        dragSortMode = false
                    }
                    is BookmarkOptionDialogState.MoveFolder -> {
                        // 同名文件夹允许存在；选项索引绑定具体目标，不能按显示文字找第一个。
                        val parentId = state.targets[optionIndex].first
                        if (collection.canMoveFolder(state.folder.id, parentId)) {
                            dispatchMutation(WebSessionBookmarkMutation.MoveFolder(state.folder.id, parentId))
                        }
                    }
                    is BookmarkOptionDialogState.FolderBatch ->
                        if (option == "删除文件夹内全部书签") {
                            val live = folders.firstOrNull { it == state.folder }
                            if (live == null) feedback.show("文件夹已变化，请重新选择")
                            else confirmDialog = collection.confirmFolderRemoval(live, keepFolders = true)
                        }
                    is BookmarkOptionDialogState.BookmarkBatch -> {
                        when (option) {
                            "移动书签" ->
                                optionDialog =
                                    BookmarkOptionDialogState.MoveBookmark(
                                        bookmark = state.bookmark,
                                        targets = collection.moveTargets(state.bookmark.secret),
                                    )
                            else ->
                                dispatchMutation(
                                    WebSessionBookmarkMutation.SetBookmarkSecret(
                                        state.bookmark.id,
                                        !state.bookmark.secret,
                                    ),
                                )
                        }
                    }
                    is BookmarkOptionDialogState.MoveBookmark -> {
                        val folderId = state.targets[optionIndex].first
                        dispatchMutation(WebSessionBookmarkMutation.MoveBookmark(state.bookmark.id, folderId))
                    }
                }
            },
        )
    }

    confirmDialog?.let { state ->
        WebSessionBookmarkConfirmDialog(
            title = state.title,
            message = state.message,
            onDismiss = { confirmDialog = null },
            onConfirm = {
                onMutation(WebSessionBookmarkMutation.RemoveConfirmed(state.removal))
                leaveSelectionMode()
                if (navigatorBackStack.canPop) {
                    navigatorBackStack.pop()
                }
            },
        )
    }
}

@Composable
private fun BookmarkDetailStep(
    bookmark: WebSessionBookmark,
    folderPathLabel: String,
    onBack: () -> Unit,
    onOpen: () -> Unit,
    onOpenNewTab: () -> Unit,
    onOpenBackgroundTab: () -> Unit,
    onEdit: () -> Unit,
    onMove: () -> Unit,
    onToggleSecret: () -> Unit,
    onAddToHome: () -> Unit,
    onCopyUrl: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val destructiveColor = KiyoriSemanticTone.RED.resolveColors().content

    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        WebSessionDrawerHeader(
            title = "书签详情",
            leadingIcon = KiyoriActionIcons.bookmarks,
            tone = WebSessionBrowserMenuTone.BOOKMARKS,
            keepActionsWithTitle = true,
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回书签列表")
                }
            },
            actions = {
                WebSessionHeaderOutlinedActionButton(
                    title = "编辑",
                    onClick = onEdit,
                )
            },
        )
        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WebSessionItemCard(highlightTone = WebSessionBrowserMenuTone.BOOKMARKS) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        BookmarkFavicon(bookmark.iconUrl)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = bookmark.title.ifBlank { bookmark.url },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            val badgeColors = WebSessionBrowserMenuTone.BOOKMARKS.resolveColors()
                            Surface(
                                shape = KiyoriUiShapes.pill,
                                color = badgeColors.container,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                            ) {
                                Text(
                                    text = if (bookmark.secret) "$folderPathLabel · 秘密空间" else folderPathLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = badgeColors.content,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                    Text(
                        text = bookmark.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            WebSessionSectionLabel(text = "打开与管理", tone = WebSessionBrowserMenuTone.BOOKMARKS)
            WebSessionItemCard(highlightTone = WebSessionBrowserMenuTone.BOOKMARKS) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    BookmarkDetailActionRow(Icons.Filled.OpenInBrowser, "打开书签", KiyoriSemanticTone.BLUE, onOpen)
                    BookmarkDetailActionRow(Icons.AutoMirrored.Outlined.OpenInNew, "新窗口打开", KiyoriSemanticTone.GREEN, onOpenNewTab)
                    BookmarkDetailActionRow(Icons.Outlined.Language, "后台打开", KiyoriSemanticTone.CYAN, onOpenBackgroundTab)
                    BookmarkDetailActionRow(Icons.Outlined.Edit, "编辑书签", KiyoriSemanticTone.ORANGE, onEdit)
                    BookmarkDetailActionRow(Icons.Outlined.Folder, "移动到文件夹", KiyoriSemanticTone.PURPLE, onMove)
                    if (!bookmark.secret) {
                        BookmarkDetailActionRow(Icons.Outlined.Home, "加到主页导航", KiyoriSemanticTone.BLUE, onAddToHome)
                    }
                    BookmarkDetailActionRow(
                        icon = Icons.Outlined.Lock,
                        title = if (bookmark.secret) "移出秘密空间" else "移入秘密空间",
                        tone = KiyoriSemanticTone.PURPLE,
                        onClick = onToggleSecret,
                    )
                    BookmarkDetailActionRow(Icons.Outlined.ContentCopy, "复制链接", KiyoriSemanticTone.CYAN, onCopyUrl)
                    BookmarkDetailActionRow(Icons.Outlined.Share, "复制分享", KiyoriSemanticTone.GREEN, onShare, showDivider = false)
                }
            }

            WebSessionItemCard(highlightTone = KiyoriSemanticTone.RED) {
                BookmarkDetailActionRow(
                    icon = Icons.Outlined.Delete,
                    title = "删除书签",
                    tone = KiyoriSemanticTone.RED,
                    titleColor = destructiveColor,
                    onClick = onDelete,
                    showDivider = false,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun BookmarkDetailActionRow(
    icon: ImageVector,
    title: String,
    tone: KiyoriSemanticTone,
    onClick: () -> Unit,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    showDivider: Boolean = true,
) {
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 32.dp,
                iconSize = 17.dp,
                shape = KiyoriUiShapes.small,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = titleColor,
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 58.dp),
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.cardHairline,
            )
        }
    }
}

@Composable
private fun BookmarkEditorStep(
    bookmarkId: Long?,
    initialDraft: WebSessionBookmarkDraft,
    folderOptions: List<WebSessionBookmarkFolderOption>,
    onBack: () -> Unit,
    onSave: suspend (WebSessionBookmarkDraft) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val mist = kiyoriMistBackdropColors()
    var title by remember(initialDraft) { mutableStateOf(initialDraft.title) }
    var url by remember(initialDraft) { mutableStateOf(initialDraft.url) }
    var iconUrl by remember(initialDraft) { mutableStateOf(initialDraft.iconUrl) }
    var selectedFolderId by remember(initialDraft) { mutableStateOf(initialDraft.folderId) }
    var saving by remember(initialDraft) { mutableStateOf(false) }
    var saveError by remember(initialDraft) { mutableStateOf<String?>(null) }
    val normalizedUrl = remember(url) { normalizeWebSessionBookmarkUrl(url) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        WebSessionDrawerHeader(
            title = if (bookmarkId == null) "新建书签" else "编辑书签",
            leadingIcon = Icons.Outlined.Edit,
            tone = WebSessionBrowserMenuTone.BOOKMARKS,
            keepActionsWithTitle = true,
            navigationIcon = {
                IconButton(
                    onClick = { if (!saving) onBack() },
                    enabled = !saving,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                }
            },
        )
        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WebSessionItemCard(highlightTone = WebSessionBrowserMenuTone.BOOKMARKS) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KiyoriOutlinedTextField(
                        value = title,
                        onValueChange = {
                            title = it
                            saveError = null
                        },
                        label = { Text("书签标题") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = url,
                        onValueChange = {
                            url = it
                            saveError = null
                        },
                        label = { Text("网址") },
                        singleLine = true,
                        isError = url.isNotBlank() && normalizedUrl == null,
                        supportingText = {
                            if (url.isNotBlank() && normalizedUrl == null) {
                                Text("请输入有效的 http(s) 网址")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = iconUrl,
                        onValueChange = { iconUrl = it },
                        label = { Text("图标链接（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            WebSessionSectionLabel(text = "所在文件夹", tone = WebSessionBrowserMenuTone.BOOKMARKS)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WebSessionFilterChip(
                    label = "根目录",
                    selected = selectedFolderId == null,
                    tone = WebSessionBrowserMenuTone.BOOKMARKS,
                    onClick = { selectedFolderId = null },
                )
                folderOptions.forEach { folder ->
                    WebSessionFilterChip(
                        label = folder.title,
                        selected = selectedFolderId == folder.id,
                        tone = WebSessionBrowserMenuTone.BOOKMARKS,
                        onClick = { selectedFolderId = folder.id },
                    )
                }
            }
            if (!saveError.isNullOrBlank()) {
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                    border = BorderStroke(
                        KiyoriSurfaceTokens.outlineWidth,
                        MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                    ),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = saveError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            if (saving) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(KiyoriUiShapes.pill),
                    trackColor = mist.sunkenFill,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onBack,
                    enabled = !saving,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("取消")
                }
                KiyoriPrimaryButton(
                    text = "保存",
                    enabled = !saving && normalizedUrl != null,
                    onClick = {
                        val validUrl = normalizedUrl ?: return@KiyoriPrimaryButton
                        saving = true
                        saveError = null
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                onSave(
                                    WebSessionBookmarkDraft(
                                        title = title.trim().ifBlank { validUrl },
                                        url = validUrl,
                                        iconUrl = iconUrl.trim(),
                                        folderId = selectedFolderId,
                                    ),
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                saveError = if (failure is BookmarkAddressConflict) {
                                    failure.message ?: "该网址已存在书签"
                                } else {
                                    "保存失败，请重试"
                                }
                            } finally {
                                saving = false
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun BookmarkTopMenuItem(title: String, enabled: Boolean = true, onClick: () -> Unit) {
    WebSessionBrowserDropdownItem(title = title, enabled = enabled, onClick = onClick)
}

@Composable
private fun BookmarkSearchField(value: String, onValueChange: (String) -> Unit, onClear: () -> Unit) {
    WebSessionSearchField(
        value = value,
        onValueChange = onValueChange,
        onClear = onClear,
        placeholder = "搜索书签标题、链接",
        tone = WebSessionBrowserMenuTone.BOOKMARKS,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun BookmarkBreadcrumbRow(
    breadcrumbs: List<BookmarkBreadcrumb>,
    onSelect: (Long?) -> Unit,
) {
    val pathState = rememberLazyListState()
    val mist = kiyoriMistBackdropColors()
    val toneColors = WebSessionBrowserMenuTone.BOOKMARKS.resolveColors()
    LaunchedEffect(breadcrumbs) { pathState.scrollToItem(breadcrumbs.lastIndex) }
    LazyRow(
        state = pathState,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(breadcrumbs, key = { _, item -> item.folderId?.toString() ?: "root" }) { index, segment ->
            val isTail = index == breadcrumbs.lastIndex
            if (index > 0) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.padding(horizontal = 2.dp).size(16.dp),
                )
            }
            val interaction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Button,
                        onClick = { onSelect(segment.folderId) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .kiyoriPressScale(interaction)
                        .defaultMinSize(minHeight = 32.dp)
                        .clip(KiyoriUiShapes.pill),
                    shape = KiyoriUiShapes.pill,
                    color = if (isTail) toneColors.container else mist.pillFill,
                    border = BorderStroke(
                        KiyoriSurfaceTokens.outlineWidth,
                        if (isTail) toneColors.icon.copy(alpha = 0.40f) else mist.pillHairline,
                    ),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 220.dp)
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (index == 0) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = if (isTail) toneColors.icon else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = segment.title,
                            color = if (isTail) toneColors.content else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isTail) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkFolderRow(
    folder: WebSessionBookmarkFolder,
    count: Int,
    modifier: Modifier,
    menuExpanded: Boolean,
    menuEnabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onAction: (String) -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    Box {
        Surface(
            shape = KiyoriUiShapes.card,
            color = mist.cardFill,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .kiyoriPressScale(interaction)
                .clip(KiyoriUiShapes.card)
                .kiyoriGlassCardEdge(cornerRadius = 14.dp, colors = mist),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .then(modifier)
                        .combinedClickable(
                            interactionSource = interaction,
                            indication = ripple(),
                            role = Role.Button,
                            onClick = onClick,
                            onLongClick = if (menuEnabled) onLongClick else null,
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WebSessionBrowserMenuIconBadge(
                    imageVector = Icons.Outlined.Folder,
                    tone = WebSessionBrowserMenuTone.BOOKMARKS,
                    contentDescription = null,
                    containerSize = 38.dp,
                    iconSize = 20.dp,
                    shape = KiyoriUiShapes.control,
                )
                Column(
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = folder.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${count}个书签",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Box(modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp)) {
            KiyoriPopupMenu(
                expanded = menuEnabled && menuExpanded,
                onDismissRequest = onDismissMenu,
            ) {
                listOf("重命名文件夹", "移动文件夹", "发送到主页", "删除文件夹", "批量操作").forEach { action ->
                    WebSessionBrowserDropdownItem(title = action, onClick = { onAction(action) })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkItemRow(
    bookmark: WebSessionBookmark,
    modifier: Modifier,
    selectionMode: Boolean,
    selected: Boolean,
    menuExpanded: Boolean,
    menuEnabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpenDetail: (() -> Unit)?,
    onDismissMenu: () -> Unit,
    onAction: (String) -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val bookmarkTone = WebSessionBrowserMenuTone.BOOKMARKS.resolveColors()
    val interaction = remember { MutableInteractionSource() }
    val highlighted = selectionMode && selected
    Box {
        Surface(
            color = if (highlighted) bookmarkTone.container else mist.cardFill,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = if (highlighted) {
                BorderStroke(1.dp, bookmarkTone.icon.copy(alpha = 0.50f))
            } else {
                null
            },
            shape = KiyoriUiShapes.card,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .kiyoriPressScale(interaction)
                .clip(KiyoriUiShapes.card)
                .then(
                    if (highlighted) Modifier
                    else Modifier.kiyoriGlassCardEdge(cornerRadius = 14.dp, colors = mist),
                ),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .then(modifier)
                        .combinedClickable(
                            interactionSource = interaction,
                            indication = ripple(),
                            role = if (selectionMode) Role.Checkbox else Role.Button,
                            onClick = onClick,
                            onLongClick = if (menuEnabled) onLongClick else null,
                        )
                        .semantics { if (selectionMode) this.selected = selected }
                        .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BookmarkFavicon(bookmark.iconUrl)
                Column(
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = bookmark.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = bookmark.url,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (selectionMode) {
                    Icon(
                        imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                        contentDescription = if (selected) "已选中书签" else "未选中书签",
                        tint = if (selected) bookmarkTone.icon else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp).size(22.dp),
                    )
                } else if (onOpenDetail != null) {
                    IconButton(
                        onClick = onOpenDetail,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "查看书签详情",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
        Box(modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp)) {
            KiyoriPopupMenu(
                expanded = menuEnabled && menuExpanded,
                onDismissRequest = onDismissMenu,
            ) {
                listOf("查看详情", "后台打开", "新窗口打开", "编辑书签", "拖拽排序", "加到主页", "删除书签", "批量选择", "批量操作", "复制分享")
                    .forEach { action ->
                        WebSessionBrowserDropdownItem(title = action, onClick = { onAction(action) })
                    }
            }
        }
    }
}

@Composable
private fun BookmarkFavicon(iconUrl: String) {
    val colors = WebSessionBrowserMenuTone.BOOKMARKS.resolveColors()
    Surface(
        modifier = Modifier.size(38.dp),
        shape = KiyoriUiShapes.control,
        color = colors.container,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, colors.icon.copy(alpha = 0.22f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Outlined.Language,
                contentDescription = null,
                tint = colors.icon,
                modifier = Modifier.size(20.dp),
            )
            if (iconUrl.isNotBlank()) {
                val painter = rememberAsyncImagePainter(iconUrl)
                if (painter.state !is AsyncImagePainter.State.Error) {
                    Image(
                        painter = painter,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp).clip(KiyoriUiShapes.extraSmall),
                    )
                }
            }
        }
    }
}

private fun handleFolderAction(
    action: String,
    folder: WebSessionBookmarkFolder,
    collection: WebSessionBookmarkCollection,
    secretMode: Boolean,
    notify: (String) -> Unit,
    onMutation: (WebSessionBookmarkMutation, String?) -> Unit,
    onTextDialog: (BookmarkTextDialogState) -> Unit,
    onOptionDialog: (BookmarkOptionDialogState) -> Unit,
    onConfirmDialog: (BookmarkConfirmDialogState) -> Unit,
) {
    when (action) {
        "重命名文件夹" -> onTextDialog(BookmarkTextDialogState.RenameFolder(folder))
        "移动文件夹" -> {
            val invalidIds = collection.descendantFolderIds(folder.id) + folder.id
            val targets = collection.moveTargets(secretMode, invalidIds)
            onOptionDialog(BookmarkOptionDialogState.MoveFolder(folder, targets))
        }
        "发送到主页" -> {
            if (secretMode) {
                notify("秘密文件夹不能发送到主页")
            } else {
                onMutation(WebSessionBookmarkMutation.AddFolderToHome(folder.id), "文件夹书签已发送到主页导航")
            }
        }
        "删除文件夹" -> onConfirmDialog(collection.confirmFolderRemoval(folder, keepFolders = false))
        "批量操作" -> onOptionDialog(BookmarkOptionDialogState.FolderBatch(folder))
    }
}

private fun sortFolders(
    folders: List<WebSessionBookmarkFolder>,
    mode: BookmarkSortMode,
): List<WebSessionBookmarkFolder> =
    when (mode) {
        BookmarkSortMode.MANUAL -> folders.sortedBy { it.order }
        BookmarkSortMode.TITLE -> folders.sortedBy { it.title }
        BookmarkSortMode.TIME -> folders.sortedByDescending { it.createdAt }
    }

private fun sortBookmarks(bookmarks: List<WebSessionBookmark>, mode: BookmarkSortMode): List<WebSessionBookmark> =
    when (mode) {
        BookmarkSortMode.MANUAL -> bookmarks.sortedBy { it.order }
        BookmarkSortMode.TITLE -> bookmarks.sortedBy { it.title }
        BookmarkSortMode.TIME -> bookmarks.sortedByDescending { it.createdAt }
    }

private fun WebSessionBookmarkCollection.moveTargets(
    secret: Boolean,
    excluded: Set<Long> = emptySet(),
): List<Pair<Long?, String>> = buildList {
    add(null to "根目录")
    val labels = hashMapOf<String, Int>()
    for (entry in index.ordered()) {
        val folder = entry.folder
        if (folder.secret != secret || folder.id in excluded) continue
        val path = index.compactPath(folder.id, 4)
        val occurrence = (labels[path] ?: 0) + 1
        labels[path] = occurrence
        add(folder.id to if (occurrence == 1) path else "$path（$occurrence）")
    }
}

private fun copyBookmarkText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun readClipboardText(context: Context): String {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    return clipboard.primaryClip
        ?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)
        ?.text
        ?.toString()
        .orEmpty()
}

private fun shareBookmark(context: Context, bookmark: WebSessionBookmark) {
    val text = "${bookmark.title}\n${bookmark.url}"
    copyBookmarkText(context, bookmark.title, text)
    runCatching {
        context.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, bookmark.title)
                    putExtra(Intent.EXTRA_TEXT, text)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                "复制分享",
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private sealed interface BookmarkTextDialogState {
    val title: String
    val initialValue: String
    val confirmText: String

    data object NewFolder : BookmarkTextDialogState {
        override val title = "新建文件夹"
        override val initialValue = ""
        override val confirmText = "确定"
    }

    data class RenameFolder(val folder: WebSessionBookmarkFolder) : BookmarkTextDialogState {
        override val title = "重命名文件夹"
        override val initialValue = folder.title
        override val confirmText = "确定"
    }

    data class Import(override val initialValue: String) : BookmarkTextDialogState {
        override val title = "书签导入"
        override val confirmText = "导入"
    }
}

private sealed interface BookmarkOptionDialogState {
    val title: String
    val options: List<String>

    data object Sort : BookmarkOptionDialogState {
        override val title = "排序方式"
        override val options = listOf("手动排序", "标题排序", "时间排序")
    }

    data class MoveFolder(
        val folder: WebSessionBookmarkFolder,
        val targets: List<Pair<Long?, String>>,
    ) : BookmarkOptionDialogState {
        override val title = "移动文件夹"
        override val options = targets.map { it.second }
    }

    data class FolderBatch(val folder: WebSessionBookmarkFolder) : BookmarkOptionDialogState {
        override val title = "批量操作"
        override val options = listOf("删除文件夹内全部书签")
    }

    data class BookmarkBatch(val bookmark: WebSessionBookmark) : BookmarkOptionDialogState {
        override val title = "批量操作"
        override val options =
            listOf("移动书签", if (bookmark.secret) "移出秘密空间" else "移入秘密空间")
    }

    data class MoveBookmark(
        val bookmark: WebSessionBookmark,
        val targets: List<Pair<Long?, String>>,
    ) : BookmarkOptionDialogState {
        override val title = "移动书签"
        override val options = targets.map { target -> target.second }
    }
}

private data class BookmarkConfirmDialogState(
    val title: String,
    val message: String,
    val removal: BookmarkRemoval,
)

private fun WebSessionBookmarkCollection.confirmFolderRemoval(
    folder: WebSessionBookmarkFolder,
    keepFolders: Boolean,
): BookmarkConfirmDialogState {
    val snapshot = folderRemoval(folder, keepFolders)
    val count = snapshot.bookmarks.size
    val message = if (keepFolders) {
        "确定删除“${folder.title}”内的 $count 条书签吗？保留所有文件夹。"
    } else {
        "确定删除“${folder.title}”、${snapshot.folders.size - 1} 个子文件夹和 $count 条书签吗？"
    }
    return BookmarkConfirmDialogState(if (keepFolders) "清空文件夹内的书签" else "删除文件夹", message, snapshot)
}
