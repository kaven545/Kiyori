package com.ai.assistance.operit.ui.features.player

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveKiyoriSemanticColors

internal val PlayerPopupBackground = Color(0xF21B1E27)
internal val PlayerPopupText = Color(0xFFF7F8FC)
internal val PlayerPopupMutedText = Color(0xFFAEB5C5)

/** 视频覆盖层使用稳定的暗色对比；设置页只共享密度，继续跟随应用主题。 */
@Composable
internal fun PlayerCompactTheme(overlay: Boolean = false, content: @Composable () -> Unit) {
    val typography = MaterialTheme.typography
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
        surfaceContainerLow = Color(0xFF232733), surfaceContainerHigh = Color(0xFF2B303D),
        outlineVariant = Color(0xFF3A4151),
    ) else MaterialTheme.colorScheme
    MaterialTheme(colorScheme = colors, typography = typography.copy(
        titleLarge = typography.titleLarge.copy(fontSize = 16.sp, lineHeight = 21.sp),
        titleMedium = typography.titleMedium.copy(fontSize = 14.sp, lineHeight = 19.sp),
        titleSmall = typography.titleSmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
        bodyLarge = typography.bodyLarge.copy(fontSize = 13.sp, lineHeight = 18.sp),
        bodyMedium = typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 17.sp),
        bodySmall = typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
        labelLarge = typography.labelLarge.copy(fontSize = 12.sp, lineHeight = 17.sp),
    )) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp, content = content)
    }
}
