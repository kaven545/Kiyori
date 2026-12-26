package com.kiyori.app.ai.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.kiyori.app.ai.navigation.LocalRouteInstanceId
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.app.ai.navigation.LocalTopBarTitleContent
import com.kiyori.app.ai.navigation.RouteEntry
import com.kiyori.app.ai.navigation.TopBarTitleContent
import com.kiyori.app.ai.screens.Screen
import com.kiyori.ui.components.settings.KiyoriSettingsNavigationIcon
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.ui.common.NavItem
import com.kiyori.ui.common.composedsl.ToolPkgComposeDslToolScreen
import com.kiyori.ui.common.displays.FpsCounter
import com.kiyori.ui.components.CustomScaffold
import com.kiyori.ui.components.KiyoriTopBarActions

// 定义一个 CompositionLocal，用于向下传递当前屏幕是否可见的状态
// 兼容既有调用方，实际值与新工具页面由共享 ui 层持有，不能创建第二个 Local。
val LocalIsCurrentScreen = com.kiyori.ui.components.LocalIsCurrentScreen
val LocalSetScreenSoftInputMode = compositionLocalOf<(Int?) -> Unit> { {} }
val LocalSetUseScreenImePadding = compositionLocalOf<(Boolean) -> Unit> { {} }
val LocalKiyoriOpenAiDrawer = compositionLocalOf<(() -> Unit)?> { null }
val LocalKiyoriAiDrawerOpen = compositionLocalOf { false }
internal typealias KiyoriEmbeddedSettingsNavigation =
    com.kiyori.ui.components.settings.KiyoriEmbeddedSettingsNavigation
internal val LocalKiyoriEmbeddedSettingsNavigation
    get() = com.kiyori.ui.components.settings.LocalKiyoriEmbeddedSettingsNavigation
internal val LocalOpenKiyoriNetworkProxy
    get() = com.kiyori.ui.components.settings.LocalOpenKiyoriNetworkProxy
internal val LocalOpenKiyoriSystemPermissions
    get() = com.kiyori.ui.components.settings.LocalOpenKiyoriSystemPermissions
internal val LocalOpenKiyoriGlobalSettingsSearch
    get() = com.kiyori.ui.components.settings.LocalOpenKiyoriGlobalSettingsSearch

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

private fun Activity.manifestSoftInputMode(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getActivityInfo(
            componentName,
            PackageManager.ComponentInfoFlags.of(0),
        ).softInputMode
    } else {
        @Suppress("DEPRECATION")
        packageManager.getActivityInfo(componentName, 0).softInputMode
    }

@Composable
private fun KiyoriSettingsThemeBoundary(
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    if (enabled) {
        KiyoriSettingsTheme(content)
    } else {
        content()
    }
}

@Composable
private fun ImeWakeListeningEffect(
    context: Context,
    density: androidx.compose.ui.unit.Density,
) {
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val imeOwner = remember { Any() }

    LaunchedEffect(context, imeVisible) {
        AIForegroundService.setWakeListeningSuspendedForIme(context, imeVisible, imeOwner)
    }
    DisposableEffect(context, imeOwner) {
        onDispose {
            AIForegroundService.setWakeListeningSuspendedForIme(context, false, imeOwner)
        }
    }
}

// 用于屏幕切换动画的状态
private enum class ScreenVisibility {
    VISIBLE,
    HIDDEN
}

