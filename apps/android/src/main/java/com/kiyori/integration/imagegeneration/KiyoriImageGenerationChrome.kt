package com.kiyori.integration.imagegeneration

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import com.abrah.nightmare.MainView
import com.abrah.nightmare.R as NightmareR
import com.abrah.nightmare.embedded.ImageGenerationChrome
import com.abrah.nightmare.embedded.NightmareContext
import com.abrah.nightmare.embedded.NightmareLocales
import com.abrah.nightmare.ui.ShellLoad
import com.kiyori.design.theme.KIYORI_DRAWER_HEADER_TOP_SPACING_DP
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.createCustomTypography
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.ui.components.KiyoriDrawerFooter
import com.kiyori.ui.components.KiyoriDrawerQuickAction
import com.kiyori.ui.components.KiyoriDrawerTitle
import com.kiyori.ui.components.KiyoriDrawerNavigationRow
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriModalSideDrawer
import com.kiyori.ui.components.KiyoriSettingsIconBadge
import com.kiyori.ui.components.kiyoriIconColors
import com.kiyori.ui.components.KiyoriCompactTopBar
import com.kiyori.ui.components.KiyoriGlassIconButton
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.KiyoriSearchField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.contentDescription
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import com.kiyori.ui.components.settings.KiyoriSettingsRowDivider
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.repeatOnLifecycle

@Composable
private fun generationText(@StringRes id: Int, vararg args: Any): String {
    val base = LocalContext.current
    val config = LocalConfiguration.current
    val confirmedTags = NightmareLocales.rememberConfirmedTags()
    return remember(base, config, confirmedTags, id, args.contentHashCode()) {
        val localized = NightmareContext.wrap(base)
        if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
    }
}

private class NavigationOverlay { var dismiss: (() -> Unit)? = null }
private val LocalNavigationOverlay = staticCompositionLocalOf<NavigationOverlay?> { null }
private class PageNavigation {
    var title by mutableStateOf<String?>(null)
    var back: (() -> Unit)? = null
}
private val LocalPageNavigation = staticCompositionLocalOf<PageNavigation?> { null }

private object NightmareNoOpHapticFeedback : androidx.compose.ui.hapticfeedback.HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: androidx.compose.ui.hapticfeedback.HapticFeedbackType) = Unit
}

