package com.kiyori.integration.operit.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.design.theme.resolveKiyoriSettingsColors
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.resolveKiyoriIconColors

@Immutable
internal data class KiyoriOnboardingColors(
    val background: Color,
    val surface: Color,
    val info: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryWeak: Color,
    val success: Color,
    val warning: Color,
    val tones: List<KiyoriOnboardingToneColors>,
)

@Immutable
internal data class KiyoriOnboardingToneColors(
    val foreground: Color,
    val background: Color,
)

internal object KiyoriOnboardingMetrics {
    const val PagePadding = 20
    const val TopBarHeight = 48
    const val ProgressHeight = 4
    const val ProgressGap = 6
    const val MapHeight = 104
    const val MapRadius = 18
    const val CardRadius = 16
    const val CardMinHeight = 122
    const val CardPadding = 12
    const val GridGap = 10
    const val IconBox = 36
    const val IconSize = 20
    const val PrimaryButtonHeight = 50
    const val PrimaryButtonRadius = 15
    const val SecondaryButtonHeight = 38
    const val BottomScrimHeight = 18
}

// 重看引导必须遵循应用手动主题，不能重新读取系统明暗覆盖宿主选择。
@Composable
internal fun currentKiyoriOnboardingColors(): KiyoriOnboardingColors =
    resolveKiyoriOnboardingColors(MaterialTheme.colorScheme.background.luminance() < 0.5f)

internal fun resolveKiyoriOnboardingColors(isDark: Boolean): KiyoriOnboardingColors {
    val scheme = resolveKiyoriColorScheme(isDark)
    val settings = resolveKiyoriSettingsColors(isDark)
    fun tone(role: KiyoriIconRole) = resolveKiyoriIconColors(role, isDark).let {
        KiyoriOnboardingToneColors(it.content, it.container)
    }
    return KiyoriOnboardingColors(
        background = settings.pageBackground,
        surface = settings.cardBackground,
        info = scheme.primaryContainer,
        onSurface = settings.primaryText,
        onSurfaceVariant = settings.secondaryText,
        outline = settings.divider,
        primary = scheme.primary,
        onPrimary = scheme.onPrimary,
        primaryWeak = scheme.primaryContainer,
        success = tone(KiyoriIconRole.SUCCESS).foreground,
        warning = tone(KiyoriIconRole.WARNING).foreground,
        tones = listOf(KiyoriIconRole.BROWSER, KiyoriIconRole.AI,
            KiyoriIconRole.SUCCESS, KiyoriIconRole.WARNING).map(::tone),
    )
}

@Composable
internal fun KiyoriOnboardingTheme(content: @Composable () -> Unit) {
    val colors = currentKiyoriOnboardingColors()
    MaterialTheme(
        colorScheme =
            MaterialTheme.colorScheme.copy(
                primary = colors.primary,
                onPrimary = colors.onPrimary,
                primaryContainer = colors.primaryWeak,
                onPrimaryContainer = colors.primary,
                background = colors.background,
                onBackground = colors.onSurface,
                surface = colors.surface,
                onSurface = colors.onSurface,
                surfaceVariant = colors.outline,
                onSurfaceVariant = colors.onSurfaceVariant,
                outline = colors.outline,
                outlineVariant = colors.outline,
                surfaceContainerLowest = colors.surface,
                surfaceContainerLow = colors.surface,
                surfaceContainer = colors.surface,
                surfaceContainerHigh = colors.info,
                surfaceContainerHighest = colors.outline,
            ),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}
