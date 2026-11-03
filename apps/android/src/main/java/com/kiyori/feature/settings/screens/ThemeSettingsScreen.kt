package com.kiyori.feature.settings.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.feature.settings.screens.theme.ThemeSettingsContent

@Composable
fun ThemeSettingsScreen(onBackPressed: () -> Unit) {
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_theme_settings),
        onBack = onBackPressed,
    ) { paddingValues ->
        Box(
            modifier = Modifier.fillMaxSize().padding(paddingValues),
        ) {
            ThemeSettingsContent()
        }
    }
}
