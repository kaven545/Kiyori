package com.ai.assistance.operit.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.kiyoriIconRole
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.design.theme.resolveColors

/** 只用于中性表面上的功能图标。按钮前景、状态、用户自选颜色由原调用方保留。 */
@Composable
internal fun kiyoriIconColors(
    imageVector: ImageVector,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
) = kiyoriIconRole(imageVector.name).let { role ->
    if (role != null) {
        resolveKiyoriIconColors(role, MaterialTheme.colorScheme.background.luminance() < 0.5f)
    } else tone.resolveColors()
}

@Composable
internal fun kiyoriIconColor(imageVector: ImageVector): Color = kiyoriIconColors(imageVector).icon
