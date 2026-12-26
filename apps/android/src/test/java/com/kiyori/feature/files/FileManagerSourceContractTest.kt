package com.kiyori.feature.files

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** 架构接线合同；异步正确性由 DirectoryLifecycle/WorkLifecycle 行为测试验证。 */
class FileManagerSourceContractTest {
    @Test fun `storage drawer uses explicit modal dismissal independent of swipe gestures`() {
        val screen = source("FileManagerScreen.kt")
        val host = source("components/FileManagerStorageManagement.kt").substringBefore("val FileManagerStorageEntry.storageId")
        assertFalse(screen.contains("ModalNavigationDrawer("))
        assertTrue(screen.contains("FileManagerModalStorageDrawer("))
        val shared = File(System.getProperty("user.dir"), "src/main/java/com/kiyori/ui/components/KiyoriModalNavigationDrawer.kt").readText()
        val sideDrawer = File(System.getProperty("user.dir"), "src/main/java/com/kiyori/ui/components/KiyoriModalSideDrawer.kt").readText()
        assertTrue(host.contains("KiyoriModalNavigationDrawer("))
        assertTrue(host.contains("isOpen = isOpen, width = width, onDismiss = onDismiss"))
        assertTrue(shared.contains("KiyoriModalSideDrawer("))
        assertTrue(sideDrawer.contains("BackHandler(enabled = isVisible)"))
        assertTrue(host.contains("dismissLabel = \"关闭存储侧栏\""))
        assertTrue(shared.contains("clearAndSetSemantics"))
        assertTrue(sideDrawer.contains("isOpen || visibilityFraction > 0.001f"))
        assertFalse(shared.contains(".draggable("))
    }

    private fun source(name: String): String = File(System.getProperty("user.dir"),
        "src/main/java/com/kiyori/feature/files/$name").readText()

    @Test fun `screen retains shell back and a single lifecycle owned view model`() {
        val screen = source("FileManagerScreen.kt")
        assertTrue(screen.contains("viewModel.navigateBack(returnToCategory = returnToCategory)"))
        assertTrue(screen.contains("onExitFileManager = if (returnToCategory) navigateBack else exitFileManager"))
        assertTrue(screen.contains("BackHandler(onBack = navigateBack)"))
        assertTrue(screen.contains("val store = remember { FileManagerSessionStore.acquire() }"))
        assertTrue(screen.contains("FileManagerViewModel(applicationContext, loadDirectoriesOnStart = false, settingsStore ="))
        assertTrue(screen.contains("viewModel.ensureDirectoriesLoaded()"))
        assertTrue(screen.contains("onDispose { FileManagerSessionStore.release(store) }"))
        assertTrue(source("FileManagerSessionStore.kt").contains("if (--leases == 0)"))
        assertTrue(screen.contains("isOpen = storageDrawerOpen"))
        assertTrue(screen.contains("Modifier.width(storageDrawerWidth)"))
        assertTrue(screen.contains("onDismiss = { storageDrawerOpen = false }"))
        assertTrue(screen.contains("viewModel.clickEntry(file)"))
        val swipe = screen.substringAfter("onItemSwipeRight = { pane, file ->").substringBefore("},")
        assertTrue(swipe.contains("viewModel.selectFile(file)"))
        assertFalse(swipe.contains("toggleSelection"))
        assertTrue(screen.contains("leftSelectionMode = viewModel.selectionModeForPane(FileManagerPane.LEFT)"))
        assertTrue(screen.contains("rightSelectionMode = viewModel.selectionModeForPane(FileManagerPane.RIGHT)"))
        assertTrue(source("components/FileManagerDualPane.kt").contains("selectionMode = selectionMode"))
        assertFalse(screen.contains("BackHandler(onBack = onBack)"))
        assertTrue(screen.contains("onDispose"))
        val themedScreen = screen.substringAfter("KiyoriSettingsTheme {").substringBefore("private fun FileManagerContent")
        assertTrue(themedScreen.contains("val manager = sessionViewModel ?: rememberFileManagerViewModel(LocalContext.current)"))
        assertTrue(themedScreen.contains("FileManagerCategoryScreen(manager, onBack, onOpenSettings, modifier, onOpenAiDialogue, onOpenBrowser)"))
        assertTrue(themedScreen.contains("onOpenSettings, modifier, manager, onOpenAiDialogue"))
        assertTrue(screen.contains("FileManagerContentHost(viewModel, onOpenBrowserUrl, imageActions = GallerySourceActions("))
        val contentHost = source("FileManagerContentHost.kt")
        assertTrue(contentHost.contains("FileManagerOpenKind.BROWSER"))
        assertTrue(contentHost.contains("Uri.fromFile(file)"))
        assertTrue(contentHost.contains("openBrowser(uri.toString())"))
        assertFalse(contentHost.contains("WebView("))
        assertTrue(screen.contains("viewModel.clearActiveSelection()"))
        assertTrue(screen.contains("viewModel.addSingleSelection(it)"))
    }

