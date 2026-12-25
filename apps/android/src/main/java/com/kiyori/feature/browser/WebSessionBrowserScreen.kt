package com.kiyori.feature.browser

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserAdMarkingMove
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserAdMarkingNavigationPolicy
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadPromptState
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionAdMarkingOverlay
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmark
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkDraft
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BookmarkRemoval
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkMutation
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserHostState
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserNetworkEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserPluginRoute
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserSheetRoute
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntryKey
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionPendingDialogState
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionSearchRecord
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionUserscriptWorkbenchTab
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.areBrowserHomeUrlsEquivalent
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.treeEntries
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.currentPluginRoute
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.popBrowserPluginRoute
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.pushBrowserPluginRoute
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.browser.WebSessionBrowserNetworkLog
import com.kiyori.feature.browser.WebSessionBrowserSearchScreen
import com.kiyori.feature.browser.WebSessionBrowserTopBar
import com.kiyori.feature.browser.chrome.WebSessionBrowserBottomBar
import com.kiyori.feature.browser.chrome.WebSessionBrowserBottomDrawer
import com.kiyori.feature.browser.chrome.WebSessionBrowserMenuDrawer
import com.kiyori.feature.browser.chrome.WebSessionBrowserTabOverview
import com.kiyori.feature.browser.chrome.resolveWebSessionBrowserChromeLayout
import com.kiyori.runtime.browser.browser.BookmarkReadState
import com.kiyori.runtime.browser.browser.BrowserAdBlockState
import com.kiyori.runtime.browser.browser.BrowserDiagnosticScope
import com.kiyori.runtime.browser.browser.BrowserDownloadEngine
import com.kiyori.runtime.browser.browser.BrowserDownloadRenameMode
import com.kiyori.runtime.browser.browser.BrowserGestureNavigationFrameLayout
import com.kiyori.runtime.browser.browser.BrowserHomeMode
import com.kiyori.runtime.browser.browser.BrowserImageViewerItem
import com.kiyori.runtime.browser.browser.BrowserNetworkLogEntryKind
import com.kiyori.runtime.browser.browser.BrowserPluginKind
import com.kiyori.runtime.browser.browser.DEFAULT_BROWSER_HOME_URL
import com.kiyori.runtime.browser.browser.INITIAL_BROWSER_HOME_URL
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettings
import com.kiyori.runtime.browser.browser.WebSessionProfile
import com.kiyori.runtime.browser.browser.WebSessionSearchEngine
import com.kiyori.runtime.browser.browser.WebSessionSiteFeature
import com.kiyori.runtime.browser.browser.WebSessionUserAgentMode
import com.kiyori.runtime.browser.browser.WebSessionWebViewHost
import com.kiyori.runtime.browser.browser.automaticFloatingCandidateStabilityDelayMillis
import com.kiyori.runtime.browser.browser.normalizeWebSessionBookmarkUrl
import com.kiyori.runtime.browser.browser.normalizeWebSessionSiteSettingsDomain
import com.kiyori.runtime.browser.browser.prepareForFullScreenSearchNavigation
import com.kiyori.runtime.browser.browser.resolveSelectedProfileAfterRemoval
import com.kiyori.runtime.browser.browser.resolveWebSessionProfileToggleTarget
import com.kiyori.runtime.browser.browser.selectAutomaticFloatingMediaCandidate
import com.kiyori.runtime.browser.browser.shouldAttemptAutomaticFloatingPlayback
import com.kiyori.runtime.browser.userscript.ui.WebSessionUserscriptUiState
import com.kiyori.runtime.player.PlayerMediaSource
import com.kiyori.runtime.player.PlayerPresentation
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSessionState
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSheetBackRegistry
import com.kiyori.ui.components.KiyoriSheetBackStack
import com.kiyori.ui.components.KiyoriSheetNavigator
import com.kiyori.ui.components.LocalKiyoriSheetBackRegistry
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun WebSessionBrowserSheetRoute.isWebSessionBrowserDrawerRoute(): Boolean =
    this != WebSessionBrowserSheetRoute.NONE &&
        this != WebSessionBrowserSheetRoute.TABS &&
        this != WebSessionBrowserSheetRoute.USER_AGENT &&
        this != WebSessionBrowserSheetRoute.PAGE_SOURCE

private fun WebSessionBrowserSheetRoute.isBrowserChildDrawerRoute(): Boolean =
    isWebSessionBrowserDrawerRoute() && this != WebSessionBrowserSheetRoute.MENU && this != WebSessionBrowserSheetRoute.TOOLBOX

internal fun shouldOpenConfiguredHomeAfterClearingWindows(homeMode: BrowserHomeMode): Boolean =
    homeMode != BrowserHomeMode.BLANK

