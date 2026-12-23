package com.kiyori.app

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import com.ai.assistance.operit.R
import com.kiyori.app.ai.AiHomeQuickAction
import com.kiyori.app.ai.PendingAiHomeActionHandler
import com.kiyori.app.ai.components.AppContent
import com.kiyori.app.ai.navigation.AppRouterState
import com.kiyori.app.ai.navigation.LocalAppNavigationModel
import com.kiyori.app.ai.navigation.LocalOpenBrowser
import com.kiyori.app.ai.navigation.AccountWeb
import com.kiyori.app.ai.navigation.AccountWebLayer
import com.kiyori.app.ai.navigation.LocalAccountWeb
import com.kiyori.app.ai.navigation.LocalRouteBackGuardRegistry
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.navigation.RouteBackGuardRegistry
import com.kiyori.app.ai.navigation.RouteEntry
import com.kiyori.app.ai.navigation.RouteEntrySource
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.shell.BrowserWorkspaceReturnToken
import com.kiyori.app.shell.KiyoriAppShell
import com.kiyori.app.shell.selectKiyoriAiDrawerEntries
import com.kiyori.app.shell.KiyoriBrowserReturnTarget
import com.kiyori.app.shell.KiyoriSettingsOrigin
import com.kiyori.app.shell.KiyoriSettingsPresentation
import com.kiyori.app.shell.KiyoriShellChild
import com.kiyori.app.shell.KiyoriShellExternalDestination
import com.kiyori.app.shell.KiyoriShellState
import com.kiyori.app.shell.KiyoriShellStateSaver
import com.kiyori.app.shell.KiyoriWebSearchRequest
import com.kiyori.app.shell.resolveExternalBrowserReturnTarget
import com.kiyori.app.shell.PrimaryDestination
import com.kiyori.app.shell.SoftwareHomePage
import com.kiyori.app.shell.openExternalDestination
import com.kiyori.app.shell.resolveKiyoriWebSearchRequest
import com.kiyori.app.shell.shouldPresentKiyoriPluginLoading
import com.kiyori.capability.browser.presentation.KiyoriBrowserExitPresentation
import com.kiyori.capability.browser.presentation.KiyoriBrowserSearchSource
import com.kiyori.capability.browser.presentation.KiyoriBrowserWorkspaceRoute
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.feature.browser.appshell.KiyoriBrowserHome
import com.kiyori.feature.documents.DocumentWorkspace
import com.kiyori.feature.startup.screens.LocalPluginLoadingState
import com.kiyori.integration.ai.navigation.AiDrawerSelectionEffect
import com.kiyori.integration.ai.navigation.AiTopBarMode
import com.kiyori.integration.ai.navigation.OperitNavigationIntegrationEffects
import com.kiyori.integration.ai.navigation.buildAiPrimaryStack
import com.kiyori.integration.ai.navigation.hasSameAiSettingsSourceFamily
import com.kiyori.integration.ai.navigation.preservesAiPrimaryStack
import com.kiyori.integration.ai.navigation.rememberOperitNavigationIntegration
import com.kiyori.integration.ai.navigation.resolveAiDrawerSelection
import com.kiyori.integration.ai.navigation.resolveAiTopBarMode
import com.kiyori.integration.ai.navigation.shouldDeferPendingOperitRoute
import com.kiyori.integration.ai.navigation.toAiPrimaryRouteEntry
import com.kiyori.integration.ai.navigation.toOperitExternalRouteEntry
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.util.NetworkUtils
import com.kiyori.runtime.browser.browser.WebSessionHistoryStore
import com.kiyori.runtime.browser.presentation.BrowserPresentationCoordinator
import com.kiyori.ui.common.NavItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "KiyoriApp"
private const val EXIT_CONFIRM_WINDOW_MILLIS = 2_000L
private data class NetworkStateSnapshot(
    val isAvailable: Boolean,
    val type: String,
)

internal data class KiyoriSettingsNavigationContext(
    val source: RouteEntrySource,
    val navigationContextId: String?,
)

/**
 * Default navigation from a Kiyori settings-owned Operit page stays in that settings session.
 *
 * The explicit source/context parameters remain authoritative for callers that intentionally
 * start another navigation family. Without this decision point, every AI settings child becomes
 * a normal AI root child, so its top bar opens the drawer and Back loses the Browser/AI owner.
 */
internal fun resolveKiyoriSettingsNavigationContext(
    requestedSource: RouteEntrySource,
    requestedNavigationContextId: String?,
    settingsPresentation: KiyoriSettingsPresentation?,
    settingsSessionId: String?,
): KiyoriSettingsNavigationContext {
    val inheritsSettingsContext =
        requestedSource == RouteEntrySource.DEFAULT &&
            settingsPresentation ==
                KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL
    val effectiveSource =
        if (inheritsSettingsContext) {
            RouteEntrySource.KIYORI_SETTINGS
        } else {
            requestedSource
        }
    val effectiveNavigationContextId =
        when {
            requestedNavigationContextId != null -> requestedNavigationContextId
            inheritsSettingsContext -> checkNotNull(settingsSessionId)
            else -> null
        }
    return KiyoriSettingsNavigationContext(
        source = effectiveSource,
        navigationContextId = effectiveNavigationContextId,
    )
}

internal fun shouldEnableKiyoriAppBackHandler(
    currentScreenIsAiChat: Boolean,
    isAiDrawerOpen: Boolean,
    settingsPresentation: KiyoriSettingsPresentation?,
): Boolean =
    !currentScreenIsAiChat &&
        !isAiDrawerOpen &&
        settingsPresentation == null

internal fun shouldEnableKiyoriOperitSettingsBackHandler(
    currentScreenIsAiChat: Boolean,
    isAiDrawerOpen: Boolean,
    settingsPresentation: KiyoriSettingsPresentation?,
): Boolean =
    !currentScreenIsAiChat &&
        !isAiDrawerOpen &&
        settingsPresentation == KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL

internal fun shouldRestoreKiyoriSettingsAfterRouterPop(
    currentEntry: RouteEntry,
    previousEntry: RouteEntry?,
    settingsSessionId: String?,
): Boolean {
    if (
        settingsSessionId == null ||
            currentEntry.source != RouteEntrySource.KIYORI_SETTINGS ||
            currentEntry.navigationContextId != settingsSessionId
    ) {
        return false
    }
    return previousEntry == null ||
        previousEntry.source != RouteEntrySource.KIYORI_SETTINGS ||
        previousEntry.navigationContextId != settingsSessionId
}

/**
 * Pops one Operit route and commits the matching Shell settings presentation in the same event.
 *
 * Keeping these mutations together prevents a category-root Back from exposing the retained AI or
 * Browser owner while the Shell still says that an Operit settings detail is active.
 */
