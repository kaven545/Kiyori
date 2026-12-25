package com.kiyori.feature.toolbox.screens.questionbank.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriAiDrawerOpen
import com.kiyori.app.ai.components.LocalKiyoriAiHostSystemBackEnabled
import com.kiyori.app.ai.components.LocalKiyoriOpenAiDrawer
import com.kiyori.app.ai.components.LocalSetScreenSoftInputMode
import com.kiyori.app.ai.components.LocalSetUseScreenImePadding
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.chat.screens.AIChatScreen
import com.kiyori.ui.components.KiyoriGlassIconButton
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.LocalIsCurrentScreen

/**
 * 题库内全屏「AI 助手」页：
 * - 无题库底栏，完整复用软件原生 [AIChatScreen]，共享唯一对话历史、模型配置、扩展与 `question_bank` 工具；
 * - 左上角采用与 AI 首页一致的左侧抽屉三横图标，点击直接唤起应用级 AI 抽屉；
 * - 由 [AIChatScreen] 与 [AppContent] 协作使用 `SOFT_INPUT_ADJUST_NOTHING` 局部处理输入法，
 *   避免输入法弹出时把顶栏或整页顶起；退出本页时自动复位窗口软键盘模式。
 */
@OptIn(ExperimentalMaterial3Api::class)
@RequiresApi(Build.VERSION_CODES.O)
@Composable
internal fun QuestionBankAiTab(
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
    val openAiDrawer = LocalKiyoriOpenAiDrawer.current
    val setScreenSoftInputMode = LocalSetScreenSoftInputMode.current
    val setUseScreenImePadding = LocalSetUseScreenImePadding.current

    val preferencesManager = remember(context) { UserPreferencesManager.getInstance(context) }
    val chatHistoryManager = remember(context) { ChatHistoryManager.getInstance(context) }
    val customChatTitle by preferencesManager.customChatTitle.collectAsState(initial = null)
    val currentChatId by chatHistoryManager.currentChatIdFlow.collectAsState(initial = null)
    val chatHistories by chatHistoryManager.chatHistoriesFlow.collectAsState(initial = emptyList())
    val currentChatTitle = remember(currentChatId, chatHistories) {
        if (currentChatId != null) chatHistories.find { it.id == currentChatId }?.title.orEmpty() else ""
    }

    var topBarActions by remember { mutableStateOf<@Composable RowScope.() -> Unit>({}) }

    // 离开全屏 AI 助手页时，恢复宿主路由默认软键盘策略，避免影响题库搜题与设置页表单避让。
    DisposableEffect(setScreenSoftInputMode, setUseScreenImePadding) {
        onDispose {
            setScreenSoftInputMode(null)
            setUseScreenImePadding(false)
        }
    }

    val mist = kiyoriMistBackdropColors()
    val appBarContentColor = MaterialTheme.colorScheme.onSurface

    CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides appBarContentColor) {
    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(mist)) {
        Column {
            TopAppBar(
                windowInsets = WindowInsets.statusBars,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = customChatTitle?.takeIf { it.isNotBlank() } ?: "AI 助手",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = appBarContentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                        )
                        if (currentChatTitle.isNotBlank()) {
                            Text(
                                text = " - $currentChatTitle",
                                style = MaterialTheme.typography.bodySmall,
                                color = appBarContentColor.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 180.dp),
                            )
                        }
                    }
                },
                navigationIcon = {
                    KiyoriGlassIconButton(
                        icon = Icons.Default.Menu,
                        contentDescription = stringResource(id = R.string.menu),
                        onClick = { openAiDrawer?.invoke() },
                    )
                },
                actions = {
                    KiyoriTopBarActions { topBarActions() }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    scrolledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                    titleContentColor = appBarContentColor,
                    navigationIconContentColor = appBarContentColor,
                    actionIconContentColor = appBarContentColor,
                ),
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = mist.cardHairline,
            )
        }

        val aiBackEnabled = LocalIsCurrentScreen.current && !LocalKiyoriAiDrawerOpen.current
        Box(Modifier.weight(1f).fillMaxSize()) {
            CompositionLocalProvider(
                LocalTopBarActions provides { actions -> topBarActions = actions },
                // 题库全屏 AI 助手页内，确保 AIChatScreen 内部弹层（历史记录/多选/划词等）可正常响应系统返回键
                LocalKiyoriAiHostSystemBackEnabled provides aiBackEnabled,
            ) {
                AIChatScreen(
                    padding = PaddingValues(0.dp),
                    viewModel = null,
                    isFloatingMode = false,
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
