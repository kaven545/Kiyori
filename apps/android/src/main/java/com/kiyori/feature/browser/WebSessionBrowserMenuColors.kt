package com.kiyori.feature.browser

import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveKiyoriIconColors

/** 固定动作只声明功能身份；色值由全软件共享色板持有，菜单位置保持原契约。 */
internal enum class WebSessionBrowserMenuTone(
    val rowIndex: Int,
    val columnIndex: Int,
    val role: KiyoriIconRole,
) {
    ADD_BOOKMARK(0, 0, KiyoriIconRole.FAVORITE),
    BOOKMARKS(0, 1, KiyoriIconRole.BOOKMARK),
    HISTORY(0, 2, KiyoriIconRole.BROWSER),
    DOWNLOADS(0, 3, KiyoriIconRole.DOWNLOAD),
    PLUGINS(0, 4, KiyoriIconRole.EXTENSION),
    FLOATING_SNIFFER(1, 1, KiyoriIconRole.MEDIA_DISCOVERY),
    USER_AGENT(1, 0, KiyoriIconRole.ACCOUNT),
    NETWORK_LOG(1, 2, KiyoriIconRole.NETWORK),
    AI_DIALOGUE(-1, 0, KiyoriIconRole.AI),
    TOOLBOX(1, 4, KiyoriIconRole.TOOLS),
    DIAGNOSTICS(1, 3, KiyoriIconRole.DIAGNOSTICS),
    INCOGNITO(2, 0, KiyoriIconRole.SECURITY),
    READER_MODE(2, 1, KiyoriIconRole.READING),
    PAGE_SOURCE(2, 2, KiyoriIconRole.CODE),
    AD_MARKING(2, 3, KiyoriIconRole.DANGER),
    SITE_CONFIG(2, 4, KiyoriIconRole.SITE_SETTINGS),
    EXIT_BROWSER(3, 0, KiyoriIconRole.EXIT),
    COLLAPSE(3, 1, KiyoriIconRole.NEUTRAL),
    SETTINGS(3, 2, KiyoriIconRole.SETTINGS),
}

@Immutable
internal data class WebSessionBrowserMenuColors(
    val icon: Color,
    val container: Color,
    val content: Color = icon,
)

internal fun resolveWebSessionBrowserMenuColors(
    tone: WebSessionBrowserMenuTone,
    isDark: Boolean,
): WebSessionBrowserMenuColors =
    resolveKiyoriIconColors(tone.role, isDark).let { colors ->
        WebSessionBrowserMenuColors(colors.icon, colors.container, colors.content)
    }

@Composable
internal fun WebSessionBrowserMenuTone.resolveColors(): WebSessionBrowserMenuColors {
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    return resolveWebSessionBrowserMenuColors(this, isDark)
}

internal val WebSessionDetectedMediaBadgeTone = WebSessionBrowserMenuTone.FLOATING_SNIFFER

@Composable
internal fun WebSessionBrowserMenuIconBadge(
    imageVector: ImageVector,
    tone: WebSessionBrowserMenuTone,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    containerSize: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    shape: Shape = KiyoriUiShapes.control,
    enabled: Boolean = true,
    selected: Boolean = false,
) = WebSessionBrowserMenuIconBadge(
    imageVector, tone.role, contentDescription, modifier, containerSize, iconSize, shape, enabled, selected,
)

/** 非浏览器动作显式声明自己的功能，不借用浏览器菜单的位置充当颜色 ID。 */
@Composable
internal fun WebSessionBrowserMenuIconBadge(
    imageVector: ImageVector,
    role: KiyoriIconRole,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    containerSize: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    shape: Shape = KiyoriUiShapes.control,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    // 功能身份必须从入口贯穿详情；同时统一响应全局「功能图标样式」与「功能图标色彩策略」。
    val colors = resolveKiyoriIconColors(role, MaterialTheme.colorScheme)
    val badgeStyle = com.kiyori.ui.components.resolveIconBadgeStyle(
        colors = colors,
        enabled = enabled,
        isSafetyStatus = role == KiyoriIconRole.DANGER,
    )
    val effectiveBorder = if (selected) {
        BorderStroke(1.dp, badgeStyle.iconTint)
    } else {
        badgeStyle.border
    }
    Surface(
        modifier = modifier.size(containerSize),
        shape = shape,
        border = effectiveBorder,
        color = badgeStyle.containerColor,
        contentColor = badgeStyle.iconTint,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = imageVector,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
                tint = badgeStyle.iconTint,
            )
        }
    }
}

@Composable
internal fun WebSessionBrowserMenuIconBadge(
    painter: Painter,
    tone: WebSessionBrowserMenuTone,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    containerSize: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    shape: Shape = KiyoriUiShapes.control,
    enabled: Boolean = true,
) {
    val rawColors = resolveKiyoriIconColors(tone.role, MaterialTheme.colorScheme)
    val badgeStyle = com.kiyori.ui.components.resolveIconBadgeStyle(
        colors = rawColors,
        enabled = enabled,
        isSafetyStatus = tone.role == KiyoriIconRole.DANGER,
    )
    Surface(
        modifier = modifier.size(containerSize),
        shape = shape,
        border = badgeStyle.border,
        color = badgeStyle.containerColor,
        contentColor = badgeStyle.iconTint,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painter,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
                tint = badgeStyle.iconTint,
            )
        }
    }
}