    @Test fun `scroll effects restore loaded locations before collecting positions`() {
        val screen = source("FileManagerScreen.kt")
        assertTrue(screen.contains("FileManagerLocation(state.path, state.environment)"))
        assertTrue(screen.contains("state.isLoading, state.error"))
        assertTrue(screen.contains("if (state.isLoading || state.error != null) return@LaunchedEffect"))
        assertTrue(screen.contains("listState.layoutInfo.totalItemsCount }.first { it == latestState.files.size }"))
        assertTrue(screen.contains("listState.scrollToItem(position.index.coerceAtMost"))
        assertTrue(screen.contains("viewModel.saveScrollPosition(pane, location, current, state.scrollKey, state.presentationVersion)"))
    }

    @Test fun `storage statistics are read on IO only while started`() {
        val screen = source("FileManagerScreen.kt")
        assertTrue(screen.contains("repeatOnLifecycle(Lifecycle.State.STARTED)"))
        assertTrue(screen.contains("withContext(Dispatchers.IO) { readStorageLabel(path) }"))
        assertFalse(screen.contains("val storageLabel = readStorageLabel()"))
    }

    @Test fun `original surfaces use theme and accessible content instead of screenshot window hacks`() {
        listOf("components/FileManagerChrome.kt", "components/NewFolderDialog.kt", "components/FileContextMenu.kt").forEach {
            val code = source(it)
            assertFalse(it, code.contains("Color(0x"))
            assertFalse(it, code.contains("FLAG_DIM_BEHIND"))
            assertFalse(it, code.contains("setGravity("))
            assertFalse(it, code.contains("onClick = {}"))
        }
        assertTrue(source("FileManagerScreen.kt").contains("MaterialTheme.colorScheme.surface.luminance()"))
        assertTrue(source("components/FileListItem.kt").contains("selected = isSelected"))
        assertTrue(source("components/FileListItem.kt").contains(".heightIn(min = (baseHeight"))
        assertTrue(source("components/FileManagerDualPane.kt").contains("onRetry(pane)"))
        val visuals = source("components/FileManagerVisuals.kt")
        assertTrue(visuals.contains("kiyoriIconColors(icon, tone)"))
        assertTrue(visuals.contains("resolveIconBadgeStyle("))
        assertTrue(visuals.contains("contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else badgeStyle.iconTint"))
        assertFalse(visuals.contains("KiyoriFolderIcon(icon, null"))
        assertFalse(source("utils/FileUtils.kt").contains("Color(0x"))
        assertTrue(source("components/FileListItem.kt").contains("rememberUpdatedState(onSwipeRight)"))
        assertTrue(source("components/FileManagerBrowseDrawers.kt").contains("KiyoriModalBottomDrawer(onDismissRequest"))
        assertTrue(source("components/FileContextMenu.kt").contains("actions.chunked(5)"))
        assertFalse(source("components/FileManagerDualPane.kt").contains("BorderStroke"))
    }

