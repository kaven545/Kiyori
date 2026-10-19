package com.kiyori.feature.settings.screens

import androidx.compose.runtime.Composable

/** 保持既有路由入口，内容由独立的 TTS 草稿编辑器负责。 */
@Composable
internal fun SpeechServicesSettingsScreen(onBackPressed: () -> Unit, onNavigateToTextToSpeech: () -> Unit = {}) {
    TtsSettingsScreen(onBackPressed, onNavigateToTextToSpeech)
}
