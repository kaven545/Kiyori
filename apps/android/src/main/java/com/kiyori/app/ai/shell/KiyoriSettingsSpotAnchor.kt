package com.kiyori.app.ai.shell

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope as SharedKiyoriSpotFocusScope
import com.kiyori.ui.components.settings.kiyoriSpotAnchor as sharedKiyoriSpotAnchor

internal typealias KiyoriSpotHighlightMode = com.kiyori.ui.components.settings.KiyoriSpotHighlightMode
internal typealias KiyoriSpotHighlightSpec = com.kiyori.ui.components.settings.KiyoriSpotHighlightSpec
internal typealias KiyoriSpotFocusController = com.kiyori.ui.components.settings.KiyoriSpotFocusController

internal val LocalKiyoriSpotFocusController
    get() = com.kiyori.ui.components.settings.LocalKiyoriSpotFocusController

@Composable
internal fun KiyoriSpotFocusScope(
    targetAnchor: KiyoriSettingsAnchor?,
    content: @Composable () -> Unit,
) = SharedKiyoriSpotFocusScope(targetAnchor = targetAnchor, content = content)

internal fun Modifier.kiyoriSpotAnchor(
    anchor: KiyoriSettingsAnchor,
    cornerRadius: Dp = 14.dp,
    onRevealExpand: (() -> Unit)? = null,
): Modifier = sharedKiyoriSpotAnchor(
    anchor = anchor,
    cornerRadius = cornerRadius,
    onRevealExpand = onRevealExpand,
)