@RequiresApi(Build.VERSION_CODES.O)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalAnimationApi::class)
@Composable
fun AppContent(
        currentRouteEntry: RouteEntry,
        currentScreen: Screen,
        selectedItem: NavItem?,
        isWideLayout: Boolean,
        isLoading: Boolean,
        navController: NavController,
        showFpsCounter: Boolean,
        enableNavigationAnimation: Boolean,
        onScreenChange: (Screen) -> Unit,
        onOpenNavigation: () -> Unit,
        navigateToTokenConfig: () -> Unit,
        onLoading: (Boolean) -> Unit = {},
        onError: (String) -> Unit = {},
        onGestureConsumed: (Boolean) -> Unit = {},
        showNavigationMenu: Boolean,
        onGoBack: () -> Unit,
        onOpenKiyoriNetworkProxy: () -> Unit = {},
        onOpenKiyoriSystemPermissions: () -> Unit = {},
        onOpenKiyoriGlobalSettingsSearch: (String) -> Unit = {},
        isNavigatingBack: Boolean = false,
        settingsSurfaceActive: Boolean = false,
        isAiDrawerOpen: Boolean = false,
) {
    // Get background image state
    val context = LocalContext.current
    val hostActivity = remember(context) { context.findActivity() }
    val manifestSoftInputMode = remember(hostActivity) { hostActivity?.manifestSoftInputMode() }
    val density = LocalDensity.current
    val pageTransitionDurationMillis = if (enableNavigationAnimation) 280 else 400
    val pageTransitionOffsetPx =
        with(density) { if (isWideLayout) 28.dp.toPx() else 20.dp.toPx() }
    ImeWakeListeningEffect(context = context, density = density)
    val preferencesManager = UserPreferencesManager.getInstance(context)

    // 获取聊天历史管理器
    val chatHistoryManager = ChatHistoryManager.getInstance(context)
    val currentChatId = chatHistoryManager.currentChatIdFlow.collectAsState(initial = null).value
    val chatHistories =
            chatHistoryManager.chatHistoriesFlow.collectAsState(initial = emptyList()).value

    // Get custom chat title from preferences
    val customChatTitle by preferencesManager.customChatTitle.collectAsState(initial = null)


    // 当前聊天标题
    val currentChatTitle =
            if (currentChatId != null) {
                chatHistories.find { it.id == currentChatId }?.title ?: ""
            } else {
                ""
            }
    // 屏幕缓存 Map - 保存已访问过的屏幕，使其状态得以保留
    val screenCache = remember { mutableStateMapOf<String, @Composable () -> Unit>() }
    val screenKeepAliveCache = remember { mutableStateMapOf<String, Boolean>() }
    val topBarActionsByScreen =
        remember { mutableStateMapOf<String, @Composable RowScope.() -> Unit>() }
    val topBarTitleContentByScreen =
        remember { mutableStateMapOf<String, TopBarTitleContent>() }
    val screenStateHolder = rememberSaveableStateHolder()
    // AI Home keeps one composition key so drawer navigation cannot recreate its runtime state.
    val currentScreenKey =
        remember(currentRouteEntry.instanceId, currentScreen) {
            if (currentScreen is Screen.AiChat) {
                "kiyori.ai_home"
            } else if (currentScreen.keepAlive) {
                currentScreen.stableScreenKey() ?: currentRouteEntry.instanceId
            } else {
                currentRouteEntry.instanceId
            }
        }
    var currentScreenSoftInputMode by remember(currentScreenKey) { mutableStateOf<Int?>(null) }
    var currentScreenUsesImePadding by remember(currentScreenKey) { mutableStateOf(false) }
    // 设置表单首次组成时就确定窗口策略，不能等字段聚焦后由子页发布。
    // adjustPan 与表单底部安全区并用会让窗口平移和 Compose 滚动重复避让键盘。
    val settingsOwnsIme = currentScreen.usesEmbeddedSettingsTopBar
    val effectiveSoftInputMode = resolveKiyoriRouteSoftInputMode(
        screen = currentScreen,
        requestedMode = currentScreenSoftInputMode,
        manifestMode = manifestSoftInputMode,
        settingsSurfaceActive = settingsSurfaceActive,
    )

    SideEffect {
        hostActivity?.window?.setSoftInputMode(effectiveSoftInputMode)
    }

    androidx.compose.runtime.DisposableEffect(hostActivity, manifestSoftInputMode) {
        onDispose {
            if (hostActivity != null && manifestSoftInputMode != null) {
                hostActivity.window.setSoftInputMode(manifestSoftInputMode)
            }
        }
    }

    KiyoriSettingsThemeBoundary(enabled = currentScreen.navItem == NavItem.Settings) {
        val isAiChatScreen = currentScreen is Screen.AiChat
        val rootMist = kiyoriMistBackdropColors()
        val resolvedAppearance = LocalKiyoriResolvedAppearance.current
        // 全站顶栏统一透明融于晨雾主题画布，无缝延伸至状态栏，消除非对话路由的纯白割裂顶栏。
        val appBarContainerColor = Color.Transparent
        val appBarContentColor = MaterialTheme.colorScheme.onSurface
        val appBarIconTint = com.kiyori.design.theme.kiyoriTopBarIconPrimary()
        CompositionLocalProvider(
            LocalAppBarContentColor provides appBarContentColor,
        ) {
        val currentTopBarActions =
            resolveKiyoriRouteScopedTopBarValue(
                currentScreenKey = currentScreenKey,
                valuesByScreenKey = topBarActionsByScreen,
            )
        val currentTopBarTitleContent =
            resolveKiyoriRouteScopedTopBarValue(
                currentScreenKey = currentScreenKey,
                valuesByScreenKey = topBarTitleContentByScreen,
            )
        // 所有由 AppContent 承载的路由统一铺设单一全局晨雾画布，从状态栏无缝流经顶栏、正文与底栏。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .kiyoriMistBackdrop(rootMist, appearance = resolvedAppearance),
        ) {
        // 使用Scaffold来正确处理顶部栏和内容的布局
        // contentWindowInsets = WindowInsets(0) 让内容可以延伸到系统栏下方，使背景能够完全填充
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                if (currentScreen.usesEmbeddedSettingsTopBar) {
                    return@Scaffold
                }
                val topBarMist = kiyoriMistBackdropColors()
                // 单一工具栏 - 使用小型化的设计
                // 使用 windowInsets 参数让 TopAppBar 自己处理状态栏的 insets
                Column {
                    TopAppBar(
                    windowInsets = WindowInsets.statusBars,
                    title = {
                        if (currentTopBarTitleContent != null) {
                            currentTopBarTitleContent.content()
                        } else {
                            val primaryTitle = when {
                                // 如果是AI对话界面且有自定义标题，则优先显示
                                currentScreen is Screen.AiChat && !customChatTitle.isNullOrEmpty() ->
                                    customChatTitle!!
                                // 优先使用Screen的标题
                                currentScreen.getTitle().isNotBlank() ->
                                    currentScreen.getTitle()
                                // 回退到导航项的标题资源
                                selectedItem?.titleResId != null &&
                                    selectedItem.titleResId != 0 ->
                                    stringResource(id = selectedItem.titleResId)
                                // 最后的默认值
                                else -> ""
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 4.dp),
                            ) {
                                if (primaryTitle.isNotBlank()) {
                                    Text(
                                        text = primaryTitle,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize =
                                            if (currentScreen.navItem == NavItem.Settings) 20.sp else 14.sp,
                                        color = appBarContentColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = currentScreen !is Screen.AiChat || currentChatTitle.isBlank()),
                                    )
                                }

                                // 显示当前聊天标题（仅在AI对话页面；主标题为空时不拼接多余的前缀横杠）
                                if (currentScreen is Screen.AiChat && currentChatTitle.isNotBlank()) {
                                    Text(
                                        text = if (primaryTitle.isNotBlank()) " · $currentChatTitle" else currentChatTitle,
                                        style = if (primaryTitle.isNotBlank()) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall,
                                        fontWeight = if (primaryTitle.isNotBlank()) FontWeight.Normal else FontWeight.Medium,
                                        color = if (primaryTitle.isNotBlank()) appBarContentColor.copy(alpha = 0.8f) else appBarContentColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = if (primaryTitle.isNotBlank()) Modifier.widthIn(max = 180.dp) else Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        // 导航按钮：48dp 圆形裁切热区 + dsh-Go 90ms 按压缩放反馈 + 主题自适应墨色 + 长按名称提示
                        val navInteraction = remember { MutableInteractionSource() }
                        val navLabel =
                            if (showNavigationMenu) stringResource(id = R.string.menu)
                            else stringResource(R.string.app_content_navigate_back)
                        com.kiyori.ui.components.KiyoriActionTooltip(navLabel) {
                            IconButton(
                                onClick = {
                                    if (showNavigationMenu) {
                                        onOpenNavigation()
                                    } else {
                                        onGoBack()
                                    }
                                },
                                interactionSource = navInteraction,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .kiyoriPressScale(navInteraction),
                            ) {
                                Icon(
                                    if (showNavigationMenu) Icons.Default.Menu
                                    else Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = navLabel,
                                    tint = appBarIconTint,
                                    modifier = Modifier.size(KiyoriSearchGeometry.icon.dp)
                                )
                            }
                        }
                    },
                    actions = {
                        if (currentTopBarTitleContent?.isSearch != true) KiyoriTopBarActions { currentTopBarActions?.invoke(this) }
                        else currentTopBarActions?.invoke(this)
                    },
                    colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = appBarContainerColor,
                        scrolledContainerColor = appBarContainerColor,
                        titleContentColor = appBarContentColor,
                        navigationIconContentColor = appBarContentColor,
                        actionIconContentColor = appBarContentColor
                    ),
                    // Scaffold会处理 insets, 这里不再需要手动添加 modifier
                )
                    HorizontalDivider(
                        thickness = KiyoriSurfaceTokens.outlineWidth,
                        color = topBarMist.chromeHairline,
                    )
                }
            },
            containerColor = Color.Transparent
        ) { innerPadding ->
            // 主内容区域
            // 添加底部导航栏的 padding，确保内容不会被导航栏遮挡；
            // 当页面显式接管局部 IME 避让（ADJUST_NOTHING，如 AI 对话页）时禁止外层再叠加 imePadding，
            // 否则会出现顶栏或输入框被双倍顶起。
            val applyOuterImePadding =
                effectiveSoftInputMode != WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING &&
                    (settingsOwnsIme || currentScreenUsesImePadding)
            Surface(
                modifier = Modifier
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .navigationBarsPadding()
                    .then(
                        if (applyOuterImePadding) {
                            Modifier.imePadding()
                        } else {
                            Modifier
                        }
                    )
                    .fillMaxSize(),
                color = if (isAiChatScreen) Color.Transparent else MaterialTheme.colorScheme.background
            ) {
                if (isLoading) {
                    // 加载中状态
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                modifier = Modifier.size(48.dp),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "...",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.app_content_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                } else {
                    // 主要内容 - 使用 Box 堆叠所有访问过的屏幕，保留状态
                    Box(modifier = Modifier.fillMaxSize()) {
                        val shouldKeepCurrentScreenAlive =
                            currentScreen.keepAlive ||
                                currentScreen is Screen.AiChat ||
                                (
                                    currentRouteEntry.navigationRootEntryId != null &&
                                        currentScreen !is Screen.ToolPkgComposeDsl &&
                                        currentScreen !is Screen.ToolPkgPluginConfig
                                    )
                        // A stable root may first arrive through a shortcut; drawer ownership must upgrade it.
                        if (
                            shouldKeepCurrentScreenAlive &&
                                screenKeepAliveCache[currentScreenKey] != true
                        ) {
                            screenKeepAliveCache[currentScreenKey] = true
                        }
                        // 将当前屏幕的 Composable 缓存起来
                        if (!screenCache.containsKey(currentScreenKey)) {
                            val screenSnapshot = currentScreen
                            // Native AI roots stay composed; ToolPkg pages retain only their declared contract.
                            screenKeepAliveCache[currentScreenKey] = shouldKeepCurrentScreenAlive
                            screenCache[currentScreenKey] = {
                                when (screenSnapshot) {
                                    is Screen.ToolPkgComposeDsl ->
                                        ToolPkgComposeDslToolScreen(
                                            navController = navController,
                                            routeInstanceId = currentScreenKey,
                                            containerPackageName = screenSnapshot.containerPackageName,
                                            uiModuleId = screenSnapshot.uiModuleId,
                                            fallbackTitle = screenSnapshot.title,
                                            routeArgs = screenSnapshot.routeArgs
                                        )
                                    is Screen.ToolPkgPluginConfig ->
                                        ToolPkgComposeDslToolScreen(
                                            navController = navController,
                                            routeInstanceId = currentScreenKey,
                                            containerPackageName = screenSnapshot.containerPackageName,
                                            uiModuleId = screenSnapshot.uiModuleId,
                                            fallbackTitle = screenSnapshot.title,
                                            routeArgs = screenSnapshot.routeArgs
                                        )
                                    else -> com.kiyori.design.theme.KiyoriToolboxTheme(
                                        enabled = screenSnapshot.navItem == com.kiyori.ui.common.NavItem.Toolbox &&
                                            !screenSnapshot.usesEmbeddedSettingsTopBar &&
                                            screenSnapshot !is Screen.Terminal && screenSnapshot !is Screen.TerminalSetup &&
                                            screenSnapshot !is Screen.FileManager,
                                    ) {
                                        screenSnapshot.Content(
                                            navController = navController,
                                            navigateTo = onScreenChange,
                                            onGoBack = onGoBack,
                                            hasBackgroundImage = false,
                                            onLoading = onLoading,
                                            onError = onError,
                                            onGestureConsumed = if (screenSnapshot is Screen.AiChat) onGestureConsumed else { _ -> }
                                        )
                                    }
                                }
                            }
                        }

                        // 优化渲染：只渲染当前屏幕和正在过渡的上一个屏幕
                        // 使用稳定的状态机，避免同一 key 被重复触发转场
                        var lastObservedCurrentKey by remember { mutableStateOf(currentScreenKey) }
                        var lastObservedScreen by remember { mutableStateOf(currentScreen) }
                        var lastObservedRouteEntry by remember { mutableStateOf(currentRouteEntry) }
                        var transitionFromKey by remember { mutableStateOf<String?>(null) }
                        var pendingRemovalKey by remember { mutableStateOf<String?>(null) }
                        var isTransitioning by remember { mutableStateOf(false) }
                        var transitionAllowsCrossfade by remember {
                            mutableStateOf(shouldCrossfadeKiyoriRouteTransition(
                                currentRouteEntry, currentRouteEntry, currentScreen, currentScreen))
                        }

                        val pendingRouteChangeAllowsCrossfade =
                            if (currentScreenKey != lastObservedCurrentKey) {
                                shouldCrossfadeKiyoriRouteTransition(
                                        previousRouteEntry = lastObservedRouteEntry,
                                        currentRouteEntry = currentRouteEntry,
                                        previousScreen = lastObservedScreen,
                                        currentScreen = currentScreen,
                                    )
                            } else {
                                null
                            }
                        val allowCrossfadeForActiveTransition =
                            resolveKiyoriActiveTransitionCrossfade(
                                pendingRouteChangeAllowsCrossfade =
                                    pendingRouteChangeAllowsCrossfade,
                                lastTransitionAllowsCrossfade = transitionAllowsCrossfade,
                            )

                        val effectivePreviousKey =
                            when {
                                !allowCrossfadeForActiveTransition -> null
                                currentScreenKey != lastObservedCurrentKey -> lastObservedCurrentKey
                                isTransitioning -> transitionFromKey
                                else -> null
                            }

                        LaunchedEffect(currentScreenKey) {
                            val fromKey = lastObservedCurrentKey
                            if (currentScreenKey == fromKey) return@LaunchedEffect

                            val canCrossfade =
                                shouldCrossfadeKiyoriRouteTransition(
                                    previousRouteEntry = lastObservedRouteEntry,
                                    currentRouteEntry = currentRouteEntry,
                                    previousScreen = lastObservedScreen,
                                    currentScreen = currentScreen,
                                )
                            val removalKey = if (isNavigatingBack) fromKey else null

                            transitionAllowsCrossfade = canCrossfade
                            transitionFromKey = if (canCrossfade) fromKey else null
                            pendingRemovalKey = removalKey
                            isTransitioning = canCrossfade
                            lastObservedCurrentKey = currentScreenKey
                            lastObservedScreen = currentScreen
                            lastObservedRouteEntry = currentRouteEntry

                            if (!canCrossfade) {
                                if (removalKey != null && removalKey != currentScreenKey) {
                                    screenCache.remove(removalKey)
                                    screenKeepAliveCache.remove(removalKey)
                                    topBarActionsByScreen.remove(removalKey)
                                    topBarTitleContentByScreen.remove(removalKey)
                                    screenStateHolder.removeState(removalKey)
                                }
                                pendingRemovalKey = null
                                return@LaunchedEffect
                            }

                            // 等待动画完成后停止过渡状态
                            kotlinx.coroutines.delay(pageTransitionDurationMillis.toLong())

                            isTransitioning = false
                            transitionFromKey = null
                            transitionAllowsCrossfade = true
                            pendingRemovalKey?.let { keyToRemove ->
                                if (keyToRemove != currentScreenKey) {
                                    screenCache.remove(keyToRemove)
                                    screenKeepAliveCache.remove(keyToRemove)
                                    topBarActionsByScreen.remove(keyToRemove)
                                    topBarTitleContentByScreen.remove(keyToRemove)
                                    screenStateHolder.removeState(keyToRemove)
                                }
                            }
                            pendingRemovalKey = null
                        }

                        val renderKeys = buildList {
                            screenKeepAliveCache.forEach { (screenKey, keepAlive) ->
                                if (keepAlive && screenKey != currentScreenKey) {
                                    add(screenKey)
                                }
                            }
                            if (effectivePreviousKey != null && effectivePreviousKey != currentScreenKey) {
                                add(effectivePreviousKey)
                            }
                            add(currentScreenKey)
                        }.distinct()

                        renderKeys.forEach { screenKey ->
                            val screenContent = screenCache[screenKey] ?: return@forEach
                            val isCurrentScreen = screenKey == currentScreenKey
                            key(screenKey) {
                                val hiddenScreenInteractionSource =
                                    remember(screenKey) { MutableInteractionSource() }
                                // 为每个屏幕维护一个独立的可见性状态
                                var visibility by remember { mutableStateOf(ScreenVisibility.HIDDEN) }

                                // 使用 LaunchedEffect 在 isCurrentScreen 状态变化后更新可见性
                                LaunchedEffect(isCurrentScreen) {
                                    visibility = if (isCurrentScreen) ScreenVisibility.VISIBLE else ScreenVisibility.HIDDEN
                                }

                                val transition = updateTransition(
                                    targetState = visibility,
                                    label = "ScreenVisibilityTransition"
                                )

                                val crossfadeAlpha by transition.animateFloat(
                                    transitionSpec = {
                                        tween(
                                            durationMillis = pageTransitionDurationMillis,
                                            easing =
                                                if (enableNavigationAnimation) {
                                                    if (targetState == ScreenVisibility.VISIBLE) {
                                                        LinearOutSlowInEasing
                                                    } else {
                                                        FastOutLinearInEasing
                                                    }
                                                } else {
                                                    FastOutSlowInEasing
                                                }
                                        )
                                    },
                                    label = "ScreenAlphaAnimation"
                                ) { currentVisibility ->
                                    if (currentVisibility == ScreenVisibility.VISIBLE) 1f else 0f
                                }
                                val alpha =
                                    resolveKiyoriCachedScreenAlpha(
                                        isCurrentScreen = isCurrentScreen,
                                        crossfadeAlpha = crossfadeAlpha,
                                        allowCrossfade = allowCrossfadeForActiveTransition,
                                    )

                                val translationX by transition.animateFloat(
                                    transitionSpec = {
                                        tween(
                                            durationMillis = pageTransitionDurationMillis,
                                            easing = FastOutSlowInEasing
                                        )
                                    },
                                    label = "ScreenTranslationXAnimation"
                                ) { currentVisibility ->
                                    if (!allowCrossfadeForActiveTransition) {
                                        0f
                                    } else if (!enableNavigationAnimation) {
                                        0f
                                    } else if (currentVisibility == ScreenVisibility.VISIBLE) {
                                        0f
                                    } else if (isCurrentScreen) {
                                        if (isNavigatingBack) -pageTransitionOffsetPx else pageTransitionOffsetPx
                                    } else {
                                        if (isNavigatingBack) pageTransitionOffsetPx * 0.45f
                                        else -pageTransitionOffsetPx * 0.45f
                                    }
                                }

                                val scale by transition.animateFloat(
                                    transitionSpec = {
                                        tween(
                                            durationMillis = pageTransitionDurationMillis,
                                            easing = FastOutSlowInEasing
                                        )
                                    },
                                    label = "ScreenScaleAnimation"
                                ) { currentVisibility ->
                                    if (!allowCrossfadeForActiveTransition) {
                                        1f
                                    } else if (!enableNavigationAnimation) {
                                        1f
                                    } else if (currentVisibility == ScreenVisibility.VISIBLE) {
                                        1f
                                    } else if (isCurrentScreen) {
                                        0.985f
                                    } else {
                                        0.992f
                                    }
                                }

                                Box(
                                    modifier =
                                        Modifier.fillMaxSize()
                                            .zIndex(if (isCurrentScreen) 1f else 0f)
                                            .graphicsLayer {
                                                this.alpha = alpha
                                                // 直接替换必须同时绕过旧动画的位移和缩放插值；
                                                // 快速点击/返回时仅修改目标值仍会暴露上一轮的中间帧。
                                                this.translationX = if (allowCrossfadeForActiveTransition) translationX else 0f
                                                scaleX = if (allowCrossfadeForActiveTransition) scale else 1f
                                                scaleY = if (allowCrossfadeForActiveTransition) scale else 1f
                                            }
                                            .then(
                                                if (isCurrentScreen) {
                                                    Modifier
                                                } else {
                                                    Modifier.clickable(
                                                        interactionSource = hiddenScreenInteractionSource,
                                                        indication = null,
                                                        onClick = {},
                                                    )
                                                },
                                            )
                                ) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        screenStateHolder.SaveableStateProvider(screenKey) {
                                            CompositionLocalProvider(
                                                LocalIsCurrentScreen provides isCurrentScreen,
                                                LocalRouteInstanceId provides screenKey,
                                                LocalTopBarActions provides { actions ->
                                                    topBarActionsByScreen[screenKey] = actions
                                                },
                                                LocalTopBarTitleContent provides { titleContent ->
                                                    if (titleContent == null) {
                                                        topBarTitleContentByScreen.remove(screenKey)
                                                    } else {
                                                        topBarTitleContentByScreen[screenKey] =
                                                            titleContent
                                                    }
                                                },
                                                LocalSetScreenSoftInputMode provides { mode ->
                                                    if (isCurrentScreen && currentScreenSoftInputMode != mode) {
                                                        currentScreenSoftInputMode = mode
                                                    }
                                                },
                                                LocalSetUseScreenImePadding provides { enabled ->
                                                    if (isCurrentScreen && currentScreenUsesImePadding != enabled) {
                                                        currentScreenUsesImePadding = enabled
                                                    }
                                                },
                                                LocalKiyoriEmbeddedSettingsNavigation provides
                                                    KiyoriEmbeddedSettingsNavigation(
                                                        icon =
                                                            if (showNavigationMenu) {
                                                                KiyoriSettingsNavigationIcon.MENU
                                                            } else {
                                                                KiyoriSettingsNavigationIcon.BACK
                                                            },
                                                        onClick =
                                                            if (showNavigationMenu) {
                                                                onOpenNavigation
                                                            } else {
                                                                onGoBack
                                                            },
                                                        ),
                                                LocalOpenKiyoriNetworkProxy provides
                                                    onOpenKiyoriNetworkProxy,
                                                LocalOpenKiyoriSystemPermissions provides
                                                    onOpenKiyoriSystemPermissions,
                                                LocalOpenKiyoriGlobalSettingsSearch provides
                                                    onOpenKiyoriGlobalSettingsSearch,
                                                LocalKiyoriOpenAiDrawer provides onOpenNavigation,
                                                LocalKiyoriAiDrawerOpen provides isAiDrawerOpen,
                                            ) {
                                                screenContent()
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 帧率计数器 - 放在所有屏幕之上
                        if (showFpsCounter) {
                            FpsCounter(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 80.dp, end = 16.dp)
                                    .zIndex(2f)
                            )
                        }
                    }
                }
            }
        }
        }
        }
    }
}
