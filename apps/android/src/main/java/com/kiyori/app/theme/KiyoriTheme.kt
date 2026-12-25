package com.kiyori.app.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriAppearancePreviewController
import com.kiyori.design.theme.KiyoriCrossProcessAppearance
import com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriMaterialShapes
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriThemePackLibrary
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.ProvideKiyoriReducedMotion
import com.kiyori.design.theme.createCustomTypography
import com.kiyori.design.theme.resolveKiyoriAppearance
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.platform.window.KiyoriApplicationSystemBars
import com.kiyori.platform.window.KiyoriStatusBarAppearanceScope

/**
 * Kiyori 应用根主题宿主（唯一全局外观解析与广播中心）：
 *
 * 1. 读取唯一持久化的 [UserPreferencesManager.globalAppearanceConfigFlow] 与字体偏好；
 * 2. 若存在内存态预览草稿 [KiyoriAppearancePreviewController.previewDraft]，仅在 UI 层临时渲染，
 *    绝不写回偏好，取消或返回立即恢复原貌；
 * 3. 经 [resolveKiyoriAppearance] 解析出完整 ColorScheme、MistBackdropColors 与 Shapes 接管整棵应用树；
 * 4. 同步通过跨进程协议向 `:reader` / `:webtoapp` / `:nightmare` 下发最新修订快照与实时广播。
 */
@Composable
fun KiyoriTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferencesManager = remember(context) { UserPreferencesManager.getInstance(context) }
    val packLibrary = remember(context) { KiyoriThemePackLibrary.getInstance(context) }
    val appliedConfig by preferencesManager.globalAppearanceConfigFlow.collectAsState(
        initial = KiyoriGlobalAppearanceConfig(),
    )
    val previewDraft by KiyoriAppearancePreviewController.previewDraft.collectAsState()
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

    val effectiveConfig = previewDraft?.config ?: appliedConfig
    val effectivePack = remember(previewDraft, appliedConfig.activeThemePackId, appliedConfig.revision, packLibrary) {
        previewDraft?.previewPack
            ?: effectiveConfig.activeThemePackId?.let { id -> packLibrary.resolveById(id) }
    }

    val customTypography =
        remember(useCustomFont, fontType, systemFontName, customFontPath, fontScale, effectivePack?.id) {
            val packFontType = when {
                useCustomFont -> fontType
                effectivePack?.typography?.uiFont == "serif" -> UserPreferencesManager.FONT_TYPE_SYSTEM
                effectivePack?.typography?.uiFont in setOf("mono", "monospace", "JetBrainsMono") ->
                    UserPreferencesManager.FONT_TYPE_SYSTEM
                else -> fontType
            }
            val packSystemFont = when {
                useCustomFont -> systemFontName
                effectivePack?.typography?.uiFont == "serif" -> UserPreferencesManager.SYSTEM_FONT_SERIF
                effectivePack?.typography?.uiFont in setOf("mono", "monospace", "JetBrainsMono") ->
                    UserPreferencesManager.SYSTEM_FONT_MONOSPACE
                else -> systemFontName
            }
            val effectiveUseCustomFont = useCustomFont ||
                (effectivePack != null && effectivePack.typography.uiFont != "system")
            createCustomTypography(
                context = context,
                useCustomFont = effectiveUseCustomFont,
                fontType = packFontType,
                systemFontName = packSystemFont,
                customFontPath = customFontPath,
                fontScale = fontScale,
            )
        }

    val systemDarkTheme = isSystemInDarkTheme()
    val darkTheme = effectiveConfig.resolveDarkTheme(systemDarkTheme)
    val resolvedAppearance = remember(effectiveConfig, darkTheme, effectivePack, previewDraft != null) {
        resolveKiyoriAppearance(
            config = effectiveConfig,
            isDark = darkTheme,
            activePack = effectivePack,
            isPreview = previewDraft != null,
        )
    }
    val appliedDarkTheme = appliedConfig.resolveDarkTheme(systemDarkTheme)
    val languageCode = remember(context) { LocaleUtils.getPreferredLanguageCode(context) }
    val systemReducedMotion = remember(context) { KiyoriMotion.isSystemReducedMotion(context) }

    // 仅下发已正式应用的外观快照到隔离进程，预览草稿不污染其他进程或持久化。
    SideEffect {
        KiyoriCrossProcessAppearance.publish(
            context = context,
            snapshot = KiyoriCrossProcessAppearanceSnapshot(
                revision = appliedConfig.revision,
                useSystemTheme = appliedConfig.useSystemTheme,
                darkTheme = appliedDarkTheme,
                useCustomFont = useCustomFont,
                fontType = fontType,
                systemFontName = systemFontName,
                customFontPath = customFontPath,
                fontScale = fontScale,
                statusBarHidden = statusBarHidden,
                languageCode = languageCode,
                accentSource = appliedConfig.accentSource.wireName,
                accentPresetId = appliedConfig.accentPresetId,
                customAccentArgb = appliedConfig.customAccentArgb,
                wallpaperAccentArgb = appliedConfig.wallpaperAccentArgb ?: 0,
                activeThemePackId = appliedConfig.activeThemePackId,
                surfacePreset = appliedConfig.surfacePreset.wireName,
                cornerScale = appliedConfig.cornerScale,
                reduceTransparency = appliedConfig.reduceTransparency,
                reduceMotion = appliedConfig.reduceMotion,
                hapticsEnabled = appliedConfig.hapticsEnabled,
                featureIconStyle = appliedConfig.featureIconStyle.wireName,
                tableTintMode = appliedConfig.tableTintMode.wireName,
                dynamicMediaAccent = appliedConfig.dynamicMediaAccent.wireName,
                compactDensity = appliedConfig.compactDensity,
            ),
        )
        com.kiyori.integration.imagegeneration.KiyoriImageGenerationAppearance.installIntentApplier(
            KiyoriCrossProcessAppearance::applyTo,
        )
        com.kiyori.integration.imagegeneration.KiyoriImageGenerationAppearance.update(
            system = appliedConfig.useSystemTheme,
            dark = appliedDarkTheme,
            customFont = useCustomFont,
            fontType = fontType,
            systemFont = systemFontName,
            fontPath = customFontPath,
            scale = fontScale,
            statusBarHidden = statusBarHidden,
        )
    }

    ProvideKiyoriReducedMotion(reducedMotion = effectiveConfig.reduceMotion || systemReducedMotion) {
        CompositionLocalProvider(LocalKiyoriResolvedAppearance provides resolvedAppearance) {
            KiyoriStatusBarAppearanceScope {
                KiyoriApplicationSystemBars(
                    darkTheme = darkTheme,
                    navigationBarColor = resolvedAppearance.colorScheme.background,
                    statusBarHidden = statusBarHidden,
                )
                com.kiyori.design.theme.KiyoriTheme(
                    colorScheme = resolvedAppearance.colorScheme,
                    typography = customTypography,
                ) {
                    if (resolvedAppearance.shapes != KiyoriMaterialShapes) {
                        MaterialTheme(
                            colorScheme = resolvedAppearance.colorScheme,
                            typography = customTypography,
                            shapes = resolvedAppearance.shapes,
                            content = content,
                        )
                    } else {
                        content()
                    }
                }
            }
        }
    }
}
