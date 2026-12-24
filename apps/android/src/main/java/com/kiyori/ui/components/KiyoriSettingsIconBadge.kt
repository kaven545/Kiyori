package com.kiyori.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveColors

/** 设置首页与内置工具共用的圆形柔和色块图标，支持按组统一色相（对标 dsh-Go SettingsIcon）。 */
@Composable
internal fun KiyoriSettingsIconBadge(
    icon: ImageVector,
    tone: KiyoriSemanticTone? = null,
) {
    val colors = tone?.resolveColors()
    val container = colors?.container ?: kiyoriIconColors(icon).container
    val tint = colors?.icon ?: kiyoriIconColors(icon).icon
    Box(
        Modifier.size(34.dp).background(container, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        KiyoriFolderIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
    }
}
