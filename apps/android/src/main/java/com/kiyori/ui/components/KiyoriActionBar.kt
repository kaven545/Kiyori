package com.kiyori.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriBottomBarGeometry
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface

internal data class KiyoriBarAction(val label: String, val icon: ImageVector,
    val role: KiyoriIconRole, val enabled: Boolean, val onClick: () -> Unit)

/** 文件、作品与列表共用同一纯悬浮圆角胶囊底栏，功能身份不依赖浏览器菜单或其他页面类型。 */
@Composable
internal fun KiyoriActionBar(actions: List<KiyoriBarAction>) {
    val dark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    KiyoriFloatingCapsuleBottomBar {
        actions.forEach { action ->
            KiyoriFloatingCapsuleBottomBarItem(
                contentDescription = action.label,
                onClick = action.onClick,
                label = action.label,
                enabled = action.enabled,
                contentColor = MaterialTheme.colorScheme.onSurface,
                iconSize = KiyoriBottomBarGeometry.labeledBadge.dp,
            ) { modifier ->
                BoxWithConstraints(modifier) {
                    KiyoriSemanticIconBadge(
                        imageVector = action.icon,
                        tone = KiyoriSemanticTone.BLUE,
                        colorsOverride = resolveKiyoriIconColors(action.role, dark),
                        contentDescription = null,
                        shape = KiyoriUiShapes.control,
                        containerSize = maxWidth,
                        iconSize = maxWidth * KiyoriBottomBarGeometry.labeledBadgeIcon / KiyoriBottomBarGeometry.labeledBadge,
                    )
                }
            }
        }
    }
}