    @Test fun `whole row movement and equal navigation geometry retain their owners`() {
        val item = source("components/FileListItem.kt")
        assertTrue(item.contains("Box(Modifier.fillMaxWidth().clipToBounds())"))
        assertTrue(item.contains(".graphicsLayer { translationX = rowOffset }"))
        assertFalse(item.contains("dragDistance * 0.15f"))
        assertTrue(item.contains("onDragCancel = { dragDistance = 0f; dragging = false }"))
        val screen = source("FileManagerScreen.kt")
        assertFalse(screen.contains("FileManagerLocationBar"))
        assertFalse(screen.contains("FileManagerCopyBar"))
        assertFalse(screen.contains("layoutMode"))
        assertTrue(screen.contains("onRefresh = { pane -> viewModel.refreshPane(pane) }"))
        assertFalse(source("components/FileManagerChrome.kt").contains("showOptions"))
        assertTrue(item.contains("maxLines = displaySettings.filenameLines"))
        assertTrue(item.contains("coerceIn(-maxDrag.toPx(), maxDrag.toPx())"))
        assertTrue(source("components/FileManagerDualPane.kt").contains(".drawWithContent"))
        assertFalse(source("components/FileManagerVisuals.kt").contains("Icons.Rounded.Check else icon"))
        val bottom = source("components/FileManagerChrome.kt").substringAfter("fun FileManagerBottomBar(").substringBefore("data class FileManagerStorageEntry")
        assertTrue(bottom.contains("KiyoriFloatingCapsuleBottomBar {"))
        assertEquals(14, "KiyoriFloatingCapsuleBottomBarItem(".toRegex(RegexOption.LITERAL).findAll(bottom).count())
        assertFalse(bottom.contains("BrowserBottomBarAction("))
        assertFalse(bottom.contains("BrowserBottomBarSlot("))
        assertFalse(bottom.contains("Text("))
        assertFalse(bottom.contains("FilledTonalButton"))
        assertFalse(bottom.contains("horizontalScroll"))
        assertTrue(source("components/SearchDialogs.kt").contains("FileManagerBrowseDrawer"))
    }

    @Test fun `image category browses one cached snapshot with file manager chrome`() {
        val screen = source("FileManagerCategoryScreen.kt")
        // 快照归 ViewModel：页面只声明可见期，离开不再取消或重扫。
        assertTrue(screen.contains("catalog.attach(fileManagerCategoryAccessKey(context))"))
        assertTrue(screen.contains("finally { catalog.detach() }"))
        assertFalse(screen.contains("catalog.cancel()"))
        // 扫描只通过下拉指示器表达，不再有线性进度条、刷新菜单项或部分目录不可读提示。
        assertTrue(screen.contains("FileManagerPullRefresh(gridState, catalog.loading, true, catalog::refresh)"))
        assertFalse(screen.contains("LinearProgressIndicator"))
        assertFalse(screen.contains("DropdownMenu"))
        assertFalse(screen.contains("unreadableCount"))
        assertFalse(screen.contains("{ Text(\"上一级\") }"))
        assertTrue(screen.contains("FileManagerCategorySelectionTopBar"))
        assertTrue(screen.contains("FileManagerCategorySelectionBar"))
        assertTrue(screen.contains("FileContextMenu("))
        assertTrue(screen.contains("indexedFiles = true"))
        assertTrue(screen.contains("FileManagerCategoryPathBar"))
        val chrome = source("components/FileManagerCategoryChrome.kt")
        val browseBar = chrome.substringAfter("fun FileManagerCategoryBrowseTopBar(").substringBefore("fun FileManagerCategorySelectionTopBar(")
        assertEquals(4, "KiyoriToolbarAction(".toRegex(RegexOption.LITERAL).findAll(browseBar).count())
        assertFalse(chrome.contains("PrimaryTabRow"))
        assertTrue(chrome.contains("KiyoriSegmentedPill("))
        assertTrue(source("components/FileContextMenu.kt").contains("actions.chunked(5)"))
        val catalog = source("viewmodel/FileManagerCategoryCatalog.kt")
        assertTrue(catalog.contains("if (active && !loading) refresh()"))
        assertTrue(catalog.contains("loading = false; dirty = true"))
    }

    @Test fun `new entry and search UI delegate to their state owners`() {
        val screen = source("FileManagerScreen.kt")
        assertTrue(screen.contains("onNew = viewModel::beginCreateEntry"))
        assertTrue(screen.contains("isCreating = viewModel.isCreating"))
        assertTrue(screen.contains("error = viewModel.creationError"))
        assertTrue(screen.contains("onDismiss = viewModel::cancelSearch"))
        assertTrue(screen.contains("error = viewModel.searchError"))
        assertTrue(source("components/NewFolderDialog.kt").contains("fileManagerNameError(entryName)"))
        assertTrue(source("components/NewFolderDialog.kt").contains("enabled = !isCreating && !unknown && validation == null"))
    }
}
