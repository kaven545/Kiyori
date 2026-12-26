package com.webtoapp.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.webtoapp.core.apkbuilder.ApkBuilder
import com.webtoapp.core.apkbuilder.BuildResult
import com.webtoapp.core.appcache.AppCacheCleaner
import com.webtoapp.core.export.AppExporter
import com.webtoapp.core.export.AppSourcePackager
import com.webtoapp.core.export.ShortcutResult
import com.webtoapp.core.host.HostRuntimePrefs
import com.webtoapp.core.i18n.Strings
import com.webtoapp.core.logging.AppLogger
import com.webtoapp.data.dao.WebAppSummary
import com.webtoapp.data.home.AppListSort
import com.webtoapp.data.model.AppCategory
import com.webtoapp.data.model.AppType
import com.webtoapp.data.model.WebApp
import android.text.format.Formatter
import com.webtoapp.R
import com.webtoapp.embedded.AppStudioArtifacts
import com.webtoapp.embedded.AppStudioOperations
import com.webtoapp.embedded.BuildSessionPhase
import com.webtoapp.embedded.BuildSessionSnapshot
import com.webtoapp.embedded.HomeBatch
import com.webtoapp.embedded.LocalStudioOverlayBottomPaddingDp
import com.webtoapp.embedded.LocalWebToAppReducedMotion
import com.webtoapp.embedded.LocalWtaScaffoldConsumeInsets
import com.webtoapp.embedded.StudioQuickActionItem
import com.webtoapp.embedded.StudioResponsiveQuickActions
import com.webtoapp.embedded.StudioToolRow
import com.webtoapp.embedded.WebToAppBuildSessionManager
import com.webtoapp.embedded.WebToAppDesign
import com.webtoapp.embedded.studioString
import com.webtoapp.ui.components.AppIconImage
import com.webtoapp.ui.components.CategoryEditorDialog
import com.webtoapp.ui.components.CategoryTabRow
import com.webtoapp.ui.components.DataBackupDialog
import com.webtoapp.ui.components.MoveToCategoryDialog
import com.webtoapp.ui.design.WtaAlertDialog
import com.webtoapp.ui.design.WtaCard
import com.webtoapp.ui.design.WtaCardTone
import com.webtoapp.ui.design.WtaMotion
import com.webtoapp.ui.design.WtaRadius
import com.webtoapp.ui.design.WtaScreen
import com.webtoapp.ui.design.WtaSpacing
import com.webtoapp.ui.design.WtaSwitch
import com.webtoapp.ui.icons.WtaAppTypeIcon
import com.webtoapp.ui.icons.WtaOfflinePackTypeIcon
import com.webtoapp.ui.theme.LocalShowDescriptions
import com.webtoapp.ui.theme.ThemeManager
import com.webtoapp.ui.viewmodel.MainViewModel
import com.webtoapp.ui.viewmodel.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class WorkbenchTab(val label: String) {
    PROJECTS("项目"),
    TOOLS("工具"),
    SETTINGS("设置"),
}

private data class CreateTypeOption(
    val title: String,
    val description: String,
    val advanced: Boolean,
    val icon: @Composable () -> Unit,
    val onClick: () -> Unit,
)

