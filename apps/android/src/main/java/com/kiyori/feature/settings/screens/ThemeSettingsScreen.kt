package com.kiyori.feature.settings.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.feature.settings.screens.theme.ThemeSettingsContent
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage

@Composable
fun ThemeSettingsScreen(onBackPressed: () -> Unit) = ThemeSettingsScreen(onBackPressed, "BASIC")

@Composable
fun ThemeSettingsScreen(onBackPressed: () -> Unit, initialSection: String) {
    val feedback = rememberKiyoriSnackbarFeedback()
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_theme_settings),
        onBack = onBackPressed,
        snackbarHostState = feedback.hostState,
    ) { paddingValues ->
        Box(
            modifier = Modifier.fillMaxSize().padding(paddingValues),
        ) {
            ThemeSettingsContent(initialSection = initialSection, onFeedback = feedback::show)
        }
    }
}
