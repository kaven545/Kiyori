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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.app.ai.components.LocalKiyoriAiHostSystemBackEnabled
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.chat.screens.AIChatScreen
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import com.kiyori.feature.settings.screens.ModelConfigScreen
import com.kiyori.feature.widgets.ToolPkgDesktopWidgetHost
import com.kiyori.platform.lifecycle.MainApplicationInitialization
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage

/**
 * 供「内置阅读」直接复用 Kiyori 原生 AI 对话（[AIChatScreen]）的主进程窗口。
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
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        enableEdgeToEdge()

        val bookName = intent?.getStringExtra(EXTRA_BOOK_NAME).orEmpty().trim()
        val bookAuthor = intent?.getStringExtra(EXTRA_BOOK_AUTHOR).orEmpty().trim()
        val chapterTitle = intent?.getStringExtra(EXTRA_CHAPTER_TITLE).orEmpty().trim()
        val selectedText = intent?.getStringExtra(EXTRA_SELECTED_TEXT).orEmpty().trim()
        val startInModelConfig = intent?.getBooleanExtra(EXTRA_OPEN_MODEL_CONFIG, false) == true

        setContent {
            KiyoriTheme {
                var showModelConfig by rememberSaveable { mutableStateOf(startInModelConfig) }
                if (showModelConfig) {
                    BackHandler {
                        if (startInModelConfig) finish() else showModelConfig = false
                    }
                    KiyoriSettingsWorkspacePage(
                        title = "模型配置",
                        onBack = { if (startInModelConfig) finish() else showModelConfig = false },
                    ) { padding ->
                        Box(Modifier.fillMaxSize().padding(padding)) {
                            ModelConfigScreen(
                                onBackPressed = {
                                    if (startInModelConfig) finish() else showModelConfig = false
                                },
                            )
                        }
                    }
                } else {
                    ReaderHostAiChatContent(
                        bookName = bookName,
                        bookAuthor = bookAuthor,
                        chapterTitle = chapterTitle,
                        selectedText = selectedText,
                        onBack = ::finish,
                        onOpenModelConfig = { showModelConfig = true },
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
    val barBg = MaterialTheme.colorScheme.surface
    val barFg = MaterialTheme.colorScheme.onSurface

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column {
            TopAppBar(
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = customChatTitle?.takeIf { it.isNotBlank() } ?: "AI 助手",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = barFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                        )
                        if (currentChatTitle.isNotBlank()) {
                            Text(
                                text = " · $currentChatTitle",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 160.dp),
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回阅读",
                            tint = barFg,
                        )
                    }
                },
                actions = {
                    KiyoriTopBarActions {
                        IconButton(onClick = onOpenModelConfig) {
                            Icon(Icons.Outlined.Tune, contentDescription = "模型配置", tint = barFg)
                        }
                        topBarActions()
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
                LocalKiyoriAiHostSystemBackEnabled provides true,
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
}