/** 纯呈现适配，严格复用 AI 侧抽屉与浏览器底抽屉，不创建宿主业务 owner。 */
internal object KiyoriImageGenerationChrome : ImageGenerationChrome {
    @Composable override fun Theme(intent: android.content.Intent?, content: @Composable () -> Unit) {
        val inheritedFrame = com.kiyori.design.theme.LocalToolAppearanceFrame.current
        if (inheritedFrame != null) {
            RenderGenerationFrame(frame = inheritedFrame, content = content)
            return
        }
        val context = LocalContext.current
        val activity = remember(context) { context.activity() }
        val coordinator = com.kiyori.design.theme.ToolAppearanceCoordinator.ProcessInstance
        val sourceIntent = intent ?: activity.intent
        val launchIdentity = remember(sourceIntent) { sourceIntent?.let(System::identityHashCode) }
        DisposableEffect(context.applicationContext) {
            coordinator.acquireBroadcastReceiver(context)
            onDispose { coordinator.releaseBroadcastReceiver() }
        }
        SideEffect {
            coordinator.acceptIntent(sourceIntent, launchIdentity = launchIdentity)
        }
        val admittedSnapshot by coordinator.snapshot.collectAsState()
        val effectiveSnapshot = admittedSnapshot
            ?: remember(sourceIntent) {
                com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot.fromIntent(sourceIntent)
                    ?: com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot()
            }
        val dark = effectiveSnapshot.toGlobalAppearanceConfig().resolveDarkTheme(isSystemInDarkTheme())
        val requestKey = remember(effectiveSnapshot, dark) {
            com.kiyori.design.theme.ToolAppearanceKey(
                snapshot = effectiveSnapshot,
                dark = dark,
                resourcesEpoch = 0L,
            )
        }
        LaunchedEffect(requestKey) {
            coordinator.request(requestKey)
        }
        val state by coordinator.state.collectAsState()
        val readyFrame = (state as? com.kiyori.design.theme.ToolAppearanceState.Ready)
            ?.frame
            ?.takeIf { it.key == requestKey }
        when {
            readyFrame != null -> {
                RenderGenerationFrame(frame = readyFrame, content = content)
            }
            coordinator.isPureMemoryKey(requestKey) -> {
                // 纯内存快速路径：同步计算，零组合磁盘 IO，避免首帧闪烁。
                SideEffect { coordinator.request(requestKey) }
                val fallbackResolved = remember(requestKey) {
                    val cfg = effectiveSnapshot.toGlobalAppearanceConfig()
                    val builtIn = cfg.activeThemePackId?.let(com.kiyori.design.theme.KiyoriThemePack::builtInById)
                    com.kiyori.design.theme.resolveKiyoriAppearance(cfg, dark, builtIn)
                }
                val fallbackFrame = remember(requestKey, fallbackResolved) {
                    com.kiyori.design.theme.ToolAppearanceFrame(
                        key = requestKey,
                        resolved = fallbackResolved,
                        typography = com.kiyori.design.theme.KiyoriTypography,
                    )
                }
                RenderGenerationFrame(frame = fallbackFrame, content = content)
            }
            state is com.kiyori.design.theme.ToolAppearanceState.Failed &&
                (state as com.kiyori.design.theme.ToolAppearanceState.Failed).key == requestKey -> {
                val failed = state as com.kiyori.design.theme.ToolAppearanceState.Failed
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = if (dark) Color(0xFF121212) else Color(0xFFF6F7FC),
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = failed.code,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (dark) Color.White else Color(0xFF1E232E),
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = { activity.finish() }) {
                                Text(generationText(com.abrah.nightmare.R.string.kiyori_gen_log_export_close))
                            }
                            Button(onClick = { coordinator.request(requestKey, revalidate = true) }) {
                                Text(generationText(com.abrah.nightmare.R.string.kiyori_gen_startup_retry))
                            }
                        }
                    }
                }
            }
            else -> {
                val previous = (state as? com.kiyori.design.theme.ToolAppearanceState.Loading)?.previous
                    ?: coordinator.currentReadyFrame()
                if (previous != null) {
                    Box(Modifier.fillMaxSize()) {
                        RenderGenerationFrame(frame = previous, content = content)
                        Surface(
                            modifier = Modifier.fillMaxSize().clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            ),
                            color = (if (dark) Color(0xFF121212) else Color(0xFFF6F7FC)).copy(alpha = 0.72f),
                        ) {}
                    }
                } else {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = if (dark) Color(0xFF121212) else Color(0xFFF6F7FC),
                    ) {}
                }
            }
        }
    }

    @Composable
    private fun RenderGenerationFrame(
        frame: com.kiyori.design.theme.ToolAppearanceFrame,
        content: @Composable () -> Unit,
    ) {
        val context = LocalContext.current
        val resolved = frame.resolved
        val config = resolved.config
        val snapshot = frame.key.snapshot
        val dark = frame.key.dark
        val typography = frame.typography
        val colors = resolved.colorScheme
        val navigation = LocalNavigationOverlay.current ?: remember { NavigationOverlay() }
        val systemReducedMotion = remember(context) { com.kiyori.design.theme.KiyoriMotion.isSystemReducedMotion(context) }
        val defaultHapticFeedback = androidx.compose.ui.platform.LocalHapticFeedback.current
        val effectiveHapticFeedback = if (config.hapticsEnabled) defaultHapticFeedback else NightmareNoOpHapticFeedback
        com.kiyori.design.theme.ProvideKiyoriReducedMotion(config.reduceMotion || systemReducedMotion) {
            com.kiyori.platform.window.KiyoriStatusBarAppearanceScope {
                com.kiyori.platform.window.KiyoriApplicationSystemBars(
                    dark,
                    colors.background,
                    snapshot.statusBarHidden,
                )
                CompositionLocalProvider(
                    LocalNavigationOverlay provides navigation,
                    com.kiyori.design.theme.LocalToolAppearanceFrame provides frame,
                    com.kiyori.design.theme.LocalKiyoriResolvedAppearance provides resolved,
                    androidx.compose.ui.platform.LocalHapticFeedback provides effectiveHapticFeedback,
                ) {
                    KiyoriTheme(
                        colorScheme = colors,
                        typography = typography,
                    ) {
                        val applyContent: @Composable () -> Unit = {
                            val tokens = rememberKiyoriUiTokens().colors
                            com.kiyori.design.theme.KiyoriSettingsTheme {
                                CompositionLocalProvider(
                                    com.abrah.nightmare.ui.LocalStudioColors provides
                                        com.abrah.nightmare.ui.StudioColors(
                                            colors.primary,
                                            colors.outline,
                                            tokens.success,
                                            tokens.warning,
                                        ),
                                    content = content,
                                )
                            }
                        }
                        if (resolved.shapes != com.kiyori.design.theme.KiyoriMaterialShapes) {
                            MaterialTheme(
                                colorScheme = colors,
                                typography = typography,
                                shapes = resolved.shapes,
                                content = applyContent,
                            )
                        } else {
                            applyContent()
                        }
                    }
                }
            }
        }
    }

    @Composable override fun Drawer(open: Boolean, onClose: () -> Unit, onModels: () -> Unit,
        onFlows: () -> Unit, onResults: () -> Unit, flowName: String, flowDirty: Boolean,
        modelCount: Int?, flowCount: Int?, resultCount: Int?, onSettings: () -> Unit,
        workflows: List<String>, onOpenWorkflow: (String) -> Unit,
        onRenameWorkflow: (String, String) -> Boolean, onDeleteWorkflow: (String) -> Boolean,
        onMoveWorkflow: (String, Int) -> Unit, workflowError: String?, onDismissWorkflowError: () -> Unit,
        validateWorkflowName: (String) -> String?, onHome: () -> Unit, currentView: MainView?) {
        val context = LocalContext.current
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        val navigation = checkNotNull(LocalNavigationOverlay.current)
        var workflowMenu by rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(open) { if (!open) workflowMenu = null }
        DisposableEffect(open, onClose, navigation) {
            if (open) navigation.dismiss = onClose
            onDispose { if (navigation.dismiss === onClose) navigation.dismiss = null }
        }
        LaunchedEffect(open) { if (open) focus.clearFocus(force = true) }
        fun go(action: () -> Unit) { onClose(); action() }
        val drawerTitle = generationText(NightmareR.string.kiyori_gen_title)
        val quickActionLabels = listOf(
            generationText(NightmareR.string.kiyori_gen_nav_models),
            generationText(NightmareR.string.kiyori_gen_nav_workflows),
            generationText(NightmareR.string.kiyori_gen_nav_results),
        )
        val currentWorkflowLabel = generationText(NightmareR.string.kiyori_gen_drawer_current_workflow)
        val unsavedLabel = generationText(NightmareR.string.kiyori_gen_drawer_unsaved)
        val dismissErrorLabel = generationText(NightmareR.string.kiyori_gen_drawer_dismiss_error)
        val savedWorkflowsLabel = generationText(NightmareR.string.kiyori_gen_drawer_saved_workflows)
        val closeHintLabel = generationText(NightmareR.string.kiyori_gen_drawer_close_hint)
        KiyoriModalSideDrawer(open, onClose) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(
                WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(end = 8.dp)) {
                LazyColumn(Modifier.weight(1f)) {
                    item {
                        Spacer(Modifier.height(KIYORI_DRAWER_HEADER_TOP_SPACING_DP.dp))
                        KiyoriDrawerTitle(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), drawerTitle)
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val icons = listOf(Icons.Outlined.ViewInAr, Icons.Outlined.AccountTree, Icons.Outlined.Collections)
                            val tones = listOf(KiyoriSemanticTone.BLUE, KiyoriSemanticTone.ORANGE, KiyoriSemanticTone.PINK)
                            val counts = listOf(modelCount, flowCount, resultCount)
                            val actions = listOf(onModels, onFlows, onResults)
                            icons.forEachIndexed { index, icon ->
                                val action = actions[index]
                                KiyoriDrawerQuickAction(icon, tones[index], toneIsAuthoritative = true, label = quickActionLabels[index],
                                    badgeText = counts[index]?.toString() ?: "…",
                                    selected = currentView == listOf(MainView.MODELS, MainView.FLOWS, MainView.RESULTS)[index], enabled = open,
                                    onClick = { go(action) }, modifier = Modifier.weight(1f))
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        KiyoriDrawerNavigationRow(Icons.Outlined.AutoAwesome, KiyoriSemanticTone.BLUE,
                            toneIsAuthoritative = true, label = drawerTitle, selected = currentView?.isCanvas == true,
                            enabled = open, onClick = { go(onHome) })
                        Spacer(Modifier.height(14.dp))
                        Section(currentWorkflowLabel)
                        Text(flowName, Modifier.padding(horizontal = 28.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodyMedium)
                        if (flowDirty) {
                            Surface(
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                                shape = KiyoriUiShapes.pill,
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Outlined.Edit, null, Modifier.size(14.dp))
                                    Text(unsavedLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                        if (workflowError != null && workflowMenu == null) {
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                                shape = KiyoriUiShapes.card,
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ) {
                                Column(
                                    modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Outlined.ErrorOutline, null, Modifier.padding(top = 2.dp).size(16.dp))
                                        Text(workflowError, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(
                                            onClick = onDismissWorkflowError,
                                            modifier = Modifier.heightIn(min = 48.dp),
                                            shape = KiyoriUiShapes.control,
                                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                                        ) { Text(dismissErrorLabel) }
                                    }
                                }
                            }
                        }
                    }
                    if (workflows.isNotEmpty()) {
                        item { Spacer(Modifier.height(14.dp)); Section(savedWorkflowsLabel) }
                        items(workflows, key = { it }) { name ->
                            KiyoriDrawerNavigationRow(Icons.Outlined.AccountTree, KiyoriSemanticTone.ORANGE,
                                toneIsAuthoritative = true, label = name, selected = name == flowName,
                                enabled = open, onClick = { go { onOpenWorkflow(name) } },
                                onLongClick = { onDismissWorkflowError(); workflowMenu = name })
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
                KiyoriDrawerFooter(open, closeHintLabel, onClose,
                    { context.activity().finish() }, { go(onSettings) })
            }
        }
        workflowMenu?.takeIf { open }?.let { name ->
            ImageGenerationWorkflowMenu(name, workflows, workflowError, { workflowMenu = null },
                { go { onOpenWorkflow(name) } }, { onRenameWorkflow(name, it) }, { onDeleteWorkflow(name) },
                { onMoveWorkflow(name, it) }, onDismissWorkflowError, validateWorkflowName)
        }
    }

    /** 生图模块直接复用宿主搜索样式，避免独立维护尺寸、焦点描边与输入法行为。 */
    @Composable override fun SearchField(value: String, onValueChange: (String) -> Unit,
        modifier: Modifier, placeholder: String) {
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        val clearSearchLabel = generationText(NightmareR.string.kiyori_gen_search_clear)
        KiyoriSearchField(value, onValueChange, modifier.semantics { contentDescription = placeholder },
            placeholder = placeholder,
            leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(com.kiyori.design.theme.KiyoriSearchGeometry.icon.dp)) },
            trailingIcon = if (value.isNotEmpty()) { {
                IconButton({ onValueChange("") }) { Icon(Icons.Outlined.Close, clearSearchLabel, Modifier.size(com.kiyori.design.theme.KiyoriSearchGeometry.icon.dp)) }
            } } else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
    }

    /** 首页画布与三个管理页共用导航槽、文字基线与动作槽；背景完全透明以无缝融入宿主画布（画布页纯净实底 / 管理页连续晨雾）。 */
    @Composable override fun TopBar(title: String, onMenu: () -> Unit, modifier: Modifier,
        actions: @Composable () -> Unit) {
        val openDrawerLabel = generationText(NightmareR.string.kiyori_gen_open_drawer)
        KiyoriCompactTopBar(
            title = title,
            modifier = modifier,
            windowInsets = WindowInsets(0, 0, 0, 0),
            navigationSlot = {
                KiyoriGlassIconButton(
                    icon = Icons.Outlined.Menu,
                    contentDescription = openDrawerLabel,
                    onClick = onMenu,
                    modifier = Modifier.onGloballyPositioned { coordinates ->
                        val p = coordinates.positionOnScreen()
                        com.abrah.nightmare.ui.ShellAnchors.menu = androidx.compose.ui.geometry.Rect(
                            p.x, p.y, p.x + coordinates.size.width, p.y + coordinates.size.height,
                        )
                    },
                )
            },
            actions = { actions() },
        )
    }

    @Composable override fun Preview(onDismiss: () -> Unit, content: @Composable () -> Unit) {
        Dialog(onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            KiyoriDialogOwnsScrim()
            val view = androidx.compose.ui.platform.LocalView.current
            val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            // 这是独立的媒体窗口，不能改下面工作台/管理页的系统栏。关闭窗口即恢复原页外观。
            SideEffect {
                if (window != null) {
                    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
                    window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
                    @Suppress("DEPRECATION")
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        window.isStatusBarContrastEnforced = false
                        window.isNavigationBarContrastEnforced = false
                    }
                    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = false
                        isAppearanceLightNavigationBars = false
                    }
                }
            }
            Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Black,
                contentColor = androidx.compose.ui.graphics.Color.White, content = content)
        }
    }

    /** 全屏窗口只隔离呈现、焦点和返回；底下画布及运行任务保持原来的组合身份。 */
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable override fun Page(title: String, onDismiss: () -> Unit, overlay: @Composable () -> Unit,
        fixedHeader: Boolean, headerAction: (@Composable () -> Unit)?, onMenu: (() -> Unit)?,
        content: @Composable ColumnScope.() -> Unit) {
        val navigation = checkNotNull(LocalNavigationOverlay.current)
        val page = remember { PageNavigation() }
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        val dispatcher = remember { androidx.activity.OnBackPressedDispatcher() }
        val backOwner = remember(dispatcher, lifecycleOwner) {
            object : androidx.activity.OnBackPressedDispatcherOwner {
                override val lifecycle = lifecycleOwner.lifecycle
                override val onBackPressedDispatcher = dispatcher
            }
        }
        // Dialog 有自己的返回窗口，必须先转交当前页内的模型分类/设置分类 BackHandler。
        // 否则同一个“返回”会跳过子页面，直接把整个管理页卸载。
        val back = {
            when {
                navigation.dismiss != null -> navigation.dismiss?.invoke()
                dispatcher.hasEnabledCallbacks() -> dispatcher.onBackPressed()
                page.back != null -> page.back?.invoke()
                else -> onDismiss()
            }
            Unit
        }
        val isLightSurface = MaterialTheme.colorScheme.background.luminance() > 0.5f
        Dialog(onDismissRequest = back,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            KiyoriDialogOwnsScrim()
            val view = androidx.compose.ui.platform.LocalView.current
            val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            SideEffect {
                if (window != null) {
                    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
                    @Suppress("DEPRECATION")
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        window.isStatusBarContrastEnforced = false
                        window.isNavigationBarContrastEnforced = false
                    }
                    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = isLightSurface
                        isAppearanceLightNavigationBars = isLightSurface
                    }
                }
            }
            Box(Modifier.fillMaxSize()) {
                val pageContent: @Composable (PaddingValues) -> Unit = { padding ->
                    CompositionLocalProvider(LocalPageNavigation provides page,
                        androidx.activity.compose.LocalOnBackPressedDispatcherOwner provides backOwner) {
                        Column(Modifier.fillMaxSize().padding(padding), content = content)
                    }
                }
                if (fixedHeader) {
                    // A 类沉浸晨雾管理页：全屏铺设连续晨雾背景并通过兄弟层供给真实液态玻璃采样，顶栏直接消费顶部安全区。
                    val mist = kiyoriMistBackdropColors()
                    val openDrawerLabel = generationText(NightmareR.string.kiyori_gen_open_drawer)
                    val shouldCaptureGlass = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
                    val pageBackdrop = if (shouldCaptureGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .then(
                                    if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop)
                                    else Modifier,
                                )
                                .background(MaterialTheme.colorScheme.background)
                                .kiyoriMistBackdrop(mist),
                        )
                        CompositionLocalProvider(com.kiyori.design.theme.LocalLiquidGlassBackdrop provides pageBackdrop) {
                            Scaffold(
                                Modifier.fillMaxSize().navigationBarsPadding().imePadding(),
                                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                                topBar = {
                                    if (onMenu != null) {
                                        KiyoriCompactTopBar(
                                            title = title,
                                            navigationSlot = {
                                                KiyoriGlassIconButton(
                                                    icon = Icons.Outlined.Menu,
                                                    contentDescription = openDrawerLabel,
                                                    onClick = onMenu,
                                                    modifier = Modifier.onGloballyPositioned { coordinates ->
                                                        val p = coordinates.positionOnScreen()
                                                        com.abrah.nightmare.ui.ShellAnchors.menu = androidx.compose.ui.geometry.Rect(
                                                            p.x, p.y, p.x + coordinates.size.width, p.y + coordinates.size.height,
                                                        )
                                                    },
                                                )
                                            },
                                            actions = headerAction?.let { action -> { action() } },
                                        )
                                    } else {
                                        KiyoriCompactTopBar(
                                            title = title,
                                            onBack = back,
                                            actions = headerAction?.let { action -> { action() } },
                                        )
                                    }
                                },
                                content = { padding ->
                                    Box(Modifier.fillMaxSize().windowInsetsPadding(
                                        WindowInsetsSides.Horizontal.let { WindowInsets.safeDrawing.only(it) })) { pageContent(padding) }
                                },
                            )
                        }
                    }
                } else KiyoriSettingsWorkspacePage(title = page.title ?: title, onBack = back,
                    headerAction = headerAction, content = pageContent)
                overlay()
            }
        }
    }

    @Composable override fun SettingsCategories(labels: List<String>, initialPage: Int, keys: List<String>,
        content: @Composable (Int) -> Unit) {
        require(keys.size == labels.size && keys.distinct().size == keys.size)
        // 可选的性能分类会随系统状态变化；保存稳定身份，避免下标错位或越界。
        var selected by rememberSaveable { mutableStateOf(keys.getOrNull(initialPage).takeIf { initialPage > 0 }) }
        val index = keys.indexOf(selected).takeIf { it >= 0 }
        val categoryState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        val closeCategory: () -> Unit = { selected = null }
        val page = LocalPageNavigation.current
        DisposableEffect(index, labels, page) {
            page?.title = index?.let(labels::get)
            page?.back = closeCategory.takeIf { index != null }
            onDispose { page?.title = null; page?.back = null }
        }
        LaunchedEffect(keys) { if (selected != null && index == null) selected = null }
        androidx.activity.compose.BackHandler(enabled = index != null, onBack = closeCategory)
        if (index == null) {
            val ctx = LocalContext.current
            val preferencesTitle = generationText(NightmareR.string.kiyori_gen_settings_preferences)
            val descriptions = listOf(
                generationText(NightmareR.string.kiyori_gen_settings_desc_appearance),
                generationText(NightmareR.string.kiyori_gen_settings_desc_prompts),
                generationText(NightmareR.string.kiyori_gen_settings_desc_models),
                generationText(NightmareR.string.kiyori_gen_settings_desc_performance),
                generationText(NightmareR.string.kiyori_gen_settings_desc_advanced),
            )
            val networkRoutingTitle = generationText(NightmareR.string.kiyori_gen_settings_network_routing)
            val proxyChainTitle = generationText(NightmareR.string.kiyori_gen_settings_proxy_chain)
            val proxyLoadingText = generationText(NightmareR.string.kiyori_gen_settings_proxy_loading)
            var rawProxySummary by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(ctx) {
                rawProxySummary = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.abrah.nightmare.embedded.NightmareProxyBridge.statusSummary(ctx)
                }
            }
            // 外部宿主代理状态文本来自主进程，显式标注来源，不冒充模块全量翻译。
            val proxyDisplayText = rawProxySummary?.let {
                generationText(NightmareR.string.kiyori_gen_settings_proxy_source, it)
            } ?: proxyLoadingText
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(preferencesTitle, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                KiyoriSettingsGroupCard {
                    val icons = listOf(Icons.Outlined.Palette, Icons.Outlined.Translate, Icons.Outlined.ViewInAr,
                        Icons.Outlined.Speed, Icons.Outlined.Tune)
                    labels.forEachIndexed { i, label ->
                        if (i > 0) {
                            KiyoriSettingsRowDivider(hasLeadingIcon = true)
                        }
                        val slot = when (keys[i]) {
                            "APPEARANCE" -> 0; "PROMPTS" -> 1; "MODELS" -> 2; "PERFORMANCE" -> 3; "ADVANCED" -> 4
                            else -> if (labels.size == 4 && i == 3) 4 else i.coerceAtMost(4)
                        }
                        KiyoriSettingsNavRow(
                            title = label,
                            subtitle = descriptions[slot],
                            icon = icons[slot],
                            tinted = true,
                            onClick = { selected = keys[i] },
                        )
                    }
                }
                Text(networkRoutingTitle, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                KiyoriSettingsGroupCard {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriSettingsIconBadge(Icons.Outlined.Language)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(proxyChainTitle, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(proxyDisplayText, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        } else Column(Modifier.fillMaxSize()) {
            if (page == null) TextButton(
                onClick = closeCategory,
                modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp),
                shape = KiyoriUiShapes.control,
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    generationText(NightmareR.string.kiyori_gen_settings_all_with_category, labels[index]),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Box(Modifier.weight(1f)) { categoryState.SaveableStateProvider(keys[index]) { content(index) } }
        }
    }

    @Composable override fun Device(caps: com.abrah.nightmare.DeviceProbe.Caps, load: ShellLoad?,
        onDismiss: () -> Unit, capabilities: @Composable () -> Unit) {
        val deviceTitle = generationText(NightmareR.string.kiyori_gen_device_info)
        val closeDeviceLabel = generationText(NightmareR.string.kiyori_gen_device_close)
        val samplingHint = generationText(NightmareR.string.kiyori_gen_device_sampling_hint)
        val currentModelLabel = generationText(NightmareR.string.kiyori_gen_device_current_model)
        val unselectedLabel = generationText(NightmareR.string.kiyori_gen_device_unselected)
        val unreadLabel = generationText(NightmareR.string.kiyori_gen_device_unread)
        val loadStateLabel = generationText(NightmareR.string.kiyori_gen_device_load_state)
        val loadStateValue = when (load?.state) {
            com.abrah.nightmare.ui.LoadState.IDLE -> generationText(NightmareR.string.kiyori_gen_device_load_idle)
            com.abrah.nightmare.ui.LoadState.LOADING -> generationText(NightmareR.string.kiyori_gen_device_load_loading)
            com.abrah.nightmare.ui.LoadState.LOADED -> generationText(NightmareR.string.kiyori_gen_device_load_loaded)
            com.abrah.nightmare.ui.LoadState.NONE -> generationText(NightmareR.string.kiyori_gen_device_load_none)
            null -> unreadLabel
        }
        val chipTempLabels = listOf(
            generationText(NightmareR.string.kiyori_gen_device_temp_cpu),
            generationText(NightmareR.string.kiyori_gen_device_temp_gpu),
            generationText(NightmareR.string.kiyori_gen_device_temp_npu),
        )
        val systemResourcesTitle = generationText(NightmareR.string.kiyori_gen_device_system_resources)
        val npuCompatTitle = generationText(NightmareR.string.kiyori_gen_device_npu_compat)
        KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(deviceTitle, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, closeDeviceLabel) }
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(samplingHint, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                KiyoriSettingsGroupCard {
                    Metric(currentModelLabel, load?.model?.ifBlank { unselectedLabel } ?: unreadLabel)
                    KiyoriSettingsRowDivider(hasLeadingIcon = false)
                    Metric(loadStateLabel, loadStateValue)
                    load?.chip?.let { values ->
                        chipTempLabels.zip(values).forEach { (label, value) ->
                            KiyoriSettingsRowDivider(hasLeadingIcon = false)
                            Metric(label, "$value °C")
                        }
                    }
                }
                Text(systemResourcesTitle, style = MaterialTheme.typography.titleSmall)
                DeviceMetrics()
                Text(npuCompatTitle, style = MaterialTheme.typography.titleSmall)
                KiyoriSettingsGroupCard {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        capabilities()
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    @Composable private fun Section(title: String) {
        Text(title, Modifier.padding(start = 28.dp, end = 20.dp, bottom = 6.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    @Composable override fun Sheet(onDismiss: () -> Unit, overlay: @Composable () -> Unit,
        onMenu: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
        val navigation = checkNotNull(LocalNavigationOverlay.current)
        val openNavLabel = generationText(NightmareR.string.kiyori_gen_open_nav)
        val closeSheetLabel = generationText(NightmareR.string.kiyori_gen_close_sheet)
        KiyoriModalBottomDrawer(onDismissRequest = onDismiss, overlay = overlay,
            confirmDismiss = {
                // Dialog 的 Back 先走窗口回调；不能先卸载面板才关掉其上的侧导航。
                val closeNavigation = navigation.dismiss
                if (closeNavigation != null) { closeNavigation(); false } else true
            }) { dismiss ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onMenu != null) IconButton(onClick = onMenu) { Icon(Icons.Outlined.Menu, openNavLabel) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, closeSheetLabel) }
            }
            Column(Modifier.fillMaxWidth().weight(1f), content = content)
        }
    }

    @Composable override fun AlertDialog(
        onDismissRequest: () -> Unit,
        confirmButton: @Composable () -> Unit,
        dismissButton: (@Composable () -> Unit)?,
        title: (@Composable () -> Unit)?,
        text: (@Composable () -> Unit)?,
    ) {
        KiyoriAlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
            title = title,
            text = text,
        )
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1.4f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DeviceMetrics() {
    val baseContext = LocalContext.current
    val config = LocalConfiguration.current
    val confirmedTags = NightmareLocales.rememberConfirmedTags()
    val localizedContext = remember(baseContext, config, confirmedTags) {
        NightmareContext.wrap(baseContext.applicationContext ?: baseContext)
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var metrics by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(localizedContext, lifecycle, confirmedTags) {
        observeDeviceMetrics(lifecycle,
            read = { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { readDeviceMetrics(localizedContext) } },
            publish = { metrics = it })
    }
    val statsLabel = generationText(NightmareR.string.kiyori_gen_device_stats)
    val readingLabel = generationText(NightmareR.string.kiyori_gen_device_reading)
    KiyoriSettingsGroupCard {
        if (metrics.isEmpty()) Metric(statsLabel, readingLabel)
        metrics.forEachIndexed { index, (label, value) ->
            if (index > 0) KiyoriSettingsRowDivider(hasLeadingIcon = false)
            Metric(label, value)
        }
    }
}

internal suspend fun observeDeviceMetrics(lifecycle: androidx.lifecycle.Lifecycle,
    read: suspend () -> List<Pair<String, String>>, publish: (List<Pair<String, String>>) -> Unit) {
    lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
        while (true) {
            publish(read())
            kotlinx.coroutines.delay(2_000)
        }
    }
}

/** 只读取公开系统接口；PSS 明确限定当前 UI 进程，不能冒充独立推理后端的总占用。 */
internal fun readDeviceMetrics(context: Context): List<Pair<String, String>> {
    val localized = NightmareContext.wrap(context)
    val unavailable = localized.getString(NightmareR.string.kiyori_gen_device_unavailable)
    fun str(@StringRes id: Int, vararg args: Any): String =
        if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
    fun bytes(value: Long) = android.text.format.Formatter.formatFileSize(localized, value)
    fun read(label: String, block: () -> String): Pair<String, String> = label to try { block() }
        catch (error: RuntimeException) {
            android.util.Log.w("ImageGenerationDevice", "Metric unavailable: $label (${error.javaClass.simpleName})")
            unavailable
        }
    val battery = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
    val lowMemorySuffix = str(NightmareR.string.kiyori_gen_device_metric_low_memory)
    val unknownPercent = str(NightmareR.string.kiyori_gen_device_battery_unknown)
    val pluggedText = str(NightmareR.string.kiyori_gen_device_battery_plugged)
    val unpluggedText = str(NightmareR.string.kiyori_gen_device_battery_unplugged)
    return listOf(
        str(NightmareR.string.kiyori_gen_device_metric_device) to "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
        str(NightmareR.string.kiyori_gen_device_metric_system) to "Android ${android.os.Build.VERSION.RELEASE} · API ${android.os.Build.VERSION.SDK_INT}",
        read(str(NightmareR.string.kiyori_gen_device_metric_memory)) {
            val info = android.app.ActivityManager.MemoryInfo()
            context.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(info)
            if (info.totalMem <= 0) unavailable else
                "${bytes(info.availMem)} / ${bytes(info.totalMem)}" + if (info.lowMemory) " · $lowMemorySuffix" else ""
        },
        read(str(NightmareR.string.kiyori_gen_device_metric_pss)) {
            android.os.Debug.getPss().takeIf { it > 0 }?.let { bytes(it * 1024L) } ?: unavailable
        },
        read(str(NightmareR.string.kiyori_gen_device_metric_java_heap)) {
            val runtime = Runtime.getRuntime()
            "${bytes(runtime.totalMemory() - runtime.freeMemory())} / ${bytes(runtime.maxMemory())}"
        },
        read(str(NightmareR.string.kiyori_gen_device_metric_native_heap)) { bytes(android.os.Debug.getNativeHeapAllocatedSize()) },
        read(str(NightmareR.string.kiyori_gen_device_metric_storage)) {
            val stats = android.os.StatFs(context.filesDir.absolutePath)
            if (stats.totalBytes <= 0) unavailable else "${bytes(stats.availableBytes)} / ${bytes(stats.totalBytes)}"
        },
        str(NightmareR.string.kiyori_gen_device_metric_battery) to (battery?.let {
            val level = it.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val scale = it.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
            val percent = if (level >= 0 && scale > 0) "${level * 100 / scale}%" else unknownPercent
            val plugged = it.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
            "$percent · ${if (plugged) pluggedText else unpluggedText}"
        } ?: unavailable),
        str(NightmareR.string.kiyori_gen_device_metric_battery_temp) to (battery?.takeIf { it.hasExtra(android.os.BatteryManager.EXTRA_TEMPERATURE) }
            ?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0)?.let { "${it / 10.0} °C" } ?: unavailable),
        str(NightmareR.string.kiyori_gen_device_metric_battery_voltage) to (battery?.getIntExtra(android.os.BatteryManager.EXTRA_VOLTAGE, -1)
            ?.takeIf { it > 0 }?.let { "$it mV" } ?: unavailable),
        read(str(NightmareR.string.kiyori_gen_device_metric_thermal)) {
            if (android.os.Build.VERSION.SDK_INT < 29) unavailable else when (context.getSystemService(android.os.PowerManager::class.java).currentThermalStatus) {
                0 -> str(NightmareR.string.kiyori_gen_device_thermal_none)
                1 -> str(NightmareR.string.kiyori_gen_device_thermal_light)
                2 -> str(NightmareR.string.kiyori_gen_device_thermal_moderate)
                3 -> str(NightmareR.string.kiyori_gen_device_thermal_severe)
                4 -> str(NightmareR.string.kiyori_gen_device_thermal_critical)
                5 -> str(NightmareR.string.kiyori_gen_device_thermal_emergency)
                6 -> str(NightmareR.string.kiyori_gen_device_thermal_shutdown)
                else -> unavailable
            }
        },
        read(str(NightmareR.string.kiyori_gen_device_metric_power_save)) {
            if (context.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode) {
                str(NightmareR.string.kiyori_gen_device_on)
            } else {
                str(NightmareR.string.kiyori_gen_device_off)
            }
        },
        str(NightmareR.string.kiyori_gen_device_metric_cores) to str(
            NightmareR.string.kiyori_gen_device_cores_count,
            Runtime.getRuntime().availableProcessors(),
        ),
        str(NightmareR.string.kiyori_gen_device_metric_uptime) to android.text.format.DateUtils.formatElapsedTime(android.os.SystemClock.elapsedRealtime() / 1000),
    )
}

private tailrec fun Context.activity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> error("Image generation UI requires an Activity")
}
