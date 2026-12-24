package com.kiyori.feature.player

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveKiyoriSemanticColors

internal val PlayerPopupBackground = Color(0xEA141720)
internal val PlayerPopupBorder = Color(0x28FFFFFF)
internal val PlayerPopupText = Color(0xFFF7F8FC)
internal val PlayerPopupMutedText = Color(0xFFAEB5C5)

/** 视频覆盖层使用稳定的暗色磨砂对比；字体和触控继续遵循应用设置与公共规范。 */
@Composable
internal fun PlayerCompactTheme(overlay: Boolean = false, content: @Composable () -> Unit) {
    val colors = if (overlay) darkColorScheme(
        primary = resolveKiyoriSemanticColors(KiyoriSemanticTone.BLUE, true).icon,
        onPrimary = Color(0xFF10283D),
        primaryContainer = Color(0xFF163044), onPrimaryContainer = PlayerPopupText,
        secondary = resolveKiyoriSemanticColors(KiyoriSemanticTone.PURPLE, true).icon,
        secondaryContainer = Color(0xFF26364F), onSecondaryContainer = PlayerPopupText,
        tertiary = resolveKiyoriSemanticColors(KiyoriSemanticTone.GREEN, true).icon,
        background = PlayerPopupBackground, surface = PlayerPopupBackground,
        onSurface = PlayerPopupText, onBackground = PlayerPopupText,
        onSurfaceVariant = PlayerPopupMutedText,
        surfaceContainerLow = Color(0x1EFFFFFF), surfaceContainerHigh = Color(0x2AFFFFFF),
        outlineVariant = Color(0x2EFFFFFF),
    ) else MaterialTheme.colorScheme
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp, content = content)
    }
}
