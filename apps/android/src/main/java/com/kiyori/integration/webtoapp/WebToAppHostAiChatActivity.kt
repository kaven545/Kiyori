package com.kiyori.integration.webtoapp

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.app.ai.components.LocalKiyoriAiDrawerOpen
import com.kiyori.app.ai.components.LocalKiyoriAiHostSystemBackEnabled
import com.kiyori.app.ai.components.LocalKiyoriOpenAiDrawer
import com.kiyori.app.ai.components.LocalKiyoriOpenDownloadSettings
import com.kiyori.app.ai.components.LocalKiyoriOpenFileManager
import com.kiyori.app.ai.components.LocalKiyoriOpenSettingsHome
import com.kiyori.app.ai.components.LocalOpenKiyoriNetworkProxy
import com.kiyori.app.ai.components.LocalSetScreenSoftInputMode
import com.kiyori.app.ai.components.LocalSetUseScreenImePadding
import com.kiyori.app.ai.navigation.LocalAppNavigationModel
import com.kiyori.app.ai.navigation.LocalOpenBrowser
import com.kiyori.app.ai.navigation.LocalRouteBackGuardRegistry
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.app.shell.KiyoriModalAiDrawer
import com.kiyori.app.shell.selectKiyoriAiDrawerEntries
import com.kiyori.app.startup.KiyoriMainIntentContract
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.feature.chat.screens.AIChatScreen
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import com.kiyori.feature.settings.screens.ModelConfigScreen
import com.kiyori.feature.widgets.ToolPkgDesktopWidgetHost
import com.kiyori.integration.ai.navigation.AppRouteCatalog
import com.kiyori.platform.lifecycle.MainApplicationInitialization
import com.kiyori.platform.util.NetworkUtils
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriDrawerNetworkStatus
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.LocalKiyoriDrawerNetworkStatus
import com.kiyori.ui.components.RouteBackGuardRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 供「应用工坊」直接复用 Kiyori 原生 AI 对话（[AIChatScreen]）与模型配置的主进程非导出窗口。
 *
 * 与主壳 AI 对话页保持完全一致的顶栏与页面层级：
 * - 顶栏左上角固定为三横抽屉按钮，不叠加返回箭头或额外提示卡；
 * - 完整接通顶栏浏览器（[LocalOpenBrowser]）与文件浏览器（[LocalKiyoriOpenFileManager]）及终端、对话详情入口；
 * - 文件管理在本任务栈内以 [WebToAppHostFilesActivity] 打开，返回后准确回到本对话页；
 * - 系统返回按“模型配置 → AI 侧抽屉 → 对话内部面板 → 返回应用工坊上一页”逐级退栈。
 */
class WebToAppHostAiChatActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PROJECT_ID = "kiyori.webtoapp.project_id"
        const val EXTRA_PROJECT_NAME = "kiyori.webtoapp.project_name"
        const val EXTRA_PROJECT_TYPE = "kiyori.webtoapp.project_type"
        const val EXTRA_PROJECT_URL = "kiyori.webtoapp.project_url"
        const val EXTRA_OPEN_MODEL_CONFIG = "kiyori.webtoapp.open_model_config"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as? MainApplicationInitialization)?.initializeMainApplication()
        enableEdgeToEdge()

        val startInModelConfig = intent?.getBooleanExtra(EXTRA_OPEN_MODEL_CONFIG, false) == true

        setContent {
            KiyoriTheme {
                var showModelConfig by rememberSaveable { mutableStateOf(startInModelConfig) }
                var chatSoftInputMode by remember {
                    mutableStateOf<Int?>(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                }

                LaunchedEffect(showModelConfig, chatSoftInputMode) {
                    val targetMode = if (showModelConfig) {
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    } else {
                        chatSoftInputMode ?: WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                    }
                    window.setSoftInputMode(targetMode)
                }

                if (showModelConfig) {
                    val closeModelConfig = {
                        if (startInModelConfig) finish() else showModelConfig = false
                    }
                    BackHandler(onBack = closeModelConfig)
                    KiyoriSettingsTheme {
                        ModelConfigScreen(onBackPressed = closeModelConfig)
                    }
                } else {
                    WebToAppHostAiChatContent(
                        onBack = ::finish,
                        onOpenModelConfig = { showModelConfig = true },
                        onSoftInputModeChanged = { chatSoftInputMode = it },
                        onOpenBrowser = {
                            startActivity(
                                Intent(this, MainActivity::class.java)
                                    .setAction(KiyoriMainIntentContract.ACTION_OPEN_KIYORI_BROWSER),
                            )
                        },
                        onOpenFileManager = { initialPath ->
                            startActivity(
                                Intent(this, WebToAppHostFilesActivity::class.java).apply {
                                    if (!initialPath.isNullOrBlank()) {
                                        putExtra(WebToAppHostFilesActivity.EXTRA_INITIAL_PATH, initialPath)
                                    }
                                },
                            )
                        },
                        onOpenHostRouteId = { routeId ->
                            startActivity(
                                Intent(this, MainActivity::class.java).putExtra(
                                    ToolPkgDesktopWidgetHost.EXTRA_OPEN_ROUTE_ID,
                                    routeId,
                                ),
                            )
                        },
                        onOpenHostRoute = { screen ->
                            startActivity(
                                Intent(this, MainActivity::class.java).putExtra(
                                    ToolPkgDesktopWidgetHost.EXTRA_OPEN_ROUTE_ID,
                                    ScreenRouteRegistry.routeIdOf(screen),
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WebToAppHostAiChatContent(
    onBack: () -> Unit,
    onOpenModelConfig: () -> Unit,
    onSoftInputModeChanged: (Int?) -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenFileManager: (initialPath: String?) -> Unit,
    onOpenHostRouteId: (String) -> Unit,
    onOpenHostRoute: (Screen) -> Unit,
) {
    val context = LocalContext.current
    val chatViewModel: ChatViewModel = viewModel {
        ChatViewModel(
            context = context.applicationContext,
            savedStateHandle = createSavedStateHandle(),
        )
    }
    val preferencesManager = remember(context) { UserPreferencesManager.getInstance(context) }
    val chatHistoryManager = remember(context) { ChatHistoryManager.getInstance(context) }
    val customChatTitle by preferencesManager.customChatTitle.collectAsState(initial = null)
    val currentChatId by chatHistoryManager.currentChatIdFlow.collectAsState(initial = null)
    val chatHistories by chatHistoryManager.chatHistoriesFlow.collectAsState(initial = emptyList())
    val currentChat = remember(currentChatId, chatHistories) {
        if (currentChatId != null) chatHistories.find { it.id == currentChatId } else null
    }
    val currentChatTitle = currentChat?.title.orEmpty()
    val currentWorkspacePath = currentChat?.workspace?.trim()?.takeIf { it.isNotBlank() }
    val showWebView by chatViewModel.showWebView.collectAsState()
    val showAiComputer by chatViewModel.showAiComputer.collectAsState()
    val showConversationDetails by chatViewModel.showConversationDetails.collectAsState()
    val hasActiveChatPanel = showWebView || showAiComputer || showConversationDetails

    var isAiDrawerOpen by rememberSaveable { mutableStateOf(false) }
    val routeBackGuardRegistry = remember { RouteBackGuardRegistry() }
    val navigationModel by produceState(
        initialValue = remember(context) { AppRouteCatalog.buildStatic(context) },
        context,
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                AppRouteCatalog.build(
                    context = context,
                    packageManager = PackageManager.getInstance(context, AIToolHandler.getInstance(context)),
                )
            }.getOrElse { AppRouteCatalog.buildStatic(context) }
        }
    }
    val aiDrawerEntries = remember(navigationModel) {
        selectKiyoriAiDrawerEntries(navigationModel.navigationEntries)
    }
    var isNetworkAvailable by remember { mutableStateOf(false) }
    val defaultNotConnected = stringResource(R.string.not_connected)
    var networkType by remember { mutableStateOf(defaultNotConnected) }
    LaunchedEffect(isAiDrawerOpen, context.applicationContext) {
        if (isAiDrawerOpen) {
            val (available, type) = withContext(Dispatchers.IO) {
                NetworkUtils.isNetworkAvailable(context.applicationContext) to
                    NetworkUtils.getNetworkType(context.applicationContext)
            }
            isNetworkAvailable = available
            networkType = type
        }
    }

    // 内部面板激活时先退回对话主体；若无面板与抽屉则由系统返回直接回到应用工坊上一页。
    BackHandler(enabled = hasActiveChatPanel && !isAiDrawerOpen) {
        chatViewModel.closeActiveChatPanel()
    }

    var topBarActions by remember { mutableStateOf<@Composable RowScope.() -> Unit>({}) }
    var currentScreenSoftInputMode by remember {
        mutableStateOf<Int?>(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
    }
    var currentScreenUsesImePadding by remember { mutableStateOf(false) }
    val barBg = MaterialTheme.colorScheme.surface
    val barFg = MaterialTheme.colorScheme.onSurface

    val openCurrentFileManager = remember(currentWorkspacePath, onOpenFileManager) {
        { onOpenFileManager(currentWorkspacePath) }
    }

    CompositionLocalProvider(
        LocalAppNavigationModel provides navigationModel,
        LocalKiyoriDrawerNetworkStatus provides KiyoriDrawerNetworkStatus(isNetworkAvailable, networkType),
        LocalRouteBackGuardRegistry provides routeBackGuardRegistry,
        LocalOpenBrowser provides onOpenBrowser,
        LocalKiyoriOpenFileManager provides openCurrentFileManager,
        LocalKiyoriOpenSettingsHome provides { onOpenHostRoute(Screen.Settings) },
        LocalKiyoriOpenDownloadSettings provides { onOpenHostRoute(Screen.Settings) },
        LocalOpenKiyoriNetworkProxy provides { onOpenHostRoute(Screen.NetworkProxy) },
        LocalKiyoriAiDrawerOpen provides isAiDrawerOpen,
        LocalKiyoriOpenAiDrawer provides { isAiDrawerOpen = true },
    ) {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    Column {
                        TopAppBar(
                            windowInsets = WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                            ),
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = customChatTitle?.takeIf { it.isNotBlank() }
                                            ?: stringResource(R.string.kiyori_ai_settings_title),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = barFg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).semantics { heading() },
                                    )
                                    if (currentChatTitle.isNotBlank()) {
                                        Text(
                                            text = "- $currentChatTitle",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = barFg.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 180.dp),
                                        )
                                    }
                                }
                            },
                            navigationIcon = {
                                IconButton(onClick = { isAiDrawerOpen = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Menu,
                                        contentDescription = stringResource(id = R.string.menu),
                                        tint = barFg,
                                        modifier = Modifier.size(KiyoriSearchGeometry.icon.dp),
                                    )
                                }
                            },
                            actions = {
                                KiyoriTopBarActions { topBarActions() }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = barBg,
                                scrolledContainerColor = barBg,
                                titleContentColor = barFg,
                                navigationIconContentColor = barFg,
                                actionIconContentColor = barFg,
                            ),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                },
                containerColor = MaterialTheme.colorScheme.background,
            ) { innerPadding ->
                val applyOuterImePadding =
                    currentScreenSoftInputMode != WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING &&
                        currentScreenUsesImePadding
                Surface(
                    modifier = Modifier
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .navigationBarsPadding()
                        .then(if (applyOuterImePadding) Modifier.imePadding() else Modifier)
                        .fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    CompositionLocalProvider(
                        LocalIsCurrentScreen provides true,
                        LocalKiyoriAiHostSystemBackEnabled provides !isAiDrawerOpen,
                        LocalTopBarActions provides { actions -> topBarActions = actions },
                        LocalSetScreenSoftInputMode provides { mode ->
                            if (currentScreenSoftInputMode != mode) {
                                currentScreenSoftInputMode = mode
                                onSoftInputModeChanged(mode)
                            }
                        },
                        LocalSetUseScreenImePadding provides { enabled ->
                            if (currentScreenUsesImePadding != enabled) {
                                currentScreenUsesImePadding = enabled
                            }
                        },
                    ) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            AIChatScreen(
                                padding = PaddingValues(0.dp),
                                viewModel = chatViewModel,
                                isFloatingMode = false,
                                hasBackgroundImage = false,
                                onNavigateToSettings = { onOpenHostRoute(Screen.Settings) },
                                onNavigateToUserPreferences = { onOpenHostRoute(Screen.UserPreferencesSettings) },
                                onNavigateToModelConfig = onOpenModelConfig,
                                onNavigateToModelPrompts = { onOpenHostRoute(Screen.ModelPromptsSettings) },
                                onNavigateToPackageManager = { onOpenHostRoute(Screen.Packages) },
                            )
                        }
                    }
                }
            }

            KiyoriModalAiDrawer(
                isOpen = isAiDrawerOpen,
                selectedEntryId = "main.ai_chat",
                navigationEntries = aiDrawerEntries,
                isNetworkAvailable = isNetworkAvailable,
                networkType = networkType,
                onDismiss = { isAiDrawerOpen = false },
                onClose = {
                    isAiDrawerOpen = false
                    onBack()
                },
                onEntrySelected = { entry ->
                    isAiDrawerOpen = false
                    when (entry.entryId) {
                        "main.ai_chat" -> Unit
                        "toolbox.html_packager" -> onBack()
                        else -> if (entry.routeId.isNotBlank()) onOpenHostRouteId(entry.routeId)
                    }
                },
                onOpenDocument = {
                    isAiDrawerOpen = false
                    onOpenHostRoute(Screen.Toolbox)
                },
                onOpenMusic = {
                    isAiDrawerOpen = false
                    onOpenHostRoute(Screen.Toolbox)
                },
                modifier = Modifier.fillMaxSize().zIndex(40f),
            )

            // 最高优先级：侧边 AI 抽屉展开时，系统返回先收起抽屉。
            BackHandler(enabled = isAiDrawerOpen) {
                isAiDrawerOpen = false
            }
        }
    }
}
