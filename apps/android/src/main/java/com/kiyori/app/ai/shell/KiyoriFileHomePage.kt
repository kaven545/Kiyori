package com.kiyori.app.ai.shell

import android.os.Environment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.preferences.*
import com.ai.assistance.operit.data.preferences.FileManagerHomeShortcut
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.data.preferences.homeItemColor
import com.ai.assistance.operit.data.preferences.homeLayout
import com.ai.assistance.operit.data.preferences.withHomeItemColor
import com.ai.assistance.operit.data.preferences.withHomeLayout
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.ProjectWithFolders
import com.kiyori.data.preferences.*
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.storage.WorkspaceEnvironment
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriTopBarIconPrimary
import com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop
import com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass
import com.kiyori.design.theme.resolveSettingsHomeIconColors
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kiyori.feature.files.FileManagerScreen
import com.kiyori.feature.files.models.FileManagerShortcutScope
import com.kiyori.feature.files.models.fileManagerShortcutCount
import com.kiyori.feature.files.models.fileManagerShortcutRoots
import com.kiyori.feature.files.prepareFileManagerWorkspace
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.kiyoriIconColors
import com.kiyori.ui.components.settings.KIYORI_SETTINGS_HEADER_COLLAPSE_DISTANCE_DP
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsHeader
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsNavigationIcon
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderCollapseProgress
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderFrame
import kotlinx.coroutines.*

internal data class KiyoriFileHomeEntry(val id: String, val title: String, val detail: String,
    val icon: ImageVector, val tone: KiyoriSemanticTone, val shortcut: FileManagerHomeShortcut? = null)

internal fun defaultFileHomeShortcuts(root: String) = listOf(
    FileManagerHomeShortcut("downloads", "下载", "$root/Download"),
    FileManagerHomeShortcut("camera", "相机", "$root/DCIM/Camera"),
    FileManagerHomeShortcut("screenshots", "截屏", "$root/Pictures/Screenshots"),
    FileManagerHomeShortcut("documents", "文档目录", "$root/Documents"),
)