@Composable
internal fun WebSessionBrowserScreen(
    hostState: WebSessionBrowserHostState,
    browserSettings: WebSessionBrowserSettings,
    adBlockState: BrowserAdBlockState,
    networkProxyEnabled: Boolean,
    bookmarkState: BookmarkReadState,
    globalHistory: List<WebSessionHistoryEntry>?,
    searchEngine: WebSessionSearchEngine,
    searchHistory: List<WebSessionSearchRecord>,
    userscriptUiState: WebSessionUserscriptUiState,
    webViewHost: WebSessionWebViewHost,
    onHostStateChange: ((WebSessionBrowserHostState) -> WebSessionBrowserHostState) -> Unit,
    onNavigate: (String) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefresh: () -> Unit,
    onStopLoading: () -> Unit = {},
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: (WebSessionProfile) -> Unit,
    onRequestTabThumbnails: () -> Unit,
    onTopBarBack: () -> Unit,
    onOpenAiDialogue: () -> Unit,
    onAskAiAboutText: (String) -> Unit,
    onOpenSettingsHome: () -> Unit,
    onOpenDownloadSettings: () -> Unit,
    onExitBrowser: () -> Unit,
    onCloseCurrentTab: () -> Unit,
    onCloseAllTabs: (WebSessionProfile) -> Unit,
    onBookmarkMutation: suspend (WebSessionBookmarkMutation) -> Unit,
    onOpenBookmarkInTab: (String, Boolean) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenHistoryEntry: (WebSessionHistoryEntry) -> Boolean,
    onDeleteHistoryEntries: suspend (Set<WebSessionHistoryEntryKey>) -> Unit,
    onClearNetworkLog: () -> Unit,
    onClearMediaCandidates: () -> Unit,
    onClearDiagnosticLog: (BrowserDiagnosticScope) -> Unit,
    onAddNetworkBlockRule: (String) -> Unit,
    onSelectUserAgentMode: (WebSessionUserAgentMode) -> Unit,
    onSaveCustomGlobalUserAgent: (String) -> Unit,
    onSaveSiteUserAgentRule: (String, String) -> Unit,
    onSetSiteFeatureDisabled: (String, WebSessionSiteFeature, Boolean) -> Unit,
    onClearSiteSettings: (String) -> Unit,
    onSetSiteAdBlockingDisabled: (String, Boolean) -> Unit,
    onSetSearchEngine: (WebSessionSearchEngine) -> Unit,
    onSetDefaultSessionProfile: (WebSessionProfile) -> Boolean,
    onSubmitSearch: (String, WebSessionSearchEngine, WebSessionProfile) -> Unit,
    onOpenSearchRecord: (WebSessionSearchRecord, WebSessionProfile) -> Unit,
    onDeleteSearchHistory: suspend (Set<WebSessionSearchRecord>) -> Unit,
    onClearSearchHistory: suspend () -> Unit,
    onCopyCurrentUrl: () -> Unit,
    onOpenPageSource: () -> Unit,
    onUpdatePageSourceBuffer: (String) -> Unit,
    onReloadPageSource: () -> Unit,
    onApplyPageSource: () -> Unit,
    onCopyPageSource: () -> Unit,
    onKeepPageSourceDraftAndClose: () -> Unit,
    onDiscardPageSourceDraftAndClose: () -> Unit,
    onDismissPageSourceExitPrompt: () -> Unit,
    onOpenPlugins: () -> Unit,
    onRefreshCookies: () -> Unit,
    onSetCookieReaderEnabled: (Boolean) -> Unit,
    onImportUserscript: () -> Unit,
    onInstallUserscriptFromUrl: (String) -> Unit,
    onConfirmUserscriptInstall: () -> Unit,
    onCancelUserscriptInstall: () -> Unit,
    onSetUserScriptsAllowed: (Boolean) -> Unit,
    onSetUserscriptEnabled: (Long, Boolean) -> Unit,
    onDeleteUserscript: (Long) -> Unit,
    onCheckUserscriptUpdate: (Long) -> Unit,
    onCheckAllUserscriptUpdates: () -> Unit,
    onApplyUserscriptUpdate: (Long) -> Unit,
    onApplyAllSafeUserscriptUpdates: () -> Unit,
    onSetUserscriptsEnabled: (Set<Long>, Boolean) -> Unit,
    onDeleteUserscripts: (Set<Long>) -> Unit,
    onLoadUserscriptDetail: (Long) -> Unit,
    onOpenNewUserscriptEditor: () -> Unit,
    onOpenExistingUserscriptEditor: (Long) -> Unit,
    onOpenUserscriptDraftEditor: (String) -> Unit,
    onUpdateUserscriptEditorBuffer: (String, String) -> Unit,
    onPersistUserscriptDraft: (String, (() -> Unit)?) -> Unit,
    onDiscardUserscriptDraft: (String, (() -> Unit)?) -> Unit,
    onValidateUserscriptDraft: (String) -> Unit,
    onFormatUserscriptDraft: (String) -> Unit,
    onApplyUserscriptDraft: (String) -> Unit,
    onRequestPluginBack: () -> Unit,
    onInvokeUserscriptMenu: (String) -> Unit,
    playerSession: PlayerSession,
    playerState: PlayerSessionState,
    onPlayMediaCandidate: (String) -> Boolean,
    onPlayMediaCandidateFloating: (String) -> Boolean,
    onPlayWhileDownloadingMediaCandidate: (String) -> Boolean = { false },
    onDownloadMediaCandidate: (String) -> Boolean,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Unit,
    onDeleteDownload: (String, Boolean) -> Unit,
    onOpenDownloadedFile: (String) -> Unit,
    onPlayDownloadWhileDownloading: (String) -> Unit = {},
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
    onConfirmBrowserDownload: (String) -> Unit,
    onCancelBrowserDownload: (String) -> Unit,
    onHandlePendingDialog: (Boolean, String?) -> Unit,
    showMediaCandidateBadge: Boolean,
    automaticFloatingPlaybackEnabled: Boolean,
    automaticFloatingMinimumDurationMillis: Long,
    swipeHistoryNavigationEnabled: Boolean,
    onCopyTextSelection: () -> Unit,
    onSelectAllTextSelection: () -> Unit,
    onUseTextSelection: ((String) -> Unit) -> Unit,
    onStartAdMarking: () -> Unit,
    onStartAdMarkingFromCurrentElement: () -> Unit,
    onMoveAdMarking: (BrowserAdMarkingMove) -> Unit,
    onSetAdMarkingPreview: (Boolean) -> Unit,
    onSaveAdMarking: () -> Unit,
    onResetAdMarking: () -> Unit,
    onExitAdMarking: () -> Unit,
    onOpenAdMarkingRuleEditor: () -> Unit,
    onOpenAdMarkingHtmlEditor: () -> Unit,
    onUpdateAdMarkingRuleDraft: (String) -> Unit,
    onPreviewAdMarkingRuleDraft: () -> Unit,
    onConfirmAdMarkingRuleEdit: () -> Unit,
    onDismissAdMarkingOverlay: () -> Unit,
    onOpenClearAdMarkingConfirmation: () -> Unit,
    onConfirmClearAdMarking: () -> Unit,
    onOpenAdMarkingNavigationPolicy: () -> Unit,
    onSelectAdMarkingNavigationPolicy: (BrowserAdMarkingNavigationPolicy) -> Unit,
    onCancelAdMarkingNavigationRequest: () -> Unit,
    onAllowAdMarkingNavigationRequest: () -> Unit,
    onSelectElementText: (Double, Double) -> Unit,
    onCopyWebElementText: () -> Unit,
    onCopyWebElementUrl: (String) -> Unit,
    onOpenWebElementImage: () -> Unit,
    onOpenWebElementImageMode: () -> Unit,
    onSaveWebElementImage: () -> Unit,
    onRecognizeWebElementQrCode: () -> Unit,
    onBlockCurrentWebElement: () -> Unit,
    onDismissImageViewer: () -> Unit,
    onSaveImageViewerItem: (BrowserImageViewerItem) -> Unit,
    onDismissQrCode: () -> Unit,
    onCopyQrCodeContent: () -> Unit,
    onOpenQrCodeContent: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val browserState = hostState.browserState
    val pageTools = rememberBrowserPageTools(webViewHost, browserState.activeSessionId, browserState.activeDocumentToken, browserState.currentUrl, browserState.pageTitle)
    var translationSelection by remember(browserState.activeSessionId, browserState.activeDocumentToken) { mutableStateOf<String?>(null) }
    translationSelection?.let { text ->
        BrowserSelectedTextTranslationDialog(text, onDismiss = { translationSelection = null })
    }
    var fullscreen by remember { mutableStateOf(false) }
    var imageModeSheet by remember { mutableStateOf(false) }
    val reducedMotion = rememberKiyoriReducedMotion()
    BackHandler(enabled = fullscreen && LocalWebSessionBrowserSystemBackEnabled.current && hostState.sheetRoute == WebSessionBrowserSheetRoute.NONE && pageTools.selected == null) { fullscreen = false }
    LaunchedEffect(browserState.activeSessionId) { if (browserState.activeSessionId == null) fullscreen = false }
    if (imageModeSheet) BrowserImageModeSheet(browserSettings.imageMode, onDismiss = { imageModeSheet = false })
    BrowserPageToolsUi(pageTools, browserState.consoleEntries)
    val homeMode = browserSettings.homeMode
    val homeUrl = browserSettings.homeUrl
    val visibleBrowserUrl = browserState.currentUrl.ifBlank { "about:blank" }
    val displayedUrl = visibleBrowserUrl
    val displayedPageTitle = browserState.pageTitle

    fun navigateFromBrowser(url: String) {
        onNavigate(url)
    }

    fun openConfiguredHome() {
        navigateFromBrowser(homeUrl)
    }

    fun openHistoryEntryFromBrowser(entry: WebSessionHistoryEntry): Boolean {
        return onOpenHistoryEntry(entry)
    }

    fun openBookmarkInTabFromBrowser(url: String, active: Boolean) {
        onOpenBookmarkInTab(url, active)
    }

    fun openNewTabFromBrowser(profile: WebSessionProfile) {
        onNewTab(profile)
    }

    fun shareCurrentPageFromBrowser() {
        val url = browserState.currentUrl.trim()
        if (url.isBlank() || url.equals("about:blank", ignoreCase = true)) return
        val shareText = buildString {
            val title = browserState.pageTitle.trim()
            if (title.isNotBlank()) {
                append(title)
                append('\n')
            }
            append(url)
        }
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_SUBJECT, browserState.pageTitle.ifBlank { url })
            .putExtra(android.content.Intent.EXTRA_TEXT, shareText)
        runCatching {
            context.startActivity(android.content.Intent.createChooser(intent, "分享网页"))
        }
    }

    fun refreshFromBrowser() {
        onRefresh()
    }

    fun forwardFromBrowser() {
        onForward()
    }
    val currentDocumentMediaCandidates =
        remember(browserState.mediaCandidates, browserState.activeDocumentToken) {
            browserState.mediaCandidates.filter { candidate ->
                candidate.documentToken == browserState.activeDocumentToken
            }
        }
    val automaticFloatingCandidate =
        remember(
            currentDocumentMediaCandidates,
            automaticFloatingMinimumDurationMillis,
        ) {
            selectAutomaticFloatingMediaCandidate(
                candidates = currentDocumentMediaCandidates,
                minimumDurationMillis = automaticFloatingMinimumDurationMillis,
            )
        }
    val latestMediaCandidates by rememberUpdatedState(currentDocumentMediaCandidates)
    var totalHeightPx by remember { mutableIntStateOf(0) }
    var browserAreaHeightPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(totalHeightPx, browserAreaHeightPx) {
        val chromeHeightPx = (totalHeightPx - browserAreaHeightPx).coerceAtLeast(0)
        if (
            chromeHeightPx != hostState.chromeHeightPx ||
                browserAreaHeightPx != hostState.browserAreaHeightPx
        ) {
            onHostStateChange { current ->
                if (
                    current.chromeHeightPx == chromeHeightPx &&
                        current.browserAreaHeightPx == browserAreaHeightPx
                ) {
                    current
                } else {
                    current.copy(
                        chromeHeightPx = chromeHeightPx,
                        browserAreaHeightPx = browserAreaHeightPx
                    )
                }
            }
        }
    }
    val bookmarkCollection = bookmarkState.collection
    val currentBookmarkUrl =
        remember(browserState.currentUrl) { normalizeWebSessionBookmarkUrl(browserState.currentUrl) }
    val currentBookmarks = remember(currentBookmarkUrl, bookmarkCollection) {
        bookmarkCollection?.bookmarks.orEmpty().filter { !it.secret && it.url == currentBookmarkUrl }
    }
    val isBookmarked = currentBookmarks.isNotEmpty()
    var pendingRemoval by remember { mutableStateOf<List<WebSessionBookmark>?>(null) }
    var addBookmarkDraft by remember { mutableStateOf<WebSessionBookmarkDraft?>(null) }
    val dismissSheet = {
        onHostStateChange { current ->
            current.copy(
                sheetRoute = WebSessionBrowserSheetRoute.NONE,
                pluginRouteStack = listOf(WebSessionBrowserPluginRoute.Overview),
                siteConfigDomain = null,
            )
        }
    }
    LaunchedEffect(
        browserState.activeSessionId,
        browserState.activeDocumentToken,
        browserState.automaticFloatingConsumedDocumentToken,
        browserState.pageLoaded,
        browserState.isLoading,
        automaticFloatingPlaybackEnabled,
        automaticFloatingMinimumDurationMillis,
        automaticFloatingCandidate?.id,
        playerState.request?.requestId,
        playerState.presentation,
    ) {
        if (!automaticFloatingPlaybackEnabled || !android.provider.Settings.canDrawOverlays(context)) return@LaunchedEffect
        if (
            !shouldAttemptAutomaticFloatingPlayback(
                hasMedia = playerState.hasMedia,
                presentation = playerState.presentation,
                activeDocumentToken = browserState.activeDocumentToken,
                consumedDocumentToken = browserState.automaticFloatingConsumedDocumentToken,
                pageLoaded = browserState.pageLoaded,
                isLoading = browserState.isLoading,
            )
        ) {
            return@LaunchedEffect
        }
        val selected = automaticFloatingCandidate ?: return@LaunchedEffect
        delay(automaticFloatingCandidateStabilityDelayMillis(selected))
        if (
            !shouldAttemptAutomaticFloatingPlayback(
                hasMedia = playerState.hasMedia,
                presentation = playerState.presentation,
                activeDocumentToken = browserState.activeDocumentToken,
                consumedDocumentToken = browserState.automaticFloatingConsumedDocumentToken,
                pageLoaded = browserState.pageLoaded,
                isLoading = browserState.isLoading,
            )
        ) {
            return@LaunchedEffect
        }
        val stableSelection =
            selectAutomaticFloatingMediaCandidate(
                candidates = latestMediaCandidates,
                minimumDurationMillis = automaticFloatingMinimumDurationMillis,
            )
        if (stableSelection?.id == selected.id) {
            onPlayMediaCandidateFloating(selected.id)
        }
    }
    val activeSheetRoute = hostState.sheetRoute
    val pluginEditorRoute =
        hostState.currentPluginRoute as? WebSessionBrowserPluginRoute.UserscriptEditor
    var tabOverviewMounted by remember { mutableStateOf(false) }
    var mountedDrawerRoute by remember { mutableStateOf(WebSessionBrowserSheetRoute.NONE) }
    var profileFeedback by remember { mutableStateOf<String?>(null) }
    val incognitoEnabledMessage = stringResource(R.string.web_session_incognito_enabled)
    val incognitoDisabledMessage = stringResource(R.string.web_session_incognito_disabled)

    fun toggleDefaultProfile(currentProfile: WebSessionProfile) {
        val requestedProfile =
            resolveWebSessionProfileToggleTarget(
                currentProfile = currentProfile,
                incognitoAvailability = browserState.incognitoAvailability,
            ) ?: return
        if (!onSetDefaultSessionProfile(requestedProfile)) {
            return
        }
        onHostStateChange { current ->
            current.copy(searchProfile = requestedProfile)
        }
        profileFeedback =
            if (requestedProfile == WebSessionProfile.INCOGNITO) {
                incognitoEnabledMessage
            } else {
                incognitoDisabledMessage
            }
    }

    LaunchedEffect(activeSheetRoute) {
        when {
            activeSheetRoute == WebSessionBrowserSheetRoute.TABS -> {
                tabOverviewMounted = true
                onRequestTabThumbnails()
            }
            activeSheetRoute.isWebSessionBrowserDrawerRoute() -> mountedDrawerRoute = activeSheetRoute
        }
    }
    LaunchedEffect(profileFeedback) {
        if (profileFeedback != null) {
            delay(1_200)
            profileFeedback = null
        }
    }
    var promptDraft by remember(browserState.pendingDialog?.message, browserState.pendingDialog?.defaultValue) {
        mutableStateOf(browserState.pendingDialog?.defaultValue.orEmpty())
    }

    KiyoriBrowserTheme {
        BoxWithConstraints(
            modifier =
                modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
        ) {
        val chromeLayout =
            resolveWebSessionBrowserChromeLayout(
                widthDp = maxWidth.value,
                heightDp = maxHeight.value,
            )
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        // 顶栏原先持有状态栏与横屏刘海 inset；全屏隐藏顶栏后仍须避开顶部与侧边安全区。
                        .then(
                            if (fullscreen) {
                                Modifier.windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(
                                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                                    ),
                                )
                            } else {
                                Modifier
                            },
                        )
                        .onSizeChanged { totalHeightPx = it.height }
            ) {
            if (!fullscreen) WebSessionBrowserTopBar(
                currentUrl = displayedUrl,
                pageTitle = displayedPageTitle,
                detectedVideoCount = browserState.mediaCandidates.size,
                showDetectedVideoBadge = showMediaCandidateBadge,
                searchEngine = searchEngine,
                lastSearchQuery = hostState.lastSearchQuery,
                isSearchEngineQuickSwitchBarVisible =
                    hostState.isSearchEngineQuickSwitchBarVisible &&
                        browserSettings.searchEngineQuickSwitchBarEnabled,
                onBack = onTopBarBack,
                onOpenSearch = {
                    profileFeedback = null
                    onHostStateChange { current ->
                        current.copy(
                            isSearchVisible = true,
                            isSearchEnginePanelVisible = false,
                            searchDraft = "",
                            searchProfile =
                                browserState.activeProfile
                                    ?: browserState.defaultSessionProfile,
                        )
                    }
                },
                onShowDetectedVideos = {
                    onHostStateChange { current ->
                        current.copy(sheetRoute = WebSessionBrowserSheetRoute.MEDIA_CANDIDATES)
                    }
                },
                onRefresh = ::refreshFromBrowser,
                onStopLoading = onStopLoading,
                isLoading = browserState.isLoading,
                loadProgress = browserState.loadProgress,
                isIncognito = browserState.activeProfile == WebSessionProfile.INCOGNITO,
                onSelectQuickSearchEngine = { engine ->
                    val query = hostState.lastSearchQuery.trim()
                    if (query.isNotBlank()) {
                        onSetSearchEngine(engine)
                        onSubmitSearch(
                            query,
                            engine,
                            browserState.activeProfile ?: browserState.defaultSessionProfile,
                        )
                    }
                },
                onDismissQuickSearchEngineBar = {
                    onHostStateChange { current ->
                        current.copy(isSearchEngineQuickSwitchBarVisible = false)
                    }
                },
                modifier = Modifier
            )

            if (!fullscreen && browserState.activeDownloadCount > 0) {
                BrowserDownloadSummaryBar(
                    activeCount = browserState.activeDownloadCount,
                    overallProgress = browserState.overallDownloadProgress,
                    onClick = {
                        onHostStateChange { current ->
                            current.copy(sheetRoute = WebSessionBrowserSheetRoute.DOWNLOADS)
                        }
                    }
                )
            }

            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onSizeChanged {
                            browserAreaHeightPx = it.height
                            if (it.width != hostState.browserAreaWidthPx) {
                                onHostStateChange { current ->
                                    if (current.browserAreaWidthPx == it.width) {
                                        current
                                    } else {
                                        current.copy(browserAreaWidthPx = it.width)
                                    }
                                }
                            }
                        }
                        .background(MaterialTheme.colorScheme.background)
            ) {
                if (browserState.activeSessionId == null) {
                    WebSessionBrowserEmptyTabState(
                        onCreateNewTab = {
                            openNewTabFromBrowser(browserState.defaultSessionProfile)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    val browserHostBackgroundColor = MaterialTheme.colorScheme.background.toArgb()
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center
                    ) {
                        val isGestureNavigationBlocked =
                            hostState.sheetRoute != WebSessionBrowserSheetRoute.NONE ||
                                hostState.isSearchVisible ||
                                hostState.isSearchEnginePanelVisible ||
                                hostState.pageSource.exitPromptVisible ||
                                hostState.textSelectionActions != null ||
                                hostState.textSelectionActive ||
                                hostState.webElementAction != null ||
                                hostState.adMarking.active ||
                                hostState.adMarkingOverlay != WebSessionAdMarkingOverlay.NONE ||
                                hostState.adMarkingNavigationRequest != null ||
                                hostState.downloadPrompt != null ||
                                browserState.pendingDialog != null
                        AndroidView(
                            factory = { context ->
                                BrowserGestureNavigationFrameLayout(context).apply {
                                    setBackgroundColor(browserHostBackgroundColor)
                                    gestureNavigationEnabled =
                                        swipeHistoryNavigationEnabled
                                    gestureNavigationBlocked =
                                        isGestureNavigationBlocked
                                    canNavigateBack =
                                        browserState.canGoBack ||
                                            browserState.canReturnToHome
                                    canNavigateForward = browserState.canGoForward
                                    onNavigateBack = onBack
                                    onNavigateForward = onForward
                                    webViewHost.attachContainer(this)
                                }
                            },
                            update = { container ->
                                container.setBackgroundColor(browserHostBackgroundColor)
                                container.gestureNavigationEnabled =
                                    swipeHistoryNavigationEnabled
                                container.gestureNavigationBlocked =
                                    isGestureNavigationBlocked
                                container.canNavigateBack =
                                    browserState.canGoBack ||
                                        browserState.canReturnToHome
                                container.canNavigateForward = browserState.canGoForward
                                container.onNavigateBack = onBack
                                container.onNavigateForward = onForward
                                webViewHost.attachContainer(container)
                            },
                            onRelease = { container ->
                                webViewHost.detachContainer(container)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                hostState.textSelectionActions?.let { selection ->
                    BrowserTextSelectionToolbar(
                        selection = selection,
                        modifier = Modifier.align(Alignment.TopStart),
                        onAskAi = { onUseTextSelection(onAskAiAboutText) },
                        onCopy = onCopyTextSelection,
                        onSelectAll = onSelectAllTextSelection,
                        onSearch = {
                            onUseTextSelection { text ->
                                onSubmitSearch(text, searchEngine, browserState.activeProfile ?: browserState.defaultSessionProfile)
                            }
                        },
                        onTranslate = { onUseTextSelection { translationSelection = it } },
                        onShare = {
                            onUseTextSelection { text ->
                                val intent = android.content.Intent(android.content.Intent.ACTION_SEND)
                                    .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
                                context.startActivity(android.content.Intent.createChooser(intent, "分享选中文本"))
                            }
                        },
                    )
                }
            }

            if (hostState.adMarking.active) {
                WebSessionAdMarkingWorkbench(
                    state = hostState.adMarking,
                    onMove = onMoveAdMarking,
                    onSetPreview = onSetAdMarkingPreview,
                    onSave = onSaveAdMarking,
                    onReset = onResetAdMarking,
                    onExit = onExitAdMarking,
                    onEditRule = onOpenAdMarkingRuleEditor,
                    onOpenHtmlEditor = onOpenAdMarkingHtmlEditor,
                    onClearIntercept = onOpenClearAdMarkingConfirmation,
                    onOpenNavigationPolicy = onOpenAdMarkingNavigationPolicy,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (!fullscreen) {
                WebSessionBrowserBottomBar(
                    canNavigateBack =
                        browserState.canGoBack ||
                            browserState.canReturnToHome,
                    canGoForward = browserState.canGoForward,
                    tabCount = browserState.tabs.size,
                    activeDownloadCount = browserState.activeDownloadCount,
                    onBack = onBack,
                    onForward = ::forwardFromBrowser,
                    onHome = ::openConfiguredHome,
                    onTabs = {
                        onHostStateChange { current ->
                            current.copy(
                                sheetRoute = WebSessionBrowserSheetRoute.TABS,
                                selectedProfile =
                                    browserState.activeProfile
                                        ?: browserState.defaultSessionProfile,
                            )
                        }
                    },
                    onToolbox = {
                        onHostStateChange { current ->
                            current.copy(sheetRoute = WebSessionBrowserSheetRoute.MENU)
                        }
                    },
                )
            }
            }
        }

        if (fullscreen) {
            val exitInteraction = remember { MutableInteractionSource() }
            val mistColors = kiyoriMistBackdropColors()
            FilledIconButton(
                onClick = { fullscreen = false },
                interactionSource = exitInteraction,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = mistColors.chromeFallbackFill,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                            ),
                        )
                        .padding(12.dp)
                        .size(48.dp)
                        .kiyoriPressScale(exitInteraction),
            ) {
                Icon(Icons.Outlined.FullscreenExit, contentDescription = "退出全屏")
            }
        }

        AnimatedVisibility(
            visible = hostState.isSearchVisible,
            enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)),
        ) {
            WebSessionBrowserSearchScreen(
                currentUrl = displayedUrl,
                currentTitle = displayedPageTitle,
                searchEngine = searchEngine,
                searchHistory = searchHistory,
                draft = hostState.searchDraft,
                isEnginePanelVisible = hostState.isSearchEnginePanelVisible,
                onDraftChange = { draft ->
                    onHostStateChange { current -> current.copy(searchDraft = draft) }
                },
                onBack = {
                    profileFeedback = null
                    onHostStateChange {
                        it.copy(isSearchVisible = false, isSearchEnginePanelVisible = false, searchDraft = "")
                    }
                },
                systemBackEnabled = LocalWebSessionBrowserSystemBackEnabled.current,
                onEnginePanelVisibleChange = { visible ->
                    onHostStateChange { current -> current.copy(isSearchEnginePanelVisible = visible) }
                },
                onSubmit = {
                    val query = hostState.searchDraft.trim()
                    if (query.isNotBlank()) {
                        profileFeedback = null
                        onHostStateChange(
                            WebSessionBrowserHostState::prepareForFullScreenSearchNavigation,
                        )
                        // 先撤下旧页面的搜索 chrome，再发起导航。若顺序相反，极快的结果页投影
                        // 可能先显示横向条，随后被本回调误判为手动关闭并在同一结果页保持隐藏。
                        onSubmitSearch(query, searchEngine, hostState.searchProfile)
                    }
                },
                onSelectEngine = onSetSearchEngine,
                onOpenSearchRecord = { record ->
                    profileFeedback = null
                    onHostStateChange(
                        WebSessionBrowserHostState::prepareForFullScreenSearchNavigation,
                    )
                    onOpenSearchRecord(record, hostState.searchProfile)
                },
                onDeleteSearchRecords = onDeleteSearchHistory,
                onClearSearchHistory = onClearSearchHistory,
                onCopyCurrentUrl = onCopyCurrentUrl,
                onOpenCurrentUrl = {
                    profileFeedback = null
                    onHostStateChange { current ->
                        current.copy(
                            isSearchVisible = false,
                            isSearchEnginePanelVisible = false,
                            searchDraft = "",
                        )
                    }
                },
                onEditCurrentUrl = {
                    onHostStateChange { current -> current.copy(searchDraft = browserState.currentUrl) }
                },
                selectedProfile = hostState.searchProfile,
                incognitoAvailability = browserState.incognitoAvailability,
                onToggleProfile = { toggleDefaultProfile(hostState.searchProfile) },
                profileFeedback = profileFeedback,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (tabOverviewMounted) {
            WebSessionBrowserTabOverview(
                isVisible = activeSheetRoute == WebSessionBrowserSheetRoute.TABS,
                tabs = browserState.tabs,
                selectedProfile = hostState.selectedProfile,
                incognitoAvailability = browserState.incognitoAvailability,
                columnCount = chromeLayout.tabColumnCount,
                onDismissRequest = dismissSheet,
                onHidden = {
                    if (activeSheetRoute != WebSessionBrowserSheetRoute.TABS) {
                        tabOverviewMounted = false
                    }
                },
                onSelectTab = { sessionId ->
                    onSelectTab(sessionId)
                    dismissSheet()
                },
                onCloseTab = { sessionId ->
                    val remainingProfiles =
                        browserState.tabs
                            .filterNot { tab -> tab.sessionId == sessionId }
                            .map { tab -> tab.profile }
                    val selectedProfile =
                        resolveSelectedProfileAfterRemoval(
                            selectedProfile = hostState.selectedProfile,
                            remainingProfiles = remainingProfiles,
                        )
                    onCloseTab(sessionId)
                    if (selectedProfile != hostState.selectedProfile) {
                        onHostStateChange { current ->
                            current.copy(selectedProfile = selectedProfile)
                        }
                    }
                },
                onNewTab = {
                    openNewTabFromBrowser(hostState.selectedProfile)
                    dismissSheet()
                },
                onCloseAllTabs = {
                    val clearedProfile = hostState.selectedProfile
                    onCloseAllTabs(clearedProfile)
                    if (shouldOpenConfiguredHomeAfterClearingWindows(homeMode)) {
                        openNewTabFromBrowser(clearedProfile)
                        dismissSheet()
                    } else {
                        val remainingProfiles =
                            browserState.tabs
                                .filterNot { tab -> tab.profile == clearedProfile }
                                .map { tab -> tab.profile }
                        val selectedProfile =
                            resolveSelectedProfileAfterRemoval(
                                selectedProfile = clearedProfile,
                                remainingProfiles = remainingProfiles,
                            )
                        if (selectedProfile != clearedProfile) {
                            onHostStateChange { current ->
                                current.copy(selectedProfile = selectedProfile)
                            }
                        }
                    }
                },
                onProfileChange = { profile ->
                    onHostStateChange { current -> current.copy(selectedProfile = profile) }
                },
            )
        }

        if (mountedDrawerRoute.isWebSessionBrowserDrawerRoute()) {
            // BrowserContent now exists only in the App Shell. The custom drawer keeps the
            // browser-owned drag and viewport contract shared by its child routes.
            if (mountedDrawerRoute == WebSessionBrowserSheetRoute.TOOLBOX) {
                val openGlobalAppearance = com.kiyori.design.theme.LocalKiyoriOpenAppearanceSettings.current
                if (activeSheetRoute == WebSessionBrowserSheetRoute.TOOLBOX) BrowserToolboxDrawer(
                    onDismiss = dismissSheet,
                    onOpenAiDialogue = onOpenAiDialogue,
                    pageTools = pageTools,
                    onImageMode = { imageModeSheet = true },
                    // 不再在浏览器工具箱内直接覆盖全局 useSystemTheme / themeMode；统一进入「设置 › 界面定制」。
                    onOpenAppearanceSettings = {
                        dismissSheet()
                        if (openGlobalAppearance != null) openGlobalAppearance() else onOpenSettingsHome()
                    },
                    onSharePage = ::shareCurrentPageFromBrowser,
                    onCopyUrl = onCopyCurrentUrl,
                )
            } else if (mountedDrawerRoute == WebSessionBrowserSheetRoute.MENU) {
                WebSessionBrowserMenuDrawer(
                    isVisible = activeSheetRoute == WebSessionBrowserSheetRoute.MENU,
                    isBookmarked = isBookmarked,
                    canAddBookmark = bookmarkCollection != null && browserState.activeSessionId != null && currentBookmarkUrl != null,
                    hasPage = pageTools.hasPage,
                    onAddBookmark = {
                        if (isBookmarked) {
                            pendingRemoval = currentBookmarks
                        } else {
                            currentBookmarkUrl?.let { url ->
                                addBookmarkDraft =
                                    WebSessionBookmarkDraft(
                                        title = browserState.pageTitle,
                                        url = url,
                                        iconUrl = buildWebSessionFaviconUrl(url),
                                        folderId = null,
                                    )
                            }
                        }
                        dismissSheet()
                    },
                    onOpenBookmarks = { onHostStateChange { it.copy(sheetRoute = WebSessionBrowserSheetRoute.BOOKMARKS) } },
                    onOpenHistory = { onHostStateChange { it.copy(sheetRoute = WebSessionBrowserSheetRoute.HISTORY) } },
                    onOpenDownloads = { onHostStateChange { it.copy(sheetRoute = WebSessionBrowserSheetRoute.DOWNLOADS) } },
                    onOpenPlugins = {
                        onHostStateChange {
                            it.copy(
                                sheetRoute = WebSessionBrowserSheetRoute.PLUGINS,
                                pluginRouteStack =
                                    listOf(WebSessionBrowserPluginRoute.Overview),
                            )
                        }
                        onOpenPlugins()
                    },
                    onOpenFloatingSniffer = {
                        onHostStateChange {
                            it.copy(sheetRoute = WebSessionBrowserSheetRoute.MEDIA_CANDIDATES)
                        }
                    },
                    onOpenUserAgent = { onHostStateChange { it.copy(sheetRoute = WebSessionBrowserSheetRoute.USER_AGENT) } },
                    onOpenNetworkLog = { onHostStateChange { it.copy(sheetRoute = WebSessionBrowserSheetRoute.NETWORK_LOG) } },
                    onOpenDiagnosticLog = { onHostStateChange { it.copy(sheetRoute = WebSessionBrowserSheetRoute.DIAGNOSTICS) } },
                    onOpenFullscreen = { dismissSheet(); fullscreen = true },
                    onOpenToolbox = { onHostStateChange { it.copy(sheetRoute = WebSessionBrowserSheetRoute.TOOLBOX) } },
                    isIncognito = browserState.defaultSessionProfile == WebSessionProfile.INCOGNITO,
                    incognitoEnabled =
                        browserState.defaultSessionProfile == WebSessionProfile.INCOGNITO ||
                            browserState.incognitoAvailability.isAvailable,
                    onToggleIncognito = {
                        toggleDefaultProfile(browserState.defaultSessionProfile)
                    },
                    onOpenPageSource = {
                        dismissSheet()
                        onOpenPageSource()
                    },
                    onOpenAdMarking = {
                        dismissSheet()
                        onStartAdMarking()
                    },
                    onOpenSiteConfig = {
                        val siteConfigDomain =
                            normalizeWebSessionSiteSettingsDomain(browserState.currentUrl)
                        onHostStateChange { current ->
                            current.copy(
                                sheetRoute = WebSessionBrowserSheetRoute.SITE_CONFIG,
                                siteConfigDomain = siteConfigDomain,
                            )
                        }
                    },
                    onOpenSettingsHome = {
                        dismissSheet()
                        onOpenSettingsHome()
                    },
                    onExitBrowser = {
                        dismissSheet()
                        onExitBrowser()
                    },
                    onCollapse = dismissSheet,
                    pageTitle = displayedPageTitle,
                    pageUrl = displayedUrl,
                    mediaCandidateCount = currentDocumentMediaCandidates.size,
                    activeDownloadCount = browserState.activeDownloadCount,
                    onCopyCurrentUrl = {
                        onCopyCurrentUrl()
                        dismissSheet()
                    },
                    onShareCurrentPage = {
                        dismissSheet()
                        shareCurrentPageFromBrowser()
                    },
                )
                if (activeSheetRoute == WebSessionBrowserSheetRoute.MENU) {
                    profileFeedback?.let { message ->
                        WebSessionBrowserProfileFeedback(message)
                    }
                }
            }
            if (
                mountedDrawerRoute.isBrowserChildDrawerRoute() &&
                    pluginEditorRoute == null
            ) {
                val childDrawerBackRegistry = remember { KiyoriSheetBackRegistry() }
                val childDrawerBackStack = remember { KiyoriSheetBackStack(mountedDrawerRoute) }
                LaunchedEffect(mountedDrawerRoute) {
                    if (childDrawerBackStack.current != mountedDrawerRoute) {
                        childDrawerBackStack.replaceRoot(mountedDrawerRoute)
                    }
                }
                val switchSecondarySection: (BrowserSecondarySection) -> Unit = { section ->
                    val targetRoute =
                        when (section) {
                            BrowserSecondarySection.BOOKMARKS -> WebSessionBrowserSheetRoute.BOOKMARKS
                            BrowserSecondarySection.HISTORY -> WebSessionBrowserSheetRoute.HISTORY
                            BrowserSecondarySection.DOWNLOADS -> WebSessionBrowserSheetRoute.DOWNLOADS
                        }
                    onHostStateChange { current ->
                        current.copy(sheetRoute = targetRoute)
                    }
                }
                // 抽屉内统一返回调度：1. 退出搜索/批量选择 -> 2. 退回详情/编辑上一级 -> 3. 退回插件栈或关闭抽屉。
                BackHandler(
                    enabled = LocalWebSessionBrowserSystemBackEnabled.current && activeSheetRoute.isBrowserChildDrawerRoute(),
                ) {
                    if (!childDrawerBackRegistry.dispatchBack()) {
                        if (activeSheetRoute == WebSessionBrowserSheetRoute.PLUGINS) {
                            onRequestPluginBack()
                        } else {
                            onBack()
                        }
                    }
                }
                WebSessionBrowserBottomDrawer(
                    isVisible = activeSheetRoute.isBrowserChildDrawerRoute(),
                    layout = chromeLayout,
                    onDismissRequest = dismissSheet,
                    onHidden = {
                        if (!activeSheetRoute.isWebSessionBrowserDrawerRoute()) {
                            mountedDrawerRoute = WebSessionBrowserSheetRoute.NONE
                        }
                    },
                ) {
                    CompositionLocalProvider(LocalKiyoriSheetBackRegistry provides childDrawerBackRegistry) {
                        KiyoriSheetNavigator(
                            backStack = childDrawerBackStack,
                            modifier = Modifier.fillMaxSize(),
                        ) { drawerRoute ->
                            WebSessionBrowserDrawerContent(
                                sheetRoute = drawerRoute,
                                browserState = browserState,
                                bookmarkState = bookmarkState,
                                globalHistory = globalHistory,
                                userscriptUiState = userscriptUiState,
                                browserSettings = browserSettings,
                                adBlockState = adBlockState,
                                networkProxyEnabled = networkProxyEnabled,
                                onDismiss = dismissSheet,
                                onSwitchBrowserSection = switchSecondarySection,
                                onBookmarkMutation = onBookmarkMutation,
                                onOpenBookmarkInTab = ::openBookmarkInTabFromBrowser,
                                onOpenUrl = onOpenUrl,
                                onOpenHistoryEntry = ::openHistoryEntryFromBrowser,
                                onDeleteHistoryEntries = onDeleteHistoryEntries,
                                onClearNetworkLog = onClearNetworkLog,
                                onClearMediaCandidates = onClearMediaCandidates,
                                onClearDiagnosticLog = onClearDiagnosticLog,
                                onAddNetworkBlockRule = onAddNetworkBlockRule,
                                onHostStateChange = onHostStateChange,
                                hostState = hostState,
                                onImportUserscript = onImportUserscript,
                                onRefreshCookies = onRefreshCookies,
                                onSetCookieReaderEnabled = onSetCookieReaderEnabled,
                                onInstallUserscriptFromUrl = onInstallUserscriptFromUrl,
                                onConfirmUserscriptInstall = onConfirmUserscriptInstall,
                                onCancelUserscriptInstall = onCancelUserscriptInstall,
                                onSetUserScriptsAllowed = onSetUserScriptsAllowed,
                                onSetUserscriptEnabled = onSetUserscriptEnabled,
                                onDeleteUserscript = onDeleteUserscript,
                                onCheckUserscriptUpdate = onCheckUserscriptUpdate,
                                onCheckAllUserscriptUpdates = onCheckAllUserscriptUpdates,
                                onApplyUserscriptUpdate = onApplyUserscriptUpdate,
                                onApplyAllSafeUserscriptUpdates = onApplyAllSafeUserscriptUpdates,
                                onSetUserscriptsEnabled = onSetUserscriptsEnabled,
                                onDeleteUserscripts = onDeleteUserscripts,
                                onLoadUserscriptDetail = onLoadUserscriptDetail,
                                onOpenNewUserscriptEditor = onOpenNewUserscriptEditor,
                                onOpenExistingUserscriptEditor = onOpenExistingUserscriptEditor,
                                onOpenUserscriptDraftEditor = onOpenUserscriptDraftEditor,
                                onRequestPluginBack = onRequestPluginBack,
                                onInvokeUserscriptMenu = onInvokeUserscriptMenu,
                                onPlayMediaCandidate = onPlayMediaCandidate,
                                onPlayMediaCandidateFloating = onPlayMediaCandidateFloating,
                                onPlayWhileDownloadingMediaCandidate = onPlayWhileDownloadingMediaCandidate,
                                onDownloadMediaCandidate = onDownloadMediaCandidate,
                                onOpenPageSource = onOpenPageSource,
                                onPauseDownload = onPauseDownload,
                                onResumeDownload = onResumeDownload,
                                onCancelDownload = onCancelDownload,
                                onRetryDownload = onRetryDownload,
                                onDeleteDownload = onDeleteDownload,
                                onOpenDownloadedFile = onOpenDownloadedFile,
                                onPlayDownloadWhileDownloading = onPlayDownloadWhileDownloading,
                                onOpenDownloadFileManager = onOpenDownloadFileManager,
                                onStartManualDownload = onStartManualDownload,
                                onRedownload = onRedownload,
                                onRenameDownload = onRenameDownload,
                                onMoveDownload = onMoveDownload,
                                onCopyDownloadUrl = onCopyDownloadUrl,
                                onShareDownload = onShareDownload,
                                onCopyDownloadLocation = onCopyDownloadLocation,
                                onTransferDownload = onTransferDownload,
                                onMergeDownloadToMp4 = onMergeDownloadToMp4,
                                onOpenDownloadSettings = {
                                    dismissSheet()
                                    onOpenDownloadSettings()
                                },
                                onSetSiteFeatureDisabled = onSetSiteFeatureDisabled,
                                onClearSiteSettings = onClearSiteSettings,
                                onSetSiteAdBlockingDisabled = onSetSiteAdBlockingDisabled,
                            )
                        }
                    }
                }
            }
        }

        if (activeSheetRoute == WebSessionBrowserSheetRoute.PAGE_SOURCE) {
            WebSessionPageSourceEditor(
                state = hostState.pageSource,
                onRequestBack = onBack,
                onOpenAiDialogue = onOpenAiDialogue,
                onBufferChanged = onUpdatePageSourceBuffer,
                onCopy = onCopyPageSource,
                onReload = onReloadPageSource,
                onApply = onApplyPageSource,
                onKeepAndClose = onKeepPageSourceDraftAndClose,
                onDiscardAndClose = onDiscardPageSourceDraftAndClose,
                onDismissExitPrompt = onDismissPageSourceExitPrompt,
                modifier = Modifier.fillMaxSize(),
            )
        }

        pluginEditorRoute?.let { editorRoute ->
            WebSessionUserscriptEditorPage(
                draftId = editorRoute.draftId,
                userscriptId = editorRoute.scriptId,
                userscriptState = userscriptUiState,
                onRequestBack = onRequestPluginBack,
                onBufferChanged = onUpdateUserscriptEditorBuffer,
                onPersistDraft = onPersistUserscriptDraft,
                onValidateDraft = onValidateUserscriptDraft,
                onFormatDraft = onFormatUserscriptDraft,
                onApplyDraft = onApplyUserscriptDraft,
                modifier = Modifier.fillMaxSize(),
            )
        }

        hostState.pluginEditorExitPromptDraftId?.let { draftId ->
            KiyoriAlertDialog(
                onDismissRequest = {
                    onHostStateChange { current ->
                        current.copy(pluginEditorExitPromptDraftId = null)
                    }
                },
                title = {
                    Text(stringResource(R.string.web_session_userscript_editor_leave_title))
                },
                text = {
                    Text(stringResource(R.string.web_session_userscript_editor_leave_message))
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            onPersistUserscriptDraft(draftId) {
                                onHostStateChange { current ->
                                    current.copy(
                                        pluginRouteStack =
                                            popBrowserPluginRoute(current.pluginRouteStack),
                                        pluginEditorExitPromptDraftId = null,
                                    )
                                }
                            }
                        },
                    ) {
                        Text(stringResource(R.string.web_session_userscript_editor_keep_draft))
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(
                            onClick = {
                                onDiscardUserscriptDraft(draftId) {
                                    onHostStateChange { current ->
                                        current.copy(
                                            pluginRouteStack =
                                                popBrowserPluginRoute(current.pluginRouteStack),
                                            pluginEditorExitPromptDraftId = null,
                                        )
                                    }
                                }
                            },
                        ) {
                            Text(
                                text =
                                    stringResource(
                                        R.string.web_session_userscript_editor_discard_draft,
                                    ),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        TextButton(
                            onClick = {
                                onHostStateChange { current ->
                                    current.copy(pluginEditorExitPromptDraftId = null)
                                }
                            },
                        ) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                },
            )
        }

        hostState.downloadPrompt?.let { prompt ->
            BrowserDownloadConfirmationOverlay(
                prompt = prompt,
                onConfirm = { onConfirmBrowserDownload(prompt.requestId) },
                onCancel = { onCancelBrowserDownload(prompt.requestId) },
            )
        }

        browserState.pendingDialog?.let { pendingDialog ->
            PendingDialogOverlay(
                dialog = pendingDialog,
                promptValue = promptDraft,
                onPromptValueChange = { promptDraft = it },
                onConfirm = {
                    onHandlePendingDialog(true, promptDraft)
                },
                onDismiss = {
                    onHandlePendingDialog(false, null)
                }
            )
        }
        }
        if (activeSheetRoute == WebSessionBrowserSheetRoute.USER_AGENT) {
            WebSessionBrowserUserAgentDialog(
                globalMode = browserState.userAgentMode,
                customGlobalUserAgent = browserState.customGlobalUserAgent,
                currentUrl = browserState.currentUrl,
                activeSiteRule = browserState.activeSiteUserAgentRule,
                onSelectGlobalMode = { mode ->
                    onSelectUserAgentMode(mode)
                    dismissSheet()
                },
                onSaveCustomGlobalUserAgent = { userAgent ->
                    onSaveCustomGlobalUserAgent(userAgent)
                    dismissSheet()
                },
                onSaveSiteUserAgentRule = { domain, userAgent ->
                    onSaveSiteUserAgentRule(domain, userAgent)
                    dismissSheet()
                },
                onDismiss = dismissSheet,
            )
        }
        pendingRemoval?.let { frozen ->
            WebSessionBookmarkConfirmDialog(
                title = "取消书签",
                message = if (frozen.size == 1) {
                    "确定移除“${frozen.first().title}”吗？"
                } else {
                    "普通空间有 ${frozen.size} 条相同网址的书签。确定全部移除吗？如需单独移除，请在书签列表操作。"
                },
                onDismiss = { pendingRemoval = null },
                onConfirm = {
                    val selection = BookmarkRemoval(emptyMap(), frozen.associateBy { it.id }, keepFolders = true)
                    onBookmarkMutation(WebSessionBookmarkMutation.RemoveConfirmed(selection))
                },
            )
        }
        addBookmarkDraft?.let { draft ->
            val bookmarkFolderOptions = remember(bookmarkCollection) {
                bookmarkCollection?.index?.treeEntries(false).orEmpty().map { entry ->
                    WebSessionBookmarkFolderOption(entry.id, entry.title, entry.depth)
                }
            }
            WebSessionBookmarkEditorDialog(
                title = "新增书签",
                tone = WebSessionBrowserMenuTone.ADD_BOOKMARK,
                initialDraft = draft,
                folderOptions = bookmarkFolderOptions,
                onDismiss = { addBookmarkDraft = null },
                onConfirm = { confirmed ->
                    onBookmarkMutation(WebSessionBookmarkMutation.SaveBookmark(confirmed, secret = false))
                },
            )
        }
        when (hostState.adMarkingOverlay) {
            WebSessionAdMarkingOverlay.NONE -> Unit
            WebSessionAdMarkingOverlay.EDIT_RULE ->
                WebSessionAdMarkingRuleEditor(
                    ruleDraft = hostState.adMarking.ruleDraft,
                    onRuleDraftChange = onUpdateAdMarkingRuleDraft,
                    onDismiss = onDismissAdMarkingOverlay,
                    onPreview = onPreviewAdMarkingRuleDraft,
                    onConfirm = onConfirmAdMarkingRuleEdit,
                )
            WebSessionAdMarkingOverlay.CLEAR_CONFIRM ->
                WebSessionAdMarkingClearConfirmation(
                    domain = hostState.adMarking.domain,
                    onDismiss = onDismissAdMarkingOverlay,
                    onConfirm = onConfirmClearAdMarking,
                )
            WebSessionAdMarkingOverlay.NAVIGATION_POLICY ->
                WebSessionAdMarkingNavigationPolicySheet(
                    selectedPolicy = hostState.adMarking.navigationPolicy,
                    onDismiss = onDismissAdMarkingOverlay,
                    onSelect = onSelectAdMarkingNavigationPolicy,
                )
        }
        hostState.adMarkingNavigationRequest?.let { request ->
            WebSessionAdMarkingNavigationRequestDialog(
                request = request,
                onDismiss = onCancelAdMarkingNavigationRequest,
                onAllow = onAllowAdMarkingNavigationRequest,
            )
        }
        hostState.webElementAction?.let { element ->
            WebSessionWebElementActionDialog(
                state = element,
                onDismiss = {
                    onHostStateChange { current -> current.copy(webElementAction = null) }
                },
                onOpenInNewTab = onOpenBookmarkInTab,
                onCopyUrl = onCopyWebElementUrl,
                onCopyText = onCopyWebElementText,
                onOpenExternal = onOpenExternalUrl,
                onSelectText = onSelectElementText,
                onOpenImage = onOpenWebElementImage,
                onOpenImageMode = onOpenWebElementImageMode,
                onSaveImage = onSaveWebElementImage,
                onRecognizeQrCode = onRecognizeWebElementQrCode,
                onBlockElementQuick = onBlockCurrentWebElement,
                onBlockElementAdvanced = onStartAdMarkingFromCurrentElement,
                onBlockUrl = onAddNetworkBlockRule,
            )
        }
        hostState.imageViewer?.let { snapshot ->
            WebSessionBrowserImageViewer(
                snapshot = snapshot,
                onDismiss = onDismissImageViewer,
                onSave = onSaveImageViewerItem,
            )
        }
        hostState.qrCode?.let { qrCode ->
            WebSessionQrCodeDialog(
                state = qrCode,
                onDismiss = onDismissQrCode,
                onCopy = onCopyQrCodeContent,
                onOpen = onOpenQrCodeContent,
            )
        }
    }
}

@Composable
private fun BrowserDownloadConfirmationOverlay(
    prompt: BrowserDownloadPromptState,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val engineLabel =
        when (prompt.engine) {
            BrowserDownloadEngine.INTERNAL -> stringResource(R.string.web_session_download_engine_internal)
            BrowserDownloadEngine.SYSTEM -> stringResource(R.string.web_session_download_engine_system)
        }
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.52f)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            shape = KiyoriUiShapes.dialog,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 2.dp,
            shadowElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.web_session_download_confirm_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.web_session_download_confirm_file, prompt.fileName),
                    style = MaterialTheme.typography.bodyMedium,
                )
                prompt.mimeType?.let { mimeType ->
                    Text(
                        text = stringResource(R.string.web_session_download_confirm_type, mimeType),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (prompt.contentLength > 0L) {
                    Text(
                        text =
                            stringResource(
                                R.string.web_session_download_confirm_size,
                                Formatter.formatFileSize(context, prompt.contentLength),
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    text = stringResource(R.string.web_session_download_confirm_engine, engineLabel),
                    style = MaterialTheme.typography.bodyMedium,
                )
                prompt.destinationName?.let { destinationName ->
                    Text(
                        text =
                            stringResource(
                                R.string.web_session_download_confirm_destination,
                                destinationName,
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onCancel) {
                        Text(stringResource(R.string.web_session_download_confirm_cancel))
                    }
                    TextButton(onClick = onConfirm) {
                        Text(stringResource(R.string.web_session_download_confirm_action))
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingDialogOverlay(
    dialog: WebSessionPendingDialogState,
    promptValue: String,
    onPromptValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.52f)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.padding(horizontal = 20.dp),
            shape = KiyoriUiShapes.dialog,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 2.dp,
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text =
                        when (dialog.type.lowercase(Locale.ROOT)) {
                            "confirm" -> stringResource(R.string.web_session_dialog_title_confirm)
                            "prompt" -> stringResource(R.string.web_session_dialog_title_prompt)
                            else -> stringResource(R.string.web_session_dialog_title_alert)
                        },
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = dialog.message.ifBlank { stringResource(R.string.web_session_dialog_empty_message) },
                    style = MaterialTheme.typography.bodyMedium
                )
                if (dialog.type.equals("prompt", ignoreCase = true)) {
                    KiyoriOutlinedTextField(
                        value = promptValue,
                        onValueChange = onPromptValueChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = false
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (!dialog.type.equals("alert", ignoreCase = true)) {
                        TextButton(onClick = onDismiss) {
                            Text(text = stringResource(android.R.string.cancel))
                        }
                    }
                    TextButton(onClick = onConfirm) {
                        Text(text = stringResource(android.R.string.ok))
                    }
                }
            }
        }
    }
}

@Composable
private fun WebSessionBrowserDrawerContent(
    sheetRoute: WebSessionBrowserSheetRoute,
    browserState: com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserState,
    bookmarkState: BookmarkReadState,
    globalHistory: List<WebSessionHistoryEntry>?,
    userscriptUiState: WebSessionUserscriptUiState,
    browserSettings: WebSessionBrowserSettings,
    adBlockState: BrowserAdBlockState,
    networkProxyEnabled: Boolean,
    onDismiss: () -> Unit,
    onSwitchBrowserSection: (BrowserSecondarySection) -> Unit,
    onBookmarkMutation: suspend (WebSessionBookmarkMutation) -> Unit,
    onOpenBookmarkInTab: (String, Boolean) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenHistoryEntry: (WebSessionHistoryEntry) -> Boolean,
    onDeleteHistoryEntries: suspend (Set<WebSessionHistoryEntryKey>) -> Unit,
    onClearNetworkLog: () -> Unit,
    onClearMediaCandidates: () -> Unit,
    onClearDiagnosticLog: (BrowserDiagnosticScope) -> Unit,
    onAddNetworkBlockRule: (String) -> Unit,
    onHostStateChange: ((WebSessionBrowserHostState) -> WebSessionBrowserHostState) -> Unit,
    hostState: WebSessionBrowserHostState,
    onImportUserscript: () -> Unit,
    onRefreshCookies: () -> Unit,
    onSetCookieReaderEnabled: (Boolean) -> Unit,
    onInstallUserscriptFromUrl: (String) -> Unit,
    onConfirmUserscriptInstall: () -> Unit,
    onCancelUserscriptInstall: () -> Unit,
    onSetUserScriptsAllowed: (Boolean) -> Unit,
    onSetUserscriptEnabled: (Long, Boolean) -> Unit,
    onDeleteUserscript: (Long) -> Unit,
    onCheckUserscriptUpdate: (Long) -> Unit,
    onCheckAllUserscriptUpdates: () -> Unit,
    onApplyUserscriptUpdate: (Long) -> Unit,
    onApplyAllSafeUserscriptUpdates: () -> Unit,
    onSetUserscriptsEnabled: (Set<Long>, Boolean) -> Unit,
    onDeleteUserscripts: (Set<Long>) -> Unit,
    onLoadUserscriptDetail: (Long) -> Unit,
    onOpenNewUserscriptEditor: () -> Unit,
    onOpenExistingUserscriptEditor: (Long) -> Unit,
    onOpenUserscriptDraftEditor: (String) -> Unit,
    onRequestPluginBack: () -> Unit,
    onInvokeUserscriptMenu: (String) -> Unit,
    onPlayMediaCandidate: (String) -> Boolean,
    onPlayMediaCandidateFloating: (String) -> Boolean,
    onPlayWhileDownloadingMediaCandidate: (String) -> Boolean,
    onDownloadMediaCandidate: (String) -> Boolean,
    onOpenPageSource: () -> Unit,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Unit,
    onDeleteDownload: (String, Boolean) -> Unit,
    onOpenDownloadedFile: (String) -> Unit,
    onPlayDownloadWhileDownloading: (String) -> Unit,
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
    onOpenDownloadSettings: () -> Unit,
    onSetSiteFeatureDisabled: (String, WebSessionSiteFeature, Boolean) -> Unit,
    onClearSiteSettings: (String) -> Unit,
    onSetSiteAdBlockingDisabled: (String, Boolean) -> Unit,
) = com.kiyori.design.theme.KiyoriAccentTheme {
    when (sheetRoute) {
        WebSessionBrowserSheetRoute.DOWNLOADS -> {
            val downloadBackEnabled = LocalWebSessionBrowserSystemBackEnabled.current
            WebSessionDownloadSheet(
                uiState = hostState.downloadUiState,
                onPauseDownload = onPauseDownload,
                onResumeDownload = onResumeDownload,
                onCancelDownload = onCancelDownload,
                onRetryDownload = onRetryDownload,
                onDeleteDownload = onDeleteDownload,
                onOpenDownloadedFile = onOpenDownloadedFile,
                onPlayWhileDownloading = { taskId ->
                    onPlayDownloadWhileDownloading(taskId)
                    onDismiss()
                },
                onOpenDownloadFileManager = onOpenDownloadFileManager,
                onStartManualDownload = onStartManualDownload,
                onRedownload = onRedownload,
                onRenameDownload = onRenameDownload,
                onMoveDownload = onMoveDownload,
                onCopyDownloadUrl = onCopyDownloadUrl,
                onShareDownload = onShareDownload,
                onCopyDownloadLocation = onCopyDownloadLocation,
                onTransferDownload = onTransferDownload,
                onMergeDownloadToMp4 = onMergeDownloadToMp4,
                onOpenDownloadSettings = onOpenDownloadSettings,
                modifier = Modifier.fillMaxSize(),
                onSwitchBrowserSection = onSwitchBrowserSection,
                systemBackEnabled = downloadBackEnabled,
            )
        }

        WebSessionBrowserSheetRoute.HISTORY ->
            WebSessionHistorySheet(
                entries = globalHistory.orEmpty(),
                historyReadFailed = globalHistory == null,
                bookmarkFolders = bookmarkState.collection?.folders.orEmpty(),
                systemBackEnabled = LocalWebSessionBrowserSystemBackEnabled.current,
                onOpenEntry = { entry ->
                    onOpenHistoryEntry(entry).also { accepted ->
                        if (accepted) onDismiss()
                    }
                },
                onOpenWebUrl = { url ->
                    onOpenUrl(url)
                    onDismiss()
                },
                onBookmarkMutation = onBookmarkMutation,
                onDeleteHistoryEntries = onDeleteHistoryEntries,
                modifier = Modifier.fillMaxSize(),
                mode = HistorySheetMode.HISTORY,
                onSwitchBrowserSection = onSwitchBrowserSection,
                onOpenEntryInNewTab = { url ->
                    onOpenBookmarkInTab(url, true)
                    onDismiss()
                },
            )

        WebSessionBrowserSheetRoute.BOOKMARKS ->
            WebSessionBookmarkSheet(
                bookmarkState = bookmarkState,
                systemBackEnabled = LocalWebSessionBrowserSystemBackEnabled.current,
                onMutation = onBookmarkMutation,
                onOpenBookmark = { url ->
                    onOpenUrl(url)
                    onDismiss()
                },
                onOpenBookmarkInTab = { url, active ->
                    onOpenBookmarkInTab(url, active)
                    if (active) onDismiss()
                },
                modifier = Modifier.fillMaxSize(),
                onSwitchBrowserSection = onSwitchBrowserSection,
            )

        WebSessionBrowserSheetRoute.PLUGINS ->
            WebSessionBrowserPluginSheet(
                route = hostState.currentPluginRoute,
                userscriptState = userscriptUiState,
                currentPageMenuCommands = browserState.userscriptMenuCommands,
                currentPageUrl = browserState.currentUrl,
                cookieState = hostState.cookieState,
                cookieReaderEnabled = browserSettings.cookieReaderEnabled,
                onOpenPlugin = { kind, initialTab, initialSearchQuery ->
                    onHostStateChange { current ->
                        val route =
                            when (kind) {
                                BrowserPluginKind.USERSCRIPT_MANAGER ->
                                    WebSessionBrowserPluginRoute.Userscripts(
                                        initialTab = initialTab,
                                        initialSearchQuery = initialSearchQuery,
                                    )
                                BrowserPluginKind.COOKIE_READER ->
                                    WebSessionBrowserPluginRoute.CookieReader
                            }
                        current.copy(
                            pluginRouteStack =
                                pushBrowserPluginRoute(current.pluginRouteStack, route),
                        )
                    }
                },
                onRefreshCookies = onRefreshCookies,
                onSetCookieReaderEnabled = onSetCookieReaderEnabled,
                onOpenUserscriptDetail = { scriptId ->
                    onHostStateChange { current ->
                        current.copy(
                            pluginRouteStack =
                                pushBrowserPluginRoute(
                                    current.pluginRouteStack,
                                    WebSessionBrowserPluginRoute.UserscriptDetail(scriptId),
                                ),
                        )
                    }
                },
                onOpenPluginLibrarySource = { url ->
                    onOpenBookmarkInTab(url, true)
                    onDismiss()
                },
                onNavigateToOverview = onRequestPluginBack,
                onInstallUserscriptFromUrl = onInstallUserscriptFromUrl,
                onImportUserscript = onImportUserscript,
                onConfirmUserscriptInstall = onConfirmUserscriptInstall,
                onCancelUserscriptInstall = onCancelUserscriptInstall,
                onSetUserScriptsAllowed = onSetUserScriptsAllowed,
                onSetUserscriptEnabled = onSetUserscriptEnabled,
                onDeleteUserscript = onDeleteUserscript,
                onCheckUserscriptUpdate = onCheckUserscriptUpdate,
                onCheckAllUserscriptUpdates = onCheckAllUserscriptUpdates,
                onApplyUserscriptUpdate = onApplyUserscriptUpdate,
                onApplyAllSafeUserscriptUpdates = onApplyAllSafeUserscriptUpdates,
                onSetUserscriptsEnabled = onSetUserscriptsEnabled,
                onDeleteUserscripts = onDeleteUserscripts,
                onLoadUserscriptDetail = onLoadUserscriptDetail,
                onOpenNewUserscriptEditor = onOpenNewUserscriptEditor,
                onOpenExistingUserscriptEditor = onOpenExistingUserscriptEditor,
                onOpenUserscriptDraftEditor = onOpenUserscriptDraftEditor,
                onInvokeUserscriptMenu = onInvokeUserscriptMenu,
                modifier = Modifier.fillMaxSize(),
            )

        WebSessionBrowserSheetRoute.NETWORK_LOG ->
            WebSessionBrowserNetworkLog(
                entries = browserState.networkEntries,
                currentPageUrl = browserState.currentUrl,
                onClear = onClearNetworkLog,
                onBlockUrl = onAddNetworkBlockRule,
                onStartDownload = onStartManualDownload,
                onPlayMediaCandidate = onPlayMediaCandidate,
                onDownloadMediaCandidate = onDownloadMediaCandidate,
                onOpenPageSource = {
                    onDismiss()
                    onOpenPageSource()
                },
                modifier = Modifier.fillMaxSize(),
            )

        WebSessionBrowserSheetRoute.DIAGNOSTICS ->
            WebSessionBrowserDiagnosticSheet(
                entries = browserState.diagnosticEntries,
                retention = browserState.diagnosticRetention,
                activeSessionId = browserState.activeSessionId,
                onClear = onClearDiagnosticLog,
                modifier = Modifier.fillMaxSize(),
            )

        WebSessionBrowserSheetRoute.MEDIA_CANDIDATES ->
            WebSessionMediaCandidateSheet(
                candidates = browserState.mediaCandidates,
                onClear = onClearMediaCandidates,
                onPlay = { candidateId ->
                    onPlayMediaCandidate(candidateId).also { accepted ->
                        if (accepted) onDismiss()
                    }
                },
                onDownload = { candidateId ->
                    onDownloadMediaCandidate(candidateId).also { accepted ->
                        if (accepted) onDismiss()
                    }
                },
                onPlayWhileDownloading = { candidateId ->
                    onPlayWhileDownloadingMediaCandidate(candidateId).also { accepted ->
                        if (accepted) onDismiss()
                    }
                },
                onPlayFloating = { candidateId ->
                    onPlayMediaCandidateFloating(candidateId).also { accepted ->
                        if (accepted) onDismiss()
                    }
                },
            )

        WebSessionBrowserSheetRoute.SITE_CONFIG ->
            WebSessionBrowserSiteSettingsSheet(
                domain = hostState.siteConfigDomain,
                browserSettings = browserSettings,
                adBlockState = adBlockState,
                networkProxyEnabled = networkProxyEnabled,
                userScriptsAllowed = userscriptUiState.userScriptsAllowed,
                resourceUrls = browserState.networkEntries
                    .filter { it.documentToken == browserState.activeDocumentToken && !it.blocked && it.kind == BrowserNetworkLogEntryKind.REQUEST }
                    .map { it.url },
                onSetFeatureDisabled = onSetSiteFeatureDisabled,
                onSetAdBlockingDisabled = onSetSiteAdBlockingDisabled,
                onClearSiteSettings = onClearSiteSettings,
                onDismiss = onDismiss,
                modifier = Modifier.fillMaxSize(),
            )

        WebSessionBrowserSheetRoute.NONE,
        WebSessionBrowserSheetRoute.TABS,
        WebSessionBrowserSheetRoute.MENU,
        WebSessionBrowserSheetRoute.TOOLBOX,
        WebSessionBrowserSheetRoute.USER_AGENT,
        WebSessionBrowserSheetRoute.PAGE_SOURCE -> Unit
        }
    }

@Composable
internal fun WebSessionBrowserEmptyTabState(
    onCreateNewTab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mistColors = kiyoriMistBackdropColors()
    val blueColors = KiyoriSemanticTone.BLUE.resolveColors()
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .kiyoriMistBackdrop(mistColors),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(
                modifier = Modifier.size(64.dp),
                shape = CircleShape,
                color = blueColors.container,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.pillHairline),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Language,
                        contentDescription = null,
                        tint = blueColors.icon,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.web_session_no_tabs),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(18.dp))
            KiyoriPrimaryButton(
                text = stringResource(R.string.web_session_new_tab),
                icon = Icons.Outlined.Add,
                onClick = onCreateNewTab,
            )
        }
    }
}

@Composable
private fun BrowserDownloadSummaryBar(
    activeCount: Int,
    overallProgress: Float?,
    onClick: () -> Unit
) {
    val mistColors = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .kiyoriPressScale(interaction)
                .clip(KiyoriUiShapes.control),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.pillHairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(
                        interactionSource = interaction,
                        indication = ripple(),
                        role = Role.Button,
                        onClick = onClick,
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.web_session_downloads_active_bar, activeCount),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                text =
                    overallProgress?.let { progress ->
                        "${(progress * 100f).toInt()}%"
                    } ?: stringResource(R.string.web_session_downloads_active_unknown),
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

internal fun buildWebSessionFaviconUrl(url: String): String =
    Uri.parse(url)
        .buildUpon()
        .encodedPath("/favicon.ico")
        .encodedQuery(null)
        .fragment(null)
        .build()
        .toString()
