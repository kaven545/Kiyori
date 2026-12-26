package com.kiyori.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticColors
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveColors

/** 设置首页与内置工具共用的圆形图标徽章，响应全局 [com.kiyori.design.theme.KiyoriFeatureIconStyle]。 */
@Composable
internal fun KiyoriSettingsIconBadge(
    icon: ImageVector,
    tone: KiyoriSemanticTone? = null,
    colorsOverride: KiyoriSemanticColors? = null,
    isSafetyStatus: Boolean = false,
) {
    val colors = colorsOverride ?: tone?.resolveColors() ?: kiyoriIconColors(icon)
    val badgeStyle = resolveIconBadgeStyle(
        colors = colors,
        enabled = true,
        isSafetyStatus = isSafetyStatus,
    )
    Box(
        Modifier
            .size(32.dp)
            .background(badgeStyle.containerColor, CircleShape)
            .then(badgeStyle.border?.let { Modifier.border(it, CircleShape) } ?: Modifier),
        contentAlignment = Alignment.Center,
    ) {
        KiyoriFolderIcon(
            icon,
            contentDescription = null,
            tint = badgeStyle.iconTint,
            modifier = Modifier.size(18.dp),
        )
    }
}
