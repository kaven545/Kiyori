package com.kiyori.integration.ai.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.feature.settings.screens.appearance.KiyoriAppearanceCenterPage
import com.kiyori.ui.components.settings.LocalKiyoriEmbeddedSettingsNavigation

@Composable
internal fun WebAppearanceEntry(
    onOpenGlobalFont: () -> Unit,
    onOpenLanguage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    KiyoriAppearanceCenterPage(
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        title = stringResource(R.string.kiyori_appearance_settings_title),
        onOpenGlobalFont = onOpenGlobalFont,
        onOpenLanguage = onOpenLanguage,
        onOpenChatAppearance = {},
        showChatAppearanceLink = false,
        modifier = modifier,
    )
}
