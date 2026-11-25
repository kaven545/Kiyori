package com.kiyori.app.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.createCustomTypography
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.platform.window.KiyoriApplicationSystemBars
import com.kiyori.platform.window.KiyoriStatusBarAppearanceScope

/**
 * Kiyori 应用根主题宿主。
 *
 * 这里集中读取全局主题与字体偏好，纯 Material 组合和 Android system-bar 副作用分别委派给
 * design 与 platform owner，避免再次形成并行状态源。
 *
 * 玻璃采样源（`layerBackdrop` / `liquefiable`）不能挂在包裹整棵应用的根节点上：若任意后代使用
 * 同一采样源，RenderNode 在离屏录制阶段会引用自身，导致 HWUI RenderThread 递归栈溢出崩溃，
 * 且会让未开启玻璃效果的页面每帧额外录制整屏图层。采样源必须仅在消费页面以严格兄弟层提供。
 */
@Composable
fun KiyoriTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferencesManager = remember(context) { UserPreferencesManager.getInstance(context) }
    val useSystemTheme by preferencesManager.useSystemTheme.collectAsState(initial = false)
    val themeMode by
        preferencesManager.themeMode.collectAsState(
            initial = UserPreferencesManager.THEME_MODE_LIGHT,
        )
    val statusBarHidden by preferencesManager.statusBarHidden.collectAsState(initial = false)

    val useCustomFont by preferencesManager.useCustomFont.collectAsState(initial = false)
    val fontType by
        preferencesManager.fontType.collectAsState(
            initial = UserPreferencesManager.FONT_TYPE_SYSTEM,
        )
    val systemFontName by
        preferencesManager.systemFontName.collectAsState(
            initial = UserPreferencesManager.SYSTEM_FONT_DEFAULT,
        )
    val customFontPath by preferencesManager.customFontPath.collectAsState(initial = null)
    val fontScale by preferencesManager.fontScale.collectAsState(initial = 1.0f)
    val customTypography =
        remember(useCustomFont, fontType, systemFontName, customFontPath, fontScale) {
            createCustomTypography(
                context = context,
                useCustomFont = useCustomFont,
                fontType = fontType,
                systemFontName = systemFontName,
                customFontPath = customFontPath,
                fontScale = fontScale,
            )
        }

    val systemDarkTheme = isSystemInDarkTheme()
    val darkTheme =
        if (useSystemTheme) {
            systemDarkTheme
        } else {
            themeMode == UserPreferencesManager.THEME_MODE_DARK
        }
    val colorScheme = resolveKiyoriColorScheme(darkTheme)
    androidx.compose.runtime.SideEffect {
        com.kiyori.integration.imagegeneration.KiyoriImageGenerationAppearance.update(
            useSystemTheme, darkTheme, useCustomFont, fontType, systemFontName,
            customFontPath, fontScale, statusBarHidden)
    }

    KiyoriStatusBarAppearanceScope {
        KiyoriApplicationSystemBars(
            darkTheme = darkTheme,
            navigationBarColor = colorScheme.background,
            statusBarHidden = statusBarHidden,
        )
        com.kiyori.design.theme.KiyoriTheme(
            colorScheme = colorScheme,
            typography = customTypography,
            content = content,
        )
    }
}
