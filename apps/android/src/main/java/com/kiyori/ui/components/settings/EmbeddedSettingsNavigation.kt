package com.kiyori.ui.components.settings

import androidx.compose.runtime.compositionLocalOf

internal data class KiyoriEmbeddedSettingsNavigation(
    val icon: KiyoriSettingsNavigationIcon,
    val onClick: () -> Unit,
)

internal val LocalKiyoriEmbeddedSettingsNavigation =
    compositionLocalOf<KiyoriEmbeddedSettingsNavigation> {
        error("Kiyori embedded settings navigation is not available")
    }

internal val LocalOpenKiyoriNetworkProxy = compositionLocalOf<() -> Unit> { {} }
internal val LocalOpenKiyoriSystemPermissions = compositionLocalOf<() -> Unit> { {} }
internal val LocalOpenKiyoriGlobalSettingsSearch = compositionLocalOf<(String) -> Unit> { {} }
