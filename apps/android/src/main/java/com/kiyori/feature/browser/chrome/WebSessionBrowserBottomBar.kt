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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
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
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriBottomBarItem
import com.kiyori.ui.components.KiyoriBottomBarRow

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
) {
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = mistColors.chromeFallbackFill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 0.5dp 顶部发丝线，避免浅色网页与浏览器底栏在视觉上融成一片。
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(KiyoriSurfaceTokens.outlineWidth)
                        .background(mistColors.chromeHairline),
            )
            KiyoriBottomBarRow(
                windowInsets =
                    WindowInsets.navigationBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            ) {
                BrowserBottomBarAction(
                    iconResId = R.drawable.ic_kiyori_browser_bottom_back,
                    contentDescription = stringResource(R.string.web_session_back),
                    enabled = canNavigateBack,
                    onClick = onBack,
                )
                BrowserBottomBarAction(
                    iconResId = R.drawable.ic_kiyori_browser_bottom_forward,
                    contentDescription = stringResource(R.string.web_session_forward),
                    enabled = canGoForward,
                    onClick = onForward,
                )
                BrowserBottomBarAction(
                    iconResId = R.drawable.ic_kiyori_browser_bottom_home,
                    contentDescription = stringResource(R.string.kiyori_shell_browser_home),
                    onClick = onHome,
                )
                BrowserBottomBarTabAction(
                    count = tabCount,
                    contentDescription =
                        "${stringResource(R.string.web_session_windows)}，${tabCount.coerceAtLeast(0)}",
                    onClick = onTabs,
                )
                BrowserBottomBarAction(
                    iconResId = R.drawable.ic_kiyori_tool_toolbox,
                    contentDescription = stringResource(R.string.web_session_browser_menu_button),
                    onClick = onToolbox,
                )
            }
        }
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
            modifier = Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp),
        )
    }
}

/** 浏览器与文件管理器共用触摸区域、间距和禁用色，图标由各自领域提供。 */
@Composable
internal fun RowScope.BrowserBottomBarSlot(
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    KiyoriBottomBarItem(contentDescription, onClick, enabled = enabled) { modifier ->
        Box(modifier, contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun RowScope.BrowserBottomBarTabAction(
    count: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    KiyoriBottomBarItem(contentDescription, onClick) { modifier ->
        Box(modifier, contentAlignment = Alignment.Center) { WebSessionBrowserWindowCountIcon(count = count) }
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
