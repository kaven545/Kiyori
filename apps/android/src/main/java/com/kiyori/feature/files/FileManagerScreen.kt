package com.kiyori.feature.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.ProjectWithFolders
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.calculateKiyoriDrawerWidthDp
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kiyori.feature.files.components.*
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.storage.WorkspaceEnvironment
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.feature.files.components.FileContextMenu
import com.kiyori.feature.files.components.FileManagerActionDialog
import com.kiyori.feature.files.components.FileManagerBottomBar
import com.kiyori.feature.files.components.FileManagerClipboardBar
import com.kiyori.feature.files.components.FileManagerCopyConfirmation
import com.kiyori.feature.files.components.FileManagerCopyConflictDialog
import com.kiyori.feature.files.components.FileManagerDestinationDialog
import com.kiyori.feature.files.components.FileManagerDualPane
import com.kiyori.feature.files.components.FileManagerFilterDrawer
import com.kiyori.feature.files.components.FileManagerHiddenDrawer
import com.kiyori.feature.files.components.FileManagerModalStorageDrawer
import com.kiyori.feature.files.components.FileManagerNetworkDialog
import com.kiyori.feature.files.components.FileManagerNewEntryDialog
import com.kiyori.feature.files.components.FileManagerRenameDialog
import com.kiyori.feature.files.components.FileManagerSearchHistoryDrawer
import com.kiyori.feature.files.components.FileManagerSortDrawer
import com.kiyori.feature.files.components.FileManagerStorageDrawer
import com.kiyori.feature.files.components.FileManagerStorageEditDialog
import com.kiyori.feature.files.components.FileManagerStorageEntry
import com.kiyori.feature.files.components.FileManagerStorageMenu
import com.kiyori.feature.files.components.FileManagerStorageSortDialog
import com.kiyori.feature.files.components.FileManagerTaskDrawer
import com.kiyori.feature.files.components.FileManagerToolboxDrawer
import com.kiyori.feature.files.components.FileManagerTopBar
import com.kiyori.feature.files.components.FileManagerTransferDetails
import com.kiyori.feature.files.components.LocalFileManagerDisplaySettings
import com.kiyori.feature.files.components.SearchDialog
import com.kiyori.feature.files.components.SearchResultsDialog
import com.kiyori.feature.files.components.defaultFileManagerStorageEntries
import com.kiyori.feature.files.components.paneLabel
import com.kiyori.feature.files.components.projectFileManagerStorageEntries
import com.kiyori.feature.files.components.storageId
import com.kiyori.feature.files.models.FileManagerActionKind
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.FileManagerPane
import com.kiyori.feature.files.models.FileManagerScrollPosition
import com.kiyori.feature.files.models.fileManagerAllSelected
import com.kiyori.feature.files.models.fileManagerJoinPath
import com.kiyori.feature.files.models.fileManagerSupportsManagedFiles
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.window.KiyoriStatusBarAppearanceOverride
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val FILE_MANAGER_TAG = "ToolboxFileManager"

@Composable
fun FileManagerScreen(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    sessionViewModel: FileManagerViewModel? = null,
    categoryStart: com.kiyori.capability.files.FileManagerCategory? = null,
    onOpenAiDialogue: () -> Unit,
    onOpenBrowser: (() -> Unit)? = null,
    onOpenBrowserUrl: ((String) -> Unit)? = null,
    shortcutStart: com.kiyori.feature.files.models.FileManagerShortcutScope? = null,
) {
    // 与设置页相同的主题必须包住全部弹层，避免兄弟弹层回到外层主题。
    KiyoriSettingsTheme {
        val manager = sessionViewModel ?: rememberFileManagerViewModel(LocalContext.current)
        if ((categoryStart != null || shortcutStart != null) && !manager.categoryCatalog.showingLocation) {
            androidx.compose.runtime.LaunchedEffect(categoryStart, shortcutStart) {
                if (shortcutStart != null) manager.categoryCatalog.enterShortcut(shortcutStart)
                else if (categoryStart != null) manager.categoryCatalog.enter(categoryStart)
            }
            androidx.compose.runtime.key(categoryStart, shortcutStart) {
                if (shortcutStart != null && manager.categoryCatalog.shortcut == shortcutStart ||
                    shortcutStart == null && manager.categoryCatalog.shortcut == null && manager.categoryCatalog.category == categoryStart)
                    FileManagerCategoryScreen(manager, onBack, onOpenSettings, modifier, onOpenAiDialogue, onOpenBrowser)
            }
        } else {
            FileManagerContent(
                onBack = { if (categoryStart != null || shortcutStart != null) manager.categoryCatalog.showingLocation = false else onBack() },
                onOpenSettings, modifier, manager, onOpenAiDialogue, onOpenBrowser, onOpenBrowserUrl,
                returnToCategory = categoryStart != null || shortcutStart != null,
            )
        }
    }
}

