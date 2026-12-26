package com.kiyori.app.shell

import com.kiyori.ui.components.KiyoriAlertDialog
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.app.ai.AiHomeQuickAction
import com.kiyori.app.ai.components.LocalKiyoriAiHostSystemBackEnabled
import com.kiyori.app.ai.components.LocalKiyoriOpenFileManager
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.shell.KiyoriAdBlockSettingsPage
import com.kiyori.app.ai.shell.KiyoriBookmarkDrawerHost
import com.kiyori.app.ai.shell.KiyoriBrowserSettingsPage
import com.kiyori.app.ai.shell.KiyoriDownloadDrawerHost
import com.kiyori.app.ai.shell.KiyoriDownloadSettingsPage
import com.kiyori.app.ai.shell.KiyoriFileManagerSettingsPage
import com.kiyori.app.ai.shell.KiyoriMinusOnePage
import com.kiyori.app.ai.shell.KiyoriMinusOneQuickToolAction
import com.kiyori.app.ai.shell.KiyoriMinusOneQuickTool
import com.kiyori.app.ai.shell.KiyoriMinusOneQuickToolSource
import com.kiyori.app.ai.navigation.LocalAppNavigationModel
import com.kiyori.data.preferences.minusOneToolboxShortcutId
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.feature.toolbox.buildToolboxCatalog
import com.kiyori.feature.toolbox.DOCUMENT_TOOL_ID
import com.kiyori.feature.toolbox.MUSIC_TOOL_ID
import com.kiyori.feature.toolbox.WEATHER_TOOL_ID
import com.kiyori.feature.toolbox.READING_TOOL_ID
import com.kiyori.app.ai.shell.KiyoriMoreFeaturesSettingsPage
import com.kiyori.app.ai.shell.KiyoriNetworkProxySettingsPage
import com.kiyori.app.ai.shell.KiyoriPlayerSettingsPage
import com.kiyori.app.ai.shell.KiyoriSettingsHomePage
import com.kiyori.app.ai.shell.KiyoriSettingsSearchPage
import com.kiyori.app.ai.shell.KiyoriSettingsSearchTarget
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.feature.scanner.KiyoriCodeScannerPage
import com.kiyori.app.ai.shell.KiyoriToolboxSettingsPage
import com.kiyori.capability.browser.presentation.KiyoriBrowserWorkspaceRoute
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.feature.about.screens.KiyoriOpenSourceLicensesPage
import com.kiyori.feature.agreement.screens.KiyoriLegalDocument
import com.kiyori.feature.agreement.screens.KiyoriLegalDocumentScreen
import com.kiyori.feature.agreement.screens.KiyoriLegalDocumentsScreen
import com.kiyori.feature.documents.DocumentWorkbenchHost
import com.kiyori.feature.documents.DocumentWorkspace
import com.kiyori.feature.files.FileManagerScreen
import com.kiyori.feature.files.components.KiyoriFileManagerMinimizedIndicator
import com.kiyori.feature.files.rememberFileManagerViewModel
import com.kiyori.feature.toolbox.music.KiyoriMusicMinimizedIndicator
import com.kiyori.feature.toolbox.music.MusicPlayerPage
import com.kiyori.feature.toolbox.music.MusicSettingsPage
import com.kiyori.feature.toolbox.weather.ui.WeatherAppScreen
import com.kiyori.integration.ai.onboarding.KiyoriOnboardingScreen
import com.kiyori.integration.ai.onboarding.KiyoriPermissionsSettingsPage
import com.kiyori.ui.common.gestures.AiContentHorizontalGestureOwnership
import com.kiyori.ui.common.gestures.LocalAiContentHorizontalGestureOwnership
import com.kiyori.ui.components.buildKiyoriSwipeableTabSegments
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile

