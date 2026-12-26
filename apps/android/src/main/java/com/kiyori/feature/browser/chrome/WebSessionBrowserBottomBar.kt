package com.kiyori.feature.browser.chrome

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriBottomBarGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass
import com.kiyori.design.theme.resolveColors
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kiyori.ui.components.KIYORI_ACTION_BAR_ICON_SIZE_DP
import com.kiyori.ui.components.KiyoriActionBarSlot
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem

internal fun formatWebSessionWindowCount(count: Int): String =
    if (count > 99) "99+" else count.coerceAtLeast(0).toString()

internal fun resolveWebSessionWindowCountFontSizeSp(displayCount: String): Float =
    when {
        displayCount.length >= 3 -> 7.5f
        displayCount.length == 2 -> 9f
        else -> 10.5f
    }

@Composable
internal fun WebSessionBrowserBottomBar(
    canNavigateBack: Boolean,
    canGoForward: Boolean,
    tabCount: Int,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    onTabs: () -> Unit,
    onToolbox: () -> Unit,
    modifier: Modifier = Modifier,
    activeDownloadCount: Int = 0,
) {
    val mistColors = kiyoriMistBackdropColors()
    val menuBaseDescription = stringResource(R.string.web_session_browser_menu_button)
    val menuDescription =
        if (activeDownloadCount > 0) {
            "$menuBaseDescription，进行中下载 ${formatWebSessionWindowCount(activeDownloadCount)} 项"
        } else {
            menuBaseDescription
        }
    val shouldCapture = rememberShouldRenderRealtimeLiquidGlass()
    val barBackdrop = if (shouldCapture) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
    // 安全悬浮胶囊底栏：位于 WebView 下方的独立晨雾承载区内，既具备真实液态玻璃悬浮胶囊视觉，又不遮挡网页底部内容。
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.background)
                    .kiyoriMistBackdrop(mistColors, glow = false)
                    .then(if (barBackdrop != null) Modifier.layerBackdrop(barBackdrop) else Modifier),
            ) {
                // 0.5dp 顶部发丝线，清晰区分网页内容区域与安全悬浮底栏承载区。
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(KiyoriSurfaceTokens.outlineWidth)
                            .background(mistColors.chromeHairline),
                )
            }
            CompositionLocalProvider(LocalLiquidGlassBackdrop provides barBackdrop) {
                KiyoriFloatingCapsuleBottomBar(
                    windowInsets =
                        WindowInsets.navigationBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    topPadding = KiyoriBottomBarGeometry.floatingSafeTopPadding.dp,
                    bottomMargin = 8.dp,
                ) {
                    BrowserFloatingCapsuleAction(
                        iconResId = R.drawable.ic_kiyori_browser_bottom_back,
                        label = "后退",
                        contentDescription = stringResource(R.string.web_session_back),
                        enabled = canNavigateBack,
                        onClick = onBack,
                    )
                    BrowserFloatingCapsuleAction(
                        iconResId = R.drawable.ic_kiyori_browser_bottom_forward,
                        label = "前进",
                        contentDescription = stringResource(R.string.web_session_forward),
                        enabled = canGoForward,
                        onClick = onForward,
                    )
                    BrowserFloatingCapsuleAction(
                        iconResId = R.drawable.ic_kiyori_browser_bottom_home,
                        label = "首页",
                        contentDescription = stringResource(R.string.kiyori_shell_browser_home),
                        onClick = onHome,
                    )
                    BrowserBottomBarTabAction(
                        count = tabCount,
                        contentDescription =
                            "${stringResource(R.string.web_session_windows)}，${tabCount.coerceAtLeast(0)}",
                        onClick = onTabs,
                    )
                    BrowserBottomBarMenuAction(
                        contentDescription = menuDescription,
                        activeDownloadCount = activeDownloadCount,
                        onClick = onToolbox,
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.BrowserFloatingCapsuleAction(
    iconResId: Int,
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    KiyoriFloatingCapsuleBottomBarItem(
        contentDescription = contentDescription,
        label = label,
        enabled = enabled,
        onClick = onClick,
        iconSize = 20.dp,
    ) { iconModifier ->
        Icon(
            painter = painterResource(iconResId),
            contentDescription = null,
            modifier = iconModifier,
        )
    }
}

@Composable
internal fun RowScope.BrowserBottomBarAction(
    iconResId: Int,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    BrowserBottomBarSlot(contentDescription, onClick, enabled) {
        Icon(
            painter = painterResource(iconResId),
            contentDescription = null,
            modifier = Modifier.size(KIYORI_ACTION_BAR_ICON_SIZE_DP.dp),
        )
    }
}

/** 委托至中性共享底栏槽位 [KiyoriActionBarSlot]，统一触摸区域、间距、按压与禁用对比。 */
@Composable
internal fun RowScope.BrowserBottomBarSlot(
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    KiyoriActionBarSlot(
        contentDescription = contentDescription,
        enabled = enabled,
        onClick = onClick,
        iconSize = KIYORI_ACTION_BAR_ICON_SIZE_DP.dp,
    ) { iconModifier ->
        Box(iconModifier, contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun RowScope.BrowserBottomBarTabAction(
    count: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    KiyoriFloatingCapsuleBottomBarItem(
        contentDescription = contentDescription,
        label = "窗口",
        onClick = onClick,
        iconSize = 20.dp,
    ) { iconModifier ->
        Box(iconModifier, contentAlignment = Alignment.Center) {
            WebSessionBrowserWindowCountIcon(count = count)
        }
    }
}

@Composable
private fun RowScope.BrowserBottomBarMenuAction(
    contentDescription: String,
    activeDownloadCount: Int,
    onClick: () -> Unit,
) {
    val downloadTone = KiyoriSemanticTone.GREEN.resolveColors()
    val currentDensity = LocalDensity.current
    val clampedDensity = remember(currentDensity) {
        Density(
            density = currentDensity.density,
            fontScale = currentDensity.fontScale.coerceIn(0.85f, 1.05f),
        )
    }
    KiyoriFloatingCapsuleBottomBarItem(
        contentDescription = contentDescription,
        label = "菜单",
        onClick = onClick,
        iconSize = 22.dp,
    ) { iconModifier ->
        Box(iconModifier, contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(R.drawable.ic_kiyori_tool_toolbox),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            if (activeDownloadCount > 0) {
                val badgeText = formatWebSessionWindowCount(activeDownloadCount)
                CompositionLocalProvider(LocalDensity provides clampedDensity) {
                    Surface(
                        shape = CircleShape,
                        color = downloadTone.icon,
                        contentColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-2).dp),
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.sp,
                                lineHeight = 9.sp,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun WebSessionBrowserWindowCountIcon(
    count: Int,
    modifier: Modifier = Modifier,
) {
    val displayCount = formatWebSessionWindowCount(count)
    val fontSizeSp = resolveWebSessionWindowCountFontSizeSp(displayCount)
    val contentColor = LocalContentColor.current
    val currentDensity = LocalDensity.current
    // 窗口数属于固定 21dp 线框图标符号，钳制局部 fontScale 防止 99+ 或大字号在框内裁切；
    // 无障碍读屏数值仍由外层按钮 contentDescription 完整播报。
    val clampedDensity = remember(currentDensity) {
        Density(
            density = currentDensity.density,
            fontScale = currentDensity.fontScale.coerceIn(0.85f, 1.10f),
        )
    }
    val countShape = RoundedCornerShape(4.dp)
    Box(
        modifier =
            modifier
                .size(21.dp)
                .clip(countShape)
                .border(1.75.dp, contentColor, countShape),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalDensity provides clampedDensity) {
            Text(
                text = displayCount,
                style = MaterialTheme.typography.labelSmall.copy(
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp + 3.5f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}
