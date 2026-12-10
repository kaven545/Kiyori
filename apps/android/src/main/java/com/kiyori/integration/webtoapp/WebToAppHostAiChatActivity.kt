package com.kiyori.integration.webtoapp

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.app.ai.components.LocalKiyoriAiDrawerOpen
import com.kiyori.app.ai.components.LocalKiyoriAiHostSystemBackEnabled
import com.kiyori.app.ai.components.LocalKiyoriOpenAiDrawer
import com.kiyori.app.ai.navigation.LocalAppNavigationModel
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.app.shell.KiyoriModalAiDrawer
import com.kiyori.app.shell.selectKiyoriAiDrawerEntries
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.chat.screens.AIChatScreen
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import com.kiyori.feature.settings.screens.ModelConfigScreen
import com.kiyori.feature.widgets.ToolPkgDesktopWidgetHost
import com.kiyori.integration.ai.navigation.AppRouteCatalog
import com.kiyori.platform.lifecycle.MainApplicationInitialization
import com.kiyori.platform.util.NetworkUtils
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.LocalIsCurrentScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 供「网页打包」直接复用 Kiyori 原生 AI 对话（[AIChatScreen]）与模型配置的主进程非导出窗口。
 *
 * 复用唯一模型配置、对话历史、记忆与 `web_packager` AI 工具能力，关闭后直接回到网页打包原页面，
 * 不通过 singleTask 主入口清除工作台返回栈，避免在工具内重复录入第二套 API Key。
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

        val projectId = intent?.getLongExtra(EXTRA_PROJECT_ID, -1L)?.takeIf { it > 0L }
        val projectName = intent?.getStringExtra(EXTRA_PROJECT_NAME).orEmpty().trim()
        val projectType = intent?.getStringExtra(EXTRA_PROJECT_TYPE).orEmpty().trim()
        val projectUrl = intent?.getStringExtra(EXTRA_PROJECT_URL).orEmpty().trim()
        val startInModelConfig = intent?.getBooleanExtra(EXTRA_OPEN_MODEL_CONFIG, false) == true

        setContent {
            KiyoriTheme {
                var showModelConfig by rememberSaveable { mutableStateOf(startInModelConfig) }

                LaunchedEffect(showModelConfig) {
                    window.setSoftInputMode(
                        if (showModelConfig) {
                            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        } else {
                            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                        },
                    )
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
                        projectId = projectId,
                        projectName = projectName,
                        projectType = projectType,
                        projectUrl = projectUrl,
                        onBack = ::finish,
                        onOpenModelConfig = { showModelConfig = true },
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
    projectId: Long?,
    projectName: String,
    projectType: String,
    projectUrl: String,
    onBack: () -> Unit,
    onOpenModelConfig: () -> Unit,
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
    val currentChatTitle = remember(currentChatId, chatHistories) {
        if (currentChatId != null) chatHistories.find { it.id == currentChatId }?.title.orEmpty() else ""
    }

    var isAiDrawerOpen by rememberSaveable { mutableStateOf(false) }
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

    BackHandler(enabled = isAiDrawerOpen) { isAiDrawerOpen = false }

    var showContextBanner by rememberSaveable { mutableStateOf(true) }
    var topBarActions by remember { mutableStateOf<@Composable RowScope.() -> Unit>({}) }
    val reducedMotion = rememberKiyoriReducedMotion()
    val barBg = MaterialTheme.colorScheme.surface
    val barFg = MaterialTheme.colorScheme.onSurface

    fun applyPrompt(prompt: String) {
        chatViewModel.updateUserMessage(TextFieldValue(prompt, TextRange(prompt.length)))
    }

    val contextHeader = remember(projectName, projectType, projectId) {
        when {
            projectName.isNotBlank() && projectType.isNotBlank() -> "$projectName · $projectType"
            projectName.isNotBlank() -> projectName
            else -> "应用工坊协作（已接入 web_packager 后台打包工具）"
        }
    }

    CompositionLocalProvider(
        LocalAppNavigationModel provides navigationModel,
        LocalKiyoriAiDrawerOpen provides isAiDrawerOpen,
        LocalKiyoriOpenAiDrawer provides { isAiDrawerOpen = true },
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Column {
                    TopAppBar(
                        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = customChatTitle?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.kiyori_ai_settings_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = barFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                                )
                                if (currentChatTitle.isNotBlank()) {
                                    Text(
                                        text = " - $currentChatTitle",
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
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = stringResource(id = R.string.back),
                                    tint = barFg,
                                    modifier = Modifier.size(KiyoriSearchGeometry.icon.dp),
                                )
                            }
                        },
                        actions = {
                            KiyoriTopBarActions {
                                topBarActions()
                                IconButton(onClick = { isAiDrawerOpen = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Menu,
                                        contentDescription = stringResource(id = R.string.menu),
                                        tint = barFg,
                                        modifier = Modifier.size(KiyoriSearchGeometry.icon.dp),
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = barBg,
                            scrolledContainerColor = barBg,
                            titleContentColor = barFg,
                            navigationIconContentColor = barFg,
                            actionIconContentColor = barFg,
                        ),
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }

                AnimatedVisibility(
                    visible = showContextBanner,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Public,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = contextHeader,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { showContextBanner = false },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "收起上下文",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (projectUrl.isNotBlank()) {
                                Text(
                                    text = projectUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val quickPrompts = buildList {
                                    if (projectId != null) {
                                        add(
                                            "检查并打包此项目" to
                                                "请调用 web_packager 检查项目「$projectName」（project_id=$projectId）的配置并执行构建预检，确认无误后帮我打包成 APK 并导出。",
                                        )
                                        add(
                                            "优化项目配置" to
                                                "请调用 web_packager 读取项目「$projectName」（project_id=$projectId）的详细配置，给出体验和打包参数优化建议。",
                                        )
                                    } else {
                                        add(
                                            "查看已有项目" to
                                                "请调用 web_packager 列出我当前所有的应用工坊项目和最近构建记录。",
                                        )
                                        add(
                                            "生成网页并一键打包" to
                                                "请帮我设计并生成一个精美的单页离线 HTML 应用，然后直接调用 web_packager 的 pack_apk 一步打包成可安装的 Android APK：",
                                        )
                                        add(
                                            "将网址打包成应用" to
                                                "请调用 web_packager 的 pack_apk 帮我把下面这个网站打包成体验完善的独立 Android 应用：",
                                        )
                                    }
                                }
                                quickPrompts.forEach { (label, prompt) ->
                                    AssistChip(
                                        onClick = { applyPrompt(prompt) },
                                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Outlined.AutoAwesome,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        },
                                        shape = KiyoriUiShapes.control,
                                    )
                                }
                            }
                        }
                    }
                }

                Box(Modifier.weight(1f).fillMaxSize()) {
                    CompositionLocalProvider(
                        LocalIsCurrentScreen provides true,
                        LocalKiyoriAiHostSystemBackEnabled provides !isAiDrawerOpen,
                        LocalTopBarActions provides { actions -> topBarActions = actions },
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
                    if (entry.entryId != "main.ai_chat" && entry.routeId.isNotBlank()) {
                        onOpenHostRouteId(entry.routeId)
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
        }
    }
}
