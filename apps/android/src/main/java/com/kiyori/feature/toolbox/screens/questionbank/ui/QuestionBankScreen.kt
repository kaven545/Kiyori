package com.kiyori.feature.toolbox.screens.questionbank.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.PendingChatDraftHandler
import com.kiyori.app.ai.components.LocalKiyoriAiDrawerOpen
import com.kiyori.feature.toolbox.screens.questionbank.LibraryBrowseStyle
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankTab
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.StudySubPage
import com.kiyori.ui.components.KiyoriBottomBarItem
import com.kiyori.ui.components.KiyoriBottomBarRow
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback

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

    var selectedTab by rememberSaveable { mutableStateOf(QuestionBankTab.LIBRARY) }
    var activeSubPage by rememberSaveable { mutableStateOf(StudySubPage.NONE) }
    var activeSettingsSubPage by rememberSaveable { mutableStateOf(QbSettingsSubPage.HOME) }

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

    fun handleInternalBack(): Boolean {
        return when {
            state.activeQuestionVersions != null -> {
                workspace.dismissQuestionVersions()
                false
            }
            state.activeSession != null && state.showReviewScreen -> {
                workspace.setShowReviewScreen(false)
                false
            }
            state.activeSession != null -> {
                workspace.closeActiveSession()
                false
            }
            activeSubPage != StudySubPage.NONE && state.activeOutline != null -> {
                workspace.closeCollectionOutline()
                false
            }
            (activeSubPage == StudySubPage.WRONG || activeSubPage == StudySubPage.FAVORITES) &&
                state.savedFolderPath.isNotEmpty() -> {
                workspace.navigateUpSavedFolder()
                false
            }
            activeSubPage != StudySubPage.NONE -> {
                activeSubPage = StudySubPage.NONE
                false
            }
            selectedTab == QuestionBankTab.AI -> {
                selectedTab = QuestionBankTab.LIBRARY
                false
            }
            selectedTab == QuestionBankTab.SETTINGS &&
                activeSettingsSubPage == QbSettingsSubPage.BANK_MANAGER &&
                state.manageFolderPath.isNotEmpty() -> {
                workspace.navigateUpManageFolder()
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
        handleInternalBack()
    }

    val activeSession = state.activeSession
    val showBottomBar = activeSession == null &&
        activeSubPage == StudySubPage.NONE &&
        selectedTab != QuestionBankTab.AI &&
        !(selectedTab == QuestionBankTab.LIBRARY && state.activeOutline != null) &&
        !(selectedTab == QuestionBankTab.SETTINGS && activeSettingsSubPage != QbSettingsSubPage.HOME)

    Box(Modifier.fillMaxSize()) {
        when {
            activeSession != null -> {
                QuestionBankPracticeScreen(
                    state = state,
                    session = activeSession,
                    workspace = workspace,
                    onClose = { workspace.closeActiveSession() },
                )
            }
            activeSubPage != StudySubPage.NONE -> {
                when (activeSubPage) {
                    StudySubPage.WRONG -> StudyItemsSubPage("wrong", state, workspace) {
                        workspace.closeCollectionOutline()
                        activeSubPage = StudySubPage.NONE
                    }
                    StudySubPage.FAVORITES -> StudyItemsSubPage("favorite", state, workspace) {
                        workspace.closeCollectionOutline()
                        activeSubPage = StudySubPage.NONE
                    }
                    StudySubPage.NOTES -> NotesSubPage(state, workspace) { activeSubPage = StudySubPage.NONE }
                    StudySubPage.HISTORY -> PracticeHistorySubPage(state, workspace) { activeSubPage = StudySubPage.NONE }
                    StudySubPage.BUILDER -> QuestionBankBuilderSubPage(state, workspace) { activeSubPage = StudySubPage.NONE }
                    StudySubPage.MOCK_EXAM -> MockExamSubPage(state, workspace) { activeSubPage = StudySubPage.NONE }
                    else -> activeSubPage = StudySubPage.NONE
                }
            }
            else -> {
                Column(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .weight(1f)
                            .consumeWindowInsets(
                                if (showBottomBar) WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                                else WindowInsets(0, 0, 0, 0),
                            ),
                    ) {
                        when (selectedTab) {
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
                                    PendingChatDraftHandler.setPendingDraft(prompt)
                                    selectedTab = QuestionBankTab.AI
                                },
                            )
                            QuestionBankTab.AI -> QuestionBankAiTab(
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
                            QuestionBankTab.SETTINGS -> QuestionBankManageTab(
                                state = state,
                                workspace = workspace,
                                activeSubPage = activeSettingsSubPage,
                                onNavigateSubPage = { activeSettingsSubPage = it },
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

                    if (showBottomBar) {
                        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                            KiyoriBottomBarRow {
                                QuestionBankTab.entries.forEach { tab ->
                                    val selected = selectedTab == tab
                                    KiyoriBottomBarItem(
                                        contentDescription = tab.label,
                                        onClick = { selectedTab = tab },
                                        label = tab.label,
                                        selected = selected,
                                        role = Role.Tab,
                                        contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    ) { modifier ->
                                        Icon(
                                            imageVector = when (tab) {
                                                QuestionBankTab.LIBRARY -> Icons.AutoMirrored.Outlined.MenuBook
                                                QuestionBankTab.SEARCH -> Icons.Outlined.Search
                                                QuestionBankTab.AI -> Icons.Outlined.AutoAwesome
                                                QuestionBankTab.SETTINGS -> Icons.Outlined.Settings
                                            },
                                            contentDescription = null,
                                            modifier = modifier,
                                        )
                                    }
                                }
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
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (showBottomBar) 64.dp else 16.dp),
        )
    }
}
