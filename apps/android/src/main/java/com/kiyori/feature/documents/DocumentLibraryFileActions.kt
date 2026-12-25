package com.kiyori.feature.documents

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.files.CategoryDestinationPicker
import com.kiyori.feature.files.FileManagerContentHost
import com.kiyori.feature.files.GallerySourceActions
import com.kiyori.feature.files.components.*
import com.kiyori.feature.files.components.FileContextMenu
import com.kiyori.feature.files.components.FileManagerActionDialog
import com.kiyori.feature.files.components.FileManagerCategoryBarAction
import com.kiyori.feature.files.components.FileManagerCategorySelectionBar
import com.kiyori.feature.files.components.FileManagerCopyConfirmation
import com.kiyori.feature.files.components.FileManagerCopyConflictDialog
import com.kiyori.feature.files.components.FileManagerHiddenDrawer
import com.kiyori.feature.files.components.FileManagerRenameDialog
import com.kiyori.feature.files.components.FileManagerTaskDrawer
import com.kiyori.feature.files.components.FileManagerToolboxDrawer
import com.kiyori.feature.files.components.FileManagerTransferDetails
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileManagerActionKind
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.fileManagerSourceSelection
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import kotlinx.coroutines.launch

/** 只持有菜单呈现；分享、传输、冲突、改名与属性状态均由原文件管理 owner 持有。 */
@Composable
internal fun DocumentLibraryFileActions(workspace: DocumentWorkspace, manager: FileManagerViewModel?,
    selecting: Boolean, chosen: List<RecentDocument>, records: List<RecentDocument>, busy: Boolean,
    onSelect: (Collection<String>) -> Unit, onRemove: () -> Unit,
    onOpen: (RecentDocument) -> Unit, onLocate: (RecentDocument) -> Unit,
    onExit: () -> Unit, onSettings: () -> Unit, onLocation: (String, String?) -> Unit,
    onBrowser: (String) -> Unit, onOpenAiDialogue: () -> Unit, onOpenBrowser: () -> Unit) {
    var more by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Pair<List<FileManagerLocation>, Boolean>?>(null) }
    var openWith by remember { mutableStateOf<RecentDocument?>(null) }
    var toolbox by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(false) }
    var tasks by remember { mutableStateOf<Boolean?>(null) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val sources = remember(chosen) { chosen.map { FileManagerLocation(it.source, it.environment) } }
    val batch = remember(sources) { fileManagerSourceSelection(sources) }
    val writing = busy || manager?.isWriting == true
    val canAct = manager != null && batch != null && !writing
    val canSelect = records.isNotEmpty() && !writing
    val single = chosen.singleOrNull()
    val allFavorite = chosen.isNotEmpty() && chosen.all { it.favorite }
    fun selectAll() = onSelect(records.map { it.recordKey() })
    if (selecting) {
        if (chosen.isNotEmpty() && batch == null) Text(
            "文件操作支持同一 Android 或 Linux 来源的路径；授权 URI 或混合来源仍可收藏、移除记录。",
            style = MaterialTheme.typography.bodySmall)
        FileManagerCategorySelectionBar(listOf(
            FileManagerCategoryBarAction("分享", Icons.Outlined.Share, WebSessionBrowserMenuTone.NETWORK_LOG, canAct) {
                manager?.shareSourceFiles(sources)
            },
            FileManagerCategoryBarAction(if (allFavorite) "取消收藏" else "收藏",
                if (allFavorite) Icons.Outlined.Star else Icons.Outlined.StarOutline, WebSessionBrowserMenuTone.ADD_BOOKMARK,
                chosen.isNotEmpty() && !writing) { workspace.setRecordsFavorite(chosen, !allFavorite) },
            FileManagerCategoryBarAction("另存", Icons.Outlined.SaveAs, WebSessionBrowserMenuTone.BOOKMARKS, canAct) {
                transfer = sources to false
            },
            FileManagerCategoryBarAction("移除", Icons.Outlined.RemoveCircleOutline, WebSessionBrowserMenuTone.AD_MARKING,
                chosen.isNotEmpty() && !writing, onRemove),
            FileManagerCategoryBarAction("更多", Icons.Outlined.MoreHoriz, WebSessionBrowserMenuTone.TOOLBOX, !writing) { more = true },
        ))
    }
    if (manager == null) return
    FileManagerContentHost(manager, onBrowser, imageActions = GallerySourceActions(
        settings = onSettings, tools = { toolbox = true }, selectAll = ::selectAll,
        invertSelection = { onSelect(records.map { it.recordKey() }.toSet() - chosen.map { it.recordKey() }.toSet()) },
    ))
    if (!manager.imageViewerActive) FileManagerActionDialog(manager.actionState, !writing, manager::dismissAction,
        manager::updateActionName, manager::confirmContextAction, manager::readActionInspection,
        manager::stopActionAfterCurrent, { manager.dismissAction(); onLocation("/回收站", "recycle") }) { value ->
        scope.launch { clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("文件信息", value))) }
    }
    transfer?.let { (targets, move) ->
        CategoryDestinationPicker(manager.categoryCatalog.allIndex.root, move, { transfer = null }) { destination ->
            manager.prepareSourceTransfer(targets, destination, move); transfer = null
        }
    }
    if (!manager.imageViewerActive) FileManagerCopyConfirmation(manager.pendingCopy, manager::confirmPaste, manager::dismissPaste)
    if (!manager.imageViewerActive) FileManagerTransferDetails(manager.showTransferDetails && manager.copyConflict == null, manager.transferState,
        onDismiss = { manager.showTransferDetails = false }, onStop = manager::stopTransferAfterCurrent,
        onOpenDestination = { manager.transferState.destination?.let {
            manager.showTransferDetails = false; onLocation(it.path, it.environment)
        } })
    if (!manager.imageViewerActive) FileManagerCopyConflictDialog(manager.copyConflict, manager.transferState.destination, manager::resolveTransferConflict,
        manager::stopTransferAfterCurrent, manager.transferState.move)
    if (!manager.imageViewerActive) FileManagerRenameDialog(manager.renameState, manager::updateRenameName, manager::confirmRename, manager::dismissRename)
    if (more) FileContextMenu(showMenu = true, onDismissRequest = { more = false },
        contextMenuFile = batch?.files?.firstOrNull(), fullPath = single?.source ?: "当前文档记录",
        environmentLabel = single?.sourceLabel() ?: "文档来源", indexedFiles = true, indexedLabel = "文档",
        selectionCount = chosen.size, writing = writing, localActions = batch != null,
        onExit = onExit, onSettings = onSettings, onSelect = {}, onOpen = { openWith = single },
        onCopy = { transfer = sources to false }, onMove = { transfer = sources to true },
        onDelete = { manager.beginSourceAction(sources, FileManagerActionKind.DELETE) },
        onProperties = { manager.beginSourceAction(sources, FileManagerActionKind.PROPERTIES) },
        onShare = { manager.shareSourceFiles(sources) },
        onInvertSelection = { onSelect(records.map { it.recordKey() }.toSet() - chosen.map { it.recordKey() }.toSet()) },
        allSelected = records.isNotEmpty() && chosen.size == records.size,
        canSelect = canSelect, onClearSelection = { onSelect(emptySet()) }, onSelectAll = ::selectAll,
        onPaste = {}, canPaste = false,
        onRename = { manager.beginSourceAction(sources, FileManagerActionKind.RENAME) },
        onTools = { toolbox = true }, onZip = {}, onBookmark = {}, onWorkspace = {}, onExtract = {})
    openWith?.let { row ->
        com.kiyori.feature.files.FileOpenWithDialog(
            row.name, onDismiss = { openWith = null },
            onOpen = { manager.openSourceFile(row.source, row.name, row.environment, it) },
            onLocate = if (row.parentLocation() != null) ({ onLocate(row) }) else null)
    }
    if (toolbox) FileManagerToolboxDrawer(manager, { toolbox = false }, onOpenAiDialogue, onOpenBrowser,
        onHiddenFiles = { hidden = true }, onTasks = { tasks = it })
    if (hidden) FileManagerHiddenDrawer(manager) { hidden = false }
    tasks?.let { recent -> FileManagerTaskDrawer(recent, manager.history.tasks, manager.transferState,
        manager.actionState, writing, manager.copyConflict != null, manager.historyError, { tasks = null },
        { manager.showTransferDetails = true }, manager::removeTaskRecord,
        { target -> tasks = null; onLocation(target.path, target.environment) }) }
}