@Composable
internal fun KiyoriShellSurfaceThemeBoundary(
    settingsRoute: KiyoriSettingsRoute?,
    content: @Composable () -> Unit,
) {
    // 浏览器仅在自身工作区提供中性chrome。Shell覆盖层如果再次套浏览器主题，
    // 设置的开关、滑块和文件操作会丢失应用强调色，嵌套设置主题也无法恢复。
    // 同时包住设置列表和同级选择面板，确保它们共享严格的颜色provider。
    if (shouldProvideKiyoriSettingsTheme(settingsRoute)) {
        KiyoriSettingsTheme(content)
    } else {
        content()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun KiyoriAppShell(
    fileOpenRequest: com.kiyori.feature.files.models.FileManagerOpenRequest? = null,
    onFileOpenHandled: (Long) -> Unit = {},
    state: KiyoriShellState,
    onStateChange: (KiyoriShellState) -> Unit,
    aiHostIsRoot: Boolean,
    aiHomeGestureBlocked: Boolean,
    selectedAiEntryId: String?,
    aiDrawerEntries: List<NavigationEntrySpec>,
    isNetworkAvailable: Boolean,
    networkType: String,
    browserWindowCount: Int,
    onAiDrawerEntrySelected: (NavigationEntrySpec) -> Unit,
    onOpenDocumentOffice: (NavigationEntrySpec) -> Unit,
    onOpenToolboxEntry: (NavigationEntrySpec) -> Unit,
    onOpenAiHome: () -> Unit,
    onCloseAi: () -> Unit,
    onAiQuickAction: (AiHomeQuickAction) -> Unit,
    onAiHomeSettled: () -> Unit,
    onOpenBrowserWindows: () -> Unit,
    onQueueForegroundBrowserUrl: (String) -> Unit,
    onOpenBookmarkInTab: (String, Boolean) -> Unit,
    onOpenAccountConnectionsFromKiyoriSettings: () -> Unit,
    onOpenAiAssistantFromKiyoriSettings: () -> Unit,
    onOpenBrowserSettingsFromKiyoriSettings: () -> Unit,
    onOpenAppearanceSettingsFromKiyoriSettings: () -> Unit,
    onOpenDataSettingsFromKiyoriSettings: () -> Unit,
    onOpenSettingsDetail: (KiyoriSettingsDetail, KiyoriSettingsAnchor?) -> Unit,
    onOpenBrowserWorkspace: (KiyoriBrowserWorkspaceRoute) -> Unit,
    onSubmitWebSearch: (KiyoriWebSearchRequest) -> Unit,
    onRequestExit: () -> Unit,
    onExitApp: () -> Unit,
    browserHome: @Composable (Modifier, Boolean) -> Unit,
    aiHost: @Composable () -> Unit,
) {
    var fileOpenError by remember { mutableStateOf<String?>(null) }
    com.kiyori.feature.files.FileContentHost(
        fileOpenRequest, onOpenBrowserUrl = { url ->
            onQueueForegroundBrowserUrl(url)
            onStateChange(state.openBrowser(returnTarget = state.resolveExternalBrowserReturnTarget()))
        }, resolveDefault = true,
        onOpenMusic = { onStateChange(state.copy(musicVisible = true, musicSessionOpen = true)) },
        onFinished = { id, error -> fileOpenError = error; onFileOpenHandled(id) })
    fileOpenError?.let { message -> KiyoriAlertDialog(
        onDismissRequest = { fileOpenError = null }, title = { androidx.compose.material3.Text("无法打开文件") },
        text = { androidx.compose.material3.Text(message) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { fileOpenError = null }) { androidx.compose.material3.Text("知道了") } }) }
    val primaryPageState = rememberSaveableStateHolder()
    val parentBackOwner = checkNotNull(LocalOnBackPressedDispatcherOwner.current)
    val inactiveBackOwner = remember(parentBackOwner) {
        object : OnBackPressedDispatcherOwner {
            override val lifecycle = parentBackOwner.lifecycle
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
    }
    val pagerState =
        rememberPagerState(
            initialPage = state.softwareHomePage.pagerIndex,
            pageCount = { SoftwareHomePage.entries.size },
        )
    val latestState by rememberUpdatedState(state)
    val latestOnStateChange by rememberUpdatedState(onStateChange)
    val latestOnAiHomeSettled by rememberUpdatedState(onAiHomeSettled)
    val latestOnRequestExit by rememberUpdatedState(onRequestExit)
    val pagerFlingBehavior = PagerDefaults.flingBehavior(state = pagerState)
    val aiHomePagerGestureBridge =
        remember(pagerState) { KiyoriAiHomePagerGestureBridge(pagerState) }
    val aiContentHorizontalGestureOwnership =
        remember(aiHomePagerGestureBridge) {
            AiContentHorizontalGestureOwnership(
                onOwnershipChanged = aiHomePagerGestureBridge::updateContentGestureOwnership,
            )
        }

    var startupPreloadReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // LaunchedEffect 会在首帧绘制前启动；第二个帧信号到来时，首页首帧已经完成，
        // 此时再恢复相邻页和屏幕外 AI 页面的常驻预组合。
        withFrameNanos { }
        withFrameNanos { }
        startupPreloadReady = true
    }

    LaunchedEffect(state.primaryDestination, state.softwareHomePage) {
        if (
            state.primaryDestination == PrimaryDestination.SOFTWARE_HOME &&
                pagerState.settledPage != state.softwareHomePage.pagerIndex
        ) {
            pagerState.animateScrollToPage(state.softwareHomePage.pagerIndex)
        }
    }

    LaunchedEffect(
        pagerState,
        state.primaryDestination,
        state.child,
        state.isAiDrawerOpen,
        state.isBookmarkDrawerOpen,
        state.isDownloadDrawerOpen,
        aiHostIsRoot,
    ) {
        if (
            state.primaryDestination != PrimaryDestination.SOFTWARE_HOME ||
                state.child != null ||
                state.isAiDrawerOpen ||
                state.isBookmarkDrawerOpen ||
                state.isDownloadDrawerOpen ||
                !aiHostIsRoot
        ) {
            return@LaunchedEffect
        }
        val initialSettledPage = SoftwareHomePage.fromPagerIndex(pagerState.settledPage)
        if (
            shouldNotifyKiyoriAiHomeSettledForInitialPage(
                initialSettledPage = initialSettledPage,
                requestedPage = latestState.softwareHomePage,
            )
        ) {
            latestOnAiHomeSettled()
        }
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            // When Browser Home is released, this collector restarts before the requested
            // software-home animation settles. Its first value can still be the old page;
            // ignore only that unchanged snapshot so a newly settled AI page is never discarded.
            .dropWhile { pageIndex -> pageIndex == initialSettledPage.pagerIndex }
            .collect { pageIndex ->
                val page = SoftwareHomePage.fromPagerIndex(pageIndex)
                if (latestState.softwareHomePage != page) {
                    latestOnStateChange(latestState.showSoftwareHomePage(page))
                }
                if (page == SoftwareHomePage.AI_HOME) {
                    latestOnAiHomeSettled()
                }
            }
    }

    val fileManagerUiState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val settingsSearchUiState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    LaunchedEffect(state.fileManagerSessionOpen) {
        if (!state.fileManagerSessionOpen) fileManagerUiState.removeState("file-manager")
    }
    // 文件管理首页与会话共用同一个 ViewModel：会话关闭就销毁它会连同图片索引一起丢弃，
    // 使每次进入分类页都要重新遍历整个内部存储。首页停留期间保留实例，返回即命中缓存。
    val documentContext = LocalContext.current
    val documentWorkspace = remember(documentContext) { com.kiyori.feature.documents.DocumentWorkspace.getInstance(documentContext) }
    val navigationEntries = LocalAppNavigationModel.current?.navigationEntries.orEmpty()
    val appLocale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0] ?: java.util.Locale.getDefault()
    val minusOneToolboxCatalog = remember(navigationEntries, appLocale) { buildToolboxCatalog(navigationEntries, appLocale) }
    val minusOneToolboxQuickTools = remember(minusOneToolboxCatalog) { minusOneToolboxCatalog.map { tool ->
        KiyoriMinusOneQuickTool(tool.title, tool.icon, KiyoriIconRole.TOOLS, KiyoriMinusOneQuickToolAction.OPEN_TOOLBOX_ITEM,
            minusOneToolboxShortcutId(tool.id), KiyoriMinusOneQuickToolSource.TOOLBOX, tool.description,
            tool.keywords, toolboxItemId = tool.id, useGlyphRoleWhenDefault = true)
    } }
    fun handleMinusOneQuickTool(tool: KiyoriMinusOneQuickTool) {
        when (tool.action) {
            KiyoriMinusOneQuickToolAction.NONE -> Unit
            KiyoriMinusOneQuickToolAction.OPEN_WEB_SEARCH -> latestOnStateChange(latestState.openChild(KiyoriShellChild.FULL_SCREEN_WEB_SEARCH))
            KiyoriMinusOneQuickToolAction.OPEN_TOOLBOX -> latestOnStateChange(latestState.openToolbox(fromAi = false))
            KiyoriMinusOneQuickToolAction.OPEN_DATA_CLEANUP -> latestOnStateChange(latestState.openChild(KiyoriShellChild.DATA_CLEANUP))
            KiyoriMinusOneQuickToolAction.OPEN_DATA_BACKUP -> onOpenDataSettingsFromKiyoriSettings()
            KiyoriMinusOneQuickToolAction.EXIT_APP -> onExitApp()
            KiyoriMinusOneQuickToolAction.OPEN_AI_HOME -> onOpenAiHome()
            KiyoriMinusOneQuickToolAction.OPEN_BROWSER -> latestOnStateChange(latestState.openBrowser(KiyoriBrowserReturnTarget.MINUS_ONE_PAGE))
            KiyoriMinusOneQuickToolAction.OPEN_FILES_HOME -> latestOnStateChange(latestState.selectPrimary(PrimaryDestination.FILE_MANAGEMENT_HOME))
            KiyoriMinusOneQuickToolAction.OPEN_DUAL_PANE_FILES -> latestOnStateChange(latestState.openFileManager())
            KiyoriMinusOneQuickToolAction.OPEN_PHOTO_WORKBENCH -> com.kiyori.integration.camera.launchPhotoWorkbench(documentContext)
            KiyoriMinusOneQuickToolAction.OPEN_SCANNER -> latestOnStateChange(latestState.openSettings(KiyoriSettingsOrigin.MINUS_ONE_PAGE, KiyoriSettingsRoute.SCANNER))
            KiyoriMinusOneQuickToolAction.OPEN_SETTINGS_HOME -> latestOnStateChange(latestState.selectPrimary(PrimaryDestination.SETTINGS_HOME))
            KiyoriMinusOneQuickToolAction.OPEN_SETTINGS_SEARCH -> latestOnStateChange(latestState.openSettings(KiyoriSettingsOrigin.MINUS_ONE_PAGE, KiyoriSettingsRoute.SEARCH))
            KiyoriMinusOneQuickToolAction.OPEN_ACCOUNT_CONNECTIONS -> onOpenAccountConnectionsFromKiyoriSettings()
            KiyoriMinusOneQuickToolAction.OPEN_APPEARANCE_SETTINGS -> onOpenAppearanceSettingsFromKiyoriSettings()
            KiyoriMinusOneQuickToolAction.OPEN_NETWORK_PROXY -> latestOnStateChange(latestState.openSettings(KiyoriSettingsOrigin.MINUS_ONE_PAGE, KiyoriSettingsRoute.NETWORK_PROXY))
            KiyoriMinusOneQuickToolAction.OPEN_AD_BLOCK -> latestOnStateChange(latestState.openSettings(KiyoriSettingsOrigin.MINUS_ONE_PAGE, KiyoriSettingsRoute.AD_BLOCK_OVERVIEW))
            KiyoriMinusOneQuickToolAction.OPEN_PERMISSIONS -> latestOnStateChange(latestState.openSettings(KiyoriSettingsOrigin.MINUS_ONE_PAGE, KiyoriSettingsRoute.PERMISSIONS))
            KiyoriMinusOneQuickToolAction.OPEN_TOOLBOX_ITEM -> when (tool.toolboxItemId) {
                DOCUMENT_TOOL_ID -> {
                    if (latestState.child == KiyoriShellChild.MINUS_ONE_QUICK_TOOLS) latestOnStateChange(latestState.closeChild())
                    documentWorkspace.show()
                }
                MUSIC_TOOL_ID -> latestOnStateChange(latestState.closeChild().copy(musicVisible = true, musicSessionOpen = true))
                WEATHER_TOOL_ID -> latestOnStateChange(latestState.closeChild().openWeather())
                READING_TOOL_ID -> com.kiyori.integration.reading.ReaderLauncher.openShelf(documentContext)
                "toolbox.anima_local_generation" -> com.kiyori.integration.imagegeneration.NightmareLauncher.open(documentContext)
                "toolbox.html_packager" -> com.kiyori.integration.webtoapp.WebToAppLauncher.open(documentContext)
                "toolbox.runtime_performance" -> com.kiyori.integration.performance.PerformanceMonitorLauncher.open(documentContext)
                else -> {
                    // 动态扩展可能被停用或卸载，失效入口给出明确提示而不是崩溃。
                    val entry = minusOneToolboxCatalog.firstOrNull { it.id == tool.toolboxItemId }?.entry
                    if (entry != null) onOpenToolboxEntry(entry)
                    else android.widget.Toast.makeText(documentContext, "快捷工具入口当前不可用：${tool.title}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val fileManagerViewModel = if (state.musicSessionOpen || state.musicVisible || documentWorkspace.visible || state.fileManagerSessionOpen || state.child == KiyoriShellChild.FILE_MANAGER ||
        state.primaryDestination == PrimaryDestination.FILE_MANAGEMENT_HOME) rememberFileManagerViewModel(LocalContext.current) else null
    val catalogContext = LocalContext.current
    val catalogLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(fileManagerViewModel, state.primaryDestination, state.child, catalogLifecycle) {
        if (state.primaryDestination == PrimaryDestination.FILE_MANAGEMENT_HOME && state.child == null) {
            catalogLifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                fileManagerViewModel?.categoryCatalog?.ensureLoaded(
                    com.kiyori.feature.files.models.fileManagerCategoryAccessKey(catalogContext))
                kotlinx.coroutines.awaitCancellation()
            }
        }
    }
    val shortcutContext = LocalContext.current
    LaunchedEffect(state.fileManagerShortcutId, fileManagerViewModel) {
        val id = state.fileManagerShortcutId ?: return@LaunchedEffect
        val session = fileManagerViewModel ?: return@LaunchedEffect
        com.kiyori.feature.files.openFileManagerShortcut(shortcutContext, id, session)
        if (latestState.fileManagerShortcutId == id) latestOnStateChange(latestState.copy(fileManagerShortcutId = null, fileManagerCategory = null))
    }
    // 文件管理首页的 Linux / 工作区 / 回收站入口直接携带目标位置打开，不经过桌面快捷方式的哈希解析。
    LaunchedEffect(state.fileManagerPendingPath, state.fileManagerPendingEnvironment, fileManagerViewModel) {
        val path = state.fileManagerPendingPath ?: return@LaunchedEffect
        val environment = state.fileManagerPendingEnvironment
        val session = fileManagerViewModel ?: return@LaunchedEffect
        session.navigateToPath(path, environment)
        if (latestState.fileManagerPendingPath == path && latestState.fileManagerPendingEnvironment == environment) {
            latestOnStateChange(latestState.copy(fileManagerPendingPath = null, fileManagerPendingEnvironment = null))
        }
    }
    val shellChildOverlayVisible = shouldAnimateKiyoriShellChildOverlay(state)
    val dispatchShellBack: () -> Unit = {
        val transition = latestState.handleBack()
        when (transition.result) {
            KiyoriShellBackResult.CONSUMED -> latestOnStateChange(transition.state)
            KiyoriShellBackResult.REQUEST_EXIT -> latestOnRequestExit()
        }
    }

    BackHandler(
        enabled =
            state.child != KiyoriShellChild.FILE_MANAGER &&
            shouldEnableKiyoriShellBackHandler(
                aiHostIsRoot = aiHostIsRoot,
                primaryDestination = state.primaryDestination,
                isAiDrawerOpen = state.isAiDrawerOpen,
                isBookmarkDrawerOpen = state.isBookmarkDrawerOpen,
                isHistoryDrawerOpen = state.isHistoryDrawerOpen,
                isDownloadDrawerOpen = state.isDownloadDrawerOpen,
                settingsNavigation = state.settingsNavigation,
            ),
        onBack = dispatchShellBack,
    )

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().clipToBounds(),
    ) {
        val viewportWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val pagerReverseDirection = shouldReverseKiyoriPagerDrag(layoutDirection)
        val effectiveAiHomeGestureBlocked =
            resolveEffectiveAiHomeGestureBlocked(
                aiHomeGestureBlocked = aiHomeGestureBlocked,
                softwareHomePage = state.softwareHomePage,
            )
        val pagerAcceptsInput =
            !effectiveAiHomeGestureBlocked &&
                shouldAcceptKiyoriHomePagerInput(
                    state = state,
                    aiHostIsRoot = aiHostIsRoot,
                )
        val aiHomePagerGestureEnabled =
            pagerAcceptsInput &&
                pagerState.layoutInfo.pageSize > 0
        SideEffect {
            aiHomePagerGestureBridge.updateConfiguration(
                pageSizePx = pagerState.layoutInfo.pageSize.toFloat(),
                minimumFlingVelocityPxPerSecond =
                    with(density) {
                        KIYORI_HOME_PAGER_MIN_FLING_VELOCITY_DP_PER_SECOND.dp.toPx()
                    },
                layoutDirection = layoutDirection,
                externalGestureBlocked = effectiveAiHomeGestureBlocked,
            )
        }
        val aiPageOffset by remember(pagerState) {
            derivedStateOf {
                calculateKiyoriPagerPageOffset(
                    pagerState = pagerState,
                    page = SoftwareHomePage.AI_HOME.pagerIndex,
                )
            }
        }
        val centerPageOffset by remember(pagerState) {
            derivedStateOf {
                calculateKiyoriPagerPageOffset(
                    pagerState = pagerState,
                    page = SoftwareHomePage.HOME.pagerIndex,
                )
            }
        }

        val shouldCaptureShellGlass = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
        val homeLiquidBackdrop = if (shouldCaptureShellGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
        val primaryTabsLiquidBackdrop = if (shouldCaptureShellGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .then(if (homeLiquidBackdrop != null) Modifier.layerBackdrop(homeLiquidBackdrop) else Modifier)
                .zIndex(1f),
            userScrollEnabled = pagerAcceptsInput,
            flingBehavior = pagerFlingBehavior,
            beyondViewportPageCount = kiyoriStartupBeyondViewportPageCount(startupPreloadReady),
            key = { page -> page },
        ) { page ->
            when (SoftwareHomePage.fromPagerIndex(page)) {
                SoftwareHomePage.MINUS_ONE -> {
                    val musicWorkspace = remember(documentContext) { com.kiyori.runtime.player.MusicWorkspace.getInstance(documentContext) }
                    LaunchedEffect(documentWorkspace) { documentWorkspace.prepareSettings() }
                    KiyoriMinusOnePage(
                        favoriteCount = documentWorkspace.recent.count { it.favorite } + musicWorkspace.favorites.size,
                        localHistoryCount = documentWorkspace.recent.count { !it.historyRemoved } + musicWorkspace.history.size,
                        onOpenFavoritesDrawer = {
                            latestOnStateChange(latestState.openHistoryDrawer(favorites = true))
                        },
                        onOpenBookmarkDrawer = {
                            latestOnStateChange(latestState.openBookmarkDrawer())
                        },
                        onOpenHistoryDrawer = {
                            latestOnStateChange(latestState.openHistoryDrawer())
                        },
                        onOpenDownloadDrawer = {
                            latestOnStateChange(latestState.openDownloadDrawer())
                        },
                        onQuickToolClick = ::handleMinusOneQuickTool,
                        toolboxQuickTools = minusOneToolboxQuickTools,
                        onOpenAllQuickTools = { latestOnStateChange(latestState.openChild(KiyoriShellChild.MINUS_ONE_QUICK_TOOLS)) },
                        active = state.primaryDestination == PrimaryDestination.SOFTWARE_HOME && state.softwareHomePage == SoftwareHomePage.MINUS_ONE &&
                            state.child == null && state.settingsNavigation == null && !state.musicVisible && !state.weatherVisible && !documentWorkspace.visible &&
                            !state.isBookmarkDrawerOpen && !state.isHistoryDrawerOpen && !state.isDownloadDrawerOpen,
                        onClose = {
                            latestOnStateChange(
                                latestState.showSoftwareHomePage(SoftwareHomePage.HOME),
                            )
                        },
                    )
                }
                SoftwareHomePage.HOME ->
                    KiyoriSoftwareHomePage(
                        browserWindowCount = browserWindowCount,
                        onSearchClick = {
                            onStateChange(
                                state.openChild(KiyoriShellChild.FULL_SCREEN_WEB_SEARCH),
                            )
                        },
                        onAiClick = onOpenAiHome,
                        onAiQuickAction = onAiQuickAction,
                        onOpenWeather = { openCityManager ->
                            latestOnStateChange(latestState.openWeather(openCityManager = openCityManager))
                        },
                        onWindowsClick = onOpenBrowserWindows,
                    )
                SoftwareHomePage.AI_HOME -> Unit
            }
        }

        var primarySwipeHighlightDestination by remember { mutableStateOf<PrimaryDestination?>(null) }
        if (state.primaryDestination != PrimaryDestination.SOFTWARE_HOME) {
            if (state.primaryDestination == PrimaryDestination.BROWSER_HOME) {
                LaunchedEffect(Unit) { primarySwipeHighlightDestination = null }
                CompositionLocalProvider(
                    com.kiyori.design.theme.LocalKiyoriOpenAppearanceSettings provides onOpenAppearanceSettingsFromKiyoriSettings,
                ) {
                    browserHome(
                        Modifier
                            .fillMaxSize()
                            .zIndex(4f),
                        shouldEnableKiyoriBrowserHostBackHandler(state),
                    )
                }
            } else {
                // 主底栏排除首页与浏览器，仅在「工具箱 ⇄ 文件管理 ⇄ 设置」3 页之间支持跟手左右滑动切换。
                val swipeablePrimaryTabs = remember {
                    buildKiyoriSwipeableTabSegments(
                        tabs = PrimaryDestination.entries,
                        isStandalone = {
                            it == PrimaryDestination.SOFTWARE_HOME ||
                                it == PrimaryDestination.BROWSER_HOME
                        },
                    ).single().tabs
                }
                val targetPrimaryIndex = swipeablePrimaryTabs
                    .indexOf(state.primaryDestination)
                    .coerceAtLeast(0)
                val primaryRootPagerState = rememberPagerState(
                    initialPage = targetPrimaryIndex,
                    pageCount = { swipeablePrimaryTabs.size },
                )
                LaunchedEffect(targetPrimaryIndex) {
                    if (primaryRootPagerState.settledPage != targetPrimaryIndex &&
                        primaryRootPagerState.targetPage != targetPrimaryIndex
                    ) {
                        val jumpDistance = kotlin.math.abs(primaryRootPagerState.settledPage - targetPrimaryIndex)
                        if (jumpDistance > 1) {
                            primaryRootPagerState.scrollToPage(targetPrimaryIndex)
                        } else {
                            primaryRootPagerState.animateScrollToPage(targetPrimaryIndex)
                        }
                    }
                }
                LaunchedEffect(primaryRootPagerState) {
                    snapshotFlow { primaryRootPagerState.targetPage }
                        .distinctUntilChanged()
                        .collect { targetIdx ->
                            primarySwipeHighlightDestination = swipeablePrimaryTabs.getOrNull(targetIdx)
                        }
                }
                LaunchedEffect(primaryRootPagerState) {
                    snapshotFlow { primaryRootPagerState.settledPage }
                        .distinctUntilChanged()
                        .collect { settledIdx ->
                            val settledDest = swipeablePrimaryTabs.getOrNull(settledIdx) ?: return@collect
                            primarySwipeHighlightDestination = settledDest
                            if (latestState.primaryDestination in swipeablePrimaryTabs &&
                                latestState.primaryDestination != settledDest
                            ) {
                                latestOnStateChange(latestState.selectPrimary(settledDest))
                            }
                        }
                }
                DisposableEffect(Unit) {
                    onDispose { primarySwipeHighlightDestination = null }
                }
                val primaryRootSwipeEnabled =
                    shouldAllowKiyoriPrimaryRootPagerSwipe(
                        state = state,
                        documentWorkspaceVisible = documentWorkspace.visible,
                    )
                HorizontalPager(
                    state = primaryRootPagerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (primaryTabsLiquidBackdrop != null) Modifier.layerBackdrop(primaryTabsLiquidBackdrop) else Modifier)
                        .zIndex(4f),
                    userScrollEnabled = primaryRootSwipeEnabled,
                    beyondViewportPageCount = 1,
                    key = { index -> swipeablePrimaryTabs[index].name },
                ) { pageIndex ->
                    val pageDestination = swipeablePrimaryTabs[pageIndex]
                    primaryPageState.SaveableStateProvider(pageDestination.name) {
                        KiyoriPrimaryRootPage(
                            destination = pageDestination,
                            onOpenAccountConnections = onOpenAccountConnectionsFromKiyoriSettings,
                            onOpenAiAssistant = onOpenAiAssistantFromKiyoriSettings,
                            onOpenDocumentWorkbench = { DocumentWorkspace.getInstance(catalogContext).showLibrary() },
                            onOpenMusic = { onStateChange(state.copy(musicVisible = true, musicSessionOpen = true)) },
                            onOpenWeather = { onStateChange(state.openWeather()) },
                            onOpenTool = onOpenToolboxEntry,
                            onToolboxBack = if (state.toolboxReturnToAi) dispatchShellBack else null,
                            toolboxActive = state.primaryDestination == PrimaryDestination.MINI_APP_HOME &&
                                state.settingsNavigation == null && state.child == null,
                            toolboxSearching = state.toolboxSearching,
                            onToolboxSearchChange = { onStateChange(state.setToolboxSearching(it)) },
                            onOpenMiniAppSettings = {
                                onStateChange(state.openSettings(
                                    origin = if (state.primaryDestination == PrimaryDestination.MINI_APP_HOME)
                                        KiyoriSettingsOrigin.MINI_APP_HOME else KiyoriSettingsOrigin.BOTTOM_NAVIGATION,
                                    initialRoute = KiyoriSettingsRoute.MINI_APPS,
                                ))
                            },
                            onOpenAdBlockSettings = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.AD_BLOCK_OVERVIEW))
                            },
                            onOpenSettingsSearch = { onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.SEARCH)) },
                            onOpenSettingsScanner = { onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.SCANNER)) },
                            onOpenBrowserSettings = onOpenBrowserSettingsFromKiyoriSettings,
                            onOpenFileManagerLocation = { path, environment ->
                                onStateChange(state.openFileManager(path, environment))
                            },
                            onOpenCategory = { category ->
                                fileManagerViewModel?.categoryCatalog?.enter(category)
                                onStateChange(state.openFileManager(category = category))
                            },
                            categoryCounts = fileManagerViewModel?.categoryCatalog?.counts.orEmpty(),
                            fileManager = fileManagerViewModel,
                            fileHomePage = state.fileHomePage,
                            onFileHomePage = { latestOnStateChange(latestState.copy(fileHomePage = it)) },
                            fileHomeActive = state.primaryDestination == PrimaryDestination.FILE_MANAGEMENT_HOME &&
                                state.settingsNavigation == null && state.child == null && !documentWorkspace.visible,
                            onFileHomeBrowserUrl = { url ->
                                onQueueForegroundBrowserUrl(url)
                                latestOnStateChange(latestState.openBrowser(returnTarget = KiyoriBrowserReturnTarget.FILE_MANAGEMENT_HOME))
                            },
                            onFileHomeAiDialogue = onOpenAiHome,
                            onFileHomeBrowser = {
                                latestOnStateChange(latestState.openBrowser(returnTarget = KiyoriBrowserReturnTarget.FILE_MANAGEMENT_HOME))
                            },
                            onOpenDownloadSettings = {
                                onStateChange(
                                    state.openSettings(
                                        origin = KiyoriSettingsOrigin.BOTTOM_NAVIGATION,
                                        initialRoute = KiyoriSettingsRoute.DOWNLOAD,
                                    ),
                                )
                            },
                            onOpenMusicSettings = { onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.MUSIC)) },
                            onOpenPlayerSettings = {
                                onStateChange(
                                    state.openSettings(
                                        origin = KiyoriSettingsOrigin.BOTTOM_NAVIGATION,
                                        initialRoute = KiyoriSettingsRoute.PLAYER,
                                    ),
                                )
                            },
                            onOpenAppearanceSettings = onOpenAppearanceSettingsFromKiyoriSettings,
                            onOpenFileManagerSettings = {
                                onStateChange(state.openSettings(
                                    origin = if (state.primaryDestination == PrimaryDestination.FILE_MANAGEMENT_HOME)
                                        KiyoriSettingsOrigin.FILE_MANAGEMENT_HOME else KiyoriSettingsOrigin.BOTTOM_NAVIGATION,
                                    initialRoute = KiyoriSettingsRoute.FILE_MANAGER,
                                ))
                            },
                            onOpenDataSettings = onOpenDataSettingsFromKiyoriSettings,
                            onOpenMoreFeatures = {
                                onStateChange(
                                    state.openSettingsSurfaceRoute(KiyoriSettingsRoute.MORE_FEATURES),
                                )
                            },
                            onOpenVoiceCenter = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.VOICE_CENTER))
                            },
                            onOpenReadingSettings = {
                                com.kiyori.integration.reading.ReaderLauncher.openSettings(documentContext)
                            },
                            onOpenStoragePaths = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.STORAGE_PATHS))
                            },
                            onOpenPermissions = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.PERMISSIONS))
                            },
                            onOpenNetworkProxy = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.NETWORK_PROXY))
                            },
                            onOpenLogConsole = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.LOG_CONSOLE))
                            },
                            onOpenOnboardingReview = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.ONBOARDING_REVIEW))
                            },
                            onOpenAbout = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.ABOUT))
                            },
                            onOpenOpenSourceLicenses = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.OPEN_SOURCE_LICENSES))
                            },
                            onOpenUserAgreement = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.USER_AGREEMENT))
                            },
                            onOpenPrivacyPolicy = {
                                onStateChange(state.openSettingsSurfaceRoute(KiyoriSettingsRoute.PRIVACY_POLICY))
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        val forceAiHostFullscreen = !aiHostIsRoot
        val elevateAiHostAboveShellSurfaces =
            shouldElevateKiyoriAiHost(
                aiHostIsRoot = aiHostIsRoot,
                settingsPresentation = state.settingsNavigation?.presentation,
                primaryDestination = state.primaryDestination,
            )
        val aiHostRenderVisible =
            shouldRenderKiyoriAiHostLayer(
                state = state,
                elevateAiHostAboveShellSurfaces = elevateAiHostAboveShellSurfaces,
                aiPageOffset = aiPageOffset,
                documentWorkbenchVisible = documentWorkspace.visible,
            )
        val aiHostInteractive =
            shouldAllowKiyoriAiHostInteraction(
                state = state,
                elevateAiHostAboveShellSurfaces = elevateAiHostAboveShellSurfaces,
                aiPageOffset = aiPageOffset,
                documentWorkbenchVisible = documentWorkspace.visible,
            )
        val aiHostTranslationX =
            if (forceAiHostFullscreen) {
                0f
            } else {
                calculateKiyoriAiHostTranslation(
                    pageOffset = aiPageOffset,
                    viewportWidthPx = viewportWidthPx,
                )
            }
        KiyoriAiHostContainer(
            placed = aiHostRenderVisible,
            translationX = { aiHostTranslationX.roundToInt() },
            modifier =
                Modifier
                    .matchParentSize()
                    .zIndex(if (elevateAiHostAboveShellSurfaces) 20f else 2f),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .focusProperties { canFocus = aiHostInteractive }
                        .then(
                            if (aiHostInteractive) {
                                Modifier
                            } else {
                                // 抽屉或半透明覆盖层打开在 AI 首页之上时，屏蔽后台 AI 的焦点与读屏，
                                // 不再使用全屏透明指针拦截器，避免遮挡或吞噬软件首页与 Pager 触摸。
                                Modifier.clearAndSetSemantics { hideFromAccessibility() }
                            },
                        )
                        .observeKiyoriAiHomePagerGesture(
                            bridge = aiHomePagerGestureBridge,
                            enabled = aiHomePagerGestureEnabled && aiHostInteractive,
                            ownership = aiContentHorizontalGestureOwnership,
                        )
                        .scrollable(
                            state = aiHomePagerGestureBridge.scrollableState,
                            orientation = Orientation.Horizontal,
                            // HorizontalPager reverses LTR drag deltas before dispatching them to
                            // PagerState. The AI host sits above the pager, so it must use the same
                            // direction or a rightward drag is consumed against the last-page edge.
                            reverseDirection = pagerReverseDirection,
                            enabled = aiHomePagerGestureEnabled && aiHostInteractive,
                            flingBehavior = aiHomePagerGestureBridge.flingBehavior,
                        ),
            ) {
                if (
                    shouldComposeKiyoriAiHost(
                        aiHostIsRoot = aiHostIsRoot,
                        softwareHomePage = state.softwareHomePage,
                        startupPreloadReady = startupPreloadReady,
                    )
                ) {
                    CompositionLocalProvider(
                        com.kiyori.app.ai.navigation.LocalOpenDownloadDrawer provides {
                            latestOnStateChange(latestState.openDownloadDrawer())
                        },
                        // 保留 AI 子页的会话，但后台子页内部的 BackHandler 不能越过 Shell 接收系统返回。
                        LocalOnBackPressedDispatcherOwner provides
                            if (state.primaryDestination == PrimaryDestination.SOFTWARE_HOME ||
                                state.settingsNavigation?.presentation == KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL)
                                parentBackOwner else inactiveBackOwner,
                        LocalAiContentHorizontalGestureOwnership provides
                            aiContentHorizontalGestureOwnership,
                        LocalKiyoriAiHostSystemBackEnabled provides
                            shouldEnableKiyoriAiHostSystemBack(
                                state = state,
                                aiHostIsRoot = aiHostIsRoot,
                                settledPagerPage =
                                    SoftwareHomePage.fromPagerIndex(pagerState.settledPage),
                            ),
                        com.kiyori.ui.components.LocalKiyoriAiDrawerOpen provides state.isAiDrawerOpen,
                    ) {
                        CompositionLocalProvider(
                            LocalKiyoriOpenFileManager provides { onStateChange(latestState.openFileManager()) },
                            com.kiyori.app.ai.components.LocalKiyoriOpenSettingsHome provides {
                                latestOnStateChange(latestState.openSettings(origin = KiyoriSettingsOrigin.AI_HOST))
                            },
                            com.kiyori.app.ai.components.LocalKiyoriOpenDownloadSettings provides {
                                latestOnStateChange(latestState.openSettings(origin = KiyoriSettingsOrigin.AI_HOST,initialRoute = KiyoriSettingsRoute.DOWNLOAD))
                            },
                        ) { aiHost() }
                    }
                }
            }
        }

        // 该处理器在 Browser/AI 宿主之后、具体设置页面之前注册。这样所有 Shell 设置页面
        // 都能压住底层宿主，页面内弹窗和未保存确认仍可在随后注册并取得最高优先级。
        BackHandler(
            enabled =
                state.child == null &&
                    shouldEnableKiyoriSettingsHostBackHandler(
                        settingsNavigation = state.settingsNavigation,
                    ),
            onBack = dispatchShellBack,
        )

        AnimatedVisibility(
            visible = shellChildOverlayVisible,
            modifier = Modifier.fillMaxSize().zIndex(12f),
            enter = fadeIn() + slideInVertically(initialOffsetY = { height -> height / 18 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { height -> height / 24 }),
        ) {
            KiyoriShellSurfaceThemeBoundary(
                settingsRoute = null,
            ) {
                when (state.child) {
                    KiyoriShellChild.MINUS_ONE_QUICK_TOOLS -> KiyoriMinusOneQuickToolsPage(
                        toolboxQuickTools = minusOneToolboxQuickTools,
                        onBack = { latestOnStateChange(latestState.closeChild()) }, onOpen = ::handleMinusOneQuickTool,
                    )
                    KiyoriShellChild.FULL_SCREEN_WEB_SEARCH ->
                        KiyoriFullScreenWebSearchPage(
                            onBack = { onStateChange(state.closeChild()) },
                            onSubmitSearch = onSubmitWebSearch,
                            modifier = Modifier.fillMaxSize(),
                        )
                    KiyoriShellChild.DATA_CLEANUP ->
                        KiyoriDataCleanupPage(
                            onBack = { latestOnStateChange(latestState.closeChild()) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    KiyoriShellChild.FILE_MANAGER, null -> Unit
                }
            }
        }

        // 文件页是固定工作表面。设置返回、悬浮球恢复都直接呈现，不能重播通用 child 的滑入动画。
        if (state.child == KiyoriShellChild.FILE_MANAGER) {
            Box(Modifier.fillMaxSize().zIndex(12f)) {
                KiyoriShellSurfaceThemeBoundary(settingsRoute = null) {
                    fileManagerUiState.SaveableStateProvider("file-manager") {
                        FileManagerScreen(
                            onBack = { onStateChange(state.closeChild()) },
                            onOpenSettings = { onStateChange(state.openSettings(origin = KiyoriSettingsOrigin.FILE_MANAGER, initialRoute = KiyoriSettingsRoute.FILE_MANAGER)) },
                            sessionViewModel = fileManagerViewModel,
                            categoryStart = state.fileManagerCategory,
                            onOpenBrowser = {
                                onStateChange(latestState.minimizeFileManager().openBrowser(returnTarget = KiyoriBrowserReturnTarget.AI_HOME))
                            },
                            onOpenBrowserUrl = { url ->
                                onQueueForegroundBrowserUrl(url)
                                onStateChange(latestState.minimizeFileManager().openBrowser(returnTarget = KiyoriBrowserReturnTarget.AI_HOME))
                            },
                            onOpenAiDialogue = {
                                onOpenAiHome()
                                onStateChange(state.minimizeFileManager())
                            },
                        )
                    }
                }
            }
        }

        if (state.showsFileManagerIndicator) {
            val fileManagerContext = LocalContext.current
            KiyoriFileManagerMinimizedIndicator(
                onRestore = { onStateChange(latestState.openFileManager()) },
                onClose = {
                    if (fileManagerViewModel?.isWriting == true) {
                        android.widget.Toast.makeText(fileManagerContext, "文件操作进行中，请先返回文件管理器处理", android.widget.Toast.LENGTH_SHORT).show()
                    } else onStateChange(latestState.closeMinimizedFileManager())
                },
                modifier = Modifier.fillMaxSize().zIndex(15f),
            )
        }

        if (shouldPresentKiyoriSettingsOverlay(state)) {
            Box(
                modifier = Modifier.fillMaxSize().zIndex(12f),
            ) {
                // 设置 route 和 presentation 会在同一状态事务中变化。若这里继续复用
                // AnimatedVisibility，退出层会读取新的 HOME route 并与底部设置首页重复绘制，
                // 来源恢复时也会让设置首页重新淡入。设置 surface 必须直接呈现最终不透明状态。
                KiyoriShellSurfaceThemeBoundary(
                    settingsRoute = state.settingsNavigation?.currentRoute,
                ) {
                    when (state.settingsNavigation?.currentRoute) {
                        KiyoriSettingsRoute.HOME ->
                            KiyoriSettingsHomePage(
                                onOpenSearch = { onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.SEARCH)) },
                                onOpenScanner = { onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.SCANNER)) },
                                onOpenAccountConnections =
                                    onOpenAccountConnectionsFromKiyoriSettings,
                                onOpenAiAssistant = onOpenAiAssistantFromKiyoriSettings,
                                onOpenMiniAppSettings = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.MINI_APPS))
                                },
                                onOpenAdBlockSettings = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.AD_BLOCK_OVERVIEW))
                                },
                                onOpenBrowserSettings = {
                                    onStateChange(
                                        state.openSettingsRoute(KiyoriSettingsRoute.BROWSER),
                                    )
                                },
                                onOpenDownloadSettings = {
                                    onStateChange(
                                        state.openSettingsRoute(KiyoriSettingsRoute.DOWNLOAD),
                                    )
                                },
                                onOpenMusicSettings = { onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.MUSIC)) },
                                onOpenPlayerSettings = {
                                    onStateChange(
                                        state.openSettingsRoute(KiyoriSettingsRoute.PLAYER),
                                    )
                                },
                                onOpenFileManagerSettings = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.FILE_MANAGER))
                                },
                                onOpenAppearanceSettings =
                                    onOpenAppearanceSettingsFromKiyoriSettings,
                                onOpenDataSettings = onOpenDataSettingsFromKiyoriSettings,
                                onOpenMoreFeatures = {
                                    onStateChange(
                                        state.openSettingsSurfaceRoute(
                                            KiyoriSettingsRoute.MORE_FEATURES,
                                        ),
                                    )
                                },
                                onOpenVoiceCenter = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.VOICE_CENTER))
                                },
                                onOpenReadingSettings = {
                                    com.kiyori.integration.reading.ReaderLauncher.openSettings(documentContext)
                                },
                                onOpenStoragePaths = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.STORAGE_PATHS))
                                },
                                onOpenPermissions = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.PERMISSIONS))
                                },
                                onOpenNetworkProxy = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.NETWORK_PROXY))
                                },
                                onOpenLogConsole = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.LOG_CONSOLE))
                                },
                                onOpenOnboardingReview = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.ONBOARDING_REVIEW))
                                },
                                onOpenAbout = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.ABOUT))
                                },
                                onOpenOpenSourceLicenses = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.OPEN_SOURCE_LICENSES))
                                },
                                onOpenUserAgreement = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.USER_AGREEMENT))
                                },
                                onOpenPrivacyPolicy = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.PRIVACY_POLICY))
                                },
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.SEARCH ->
                            settingsSearchUiState.SaveableStateProvider(checkNotNull(state.settingsNavigation).sessionId) {
                                KiyoriSettingsSearchPage(
                                    onBack = { onStateChange(state.closeSettingsRoute()) },
                                    onOpen = { target ->
                                        when (target) {
                                            is KiyoriSettingsSearchTarget.Tool -> target.destination.open(documentContext)
                                            is KiyoriSettingsSearchTarget.Page -> onStateChange(state.openSettingsRoute(target.route))
                                            is KiyoriSettingsSearchTarget.Detail -> onOpenSettingsDetail(target.detail, target.anchor)
                                        }
                                    },
                                    initialQuery = state.pendingSettingsSearchQuery,
                                    onInitialQueryConsumed = { onStateChange(state.consumePendingSettingsSearchQuery()) },
                                )
                            }
                        KiyoriSettingsRoute.SCANNER ->
                            KiyoriCodeScannerPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                onOpenBrowser = { url ->
                                    onQueueForegroundBrowserUrl(url)
                                    onStateChange(state.closeSettingsRoute().openExternalDestination(KiyoriShellExternalDestination.BROWSER_HOME))
                                },
                            )
                        KiyoriSettingsRoute.MINI_APPS,
                        KiyoriSettingsRoute.TOOLBOX_LIBRARY,
                        KiyoriSettingsRoute.TOOLBOX_LAYOUT,
                        KiyoriSettingsRoute.TOOLBOX_FAVORITES,
                        KiyoriSettingsRoute.TOOLBOX_SHORTCUTS,
                        KiyoriSettingsRoute.TOOLBOX_GROUPS ->
                            KiyoriToolboxSettingsPage(
                                route = checkNotNull(state.settingsNavigation).currentRoute,
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                onOpenDetail = { detail -> onOpenSettingsDetail(detail, null) },
                                onRoute = { onStateChange(state.openSettingsRoute(it)) },
                                onOpenMusicSettings = { onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.MUSIC)) },
                                onOpenToolboxEntry = onOpenToolboxEntry,
                            )
                        KiyoriSettingsRoute.ANIMA_MODELS ->
                            com.kiyori.integration.anima.AnimaModelSettingsRoute(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                            )
                        KiyoriSettingsRoute.MORE_FEATURES ->
                            KiyoriMoreFeaturesSettingsPage(
                                onOpenStoragePaths = { onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.STORAGE_PATHS)) },
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                onOpenPermissions = {
                                    onStateChange(
                                        state.openSettingsRoute(
                                            KiyoriSettingsRoute.PERMISSIONS,
                                        ),
                                    )
                                },
                                onOpenOnboardingReview = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.ONBOARDING_REVIEW))
                                },
                                onOpenNetworkProxy = {
                                    onStateChange(
                                        state.openSettingsRoute(KiyoriSettingsRoute.NETWORK_PROXY),
                                    )
                                },
                                onOpenLogConsole = {
                                    onStateChange(
                                        state.openSettingsRoute(KiyoriSettingsRoute.LOG_CONSOLE),
                                    )
                                },
                                onOpenOpenSource = {
                                    onStateChange(
                                        state.openSettingsRoute(KiyoriSettingsRoute.OPEN_SOURCE_LICENSES),
                                    )
                                },
                                onOpenUserAgreement = {
                                    onStateChange(
                                        state.openSettingsRoute(KiyoriSettingsRoute.USER_AGREEMENT),
                                    )
                                },
                                onOpenPrivacyPolicy = {
                                    onStateChange(
                                        state.openSettingsRoute(KiyoriSettingsRoute.PRIVACY_POLICY),
                                    )
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.VOICE_CENTER ->
                            com.kiyori.app.ai.shell.KiyoriVoiceCenterSettingsPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                onOpenSttSettings = {
                                    onOpenSettingsDetail(KiyoriSettingsDetail.SPEECH_TO_TEXT_SETTINGS, null)
                                },
                                onOpenTtsSettings = {
                                    onOpenSettingsDetail(KiyoriSettingsDetail.TEXT_TO_SPEECH_SETTINGS, null)
                                },
                                onOpenVoiceWakeupSettings = {
                                    onOpenSettingsDetail(KiyoriSettingsDetail.VOICE_WAKEUP_SETTINGS, null)
                                },
                                onOpenReaderReadAloud = {
                                    com.kiyori.integration.reading.ReaderLauncher.openReadAloudSettings(documentContext)
                                },
                                onOpenSttWorkbench = {
                                    minusOneToolboxCatalog
                                        .firstOrNull { it.id == "toolbox.speech_to_text" }
                                        ?.entry
                                        ?.let(onOpenToolboxEntry)
                                },
                                onOpenTtsWorkbench = {
                                    minusOneToolboxCatalog
                                        .firstOrNull { it.id == "toolbox.text_to_speech" }
                                        ?.entry
                                        ?.let(onOpenToolboxEntry)
                                },
                                onOpenSearch = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.SEARCH))
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.ABOUT ->
                            com.kiyori.app.ai.shell.KiyoriSettingsAboutPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                onOpenOpenSourceLicenses = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.OPEN_SOURCE_LICENSES))
                                },
                                onOpenUserAgreement = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.USER_AGREEMENT))
                                },
                                onOpenPrivacyPolicy = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.PRIVACY_POLICY))
                                },
                                onOpenOnboardingReview = {
                                    onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.ONBOARDING_REVIEW))
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.NETWORK_PROXY ->
                            KiyoriNetworkProxySettingsPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.LOG_CONSOLE ->
                            com.kiyori.feature.toolbox.screens.logcat.LogConsoleSettingsPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                hasActiveWebSession = browserWindowCount > 0,
                                onOpenWebDebug = {
                                    onStateChange(
                                        state.closeSettingsRoute()
                                            .openExternalDestination(KiyoriShellExternalDestination.BROWSER_HOME),
                                    )
                                },
                                hasActivePlayerSession = state.musicSessionOpen,
                                onOpenPlayerDiagnostics = {
                                    onStateChange(
                                        state.closeSettingsRoute()
                                            .copy(musicVisible = true, musicSessionOpen = true),
                                    )
                                },
                                onOpenImageGenerationWorkbench = {
                                    com.kiyori.integration.imagegeneration.NightmareLauncher.open(documentContext)
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.PERMISSIONS ->
                            KiyoriPermissionsSettingsPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.ONBOARDING_REVIEW ->
                            KiyoriOnboardingScreen(
                                agreementAccepted = true,
                                onAgreementAccepted = {},
                                onComplete = { onStateChange(state.closeSettingsRoute()) },
                                startFromBeginning = true,
                                onExitReview = { onStateChange(state.closeSettingsRoute()) },
                            )
                        KiyoriSettingsRoute.AGREEMENT ->
                            KiyoriLegalDocumentsScreen(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.OPEN_SOURCE_LICENSES ->
                            KiyoriOpenSourceLicensesPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.USER_AGREEMENT ->
                            KiyoriLegalDocumentScreen(
                                document = KiyoriLegalDocument.USER_AGREEMENT,
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.PRIVACY_POLICY ->
                            KiyoriLegalDocumentScreen(
                                document = KiyoriLegalDocument.PRIVACY_POLICY,
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.BROWSER ->
                            KiyoriBrowserSettingsPage(
                                route = KiyoriSettingsRoute.BROWSER,
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                onNavigate = { route ->
                                    onStateChange(state.openSettingsRoute(route))
                                },
                                onOpenBrowserWorkspace = onOpenBrowserWorkspace,
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.STORAGE_PATHS ->
                            com.kiyori.app.ai.shell.KiyoriStoragePathsPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                onNavigate = { onStateChange(state.openSettingsRoute(it)) },
                                onOpenBackup = onOpenDataSettingsFromKiyoriSettings,
                            )
                        KiyoriSettingsRoute.ARTIFACT_STORAGE ->
                            com.kiyori.feature.settings.screens.ArtifactStorageSettingsScreen(
                                onBackPressed = { onStateChange(state.closeSettingsRoute()) },
                            )
                        KiyoriSettingsRoute.FILE_MANAGER ->
                            KiyoriFileManagerSettingsPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                onOpenPermissions = { onStateChange(state.openSettingsRoute(KiyoriSettingsRoute.PERMISSIONS)) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.DOWNLOAD ->
                            KiyoriDownloadSettingsPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.MUSIC -> MusicSettingsPage(onBack = { onStateChange(state.closeSettingsRoute()) })
                        KiyoriSettingsRoute.PLAYER ->
                            KiyoriPlayerSettingsPage(
                                onBack = { onStateChange(state.closeSettingsRoute()) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        KiyoriSettingsRoute.AD_BLOCK_OVERVIEW,
                        KiyoriSettingsRoute.AD_BLOCK_URL_RULES,
                        KiyoriSettingsRoute.AD_BLOCK_ELEMENT_RULES,
                        KiyoriSettingsRoute.AD_BLOCK_ALLOW_LIST,
                        KiyoriSettingsRoute.AD_BLOCK_SUBSCRIPTIONS,
                        -> KiyoriAdBlockSettingsPage(
                            route = state.settingsNavigation.currentRoute,
                            onBack = { onStateChange(state.closeSettingsRoute()) },
                            onNavigate = { route ->
                                onStateChange(state.openSettingsRoute(route))
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        KiyoriSettingsRoute.BROWSER_HOME_CUSTOMIZATION,
                        KiyoriSettingsRoute.BROWSER_PLUGIN_PERMISSIONS,
                        KiyoriSettingsRoute.BROWSER_TEXT_SIZE,
                        KiyoriSettingsRoute.BROWSER_PASSWORD_MANAGER,
                        -> KiyoriBrowserSettingsPage(
                            route = state.settingsNavigation.currentRoute,
                            onBack = { onStateChange(state.closeSettingsRoute()) },
                            onNavigate = { route ->
                                onStateChange(state.openSettingsRoute(route))
                            },
                            onOpenBrowserWorkspace = onOpenBrowserWorkspace,
                            modifier = Modifier.fillMaxSize(),
                        )
                        null -> Unit
                    }
                }
            }
        }

        val bottomBarAlpha =
            resolveKiyoriBottomBarAlpha(
                state = state,
                aiHostIsRoot = aiHostIsRoot,
                centerPageOffset = centerPageOffset,
            )
        if (state.musicSessionOpen && !state.musicVisible && !documentWorkspace.visible) {
            KiyoriMusicMinimizedIndicator(
                onRestore = { onStateChange(state.copy(musicVisible = true, musicSessionOpen = true)) },
                onClose = {
                    com.kiyori.runtime.player.PlayerSession.getInstance(documentContext).stopMusic()
                    onStateChange(state.copy(musicVisible = false, musicSessionOpen = false))
                },
                modifier = Modifier.fillMaxSize().zIndex(11f),
            )
        }
        if (bottomBarAlpha > 0.01f) {
                val highlightedPrimaryDestination =
                    if (state.primaryDestination != PrimaryDestination.SOFTWARE_HOME &&
                        state.primaryDestination != PrimaryDestination.BROWSER_HOME
                    ) {
                        primarySwipeHighlightDestination ?: state.primaryDestination
                    } else {
                        state.primaryDestination
                    }
                val activeBottomBarBackdrop = when (state.primaryDestination) {
                    PrimaryDestination.SOFTWARE_HOME -> homeLiquidBackdrop
                    PrimaryDestination.BROWSER_HOME -> null
                    else -> primaryTabsLiquidBackdrop
                }
                CompositionLocalProvider(
                    com.kiyori.design.theme.LocalLiquidGlassBackdrop provides activeBottomBarBackdrop,
                ) {
                    KiyoriBottomNavigation(
                        selectedDestination = highlightedPrimaryDestination,
                        alpha = bottomBarAlpha,
                        onDestinationSelected = { destination ->
                        onStateChange(
                            if (destination == PrimaryDestination.BROWSER_HOME) {
                                state.copy(toolboxReturnToAi = false).openExternalDestination(
                                    KiyoriShellExternalDestination.BROWSER_HOME,
                                )
                            } else {
                                state.selectPrimary(destination)
                            }
                        )
                        },
                        modifier = Modifier.zIndex(10f),
                    )
                }
        }

        if (state.musicVisible && !documentWorkspace.visible) {
            MusicPlayerPage(
                fileManager = fileManagerViewModel,
                onBack = { latestOnStateChange(latestState.copy(musicVisible = false)) },
                onClose = {
                    com.kiyori.runtime.player.PlayerSession.getInstance(documentContext).stopMusic()
                    latestOnStateChange(latestState.copy(musicVisible = false, musicSessionOpen = false))
                },
            )
        }

        if (state.weatherVisible && !documentWorkspace.visible) {
            WeatherAppScreen(
                onBack = { latestOnStateChange(latestState.closeWeather()) },
                initialOpenCityManager = state.weatherOpenCityManager,
            )
        }

        KiyoriDownloadDrawerHost(
            isVisible =
                shouldPresentKiyoriDownloadDrawer(
                    isDownloadDrawerOpen = state.isDownloadDrawerOpen,
                    aiHostIsRoot = aiHostIsRoot,
                ),
            onDismissRequest = {
                latestOnStateChange(latestState.closeDownloadDrawer())
            },
            onOpenDownloadSettings = {
                latestOnStateChange(
                    latestState
                        .closeDownloadDrawer()
                        .openSettings(
                            origin = KiyoriSettingsOrigin.BOTTOM_NAVIGATION,
                            initialRoute = KiyoriSettingsRoute.DOWNLOAD,
                        ),
                )
            },
            modifier = Modifier.fillMaxSize().zIndex(30f),
        )

        KiyoriHistoryDrawerHost(
            favoritesOnly = state.historyDrawerFavorites,
            onOpenMusic = { track ->
                val music = com.kiyori.runtime.player.MusicWorkspace.getInstance(documentContext)
                val player = com.kiyori.runtime.player.PlayerSession.getInstance(documentContext)
                player.playMusic(music.requests(listOf(track)), repeat = player.music.value.repeat, volume = player.music.value.volume)
                latestOnStateChange(latestState.closeHistoryDrawer().openExternalDestination(KiyoriShellExternalDestination.MUSIC))
            },
            onOpenDocument = { row ->
                documentWorkspace.open(row.source, row.name, row.environment)
                latestOnStateChange(latestState.closeHistoryDrawer())
            },
            isVisible =
                shouldPresentKiyoriHistoryDrawer(
                    isHistoryDrawerOpen = state.isHistoryDrawerOpen,
                    aiHostIsRoot = aiHostIsRoot,
                ),
            onDismissRequest = {
                latestOnStateChange(latestState.closeHistoryDrawer())
            },
            onOpenWebHistory = { url ->
                onQueueForegroundBrowserUrl(url)
                latestOnStateChange(
                    latestState
                        .closeHistoryDrawer()
                        .openExternalDestination(KiyoriShellExternalDestination.BROWSER_HOME),
                )
            },
            modifier = Modifier.fillMaxSize().zIndex(30f),
        )

        KiyoriBookmarkDrawerHost(
            isVisible =
                shouldPresentKiyoriBookmarkDrawer(
                    isBookmarkDrawerOpen = state.isBookmarkDrawerOpen,
                    aiHostIsRoot = aiHostIsRoot,
                ),
            onDismissRequest = {
                latestOnStateChange(latestState.closeBookmarkDrawer())
            },
            onOpenBookmark = { url ->
                onQueueForegroundBrowserUrl(url)
                latestOnStateChange(
                    latestState
                        .closeBookmarkDrawer()
                        .openExternalDestination(
                            KiyoriShellExternalDestination.BROWSER_HOME,
                        ),
                )
            },
            onOpenBookmarkInTab = { url, active ->
                onOpenBookmarkInTab(url, active)
                if (active) {
                    latestOnStateChange(
                        latestState.openExternalDestination(
                            KiyoriShellExternalDestination.BROWSER_HOME,
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxSize().zIndex(30f),
        )

        KiyoriModalAiDrawer(
            isOpen = state.isAiDrawerOpen,
            selectedEntryId = selectedAiEntryId,
            navigationEntries = aiDrawerEntries,
            isNetworkAvailable = isNetworkAvailable,
            networkType = networkType,
            onDismiss = { latestOnStateChange(latestState.closeAiDrawer()) },
            onClose = onCloseAi,
            onEntrySelected = onAiDrawerEntrySelected,
            onOpenDocument = {
                if (latestState.isAiDrawerOpen) {
                    latestOnStateChange(latestState.closeAiDrawer())
                    DocumentWorkspace.getInstance(catalogContext).showLibrary()
                }
            },
            onOpenMusic = {
                if (latestState.isAiDrawerOpen) latestOnStateChange(latestState.closeAiDrawer()
                    .copy(musicVisible = true, musicSessionOpen = true))
            },
            onOpenWeather = {
                if (latestState.isAiDrawerOpen) latestOnStateChange(latestState.closeAiDrawer().openWeather())
            },
            modifier = Modifier.fillMaxSize().zIndex(40f),
        )
        DocumentWorkbenchHost(onOpenOffice = onOpenDocumentOffice, fileManager = fileManagerViewModel, onFilesChanged = {
            fileManagerViewModel?.categoryCatalog?.invalidate()
            fileManagerViewModel?.refreshVisibleDirectories()
        }, onFileLocation = { path, environment ->
            latestOnStateChange(latestState.openFileManager(path, environment))
        }, onOpenAiDialogue = onOpenAiHome, onOpenBrowser = {
            latestOnStateChange(latestState.openExternalDestination(KiyoriShellExternalDestination.BROWSER_HOME))
        }, onOpenWebLink = { url ->
            onOpenBookmarkInTab(url, true)
            latestOnStateChange(latestState.openExternalDestination(KiyoriShellExternalDestination.BROWSER_HOME))
        })
    }
}

internal fun kiyoriStartupBeyondViewportPageCount(startupPreloadReady: Boolean): Int =
    if (startupPreloadReady) 1 else 0

internal fun shouldComposeKiyoriAiHost(
    aiHostIsRoot: Boolean,
    softwareHomePage: SoftwareHomePage,
    startupPreloadReady: Boolean,
): Boolean =
    startupPreloadReady || !aiHostIsRoot || softwareHomePage == SoftwareHomePage.AI_HOME

/**
 * 独立的 AI 宿主布局容器：
 * - 保持 `aiHost()` 组合与测量尺寸（维持输入草稿、会话滚动与流式协程存活）；
 * - 仅当 [placed] 为 true 时在 placement 阶段放置子节点并应用 [translationX]；
 * - 当 [placed] 为 false 时跳过子节点放置（child.isPlaced == false），彻底退出绘制、
 *   触摸命中、TalkBack 与键盘焦点链路，同时外层容器不挂任何指针输入或拦截器。
 */
@Composable
internal fun KiyoriAiHostContainer(
    placed: Boolean,
    translationX: () -> Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(
        content = content,
        modifier = modifier,
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (placed) {
                val offsetX = translationX()
                placeables.forEach { placeable ->
                    placeable.placeRelative(offsetX, 0)
                }
            }
        }
    }
}

internal fun shouldRenderKiyoriAiHostLayer(
    state: KiyoriShellState,
    elevateAiHostAboveShellSurfaces: Boolean,
    aiPageOffset: Float,
    documentWorkbenchVisible: Boolean = false,
): Boolean {
    if (elevateAiHostAboveShellSurfaces) return true
    if (documentWorkbenchVisible || state.musicVisible || state.weatherVisible) return false
    if (state.child != null || shouldPresentKiyoriSettingsOverlay(state)) return false
    if (state.primaryDestination != PrimaryDestination.SOFTWARE_HOME) return false
    return state.softwareHomePage == SoftwareHomePage.AI_HOME || abs(aiPageOffset) < 0.999f
}

internal fun shouldAllowKiyoriAiHostInteraction(
    state: KiyoriShellState,
    elevateAiHostAboveShellSurfaces: Boolean,
    aiPageOffset: Float,
    documentWorkbenchVisible: Boolean,
): Boolean {
    if (documentWorkbenchVisible || state.musicVisible || state.weatherVisible) return false
    if (state.child != null || shouldPresentKiyoriSettingsOverlay(state)) return false
    if (
        state.isAiDrawerOpen ||
            state.isBookmarkDrawerOpen ||
            state.isHistoryDrawerOpen ||
            state.isDownloadDrawerOpen
    ) {
        return false
    }
    if (elevateAiHostAboveShellSurfaces) return true
    return state.primaryDestination == PrimaryDestination.SOFTWARE_HOME &&
        (state.softwareHomePage == SoftwareHomePage.AI_HOME || abs(aiPageOffset) < 0.999f)
}

internal fun shouldElevateKiyoriAiHost(
    aiHostIsRoot: Boolean,
    settingsPresentation: KiyoriSettingsPresentation?,
    primaryDestination: PrimaryDestination = PrimaryDestination.SOFTWARE_HOME,
): Boolean {
    if (primaryDestination != PrimaryDestination.SOFTWARE_HOME &&
        settingsPresentation != KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL) return false
    if (aiHostIsRoot) {
        return false
    }
    // 非根 AI 路由需要保持挂载，但只有它本身是当前展示 owner 时才能覆盖 Shell。
    // 否则 Browser 来源恢复出的设置首页会被旧 AI 页面遮住，后续 Back 也会落到错误宿主。
    return when (settingsPresentation) {
        null,
        KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL,
        -> true
        KiyoriSettingsPresentation.PRIMARY_ROOT,
        KiyoriSettingsPresentation.SOURCE_OVERLAY,
        KiyoriSettingsPresentation.SUSPENDED_FOR_BROWSER_HOME,
        KiyoriSettingsPresentation.SUSPENDED_FOR_BROWSER_WORKSPACE,
        -> false
    }
}

internal fun shouldPresentKiyoriPluginLoading(
    state: KiyoriShellState,
    currentScreenIsAiChat: Boolean,
): Boolean {
    if (
        state.child != null ||
            state.isBookmarkDrawerOpen ||
            state.isHistoryDrawerOpen ||
            state.isDownloadDrawerOpen
    ) {
        return false
    }
    if (!currentScreenIsAiChat) {
        return shouldElevateKiyoriAiHost(
            aiHostIsRoot = false,
            settingsPresentation = state.settingsNavigation?.presentation,
            primaryDestination = state.primaryDestination,
        )
    }
    return state.primaryDestination == PrimaryDestination.SOFTWARE_HOME &&
        state.softwareHomePage == SoftwareHomePage.AI_HOME &&
        state.settingsNavigation == null
}

internal fun shouldNotifyKiyoriAiHomeSettledForInitialPage(
    initialSettledPage: SoftwareHomePage,
    requestedPage: SoftwareHomePage,
): Boolean =
    initialSettledPage == SoftwareHomePage.AI_HOME &&
        requestedPage == SoftwareHomePage.AI_HOME

internal fun shouldProvideKiyoriSettingsTheme(route: KiyoriSettingsRoute?): Boolean =
    route != null && route != KiyoriSettingsRoute.HOME

internal fun shouldAllowKiyoriPrimaryRootPagerSwipe(
    state: KiyoriShellState,
    documentWorkspaceVisible: Boolean = false,
): Boolean {
    // 停留在底部导航的「设置首页」本身允许向右滑回「文件管理」；仅当进入二级设置子页/Operit 详情页时锁定滑动。
    val settingsBlocksSwipe =
        state.settingsNavigation != null &&
            !(
                state.settingsNavigation.origin == KiyoriSettingsOrigin.BOTTOM_NAVIGATION &&
                    state.settingsNavigation.presentation == KiyoriSettingsPresentation.PRIMARY_ROOT &&
                    state.settingsNavigation.currentRoute == KiyoriSettingsRoute.HOME
            )
    return state.child == null &&
        !settingsBlocksSwipe &&
        !state.toolboxSearching &&
        !state.toolboxReturnToAi &&
        state.fileHomePage == null &&
        !state.isAiDrawerOpen &&
        !state.isBookmarkDrawerOpen &&
        !state.isHistoryDrawerOpen &&
        !state.isDownloadDrawerOpen &&
        !state.musicVisible &&
        !state.weatherVisible &&
        !documentWorkspaceVisible
}

internal fun shouldPresentKiyoriSettingsOverlay(state: KiyoriShellState): Boolean {
    // Settings 会话在文件管理 child 打开期间仍需保留，但不能继续组合在同一层级抢占绘制和 Back。
    // child 关闭后，原 route 与来源会话会从同一个 KiyoriShellState 直接恢复。
    if (state.child != null) {
        return false
    }
    val navigation = state.settingsNavigation ?: return false
    if (
        navigation.presentation == KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL ||
            navigation.presentation == KiyoriSettingsPresentation.SUSPENDED_FOR_BROWSER_HOME ||
            navigation.presentation ==
            KiyoriSettingsPresentation.SUSPENDED_FOR_BROWSER_WORKSPACE
    ) {
        return false
    }
    return !(
        navigation.origin == KiyoriSettingsOrigin.BOTTOM_NAVIGATION &&
            navigation.presentation == KiyoriSettingsPresentation.PRIMARY_ROOT &&
            navigation.currentRoute == KiyoriSettingsRoute.HOME
    )
}

internal fun shouldAnimateKiyoriShellChildOverlay(state: KiyoriShellState): Boolean =
    state.child == KiyoriShellChild.FULL_SCREEN_WEB_SEARCH || state.child == KiyoriShellChild.DATA_CLEANUP ||
        state.child == KiyoriShellChild.MINUS_ONE_QUICK_TOOLS

internal fun resolveEffectiveAiHomeGestureBlocked(
    aiHomeGestureBlocked: Boolean,
    softwareHomePage: SoftwareHomePage,
): Boolean = aiHomeGestureBlocked && softwareHomePage == SoftwareHomePage.AI_HOME

internal fun shouldAcceptKiyoriHomePagerInput(
    state: KiyoriShellState,
    aiHostIsRoot: Boolean,
): Boolean =
    aiHostIsRoot &&
        state.primaryDestination == PrimaryDestination.SOFTWARE_HOME &&
        state.child == null &&
        state.settingsNavigation == null &&
        !state.isAiDrawerOpen &&
        !state.isBookmarkDrawerOpen &&
        !state.isHistoryDrawerOpen &&
        !state.isDownloadDrawerOpen

internal fun shouldEnableKiyoriAiHostSystemBack(
    state: KiyoriShellState,
    aiHostIsRoot: Boolean,
    settledPagerPage: SoftwareHomePage,
): Boolean =
    shouldAcceptKiyoriHomePagerInput(
        state = state,
        aiHostIsRoot = aiHostIsRoot,
    ) &&
        state.softwareHomePage == SoftwareHomePage.AI_HOME &&
        settledPagerPage == SoftwareHomePage.AI_HOME

internal fun calculateKiyoriAiHostTranslation(
    pageOffset: Float,
    viewportWidthPx: Float,
): Float = -pageOffset * viewportWidthPx

internal fun shouldReverseKiyoriPagerDrag(layoutDirection: LayoutDirection): Boolean =
    layoutDirection == LayoutDirection.Ltr

internal fun shouldPresentKiyoriDownloadDrawer(
    isDownloadDrawerOpen: Boolean,
    aiHostIsRoot: Boolean,
): Boolean {
    // The download drawer belongs to the Shell. The retained AI route may be a child screen while
    // Minus-One is visible, so AI route depth must never cancel or hide this explicit user action.
    return isDownloadDrawerOpen
}

internal fun shouldPresentKiyoriBookmarkDrawer(
    isBookmarkDrawerOpen: Boolean,
    aiHostIsRoot: Boolean,
): Boolean = isBookmarkDrawerOpen

internal fun shouldPresentKiyoriHistoryDrawer(
    isHistoryDrawerOpen: Boolean,
    aiHostIsRoot: Boolean,
): Boolean = isHistoryDrawerOpen

internal fun shouldEnableKiyoriShellBackHandler(
    aiHostIsRoot: Boolean,
    isAiDrawerOpen: Boolean,
    isBookmarkDrawerOpen: Boolean,
    isHistoryDrawerOpen: Boolean,
    isDownloadDrawerOpen: Boolean,
    settingsNavigation: KiyoriSettingsNavigationState?,
    primaryDestination: PrimaryDestination = PrimaryDestination.SOFTWARE_HOME,
): Boolean =
    settingsNavigation == null &&
        (
            isBookmarkDrawerOpen ||
                isHistoryDrawerOpen ||
                isDownloadDrawerOpen ||
                ((aiHostIsRoot || primaryDestination != PrimaryDestination.SOFTWARE_HOME) && !isAiDrawerOpen)
        )

internal fun shouldEnableKiyoriSettingsHostBackHandler(
    settingsNavigation: KiyoriSettingsNavigationState?,
): Boolean = isKiyoriSettingsBackOwnedByShell(settingsNavigation)

/**
 * Browser Home stays composed behind Settings so its WebView and window state remain intact.
 *
 * Its BackHandlers must follow the visible Shell surface instead of callback registration age;
 * otherwise a Browser callback created after the long-lived Shell callbacks consumes Back through
 * the hidden webpage history. A suspended settings session intentionally hands ownership to the
 * Browser workspace until that workspace closes.
 */
internal fun shouldEnableKiyoriBrowserHostBackHandler(state: KiyoriShellState): Boolean {
    if (
        state.primaryDestination != PrimaryDestination.BROWSER_HOME ||
            state.child != null ||
            state.isAiDrawerOpen ||
            state.isBookmarkDrawerOpen ||
            state.isHistoryDrawerOpen ||
            state.isDownloadDrawerOpen
    ) {
        return false
    }
    return when (state.settingsNavigation?.presentation) {
        null,
        KiyoriSettingsPresentation.SUSPENDED_FOR_BROWSER_WORKSPACE,
        KiyoriSettingsPresentation.SUSPENDED_FOR_BROWSER_HOME,
        -> true
        KiyoriSettingsPresentation.PRIMARY_ROOT,
        KiyoriSettingsPresentation.SOURCE_OVERLAY,
        KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL,
        -> false
    }
}

@OptIn(ExperimentalFoundationApi::class)
internal fun calculateKiyoriPagerPageOffset(
    pagerState: PagerState,
    page: Int,
): Float = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction

internal fun resolveKiyoriBottomBarAlpha(
    state: KiyoriShellState,
    aiHostIsRoot: Boolean,
    centerPageOffset: Float,
): Float =
    when {
        (!aiHostIsRoot && state.primaryDestination == PrimaryDestination.SOFTWARE_HOME) ||
            state.child != null ||
            (
                state.settingsNavigation != null &&
                    !isKiyoriBottomNavigationSettingsHome(state)
            ) ||
            state.isAiDrawerOpen ||
            state.isBookmarkDrawerOpen ||
            state.isHistoryDrawerOpen ||
            state.isDownloadDrawerOpen ->
            0f
        state.primaryDestination == PrimaryDestination.SOFTWARE_HOME ->
            // The pager is the source of truth during a drag. Waiting for softwareHomePage to
            // settle would keep the navigation tree absent until the gesture has already ended.
            (1f - abs(centerPageOffset)).coerceIn(0f, 1f)
        !state.showsBottomBar -> 0f
        else -> 1f
    }

internal fun isKiyoriBottomNavigationSettingsHome(state: KiyoriShellState): Boolean {
    val navigation = state.settingsNavigation ?: return false
    return state.primaryDestination == PrimaryDestination.SETTINGS_HOME &&
        navigation.origin == KiyoriSettingsOrigin.BOTTOM_NAVIGATION &&
        navigation.presentation == KiyoriSettingsPresentation.PRIMARY_ROOT &&
        navigation.currentRoute == KiyoriSettingsRoute.HOME
}
