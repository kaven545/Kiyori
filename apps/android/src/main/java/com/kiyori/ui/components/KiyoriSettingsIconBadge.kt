package com.kiyori.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes

/** 设置首页与内置工具共用的功能色图标，不读取业务偏好。 */
@Composable
internal fun KiyoriSettingsIconBadge(icon: ImageVector) {
    val colors = kiyoriIconColors(icon)
    Box(Modifier.size(34.dp).background(colors.container, KiyoriUiShapes.control),
        contentAlignment = Alignment.Center) {
        KiyoriFolderIcon(icon, contentDescription = null, tint = colors.icon, modifier = Modifier.size(17.dp))
    }
}
