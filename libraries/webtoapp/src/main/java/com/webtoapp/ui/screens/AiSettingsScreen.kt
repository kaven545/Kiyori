package com.webtoapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.webtoapp.embedded.WebToAppDesign

/**
 * 复用 Kiyori 原生 AI 对话与唯一模型配置，不再在工具内重复录入第二套 API Key。
 */
@Composable
fun AiSettingsScreen(
    onBack: () -> Unit,
    startAddingModel: Boolean = false,
) {
    val context = LocalContext.current
    LaunchedEffect(startAddingModel) {
        WebToAppDesign.openAiChat(context = context)
        onBack()
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
}
