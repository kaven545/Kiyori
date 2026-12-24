package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun KiyoriSemanticTone.resolveColors(): KiyoriSemanticColors {
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    return resolveKiyoriSemanticColors(this, isDark)
}

@Composable
internal fun kiyoriWeatherSunColor(): Color {
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    return resolveKiyoriWeatherSunColor(isDark)
}

@Composable
internal fun kiyoriSemanticAccentColor(tone: KiyoriSemanticTone): Color = tone.resolveColors().icon