internal fun popKiyoriRouterBackStack(
    routerState: AppRouterState,
    shellState: KiyoriShellState,
): KiyoriShellState {
    check(routerState.canPop) { "Router Back requires a previous route entry." }
    val backStack = routerState.backStack
    val restoreSettings =
        shouldRestoreKiyoriSettingsAfterRouterPop(
            currentEntry = routerState.currentEntry,
            previousEntry = backStack[backStack.lastIndex - 1],
            settingsSessionId = shellState.settingsNavigation?.sessionId,
        )
    routerState.pop()
    return if (restoreSettings) {
        shellState.restoreSettingsAfterOperitRoute()
    } else {
        shellState
    }
}

/** 只在工具入口页弹出时恢复目录；更深层页面仍按原 Router 逐级返回。 */
internal fun popKiyoriToolboxRoute(
    routerState: AppRouterState,
    returnPoint: Pair<String, KiyoriShellState>?,
): KiyoriShellState? {
    if (returnPoint?.first != routerState.currentEntry.instanceId || !routerState.canPop) return null
    routerState.pop()
    return returnPoint.second
}

/** 设置页面属于一次会话；结束或替换会话时同步释放，不能成为后台 AI 栈的根。 */
internal fun removeInactiveKiyoriSettingsRoutes(
    routerState: AppRouterState,
    settingsSessionId: String?,
    aiRootEntry: RouteEntry,
    parentSettingsSessionId: String? = null,
) {
    val retainedSessionIds = if (settingsSessionId != null) {
        listOfNotNull(settingsSessionId, parentSettingsSessionId)
    } else {
        emptyList()
    }
    val retainedEntries = routerState.backStack.filter { entry ->
        entry.source != RouteEntrySource.KIYORI_SETTINGS ||
            (entry.navigationContextId != null && entry.navigationContextId in retainedSessionIds)
    }
    if (retainedEntries.size != routerState.backStack.size) {
        routerState.restoreStack(retainedEntries.ifEmpty { listOf(aiRootEntry) })
    }
}

