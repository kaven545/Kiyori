package com.kiyori.feature.toolbox.screens.questionbank.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.feature.chat.screens.AIChatScreen

/**
 * 题库内「AI 助手」页：直接复用软件主界面的 [AIChatScreen]，共享唯一对话模型、历史、
 * 扩展与 `question_bank` 内置工具，不另建平行对话实现、不堆砌预设问题。
 */
@RequiresApi(Build.VERSION_CODES.O)
@Composable
internal fun QuestionBankAiTab(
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
    var topBarActions by remember { mutableStateOf<@Composable RowScope.() -> Unit>({}) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        QbTopBar(
            title = "AI 助手",
            onBack = onBack,
            actions = { topBarActions() },
        )
        Box(Modifier.weight(1f).fillMaxSize()) {
            CompositionLocalProvider(
                LocalTopBarActions provides { actions -> topBarActions = actions },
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
