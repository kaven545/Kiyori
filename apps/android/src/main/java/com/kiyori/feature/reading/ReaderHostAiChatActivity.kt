package com.kiyori.feature.reading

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
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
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
 * 供「内置阅读」直接复用 Kiyori 原生 AI 对话（[AIChatScreen]）与模型配置（[ModelConfigScreen]）的主进程窗口。
 *
 * 复用唯一对话历史、模型配置、提示词、扩展与记忆所有者；关闭后直接回到原阅读页面与进度，
 * 不触发 singleTask 主入口清除阅读返回栈。
 */
class ReaderHostAiChatActivity : ComponentActivity() {
    companion object {
        const val EXTRA_BOOK_NAME = "book_name"
        const val EXTRA_BOOK_AUTHOR = "book_author"
        const val EXTRA_CHAPTER_TITLE = "chapter_title"
        const val EXTRA_CHAPTER_INDEX = "chapter_index"
        const val EXTRA_SELECTED_TEXT = "selected_text"
        const val EXTRA_OPEN_MODEL_CONFIG = "open_model_config"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as? MainApplicationInitialization)?.initializeMainApplication()
        enableEdgeToEdge()

        val bookName = intent?.getStringExtra(EXTRA_BOOK_NAME).orEmpty().trim()
        val bookAuthor = intent?.getStringExtra(EXTRA_BOOK_AUTHOR).orEmpty().trim()
        val chapterTitle = intent?.getStringExtra(EXTRA_CHAPTER_TITLE).orEmpty().trim()
        val selectedText = intent?.getStringExtra(EXTRA_SELECTED_TEXT).orEmpty().trim()
        val startInModelConfig = intent?.getBooleanExtra(EXTRA_OPEN_MODEL_CONFIG, false) == true

        setContent {
            KiyoriTheme {
                var showModelConfig by rememberSaveable { mutableStateOf(startInModelConfig) }

                // AI 对话由 AIChatScreen 自行处理 IME 高度（ADJUST_NOTHING），
                // 模型配置表单页则需要系统调整软键盘避让（ADJUST_RESIZE）。
                LaunchedEffect(showModelConfig) {
                    window.setSoftInputMode(
                        if (showModelConfig) {
                            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        } else {
                            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                        }
                    )
                }

                if (showModelConfig) {
                    val closeModelConfig = {
                        if (startInModelConfig) finish() else showModelConfig = false
                    }
                    BackHandler(onBack = closeModelConfig)
                    // ModelConfigScreen 自身已经持有唯一的 KiyoriSettingsWorkspacePage 顶栏（模型与API），
                    // 这里直接承载它，避免出现双层顶栏。
                    // 独立窗口没有主设置路由的主题 Provider；在宿主边界投影当前根主题，
                    // 否则模型页首次读取设置颜色就会崩溃。
                    KiyoriSettingsTheme {
                        ModelConfigScreen(
                            onBackPressed = closeModelConfig,
                        )
                    }
                } else {
                    ReaderHostAiChatContent(
                        bookName = bookName,
                        bookAuthor = bookAuthor,
                        chapterTitle = chapterTitle,
                        selectedText = selectedText,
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
private fun ReaderHostAiChatContent(
    bookName: String,
    bookAuthor: String,
    chapterTitle: String,
    selectedText: String,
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

    // 抽屉打开时先收起抽屉；未打开时交由 AIChatScreen 内部返回逻辑处理，无内部弹层时系统返回直接退出回原阅读设置页。
    BackHandler(enabled = isAiDrawerOpen) {
        isAiDrawerOpen = false
    }

    val hasReadingContext = bookName.isNotBlank() || chapterTitle.isNotBlank() || selectedText.isNotBlank()
    var showContextBanner by rememberSaveable { mutableStateOf(hasReadingContext) }
    var prefilledSelected by rememberSaveable { mutableStateOf(false) }

    fun buildContextHeader(): String = buildString {
        if (bookName.isNotBlank()) {
            append("《").append(bookName).append("》")
            if (bookAuthor.isNotBlank()) append("（").append(bookAuthor).append("）")
        }
        if (chapterTitle.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(chapterTitle)
        }
    }

    fun applyPromptToInput(prompt: String) {
        chatViewModel.updateUserMessage(TextFieldValue(prompt, TextRange(prompt.length)))
    }

    LaunchedEffect(selectedText, prefilledSelected) {
        if (selectedText.isNotBlank() && !prefilledSelected) {
            prefilledSelected = true
            val header = buildContextHeader()
            val prompt = buildString {
                if (header.isNotBlank()) append("我正在阅读 ").append(header).append("，请帮我解析下面这段内容：\n\n")
                append("「").append(selectedText.take(1500)).append("」\n")
            }
            applyPromptToInput(prompt)
        }
    }

    var topBarActions by remember { mutableStateOf<@Composable RowScope.() -> Unit>({}) }
    val reducedMotion = rememberKiyoriReducedMotion()
    val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
    val barBg = mist.chromeFill
    val barFg = MaterialTheme.colorScheme.onSurface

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
                    HorizontalDivider(thickness = com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
                }

                AnimatedVisibility(
                    visible = showContextBanner && hasReadingContext,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    val header = buildContextHeader()
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        shape = KiyoriUiShapes.card,
                        color = mist.cardFill,
                        border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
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
                                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = header.ifBlank { "阅读选段上下文" },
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
                            if (selectedText.isNotBlank()) {
                                Text(
                                    text = "「${selectedText.replace('\n', ' ').take(120)}」",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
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
                                    if (selectedText.isNotBlank()) {
                                        add("解析这段话" to "我正在阅读 $header，请深入解析这段文字的含义、伏笔与写作手法：\n\n「${selectedText.take(1500)}」")
                                        add("白话解释" to "请用通俗易懂的语言解释下面这段内容（出自 $header）：\n\n「${selectedText.take(1500)}」")
                                    } else {
                                        add("填入本书背景" to "我正在阅读 $header，想和你讨论一下相关剧情与设定：")
                                        add("人物与设定梳理" to "我正在阅读 $header，请帮我梳理目前可能涉及的关键人物关系与背景设定。")
                                        add("延伸思考" to "关于我正在阅读的 $header，有哪些值得关注的文学细节或历史背景？")
                                    }
                                }
                                quickPrompts.forEach { (label, prompt) ->
                                    AssistChip(
                                        onClick = { applyPromptToInput(prompt) },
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