@Composable
fun KiyoriApp(
    fileOpenRequest: com.kiyori.feature.files.models.FileManagerOpenRequest? = null,
    onFileOpenHandled: (Long) -> Unit = {},
    initialNavItem: NavItem = NavItem.AiChat,
    chatOpenRequest: com.kiyori.integration.ai.navigation.ChatOpenRequest? = null,
    onChatOpenHandled: (Long) -> Unit = {},
    shortcutNavRequest: NavItem? = null,
    shortcutNavRequestId: Long = 0L,
    routeNavRequest: String? = null,
    routeNavArgs: Map<String, Any?> = emptyMap(),
    routeNavRequestId: Long = 0L,
    browserOpenRequest: String? = null,
    browserOpenRequestId: Long = 0L,
    kiyoriShellDestinationRequest: KiyoriShellExternalDestination? = null,
    kiyoriShellRequestId: Long = 0L,
    onShortcutNavHandled: (Long) -> Unit = {},
    onCurrentNavItemChanged: (NavItem) -> Unit = {},
    onRouteNavHandled: (Long) -> Unit = {},
    onBrowserOpenHandled: (Long) -> Unit = {},
    onKiyoriShellRequestHandled: (Long) -> Unit = {},
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val appContext = context.applicationContext
    val resources = LocalResources.current
    val browserHistoryStore =
        remember(appContext) {
            lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                WebSessionHistoryStore.getInstance(appContext)
            }
        }
    val browserCoordinator =
        remember(appContext) {
            lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                BrowserPresentationCoordinator.getInstance(appContext)
            }
        }
    val browserWindowCount by BrowserPresentationCoordinator.browserWindowCount.collectAsState()
    val activity = remember(context) {
        context as? Activity ?: error("KiyoriApp must be hosted by an Activity")
    }
    val configuration = LocalConfiguration.current
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val operitNavigation =
        rememberOperitNavigationIntegration(
            context = context,
            configuration = configuration,
        )
    val navigationModel = operitNavigation.navigationModel
    var shellState by rememberSaveable(stateSaver = KiyoriShellStateSaver) {
        mutableStateOf(KiyoriShellState())
    }
    var pendingForegroundBrowserUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var browserWorkspaceReturnToken by remember {
        mutableStateOf<BrowserWorkspaceReturnToken?>(null)
    }
    val aiDrawerEntries =
        remember(navigationModel) {
            selectKiyoriAiDrawerEntries(navigationModel.navigationEntries)
        }
    val aiChatDrawerEntry =
        remember(aiDrawerEntries) {
            aiDrawerEntries.single { entry -> entry.entryId == "main.ai_chat" }
        }
    val aiSettingsDrawerEntry =
        remember(aiDrawerEntries) {
            aiDrawerEntries.single { entry -> entry.entryId == "main.settings" }
        }
    val routerState =
        remember {
            val initialEntry = operitNavigation.initialEntry(initialNavItem)
            AppRouterState(
                aiDrawerEntries.toOperitExternalRouteEntry(
                    routeId = initialEntry.routeId,
                    routeArgs = initialEntry.args,
                    source = RouteEntrySource.DEFAULT,
                ),
            )
        }
    val savedAiPrimaryStacks = remember { mutableMapOf<String, List<RouteEntry>>() }
    val routeBackGuardRegistry = remember { RouteBackGuardRegistry() }
    val updateShellState: (KiyoriShellState) -> Unit = { nextState ->
        // 与 Shell 在同一次事件提交，避免已结束的设置页继续接管系统返回。
        removeInactiveKiyoriSettingsRoutes(
            routerState = routerState,
            settingsSessionId = nextState.settingsNavigation?.sessionId,
            aiRootEntry = aiChatDrawerEntry.toAiPrimaryRouteEntry(RouteEntrySource.DEFAULT),
            parentSettingsSessionId = nextState.fileManagerParentSettings?.sessionId.takeIf {
                nextState.settingsNavigation?.origin == KiyoriSettingsOrigin.FILE_MANAGER
            },
        )
        shellState = nextState
    }
    val currentRouteEntry = routerState.currentEntry
    val accountWeb = remember(currentRouteEntry.instanceId, shellState.settingsNavigation?.sessionId,
        shellState.primaryDestination, shellState.settingsNavigation?.currentRoute) { AccountWeb() }
    val currentScreen = operitNavigation.resolveScreen(currentRouteEntry) ?: Screen.AiChat
    val selectedItem = currentScreen.navItem
    val currentAiPrimaryEntryId = routerState.backStack.first().navigationRootEntryId
    val pluginLoadingState = LocalPluginLoadingState.current
    val pluginLoadingPresentationAllowed =
        shouldPresentKiyoriPluginLoading(
            state = shellState,
            currentScreenIsAiChat = currentScreen is Screen.AiChat,
        )
    SideEffect {
        pluginLoadingState.setPresentationAllowed(pluginLoadingPresentationAllowed)
    }
    LaunchedEffect(pluginLoadingState) {
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            pluginLoadingState.setPresentationAllowed(false)
        }
    }

    LaunchedEffect(aiDrawerEntries) {
        savedAiPrimaryStacks.keys.retainAll(aiDrawerEntries.mapTo(mutableSetOf()) { it.entryId })
    }

    // 跟踪是否是返回操作
    var isNavigatingBack by remember { mutableStateOf(false) }
    // 办公控制台由原 Router 执行；返回时恢复工作台进入前的 Shell 来源，不借用抽屉点击门禁。
    var documentOfficeReturn by remember { mutableStateOf<Pair<String, KiyoriShellState>?>(null) }
    var toolboxRouteReturn by remember { mutableStateOf<Pair<String, KiyoriShellState>?>(null) }
    var runningNavigationAction by remember { mutableStateOf(false) }

    // 历史路由或外部导航仍可指向 Toolbox；只重定向到 Shell 的唯一页面。
    LaunchedEffect(currentRouteEntry.instanceId) {
        if (currentScreen is Screen.Toolbox) {
            if (routerState.canPop) routerState.pop()
            else {
                val aiEntry = operitNavigation.initialEntry(NavItem.AiChat)
                routerState.resetTo(aiDrawerEntries.toOperitExternalRouteEntry(
                    routeId = aiEntry.routeId, routeArgs = aiEntry.args, source = RouteEntrySource.DEFAULT))
            }
            updateShellState(shellState.openToolbox(fromAi = false))
        }
        if (toolboxRouteReturn?.first?.let { id -> routerState.backStack.none { it.instanceId == id } } == true) {
            toolboxRouteReturn = null
        }
    }

    var lastHandledShortcutRequestId by remember { mutableLongStateOf(0L) }
    var lastHandledRouteRequestId by remember { mutableLongStateOf(0L) }
    var lastHandledBrowserOpenRequestId by remember { mutableLongStateOf(0L) }
    var lastHandledKiyoriShellRequestId by remember { mutableLongStateOf(0L) }
    var isAiDrawerSelectionConsumed by remember { mutableStateOf(false) }

    LaunchedEffect(shellState.isAiDrawerOpen) {
        if (shellState.isAiDrawerOpen) {
            isAiDrawerSelectionConsumed = false
        }
    }

    LaunchedEffect(selectedItem) {
        selectedItem?.let { navItem ->
            onCurrentNavItemChanged(navItem)
        }
    }

    LaunchedEffect(shortcutNavRequestId, shortcutNavRequest) {
        val requestNavItem = shortcutNavRequest
        if (requestNavItem == null || shortcutNavRequestId == 0L) {
            return@LaunchedEffect
        }
        if (shortcutNavRequestId == lastHandledShortcutRequestId) {
            return@LaunchedEffect
        }

        val targetEntry = operitNavigation.initialEntry(requestNavItem)
        isNavigatingBack = false
        routerState.resetTo(
            aiDrawerEntries.toOperitExternalRouteEntry(
                routeId = targetEntry.routeId,
                routeArgs = targetEntry.args,
                source = RouteEntrySource.DEFAULT,
            ),
        )
        lastHandledShortcutRequestId = shortcutNavRequestId
        onShortcutNavHandled(shortcutNavRequestId)
    }

    LaunchedEffect(
        routeNavRequestId,
        routeNavRequest,
        routeNavArgs,
        navigationModel,
        operitNavigation.toolPkgRuntimeInitializationComplete,
    ) {
        val requestRouteId = routeNavRequest?.trim().orEmpty()
        if (requestRouteId.isBlank() || routeNavRequestId == 0L) {
            return@LaunchedEffect
        }
        if (routeNavRequestId == lastHandledRouteRequestId) {
            return@LaunchedEffect
        }
        if (requestRouteId == com.kiyori.app.startup.KIYORI_HOME_SHORTCUT_ROUTE) {
            val home = routeNavArgs["home"] as? String
            if (home != null) com.kiyori.app.startup.openKiyoriHomeShortcut(shellState, home)?.let { target ->
                if (home == "ai") routerState.resetTo(aiChatDrawerEntry.toAiPrimaryRouteEntry(RouteEntrySource.DEFAULT))
                if (home == "browser") pendingForegroundBrowserUrl =
                    com.kiyori.runtime.browser.browser.WebSessionBrowserSettingsStore.getInstance(context).state.value.homeUrl
                updateShellState(target)
            }
            lastHandledRouteRequestId = routeNavRequestId
            onRouteNavHandled(routeNavRequestId)
            return@LaunchedEffect
        }
        if (requestRouteId == com.kiyori.feature.files.FILE_MANAGER_SHORTCUT_ROUTE) {
            val entryId = routeNavArgs["entryId"] as? String
            if (entryId != null && entryId.matches(Regex("[0-9a-f]{64}"))) {
                updateShellState(shellState.openFileManager().copy(fileManagerShortcutId = entryId))
            }
            lastHandledRouteRequestId = routeNavRequestId
            onRouteNavHandled(routeNavRequestId)
            return@LaunchedEffect
        }
        val routeKnown = navigationModel.routesById[requestRouteId] != null
        if (
            shouldDeferPendingOperitRoute(
                routeKnown = routeKnown,
                toolPkgRuntimeInitializationComplete =
                    operitNavigation.toolPkgRuntimeInitializationComplete,
            )
        ) {
            return@LaunchedEffect
        }
        if (!routeKnown) {
            KiyoriLogger.w(TAG, "Ignored pending route navigation for unknown routeId=$requestRouteId")
            lastHandledRouteRequestId = routeNavRequestId
            onRouteNavHandled(routeNavRequestId)
            return@LaunchedEffect
        }
        isNavigatingBack = false
        routerState.resetTo(
            aiDrawerEntries.toOperitExternalRouteEntry(
                routeId = requestRouteId,
                routeArgs = routeNavArgs,
                source = RouteEntrySource.DEFAULT,
            ),
        )
        lastHandledRouteRequestId = routeNavRequestId
        onRouteNavHandled(routeNavRequestId)
    }

    LaunchedEffect(chatOpenRequest?.requestId) {
        if (chatOpenRequest != null) {
            isNavigatingBack = false
            routerState.resetTo(aiChatDrawerEntry.toAiPrimaryRouteEntry(RouteEntrySource.DEFAULT))
            updateShellState(shellState.showSoftwareHomePage(com.kiyori.app.shell.SoftwareHomePage.AI_HOME))
        }
    }

    LaunchedEffect(browserOpenRequestId, browserOpenRequest) {
        val targetUrl = browserOpenRequest?.trim().orEmpty()
        if (targetUrl.isBlank() || browserOpenRequestId == 0L) {
            return@LaunchedEffect
        }
        if (browserOpenRequestId == lastHandledBrowserOpenRequestId) {
            return@LaunchedEffect
        }

        pendingForegroundBrowserUrl = targetUrl
        updateShellState(
            shellState.openExternalDestination(KiyoriShellExternalDestination.BROWSER_HOME),
        )
        lastHandledBrowserOpenRequestId = browserOpenRequestId
        onBrowserOpenHandled(browserOpenRequestId)
    }

    LaunchedEffect(kiyoriShellRequestId, kiyoriShellDestinationRequest) {
        val destination = kiyoriShellDestinationRequest ?: return@LaunchedEffect
        if (
            kiyoriShellRequestId == 0L ||
                kiyoriShellRequestId == lastHandledKiyoriShellRequestId
        ) {
            return@LaunchedEffect
        }
        val restored = destination == KiyoriShellExternalDestination.BROWSER_HOME_FROM_MINIMIZED_INDICATOR &&
            accountWeb.resume(browserCoordinator.value.activeSessionId())
        if (!restored) {
            isNavigatingBack = false
            routerState.resetTo(
                aiChatDrawerEntry.toAiPrimaryRouteEntry(RouteEntrySource.DEFAULT),
            )
            updateShellState(shellState.openExternalDestination(destination))
        }
        lastHandledKiyoriShellRequestId = kiyoriShellRequestId
        onKiyoriShellRequestHandled(kiyoriShellRequestId)
    }

    // Navigation functions
    fun navigateTo(
        newScreen: Screen,
        source: RouteEntrySource = RouteEntrySource.DEFAULT,
        forceNewInstance: Boolean = false,
        navigationContextId: String? = null,
    ) {
        isNavigatingBack = false
        // 兼容旧工具入口，但所有新导航都交给同一个 Shell 文件会话。
        if (newScreen == Screen.FileManager) {
            updateShellState(shellState.openFileManager())
            return
        }
        val settingsNavigationContext =
            resolveKiyoriSettingsNavigationContext(
                requestedSource = source,
                requestedNavigationContextId = navigationContextId,
                settingsPresentation = shellState.settingsNavigation?.presentation,
                settingsSessionId = shellState.settingsNavigation?.sessionId,
            )
        val nextEntry =
            operitNavigation.toEntry(
                screen = newScreen,
                source = settingsNavigationContext.source,
            )
        if (
            !forceNewInstance &&
                currentRouteEntry.routeId == nextEntry.routeId &&
                currentRouteEntry.args == nextEntry.args
        ) {
            return
        }
        val routeSpec = navigationModel.routesById[nextEntry.routeId]
        routerState.navigate(
            routeId = nextEntry.routeId,
            args = nextEntry.args,
            source = nextEntry.source,
            navigationContextId = settingsNavigationContext.navigationContextId,
            routeSpec =
                if (forceNewInstance) {
                    requireNotNull(routeSpec) {
                        "Missing route spec ${nextEntry.routeId} for forced settings navigation"
                    }.copy(reuseOnTop = false)
                } else {
                    routeSpec
                },
        )
    }

    fun saveCurrentAiPrimaryStack() {
        val entryId = routerState.backStack.first().navigationRootEntryId
        if (entryId == null) {
            return
        }
        val entry = aiDrawerEntries.firstOrNull { candidate -> candidate.entryId == entryId }
        if (entry == null) {
            savedAiPrimaryStacks.remove(entryId)
            return
        }
        val routeSpec =
            requireNotNull(navigationModel.routesById[entry.routeId]) {
                "Missing route spec ${entry.routeId} for navigation entry ${entry.entryId}"
            }
        if (entry.preservesAiPrimaryStack(routeSpec)) {
            // 设置子页是临时会话，不能被一级 AI 页面缓存后在下一次会话中复活。
            val retainedStack = routerState.backStack.filterNot {
                it.source == RouteEntrySource.KIYORI_SETTINGS
            }
            if (retainedStack.isNotEmpty()) {
                savedAiPrimaryStacks[entryId] = retainedStack
            } else {
                savedAiPrimaryStacks.remove(entryId)
            }
        } else {
            savedAiPrimaryStacks.remove(entryId)
        }
    }

    fun replaceAiPrimary(
        entry: NavigationEntrySpec,
        source: RouteEntrySource,
    ) {
        // Each drawer root owns its child stack; replacing roots must not flatten another section.
        saveCurrentAiPrimaryStack()
        val routeSpec =
            requireNotNull(navigationModel.routesById[entry.routeId]) {
                "Missing route spec ${entry.routeId} for navigation entry ${entry.entryId}"
            }
        val preservesStack = entry.preservesAiPrimaryStack(routeSpec)
        val savedStack = if (preservesStack) savedAiPrimaryStacks[entry.entryId] else null
        if (!preservesStack) {
            savedAiPrimaryStacks.remove(entry.entryId)
        }
        val targetRoot = entry.toAiPrimaryRouteEntry(source)
        val restoreChildren =
            savedStack != null &&
                (
                    entry.entryId != aiSettingsDrawerEntry.entryId ||
                        hasSameAiSettingsSourceFamily(savedStack.first().source, source)
                    )
        val targetStack = buildAiPrimaryStack(targetRoot, savedStack, restoreChildren)
        isNavigatingBack = false
        routerState.restoreStack(targetStack)
    }

    fun openKiyoriSettingsRoot(
        screen: Screen,
        rootId: String,
    ) {
        val settingsNavigation = shellState.settingsNavigation
        if (settingsNavigation != null) {
            navigateTo(
                newScreen = screen,
                source = RouteEntrySource.KIYORI_SETTINGS,
                forceNewInstance = true,
                navigationContextId = settingsNavigation.sessionId,
            )
            updateShellState(shellState.showSettingsOperitRoute())
            return
        }
        saveCurrentAiPrimaryStack()
        isNavigatingBack = false
        val nextShellState = shellState.openSettings(
            origin = if (shellState.primaryDestination == PrimaryDestination.SOFTWARE_HOME &&
                shellState.softwareHomePage == SoftwareHomePage.MINUS_ONE) KiyoriSettingsOrigin.MINUS_ONE_PAGE
                else KiyoriSettingsOrigin.BOTTOM_NAVIGATION,
        ).showSettingsOperitRoute()
        routerState.resetTo(
            operitNavigation
                .toEntry(
                    screen = screen,
                    source = RouteEntrySource.KIYORI_SETTINGS,
                ).copy(
                    instanceId = "kiyori.settings.root:$rootId",
                    navigationRootEntryId = "kiyori.settings.$rootId",
                    navigationContextId = checkNotNull(nextShellState.settingsNavigation).sessionId,
                ),
        )
        updateShellState(nextShellState)
    }

    fun performGoBack() {
        val toolboxReturn = popKiyoriToolboxRoute(routerState, toolboxRouteReturn)
        if (toolboxReturn != null) {
            updateShellState(toolboxReturn)
            toolboxRouteReturn = null
            return
        }
        val documentReturn = documentOfficeReturn
        if (documentReturn?.first == routerState.currentEntry.instanceId && routerState.canPop) {
            routerState.pop()
            updateShellState(documentReturn.second)
            documentOfficeReturn = null
            DocumentWorkspace.getInstance(context).show()
            return
        }
        if (routerState.canPop) {
            isNavigatingBack = true
            val nextShellState =
                popKiyoriRouterBackStack(
                    routerState = routerState,
                    shellState = shellState,
                )
            if (nextShellState != shellState) {
                updateShellState(nextShellState)
            }
        } else if (currentScreen !is Screen.AiChat) {
            isNavigatingBack = true
            val rootSource = routerState.backStack.first().source
            if (rootSource == RouteEntrySource.KIYORI_SETTINGS) {
                checkNotNull(shellState.settingsNavigation) {
                    "A Kiyori settings Router root requires an active settings session."
                }
                updateShellState(shellState.restoreSettingsAfterOperitRoute())
            } else {
                replaceAiPrimary(aiChatDrawerEntry, RouteEntrySource.DEFAULT)
                updateShellState(
                    shellState.showSoftwareHomePage(SoftwareHomePage.AI_HOME),
                )
            }
        }
    }

    var isBackRequestInProgress by remember { mutableStateOf(false) }

    fun requestGoBack() {
        val requestedRouteInstanceId = routerState.currentEntry.instanceId
        if (!routeBackGuardRegistry.hasGuard(requestedRouteInstanceId)) {
            performGoBack()
            return
        }
        if (isBackRequestInProgress) {
            return
        }

        isBackRequestInProgress = true
        scope.launch {
            try {
                val canNavigateBack =
                    routeBackGuardRegistry.canNavigateBack(requestedRouteInstanceId)
                if (
                    canNavigateBack &&
                        routerState.currentEntry.instanceId == requestedRouteInstanceId
                ) {
                    performGoBack()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                KiyoriLogger.e(TAG, "返回处理失败", e)
            } finally {
                isBackRequestInProgress = false
            }
        }
    }

    fun runToolPkgNavigationEntryAction(entry: NavigationEntrySpec) {
        // 动作型扩展不一定打开页面；连点仍须按一次执行处理，不能重复提交外部副作用。
        if (runningNavigationAction) {
            Toast.makeText(context, "工具操作正在执行，请稍候。", Toast.LENGTH_SHORT).show()
            return
        }
        val action = entry.action
        requireNotNull(action) { "Navigation entry ${entry.entryId} has no action" }
        val ownerPackageName =
            requireNotNull(entry.ownerPackageName) {
                "Action navigation entry ${entry.entryId} has no owner package"
            }
        runningNavigationAction = true
        scope.launch {
            try {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    operitNavigation.runToolPkgNavigationEntryAction(
                        containerPackageName = ownerPackageName,
                        entryId = entry.entryId,
                        functionName = action.functionName,
                        inlineFunctionSource = action.functionSource,
                        eventPayload = mapOf(
                            "entryId" to entry.entryId,
                            "routeId" to entry.routeId,
                            "surface" to entry.surface.name.lowercase(),
                            "title" to entry.title,
                            "description" to entry.description,
                        ),
                    ).getOrThrow()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                KiyoriLogger.e(TAG, "ToolPkg navigation action failed: entryId=${entry.entryId}, package=$ownerPackageName", error)
                Toast.makeText(context, "工具操作失败，请查看日志后重试。", Toast.LENGTH_LONG).show()
            } finally {
                runningNavigationAction = false
            }
        }
    }

    fun selectAiDrawerEntry(entry: NavigationEntrySpec) {
        if (!shellState.isAiDrawerOpen || isAiDrawerSelectionConsumed) {
            return
        }
        isAiDrawerSelectionConsumed = true
        if (entry.entryId == "main.toolbox") {
            updateShellState(shellState.openToolbox(fromAi = true))
            return
        }
        val action = entry.action
        if (action != null) {
            updateShellState(shellState.closeAiDrawer())
            runToolPkgNavigationEntryAction(entry)
            return
        }
        if (entry.entryId == aiSettingsDrawerEntry.entryId) {
            updateShellState(
                shellState.openSettings(origin = KiyoriSettingsOrigin.AI_HOST),
            )
            return
        }
        when (resolveAiDrawerSelection(currentAiPrimaryEntryId, entry.entryId)) {
            AiDrawerSelectionEffect.CLOSE_ONLY -> Unit
            AiDrawerSelectionEffect.REPLACE_PRIMARY ->
                replaceAiPrimary(entry, RouteEntrySource.AI_DRAWER)
        }
        updateShellState(shellState.closeAiDrawer())
    }

    fun submitWebSearch(request: KiyoriWebSearchRequest) {
        val createdSessionId =
            browserCoordinator.value.openSearchResultInNewSession(
                url = request.targetUrl,
                profile = request.profile,
                query = request.query,
                engineId = request.engineId,
                source = request.source,
            )
        if (createdSessionId != null) {
            if (request.profile.shouldPersistBrowserHistory) {
                scope.launch {
                    browserHistoryStore.value.addSearchHistory(
                        query = request.query,
                        targetUrl = request.targetUrl,
                        engineId = request.engineId,
                        source = request.source,
                    )
                }
            }
            // 搜索可能来自软件首页或负一屏；按当前来源记录返回点，退出浏览器时回到发起页。
            updateShellState(
                shellState.openBrowser(shellState.resolveExternalBrowserReturnTarget()),
            )
        }
    }

    fun openBrowserWorkspaceFromSettings(route: KiyoriBrowserWorkspaceRoute) {
        val settingsNavigation = shellState.settingsNavigation ?: return
        val pluginRouteId = route.stableId
        val token =
            BrowserWorkspaceReturnToken(
                settingsSessionId = settingsNavigation.sessionId,
                settingsRoutes = settingsNavigation.routes,
                sourceBrowserSessionId = browserCoordinator.value.activeSessionId(),
                initialPluginRouteId = pluginRouteId,
            )
        browserWorkspaceReturnToken = token
        updateShellState(shellState.suspendSettingsForBrowserWorkspace())
        browserCoordinator.value.openBrowserWorkspace(route) {
            val currentToken = browserWorkspaceReturnToken
            if (
                currentToken != null &&
                    shellState.settingsNavigation?.sessionId == currentToken.settingsSessionId
            ) {
                val suspendedNavigation =
                    checkNotNull(shellState.settingsNavigation) {
                        "Browser workspace return requires the suspended settings session."
                    }
                check(
                    suspendedNavigation.presentation ==
                        KiyoriSettingsPresentation.SUSPENDED_FOR_BROWSER_WORKSPACE,
                ) {
                    "Browser workspace return requires a suspended settings presentation."
                }
                check(suspendedNavigation.routes == currentToken.settingsRoutes) {
                    "Browser workspace changed the suspended settings route stack."
                }
                check(currentToken.initialPluginRouteId == pluginRouteId) {
                    "Browser workspace closed with a mismatched route token."
                }
                browserCoordinator.value.restoreBrowserWorkspaceSourceSession(
                    currentToken.sourceBrowserSessionId,
                )
                browserWorkspaceReturnToken = null
                updateShellState(shellState.restoreSettingsFromBrowserWorkspace())
            }
        }
    }

    fun openAiHome(action: AiHomeQuickAction?) {
        replaceAiPrimary(aiChatDrawerEntry, RouteEntrySource.DEFAULT)
        action?.let(PendingAiHomeActionHandler::request)
        updateShellState(
            shellState.showSoftwareHomePage(SoftwareHomePage.AI_HOME),
        )
    }

    // Function to navigate to TokenConfig, treated as sub-navigation.
    fun navigateToTokenConfig() {
        navigateTo(Screen.TokenConfig)
    }

    BackHandler(
        enabled =
            shouldEnableKiyoriAppBackHandler(
                currentScreenIsAiChat = currentScreen is Screen.AiChat,
                isAiDrawerOpen = shellState.isAiDrawerOpen,
                settingsPresentation = shellState.settingsNavigation?.presentation,
            ) && shellState.primaryDestination == PrimaryDestination.SOFTWARE_HOME,
        onBack = { requestGoBack() },
    )

    val aiTopBarMode = resolveAiTopBarMode(currentRouteEntry)
    val showNavigationMenu = aiTopBarMode == AiTopBarMode.DRAWER

    var isLoading by remember { mutableStateOf(false) }
    var isAiHomeGestureBlocked by remember { mutableStateOf(false) }
    val isWideLayout = with(density) { windowInfo.containerSize.width.toDp() } >= 600.dp
    var lastExitAttemptAt by remember { mutableLongStateOf(0L) }
    var isNetworkAvailable by remember { mutableStateOf(false) }
    var networkType by remember { mutableStateOf(resources.getString(R.string.not_connected)) }

    LaunchedEffect(context.applicationContext) {
        while (true) {
            val snapshot =
                withContext(Dispatchers.IO) {
                    NetworkStateSnapshot(
                        isAvailable = NetworkUtils.isNetworkAvailable(context.applicationContext),
                        type = NetworkUtils.getNetworkType(context.applicationContext),
                    )
                }
            isNetworkAvailable = snapshot.isAvailable
            networkType = snapshot.type
            delay(10_000)
        }
    }

    // Get FPS counter display setting
    val displayPreferencesManager = remember { DisplayPreferencesManager.getInstance(context) }
    val showFpsCounter = displayPreferencesManager.showFpsCounter.collectAsState(initial = false).value
    val enableNavigationAnimation =
        displayPreferencesManager.enableNavigationAnimation
            .collectAsState(initial = true)
            .value

    // Main app container
    Box(modifier = Modifier.fillMaxSize()) {
        OperitNavigationIntegrationEffects(
            integration = operitNavigation,
            routerState = routerState,
            aiDrawerEntries = aiDrawerEntries,
            onNavigationStarted = {
                isNavigatingBack = false
            },
        )
        val engineAssemblyForOpen = remember(context) { com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context) }
        val workspaceOpenCoordinator = remember(engineAssemblyForOpen) {
            com.kiyori.integration.ai.navigation.WorkspaceOpenCoordinator(
                rootPathResolver = { rootKey, _ -> engineAssemblyForOpen.resolveArtifactOpenRoot(rootKey) },
            )
        }
        var antigravityOpenedFromChat by remember { mutableStateOf(false) }
        LaunchedEffect(currentScreen) {
            if (currentScreen !is Screen.AntigravityAccount && antigravityOpenedFromChat) {
                antigravityOpenedFromChat = false
            }
        }
        CompositionLocalProvider(
            com.kiyori.integration.ai.navigation.LocalChatOpenRequest provides chatOpenRequest,
            com.kiyori.integration.ai.navigation.LocalConsumeChatOpenRequest provides onChatOpenHandled,
            com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory provides { path ->
                updateShellState(shellState.openFileManager(path, "android"))
            },
            com.kiyori.integration.ai.navigation.LocalWorkspaceOpenCoordinator provides workspaceOpenCoordinator,
            com.kiyori.integration.ai.navigation.LocalWorkspaceOpenRequestHandler provides { request ->
                val result = workspaceOpenCoordinator.submit(request)
                if (result is com.kiyori.integration.ai.navigation.WorkspaceOpenResult.Accepted) {
                    val pending = workspaceOpenCoordinator.pendingReveal.value
                    if (pending != null && pending.requestId == result.requestId) {
                        updateShellState(shellState.openFileManager(pending.targetDirectoryPath, pending.environment))
                    }
                }
                result
            },
            LocalAppNavigationModel provides navigationModel,
            com.kiyori.ui.components.LocalKiyoriDrawerNetworkStatus provides
                com.kiyori.ui.components.KiyoriDrawerNetworkStatus(isNetworkAvailable, networkType),
            LocalRouteBackGuardRegistry provides routeBackGuardRegistry,
            LocalAccountWeb provides accountWeb,
            LocalOpenBrowser provides {
                updateShellState(
                    shellState.openBrowser(
                        returnTarget = KiyoriBrowserReturnTarget.AI_HOME,
                        exitPresentation =
                            KiyoriBrowserExitPresentation.MINIMIZED_INDICATOR,
                    ),
                )
            },
            com.kiyori.app.ai.navigation.LocalOpenUrlInBrowser provides { targetUrl ->
                pendingForegroundBrowserUrl = targetUrl
                val returnTarget = when {
                    shellState.settingsNavigation != null -> KiyoriBrowserReturnTarget.SETTINGS_HOME
                    else -> KiyoriBrowserReturnTarget.AI_HOME
                }
                updateShellState(
                    shellState.openBrowser(
                        returnTarget = returnTarget,
                        exitPresentation = KiyoriBrowserExitPresentation.MINIMIZED_INDICATOR,
                    ),
                )
            },
            com.kiyori.app.ai.navigation.LocalOpenCodexAccounts provides {
                navigateTo(Screen.CodexAccounts)
            },
            com.kiyori.app.ai.navigation.LocalOpenCodexSettings provides {
                navigateTo(Screen.CodexSettings)
            },
            com.kiyori.app.ai.navigation.LocalOpenAntigravityAccount provides {
                antigravityOpenedFromChat = true
                navigateTo(Screen.AntigravityAccount)
            },
            com.kiyori.app.ai.navigation.LocalAntigravityOpenedFromChat provides
                (antigravityOpenedFromChat && currentScreen is Screen.AntigravityAccount),
            com.kiyori.app.ai.navigation.LocalSearchWebText provides { rawQuery ->
                scope.launch {
                    val request =
                        resolveKiyoriWebSearchRequest(
                            rawQuery = rawQuery,
                            searchEngine = browserHistoryStore.value.searchEngineFlow.first(),
                            profile =
                                browserCoordinator.value
                                    .newSessionProfileState()
                                    .defaultProfile,
                            source = KiyoriBrowserSearchSource.BROWSER_HOME,
                        )
                    request?.let(::submitWebSearch)
                }
            },
        ) {
            KiyoriAppShell(
                state = shellState,
                fileOpenRequest = fileOpenRequest,
                onFileOpenHandled = onFileOpenHandled,
                onStateChange = updateShellState,
                aiHostIsRoot = currentScreen is Screen.AiChat,
                aiHomeGestureBlocked = isAiHomeGestureBlocked,
                selectedAiEntryId = currentAiPrimaryEntryId,
                aiDrawerEntries = aiDrawerEntries,
                isNetworkAvailable = isNetworkAvailable,
                networkType = networkType,
                browserWindowCount = browserWindowCount,
                onAiDrawerEntrySelected = ::selectAiDrawerEntry,
                onOpenToolboxEntry = { entry ->
                    if (entry.action != null) {
                        runToolPkgNavigationEntryAction(entry)
                    } else if (
                        shellState.primaryDestination == PrimaryDestination.MINI_APP_HOME ||
                        (shellState.primaryDestination == PrimaryDestination.SOFTWARE_HOME &&
                            shellState.softwareHomePage == SoftwareHomePage.MINUS_ONE) ||
                        shellState.settingsNavigation?.currentRoute == KiyoriSettingsRoute.MINI_APPS
                    ) {
                        val route = routerState.navigate(routeId = entry.routeId, args = entry.routeArgs,
                            source = RouteEntrySource.KIYORI_TOOLBOX,
                            routeSpec = navigationModel.routesById[entry.routeId]?.copy(reuseOnTop = false))
                        toolboxRouteReturn = route.instanceId to shellState
                        updateShellState(shellState.showSoftwareHomePage(SoftwareHomePage.AI_HOME))
                    }
                },
                onOpenDocumentOffice = { entry ->
                    val route = routerState.navigate(routeId = entry.routeId, args = entry.routeArgs,
                        routeSpec = navigationModel.routesById[entry.routeId]?.copy(reuseOnTop = false))
                    documentOfficeReturn = route.instanceId to shellState
                    updateShellState(shellState.showSoftwareHomePage(SoftwareHomePage.AI_HOME))
                },
                onOpenAiHome = { openAiHome(AiHomeQuickAction.FOCUS_INPUT) },
                onCloseAi = {
                    // 先保存当前 AI 一级路由并切回 AI 根，避免旧插件页面继续覆盖软件首页。
                    saveCurrentAiPrimaryStack()
                    isNavigatingBack = false
                    routerState.resetTo(aiChatDrawerEntry.toAiPrimaryRouteEntry(RouteEntrySource.DEFAULT))
                    updateShellState(shellState.showSoftwareHomePage(SoftwareHomePage.HOME))
                },
                onAiQuickAction = { action -> openAiHome(action) },
                onAiHomeSettled = PendingAiHomeActionHandler::markAiHomeReady,
                onOpenBrowserWindows = {
                    browserCoordinator.value.openWindowOverview()
                    updateShellState(
                        shellState.openBrowser(KiyoriBrowserReturnTarget.SOFTWARE_HOME),
                    )
                },
                onQueueForegroundBrowserUrl = { url ->
                    pendingForegroundBrowserUrl = url
                },
                onOpenBookmarkInTab = { url, active ->
                    browserCoordinator.value.openUrlInSiblingSession(url, active)
                },
                onOpenAccountConnectionsFromKiyoriSettings = {
                    openKiyoriSettingsRoot(
                        screen = Screen.AccountConnectionsSettings,
                        rootId = "account_connections",
                    )
                },
                onOpenAiAssistantFromKiyoriSettings = {
                    val settingsNavigation = shellState.settingsNavigation
                    if (settingsNavigation != null) {
                        navigateTo(
                            newScreen = Screen.Settings,
                            source = RouteEntrySource.KIYORI_SETTINGS,
                            forceNewInstance = true,
                            navigationContextId = settingsNavigation.sessionId,
                        )
                        updateShellState(shellState.showSettingsOperitRoute())
                    } else {
                        updateShellState(
                            shellState.openSettings(origin = KiyoriSettingsOrigin.AI_HOST)
                        )
                    }
                },
                onOpenBrowserSettingsFromKiyoriSettings = {
                    updateShellState(
                        if (shellState.settingsNavigation != null) {
                            shellState.openSettingsRoute(KiyoriSettingsRoute.BROWSER)
                        } else {
                            shellState.openSettings(
                                origin = KiyoriSettingsOrigin.BOTTOM_NAVIGATION,
                                initialRoute = KiyoriSettingsRoute.BROWSER,
                            )
                        },
                    )
                },
                onOpenAppearanceSettingsFromKiyoriSettings = {
                    openKiyoriSettingsRoot(
                        screen = Screen.AppearanceSettings,
                        rootId = "appearance",
                    )
                },
                onOpenDataSettingsFromKiyoriSettings = {
                    openKiyoriSettingsRoot(
                        screen = Screen.DataManagementSettings,
                        rootId = "data_management",
                    )
                },
                onOpenBrowserWorkspace = ::openBrowserWorkspaceFromSettings,
                onOpenSettingsDetail = { detail ->
                    openKiyoriSettingsRoot(screen = resolveKiyoriSettingsSearchDetail(detail), rootId = "detail")
                },
                onSubmitWebSearch = ::submitWebSearch,
                onRequestExit = {
                    val now = System.currentTimeMillis()
                    if (now - lastExitAttemptAt <= EXIT_CONFIRM_WINDOW_MILLIS) {
                        activity.finishAffinity()
                    } else {
                        lastExitAttemptAt = now
                        Toast.makeText(
                            context,
                            R.string.kiyori_shell_exit_hint,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                // 负一屏“退出”是用户显式的退出动作，不再走返回键的二次确认窗口。
                onExitApp = { activity.finishAffinity() },
                browserHome = { modifier, systemBackEnabled ->
                    androidx.compose.runtime.CompositionLocalProvider(
                        com.kiyori.app.ai.components.LocalKiyoriOpenFileManager provides { updateShellState(shellState.openFileManager()) },
                        com.kiyori.app.ai.components.LocalKiyoriOpenBrowserPasswords provides {
                            updateShellState(shellState.openSettings(origin = KiyoriSettingsOrigin.BROWSER_HOME,
                                initialRoute = KiyoriSettingsRoute.BROWSER_PASSWORD_MANAGER))
                        },
                    ) {
                    // 从浏览器进入设置时，底层宿主仍驻留。账号层独占 WebView 到离开该页，
                    // 旧宿主须重新获取展示权，否则返回浏览器会留下空白视图。
                    if (!accountWeb.ownsBrowser) KiyoriBrowserHome(
                        onAskAiAboutText = { text ->
                            com.kiyori.app.ai.SharedFileHandler.setSharedText(text)
                            openAiHome(AiHomeQuickAction.FOCUS_INPUT)
                        },
                        onExitBrowser = {
                            updateShellState(
                                shellState.exitBrowser(),
                            )
                        },
                        onOpenAiDialogue = {
                            openAiHome(AiHomeQuickAction.FOCUS_INPUT)
                        },
                        onOpenSettingsHome = {
                            updateShellState(
                                shellState.openSettings(
                                    origin = KiyoriSettingsOrigin.BROWSER_HOME,
                                ),
                            )
                        },
                        onOpenDownloadSettings = {
                            updateShellState(
                                shellState.openSettings(
                                    origin = KiyoriSettingsOrigin.BROWSER_HOME,
                                    initialRoute = KiyoriSettingsRoute.DOWNLOAD,
                                ),
                            )
                        },
                        onCloseBrowser = {
                            updateShellState(shellState.exitBrowser())
                        },
                        pendingForegroundUrl = pendingForegroundBrowserUrl,
                        onPendingForegroundUrlHandled = { handledUrl ->
                            if (pendingForegroundBrowserUrl == handledUrl) {
                                pendingForegroundBrowserUrl = null
                            }
                        },
                        exitPresentation = shellState.browserExitPresentation,
                        systemBackEnabled = systemBackEnabled,
                        modifier = modifier,
                    )
                    }
                },
                aiHost = {
                    // Browser Home 会先注册自己的系统返回。设置详情在这里接管返回，才能压住
                    // 底层 Browser；具体设置页面随后注册的未保存确认仍然拥有更高优先级。
                    BackHandler(
                        enabled =
                            shouldEnableKiyoriOperitSettingsBackHandler(
                                currentScreenIsAiChat = currentScreen is Screen.AiChat,
                                isAiDrawerOpen = shellState.isAiDrawerOpen,
                                settingsPresentation =
                                    shellState.settingsNavigation?.presentation,
                            ),
                        onBack = { requestGoBack() },
                    )
                    AppContent(
                        currentRouteEntry = currentRouteEntry,
                        currentScreen = currentScreen,
                        selectedItem = selectedItem,
                        isWideLayout = isWideLayout,
                        isLoading = isLoading,
                        navController = navController,
                        showFpsCounter = showFpsCounter,
                        enableNavigationAnimation = enableNavigationAnimation,
                        onScreenChange = { screen -> navigateTo(screen) },
                        onOpenNavigation = {
                            updateShellState(
                                shellState
                                    .showSoftwareHomePage(SoftwareHomePage.AI_HOME)
                                    .openAiDrawer(),
                            )
                        },
                        navigateToTokenConfig = ::navigateToTokenConfig,
                        onGestureConsumed = { consumed ->
                            isAiHomeGestureBlocked = consumed
                        },
                        showNavigationMenu = showNavigationMenu,
                        onGoBack = ::requestGoBack,
                        onOpenKiyoriNetworkProxy = {
                            updateShellState(
                                shellState
                                    .openSettings(origin = KiyoriSettingsOrigin.AI_HOST)
                                    .openSettingsRoute(KiyoriSettingsRoute.MORE_FEATURES)
                                    .openSettingsRoute(KiyoriSettingsRoute.NETWORK_PROXY),
                            )
                        },
                        isNavigatingBack = isNavigatingBack,
                        // 保留的 AI 路由不能在 Shell 设置输入框上继续施加 adjustPan。
                        settingsSurfaceActive = shellState.settingsNavigation?.presentation in setOf(
                            KiyoriSettingsPresentation.PRIMARY_ROOT,
                            KiyoriSettingsPresentation.SOURCE_OVERLAY,
                            KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL,
                        ),
                        isAiDrawerOpen = shellState.isAiDrawerOpen,
                    )
                },
            )
            AccountWebLayer(accountWeb)
        }

    }
}

internal fun resolveKiyoriSettingsSearchDetail(detail: KiyoriSettingsDetail): Screen = when (detail) {
    KiyoriSettingsDetail.ACCOUNT_CONNECTIONS_SETTINGS -> Screen.AccountConnectionsSettings
    KiyoriSettingsDetail.KIYORI_ACCOUNT_DETAIL -> Screen.KiyoriAccountDetail
    KiyoriSettingsDetail.KIYORI_ACCOUNT_ACCESS -> Screen.KiyoriAccountAccess
    KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY -> Screen.KiyoriAccountSecurity
    KiyoriSettingsDetail.CODEX_ACCOUNTS -> Screen.CodexAccounts
    KiyoriSettingsDetail.ANTIGRAVITY_ACCOUNT -> Screen.AntigravityAccount
    KiyoriSettingsDetail.CHATGPT_ACCOUNT_DETAIL -> Screen.ChatGptAccount
    KiyoriSettingsDetail.DEEPSEEK_ACCOUNT_DETAIL -> Screen.DeepSeekAccount
    KiyoriSettingsDetail.GITHUB_ACCOUNT_DETAIL -> Screen.GitHubAccount
    KiyoriSettingsDetail.BILIBILI_ACCOUNT_DETAIL -> Screen.BilibiliAccount
    KiyoriSettingsDetail.DOUBAO_ACCOUNT_DETAIL -> Screen.DoubaoAccount
    KiyoriSettingsDetail.BANGUMI_ACCOUNT_DETAIL -> Screen.BangumiAccount
    KiyoriSettingsDetail.SETTINGS -> Screen.Settings
    KiyoriSettingsDetail.APPEARANCE_SETTINGS -> Screen.AppearanceSettings
    KiyoriSettingsDetail.DATA_MANAGEMENT_SETTINGS -> Screen.DataManagementSettings
    KiyoriSettingsDetail.MODEL_CONFIG -> Screen.ModelConfig
    KiyoriSettingsDetail.ENGINE_MANAGEMENT -> Screen.EngineManagement
    KiyoriSettingsDetail.FUNCTIONAL_CONFIG -> Screen.FunctionalConfig
    KiyoriSettingsDetail.MODEL_PROMPTS_SETTINGS -> Screen.ModelPromptsSettings
    KiyoriSettingsDetail.USER_PREFERENCES_SETTINGS -> Screen.UserPreferencesSettings
    KiyoriSettingsDetail.AVATAR_SETTINGS -> Screen.AvatarSettings
    KiyoriSettingsDetail.WAIFU_MODE_SETTINGS -> Screen.WaifuModeSettings
    KiyoriSettingsDetail.TEXT_TO_SPEECH_SETTINGS -> Screen.TextToSpeechSettings
    KiyoriSettingsDetail.SPEECH_TO_TEXT_SETTINGS -> Screen.SpeechToTextSettings
    KiyoriSettingsDetail.VOICE_WAKEUP_SETTINGS -> Screen.VoiceWakeupSettings
    KiyoriSettingsDetail.CONTEXT_SUMMARY_SETTINGS -> Screen.ContextSummarySettings
    KiyoriSettingsDetail.TOOL_PERMISSION -> Screen.ToolPermission
    KiyoriSettingsDetail.TOKEN_USAGE_STATISTICS -> Screen.TokenUsageStatistics
    KiyoriSettingsDetail.EXTERNAL_HTTP_CHAT_SETTINGS -> Screen.ExternalHttpChatSettings
    KiyoriSettingsDetail.ARTIFACT_STORAGE_SETTINGS -> Screen.ArtifactStorageSettings
    KiyoriSettingsDetail.LANGUAGE_SETTINGS -> Screen.LanguageSettings
    KiyoriSettingsDetail.THEME_SETTINGS -> Screen.ThemeSettings
    KiyoriSettingsDetail.GLOBAL_DISPLAY_SETTINGS -> Screen.GlobalDisplaySettings
    KiyoriSettingsDetail.LAYOUT_ADJUSTMENT_SETTINGS -> Screen.LayoutAdjustmentSettings
    KiyoriSettingsDetail.CHAT_BACKUP_SETTINGS -> Screen.ChatBackupSettings
    KiyoriSettingsDetail.CHAT_HISTORY_SETTINGS -> Screen.ChatHistorySettings
}
