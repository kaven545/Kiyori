package com.kiyori.feature.toolbox.screens.speechtotext

import androidx.compose.runtime.Composable

/** 语音识别工具屏幕包装器 用于在路由系统中显示SpeechToTextScreen */
@Composable
fun SpeechToTextToolScreen(onSettings: () -> Unit, onBack: () -> Unit) {
    SpeechToTextScreen(onSettings = onSettings, onBack = onBack)
}
