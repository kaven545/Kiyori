package com.kiyori.feature.toolbox.screens.questionbank.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FindInPage
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.app.ai.PendingChatDraftHandler
import com.kiyori.app.ai.components.LocalKiyoriAiDrawerOpen
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.toolbox.screens.questionbank.LibraryBrowseStyle
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankTab
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.StudySubPage
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem
import com.kiyori.ui.components.KiyoriSplitFloatingBottomBar
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.rememberKiyoriFloatingBottomBarClearance
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun QuestionBankScreen(
    onBack: () -> Unit,
    hasBackgroundImage: Boolean = false,
    onNavigateToSettings: () -> Unit = {},
    onNavigateToUserPreferences: () -> Unit = {},
    onNavigateToModelConfig: () -> Unit = {},
    onNavigateToModelPrompts: () -> Unit = {},
    onNavigateToPackageManager: () -> Unit = {},
    onLoading: (Boolean) -> Unit = {},
    onError: (String) -> Unit = {},
    onGestureConsumed: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val workspace = remember(appContext) { QuestionBankWorkspace.getInstance(appContext) }
    val state by workspace.state.collectAsState()
    val visible = LocalIsCurrentScreen.current
    val isAiDrawerOpen = LocalKiyoriAiDrawerOpen.current
    val snackbar = rememberKiyoriSnackbarFeedback()
    val reducedMotion = rememberKiyoriReducedMotion()

    var selectedTab by rememberSaveable { mutableStateOf(QuestionBankTab.LIBRARY) }
    // 记录进入全屏「AI 助手」前的来源 Tab，返回时精准回到来源页（如搜题页点「问 AI」后返回搜题页）
    var aiReturnTab by rememberSaveable { mutableStateOf(QuestionBankTab.LIBRARY) }
    var activeSubPage by rememberSaveable { mutableStateOf(StudySubPage.NONE) }
    var activeSettingsSubPage by rememberSaveable { mutableStateOf(QbSettingsSubPage.HOME) }
    // 错题本 / 收藏夹视图模式由外层统一持有（0=原路径目录树, 1=按时间列表），确保顶栏返回与系统返回逻辑完全一致
    var savedItemsViewMode by rememberSaveable { mutableIntStateOf(0) }
    // 当前活跃子页（刷题页 / 题库管理页等）注册的内部返回处理器：返回 true 表示已消费本次返回
    // 使用引用比对注销，防止同帧切换子视图时旧 DisposableEffect 的 onDispose 误清新视图处理器
    var activeChildBackHandler by remember { mutableStateOf<(() -> Boolean)?>(null) }

    fun registerChildBackHandler(handler: () -> Boolean): () -> Unit {
        activeChildBackHandler = handler
        return {
            if (activeChildBackHandler === handler) {
                activeChildBackHandler = null
            }
        }
    }

    LaunchedEffect(workspace) {
        workspace.initializeAsync()
    }

    LaunchedEffect(state.bannerMessage) {
        val msg = state.bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbar.show(msg)
            workspace.clearBanner()
        }
    }

    fun switchToTab(target: QuestionBankTab) {
        if (target == QuestionBankTab.AI && selectedTab != QuestionBankTab.AI) {
            aiReturnTab = selectedTab
        }
        selectedTab = target
    }

    val pickImportFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedTab = QuestionBankTab.SETTINGS
            activeSubPage = StudySubPage.NONE
            activeSettingsSubPage = QbSettingsSubPage.IMPORT
            workspace.stageImportFromUri(uri)
        }
    }

    fun launchImportPicker() {
        pickImportFile.launch(arrayOf("*/*"))
    }

    fun openSubPage(page: StudySubPage) {
        if (page == StudySubPage.IMPORT) {
            selectedTab = QuestionBankTab.SETTINGS
            activeSubPage = StudySubPage.NONE
            activeSettingsSubPage = QbSettingsSubPage.IMPORT
            launchImportPicker()
            return
        }
        if (page == StudySubPage.WRONG) {
            workspace.openSavedFolder("wrong", "")
        } else if (page == StudySubPage.FAVORITES) {
            workspace.openSavedFolder("favorite", "")
        }
        workspace.loadStudySubPageData()
        activeSubPage = page
    }

    fun hasActiveSavedItems(): Boolean = when (activeSubPage) {
        StudySubPage.WRONG -> state.wrongItems.isNotEmpty()
        StudySubPage.FAVORITES -> state.favorites.isNotEmpty()
        else -> false
    }

    /**
     * 统一内部返回分发（系统返回手势、物理返回键与 RouteBackGuard 共用）：
     * 返回 `false` 表示已由题库内部消费，返回 `true` 表示放行退出题库返回工具箱。
     */
    fun handleInternalBack(): Boolean {
        if (state.activeQuestionVersions != null) {
            workspace.dismissQuestionVersions()
            return false
        }
        activeChildBackHandler?.let { childHandler ->
            if (childHandler()) return false
        }
        return when {
            state.activeSession != null -> {
                val sess = state.activeSession!!
                if (sess.status == "complete" && !state.showReviewScreen) {
                    workspace.setShowReviewScreen(true)
                } else {
                    workspace.closeActiveSession()
                }
                false
            }
            activeSubPage != StudySubPage.NONE && state.activeOutline != null -> {
                workspace.closeCollectionOutline()
                false
            }
            (activeSubPage == StudySubPage.WRONG || activeSubPage == StudySubPage.FAVORITES) &&
                savedItemsViewMode == 0 &&
                hasActiveSavedItems() &&
                state.savedFolderPath.isNotEmpty() -> {
                workspace.navigateUpSavedFolder()
                false
            }
            activeSubPage != StudySubPage.NONE -> {
                activeSubPage = StudySubPage.NONE
                false
            }
            selectedTab == QuestionBankTab.AI -> {
                selectedTab = if (aiReturnTab == QuestionBankTab.AI) QuestionBankTab.LIBRARY else aiReturnTab
                false
            }
            selectedTab == QuestionBankTab.SETTINGS && activeSettingsSubPage != QbSettingsSubPage.HOME -> {
                activeSettingsSubPage = QbSettingsSubPage.HOME
                false
            }
            selectedTab == QuestionBankTab.LIBRARY && state.activeOutline != null -> {
                workspace.closeCollectionOutline()
                false
            }
            selectedTab == QuestionBankTab.LIBRARY &&
                state.browseStyle == LibraryBrowseStyle.DIRECTORY &&
                state.currentFolderPath.isNotEmpty() -> {
                workspace.navigateUpFolder()
                false
            }
            else -> true
        }
    }

    // 与 handleInternalBack 严格保持同一判断，避免分类模式或左侧 AI 抽屉打开时抢占或卡死返回键。
    val canHandleInternalBack =
        state.activeQuestionVersions != null ||
            activeChildBackHandler != null ||
            state.activeSession != null ||
            activeSubPage != StudySubPage.NONE ||
            selectedTab == QuestionBankTab.AI ||
            (selectedTab == QuestionBankTab.SETTINGS && activeSettingsSubPage != QbSettingsSubPage.HOME) ||
            (selectedTab == QuestionBankTab.LIBRARY && state.activeOutline != null) ||
            (selectedTab == QuestionBankTab.LIBRARY &&
                state.browseStyle == LibraryBrowseStyle.DIRECTORY &&
                state.currentFolderPath.isNotEmpty())

    RegisterRouteBackGuard { handleInternalBack() }
    BackHandler(enabled = visible && !isAiDrawerOpen && canHandleInternalBack) {
        if (handleInternalBack()) {
            onBack()
        }
    }

    val activeSession = state.activeSession
    var lastRenderedSession by remember { mutableStateOf(activeSession) }
    if (activeSession != null) {
        lastRenderedSession = activeSession
    }
    val topModeKey = when {
        activeSession != null -> "practice:${activeSession.sessionId}"
        activeSubPage != StudySubPage.NONE -> "sub:${activeSubPage.name}"
        else -> "tabs"
    }
    val showBottomBar = activeSession == null &&
        activeSubPage == StudySubPage.NONE &&
        selectedTab != QuestionBankTab.AI &&
        !(selectedTab == QuestionBankTab.LIBRARY && state.activeOutline != null) &&
        !(selectedTab == QuestionBankTab.SETTINGS && activeSettingsSubPage != QbSettingsSubPage.HOME)
    val floatingClearance = if (showBottomBar) rememberKiyoriFloatingBottomBarClearance() else 0.dp
    // 「AI 助手」已分离为左侧独立圆形悬浮按钮；右侧 3 个常规页面「题库 ⇄ 搜题 ⇄ 设置」构成完整连续可滑分段。
    val swipeableTabs = remember {
        listOf(QuestionBankTab.LIBRARY, QuestionBankTab.SEARCH, QuestionBankTab.SETTINGS)
    }
    val mainPagerState = rememberPagerState(
        initialPage = swipeableTabs.indexOf(selectedTab).coerceAtLeast(0),
        pageCount = { swipeableTabs.size },
    )
    val coroutineScope = rememberCoroutineScope()
    LaunchedEffect(mainPagerState) {
        snapshotFlow { mainPagerState.settledPage }
            .distinctUntilChanged()
            .collect { idx ->
                val settledTab = swipeableTabs.getOrNull(idx) ?: return@collect
                if (selectedTab in swipeableTabs && selectedTab != settledTab) {
                    selectedTab = settledTab
                }
            }
    }
    LaunchedEffect(selectedTab) {
        val targetIdx = swipeableTabs.indexOf(selectedTab)
        if (targetIdx >= 0 && mainPagerState.settledPage != targetIdx && mainPagerState.targetPage != targetIdx) {
            val jumpDistance = kotlin.math.abs(mainPagerState.settledPage - targetIdx)
            if (jumpDistance > 1) {
                mainPagerState.scrollToPage(targetIdx)
            } else {
                mainPagerState.animateScrollToPage(targetIdx)
            }
        }
    }
    val highlightedTab = if (selectedTab in swipeableTabs) {
        swipeableTabs.getOrElse(mainPagerState.targetPage) { selectedTab }
    } else {
        selectedTab
    }
    val tabGroupKey = if (selectedTab == QuestionBankTab.AI) "ai" else "main_tabs"

    val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
    val shouldCaptureGlass = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
    val qbBgBackdrop = if (shouldCaptureGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
    val qbContentBackdrop = if (shouldCaptureGlass) rememberLayerBackdrop() else null
    val qbBackdrop = if (qbBgBackdrop != null && qbContentBackdrop != null) {
        rememberCombinedBackdrop(qbBgBackdrop, qbContentBackdrop)
    } else {
        qbBgBackdrop ?: qbContentBackdrop
    }

    CompositionLocalProvider(LocalKiyoriFloatingBottomBarClearance provides floatingClearance) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (qbBgBackdrop != null) Modifier.layerBackdrop(qbBgBackdrop) else Modifier)
                    .background(MaterialTheme.colorScheme.background)
                    .kiyoriMistBackdrop(mist),
            )
            CompositionLocalProvider(com.kiyori.design.theme.LocalLiquidGlassBackdrop provides qbBgBackdrop) {
            AnimatedContent(
                targetState = topModeKey,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (qbContentBackdrop != null) Modifier.layerBackdrop(qbContentBackdrop) else Modifier),
                transitionSpec = {
                    val forward = targetState.startsWith("practice:") ||
                        (targetState.startsWith("sub:") && initialState == "tabs")
                    KiyoriMotion.sharedHorizontalTransition(
                        forward = forward,
                        reducedMotion = reducedMotion,
                    )
                },
                label = "qb_screen_mode",
            ) { modeKey ->
                when {
                    modeKey.startsWith("practice:") -> {
                        val sessionForRender = activeSession ?: lastRenderedSession
                        if (sessionForRender != null) {
                            QuestionBankPracticeScreen(
                                state = state,
                                session = sessionForRender,
                                workspace = workspace,
                                onRegisterBackHandler = { handler ->
                                    registerChildBackHandler {
                                        if (state.activeSession != null) handler() else false
                                    }
                                },
                                onClose = { workspace.closeActiveSession() },
                            )
                        }
                    }
                    modeKey.startsWith("sub:") -> {
                        val subPage = runCatching {
                            StudySubPage.valueOf(modeKey.removePrefix("sub:"))
                        }.getOrDefault(StudySubPage.NONE)
                        when (subPage) {
                            StudySubPage.WRONG -> StudyItemsSubPage(
                                kind = "wrong",
                                state = state,
                                workspace = workspace,
                                viewMode = savedItemsViewMode,
                                onViewModeChange = { savedItemsViewMode = it },
                                onBack = {
                                    workspace.closeCollectionOutline()
                                    activeSubPage = StudySubPage.NONE
                                },
                            )
                            StudySubPage.FAVORITES -> StudyItemsSubPage(
                                kind = "favorite",
                                state = state,
                                workspace = workspace,
                                viewMode = savedItemsViewMode,
                                onViewModeChange = { savedItemsViewMode = it },
                                onBack = {
                                    workspace.closeCollectionOutline()
                                    activeSubPage = StudySubPage.NONE
                                },
                            )
                            StudySubPage.NOTES -> NotesSubPage(state, workspace) { activeSubPage = StudySubPage.NONE }
                            StudySubPage.HISTORY -> PracticeHistorySubPage(state, workspace) { activeSubPage = StudySubPage.NONE }
                            StudySubPage.BUILDER -> QuestionBankBuilderSubPage(state, workspace) { activeSubPage = StudySubPage.NONE }
                            StudySubPage.MOCK_EXAM -> MockExamSubPage(state, workspace) { activeSubPage = StudySubPage.NONE }
                            else -> activeSubPage = StudySubPage.NONE
                        }
                    }
                    else -> {
                        AnimatedContent(
                            targetState = tabGroupKey,
                            transitionSpec = {
                                val forward = targetState == "ai"
                                KiyoriMotion.sharedHorizontalTransition(
                                    forward = forward,
                                    reducedMotion = reducedMotion,
                                )
                            },
                            label = "qb_tab_group",
                        ) { groupKey ->
                            when (groupKey) {
                                "main_tabs" -> {
                                    val canSwipeMainTabs = showBottomBar &&
                                        state.activeOutline == null &&
                                        activeSettingsSubPage == QbSettingsSubPage.HOME &&
                                        !(selectedTab == QuestionBankTab.LIBRARY &&
                                            state.browseStyle == LibraryBrowseStyle.DIRECTORY &&
                                            state.currentFolderPath.isNotEmpty())
                                    HorizontalPager(
                                        state = mainPagerState,
                                        modifier = Modifier.fillMaxSize(),
                                        userScrollEnabled = canSwipeMainTabs,
                                        beyondViewportPageCount = 1,
                                        key = { idx -> swipeableTabs[idx].name },
                                    ) { pageIdx ->
                                        when (swipeableTabs[pageIdx]) {
                                            QuestionBankTab.LIBRARY -> QuestionBankLibraryTab(
                                                state = state,
                                                workspace = workspace,
                                                onBack = onBack,
                                                onOpenSubPage = ::openSubPage,
                                                onPickImportFile = ::launchImportPicker,
                                            )
                                            QuestionBankTab.SEARCH -> QuestionBankSearchTab(
                                                state = state,
                                                workspace = workspace,
                                                onBack = onBack,
                                                onAskAiForQuestion = { q ->
                                                    val prompt = buildString {
                                                        append("请解析这道${q.typeLabel}：\n")
                                                        append(q.stem)
                                                        if (q.options.isNotEmpty()) {
                                                            append("\n")
                                                            q.options.forEach { append("${it.label}. ${it.text}\n") }
                                                        }
                                                    }
                                                    PendingChatDraftHandler.setPendingDraft(prompt, source = "question_bank")
                                                    switchToTab(QuestionBankTab.AI)
                                                },
                                            )
                                            else -> QuestionBankManageTab(
                                                state = state,
                                                workspace = workspace,
                                                activeSubPage = activeSettingsSubPage,
                                                onNavigateSubPage = { activeSettingsSubPage = it },
                                                onRegisterBackHandler = ::registerChildBackHandler,
                                                onBack = onBack,
                                                onPickImportFile = ::launchImportPicker,
                                                onOpenStudySubPage = ::openSubPage,
                                                onOpenCollectionInLibrary = { colId ->
                                                    activeSettingsSubPage = QbSettingsSubPage.HOME
                                                    selectedTab = QuestionBankTab.LIBRARY
                                                    workspace.openCollectionOutline(colId)
                                                },
                                            )
                                        }
                                    }
                                }
                                else -> QuestionBankAiTab(
                                    hasBackgroundImage = hasBackgroundImage,
                                    onNavigateToSettings = onNavigateToSettings,
                                    onNavigateToUserPreferences = onNavigateToUserPreferences,
                                    onNavigateToModelConfig = onNavigateToModelConfig,
                                    onNavigateToModelPrompts = onNavigateToModelPrompts,
                                    onNavigateToPackageManager = onNavigateToPackageManager,
                                    onLoading = onLoading,
                                    onError = onError,
                                    onGestureConsumed = onGestureConsumed,
                                )
                            }
                        }
                    }
                }
            }
            }

            state.activeQuestionVersions?.let { detail ->
                QbQuestionVersionsDialog(
                    detail = detail,
                    onDismiss = { workspace.dismissQuestionVersions() },
                )
            }

            SnackbarHost(
                hostState = snackbar.hostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showBottomBar) floatingClearance else 0.dp)
                    .then(if (showBottomBar) Modifier else Modifier.navigationBarsPadding())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )

            if (showBottomBar) {
                CompositionLocalProvider(
                    com.kiyori.design.theme.LocalLiquidGlassBackdrop provides qbBackdrop,
                ) {
                    KiyoriSplitFloatingBottomBar(
                        leadingIcon = Icons.Outlined.AutoAwesome,
                        leadingContentDescription = QuestionBankTab.AI.label,
                        onLeadingClick = { switchToTab(QuestionBankTab.AI) },
                        leadingSelected = highlightedTab == QuestionBankTab.AI,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    ) {
                        swipeableTabs.forEach { tab ->
                            val selected = highlightedTab == tab
                            KiyoriFloatingCapsuleBottomBarItem(
                                contentDescription = tab.label,
                                onClick = {
                                    val targetIdx = swipeableTabs.indexOf(tab)
                                    selectedTab = tab
                                    if (targetIdx >= 0) {
                                        coroutineScope.launch {
                                            if (kotlin.math.abs(mainPagerState.currentPage - targetIdx) > 1) {
                                                mainPagerState.scrollToPage(targetIdx)
                                            } else {
                                                mainPagerState.animateScrollToPage(targetIdx)
                                            }
                                        }
                                    }
                                },
                                label = tab.label,
                                selected = selected,
                                role = Role.Tab,
                                contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            ) { modifier ->
                                when (tab) {
                                    QuestionBankTab.LIBRARY -> Icon(
                                        imageVector = if (selected) Icons.AutoMirrored.Rounded.MenuBook else Icons.AutoMirrored.Outlined.MenuBook,
                                        contentDescription = null,
                                        modifier = modifier,
                                    )
                                    QuestionBankTab.SEARCH -> Icon(
                                        imageVector = if (selected) Icons.Rounded.FindInPage else Icons.Outlined.FindInPage,
                                        contentDescription = null,
                                        modifier = modifier,
                                    )
                                    QuestionBankTab.SETTINGS -> Icon(
                                        painter = painterResource(
                                            if (selected) R.drawable.ic_kiyori_tool_settings_selected_fill
                                            else R.drawable.ic_kiyori_tool_settings,
                                        ),
                                        contentDescription = null,
                                        modifier = modifier,
                                    )
                                    QuestionBankTab.AI -> Unit
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
