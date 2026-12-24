package com.kiyori.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface

/** 只用于中性表面上的功能图标。按钮前景、状态、用户自选颜色由原调用方保留。 */
@Composable
internal fun kiyoriIconColors(
    imageVector: ImageVector,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    toneIsAuthoritative: Boolean = false,
) = resolveKiyoriIconColors(
    iconName = imageVector.name,
    tone = tone,
    isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme),
    toneIsAuthoritative = toneIsAuthoritative,
)

@Composable
internal fun kiyoriIconColor(imageVector: ImageVector): Color = kiyoriIconColors(imageVector).icon