@Composable
internal fun KiyoriFileManagementPage(
    onOpenFileManagerLocation: (String, String?) -> Unit,
    onOpenCategory: (FileManagerCategory) -> Unit,
    categoryCounts: Map<FileManagerCategory, Int>,
    manager: FileManagerViewModel?, page: String?, onPage: (String?) -> Unit, active: Boolean,
    onOpenSettings: () -> Unit, modifier: Modifier = Modifier,
    onOpenBrowserUrl: (String) -> Unit,
    onOpenAiDialogue: () -> Unit,
    onOpenBrowser: () -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val settings by preferences.state.collectAsState()
    // 来源保持的设置覆盖在首页上方；Activity 不会重新 RESUME，必须显式核对隐藏策略。
    // ensureLoaded 自身去重，布局开关和排序不会触发额外整盘扫描。
    LaunchedEffect(active, manager, settings.showHiddenFiles, settings.showSystemHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
        if (active) manager?.categoryCatalog?.ensureLoaded(
            com.kiyori.feature.files.models.fileManagerCategoryAccessKey(context))
    }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf(false) }
    var configureApplication by remember { mutableStateOf<FileManagerHomeShortcut?>(null) }
    var editingShortcut by remember { mutableStateOf<FileManagerHomeShortcut?>(null) }
    var removingShortcut by remember { mutableStateOf<FileManagerHomeShortcut?>(null) }
    var menuTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var colorTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var capacityRefresh by remember { mutableIntStateOf(0) }
    val root = remember { Environment.getExternalStorageDirectory().absolutePath }
    val capacity = rememberDeviceStorageCapacity(root, capacityRefresh,
        active && (page == null || page == "storage"), manager?.isWriting == true)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val recycleLabel by produceState("统计中…", manager, lifecycle, active && page == null, manager?.isWriting) {
        if (manager == null || !active || page != null || manager.isWriting) return@produceState
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = "统计中…"
            value = try { manager.readRecycleSummary().label }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    com.kiyori.platform.util.AppLogger.e("KiyoriFileHome", "无法统计回收站", failure)
                    "统计暂不可用"
                }
            awaitCancellation()
        }
    }
    val workspaceRepo = remember(context) {
        runCatching { ConversationWorkspaceRepository(AppDatabase.getDatabase(context)) }.getOrNull()
    }
    val apiPreferences = remember(context) { ApiPreferences.getInstance(context) }
    val savedProjectOrder by remember(apiPreferences) {
        apiPreferences.projectOrderFlow
    }.collectAsState(initial = emptyList())
    val pinnedProjectIds by remember(apiPreferences) {
        apiPreferences.pinnedProjectIdsFlow
    }.collectAsState(initial = emptySet())
    val rawAiProjects by remember(workspaceRepo) {
        workspaceRepo?.projects?.observeProjectsWithFolders() ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val aiProjects = remember(rawAiProjects, savedProjectOrder, pinnedProjectIds) {
        if (rawAiProjects.size <= 1) rawAiProjects
        else {
            val orderIdx = savedProjectOrder.withIndex().associate { (i, id) -> id to i }
            val fallbackIdx = rawAiProjects.withIndex().associate { (i, p) -> p.project.projectId to i }
            rawAiProjects.sortedWith(
                compareByDescending<ProjectWithFolders> { it.project.projectId in pinnedProjectIds }
                    .thenBy { orderIdx[it.project.projectId] ?: Int.MAX_VALUE }
                    .thenBy { fallbackIdx[it.project.projectId] ?: Int.MAX_VALUE }
            )
        }
    }
    var pickingProjectFolders by remember { mutableStateOf<ProjectWithFolders?>(null) }
    val unifiedDefaultRoots = remember(context, settings.defaultWorkspacePath, settings.linuxWorkspacePath) {
        runCatching { KiyoriArtifactStoragePolicy.roots(context) }.getOrNull()
    }
    val workspace = kiyoriDefaultWorkspacePath(
        settings.defaultWorkspacePath.ifBlank { unifiedDefaultRoots?.android.orEmpty() },
        "$root/Download/Kiyori/workspace",
    )
    val effectiveLinuxWorkspace = settings.linuxWorkspacePath.ifBlank { unifiedDefaultRoots?.linux ?: "/workspace" }
    val storage = remember(root, workspace, effectiveLinuxWorkspace) {
        kiyoriFileStorageRowItems(root, workspace, effectiveLinuxWorkspace)
    }
    // 旧首页和侧栏共享开关；首次迁移保留已隐藏项目，之后首页布局由同一偏好库的独立分组配置持有。
    val homeSettings = settings.withMigratedFileHomeStorage(storage)
    LaunchedEffect(preferences) { preferences.update { it.withMigratedFileHomeStorage(storage) } }
    val shortcuts = remember(root, settings.homeShortcuts) { defaultFileHomeShortcuts(root) + settings.homeShortcuts }
    val types = kiyoriFileCategoryItems(categoryCounts).map {
        KiyoriFileHomeEntry(it.category!!.name, it.title,
            when { manager?.categoryCatalog?.loading == true -> "统计中"
                manager?.categoryCatalog?.loaded != true -> "待统计"
                else -> it.count }, it.icon, it.tone)
    }
    val snapshot = manager?.categoryCatalog?.allIndex
    val shortcutCounts = remember(shortcuts, snapshot?.let { com.kiyori.platform.util.ReferentialKey(it) }) {
        shortcuts.associate { entry -> entry.id to if (snapshot == null || entry.application && entry.directories.isEmpty()) null
            else runCatching { fileManagerShortcutCount(snapshot, if (entry.application) entry.directories else listOf(entry.target)) }.getOrNull() }
    }
    val quick = shortcuts.map { entry -> KiyoriFileHomeEntry(entry.id, entry.title,
        when {
            entry.application && entry.directories.isEmpty() -> "待设置目录"
            manager?.categoryCatalog?.loading == true -> "统计中"
            manager?.categoryCatalog?.error != null -> "统计失败"
            manager?.categoryCatalog?.loaded != true -> "待统计"
            shortcutCounts[entry.id] == null -> "路径待检查"
            else -> "${shortcutCounts[entry.id]}项"
        }, when (entry.id) {
            "downloads" -> Icons.Outlined.Download
            "camera" -> Icons.Outlined.PhotoCamera
            "screenshots" -> Icons.Outlined.Screenshot
            "documents" -> Icons.Outlined.Description
            else -> if (entry.application) Icons.Outlined.Apps else Icons.Outlined.Folder
        }, if (entry.application) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.ORANGE, entry) }
    val locations = storage.map { KiyoriFileHomeEntry(it.kind.name, it.title,
        when (it.kind) {
            KiyoriFileStorageKind.INTERNAL -> capacity.compactLabel()
            KiyoriFileStorageKind.RECYCLE_BIN -> recycleLabel
            else -> ""
        }, kiyoriFileStorageIcon(it.kind), kiyoriFileStorageTone(it.kind)) }
    val aiProjectSummaries by produceState<Map<String, String>>(
        initialValue = emptyMap(),
        aiProjects,
        settings.showHiddenFiles,
        lifecycle,
        active && (page == null || page == "ai_projects"),
        manager?.isWriting,
    ) {
        if (!active || (page != null && page != "ai_projects") || manager?.isWriting == true) return@produceState
        if (aiProjects.isEmpty()) {
            value = emptyMap()
            return@produceState
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = withContext(Dispatchers.IO) {
                aiProjects.associate { project ->
                    project.project.projectId to summarizeAiProjectTopLevelEntries(
                        folderPaths = project.folders.map { it.path },
                        includeHidden = settings.showHiddenFiles,
                    )
                }
            }
            awaitCancellation()
        }
    }
    val aiProjectEntries = remember(aiProjects, aiProjectSummaries) {
        val projectTones = listOf(
            KiyoriSemanticTone.BLUE,
            KiyoriSemanticTone.PURPLE,
            KiyoriSemanticTone.CYAN,
            KiyoriSemanticTone.ORANGE,
            KiyoriSemanticTone.PINK,
            KiyoriSemanticTone.GREEN,
        )
        aiProjects.map { project ->
            val primaryFolder = project.folders.firstOrNull()?.path.orEmpty()
            val isLinux = primaryFolder.isNotEmpty() &&
                WorkspaceEnvironment.isLinux(WorkspaceEnvironment.inferForPath(primaryFolder))
            val detail = aiProjectSummaries[project.project.projectId] ?: when {
                project.folders.isEmpty() -> "未配置目录"
                else -> "统计中…"
            }
            val toneIndex = (project.project.projectId.hashCode() and Int.MAX_VALUE) % projectTones.size
            KiyoriFileHomeEntry(
                id = project.project.projectId,
                title = project.project.title,
                detail = detail,
                icon = if (isLinux) Icons.Outlined.Terminal else Icons.Outlined.FolderSpecial,
                tone = projectTones[toneIndex],
            )
        }
    }
    fun openAiProject(projectId: String) {
        if (opening) return
        val project = aiProjects.firstOrNull { it.project.projectId == projectId } ?: return
        val folders = project.folders
        if (folders.size == 1) {
            val target = folders.first().path
            onOpenFileManagerLocation(
                target,
                WorkspaceEnvironment.inferForPath(target),
            )
        } else if (folders.size > 1) {
            pickingProjectFolders = project
        }
    }
    fun openQuick(entry: FileManagerHomeShortcut) {
        if (opening) return
        opening = true
        scope.launch {
            try {
                if (entry.application && entry.directories.isEmpty()) {
                    configureApplication = entry
                } else {
                    val paths = withContext(Dispatchers.IO) {
                        validateFileShortcutDirectories(root, if (entry.application) entry.directories else listOf(entry.target))
                    }
                    checkNotNull(manager) { "文件索引尚未就绪，请稍后重试" }
                    manager.categoryCatalog.enterShortcut(FileManagerShortcutScope(entry.id, entry.title, fileManagerShortcutRoots(root, paths)))
                    onPage("${if (page == "quick") "quick-files:" else "files:"}${entry.id}")
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) { error = failure.message ?: "无法打开快捷入口"
            } finally { opening = false }
        }
    }
    fun openLocation(id: String) {
        if (opening) return
        val item = storage.firstOrNull { it.kind.name == id } ?: return
        opening = true
        scope.launch {
            try {
                if (item.isWorkspace) prepareFileManagerWorkspace(context, item.path, item.environment)
                onOpenFileManagerLocation(item.path, item.environment)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) { error = failure.message ?: "无法打开位置"
            } finally { opening = false }
        }
    }
    fun resolveGroupEntries(group: String): List<KiyoriFileHomeEntry> = when (group) {
        "types" -> types
        "quick" -> quick
        "ai_projects" -> aiProjectEntries
        else -> locations
    }
    fun resolveGroupTitle(group: String): String = when (group) {
        "types" -> "文件类型"
        "quick" -> "快捷访问"
        "ai_projects" -> "AI 项目"
        else -> "存储位置"
    }
    fun resolveGroupSettings(group: String): FileManagerSettings =
        if (group == "storage") homeSettings else settings
    fun openEntry(group: String, entry: KiyoriFileHomeEntry) {
        when (group) {
            "types" -> onOpenCategory(FileManagerCategory.valueOf(entry.id))
            "quick" -> entry.shortcut?.let(::openQuick)
            "ai_projects" -> openAiProject(entry.id)
            else -> openLocation(entry.id)
        }
    }
    KiyoriSettingsTheme {
        val mistColors = kiyoriMistBackdropColors()
        val managing = page in setOf("types", "quick", "storage", "ai_projects")
        val browsingShortcut = page?.startsWith("files:") == true || page?.startsWith("quick-files:") == true
        val statusBarHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
            WindowInsets.statusBars.getTop(this).toDp()
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .then(
                    if (page == "search") Modifier.background(MaterialTheme.colorScheme.surface)
                    else Modifier.kiyoriMistBackdrop(mistColors),
                ),
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            // 管理页自行绘制顶部安全区，避免外层先留出灰色状态栏；首页与搜索保留原 inset 契约。
            Column(Modifier.fillMaxSize().windowInsetsPadding(if (page == "search" || browsingShortcut) WindowInsets(0, 0, 0, 0) else if (managing)
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
                else WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
                if (browsingShortcut) {
                    val entry = shortcuts.firstOrNull { it.id == page.substringAfter(':') }
                    val paths = entry?.let { if (it.application) it.directories else listOf(it.target) }.orEmpty()
                    val shortcutScope = remember(entry, root) {
                        runCatching { entry?.let { FileManagerShortcutScope(it.id, it.title, fileManagerShortcutRoots(root, paths)) } }.getOrNull()
                    }
                    if (shortcutScope != null && manager != null && active) FileManagerScreen(
                        onBack = { onPage(if (page.startsWith("quick-files:")) "quick" else null) },
                        onOpenSettings = onOpenSettings, sessionViewModel = manager, shortcutStart = shortcutScope,
                        onOpenAiDialogue = onOpenAiDialogue, onOpenBrowser = onOpenBrowser, onOpenBrowserUrl = onOpenBrowserUrl)
                    else if (shortcutScope == null || manager == null) {
                        // 失效入口仍沿用文件页的表面与安全区，避免错误状态露出灰色系统栏。
                        com.kiyori.ui.components.KiyoriStatusBarSurface()
                        KiyoriCollapsingSettingsHeader(
                            title = "快捷访问", onBack = { onPage("quick") },
                            navigationIcon = KiyoriSettingsNavigationIcon.BACK,
                            headerAction = null, headerActionWidth = 0.dp, statusBarHeight = 0.dp,
                            frame = calculateKiyoriSettingsHeaderFrame(1f))
                        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(16.dp)) {
                            Text("快捷入口已移除或尚未设置保存目录")
                            TextButton({ onPage("quick") }) { Text("返回快捷访问") }
                        }
                    }
                } else when (page) {
                    "search" -> if (manager != null) KiyoriFileSearchPage(manager, active, { onPage(null) },
                        onOpenSettings, onOpenFileManagerLocation, onOpenBrowserUrl, onOpenAiDialogue, onOpenBrowser)
                    "types", "quick", "storage", "ai_projects" -> {
                        val entries = when (page) {
                            "types" -> types
                            "quick" -> quick
                            "ai_projects" -> aiProjectEntries
                            else -> locations
                        }
                        key(page) { KiyoriFileHomeManager(page, entries, preferences, homeSettings, { onPage(null) },
                            onOpen = { entry -> when (page) {
                                "types" -> onOpenCategory(FileManagerCategory.valueOf(entry.id))
                                "quick" -> entry.shortcut?.let(::openQuick)
                                "ai_projects" -> openAiProject(entry.id)
                                else -> openLocation(entry.id)
                            } }, storageExtras = {
                                KiyoriFileStorageCapacityCard(capacity) { capacityRefresh++ }
                            }) }
                    }
                    else -> {
                        val homeListState = rememberLazyListState()
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        val collapseDistancePx = with(density) {
                            KIYORI_SETTINGS_HEADER_COLLAPSE_DISTANCE_DP.dp.toPx()
                        }.coerceAtLeast(1f)
                        val headerCollapseProgress by remember(homeListState, collapseDistancePx) {
                            derivedStateOf {
                                calculateKiyoriSettingsHeaderCollapseProgress(
                                    firstVisibleItemIndex = homeListState.firstVisibleItemIndex,
                                    firstVisibleItemScrollOffset = homeListState.firstVisibleItemScrollOffset,
                                    collapseDistancePx = collapseDistancePx,
                                )
                            }
                        }
                        val headerVeilAlpha by remember(homeListState, density) {
                            derivedStateOf {
                                val veilPx = with(density) { 24.dp.toPx() }.coerceAtLeast(1f)
                                if (homeListState.firstVisibleItemIndex > 0) 1f
                                else (homeListState.firstVisibleItemScrollOffset / veilPx).coerceIn(0f, 1f)
                            }
                        }
                        val expandedHeaderHeight = statusBarHeight + calculateKiyoriSettingsHeaderFrame(0f).contentHeightDp.dp
                        val shouldCaptureHomeGlass = rememberShouldRenderRealtimeLiquidGlass()
                        val fileHomeBackdrop = if (shouldCaptureHomeGlass) rememberKiyoriSolidLayerBackdrop() else null
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(if (fileHomeBackdrop != null) Modifier.layerBackdrop(fileHomeBackdrop) else Modifier)
                                    .background(MaterialTheme.colorScheme.background)
                                    .kiyoriMistBackdrop(mistColors),
                            ) {
                                LazyColumn(
                                    state = homeListState,
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = expandedHeaderHeight + 4.dp,
                                        bottom = 96.dp,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                            item("file_home_search_capsule") {
                                KiyoriHubSearchCapsule(
                                    placeholder = "搜索文件",
                                    onClick = { onPage("search") },
                                )
                            }
                            item("types") {
                                FileHomeSection(
                                    title = "文件类型",
                                    group = "types",
                                    entries = types,
                                    settings = settings,
                                    limit = 8,
                                    onPage = onPage,
                                    onOpen = { onOpenCategory(FileManagerCategory.valueOf(it.id)) },
                                    onLongClick = { menuTarget = "types:${it.id}" },
                                )
                            }
                            item("quick") {
                                FileHomeSection(
                                    title = "快捷访问",
                                    group = "quick",
                                    entries = quick,
                                    settings = settings,
                                    limit = 8,
                                    onPage = onPage,
                                    onOpen = { it.shortcut?.let(::openQuick) },
                                    onLongClick = { menuTarget = "quick:${it.id}" },
                                    enabled = !opening,
                                )
                            }
                            item("storage") {
                                FileHomeSection(
                                    title = "存储位置",
                                    group = "storage",
                                    entries = locations,
                                    settings = homeSettings,
                                    limit = Int.MAX_VALUE,
                                    onPage = onPage,
                                    onOpen = { openLocation(it.id) },
                                    onLongClick = { menuTarget = "storage:${it.id}" },
                                    enabled = !opening,
                                    listLayout = true,
                                )
                            }
                            if (aiProjectEntries.isNotEmpty()) {
                                item("ai_projects") {
                                    FileHomeSection(
                                        title = "AI 项目",
                                        group = "ai_projects",
                                        entries = aiProjectEntries,
                                        settings = settings,
                                        limit = Int.MAX_VALUE,
                                        onPage = onPage,
                                        onOpen = { openAiProject(it.id) },
                                        onLongClick = { menuTarget = "ai_projects:${it.id}" },
                                        enabled = !opening,
                                        listLayout = true,
                                    )
                                }
                            }
                            manager?.categoryCatalog?.error?.let { message ->
                                item("error") {
                                    KiyoriSettingsGroupCard(Modifier.fillMaxWidth()) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(
                                                Icons.Outlined.ErrorOutline,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Text(
                                                message,
                                                color = MaterialTheme.colorScheme.error,
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.weight(1f),
                                            )
                                            TextButton(onClick = manager.categoryCatalog::refresh) {
                                                Text("重新统计")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                            }
                            CompositionLocalProvider(LocalLiquidGlassBackdrop provides fileHomeBackdrop) {
                                val topBarInk = kiyoriTopBarIconPrimary()
                                KiyoriCollapsingSettingsHeader(
                                    title = "文件管理",
                                    onBack = {},
                                    navigationIcon = KiyoriSettingsNavigationIcon.BACK,
                                    headerAction = {
                                        KiyoriTopBarIconButton(onClick = onOpenSettings, tooltip = "文件管理器设置") {
                                            Icon(
                                                Icons.Outlined.Settings,
                                                "文件管理器设置",
                                                tint = topBarInk,
                                            )
                                        }
                                    },
                                    headerActionWidth = KiyoriTopBarGeometry.action.dp,
                                    statusBarHeight = statusBarHeight,
                                    frame = calculateKiyoriSettingsHeaderFrame(headerCollapseProgress),
                                    navigationIconVisible = false,
                                    veilAlpha = headerVeilAlpha,
                                )
                            }
                        }
                    }
                }
            }
            }
        }
        menuTarget?.takeIf { active && page == null }?.let { targetKey ->
            val group = targetKey.substringBefore(':')
            val entryId = targetKey.substringAfter(':')
            val groupEntries = resolveGroupEntries(group)
            val entry = groupEntries.firstOrNull { it.id == entryId }
            if (entry == null) {
                menuTarget = null
            } else {
                val groupSettings = resolveGroupSettings(group)
                val groupTitle = resolveGroupTitle(group)
                val allIds = groupEntries.map { it.id }
                val layout = groupSettings.homeLayout(group)
                val visibleIds = layout.visible(allIds)
                val visibleIndex = visibleIds.indexOf(entry.id)
                val isCustomShortcut = group == "quick" && settings.homeShortcuts.any { it.id == entry.id }
                val supportsColor = entry.shortcut?.application != true
                var afterDismiss by remember(targetKey) { mutableStateOf<(() -> Unit)?>(null) }
                KiyoriModalBottomDrawer(
                    onDismissRequest = {
                        menuTarget = null
                        afterDismiss?.invoke()
                    },
                ) { dismiss ->
                    KiyoriDrawerScaffold(
                        title = entry.title,
                        onClose = dismiss,
                        compact = true,
                    ) {
                        val positionHint = if (visibleIndex >= 0) "第 ${visibleIndex + 1}/${visibleIds.size} 位" else "排序范围"
                        val detailSuffix = entry.detail.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = mistColors.cardFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                FileHomeEntryIcon(
                                    entry = entry,
                                    containerSize = 38.dp,
                                    iconSize = 20.dp,
                                    customColorName = groupSettings.homeItemColor(group, entry.id),
                                )
                                Text(
                                    "$groupTitle · $positionHint$detailSuffix",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        FileHomeMenuAction(
                            label = "打开${entry.title}",
                            icon = Icons.AutoMirrored.Outlined.OpenInNew,
                            onClick = {
                                afterDismiss = { openEntry(group, entry) }
                                dismiss()
                            },
                        )
                        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mistColors.rowDivider)
                        val canMoveFirst = visibleIndex > 0
                        val canMoveLast = visibleIndex >= 0 && visibleIndex < visibleIds.lastIndex
                        FileHomeMenuAction(
                            label = "置顶",
                            icon = Icons.Outlined.VerticalAlignTop,
                            enabled = canMoveFirst,
                            onClick = {
                                preferences.update { current ->
                                    current.withHomeLayout(group) { it.moveVisibleToEdge(allIds, entry.id, first = true) }
                                }
                                dismiss()
                            },
                        )
                        FileHomeMenuAction(
                            label = "置底",
                            icon = Icons.Outlined.VerticalAlignBottom,
                            enabled = canMoveLast,
                            onClick = {
                                preferences.update { current ->
                                    current.withHomeLayout(group) { it.moveVisibleToEdge(allIds, entry.id, first = false) }
                                }
                                dismiss()
                            },
                        )
                        FileHomeMenuAction(
                            label = "前移",
                            icon = Icons.Outlined.ArrowUpward,
                            enabled = canMoveFirst,
                            onClick = {
                                preferences.update { current ->
                                    current.withHomeLayout(group) { it.moveVisible(allIds, entry.id, -1) }
                                }
                                dismiss()
                            },
                        )
                        FileHomeMenuAction(
                            label = "后移",
                            icon = Icons.Outlined.ArrowDownward,
                            enabled = canMoveLast,
                            onClick = {
                                preferences.update { current ->
                                    current.withHomeLayout(group) { it.moveVisible(allIds, entry.id, 1) }
                                }
                                dismiss()
                            },
                        )
                        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mistColors.rowDivider)
                        if (supportsColor) {
                            FileHomeMenuAction(
                                label = "设置图标颜色",
                                icon = Icons.Outlined.Palette,
                                onClick = {
                                    afterDismiss = { colorTarget = targetKey }
                                    dismiss()
                                },
                            )
                        }
                        if (isCustomShortcut) {
                            val custom = settings.homeShortcuts.firstOrNull { it.id == entry.id }
                            if (custom != null) {
                                FileHomeMenuAction(
                                    label = "编辑快捷入口",
                                    icon = Icons.Outlined.Edit,
                                    onClick = {
                                        afterDismiss = { editingShortcut = custom }
                                        dismiss()
                                    },
                                )
                                FileHomeMenuAction(
                                    label = "移除快捷入口",
                                    icon = Icons.Outlined.DeleteOutline,
                                    destructive = true,
                                    onClick = {
                                        afterDismiss = { removingShortcut = custom }
                                        dismiss()
                                    },
                                )
                            }
                        }
                        FileHomeMenuAction(
                            label = "从首页隐藏",
                            icon = Icons.Outlined.VisibilityOff,
                            onClick = {
                                preferences.update { current ->
                                    current.withHomeLayout(group) { it.copy(hidden = it.hidden + entry.id) }
                                }
                                dismiss()
                            },
                        )
                        FileHomeMenuAction(
                            label = "管理$groupTitle",
                            icon = Icons.Outlined.Tune,
                            onClick = {
                                afterDismiss = { onPage(group) }
                                dismiss()
                            },
                        )
                    }
                }
            }
        }
        colorTarget?.takeIf { active && page == null }?.let { targetKey ->
            val group = targetKey.substringBefore(':')
            val entryId = targetKey.substringAfter(':')
            val entry = resolveGroupEntries(group).firstOrNull { it.id == entryId }
            if (entry == null) {
                colorTarget = null
            } else {
                FileHomeColorPickerDrawer(
                    entry = entry,
                    selectedColorName = resolveGroupSettings(group).homeItemColor(group, entry.id),
                    onSelectColor = { paletteName ->
                        preferences.update { it.withHomeItemColor(group, entry.id, paletteName) }
                    },
                    onDismiss = { colorTarget = null },
                )
            }
        }
        configureApplication?.let { entry -> FileHomeShortcutEditor(entry, shortcuts,
            { configureApplication = null }) { updated ->
            preferences.update { current -> current.copy(homeShortcuts = current.homeShortcuts.map { if (it.id == updated.id) updated else it }) }
            configureApplication = null
            openQuick(updated)
        } }
        editingShortcut?.let { entry -> FileHomeShortcutEditor(entry, shortcuts,
            { editingShortcut = null }) { updated ->
            preferences.update { current -> current.copy(homeShortcuts = current.homeShortcuts.map { if (it.id == updated.id) updated else it }) }
            editingShortcut = null
        } }
        removingShortcut?.let { shortcut ->
            KiyoriAlertDialog(
                onDismissRequest = { removingShortcut = null },
                title = { Text("移除快捷入口？") },
                text = { Text("仅移除“${shortcut.title}”的快捷入口，不删除文件或卸载应用。") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            preferences.update { current ->
                                current.copy(homeShortcuts = current.homeShortcuts.filterNot { it.id == shortcut.id })
                                    .withHomeLayout("quick") { it.copy(order = it.order - shortcut.id, hidden = it.hidden - shortcut.id) }
                                    .withHomeItemColor("quick", shortcut.id, null)
                            }
                            removingShortcut = null
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("移除") }
                },
                dismissButton = { TextButton({ removingShortcut = null }) { Text("取消") } },
            )
        }
        pickingProjectFolders?.let { project ->
            KiyoriModalBottomDrawer(
                onDismissRequest = { pickingProjectFolders = null },
            ) { dismiss ->
                KiyoriDrawerScaffold(
                    title = project.project.title,
                    onClose = dismiss,
                    compact = true,
                    showScrollHandle = project.folders.size > 4,
                ) {
                    Text(
                        text = "选择要打开的项目目录（共 ${project.folders.size} 个）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    project.folders.forEachIndexed { index, folder ->
                        val env = WorkspaceEnvironment.inferForPath(folder.path)
                        val isLinux = WorkspaceEnvironment.isLinux(env)
                        Surface(
                            onClick = {
                                dismiss()
                                onOpenFileManagerLocation(folder.path, env)
                            },
                            shape = KiyoriUiShapes.control,
                            color = mistColors.cardFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                KiyoriSemanticIconBadge(
                                    imageVector = if (isLinux) Icons.Outlined.Terminal else Icons.Outlined.FolderOpen,
                                    tone = if (isLinux) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.BLUE,
                                    contentDescription = null,
                                    containerSize = 34.dp,
                                    iconSize = 18.dp,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = folder.path.substringAfterLast('/').ifBlank { folder.path },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (index == 0) {
                                            Surface(
                                                shape = KiyoriUiShapes.pill,
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                            ) {
                                                Text(
                                                    text = "主目录",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = folder.path,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        error?.let { message -> KiyoriAlertDialog(onDismissRequest = { error = null }, title = { Text("无法打开") },
            text = { Text(message) }, confirmButton = { TextButton({ error = null }) { Text("知道了") } }) }
    }
}

private val fileHomeColorLabels = com.kiyori.design.theme.kiyoriCustomIconColorLabels

@Composable
internal fun FileHomeColorPickerDrawer(
    entry: KiyoriFileHomeEntry,
    selectedColorName: String?,
    onSelectColor: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        KiyoriDrawerScaffold(title = "设置图标颜色", onClose = dismiss, scrollableContent = false) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FileHomeEntryIcon(entry, containerSize = 36.dp, iconSize = 20.dp, customColorName = selectedColorName)
                Column(Modifier.weight(1f)) {
                    Text(entry.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = KiyoriSettingsHomeIconPalette.entries.firstOrNull { it.name == selectedColorName }
                            ?.let { "当前：${fileHomeColorLabels[it]}" }
                            ?: "当前：默认 · 功能配色",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(color = LocalKiyoriSettingsColors.current.divider, thickness = 0.6.dp)
            LazyColumn(
                Modifier.weight(1f).selectableGroup(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            ) {
                items(
                    items = listOf<KiyoriSettingsHomeIconPalette?>(null) + KiyoriSettingsHomeIconPalette.entries,
                    key = { it?.name ?: "default" },
                ) { color ->
                    val selected = selectedColorName == color?.name
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(KiyoriUiShapes.control)
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = {
                                    onSelectColor(color?.name)
                                    dismiss()
                                },
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FileHomeEntryIcon(entry, containerSize = 34.dp, iconSize = 18.dp, customColorName = color?.name)
                        Text(
                            text = color?.let(fileHomeColorLabels::getValue) ?: "默认 · 功能配色",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        RadioButton(selected = selected, onClick = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun FileHomeMenuAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val iconColors = kiyoriIconColors(icon)
    val container = if (destructive) MaterialTheme.colorScheme.errorContainer else iconColors.container
    val tint = if (destructive) MaterialTheme.colorScheme.error else iconColors.icon
    val textColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = textColor),
        shape = KiyoriUiShapes.control,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Surface(
            shape = KiyoriUiShapes.small,
            color = container.copy(alpha = if (enabled) 1f else 0.38f),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.padding(6.dp).size(20.dp),
                tint = tint.copy(alpha = if (enabled) 1f else 0.38f),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = textColor.copy(alpha = if (enabled) 1f else 0.38f),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileHomeSection(
    title: String,
    group: String,
    entries: List<KiyoriFileHomeEntry>,
    settings: FileManagerSettings,
    limit: Int,
    onPage: (String?) -> Unit,
    onOpen: (KiyoriFileHomeEntry) -> Unit,
    onLongClick: (KiyoriFileHomeEntry) -> Unit,
    enabled: Boolean = true,
    listLayout: Boolean = false,
) {
    val haptic = LocalHapticFeedback.current
    val entryById = remember(entries) { entries.associateBy { it.id } }
    val shown = settings.homeLayout(group).visible(entries.map { it.id }, limit).mapNotNull(entryById::get)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = LocalKiyoriSettingsColors.current.secondaryText,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton({ onPage(group) }, contentPadding = PaddingValues(start = 12.dp, end = 4.dp)) {
                Text("全部", style = MaterialTheme.typography.labelMedium)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "管理$title", Modifier.size(16.dp))
            }
        }
        KiyoriSettingsGroupCard {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            if (shown.isEmpty()) TextButton({ onPage(group) }, Modifier.fillMaxWidth()) { Text("添加或显示$title") }
            else if (listLayout) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                shown.forEach { entry ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.card)
                            .combinedClickable(
                                enabled = enabled,
                                role = Role.Button,
                                onClickLabel = "打开${entry.title}",
                                onClick = { onOpen(entry) },
                                onLongClickLabel = "管理${entry.title}",
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onLongClick(entry)
                                },
                            )
                            .heightIn(min = 50.dp)
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FileHomeEntryIcon(entry, 32.dp, 18.dp, customColorName = settings.homeItemColor(group, entry.id))
                        Text(entry.title, Modifier.weight(1f).padding(start = 12.dp, end = 8.dp),
                            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (entry.detail.isNotEmpty()) Text(entry.detail, Modifier.widthIn(max = 152.dp).padding(end = 4.dp),
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, softWrap = false,
                            overflow = TextOverflow.Ellipsis)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            else BoxWithConstraints(Modifier.fillMaxWidth()) {
                // 文件类型与快捷访问默认一行四个图标（仅在超窄分屏或超大字号下按需降列避免挤压裁字）。
                val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                val columns = when {
                    maxWidth < 260.dp -> 2
                    fontScale >= 1.8f -> 2
                    fontScale >= 1.45f -> 3
                    else -> 4
                }
                val titleMaxLines = if (columns <= 3 || fontScale >= 1.15f) 2 else 1
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shown.chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            row.forEach { entry ->
                                val tileInteraction = remember { MutableInteractionSource() }
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .kiyoriPressScale(tileInteraction, enabled = enabled)
                                        .clip(KiyoriUiShapes.control)
                                        .combinedClickable(
                                            interactionSource = tileInteraction,
                                            indication = ripple(),
                                            enabled = enabled,
                                            role = Role.Button,
                                            onClickLabel = "打开${entry.title}",
                                            onClick = { onOpen(entry) },
                                            onLongClickLabel = "管理${entry.title}",
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onLongClick(entry)
                                            },
                                        )
                                        .padding(vertical = 8.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    FileHomeEntryIcon(entry, 40.dp, 20.dp, customColorName = settings.homeItemColor(group, entry.id))
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        entry.title,
                                        maxLines = titleMaxLines,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    if (entry.detail.isNotEmpty()) Text(
                                        entry.detail,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
internal fun FileHomeEntryIcon(
    entry: KiyoriFileHomeEntry,
    containerSize: Dp = 32.dp,
    iconSize: Dp = 20.dp,
    customColorName: String? = null,
) {
    val context = LocalContext.current
    val shortcut = entry.shortcut
    // 内置目录使用统一功能图形；只有用户添加的应用快捷入口显示原始品牌图。
    val bitmap by key(shortcut?.target, entry.id) {
        produceState<androidx.compose.ui.graphics.ImageBitmap?>(null) {
            if (shortcut?.application != true) return@produceState
            value = withContext(Dispatchers.IO) {
                try {
                    val drawable = context.packageManager.getApplicationIcon(shortcut.target)
                    drawable.toBitmap(96, 96).asImageBitmap()
                } catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
            }
        }
    }
    val customColors = KiyoriSettingsHomeIconPalette.entries
        .firstOrNull { it.name == customColorName }
        ?.resolveSettingsHomeIconColors()
    val icon = bitmap
    if (icon != null) androidx.compose.foundation.Image(icon, null, Modifier.size(containerSize).clip(KiyoriUiShapes.card))
    else KiyoriSemanticIconBadge(
        entry.icon,
        entry.tone,
        null,
        containerSize = containerSize,
        iconSize = iconSize,
        shape = CircleShape,
        toneIsAuthoritative = entry.id == KiyoriFileStorageKind.RECYCLE_BIN.name,
        colorsOverride = customColors,
        isSafetyStatus = entry.id == KiyoriFileStorageKind.RECYCLE_BIN.name,
        preserveCustomColor = customColors != null,
    )
}

/** 轻量统计 AI 项目绑定目录的顶层文件夹与文件总数，展示风格与回收站一致（不深递归扫描）。 */
internal fun summarizeAiProjectTopLevelEntries(
    folderPaths: List<String>,
    includeHidden: Boolean,
): String {
    if (folderPaths.isEmpty()) return "未配置目录"
    var folderCount = 0
    var fileCount = 0
    var countedLocalDirs = 0
    var linuxDirCount = 0
    folderPaths.distinct().forEach { path ->
        val env = WorkspaceEnvironment.inferForPath(path)
        if (WorkspaceEnvironment.isLinux(env)) {
            linuxDirCount++
            return@forEach
        }
        val dir = java.io.File(path)
        if (dir.isAbsolute && dir.exists() && dir.isDirectory) {
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return@forEach
            countedLocalDirs++
            children.forEach { child ->
                if (!includeHidden && child.name.startsWith('.')) return@forEach
                if (child.isDirectory) folderCount++ else fileCount++
            }
        }
    }
    return when {
        countedLocalDirs > 0 -> "文件夹: $folderCount 文件: $fileCount"
        linuxDirCount > 0 -> if (linuxDirCount > 1) "Linux · $linuxDirCount 目录" else "Linux 目录"
        else -> "目录不可用"
    }
}
