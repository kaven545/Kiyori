package io.legado.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import com.materialkolor.PaletteStyle
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.domain.model.settings.customColors
import io.legado.app.embedded.LocalReaderDesign
import io.legado.app.embedded.LocalReaderFrame
import io.legado.app.embedded.LocalReaderMistTokens
import io.legado.app.embedded.ReaderDesignOwner
import io.legado.app.embedded.ReaderFrame
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppTheme(
    configuration: AppUiConfiguration,
    darkTheme: Boolean = configuration.isDarkTheme,
    applyBackground: Boolean = true,
    content: @Composable () -> Unit
) {
    // 只投影界面配置，不写回阅读偏好；正文、书源、护眼和字体设置仍由阅读 owner 管理。
    val hostDesign = LocalReaderDesign.current
    val hostAppearance = ReaderDesignOwner.appearance
    val isPreview = LocalInspectionMode.current
    val systemDark = if (isPreview) darkTheme else isSystemInDarkTheme()
    val effectiveDark = if (hostDesign != null && hostAppearance != null) {
        hostAppearance.resolveDarkTheme(systemDark)
    } else {
        darkTheme
    }

    val renderWithFrame: @Composable (ReaderFrame?) -> Unit = { frame ->
        val useHostLiquidGlass = when {
            frame != null -> frame.realtime
            hostDesign != null ->
                (hostAppearance?.let { it.liquidGlassEnabled && !it.reduceTransparency } ?: true) &&
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
            else -> false
        }
        val presentation = remember(configuration, hostDesign, useHostLiquidGlass) {
            if (hostDesign == null) configuration else configuration.copy(
                appShell = configuration.appShell.copy(composeEngine = "material", useFloatingBottomBar = false),
                theme = configuration.theme.copy(
                    enableBlur = false, enableProgressiveBlur = false,
                    topBarOpacity = 100, bottomBarOpacity = 100,
                    topBarButtonStyle = if (useHostLiquidGlass) "liquid" else "plain",
                    useFlexibleTopAppBar = false,
                    backgroundImageLight = null, backgroundImageDark = null,
                    enableContainerBackgroundImage = false, enableDeepPersonalization = false,
                    overrideBaseCardBorder = false, overrideBaseCardCornerRadius = false,
                    disableSplicedColumnGroupCornerRadius = false,
                ),
            )
        }
        CompositionLocalProvider(
            LocalReaderFrame provides frame,
            LocalAppUiConfiguration provides presentation,
        ) {
            if (isPreview) {
                AppThemePreview(darkTheme, frame, applyBackground, content)
            } else {
                AppThemeActual(presentation, darkTheme, frame, applyBackground, content)
            }
        }
    }

    val chrome = hostDesign?.chrome
    if (chrome != null) {
        chrome.ProvideFrame(effectiveDark, hostAppearance, renderWithFrame)
    } else {
        renderWithFrame(null)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppThemePreview(
    darkTheme: Boolean,
    readerFrame: ReaderFrame?,
    applyBackground: Boolean,
    content: @Composable () -> Unit
) {
    val hostDesign = LocalReaderDesign.current
    val hostAppearance = ReaderDesignOwner.appearance
    val effectiveDarkTheme = if (hostDesign != null && hostAppearance != null) {
        hostAppearance.resolveDarkTheme(darkTheme)
    } else {
        darkTheme
    }
    val colorScheme = remember(readerFrame, hostDesign, hostAppearance, effectiveDarkTheme) {
        readerFrame?.colors
            ?: hostDesign?.resolveColorScheme(effectiveDarkTheme, hostAppearance)
            ?: if (effectiveDarkTheme) darkColorScheme() else lightColorScheme()
    }
    val mistTokens = remember(readerFrame, hostDesign, hostAppearance, effectiveDarkTheme) {
        readerFrame?.mist ?: hostDesign?.resolveMistTokens(effectiveDarkTheme, hostAppearance)
    }
    val hostShapes = remember(readerFrame, hostDesign, hostAppearance) {
        readerFrame?.shapes ?: hostDesign?.resolveShapes(hostAppearance)
    }
    val themeColors = LegadoThemeMode(
        colorScheme = colorScheme,
        isDark = effectiveDarkTheme,
        seedColor = Color.Unspecified,
        paletteStyle = PaletteStyle.TonalSpot,
        themeMode = if (effectiveDarkTheme) ColorSchemeMode.Dark else ColorSchemeMode.Light,
        useDynamicColor = false,
        composeEngine = "material"
    )
    CompositionLocalProvider(
        LocalLegadoThemeColors provides themeColors,
        LocalReaderMistTokens provides mistTokens,
    ) {
        MaterialThemeWrapper(
            themeColors = themeColors,
            customFontFamily = null,
            applyBackground = applyBackground,
            shapes = hostShapes,
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppThemeActual(
    configuration: AppUiConfiguration,
    darkTheme: Boolean,
    readerFrame: ReaderFrame?,
    applyBackground: Boolean,
    content: @Composable () -> Unit
) {
    val appShellSettings = configuration.appShell
    val themeSettings = configuration.theme
    val context = LocalContext.current
    
    // 1. 获取基础配置（嵌入 Kiyori 时明暗模式与字体缩放统一由「设置 - 界面定制」全局接管）
    val appThemeMode = ThemeResolver.resolveThemeMode(themeSettings.appTheme)
    val hostDesign = LocalReaderDesign.current
    val hostAppearance = ReaderDesignOwner.appearance
    val systemDark = isSystemInDarkTheme()
    val effectiveDarkTheme = if (hostDesign != null && hostAppearance != null) {
        hostAppearance.resolveDarkTheme(systemDark)
    } else {
        darkTheme
    }
    val isPureBlack = themeSettings.isPureBlack
    val paletteStyleValue = themeSettings.paletteStyle
    val materialVersion = themeSettings.materialVersion
    val customContrast = themeSettings.customContrast
    val composeEngine = appShellSettings.composeEngine
    val customPrimary = themeSettings.customPrimary
    val customNightPrimary = themeSettings.customNightPrimary
    val appFontPath = if (hostDesign != null) null else themeSettings.appFontPath
    val currentDensity = LocalDensity.current
    val fontScale = if (hostDesign != null) {
        // 自定义字体缩放已在 hostDesign.typographyFactory 精确应用，保持系统无障碍字号基准，避免重复缩放。
        android.content.res.Resources.getSystem().configuration.fontScale
    } else resolveAppFontScale(appShellSettings.fontScale)
    val appDensity = remember(currentDensity.density, fontScale) {
        Density(currentDensity.density, fontScale)
    }

    // 2. 深度个性化配置
    val enableDeepPersonalization = themeSettings.enableDeepPersonalization
    val customColors = themeSettings.customColors(effectiveDarkTheme)

    // 3. 加载自定义字体
    val customFontFamily = rememberCustomFont(appFontPath)

    // 4. 解析配色方案 (Material 3 ColorScheme)
    val colorScheme = remember(
        context, appThemeMode, effectiveDarkTheme, isPureBlack, customPrimary, customNightPrimary,
        enableDeepPersonalization, customColors,
        paletteStyleValue, materialVersion, customContrast, readerFrame, hostDesign, hostAppearance,
    ) {
        if (readerFrame != null) {
            readerFrame.colors
        } else if (hostDesign != null) {
            hostDesign.resolveColorScheme(effectiveDarkTheme, hostAppearance)
        } else if (appThemeMode == AppThemeMode.Custom &&
            enableDeepPersonalization &&
            customColors.hasCustomColor
        ) {
            val userPalette = UserColorPalette(
                primaryColor = if (customColors.primary != 0) Color(customColors.primary) else Color(0xFF6750A4),
                secondaryColor = if (customColors.secondary != 0) Color(customColors.secondary) else Color(0xFF625B71),
                backgroundColor = if (customColors.background != 0) Color(customColors.background) else Color(0xFFFEF7FF),
                primaryFontColor = if (customColors.primaryText != 0) Color(customColors.primaryText) else Color(0xFF1C1B1F),
                secondaryFontColor = if (customColors.secondaryText != 0) Color(customColors.secondaryText) else Color(0xFF49454F),
                labelContainerColor = if (customColors.labelContainer != 0) Color(customColors.labelContainer) else Color(0xFFF7F2FA)
            )
            generateColorScheme(userPalette, effectiveDarkTheme)
        } else {
            val customSeedColor = if (effectiveDarkTheme) customNightPrimary else customPrimary
            ThemeEngine.getColorScheme(
                context = context,
                mode = appThemeMode,
                darkTheme = effectiveDarkTheme,
                isAmoled = isPureBlack,
                paletteStyle = paletteStyleValue,
                materialVersion = materialVersion,
                customSeedColor = customSeedColor,
                customContrast = customContrast,
            )
        }
    }

    // 5. 确定种子颜色
    val themeSeedColor = remember(
        appThemeMode, colorScheme.primary, effectiveDarkTheme, customPrimary, customNightPrimary
    ) {
        if (appThemeMode == AppThemeMode.Custom) {
            val seed = if (effectiveDarkTheme) customNightPrimary else customPrimary
            if (seed != 0) Color(seed) else colorScheme.primary
        } else {
            colorScheme.primary
        }
    }

    // 6. 构造 Legado 主题模式数据
    // themeMode 用 effectiveDarkTheme 归一化（System 已在上面解析成明确的深浅色），
    // 这样"跟随系统"和"深色"在系统深色下产生相等的 LegadoThemeMode，
    // staticCompositionLocalOf 不会触发全树重组
    val themeColors = remember(
        colorScheme, effectiveDarkTheme, themeSeedColor, paletteStyleValue, composeEngine,
        appThemeMode
    ) {
        val paletteStyle = ThemeResolver.resolvePaletteStyle(paletteStyleValue)
        val colorSchemeMode =
            if (effectiveDarkTheme) ColorSchemeMode.Dark else ColorSchemeMode.Light
        LegadoThemeMode(
            colorScheme = colorScheme,
            isDark = effectiveDarkTheme,
            seedColor = themeSeedColor,
            paletteStyle = paletteStyle,
            themeMode = colorSchemeMode,
            useDynamicColor = appThemeMode == AppThemeMode.Dynamic,
            composeEngine = composeEngine
        )
    }

    val mistTokens = remember(readerFrame, hostDesign, hostAppearance, effectiveDarkTheme) {
        readerFrame?.mist ?: hostDesign?.resolveMistTokens(effectiveDarkTheme, hostAppearance)
    }
    val hostShapes = remember(readerFrame, hostDesign, hostAppearance) {
        readerFrame?.shapes ?: hostDesign?.resolveShapes(hostAppearance)
    }

    // 7. 提供主题数据并根据引擎渲染（外层 ProvideFrame 已注入宿主完整解析外观与实时玻璃门控，避免重复包裹）
    CompositionLocalProvider(
        LocalLegadoThemeColors provides themeColors,
        LocalReaderMistTokens provides mistTokens,
        LocalDensity provides appDensity,
    ) {
        if (ThemeResolver.isMiuixEngine(themeColors.composeEngine)) {
            MiuixThemeWrapper(
                themeColors = themeColors,
                customFontFamily = customFontFamily,
                applyBackground = applyBackground,
                content = content
            )
        } else {
            MaterialThemeWrapper(
                themeColors = themeColors,
                customFontFamily = customFontFamily,
                applyBackground = applyBackground,
                shapes = hostShapes,
                content = content
            )
        }
    }
}