@Composable
private fun FileManagerContent(onBack: () -> Unit, onOpenSettings: () -> Unit, modifier: Modifier, sessionViewModel: FileManagerViewModel?, onOpenAiDialogue: () -> Unit, onOpenBrowser: (() -> Unit)?, onOpenBrowserUrl: ((String) -> Unit)?, returnToCategory: Boolean = false) {
    var showToolbox by remember { mutableStateOf(false) }
    var showHiddenDrawer by remember { mutableStateOf(false) }
    var browsePane by remember { mutableStateOf(FileManagerPane.LEFT) }
    var browseState by remember { mutableStateOf<com.kiyori.feature.files.models.FileManagerPaneState?>(null) }
    var browseKind by remember { mutableStateOf("") }
    var showSearchHistory by remember { mutableStateOf(false) }
    var taskPage by remember { mutableStateOf<Boolean?>(null) }
    KiyoriStatusBarAppearanceOverride(darkIcons = MaterialTheme.colorScheme.surface.luminance() > 0.5f)
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val viewModel = sessionViewModel ?: rememberFileManagerViewModel(context)
    LaunchedEffect(viewModel) { viewModel.ensureDirectoriesLoaded() }
    val settingsOwner = remember(context) { com.ai.assistance.operit.data.preferences.FileManagerPreferences.getInstance(context) }
    val settings by settingsOwner.state.collectAsState()
    var managedEntry by remember { mutableStateOf<FileManagerStorageEntry?>(null) }
    var editedEntry by remember { mutableStateOf<FileManagerStorageEntry?>(null) }
    var sortedCategory by remember { mutableStateOf<String?>(null) }
    var sortedNetworkGroup by remember { mutableStateOf<String?>(null) }
    var entryEditError by remember { mutableStateOf<String?>(null) }
    var entrySaving by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel, lifecycleOwner, settings.refreshIntervalSeconds) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (settings.refreshIntervalSeconds == 0) return@repeatOnLifecycle
            while (true) {
                viewModel.refreshVisibleDirectories()
                kotlinx.coroutines.delay(settings.refreshIntervalSeconds * 1_000L)
            }
        }
    }
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()
    var storageDrawerOpen by remember { mutableStateOf(false) }
    val leftListState = rememberLazyListState()
    val rightListState = rememberLazyListState()
    // 合并可见项变化但不因每次滑动取消正在统计的目录，避免大目录反复从头扫描。
    listOf(FileManagerPane.LEFT to leftListState, FileManagerPane.RIGHT to rightListState).forEach { (pane, list) ->
        LaunchedEffect(viewModel, pane, list, lifecycleOwner, settings.showDirectorySizes) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                if (!settings.showDirectorySizes) return@repeatOnLifecycle
                var checkedRevision: Pair<FileManagerLocation, Long>? = null
                snapshotFlow {
                    val state = if (pane == FileManagerPane.LEFT) viewModel.leftPaneState else viewModel.rightPaneState
                    Triple(FileManagerLocation(state.path, state.environment), state.directoryRevision,
                        if (list.isScrollInProgress) emptyList() else list.layoutInfo.visibleItemsInfo.mapNotNull { state.files.getOrNull(it.index)?.name })
                }.conflate().collect { (location, revision, names) ->
                    val nextRevision = location to revision
                    val revalidate = checkedRevision != nextRevision
                    if (names.isNotEmpty()) {
                        kotlinx.coroutines.delay(150)
                        val current = if (pane == FileManagerPane.LEFT) viewModel.leftPaneState else viewModel.rightPaneState
                        if (!list.isScrollInProgress && FileManagerLocation(current.path, current.environment) == location) {
                            viewModel.loadVisibleDirectorySizes(pane, names, revalidate = revalidate)
                            checkedRevision = nextRevision
                        }
                    }
                }
            }
        }
    }
    val apiPreferences = remember { ApiPreferences.getInstance(context) }
    val safBookmarks by apiPreferences.safBookmarksFlow.collectAsState(initial = emptyList())
    var bookmarkError by remember { mutableStateOf<String?>(null) }
    val fileBookmarkFlow = remember(apiPreferences) { apiPreferences.fileBookmarksFlow.catch {
        bookmarkError = "书签读取失败，请检查存储；原有书签未覆盖"; emit(emptyList())
    } }
    val fileBookmarks by fileBookmarkFlow.collectAsState(initial = emptyList())
    val fileWorkspaces by remember(apiPreferences) { apiPreferences.fileWorkspacesFlow.catch {
        bookmarkError = "书签读取失败，原有记录未覆盖"; emit(emptyList())
    } }.collectAsState(initial = emptyList())
    val workspaceRepo = remember(context) {
        runCatching { ConversationWorkspaceRepository.open(context) }.getOrNull()
    }
    val rawAiProjects by remember(workspaceRepo) {
        workspaceRepo?.projects?.observeProjectsWithFolders() ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val savedProjectOrder by remember(apiPreferences) {
        apiPreferences.projectOrderFlow
    }.collectAsState(initial = emptyList())
    val pinnedProjectIds by remember(apiPreferences) {
        apiPreferences.pinnedProjectIdsFlow
    }.collectAsState(initial = emptySet())
    val aiProjects = remember(rawAiProjects, savedProjectOrder, pinnedProjectIds) {
        if (rawAiProjects.size <= 1) rawAiProjects
        else {
            val orderIdx = savedProjectOrder.withIndex().associate { (i, id) -> id to i }
            val fallbackIdx = rawAiProjects.withIndex().associate { (i, p) -> p.project.projectId to i }
            rawAiProjects.sortedWith(
                compareByDescending<com.kiyori.data.agent.ProjectWithFolders> { it.project.projectId in pinnedProjectIds }
                    .thenBy { orderIdx[it.project.projectId] ?: Int.MAX_VALUE }
                    .thenBy { fallbackIdx[it.project.projectId] ?: Int.MAX_VALUE }
            )
        }
    }
    var managedProject by remember { mutableStateOf<FileManagerAiProjectEntry?>(null) }
    var managedProjectFolder by remember { mutableStateOf<Pair<FileManagerAiProjectEntry, FileManagerAiProjectFolderItem>?>(null) }
    var sortingProjects by remember { mutableStateOf(false) }
    var managingFoldersProjectId by remember { mutableStateOf<String?>(null) }
    var renamingProject by remember { mutableStateOf<FileManagerAiProjectEntry?>(null) }
    var renameProjectDraft by remember { mutableStateOf("") }
    var deletingProject by remember { mutableStateOf<FileManagerAiProjectEntry?>(null) }
    var shortcutPickingProject by remember { mutableStateOf<FileManagerAiProjectEntry?>(null) }
    var projectActionBusy by remember { mutableStateOf(false) }
    var showSmartSelectionDrawer by remember { mutableStateOf(false) }
    val fileNetworks by remember(apiPreferences) { apiPreferences.fileNetworksFlow.catch { bookmarkError = "网络位置读取失败"; emit(emptyList()) } }.collectAsState(initial = emptyList())
    val networkGroups by remember(apiPreferences) { apiPreferences.fileNetworkGroupsFlow.catch { bookmarkError = "网络分组读取失败"; emit(emptyList()) } }.collectAsState(initial = emptyList())
    var showNetworkDialog by remember { mutableStateOf(false) }
    var editingNetwork by remember { mutableStateOf<com.ai.assistance.operit.core.tools.defaultTool.standard.NetworkStorageProfile?>(null) }
    var showNetworkGroup by remember { mutableStateOf(false) }
    var networkGroupName by remember { mutableStateOf("") }
    var pendingAiProjectFolder by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var newAiProjectName by remember { mutableStateOf("") }
    var savingAiProject by remember { mutableStateOf(false) }
    var aiProjectError by remember { mutableStateOf<String?>(null) }
    var showOpenWith by remember { mutableStateOf(false) }
    var pendingFileBookmark by remember { mutableStateOf<ApiPreferences.FileBookmark?>(null) }
    var fileBookmarkName by remember { mutableStateOf("") }
    var savingBookmark by remember { mutableStateOf(false) }
    var pendingStorageRemoval by remember { mutableStateOf<FileManagerStorageEntry?>(null) }
    var removingStorage by remember { mutableStateOf(false) }
    var showExitWhileCopying by remember { mutableStateOf(false) }
    val exitFileManager = {
        if (viewModel.isWriting) showExitWhileCopying = true else onBack()
    }

    // 页面 Back 只在弹层 owner 之后取得优先级；目录层级耗尽才交还 Shell/Router。
    val navigateBack = {
        if (!viewModel.navigateBack(returnToCategory = returnToCategory)) {
            exitFileManager()
        }
    }
    BackHandler(onBack = navigateBack)


    var pendingBookmarkUri by remember { mutableStateOf<Uri?>(null) }
    var bookmarkName by remember { mutableStateOf("") }
    var bookmarkNameError by remember { mutableStateOf<String?>(null) }
    var showBookmarkDialog by remember { mutableStateOf(false) }
    var showPathDialog by remember { mutableStateOf(false) }
    var pathInput by remember { mutableStateOf("") }

    fun queryRepoBookmarkName(uri: Uri): String {
        fun normalizeName(raw: String): String = raw.trim()
            .lowercase(java.util.Locale.ROOT)
            .replace(Regex("\\s+"), "_")
            .ifBlank { "repo" }

        val providerLabel = runCatching {
            val authority = uri.authority ?: return@runCatching null
            val provider = context.packageManager.resolveContentProvider(authority, 0)
            provider?.applicationInfo?.loadLabel(context.packageManager)?.toString()?.trim()
        }.getOrNull()
        return normalizeName(providerLabel?.takeIf { it.isNotBlank() } ?: uri.authority ?: "repo")
    }

    val addBookmarkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(uri, flags)
            pendingBookmarkUri = uri
            bookmarkName = queryRepoBookmarkName(uri)
            bookmarkNameError = null
            showBookmarkDialog = true
        } catch (e: Exception) {
            AppLogger.e(FILE_MANAGER_TAG, "持久化 SAF 书签权限失败", e)
            feedback.show(localizedResources.getString(R.string.file_manager_permission_denied))
        }
    }

    val workspacePath = remember(context, settings.defaultWorkspacePath) {
        settings.defaultWorkspacePath.ifBlank {
            runCatching { KiyoriArtifactStoragePolicy.roots(context).android }.getOrNull().orEmpty()
        }.ifBlank {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).resolve("Kiyori/workspace").absolutePath
        }
    }
    val codexPreset by remember(context) {
        com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context).bindingRepository.codexPreset
    }.collectAsState()
    val aiProjectDrawerEntries = remember(aiProjects, pinnedProjectIds) {
        aiProjects.map { item ->
            FileManagerAiProjectEntry(
                projectId = item.project.projectId,
                title = item.project.title,
                folders = item.folders.mapIndexed { index, folder ->
                    FileManagerAiProjectFolderItem(
                        path = folder.path,
                        environment = WorkspaceEnvironment.inferForPath(folder.path),
                        isPrimary = index == 0,
                    )
                },
                pinned = item.project.projectId in pinnedProjectIds,
            )
        }
    }
    val rawStorageEntries = remember(safBookmarks, fileBookmarks, fileWorkspaces, fileNetworks, workspacePath, settings.linuxWorkspacePath, codexPreset.defaultWorkspaceDir) {
        val customCodexDir = codexPreset.defaultWorkspaceDir.trim()
        val effectiveLinuxPath = settings.linuxWorkspacePath.ifBlank { "/workspace" }
        val customCodexEntries = if (
            customCodexDir.startsWith("/") &&
            customCodexDir != workspacePath &&
            customCodexDir != effectiveLinuxPath
        ) {
            val env = WorkspaceEnvironment.inferForPath(customCodexDir)
            listOf(
                FileManagerStorageEntry(
                    title = "Codex 自定义工作区",
                    path = customCodexDir,
                    environment = env,
                    subtitle = customCodexDir,
                    category = "工作区",
                    isRuntimeCustomWorkspace = true,
                ),
            )
        } else {
            emptyList()
        }
        defaultFileManagerStorageEntries(workspacePath) + customCodexEntries + safBookmarks.map { bookmark ->
            FileManagerStorageEntry(
                title = bookmark.name,
                path = "/",
                environment = "repo:${bookmark.name}",
                subtitle = storageBookmarkDisplayPath(bookmark.uri),
                bookmarkUri = bookmark.uri,
            )
        } + fileBookmarks.map { bookmark ->
            FileManagerStorageEntry(bookmark.name, bookmark.path, bookmark.environment,
                subtitle = bookmark.path, fileBookmark = bookmark, category = "书签")
        } + fileWorkspaces.map { workspace ->
            FileManagerStorageEntry(workspace.name, workspace.path, workspace.environment,
                subtitle = workspace.path, fileBookmark = workspace, category = "书签", legacyWorkspace = true)
        } + fileNetworks.map { profile ->
            FileManagerStorageEntry(profile.name, "/", "network:${profile.id}", subtitle = profile.protocol.name,
                category = "网络", network = profile)
        }
    }
    val storageEntries = remember(rawStorageEntries, settings) { projectFileManagerStorageEntries(rawStorageEntries, settings) }
    val folderCount = viewModel.activePaneState.folderCount
    val fileCount = viewModel.activePaneState.fileCount
    val storageLabel = rememberStorageLabel(viewModel)
    val selectedCount = viewModel.selectedFiles.size

    androidx.compose.runtime.CompositionLocalProvider(LocalFileManagerDisplaySettings provides settings) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val storageDrawerWidth = calculateKiyoriDrawerWidthDp(maxWidth.value).dp
    FileManagerModalStorageDrawer(
        isOpen = storageDrawerOpen,
        width = storageDrawerWidth,
        onDismiss = { storageDrawerOpen = false },
        drawerContent = {
            FileManagerStorageDrawerSheet(
                modifier = Modifier.width(storageDrawerWidth),
            ) {
                FileManagerStorageDrawer(
                    entries = storageEntries,
                    showBookmarks = settings.showBookmarks, showWorkspaces = settings.showWorkspaces,
                    currentPath = viewModel.currentPath, currentEnvironment = viewModel.currentEnvironment,
                    onDismiss = { scope.launch { storageDrawerOpen = false } },
                    networkGroups = networkGroups,
                    aiProjects = aiProjectDrawerEntries,
                    onOpenAiProjectFolder = { folderPath, folderEnv ->
                        scope.launch { storageDrawerOpen = false }
                        viewModel.navigateToPath(folderPath, folderEnv)
                    },
                    onManageAiProject = { project -> managedProject = project },
                    onManageAiProjectFolder = { project, folder -> managedProjectFolder = project to folder },
                    onAddNetwork = { editingNetwork = null; showNetworkDialog = true },
                    onAddNetworkGroup = { networkGroupName = ""; showNetworkGroup = true },
                    onRecycleBin = {
                        val pane = viewModel.activePane
                        scope.launch { storageDrawerOpen = false; viewModel.activatePane(pane); viewModel.openRecycleBin() }
                    },
                    onArchivePasswords = {
                        storageDrawerOpen = false
                        viewModel.archiveVaultOnUsePassword = null
                        viewModel.archiveVaultVisible = true
                    },
                    onSelect = { entry ->
                        scope.launch { storageDrawerOpen = false }
                        if (entry.isDefaultWorkspace) scope.launch {
                            try {
                                prepareFileManagerWorkspace(context, entry.path, entry.environment)
                                viewModel.navigateToPath(entry.path, entry.environment)
                            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                            catch (failure: Exception) {
                                AppLogger.e(FILE_MANAGER_TAG, "打开默认工作目录失败", failure)
                                bookmarkError = "无法打开默认工作目录，请检查目录与存储权限"
                            }
                        }
                        val bookmark = entry.fileBookmark
                        if (bookmark != null && !bookmark.directory) {
                            viewModel.navigateToPath(bookmark.path.substringBeforeLast('/').ifBlank { "/" }, bookmark.environment)
                            viewModel.setDirectoryFilter(bookmark.path.substringAfterLast('/'))
                        } else if (!entry.isDefaultWorkspace) viewModel.navigateToPath(entry.path, entry.environment)
                    },
                    onAddBookmark = {
                        scope.launch { storageDrawerOpen = false }
                        addBookmarkLauncher.launch(null)
                    },
                    onManageEntry = { managedEntry = it },
                )
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        val shouldCaptureFileGlass = rememberShouldRenderRealtimeLiquidGlass()
        val fileBgBackdrop = if (shouldCaptureFileGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
        val filePaneBackdrop = if (shouldCaptureFileGlass) rememberLayerBackdrop() else null
        val fileCombinedBackdrop = if (fileBgBackdrop != null && filePaneBackdrop != null) {
            rememberCombinedBackdrop(fileBgBackdrop, filePaneBackdrop)
        } else {
            fileBgBackdrop ?: filePaneBackdrop
        }
        val fileOverlayHost = remember { com.kiyori.ui.components.KiyoriOverlayHostState() }
        CompositionLocalProvider(com.kiyori.ui.components.LocalKiyoriOverlayHost provides fileOverlayHost) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 兄弟层级晨雾基底：确保文件管理器顶栏与双栏下方悬浮底栏同时获得实时液态玻璃采样。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (fileBgBackdrop != null) Modifier.layerBackdrop(fileBgBackdrop) else Modifier)
                    .background(MaterialTheme.colorScheme.background)
                    .kiyoriMistBackdrop(kiyoriMistBackdropColors()),
            )
            FileManagerPaneScrollEffect(viewModel, FileManagerPane.LEFT, leftListState)
            FileManagerPaneScrollEffect(viewModel, FileManagerPane.RIGHT, rightListState)
            androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalLiquidGlassBackdrop provides fileBgBackdrop) {
                    FileManagerTopBar(
                        currentPath = viewModel.currentPath,
                        folderCount = folderCount,
                        fileCount = fileCount,
                        selectedCount = selectedCount,
                        storageLabel = storageLabel,
                        isSearching = viewModel.isSearching,
                        refreshing = viewModel.activePaneState.refreshing,
                        hasFilter = viewModel.activePaneState.hasFilter,
                        totalCount = viewModel.activePaneState.totalCount,
                        onExitFileManager = if (returnToCategory) navigateBack else exitFileManager,
                        onPathClick = { pathInput = viewModel.currentPath; showPathDialog = true },
                        onOpenStorageDrawer = { scope.launch { storageDrawerOpen = true } },
                        onShowSearchDialog = {
                            if (viewModel.isBrowsingArchive) {
                                browsePane = viewModel.activePane; browseState = viewModel.activePaneState; browseKind = "filter"
                            } else viewModel.beginSearchDialog()
                        },
                        onShowFilter = { browsePane = viewModel.activePane; browseState = viewModel.activePaneState; browseKind = "filter" },
                        onShowSort = { browsePane = viewModel.activePane; browseState = viewModel.activePaneState; browseKind = "sort" },
                        canNavigateUp = viewModel.canNavigateUp,
                        onNavigateUp = { viewModel.navigateUp() },
                        onRefresh = { viewModel.refreshPane() },
                        onNavigateToPath = { targetPath -> viewModel.navigateToPath(targetPath) },
                    )
                }
                Box(modifier = Modifier.weight(1f).fillMaxSize().imePadding()) {
                    val draftTargetPane = viewModel.transferDraft?.let { draft ->
                        if (draft.sourcePane == FileManagerPane.LEFT) FileManagerPane.RIGHT else FileManagerPane.LEFT
                    }
                    val leftLocation = FileManagerLocation(viewModel.leftPaneState.path, viewModel.leftPaneState.environment)
                    val rightLocation = FileManagerLocation(viewModel.rightPaneState.path, viewModel.rightPaneState.environment)
                    val leftIsDropTarget = draftTargetPane == FileManagerPane.LEFT ||
                        (viewModel.pendingCopy?.destination == leftLocation && viewModel.leftPaneState.archive == null)
                    val rightIsDropTarget = draftTargetPane == FileManagerPane.RIGHT ||
                        (viewModel.pendingCopy?.destination == rightLocation && viewModel.rightPaneState.archive == null)
                    val floatingClearance = com.kiyori.ui.components.rememberKiyoriFloatingBottomBarClearance()
                    val extraBottomClearance = floatingClearance + if (viewModel.clipboardFiles.isNotEmpty()) 52.dp else 0.dp
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (filePaneBackdrop != null) Modifier.layerBackdrop(filePaneBackdrop) else Modifier),
                    ) {
                        CompositionLocalProvider(
                            com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance provides extraBottomClearance,
                        ) {
                            FileManagerDualPane(
                                left = viewModel.leftPaneState,
                                right = viewModel.rightPaneState,
                                activePane = viewModel.activePane,
                                leftListState = leftListState,
                                rightListState = rightListState,
                                itemSize = viewModel.itemSize,
                                leftSelectedFiles = viewModel.selectionForPane(FileManagerPane.LEFT),
                                rightSelectedFiles = viewModel.selectionForPane(FileManagerPane.RIGHT),
                                leftSelectionMode = viewModel.selectionModeForPane(FileManagerPane.LEFT),
                                rightSelectionMode = viewModel.selectionModeForPane(FileManagerPane.RIGHT),
                                leftIsDropTarget = leftIsDropTarget,
                                rightIsDropTarget = rightIsDropTarget,
                                onPaneClick = viewModel::activatePane,
                                onRetry = { pane -> viewModel.loadPaneDirectory(pane) },
                                onRefresh = { pane -> viewModel.refreshPane(pane) },
                                onAdjustFilter = { pane ->
                                    viewModel.activatePane(pane); browsePane = pane; browseState = viewModel.activePaneState; browseKind = "filter"
                                },
                                onClearFilter = { pane ->
                                    val state = if (pane == FileManagerPane.LEFT) viewModel.leftPaneState else viewModel.rightPaneState
                                    viewModel.applyDirectoryFilter(pane, FileManagerLocation(state.path, state.environment),
                                        com.kiyori.feature.files.models.FileManagerFilterDraft())
                                },
                                onItemClick = { pane, file ->
                                    viewModel.activatePane(pane)
                                    viewModel.clickEntry(file)
                                },
                                onItemLongClick = { pane, file ->
                                    viewModel.activatePane(pane)
                                    if (file.name != "..") {
                                        viewModel.contextMenuPane = pane
                                        viewModel.contextMenuFile = file
                                        viewModel.showBottomActionMenu = true
                                    }
                                },
                                onItemToggleSelection = { pane, file ->
                                    viewModel.activatePane(pane)
                                    viewModel.toggleSelection(file)
                                },
                                onItemSwipeRight = { pane, file ->
                                    viewModel.activatePane(pane)
                                    viewModel.selectFile(file)
                                },
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(),
                    ) {
                        SnackbarHost(
                            hostState = feedback.hostState,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                        com.kiyori.feature.files.components.FileManagerClipboardBar(
                            count = viewModel.clipboardFiles.size, move = viewModel.isCutOperation,
                            canPaste = viewModel.canPasteHere, writing = viewModel.isWriting,
                            onPaste = viewModel::requestPaste, onClear = viewModel::clearClipboard,
                        )
                        CompositionLocalProvider(LocalLiquidGlassBackdrop provides fileCombinedBackdrop) {
                            FileManagerBottomBar(
                                canGoBack = viewModel.paneCanGoBack(),
                                canGoForward = viewModel.paneCanGoForward(),
                                activePane = viewModel.activePane,
                                onBack = { viewModel.navigateBackDirectory() },
                                onForward = { viewModel.navigateForward() },
                                onNew = viewModel::beginCreateEntry,
                                onMirrorPath = viewModel::mirrorActivePaneToOther,
                                onOpenMenu = viewModel::openActionMenu,
                                canCreate = viewModel.canCreateHere,
                                selectionMode = viewModel.selectionModeForPane(viewModel.activePane),
                                allSelected = fileManagerAllSelected(viewModel.files, viewModel.selectedFiles),
                                onSelectAll = viewModel::selectAll,
                                onInvertSelection = viewModel::invertSelection,
                                onCancelSelection = viewModel::clearSelection,
                                onMoreSelection = { showSmartSelectionDrawer = true },
                                selectedCount = selectedCount,
                            )
                        }
                    }
                }
            }
            CompositionLocalProvider(LocalLiquidGlassBackdrop provides fileCombinedBackdrop) {
                com.kiyori.ui.components.KiyoriOverlayHostLayer(
                    state = fileOverlayHost,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        }
    }

    }
    }


    managedEntry?.let { entry -> FileManagerStorageMenu(entry, onDismiss = { managedEntry = null }) { action ->
        managedEntry = null
        when (action) {
            "设置路径" -> onOpenSettings()
            "编辑", "重命名" -> if (entry.network != null) { editingNetwork = entry.network; showNetworkDialog = true }
                else { entryEditError = null; editedEntry = entry }
            "删除" -> if (!(entry.category == "工作区" && entry.fileBookmark == null)) pendingStorageRemoval = entry
            "隐藏" -> settingsOwner.update { it.copy(drawerHidden = it.drawerHidden + entry.storageId,
                drawerNames = it.drawerNames + (entry.storageId to entry.title)) }
            "排序" -> { sortedCategory = entry.category; sortedNetworkGroup = entry.network?.group }
            "创建快捷方式" -> try {
                requestFileManagerShortcut(context, entry)
                feedback.show("已请求创建，请在桌面提示中确认")
            } catch (failure: Exception) {
                AppLogger.e(FILE_MANAGER_TAG, "创建存储快捷方式失败", failure)
                bookmarkError = failure.message ?: "创建快捷方式失败"
            }
        }
    } }
    editedEntry?.let { entry -> FileManagerStorageEditDialog(entry, entrySaving, entryEditError, { editedEntry = null }) { name, path ->
        entrySaving = true
        scope.launch {
            try {
                val original = entry.fileBookmark
                if (original != null) apiPreferences.editFileManagerBookmark(original, original.copy(name = name, path = path), entry.legacyWorkspace || entry.category == "工作区")
                else {
                    settingsOwner.update {
                        it.copy(
                            drawerNames = it.drawerNames + (entry.storageId to name),
                            defaultWorkspacePath = if (entry.storageId == "default-workspace") path else it.defaultWorkspacePath,
                            linuxWorkspacePath = if (entry.storageId == "linux-workspace") path else it.linuxWorkspacePath,
                        )
                    }
                    if (entry.storageId == "default-workspace" || entry.storageId == "linux-workspace") {
                        runCatching {
                            val currentRoots = KiyoriArtifactStoragePolicy.roots(context)
                            KiyoriArtifactStoragePolicy.setRoots(
                                context = context,
                                androidRoot = if (entry.storageId == "default-workspace") path else currentRoots.android,
                                linuxRoot = if (entry.storageId == "linux-workspace") path else currentRoots.linux,
                            )
                        }
                    }
                }
                editedEntry = null
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) {
                AppLogger.e(FILE_MANAGER_TAG, "编辑存储入口失败", failure)
                entryEditError = failure.message ?: "保存失败，请重试"
            } finally { entrySaving = false }
        }
    } }
    sortedCategory?.let { category -> FileManagerStorageSortDialog(
        storageEntries.filter { category != "网络" || it.network?.group == sortedNetworkGroup }, category, { sortedCategory = null }) { ids ->
        settingsOwner.update { it.copy(drawerOrder = it.drawerOrder.filterNot { id -> id in ids } + ids) }
        sortedCategory = null
    } }
    // 工作台复用同一文件会话；后台页不能重复消费分享请求或再挂一组操作弹窗。
    if (com.kiyori.feature.documents.DocumentWorkspace.getInstance(context).visible) return
    FileManagerContentHost(viewModel, onOpenBrowserUrl, imageActions = GallerySourceActions(
        settings = onOpenSettings, tools = { showToolbox = true },
        selectAll = viewModel::selectAll, invertSelection = viewModel::invertSelection,
    ))
    pendingStorageRemoval?.let { entry ->
        KiyoriAlertDialog(onDismissRequest = { if (!removingStorage) pendingStorageRemoval = null }, title = { Text("移除${entry.title}？") },
            text = { Text("仅移除此存储入口或收藏记录，不删除文件。${if (entry.bookmarkUri != null) "此应用会释放对应的目录授权。" else ""}") },
            confirmButton = { TextButton(enabled = !removingStorage && !viewModel.isWriting, onClick = {
                removingStorage = true
                scope.launch {
                    try {
                        if (entry.network == null && entry.fileBookmark == null && entry.bookmarkUri == null) {
                            settingsOwner.update { it.copy(drawerRemoved = it.drawerRemoved + entry.storageId) }
                        }
                        entry.network?.let { apiPreferences.removeFileNetwork(it.id) }
                        entry.fileBookmark?.let { if (entry.legacyWorkspace || entry.category == "工作区") apiPreferences.removeFileWorkspace(it) else apiPreferences.removeFileBookmark(it) }
                        entry.bookmarkUri?.let { uri ->
                            apiPreferences.removeSafBookmark(uri)
                            try { context.contentResolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                            catch (failure: Exception) { bookmarkError = "入口已移除，但目录授权未能释放，可在系统设置中检查" }
                        }
                        if (entry.network != null || entry.bookmarkUri != null) viewModel.detachStorageEnvironment(entry.environment)
                        pendingStorageRemoval = null
                    } catch (failure: Exception) { bookmarkError = "移除失败，请重试；未删除任何文件" }
                    finally { removingStorage = false }
                }
            }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text(if (removingStorage) "正在移除" else "移除入口") } },
            dismissButton = { TextButton(enabled = !removingStorage, onClick = { pendingStorageRemoval = null }) { Text("取消") } })
    }
    FileManagerDestinationDialog(viewModel.transferDraft, viewModel::browseTransferDestination,
        viewModel::useOtherTransferDestination, viewModel::dismissTransferDraft)
    if (!viewModel.imageViewerActive) FileManagerActionDialog(viewModel.actionState, !viewModel.isWriting, viewModel::dismissAction,
        viewModel::updateActionName, viewModel::confirmContextAction, viewModel::readActionInspection,
        viewModel::stopActionAfterCurrent, viewModel::openActionRecycleBin,
        onPermanentDeleteChange = viewModel::updateActionPermanentDelete,
        archiveOptions = { com.kiyori.feature.files.components.FileManagerArchiveActionOptions(viewModel, it) }) { value ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("文件信息", value))
    }
    bookmarkError?.let { message -> KiyoriAlertDialog(onDismissRequest = { bookmarkError = null }, title = { Text("存储入口") },
        text = { Text(message) }, confirmButton = { TextButton(onClick = { bookmarkError = null }) { Text("知道了") } }) }
    pendingFileBookmark?.let { bookmark ->
        KiyoriAlertDialog(onDismissRequest = { if (!savingBookmark) pendingFileBookmark = null }, title = { Text("添加书签") },
            text = { androidx.compose.foundation.layout.Column {
                Text(bookmark.path)
                KiyoriOutlinedTextField(fileBookmarkName, { fileBookmarkName = it }, singleLine = true,
                    label = { Text("书签名称") }, enabled = !savingBookmark)
            } },
            confirmButton = { TextButton(enabled = !savingBookmark && fileBookmarkName.isNotBlank(), onClick = {
                savingBookmark = true
                scope.launch {
                    try {
                        val entry = bookmark.copy(name = fileBookmarkName.trim())
                        val saved = apiPreferences.addFileBookmark(entry, atTop = settings.newBookmarksOnTop)
                        if (settings.newBookmarksOnTop) {
                            val id = FileManagerStorageEntry(saved.name, saved.path, saved.environment, fileBookmark = saved, category = "书签").storageId
                            settingsOwner.update { it.copy(drawerOrder = listOf(id) + it.drawerOrder.filterNot { old -> old == id }) }
                        }
                        pendingFileBookmark = null
                    }
                    catch (error: Exception) { bookmarkError = "添加书签失败，请重试" }
                    finally { savingBookmark = false }
                }
            }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { pendingFileBookmark = null }, enabled = !savingBookmark) { Text("取消") } })
    }
    pendingAiProjectFolder?.let { (folderPath, folderEnv) ->
        KiyoriModalBottomDrawer(
            onDismissRequest = { if (!savingAiProject) pendingAiProjectFolder = null },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = "加入项目",
                onClose = { if (!savingAiProject) dismissDrawer() },
                compact = true,
                showScrollHandle = aiProjects.size > 4,
            ) {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                ) {
                    val mist = kiyoriMistBackdropColors()
                    androidx.compose.material3.Surface(
                        shape = KiyoriUiShapes.card,
                        color = mist.cardFill,
                        border = androidx.compose.foundation.BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                    ) {
                        androidx.compose.foundation.layout.Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                        ) {
                            androidx.compose.material3.Icon(
                                if (folderEnv == "linux") Icons.Rounded.Terminal else Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = folderPath,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text("新建项目", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    androidx.compose.foundation.layout.Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    ) {
                        KiyoriOutlinedTextField(
                            value = newAiProjectName,
                            onValueChange = { newAiProjectName = it; aiProjectError = null },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("项目名称") },
                            enabled = !savingAiProject,
                        )
                        androidx.compose.material3.FilledTonalButton(
                            enabled = !savingAiProject && newAiProjectName.trim().isNotEmpty() && workspaceRepo != null,
                            onClick = {
                                val repo = workspaceRepo ?: return@FilledTonalButton
                                savingAiProject = true
                                aiProjectError = null
                                scope.launch {
                                    try {
                                        val created = repo.projects.createProject(
                                            title = newAiProjectName.trim(),
                                            folderPaths = listOf(folderPath),
                                        )
                                        pendingAiProjectFolder = null
                                        feedback.show("已创建项目「${created.title}」")
                                    } catch (error: Exception) {
                                        aiProjectError = error.message ?: "创建项目失败"
                                    } finally {
                                        savingAiProject = false
                                    }
                                }
                            },
                        ) { Text(if (savingAiProject) "创建中…" else "创建") }
                    }
                    aiProjectError?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (aiProjects.isNotEmpty()) {
                        androidx.compose.material3.HorizontalDivider(
                            thickness = KiyoriSurfaceTokens.outlineWidth,
                            color = mist.rowDivider,
                        )
                        Text("添加到已有项目", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        aiProjects.forEach { item ->
                            val alreadyIncluded = item.folders.any { it.path == folderPath }
                            androidx.compose.material3.Surface(
                                onClick = {
                                    if (alreadyIncluded || savingAiProject) return@Surface
                                    val repo = workspaceRepo ?: return@Surface
                                    savingAiProject = true
                                    aiProjectError = null
                                    scope.launch {
                                        try {
                                            val updatedPaths = item.folders.map { it.path } + folderPath
                                            repo.projects.updateProject(
                                                projectId = item.project.projectId,
                                                title = item.project.title,
                                                folderPaths = updatedPaths,
                                                description = item.project.description,
                                            )
                                            pendingAiProjectFolder = null
                                            feedback.show("已将目录添加到「${item.project.title}」")
                                        } catch (error: Exception) {
                                            aiProjectError = error.message ?: "添加目录失败"
                                        } finally {
                                            savingAiProject = false
                                        }
                                    }
                                },
                                enabled = !alreadyIncluded && !savingAiProject,
                                shape = KiyoriUiShapes.control,
                                color = mist.cardFill,
                                border = androidx.compose.foundation.BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                            ) {
                                androidx.compose.foundation.layout.Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                                ) {
                                    androidx.compose.material3.Icon(
                                        Icons.Rounded.Workspaces,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                                        Text(item.project.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        Text(
                                            if (alreadyIncluded) "已包含此目录" else "${item.folders.size} 个目录",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (alreadyIncluded) {
                                        androidx.compose.material3.Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExitWhileCopying) {
        KiyoriAlertDialog(
            onDismissRequest = { showExitWhileCopying = false },
            title = { Text("文件操作仍在进行") },
            text = { Text(if (viewModel.transferState.running) "可继续浏览，或等待当前项目完成后停止。完成前请保留文件管理器页面。" else "正在保存操作结果，请等待完成后再退出。") },
            confirmButton = { TextButton(onClick = { showExitWhileCopying = false }) { Text("继续浏览") } },
            dismissButton = { if (viewModel.transferState.running) TextButton(onClick = {
                viewModel.stopTransferAfterCurrent()
                showExitWhileCopying = false
                viewModel.showTransferDetails = true
            }) { Text("完成当前项后停止") } },
        )
    }
    if (!viewModel.imageViewerActive) FileManagerCopyConfirmation(viewModel.pendingCopy, viewModel::confirmPaste, viewModel::dismissPaste)
    if (!viewModel.imageViewerActive) FileManagerRenameDialog(viewModel.renameState, viewModel::updateRenameName, viewModel::confirmRename, viewModel::dismissRename)
    if (!viewModel.imageViewerActive) FileManagerTransferDetails(
        visible = viewModel.showTransferDetails && viewModel.copyConflict == null,
        state = viewModel.transferState,
        onDismiss = { viewModel.showTransferDetails = false },
        onStop = viewModel::stopTransferAfterCurrent,
        onOpenDestination = viewModel::openTransferDestination,
    )
    if (!viewModel.imageViewerActive) FileManagerCopyConflictDialog(
        conflict = viewModel.copyConflict,
        destination = viewModel.transferState.destination,
        onResolve = viewModel::resolveTransferConflict,
        move = viewModel.transferState.move,
        onStop = viewModel::stopTransferAfterCurrent,
    )
    if (showBookmarkDialog && pendingBookmarkUri != null) {
        KiyoriAlertDialog(
            onDismissRequest = {
                if (savingBookmark) return@KiyoriAlertDialog
                showBookmarkDialog = false
                pendingBookmarkUri = null
                bookmarkNameError = null
            },
            title = { Text("添加本地存储") },
            text = {
                androidx.compose.foundation.layout.Column {
                Text(storageBookmarkDisplayPath(pendingBookmarkUri.toString()), style = MaterialTheme.typography.bodySmall)
                KiyoriOutlinedTextField(
                    value = bookmarkName,
                    onValueChange = {
                        bookmarkName = it
                        bookmarkNameError = null
                    },
                    singleLine = true,
                    label = { Text("名称") },
                    isError = bookmarkNameError != null,
                    supportingText = { bookmarkNameError?.let { error -> Text(error) } },
                    enabled = !savingBookmark,
                )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !savingBookmark,
                    onClick = {
                        val uri = pendingBookmarkUri ?: return@TextButton
                        val name = bookmarkName.trim()
                        if (name.isEmpty()) {
                            bookmarkNameError = localizedResources.getString(R.string.repo_bookmark_name_empty)
                            return@TextButton
                        }
                        if (safBookmarks.any { bookmark ->
                                bookmark.uri != uri.toString() && bookmark.name.equals(name, ignoreCase = true)
                            }) {
                            bookmarkNameError = localizedResources.getString(R.string.repo_bookmark_name_exists)
                            return@TextButton
                        }
                        savingBookmark = true
                        scope.launch {
                            try {
                                apiPreferences.addSafBookmark(uri.toString(), name)
                                showBookmarkDialog = false
                                pendingBookmarkUri = null
                                bookmarkNameError = null
                            } catch (failure: Exception) { bookmarkNameError = "保存失败，请重试" }
                            finally { savingBookmark = false }
                        }
                    },
                ) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(enabled = !savingBookmark, onClick = {
                    showBookmarkDialog = false
                    pendingBookmarkUri = null
                    bookmarkNameError = null
                }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }

    if (showPathDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showPathDialog = false },
            title = { Text("跳转") },
            text = {
                KiyoriOutlinedTextField(
                    value = pathInput,
                    onValueChange = { pathInput = it },
                    singleLine = true,
                    label = { Text("路径") },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val path = pathInput.trim()
                        if (path.isNotEmpty()) viewModel.navigateToPath(path)
                        showPathDialog = false
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                androidx.compose.foundation.layout.Row {
                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                as? android.content.ClipboardManager
                            val clipText = clipboard?.primaryClip
                                ?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)
                                ?.coerceToText(context)
                                ?.toString()
                            if (!clipText.isNullOrBlank()) pathInput = clipText
                        },
                    ) { Text("粘贴") }
                    TextButton(onClick = { showPathDialog = false }) { Text("取消") }
                }
            },
        )
    }

    SearchDialog(
        showDialog = viewModel.showSearchDialog,
        searchQuery = viewModel.searchDialogQuery,
        onQueryChange = { viewModel.searchDialogQuery = it },
        form = viewModel.searchForm,
        onFormChange = { viewModel.searchForm = it },
        location = viewModel.searchDialogLocationLabel,
        onHistory = { showSearchHistory = true },
        paneLabel = viewModel.searchDialogPaneLabel,
        onSearch = { viewModel.showSearchDialog = false; viewModel.submitSearchDialog() },
        onDismiss = { viewModel.showSearchDialog = false },
    )
    SearchResultsDialog(
        showDialog = viewModel.showSearchResultsDialog,
        searchResults = viewModel.searchResults,
        previewLocalFiles = viewModel.searchHasLocalThumbnails,
        onNavigateToFileDirectory = viewModel::navigateToFileDirectory,
        onDismiss = viewModel::cancelSearch,
        isSearching = viewModel.isSearching,
        error = viewModel.searchError,
        summary = viewModel.searchSummary,
        limitations = viewModel.searchLimitations,
        onEditSearch = viewModel::editSearch,
        onRepeatSearch = viewModel::repeatSavedSearch,
    )
    FileManagerNewEntryDialog(
        showDialog = viewModel.showNewEntryDialog,
        entryName = viewModel.newEntryName,
        onEntryNameChange = { viewModel.newEntryName = it; viewModel.creationError = null },
        onCreateFile = { viewModel.createNewFile(viewModel.newEntryName) },
        onCreateFolder = { viewModel.createNewFolder(viewModel.newEntryName) },
        onDismiss = viewModel::dismissCreateEntry,
        isCreating = viewModel.isCreating,
        unknown = viewModel.creationUnknown,
        error = viewModel.creationError,
        location = viewModel.creationLocation,
    )
    if (showNetworkDialog) com.kiyori.feature.files.components.FileManagerNetworkDialog(
        editingNetwork, networkGroups, onDismiss = { showNetworkDialog = false },
    )
    if (showNetworkGroup) KiyoriAlertDialog(onDismissRequest = { showNetworkGroup = false }, title = { Text("添加网络分组") },
        text = { KiyoriOutlinedTextField(networkGroupName, { networkGroupName = it }, singleLine = true, label = { Text("分组名称") }) },
        confirmButton = { TextButton(enabled = networkGroupName.isNotBlank(), onClick = {
            scope.launch {
                try { apiPreferences.addFileNetworkGroup(networkGroupName); showNetworkGroup = false }
                catch (failure: Exception) { bookmarkError = "添加分组失败" }
            }
        }) { Text("添加") } }, dismissButton = { TextButton(onClick = { showNetworkGroup = false }) { Text("取消") } })
    if (showOpenWith) viewModel.contextMenuFile?.let { file ->
        FileOpenWithDialog(file.name, onDismiss = { showOpenWith = false }, onOpen = { kind ->
            viewModel.activatePane(viewModel.contextMenuPane)
            viewModel.openEntry(file, kind)
        })
    }
    browseState?.let { frozen ->
        if (browseKind == "filter") com.kiyori.feature.files.components.FileManagerFilterDrawer(
            browsePane, frozen, onDismiss = { browseKind = ""; browseState = null },
            onApply = { draft -> viewModel.applyDirectoryFilter(browsePane, FileManagerLocation(frozen.path, frozen.environment), draft) })
        if (browseKind == "sort") com.kiyori.feature.files.components.FileManagerSortDrawer(
            browsePane, frozen, onDismiss = { browseKind = ""; browseState = null },
            folderOverride = viewModel.hasFolderSort(FileManagerLocation(frozen.path, frozen.environment)),
            onReset = { viewModel.resetFolderSort(browsePane, FileManagerLocation(frozen.path, frozen.environment)) },
            onApply = { mode, descending, folderOnly -> viewModel.applySort(browsePane, mode, descending, folderOnly, FileManagerLocation(frozen.path, frozen.environment)) })
    }
    if (showSearchHistory) com.kiyori.feature.files.components.FileManagerSearchHistoryDrawer(
        viewModel.history.searches, viewModel.historyError, { showSearchHistory = false }, viewModel::openSearchRecord, viewModel::removeSearchRecord)
    taskPage?.let { recent -> com.kiyori.feature.files.components.FileManagerTaskDrawer(
        recent, viewModel.history.tasks, viewModel.transferState, viewModel.actionState, viewModel.isWriting,
        viewModel.copyConflict != null, viewModel.historyError, { taskPage = null },
        { viewModel.showTransferDetails = true }, viewModel::removeTaskRecord,
        { location -> viewModel.navigateToPath(location.path, location.environment) },
        onResetCorruptHistory = viewModel::archiveAndResetCorruptHistory) }
    if (showHiddenDrawer) com.kiyori.feature.files.components.FileManagerHiddenDrawer(viewModel) { showHiddenDrawer = false }
    if (showToolbox) FileManagerToolboxDrawer(viewModel, { showToolbox = false }, onOpenAiDialogue, onOpenBrowser,
        onHiddenFiles = { showHiddenDrawer = true }, onTasks = { taskPage = it }, onSwapPanes = {
            viewModel.saveScrollPosition(FileManagerPane.LEFT, FileManagerLocation(viewModel.leftPaneState.path, viewModel.leftPaneState.environment),
                FileManagerScrollPosition(leftListState.firstVisibleItemIndex, leftListState.firstVisibleItemScrollOffset))
            viewModel.saveScrollPosition(FileManagerPane.RIGHT, FileManagerLocation(viewModel.rightPaneState.path, viewModel.rightPaneState.environment),
                FileManagerScrollPosition(rightListState.firstVisibleItemIndex, rightListState.firstVisibleItemScrollOffset))
            viewModel.swapPanes()
        }, onRefresh = { viewModel.refreshPane() })
    val contextState = if (viewModel.contextMenuPane == FileManagerPane.LEFT) viewModel.leftPaneState else viewModel.rightPaneState
    val contextItems = viewModel.contextItems()
    val contextPath = viewModel.contextMenuFile?.let { it.recycledOriginalPath ?: fileManagerJoinPath(contextState.path, it.name) } ?: contextState.path
    FileContextMenu(
        showMenu = viewModel.showBottomActionMenu,
        onDismissRequest = { viewModel.showBottomActionMenu = false },
        contextMenuFile = viewModel.contextMenuFile,
        onExit = exitFileManager,
        onSettings = { if (viewModel.isWriting) showExitWhileCopying = true else onOpenSettings() },
        fullPath = contextPath,
        selectionCount = contextItems.size,
        sourceIsLeft = viewModel.contextMenuPane == FileManagerPane.LEFT,
        recycleBin = contextState.environment == "recycle",
        onRestore = { viewModel.beginContextAction(FileManagerActionKind.RESTORE) },
        canSelect = !contextState.isLoading && contextState.error == null && contextState.files.any { it.name != ".." },
        allArchives = contextItems.isNotEmpty() && contextItems.all { com.kiyori.feature.files.models.fileManagerCategoryCanExtract(it) },
        onClearSelection = { viewModel.activatePane(viewModel.contextMenuPane); viewModel.clearActiveSelection() },
        onSelectAll = { viewModel.activatePane(viewModel.contextMenuPane); viewModel.selectAll() },
        onPaste = { viewModel.activatePane(viewModel.contextMenuPane); viewModel.requestPaste() },
        canPaste = viewModel.clipboardFiles.isNotEmpty() && !viewModel.isWriting && fileManagerSupportsManagedFiles(contextState.environment) &&
            fileManagerSupportsManagedFiles(viewModel.clipboardSourceEnvironment) && !contextState.isLoading && contextState.error == null,
        environmentLabel = contextState.environment ?: "手机",
        onCopy = { viewModel.beginContextTransfer(false) },
        onMove = { viewModel.beginContextTransfer(true) },
        onDelete = { viewModel.beginContextAction(if (contextState.environment == "recycle") FileManagerActionKind.PURGE else FileManagerActionKind.DELETE) },
        onTools = { showToolbox = true },
        onZip = { viewModel.beginContextAction(FileManagerActionKind.ZIP) },
        onProperties = { viewModel.beginContextAction(FileManagerActionKind.PROPERTIES) },
        onShare = viewModel::shareContextItem,
        localActions = fileManagerSupportsManagedFiles(contextState.environment),
        archiveBrowsing = contextState.archive != null,
        archiveExtractEnabled = !contextState.isLoading && contextState.error == null,
        allSelected = fileManagerAllSelected(contextState.files, viewModel.selectionForPane(viewModel.contextMenuPane)),
        onExtract = {
            if (contextState.archive != null) { viewModel.activatePane(viewModel.contextMenuPane); viewModel.extractBrowsingArchive() }
            else viewModel.beginContextAction(FileManagerActionKind.EXTRACT)
        },
        onInvertSelection = { viewModel.activatePane(viewModel.contextMenuPane); viewModel.invertSelection() },
        onWorkspace = {
            viewModel.contextMenuFile?.takeIf { it.isDirectory }?.let { file ->
                newAiProjectName = file.name
                aiProjectError = null
                pendingAiProjectFolder = contextPath to WorkspaceEnvironment.normalize(contextState.environment)
            }
        },
        onBookmark = {
            viewModel.contextMenuFile?.let { file ->
                pendingFileBookmark = ApiPreferences.FileBookmark(file.name, contextPath, contextState.environment, file.isDirectory)
                fileBookmarkName = file.name
            }
        },
        onRename = viewModel::beginRenameContextItem,
        writing = viewModel.isWriting,
        onOpen = { showOpenWith = true },
        onSelect = {
            viewModel.activatePane(viewModel.contextMenuPane)
            viewModel.contextMenuFile?.let { viewModel.addSingleSelection(it) }
            viewModel.showBottomActionMenu = false
        },
    )

    if (showSmartSelectionDrawer) {
        FileManagerSmartSelectionDrawer(
            pane = viewModel.activePane,
            files = viewModel.files,
            currentSelection = viewModel.selectedFiles,
            onDismiss = { showSmartSelectionDrawer = false },
            onApply = { selected ->
                viewModel.applySelection(selected)
                feedback.show(if (selected.isEmpty()) "已清空选择" else "已选择 ${selected.size} 项")
            },
        )
    }

    fun requestProjectFolderShortcut(title: String, folder: FileManagerAiProjectFolderItem) {
        try {
            requestFileManagerShortcut(
                context,
                FileManagerStorageEntry(
                    title = title,
                    path = folder.path,
                    environment = folder.environment,
                    category = "项目",
                ),
            )
            feedback.show("已请求创建，请在桌面提示中确认")
        } catch (failure: Exception) {
            AppLogger.e(FILE_MANAGER_TAG, "创建项目目录快捷方式失败", failure)
            bookmarkError = failure.message ?: "创建快捷方式失败"
        }
    }

    managedProject?.let { project ->
        FileManagerProjectMenu(
            project = project,
            onDismiss = { managedProject = null },
        ) { action ->
            managedProject = null
            when (action) {
                "置顶项目", "取消置顶" -> scope.launch {
                    apiPreferences.toggleProjectPinned(project.projectId)
                    feedback.show(if (project.pinned) "已取消置顶「${project.title}」" else "已置顶「${project.title}」")
                }
                "排序" -> sortingProjects = true
                "管理绑定目录" -> managingFoldersProjectId = project.projectId
                "重命名" -> {
                    renameProjectDraft = project.title
                    renamingProject = project
                }
                "创建快捷方式" -> {
                    if (project.folders.size == 1) {
                        requestProjectFolderShortcut(project.title, project.folders.first())
                    } else if (project.folders.size > 1) {
                        shortcutPickingProject = project
                    }
                }
                "删除项目" -> deletingProject = project
            }
        }
    }

    managedProjectFolder?.let { (project, folder) ->
        FileManagerProjectFolderMenu(
            project = project,
            folder = folder,
            onDismiss = { managedProjectFolder = null },
        ) { action ->
            managedProjectFolder = null
            val rawProject = aiProjects.firstOrNull { it.project.projectId == project.projectId }
            when (action) {
                "设为主目录" -> {
                    val repo = workspaceRepo ?: return@FileManagerProjectFolderMenu
                    if (rawProject != null) {
                        val reordered = listOf(folder.path) + rawProject.folders.map { it.path }.filterNot { it == folder.path }
                        scope.launch {
                            projectActionBusy = true
                            try {
                                repo.projects.updateProject(
                                    projectId = rawProject.project.projectId,
                                    title = rawProject.project.title,
                                    folderPaths = reordered,
                                    description = rawProject.project.description,
                                )
                                feedback.show("已将目录设为「${project.title}」主目录")
                            } catch (e: Exception) {
                                bookmarkError = e.message ?: "更新主目录失败"
                            } finally {
                                projectActionBusy = false
                            }
                        }
                    }
                }
                "在另一栏打开" -> {
                    val otherPane = if (viewModel.activePane == FileManagerPane.LEFT) FileManagerPane.RIGHT else FileManagerPane.LEFT
                    scope.launch { storageDrawerOpen = false }
                    viewModel.activatePane(otherPane)
                    viewModel.navigateToPath(folder.path, folder.environment)
                }
                "复制路径" -> {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("项目路径", folder.path))
                    feedback.show("已复制路径")
                }
                "创建快捷方式" -> {
                    val shortName = folder.path.trimEnd('/').substringAfterLast('/').ifBlank { project.title }
                    requestProjectFolderShortcut("${project.title} · $shortName", folder)
                }
                "从项目移除" -> {
                    val repo = workspaceRepo ?: return@FileManagerProjectFolderMenu
                    if (rawProject != null && rawProject.folders.size > 1) {
                        val remaining = rawProject.folders.map { it.path }.filterNot { it == folder.path }
                        scope.launch {
                            projectActionBusy = true
                            try {
                                repo.projects.updateProject(
                                    projectId = rawProject.project.projectId,
                                    title = rawProject.project.title,
                                    folderPaths = remaining,
                                    description = rawProject.project.description,
                                )
                                feedback.show("已从「${project.title}」移除该目录")
                            } catch (e: Exception) {
                                bookmarkError = e.message ?: "移除目录失败"
                            } finally {
                                projectActionBusy = false
                            }
                        }
                    }
                }
            }
        }
    }

    if (sortingProjects && aiProjectDrawerEntries.isNotEmpty()) {
        FileManagerProjectSortDialog(
            projects = aiProjectDrawerEntries,
            onDismiss = { sortingProjects = false },
            onSave = { orderedIds ->
                sortingProjects = false
                scope.launch {
                    apiPreferences.saveProjectOrder(orderedIds)
                    feedback.show("项目顺序已保存")
                }
            },
        )
    }

    managingFoldersProjectId?.let { targetId ->
        val entry = aiProjectDrawerEntries.firstOrNull { it.projectId == targetId }
        val rawProject = aiProjects.firstOrNull { it.project.projectId == targetId }
        if (entry == null || rawProject == null) {
            managingFoldersProjectId = null
        } else {
            val currentLoc = viewModel.currentPath
            val canAddCurrent = currentLoc.startsWith("/") &&
                !viewModel.isBrowsingArchive &&
                viewModel.currentEnvironment != "recycle" &&
                viewModel.currentEnvironment?.startsWith("network:") != true
            FileManagerProjectFoldersDialog(
                project = entry,
                currentPath = currentLoc,
                canAddCurrentPath = canAddCurrent,
                busy = projectActionBusy,
                onDismiss = { managingFoldersProjectId = null },
                onSetPrimary = { path ->
                    val repo = workspaceRepo ?: return@FileManagerProjectFoldersDialog
                    val reordered = listOf(path) + rawProject.folders.map { it.path }.filterNot { it == path }
                    scope.launch {
                        projectActionBusy = true
                        try {
                            repo.projects.updateProject(
                                projectId = rawProject.project.projectId,
                                title = rawProject.project.title,
                                folderPaths = reordered,
                                description = rawProject.project.description,
                            )
                            feedback.show("已更新主目录")
                        } catch (e: Exception) {
                            bookmarkError = e.message ?: "更新主目录失败"
                        } finally {
                            projectActionBusy = false
                        }
                    }
                },
                onRemoveFolder = { path ->
                    val repo = workspaceRepo ?: return@FileManagerProjectFoldersDialog
                    val remaining = rawProject.folders.map { it.path }.filterNot { it == path }
                    if (remaining.isEmpty()) return@FileManagerProjectFoldersDialog
                    scope.launch {
                        projectActionBusy = true
                        try {
                            repo.projects.updateProject(
                                projectId = rawProject.project.projectId,
                                title = rawProject.project.title,
                                folderPaths = remaining,
                                description = rawProject.project.description,
                            )
                            feedback.show("已移除目录")
                        } catch (e: Exception) {
                            bookmarkError = e.message ?: "移除目录失败"
                        } finally {
                            projectActionBusy = false
                        }
                    }
                },
                onAddCurrentPath = {
                    val repo = workspaceRepo ?: return@FileManagerProjectFoldersDialog
                    val updated = rawProject.folders.map { it.path } + currentLoc
                    scope.launch {
                        projectActionBusy = true
                        try {
                            repo.projects.updateProject(
                                projectId = rawProject.project.projectId,
                                title = rawProject.project.title,
                                folderPaths = updated,
                                description = rawProject.project.description,
                            )
                            feedback.show("已将当前目录加入「${entry.title}」")
                        } catch (e: Exception) {
                            bookmarkError = e.message ?: "添加目录失败"
                        } finally {
                            projectActionBusy = false
                        }
                    }
                },
            )
        }
    }

    renamingProject?.let { project ->
        val rawProject = aiProjects.firstOrNull { it.project.projectId == project.projectId }
        KiyoriAlertDialog(
            onDismissRequest = { if (!projectActionBusy) renamingProject = null },
            title = { Text("重命名项目") },
            text = {
                KiyoriOutlinedTextField(
                    value = renameProjectDraft,
                    onValueChange = { renameProjectDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !projectActionBusy,
                    label = { Text("项目名称") },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !projectActionBusy && renameProjectDraft.trim().isNotEmpty() && rawProject != null && workspaceRepo != null,
                    onClick = {
                        val repo = workspaceRepo ?: return@TextButton
                        val target = rawProject ?: return@TextButton
                        val trimmed = renameProjectDraft.trim()
                        scope.launch {
                            projectActionBusy = true
                            try {
                                repo.projects.updateProject(
                                    projectId = target.project.projectId,
                                    title = trimmed,
                                    folderPaths = target.folders.map { it.path },
                                    description = target.project.description,
                                )
                                renamingProject = null
                                feedback.show("已重命名为「$trimmed」")
                            } catch (e: Exception) {
                                bookmarkError = e.message ?: "重命名项目失败"
                            } finally {
                                projectActionBusy = false
                            }
                        }
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(enabled = !projectActionBusy, onClick = { renamingProject = null }) { Text("取消") }
            },
        )
    }

    shortcutPickingProject?.let { project ->
        KiyoriAlertDialog(
            onDismissRequest = { shortcutPickingProject = null },
            title = { Text("选择快捷方式目录 · ${project.title}") },
            text = {
                androidx.compose.foundation.layout.Column(
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                ) {
                    project.folders.forEach { folder ->
                        val shortName = folder.path.trimEnd('/').substringAfterLast('/').ifBlank { folder.path }
                        androidx.compose.material3.Surface(
                            onClick = {
                                shortcutPickingProject = null
                                requestProjectFolderShortcut("${project.title} · $shortName", folder)
                            },
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            androidx.compose.foundation.layout.Column(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = if (folder.isPrimary) "$shortName（主目录）" else shortName,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = folder.path,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { shortcutPickingProject = null }) { Text("取消") } },
        )
    }

    deletingProject?.let { project ->
        KiyoriAlertDialog(
            onDismissRequest = { if (!projectActionBusy) deletingProject = null },
            title = { Text("删除项目「${project.title}」？") },
            text = { Text("仅删除项目记录并解除对话关联，绝不删除磁盘上的任何文件夹或文件。") },
            confirmButton = {
                TextButton(
                    enabled = !projectActionBusy && workspaceRepo != null,
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        val repo = workspaceRepo ?: return@TextButton
                        scope.launch {
                            projectActionBusy = true
                            try {
                                repo.projects.deleteProject(project.projectId, deleteChats = false)
                                deletingProject = null
                                feedback.show("已删除项目「${project.title}」")
                            } catch (e: Exception) {
                                bookmarkError = e.message ?: "删除项目失败"
                            } finally {
                                projectActionBusy = false
                            }
                        }
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(enabled = !projectActionBusy, onClick = { deletingProject = null }) { Text("取消") }
            },
        )
    }
}

private fun storageBookmarkDisplayPath(rawUri: String): String {
    val uri = rawUri.toUri()
    if (uri.authority != "com.android.externalstorage.documents") return rawUri
    val document = runCatching { android.provider.DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return rawUri
    val volume = document.substringBefore(':')
    val relative = document.substringAfter(':', "")
    val root = if (volume == "primary") Environment.getExternalStorageDirectory().absolutePath else "/storage/$volume"
    return if (relative.isEmpty()) root else "$root/$relative"
}

@Composable
internal fun rememberFileManagerViewModel(context: Context): FileManagerViewModel {
    val store = remember { FileManagerSessionStore.acquire() }
    val applicationContext = context.applicationContext
    val viewModel = remember(store, applicationContext) {
        ViewModelProvider(
            store,
            viewModelFactory { initializer { FileManagerViewModel(applicationContext, loadDirectoriesOnStart = false, settingsStore = com.ai.assistance.operit.data.preferences.FileManagerPreferences.getInstance(applicationContext),
                historyStore = com.kiyori.feature.files.viewmodel.FileManagerHistoryStore.getInstance(applicationContext)) } },
        )[FileManagerViewModel::class.java]
    }
    // 阅读文件窗口与 Shell 可以同时留在返回栈，关闭一个界面不能取消另一个界面的任务。
    DisposableEffect(store) {
        onDispose { FileManagerSessionStore.release(store) }
    }
    return viewModel
}

@Composable
private fun FileManagerPaneScrollEffect(
    viewModel: FileManagerViewModel,
    pane: FileManagerPane,
    listState: LazyListState,
) {
    val state = if (pane == FileManagerPane.LEFT) viewModel.leftPaneState else viewModel.rightPaneState
    val location = FileManagerLocation(state.path, state.environment)
    val latestState by androidx.compose.runtime.rememberUpdatedState(state)
    LaunchedEffect(viewModel, pane, location, listState, state.isLoading, state.error, state.scrollKey, state.presentationVersion) {
        if (state.isLoading || state.error != null) return@LaunchedEffect
        // effect 随成功状态提交后运行，并等待新列表布局，不能对加载占位项恢复后立即保存。
        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it == latestState.files.size }
        val position = viewModel.scrollPosition(pane, location, state.scrollKey)
        listState.scrollToItem(position.index.coerceAtMost((state.files.size - 1).coerceAtLeast(0)), position.offset)
        snapshotFlow {
            FileManagerScrollPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }.collect { current ->
            viewModel.saveScrollPosition(pane, location, current, state.scrollKey, state.presentationVersion)
        }
    }
}

@Composable
private fun rememberStorageLabel(viewModel: FileManagerViewModel): String {
    val lifecycleOwner = LocalLifecycleOwner.current
    val source = viewModel.activePaneState.archive?.outputLocation
    val path = source?.path ?: viewModel.currentPath
    val environment = if (source != null) source.environment else viewModel.currentEnvironment
    val label by produceState("", viewModel, lifecycleOwner, path, environment) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = when {
                    environment.isNullOrBlank() || environment == "android" ->
                        withContext(Dispatchers.IO) { readStorageLabel(path) }
                    environment.equals("sandbox:codex", ignoreCase = true) -> "位置: Codex 沙箱"
                    environment.equals("sandbox:antigravity", ignoreCase = true) -> "位置: Antigravity 沙箱"
                    else -> "储存: 未提供"
                }
                kotlinx.coroutines.delay(3_000)
            }
        }
    }
    return label
}

private fun readStorageLabel(path: String): String = try {
    val storage = StatFs(path)
    val usedBytes = (storage.totalBytes - storage.availableBytes).coerceAtLeast(0L)
    "储存: ${compactStorageSize(usedBytes)}/${compactStorageSize(storage.totalBytes)}"
} catch (_: IllegalArgumentException) {
    "储存: 不可用"
} catch (_: SecurityException) {
    "储存: 无权限"
}

private fun compactStorageSize(bytes: Long): String {
    val units = arrayOf("B", "K", "M", "G", "T")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return if (unitIndex == 0) {
        "${value.toLong()}B"
    } else {
        String.format(java.util.Locale.US, "%.2f%s", value, units[unitIndex])
    }
}
