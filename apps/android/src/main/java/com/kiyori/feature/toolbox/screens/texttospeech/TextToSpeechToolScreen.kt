package com.kiyori.feature.toolbox.screens.texttospeech

import androidx.compose.runtime.Composable

@Composable
fun TextToSpeechToolScreen(onSettings: () -> Unit, onBack: () -> Unit) {
    TtsWorkbenchScreen(onSettings, onBack)
}