/**
 * 全新重构的 Kiyori 风格「网页打包」三栏工作台：
 * - 顶栏左槽严格归属返回（回到工具箱/AI 抽屉来源），右槽精简为 AI 协作、搜索与视图切换；
 * - 底栏复用 Kiyori 共享 `KiyoriBottomBarRow`（项目 / 工具 / 设置）；
 * - 所有抽屉与弹窗统一委托 `KiyoriModalBottomDrawer` 与 `KiyoriAlertDialog`，零上游宣传残留。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onCreateApp: () -> Unit,
    onCreateMediaApp: () -> Unit = {},
    onCreateGalleryApp: () -> Unit = {},
    onCreateHtmlApp: () -> Unit = {},
    onCreateFrontendApp: () -> Unit = {},
    onCreateNodeJsApp: () -> Unit = {},
    onCreateWordPressApp: () -> Unit = {},
    onCreatePhpApp: () -> Unit = {},
    onCreatePythonApp: () -> Unit = {},
    onCreateGoApp: () -> Unit = {},
    onCreateMultiWebApp: () -> Unit = {},
    onCreateOfflinePack: () -> Unit = {},
    onEditApp: (WebApp) -> Unit,
    onEditAppCore: (WebApp) -> Unit = {},
    onPreviewApp: (WebAppSummary) -> Unit,
    onOpenAppModifier: () -> Unit = {},
    onOpenAiSettings: () -> Unit = {},
    onOpenAgent: () -> Unit = {},
    onOpenPlugins: () -> Unit = {},
    onOpenLinuxEnvironment: () -> Unit = {},
    onOpenBrowserKernel: () -> Unit = {},
    onOpenHostsAdBlock: () -> Unit = {},
    onOpenRuntimeDeps: () -> Unit = {},
    onOpenPortManager: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenMore: () -> Unit = {},
    onOpenPlayStore: () -> Unit = {},
    onExportAabForApp: (Long) -> Unit = {},
    onOpenFileManager: () -> Unit = {},
    onBuildApk: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val reducedMotion = LocalWebToAppReducedMotion.current

    val homeBatch by viewModel.home.collectAsStateWithLifecycle()
    val readyBatch = homeBatch as? HomeBatch.Ready
    val allSummaries = readyBatch?.all.orEmpty()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val appListSort by viewModel.appListSort.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val selectedCategoryId by viewModel.selectedCategoryId.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    var overlayHeightDp by remember { mutableStateOf(0.dp) }
    var bottomBarHeightDp by remember { mutableStateOf(0.dp) }
    val buildSessions by WebToAppBuildSessionManager.sessions.collectAsStateWithLifecycle()
    val activeBuildSessions = remember(buildSessions) {
        buildSessions.values.filter { it.isActive }
    }
    val activeBuildSession = activeBuildSessions.firstOrNull()
    val publicExportDir = remember(context) { WebToAppDesign.publicExportDirPath(context) }

    val themeManager = remember(context) { ThemeManager.getInstance(context) }
    val hostPrefs = remember(context) { HostRuntimePrefs.getInstance(context) }
    val homeViewMode by themeManager.homeViewModeFlow.collectAsStateWithLifecycle()
    val showDescriptions = LocalShowDescriptions.current
    val advancedFeatures by hostPrefs.advancedFeaturesFlow.collectAsStateWithLifecycle()
    val separateTasks by hostPrefs.separateTasksFlow.collectAsStateWithLifecycle()
    val mcpSettings by hostPrefs.mcpFlow.collectAsStateWithLifecycle()

    var currentTabName by rememberSaveable { mutableStateOf(WorkbenchTab.PROJECTS.name) }
    val currentTab = remember(currentTabName) {
        WorkbenchTab.entries.firstOrNull { it.name == currentTabName } ?: WorkbenchTab.PROJECTS
    }
    val tabPagerState = rememberPagerState(
        initialPage = currentTab.ordinal,
        pageCount = { WorkbenchTab.entries.size },
    )
    LaunchedEffect(tabPagerState) {
        snapshotFlow { tabPagerState.settledPage }
            .distinctUntilChanged()
            .collect { idx ->
                val settled = WorkbenchTab.entries.getOrNull(idx) ?: return@collect
                if (currentTabName != settled.name) currentTabName = settled.name
            }
    }
    LaunchedEffect(currentTab) {
        if (tabPagerState.settledPage != currentTab.ordinal && tabPagerState.targetPage != currentTab.ordinal) {
            tabPagerState.animateScrollToPage(currentTab.ordinal)
        }
    }
    val activeTab = WorkbenchTab.entries.getOrElse(tabPagerState.targetPage) { currentTab }
    var isSearchActive by rememberSaveable { mutableStateOf(false) }
    var showCreateDrawer by remember { mutableStateOf(false) }
    var showSortDrawer by remember { mutableStateOf(false) }
    var actionTargetApp by remember { mutableStateOf<WebAppSummary?>(null) }
    var deleteTargetApp by remember { mutableStateOf<WebAppSummary?>(null) }
    var deleteAlsoInternalBuilds by remember { mutableStateOf(false) }
    var clearCacheTargetApp by remember { mutableStateOf<WebAppSummary?>(null) }
    var moveCategoryTargetApp by remember { mutableStateOf<WebAppSummary?>(null) }
    var showCategoryEditor by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<AppCategory?>(null) }
    var showDataBackupDialog by remember { mutableStateOf(false) }
    var shareFailureReport by remember { mutableStateOf<BuildFailureReport?>(null) }

    val sharedExporter = remember(context) { AppExporter(context) }

    LaunchedEffect(uiState) {
        when (val state = uiState) {
            is UiState.Success -> {
                snackbarHostState.showSnackbar(state.message)
                viewModel.resetUiState()
            }
            is UiState.Error -> {
                snackbarHostState.showSnackbar(state.message)
                viewModel.resetUiState()
            }
            else -> Unit
        }
    }

    val commonCreateOptions = remember(
        onCreateApp,
        onCreateMultiWebApp,
        onCreateHtmlApp,
        onCreateOfflinePack,
        onCreateFrontendApp,
        onCreateGalleryApp,
    ) {
        listOf(
            CreateTypeOption(
                title = Strings.appTypeWeb,
                description = Strings.typeDescWeb,
                advanced = false,
                icon = { WtaAppTypeIcon(AppType.WEB, Modifier.size(24.dp)) },
                onClick = onCreateApp,
            ),
            CreateTypeOption(
                title = Strings.appTypeMultiWeb,
                description = Strings.typeDescMultiWeb,
                advanced = false,
                icon = { WtaAppTypeIcon(AppType.MULTI_WEB, Modifier.size(24.dp)) },
                onClick = onCreateMultiWebApp,
            ),
            CreateTypeOption(
                title = Strings.appTypeHtml,
                description = Strings.typeDescHtml,
                advanced = false,
                icon = { WtaAppTypeIcon(AppType.HTML, Modifier.size(24.dp)) },
                onClick = onCreateHtmlApp,
            ),
            CreateTypeOption(
                title = Strings.websiteOfflinePack,
                description = Strings.typeDescOfflinePack,
                advanced = false,
                icon = { WtaOfflinePackTypeIcon(Modifier.size(24.dp)) },
                onClick = onCreateOfflinePack,
            ),
            CreateTypeOption(
                title = Strings.appTypeFrontend,
                description = Strings.typeDescFrontend,
                advanced = false,
                icon = { WtaAppTypeIcon(AppType.FRONTEND, Modifier.size(24.dp)) },
                onClick = onCreateFrontendApp,
            ),
            CreateTypeOption(
                title = Strings.appTypeGallery,
                description = Strings.typeDescGallery,
                advanced = false,
                icon = { WtaAppTypeIcon(AppType.GALLERY, Modifier.size(24.dp)) },
                onClick = onCreateGalleryApp,
            ),
        )
    }

    val advancedCreateOptions = remember(
        onCreateNodeJsApp,
        onCreatePythonApp,
        onCreatePhpApp,
        onCreateWordPressApp,
        onCreateGoApp,
        onCreateMediaApp,
    ) {
        listOf(
            CreateTypeOption(
                title = Strings.appTypeNodeJs,
                description = Strings.typeDescNodeJs,
                advanced = true,
                icon = { WtaAppTypeIcon(AppType.NODEJS_APP, Modifier.size(24.dp)) },
                onClick = onCreateNodeJsApp,
            ),
            CreateTypeOption(
                title = Strings.appTypePython,
                description = Strings.typeDescPython,
                advanced = true,
                icon = { WtaAppTypeIcon(AppType.PYTHON_APP, Modifier.size(24.dp)) },
                onClick = onCreatePythonApp,
            ),
            CreateTypeOption(
                title = Strings.appTypePhp,
                description = Strings.typeDescPhp,
                advanced = true,
                icon = { WtaAppTypeIcon(AppType.PHP_APP, Modifier.size(24.dp)) },
                onClick = onCreatePhpApp,
            ),
            CreateTypeOption(
                title = Strings.appTypeWordPress,
                description = Strings.typeDescWordPress,
                advanced = true,
                icon = { WtaAppTypeIcon(AppType.WORDPRESS, Modifier.size(24.dp)) },
                onClick = onCreateWordPressApp,
            ),
            CreateTypeOption(
                title = Strings.appTypeGo,
                description = Strings.typeDescGo,
                advanced = true,
                icon = { WtaAppTypeIcon(AppType.GO_APP, Modifier.size(24.dp)) },
                onClick = onCreateGoApp,
            ),
            CreateTypeOption(
                title = Strings.createMediaApp,
                description = Strings.typeDescMedia,
                advanced = true,
                icon = { WtaAppTypeIcon(AppType.VIDEO, Modifier.size(24.dp)) },
                onClick = onCreateMediaApp,
            ),
        )
    }

    val pageBackground = if (currentTab == WorkbenchTab.PROJECTS) {
        MaterialTheme.colorScheme.background
    } else {
        WebToAppDesign.groupedPageBackgroundColor()
    }

    // 逐级回退：先关闭搜索栏 → 非首页 Tab 回到“项目” → 首页退出工坊回到工具箱。
    BackHandler(enabled = isSearchActive || currentTab != WorkbenchTab.PROJECTS) {
        when {
            isSearchActive -> {
                isSearchActive = false
                viewModel.search("")
            }
            currentTab != WorkbenchTab.PROJECTS -> {
                currentTabName = WorkbenchTab.PROJECTS.name
            }
        }
    }

    CompositionLocalProvider(
        LocalWtaScaffoldConsumeInsets provides WebToAppDesign.isInstalled,
    ) {
    WtaScreen(
        title = when (activeTab) {
            WorkbenchTab.PROJECTS -> "应用工坊"
            WorkbenchTab.TOOLS -> "工坊工具"
            WorkbenchTab.SETTINGS -> "工坊设置"
        },
        subtitle = if (activeTab == WorkbenchTab.PROJECTS && allSummaries.isNotEmpty()) {
            "${allSummaries.size} 个项目"
        } else {
            null
        },
        onBack = {
            when {
                isSearchActive -> {
                    isSearchActive = false
                    viewModel.search("")
                }
                else -> context.findActivity()?.finish()
            }
        },
        canSwipeBack = false,
        containerColor = pageBackground,
        snackbarHostState = snackbarHostState,
        actions = {
            if (activeTab == WorkbenchTab.PROJECTS) {
                WebToAppDesign.TopBarIconButton(
                    onClick = { WebToAppDesign.openAiChat(context = context) },
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = "AI 协作打包")
                }
                WebToAppDesign.TopBarIconButton(
                    onClick = {
                        isSearchActive = !isSearchActive
                        if (!isSearchActive) viewModel.search("")
                    },
                ) {
                    Icon(
                        imageVector = if (isSearchActive) Icons.Outlined.Close else Icons.Outlined.Search,
                        contentDescription = Strings.search,
                    )
                }
                WebToAppDesign.TopBarIconButton(
                    onClick = {
                        val next = if (homeViewMode == ThemeManager.HomeViewMode.LIST) {
                            ThemeManager.HomeViewMode.GRID
                        } else {
                            ThemeManager.HomeViewMode.LIST
                        }
                        scope.launch { themeManager.setHomeViewMode(next) }
                    },
                ) {
                    Crossfade(
                        targetState = homeViewMode,
                        animationSpec = WtaMotion.standardTween(WtaMotion.DurationQuick),
                        label = "viewModeIcon",
                    ) { mode ->
                        Icon(
                            imageVector = if (mode == ThemeManager.HomeViewMode.GRID) {
                                Icons.AutoMirrored.Outlined.ViewList
                            } else {
                                Icons.Outlined.GridView
                            },
                            contentDescription = if (mode == ThemeManager.HomeViewMode.GRID) {
                                Strings.homeViewList
                            } else {
                                Strings.homeViewGrid
                            },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (activeTab == WorkbenchTab.PROJECTS && !WebToAppDesign.isInstalled) {
                ExtendedFloatingActionButton(
                    modifier = Modifier.padding(bottom = 0.dp),
                    onClick = { showCreateDrawer = true },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("新建项目", style = MaterialTheme.typography.labelLarge) },
                    shape = RoundedCornerShape(WtaRadius.Card),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    elevation = FloatingActionButtonDefaults.elevation(
                        defaultElevation = 2.dp,
                        pressedElevation = 4.dp,
                    ),
                )
            }
        },
    ) { _ ->
        val projectsOverlayPadding = if (WebToAppDesign.isInstalled && overlayHeightDp > 0.dp) {
            overlayHeightDp + 16.dp
        } else {
            96.dp
        }
        val barOverlayPadding = if (WebToAppDesign.isInstalled && bottomBarHeightDp > 0.dp) {
            bottomBarHeightDp + 16.dp
        } else {
            96.dp
        }
        WebToAppDesign.FloatingBackdropBox(
            modifier = Modifier.fillMaxSize(),
            content = {
                HorizontalPager(
                    state = tabPagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = !isSearchActive,
                    beyondViewportPageCount = 1,
                    key = { idx -> WorkbenchTab.entries[idx].name },
                ) { pageIdx ->
                when (WorkbenchTab.entries[pageIdx]) {
                    WorkbenchTab.PROJECTS -> {
                        CompositionLocalProvider(
                            LocalStudioOverlayBottomPaddingDp provides projectsOverlayPadding,
                        ) {
                        ProjectsTabContent(
                            homeBatch = homeBatch,
                            onRetryHome = viewModel::retryHome,
                            searchQuery = searchQuery,
                            isSearchActive = isSearchActive,
                            onSearchQueryChange = viewModel::search,
                            categories = categories,
                            selectedCategoryId = selectedCategoryId,
                            onCategorySelected = viewModel::selectCategory,
                            onAddCategory = {
                                editingCategory = null
                                showCategoryEditor = true
                            },
                            onEditCategory = { category ->
                                editingCategory = category
                                showCategoryEditor = true
                            },
                            onDeleteCategory = viewModel::deleteCategory,
                            onMoveCategory = viewModel::moveCategory,
                            onOpenSort = { showSortDrawer = true },
                            homeViewMode = homeViewMode,
                            buildSessions = buildSessions,
                            activeBuildSession = activeBuildSession,
                            activeBuildCount = activeBuildSessions.size,
                            onOpenActiveBuild = { session -> onBuildApk(session.appId) },
                            onCancelActiveBuild = { session -> WebToAppBuildSessionManager.cancelBuild(session.appId) },
                            onPreviewApp = onPreviewApp,
                            onBuildApk = onBuildApk,
                            onMoreActions = { actionTargetApp = it },
                            onOpenCreate = { showCreateDrawer = true },
                            onQuickCreateWeb = onCreateApp,
                            onQuickCreateHtml = onCreateHtmlApp,
                            onQuickCreateFrontend = onCreateFrontendApp,
                            onOpenAiCreate = { WebToAppDesign.openAiChat(context = context) },
                            onClearFilters = {
                                viewModel.search("")
                                viewModel.selectCategory(null)
                                isSearchActive = false
                            },
                        )
                        }
                    }

                    WorkbenchTab.TOOLS -> {
                        CompositionLocalProvider(
                            LocalStudioOverlayBottomPaddingDp provides barOverlayPadding,
                        ) {
                        ToolsTabContent(
                            onOpenAiChat = { WebToAppDesign.openAiChat(context = context) },
                            onOpenWindowsExport = { WebToAppDesign.openWindowsExport(context = context) },
                            onOpenPlayStore = onOpenPlayStore,
                            onOpenHostFiles = {
                                val targetDir = publicExportDir?.takeIf { it.isNotBlank() }
                                    ?: WebToAppBuildSessionManager.resolveBuiltApksDir(context).absolutePath
                                WebToAppDesign.openFileManager(context, targetDir)
                            },
                            publicExportDir = publicExportDir,
                            onOpenInternalFiles = onOpenFileManager,
                            onOpenBackup = { showDataBackupDialog = true },
                            onOpenPlugins = onOpenPlugins,
                            onOpenAppModifier = onOpenAppModifier,
                            onOpenBrowserKernel = onOpenBrowserKernel,
                            onOpenHostsAdBlock = onOpenHostsAdBlock,
                            onOpenStats = onOpenStats,
                            onOpenRuntimeDeps = onOpenRuntimeDeps,
                            onOpenLinuxEnvironment = onOpenLinuxEnvironment,
                            onOpenPortManager = onOpenPortManager,
                        )
                        }
                    }

                    WorkbenchTab.SETTINGS -> {
                        CompositionLocalProvider(
                            LocalStudioOverlayBottomPaddingDp provides barOverlayPadding,
                        ) {
                        SettingsTabContent(
                            homeViewMode = homeViewMode,
                            onToggleViewMode = { next ->
                                scope.launch { themeManager.setHomeViewMode(next) }
                            },
                            showDescriptions = showDescriptions,
                            onToggleShowDescriptions = { enabled ->
                                scope.launch { themeManager.setShowDescriptions(enabled) }
                            },
                            separateTasks = separateTasks,
                            onToggleSeparateTasks = hostPrefs::setSeparateTasksEnabled,
                            advancedFeatures = advancedFeatures,
                            onToggleAdvancedFeatures = { enabled ->
                                scope.launch { hostPrefs.setAdvancedFeaturesEnabled(enabled) }
                            },
                            mcpEnabled = mcpSettings.enabled,
                            mcpPort = mcpSettings.port,
                            mcpToken = mcpSettings.token,
                            onToggleMcp = { enabled ->
                                scope.launch { hostPrefs.setMcpEnabled(enabled) }
                            },
                            onCopyMcpToken = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("MCP Token", mcpSettings.token))
                                scope.launch { snackbarHostState.showSnackbar("已复制本地 MCP 访问令牌") }
                            },
                            onOpenPermissions = { WebToAppDesign.openPermissions(context) },
                            onOpenLicenses = { WebToAppDesign.openOpenSourceLicenses(context) },
                        )
                        }
                    }
                }
                }
            },
            overlay = {
                if (WebToAppDesign.isInstalled) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .onSizeChanged { size ->
                                overlayHeightDp = with(density) { size.height.toDp() }
                            },
                    ) {
                        if (activeTab == WorkbenchTab.PROJECTS) {
                            WebToAppDesign.ExtendedFab(
                                icon = Icons.Default.Add,
                                label = "新建项目",
                                onClick = { showCreateDrawer = true },
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .padding(end = 16.dp, bottom = 12.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { size ->
                                    bottomBarHeightDp = with(density) { size.height.toDp() }
                                },
                        ) {
                            WebToAppDesign.BottomBar(
                                modifier = Modifier.align(Alignment.BottomCenter),
                            ) {
                                with(WebToAppDesign) {
                                    BottomBarItem(
                                        selected = activeTab == WorkbenchTab.PROJECTS,
                                        onClick = {
                                            currentTabName = WorkbenchTab.PROJECTS.name
                                            scope.launch { tabPagerState.animateScrollToPage(WorkbenchTab.PROJECTS.ordinal) }
                                        },
                                        label = WorkbenchTab.PROJECTS.label,
                                    ) {
                                        Icon(
                                            imageVector = if (activeTab == WorkbenchTab.PROJECTS) Icons.Rounded.GridView else Icons.Outlined.GridView,
                                            contentDescription = null,
                                        )
                                    }
                                    BottomBarItem(
                                        selected = activeTab == WorkbenchTab.TOOLS,
                                        onClick = {
                                            currentTabName = WorkbenchTab.TOOLS.name
                                            scope.launch { tabPagerState.animateScrollToPage(WorkbenchTab.TOOLS.ordinal) }
                                        },
                                        label = WorkbenchTab.TOOLS.label,
                                    ) {
                                        Icon(
                                            imageVector = if (activeTab == WorkbenchTab.TOOLS) Icons.Rounded.Handyman else Icons.Outlined.Handyman,
                                            contentDescription = null,
                                        )
                                    }
                                    BottomBarItem(
                                        selected = activeTab == WorkbenchTab.SETTINGS,
                                        onClick = {
                                            currentTabName = WorkbenchTab.SETTINGS.name
                                            scope.launch { tabPagerState.animateScrollToPage(WorkbenchTab.SETTINGS.ordinal) }
                                        },
                                        label = WorkbenchTab.SETTINGS.label,
                                    ) {
                                        Icon(
                                            imageVector = if (activeTab == WorkbenchTab.SETTINGS) Icons.Rounded.Settings else Icons.Outlined.Settings,
                                            contentDescription = null,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
        )
    }
    }

    // 新建项目底部抽屉（复用 KiyoriModalBottomDrawer）
    if (showCreateDrawer) {
        WebToAppDesign.ModalBottomDrawer(
            onDismissRequest = { showCreateDrawer = false },
        ) { dismiss ->
            CreateProjectDrawerContent(
                commonOptions = commonCreateOptions,
                advancedOptions = advancedCreateOptions,
                advancedEnabled = advancedFeatures,
                onEnableAdvanced = {
                    scope.launch { hostPrefs.setAdvancedFeaturesEnabled(true) }
                },
                onOpenAiCreate = {
                    dismiss()
                    WebToAppDesign.openAiChat(context = context)
                },
                onSelectOption = { option ->
                    dismiss()
                    option.onClick()
                },
            )
        }
    }

    // 排序方式底部抽屉
    if (showSortDrawer) {
        WebToAppDesign.ModalBottomDrawer(
            onDismissRequest = { showSortDrawer = false },
        ) { dismiss ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "项目排序方式",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 8.dp).semantics { heading() },
                )
                AppListSort.entries.forEach { mode ->
                    val selected = appListSort == mode
                    DrawerActionRow(
                        icon = if (selected) Icons.Outlined.Check else Icons.AutoMirrored.Outlined.Sort,
                        title = mode.kiyoriLabel(),
                        highlighted = selected,
                        onClick = {
                            viewModel.setAppListSort(mode)
                            dismiss()
                        },
                    )
                }
            }
        }
    }

    // 项目操作底部抽屉
    actionTargetApp?.let { summary ->
        WebToAppDesign.ModalBottomDrawer(
            onDismissRequest = { actionTargetApp = null },
        ) { dismiss ->
            ProjectActionsDrawerContent(
                summary = summary,
                onPreview = {
                    dismiss()
                    onPreviewApp(summary)
                },
                onBuildApk = {
                    dismiss()
                    onBuildApk(summary.id)
                },
                onEditCore = {
                    dismiss()
                    scope.launch { viewModel.getWebApp(summary.id)?.let(onEditAppCore) }
                },
                onEditFull = {
                    dismiss()
                    scope.launch { viewModel.getWebApp(summary.id)?.let(onEditApp) }
                },
                onOpenAiAssist = {
                    dismiss()
                    WebToAppDesign.openAiChat(
                        context = context,
                        projectId = summary.id,
                        projectName = summary.name,
                        projectType = summary.appType.kiyoriLabel(),
                        projectUrl = summary.url,
                    )
                },
                onExportWindows = {
                    dismiss()
                    scope.launch {
                        val full = viewModel.getWebApp(summary.id)
                        val handedOff = full?.let { WebToAppBuildSessionManager.resolveLocalHtmlProjectDir(context, it) }
                        if (handedOff != null) {
                            WebToAppDesign.openWindowsExport(
                                context = context,
                                sourceDir = handedOff.first.absolutePath,
                                entryFile = handedOff.second,
                                appName = full.name,
                            )
                        } else {
                            WebToAppDesign.openWindowsExport(context = context, appName = summary.name)
                        }
                    }
                },
                onExportAab = {
                    dismiss()
                    onExportAabForApp(summary.id)
                },
                onOpenInKiyoriBrowser = if (summary.url.startsWith("http://", ignoreCase = true) ||
                    summary.url.startsWith("https://", ignoreCase = true)
                ) {
                    {
                        dismiss()
                        WebToAppDesign.openUrlInBrowser(context, summary.url)
                    }
                } else {
                    null
                },
                onCreateShortcut = {
                    dismiss()
                    scope.launch {
                        val full = viewModel.getWebApp(summary.id) ?: return@launch
                        val message = when (val result = sharedExporter.createShortcut(full)) {
                            is ShortcutResult.Success -> Strings.shortcutCreatedSuccess
                            is ShortcutResult.Pending -> result.message
                            is ShortcutResult.PermissionRequired -> result.message
                            is ShortcutResult.Error -> result.message
                        }
                        snackbarHostState.showSnackbar(message)
                    }
                },
                onExportSource = {
                    dismiss()
                    scope.launch {
                        val full = viewModel.getWebApp(summary.id) ?: return@launch
                        val packed = withContext(Dispatchers.IO) {
                            runCatching { AppSourcePackager(context).pack(full) }
                        }
                        val file = packed.getOrNull()
                        val shared = file != null && AppSourcePackager(context).share(file)
                        if (!shared) {
                            packed.exceptionOrNull()?.let { AppLogger.e("HomeScreen", "Source export failed", it) }
                            snackbarHostState.showSnackbar(Strings.exportAppSourceFailed)
                        }
                    }
                },
                onShareApk = {
                    dismiss()
                    scope.launch {
                        val full = viewModel.getWebApp(summary.id) ?: return@launch
                        if (WebToAppBuildSessionManager.isBuilding(full.id)) {
                            snackbarHostState.showSnackbar("「${full.name}」正在构建中，已为你打开构建进度")
                            onBuildApk(full.id)
                            return@launch
                        }
                        snackbarHostState.showSnackbar(Strings.shareApkBuilding)
                        val result = runCatching {
                            WebToAppBuildSessionManager.buildAndAwait(
                                context = context,
                                webApp = full,
                                forceFullRebuild = false,
                                onProgress = { _, _ -> },
                            )
                        }.getOrElse { err ->
                            if (err is kotlinx.coroutines.CancellationException) return@launch
                            BuildResult.Error(err.message ?: Strings.unknownError)
                        }
                        when (result) {
                            is BuildResult.Success -> {
                                runCatching {
                                    val apkUri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.webtoapp.fileprovider",
                                        result.apkFile,
                                    )
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/vnd.android.package-archive"
                                        putExtra(Intent.EXTRA_STREAM, apkUri)
                                        putExtra(Intent.EXTRA_SUBJECT, Strings.shareApkTitle.replace("%s", full.name))
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(shareIntent, Strings.shareApkTitle.replace("%s", full.name)),
                                    )
                                }.onFailure { error ->
                                    shareFailureReport = buildActionFailureReport(
                                        title = Strings.apkShareFailed,
                                        action = BuildFailureAction.SHARE_APK_INTENT,
                                        webApp = full,
                                        summary = error.message ?: Strings.unknownError,
                                        throwable = error,
                                    )
                                }
                            }
                            is BuildResult.Error -> {
                                shareFailureReport = buildBuildFailureReport(full, result)
                            }
                        }
                    }
                },
                onMoveCategory = {
                    dismiss()
                    moveCategoryTargetApp = summary
                },
                onClearCache = {
                    dismiss()
                    clearCacheTargetApp = summary
                },
                onDelete = {
                    dismiss()
                    deleteAlsoInternalBuilds = false
                    deleteTargetApp = summary
                },
            )
        }
    }

    if (showCategoryEditor) {
        CategoryEditorDialog(
            category = editingCategory,
            onDismiss = {
                showCategoryEditor = false
                editingCategory = null
            },
            onSave = { name, icon ->
                val current = editingCategory
                if (current == null) {
                    viewModel.createCategory(name, icon)
                } else {
                    viewModel.updateCategory(current.copy(name = name, icon = icon))
                }
                showCategoryEditor = false
                editingCategory = null
            },
        )
    }

    moveCategoryTargetApp?.let { target ->
        MoveToCategoryDialog(
            appName = target.name,
            currentCategoryId = target.categoryId,
            categories = categories,
            onDismiss = { moveCategoryTargetApp = null },
            onMoveToCategory = { categoryId ->
                viewModel.moveAppToCategoryById(target.id, categoryId)
                moveCategoryTargetApp = null
            },
        )
    }

    deleteTargetApp?.let { target ->
        val targetBuilding = buildSessions[target.id]?.isActive == true
        WtaAlertDialog(
            onDismissRequest = { deleteTargetApp = null },
            icon = Icons.Outlined.DeleteOutline,
            iconTint = MaterialTheme.colorScheme.error,
            title = Strings.deleteConfirmTitle,
            content = {
                Text(
                    text = if (targetBuilding) {
                        "项目「${target.name}」正在后台构建中，请等待完成或先取消构建后再删除。"
                    } else {
                        "确定删除项目「${target.name}」吗？其本地源码资源与脚本配置将被移除；已导出到公开目录的 APK 不会受影响。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!targetBuilding) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(WtaRadius.Control))
                            .clickable { deleteAlsoInternalBuilds = !deleteAlsoInternalBuilds }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(
                            checked = deleteAlsoInternalBuilds,
                            onCheckedChange = { deleteAlsoInternalBuilds = it },
                        )
                        Text(
                            text = "同时清理该项目的内部历史 APK",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargetApp = null }) { Text(Strings.btnCancel) }
            },
            confirmButton = {
                if (targetBuilding) {
                    TextButton(
                        onClick = {
                            deleteTargetApp = null
                            onBuildApk(target.id)
                        },
                    ) { Text("查看构建") }
                } else {
                    TextButton(
                        onClick = {
                            val cleanBuilds = deleteAlsoInternalBuilds
                            deleteTargetApp = null
                            scope.launch {
                                val full = viewModel.getWebApp(target.id)
                                val resolvedPkg = full?.let { ApkBuilder.resolvePackageName(it) }
                                viewModel.deleteAppById(target.id)
                                if (cleanBuilds && resolvedPkg != null) {
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching {
                                            AppStudioArtifacts.deleteProjectBuilds(
                                                context = context,
                                                packageName = resolvedPkg,
                                                appName = full.name,
                                                keepCount = 0,
                                            )
                                        }.getOrNull()
                                    }
                                    if (result != null && result.removedCount > 0) {
                                        val freed = Formatter.formatFileSize(context, result.freedBytes)
                                        snackbarHostState.showSnackbar("已删除项目并清理 ${result.removedCount} 份内部构建（释放 $freed）")
                                    }
                                }
                            }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(Strings.btnDelete) }
                }
            },
        )
    }

    clearCacheTargetApp?.let { target ->
        WtaAlertDialog(
            onDismissRequest = { clearCacheTargetApp = null },
            icon = Icons.Outlined.CleaningServices,
            title = Strings.clearAppCacheTitle,
            text = Strings.clearAppCacheConfirm,
            dismissButton = {
                TextButton(onClick = { clearCacheTargetApp = null }) { Text(Strings.btnCancel) }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clearCacheTargetApp = null
                        scope.launch {
                            val full = viewModel.getWebApp(target.id) ?: return@launch
                            AppCacheCleaner.clearForApp(context, full)
                            snackbarHostState.showSnackbar("已清理「${target.name}」缓存")
                        }
                    },
                ) { Text(Strings.confirm) }
            },
        )
    }

    if (showDataBackupDialog) {
        DataBackupDialog(onDismiss = { showDataBackupDialog = false })
    }

    shareFailureReport?.let { report ->
        BuildFailureReportDialog(report = report, onDismiss = { shareFailureReport = null })
    }
}

@Composable
private fun ProjectsTabContent(
    homeBatch: HomeBatch,
    onRetryHome: () -> Unit,
    searchQuery: String,
    isSearchActive: Boolean,
    onSearchQueryChange: (String) -> Unit,
    categories: List<AppCategory>,
    selectedCategoryId: Long?,
    onCategorySelected: (Long?) -> Unit,
    onAddCategory: () -> Unit,
    onEditCategory: (AppCategory) -> Unit,
    onDeleteCategory: (AppCategory) -> Unit,
    onMoveCategory: (AppCategory, Int) -> Unit,
    onOpenSort: () -> Unit,
    homeViewMode: ThemeManager.HomeViewMode,
    buildSessions: Map<Long, BuildSessionSnapshot>,
    activeBuildSession: BuildSessionSnapshot?,
    activeBuildCount: Int,
    onOpenActiveBuild: (BuildSessionSnapshot) -> Unit,
    onCancelActiveBuild: (BuildSessionSnapshot) -> Unit,
    onPreviewApp: (WebAppSummary) -> Unit,
    onBuildApk: (Long) -> Unit,
    onMoreActions: (WebAppSummary) -> Unit,
    onOpenCreate: () -> Unit,
    onQuickCreateWeb: () -> Unit,
    onQuickCreateHtml: () -> Unit,
    onQuickCreateFrontend: () -> Unit,
    onOpenAiCreate: () -> Unit,
    onClearFilters: () -> Unit,
) {
    val overlayBottomPadding = LocalStudioOverlayBottomPaddingDp.current
    val readyBatch = homeBatch as? HomeBatch.Ready
    val totalAppCount = readyBatch?.all?.size ?: 0
    val apps = readyBatch?.visible.orEmpty()
    Column(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = isSearchActive,
            enter = expandVertically(WtaMotion.enterTween()) + fadeIn(WtaMotion.enterTween()),
            exit = shrinkVertically(WtaMotion.exitTween()) + fadeOut(WtaMotion.exitTween()),
        ) {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                WebToAppDesign.SearchField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "搜索项目名称或网址",
                )
            }
        }

        AnimatedVisibility(visible = activeBuildSession != null) {
            activeBuildSession?.let { session ->
                Surface(
                    onClick = { onOpenActiveBuild(session) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(WtaRadius.Card),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Column(Modifier.weight(1f)) {
                            val titleText = buildString {
                                append(if (session.phase == BuildSessionPhase.CANCELLING) "正在取消「${session.appName}」" else "正在打包「${session.appName}」 · ${session.progress}%")
                                if (activeBuildCount > 1) append("（共 $activeBuildCount 项）")
                            }
                            Text(
                                text = titleText,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (session.statusText.isNotBlank()) {
                                Text(
                                    text = session.statusText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (session.phase != BuildSessionPhase.CANCELLING) {
                            IconButton(
                                onClick = { onCancelActiveBuild(session) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "取消构建",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        if (totalAppCount > 0 || categories.isNotEmpty()) {
            CategoryTabRow(
                categories = categories,
                selectedCategoryId = selectedCategoryId,
                onCategorySelected = onCategorySelected,
                onAddCategory = onAddCategory,
                onEditCategory = onEditCategory,
                onDeleteCategory = onDeleteCategory,
                onMoveCategory = onMoveCategory,
                onManageCategories = onAddCategory,
                trailingContent = {
                    IconButton(onClick = onOpenSort, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Sort,
                            contentDescription = "排序方式",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        }

        when (homeBatch) {
            HomeBatch.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(bottom = overlayBottomPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            is HomeBatch.Failed -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp)
                        .padding(bottom = overlayBottomPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = studioString(R.string.wta_studio_load_failed, homeBatch.stage),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(
                        onClick = onRetryHome,
                        shape = RoundedCornerShape(WtaRadius.Control),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(studioString(R.string.wta_studio_retry))
                    }
                }
            }

            is HomeBatch.Ready -> {
                val isFiltering = searchQuery != homeBatch.query
                if (isFiltering && apps.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = overlayBottomPadding),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = studioString(R.string.wta_studio_filtering),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (apps.isEmpty()) {
                    ProjectsEmptyState(
                        hasAnyProjects = totalAppCount > 0,
                        onCreate = onOpenCreate,
                        onQuickCreateWeb = onQuickCreateWeb,
                        onQuickCreateHtml = onQuickCreateHtml,
                        onQuickCreateFrontend = onQuickCreateFrontend,
                        onOpenAi = onOpenAiCreate,
                        onClearFilters = onClearFilters,
                    )
                } else if (homeViewMode == ThemeManager.HomeViewMode.GRID) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 160.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = overlayBottomPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        gridItems(apps, key = { it.id }) { summary ->
                            ProjectGridCard(
                                summary = summary,
                                buildSession = buildSessions[summary.id],
                                onPreview = { onPreviewApp(summary) },
                                onBuild = { onBuildApk(summary.id) },
                                onMore = { onMoreActions(summary) },
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = overlayBottomPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(apps, key = { it.id }) { summary ->
                            ProjectListCard(
                                summary = summary,
                                buildSession = buildSessions[summary.id],
                                onPreview = { onPreviewApp(summary) },
                                onBuild = { onBuildApk(summary.id) },
                                onMore = { onMoreActions(summary) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectListCard(
    summary: WebAppSummary,
    buildSession: BuildSessionSnapshot?,
    onPreview: () -> Unit,
    onBuild: () -> Unit,
    onMore: () -> Unit,
) {
    val activeSession = buildSession?.takeIf { it.isActive }
    val subtitle = if (activeSession != null && activeSession.statusText.isNotBlank()) {
        activeSession.statusText
    } else {
        summary.url.takeIf { it.isNotBlank() } ?: summary.appType.kiyoriLabel()
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(WtaRadius.Card))
            .combinedClickable(onClick = onPreview, onLongClick = onMore),
        shape = RoundedCornerShape(WtaRadius.Card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProjectAvatar(summary = summary, size = 46.dp)
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = summary.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    ProjectTypePill(summary.appType.kiyoriLabel())
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = onBuild,
                shape = RoundedCornerShape(WtaRadius.Control),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 36.dp),
            ) {
                if (activeSession != null) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (activeSession.phase == BuildSessionPhase.CANCELLING) "取消中" else "${activeSession.progress}%",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Build,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("打包", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
            IconButton(onClick = onMore, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = "更多操作",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectGridCard(
    summary: WebAppSummary,
    buildSession: BuildSessionSnapshot?,
    onPreview: () -> Unit,
    onBuild: () -> Unit,
    onMore: () -> Unit,
) {
    val activeSession = buildSession?.takeIf { it.isActive }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(WtaRadius.Card))
            .combinedClickable(onClick = onPreview, onLongClick = onMore),
        shape = RoundedCornerShape(WtaRadius.Card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                ProjectAvatar(summary = summary, size = 44.dp)
                IconButton(onClick = onMore, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "更多操作",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = summary.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ProjectTypePill(summary.appType.kiyoriLabel())
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onBuild,
                    modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                    shape = RoundedCornerShape(WtaRadius.Control),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    if (activeSession != null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (activeSession.phase == BuildSessionPhase.CANCELLING) "取消中" else "构建 ${activeSession.progress}%",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    } else {
                        Icon(Icons.Outlined.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("打包", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectAvatar(
    summary: WebAppSummary,
    size: androidx.compose.ui.unit.Dp,
) {
    val iconPath = summary.iconPath
    if (!iconPath.isNullOrBlank()) {
        AppIconImage(
            model = iconPath,
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(WtaRadius.IconPlate)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(WtaRadius.IconPlate))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)),
            contentAlignment = Alignment.Center,
        ) {
            WtaAppTypeIcon(summary.appType, Modifier.size(size * 0.55f))
        }
    }
}

@Composable
private fun ProjectTypePill(label: String) {
    Surface(
        shape = RoundedCornerShape(WtaRadius.Badge),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun ProjectsEmptyState(
    hasAnyProjects: Boolean,
    onCreate: () -> Unit,
    onQuickCreateWeb: () -> Unit,
    onQuickCreateHtml: () -> Unit,
    onQuickCreateFrontend: () -> Unit,
    onOpenAi: () -> Unit,
    onClearFilters: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.size(64.dp),
            shape = RoundedCornerShape(WtaRadius.Card),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (hasAnyProjects) Icons.Outlined.SearchOff else Icons.Outlined.WebAsset,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = if (hasAnyProjects) "未找到匹配的项目" else "开始构建你的第一个应用",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (hasAnyProjects) {
                "可以调整搜索关键字或切换到“全部”分类查看所有项目。"
            } else {
                "将网址、本地 HTML 或前端工程封装为独立 Android APK / Windows 应用，或直接让 Kiyori AI 后台生成并一键打包。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
        Spacer(Modifier.height(20.dp))
        if (hasAnyProjects) {
            FilledTonalButton(
                onClick = onClearFilters,
                shape = RoundedCornerShape(WtaRadius.Control),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("清除筛选")
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onCreate,
                    shape = RoundedCornerShape(WtaRadius.Control),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("新建项目")
                }
                FilledTonalButton(
                    onClick = onOpenAi,
                    shape = RoundedCornerShape(WtaRadius.Control),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("AI 帮我制作")
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickStartChip(
                    icon = Icons.Outlined.Language,
                    label = "网址转应用",
                    onClick = onQuickCreateWeb,
                    modifier = Modifier.weight(1f),
                )
                QuickStartChip(
                    icon = Icons.Outlined.Code,
                    label = "离线 HTML",
                    onClick = onQuickCreateHtml,
                    modifier = Modifier.weight(1f),
                )
                QuickStartChip(
                    icon = Icons.Outlined.Web,
                    label = "前端工程",
                    onClick = onQuickCreateFrontend,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun QuickStartChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 64.dp),
        shape = RoundedCornerShape(WtaRadius.Control),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ToolsTabContent(
    onOpenAiChat: () -> Unit,
    onOpenWindowsExport: () -> Unit,
    onOpenPlayStore: () -> Unit,
    onOpenHostFiles: () -> Unit,
    publicExportDir: String?,
    onOpenInternalFiles: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenAppModifier: () -> Unit,
    onOpenBrowserKernel: () -> Unit,
    onOpenHostsAdBlock: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenRuntimeDeps: () -> Unit,
    onOpenLinuxEnvironment: () -> Unit,
    onOpenPortManager: () -> Unit,
) {
    val overlayBottomPadding = LocalStudioOverlayBottomPaddingDp.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = overlayBottomPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            GroupedSectionLabel("AI 与跨平台导出")
            WebToAppDesign.SettingsGroupCard {
                KiyoriToolRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Kiyori AI 协作打包",
                    subtitle = "调用 web_packager 工具自动生成网页、调整配置与构建 APK",
                    onClick = onOpenAiChat,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.DesktopWindows,
                    title = "导出 Windows 桌面应用",
                    subtitle = "将本地 HTML / 前端工程打包为 Windows 独立可执行压缩包",
                    onClick = onOpenWindowsExport,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.Verified,
                    title = "AAB 导出与发布检查",
                    subtitle = "生成 Android App Bundle 并核查上架策略要求",
                    onClick = onOpenPlayStore,
                )
            }
        }

        item {
            GroupedSectionLabel("产物、文件与备份")
            WebToAppDesign.SettingsGroupCard {
                KiyoriToolRow(
                    icon = Icons.Outlined.FolderOpen,
                    title = "在 Kiyori 文件管理中浏览导出产物",
                    subtitle = publicExportDir?.takeIf { it.isNotBlank() }?.let { "公开导出目录：$it" }
                        ?: "查看已构建的 APK、导出文件与工作区目录",
                    onClick = onOpenHostFiles,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.Inventory2,
                    title = "项目备份与签名恢复",
                    subtitle = "导入/导出项目数据包与独立应用签名证书",
                    onClick = onOpenBackup,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.Description,
                    title = "工程资源文件库",
                    subtitle = "管理项目本地 HTML、日志与附件资源",
                    onClick = onOpenInternalFiles,
                )
            }
        }

        item {
            GroupedSectionLabel("内核、扩展与分析")
            WebToAppDesign.SettingsGroupCard {
                KiyoriToolRow(
                    icon = Icons.Outlined.Extension,
                    title = "网页扩展与用户脚本",
                    subtitle = "管理注入脚本、扩展插件与脚本市场",
                    onClick = onOpenPlugins,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.Public,
                    title = "浏览器内核管理",
                    subtitle = "配置 WebView 与按需 GeckoView 运行时",
                    onClick = onOpenBrowserKernel,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.Shield,
                    title = "Hosts 与广告拦截规则",
                    subtitle = "维护站点过滤规则与订阅源",
                    onClick = onOpenHostsAdBlock,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.AppShortcut,
                    title = "应用修改与快捷克隆",
                    subtitle = "调整已安装应用图标、名称与快捷入口",
                    onClick = onOpenAppModifier,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.Analytics,
                    title = "使用统计与健康检查",
                    subtitle = "查看打包项目运行与站点可达性记录",
                    onClick = onOpenStats,
                )
            }
        }

        item {
            GroupedSectionLabel("本地服务与高级运行时")
            WebToAppDesign.SettingsGroupCard {
                KiyoriToolRow(
                    icon = Icons.Outlined.Memory,
                    title = "运行时依赖管理",
                    subtitle = "Node.js、Python、PHP、Go 等本地运行时下载与状态",
                    onClick = onOpenRuntimeDeps,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.Terminal,
                    title = "Linux 构建环境",
                    subtitle = "管理前端与后端工程所需的独立构建环境",
                    onClick = onOpenLinuxEnvironment,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.Router,
                    title = "本地端口管理",
                    subtitle = "查看与释放预览或本地服务占用的回环端口",
                    onClick = onOpenPortManager,
                )
            }
        }
    }
}

@Composable
private fun SettingsTabContent(
    homeViewMode: ThemeManager.HomeViewMode,
    onToggleViewMode: (ThemeManager.HomeViewMode) -> Unit,
    showDescriptions: Boolean,
    onToggleShowDescriptions: (Boolean) -> Unit,
    separateTasks: Boolean,
    onToggleSeparateTasks: (Boolean) -> Unit,
    advancedFeatures: Boolean,
    onToggleAdvancedFeatures: (Boolean) -> Unit,
    mcpEnabled: Boolean,
    mcpPort: Int,
    mcpToken: String,
    onToggleMcp: (Boolean) -> Unit,
    onCopyMcpToken: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenLicenses: () -> Unit,
) {
    val overlayBottomPadding = LocalStudioOverlayBottomPaddingDp.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = overlayBottomPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            GroupedSectionLabel("工坊偏好")
            WebToAppDesign.SettingsGroupCard {
                KiyoriSwitchRow(
                    icon = Icons.Outlined.GridView,
                    title = "项目网格视图",
                    subtitle = "开启后以双列卡片展示项目，关闭则使用紧凑列表",
                    checked = homeViewMode == ThemeManager.HomeViewMode.GRID,
                    onCheckedChange = { grid ->
                        onToggleViewMode(if (grid) ThemeManager.HomeViewMode.GRID else ThemeManager.HomeViewMode.LIST)
                    },
                )
                GroupRowDivider()
                KiyoriSwitchRow(
                    icon = Icons.Outlined.Subtitles,
                    title = "显示详细功能说明",
                    subtitle = "在编辑与构建选项下方显示辅助说明文案",
                    checked = showDescriptions,
                    onCheckedChange = onToggleShowDescriptions,
                )
                GroupRowDivider()
                KiyoriSwitchRow(
                    icon = Icons.Outlined.FilterNone,
                    title = "独立任务窗口预览",
                    subtitle = "预览应用在系统最近任务中以独立窗口卡片显示",
                    checked = separateTasks,
                    onCheckedChange = onToggleSeparateTasks,
                )
                GroupRowDivider()
                KiyoriSwitchRow(
                    icon = Icons.Outlined.Science,
                    title = "高级项目与服务运行时",
                    subtitle = "开放 Node.js、Python、PHP、WordPress、Go 与媒体应用创建和预览",
                    checked = advancedFeatures,
                    onCheckedChange = onToggleAdvancedFeatures,
                )
            }
        }

        item {
            GroupedSectionLabel("接口、权限与开源许可")
            WebToAppDesign.SettingsGroupCard {
                KiyoriSwitchRow(
                    icon = Icons.Outlined.Hub,
                    title = "本地 MCP 服务",
                    subtitle = if (mcpEnabled) "监听 127.0.0.1:$mcpPort（需令牌确认）" else "按需开启本机回环控制协议",
                    checked = mcpEnabled,
                    onCheckedChange = onToggleMcp,
                )
                if (mcpEnabled && mcpToken.isNotBlank()) {
                    GroupRowDivider()
                    KiyoriToolRow(
                        icon = Icons.Outlined.ContentCopy,
                        title = "复制 MCP 访问令牌",
                        subtitle = "已脱敏显示：${mcpToken.take(6)}••••",
                        onClick = onCopyMcpToken,
                    )
                }
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.Security,
                    title = "系统权限管理",
                    subtitle = "统一在 Kiyori 权限中心管理通知、存储与安装权限",
                    onClick = onOpenPermissions,
                )
                GroupRowDivider()
                KiyoriToolRow(
                    icon = Icons.Outlined.MenuBook,
                    title = "开源协议与第三方许可",
                    subtitle = "查看 WebToApp（Unlicense）及全部组件许可详情",
                    onClick = onOpenLicenses,
                )
            }
        }
    }
}

@Composable
private fun CreateProjectDrawerContent(
    commonOptions: List<CreateTypeOption>,
    advancedOptions: List<CreateTypeOption>,
    advancedEnabled: Boolean,
    onEnableAdvanced: () -> Unit,
    onOpenAiCreate: () -> Unit,
    onSelectOption: (CreateTypeOption) -> Unit,
) {
    var expandAdvanced by remember { mutableStateOf(advancedEnabled) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "新建打包项目",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )

        // AI 创作快捷卡片
        WtaCard(
            onClick = onOpenAiCreate,
            tone = WtaCardTone.Highlighted,
            contentPadding = PaddingValues(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "用 Kiyori AI 生成并打包",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "直接对话生成网页或调整配置，AI 自动调用 web_packager 打包 APK",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    )
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }

        Text(
            text = "常用类型",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        commonOptions.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { option ->
                    CreateTypeTile(
                        option = option,
                        onClick = { onSelectOption(option) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(WtaRadius.Control))
                .clickable { expandAdvanced = !expandAdvanced }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "高级与服务运行时（Node / Python / PHP / Go 等）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (expandAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        AnimatedVisibility(visible = expandAdvanced) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!advancedEnabled) {
                    Surface(
                        shape = RoundedCornerShape(WtaRadius.Control),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "高级运行时类型当前处于关闭状态，开启后即可创建、预览并打包。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onEnableAdvanced) { Text("立即开启") }
                        }
                    }
                }
                advancedOptions.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        pair.forEach { option ->
                            CreateTypeTile(
                                option = option,
                                enabled = advancedEnabled,
                                onClick = { onSelectOption(option) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateTypeTile(
    option: CreateTypeOption,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    WtaCard(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(WtaRadius.IconPlate))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (enabled) 0.72f else 0.3f)),
            contentAlignment = Alignment.Center,
        ) {
            option.icon()
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = option.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = option.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ProjectActionsDrawerContent(
    summary: WebAppSummary,
    onPreview: () -> Unit,
    onBuildApk: () -> Unit,
    onEditCore: () -> Unit,
    onEditFull: () -> Unit,
    onOpenAiAssist: () -> Unit,
    onExportWindows: () -> Unit,
    onExportAab: () -> Unit,
    onOpenInKiyoriBrowser: (() -> Unit)?,
    onCreateShortcut: () -> Unit,
    onExportSource: () -> Unit,
    onShareApk: () -> Unit,
    onMoveCategory: () -> Unit,
    onClearCache: () -> Unit,
    onDelete: () -> Unit,
) {
    val supportsDirectWindows = summary.appType == AppType.HTML || summary.appType == AppType.FRONTEND

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(bottom = 4.dp),
        ) {
            ProjectAvatar(summary = summary, size = 44.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = summary.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOf(summary.appType.kiyoriLabel(), summary.url)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 顶部四大高频操作：按实测文案宽度在 4 列 / 2×2 / 单列间自适应，避免窄屏或放大字号截断。
        StudioResponsiveQuickActions(
            items = listOf(
                StudioQuickActionItem(Icons.Outlined.PlayArrow, "预览", onPreview),
                StudioQuickActionItem(Icons.Outlined.Build, "打包 APK", onBuildApk),
                StudioQuickActionItem(Icons.Outlined.Edit, "编辑", onEditCore),
                StudioQuickActionItem(Icons.Outlined.AutoAwesome, "AI 协助", onOpenAiAssist),
            ),
        )

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )

        DrawerActionRow(Icons.Outlined.Tune, "完整项目配置", onEditFull)
        if (supportsDirectWindows) {
            DrawerActionRow(Icons.Outlined.DesktopWindows, "导出 Windows 应用（直接带入本项目）", onExportWindows)
        }
        DrawerActionRow(Icons.Outlined.Verified, "导出 AAB 与发布检查", onExportAab)
        DrawerActionRow(Icons.Outlined.Share, "构建并分享 APK", onShareApk)
        if (onOpenInKiyoriBrowser != null) {
            DrawerActionRow(Icons.AutoMirrored.Outlined.OpenInNew, "在 Kiyori 浏览器打开", onOpenInKiyoriBrowser)
        }
        DrawerActionRow(Icons.Outlined.AddToHomeScreen, "创建桌面快捷方式", onCreateShortcut)
        DrawerActionRow(Icons.Outlined.Archive, "导出项目源码包", onExportSource)
        DrawerActionRow(Icons.Outlined.FolderOpen, "移动到分类", onMoveCategory)
        DrawerActionRow(Icons.Outlined.CleaningServices, "清理运行缓存", onClearCache)
        DrawerActionRow(Icons.Outlined.DeleteOutline, "删除项目", onDelete, destructive = true)
    }
}

@Composable
private fun DrawerActionRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    highlighted: Boolean = false,
    destructive: Boolean = false,
) {
    val contentColor = when {
        destructive -> MaterialTheme.colorScheme.error
        highlighted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(WtaRadius.Control))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
            color = contentColor,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun GroupedSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp).semantics { heading() },
    )
}

@Composable
private fun GroupRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 62.dp, end = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )
}

@Composable
private fun KiyoriToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    StudioToolRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        onClick = onClick,
    )
}

@Composable
private fun KiyoriSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebToAppDesign.SettingsIconBadge(icon)
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        WtaSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun AppType.kiyoriLabel(): String = when (this) {
    AppType.WEB -> "网址"
    AppType.MULTI_WEB -> "多网页"
    AppType.HTML -> "HTML"
    AppType.FRONTEND -> "前端"
    AppType.GALLERY -> "图库"
    AppType.IMAGE -> "图片"
    AppType.VIDEO -> "视频"
    AppType.NODEJS_APP -> "Node.js"
    AppType.PYTHON_APP -> "Python"
    AppType.PHP_APP -> "PHP"
    AppType.WORDPRESS -> "WordPress"
    AppType.GO_APP -> "Go"
}

private fun AppListSort.kiyoriLabel(): String = when (this) {
    AppListSort.UPDATED_DESC -> "最近更新优先"
    AppListSort.CREATED_DESC -> "最新创建优先"
    AppListSort.NAME_ASC -> "按名称 A → Z"
    AppListSort.CUSTOM -> "自定义顺序"
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
