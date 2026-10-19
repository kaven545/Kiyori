package com.kiyori.feature.toolbox.screens.speechtotext

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.kiyori.ui.components.CustomScaffold

/** 语音识别工具屏幕包装器 用于在路由系统中显示SpeechToTextScreen */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeechToTextToolScreen(onSettings: () -> Unit, onBack: () -> Unit) {
    CustomScaffold { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues)) {
            SpeechToTextScreen(onSettings = onSettings, onBack = onBack)
        }
    }
}
