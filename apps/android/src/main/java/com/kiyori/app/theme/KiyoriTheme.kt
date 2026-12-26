package com.kiyori.app.theme

import android.net.Uri
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.net.toFile
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriAppearancePreviewController
import com.kiyori.design.theme.KiyoriCrossProcessAppearance
import com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriMaterialShapes
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriThemePack
import com.kiyori.design.theme.KiyoriThemePackLibrary
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.ProvideKiyoriReducedMotion
import com.kiyori.design.theme.createCustomTypography
import com.kiyori.design.theme.resolveEffectiveFontSpec
import com.kiyori.design.theme.resolveKiyoriAppearance
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.platform.window.KiyoriApplicationSystemBars
import com.kiyori.platform.window.KiyoriStatusBarAppearanceScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private object NoOpHapticFeedback : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

/**
 * Kiyori 应用根主题宿主（唯一全局外观解析与广播中心）：
 *
 * 1. 读取唯一持久化的 [UserPreferencesManager.globalAppearanceConfigFlow] 与字体偏好；
 * 2. 若存在内存态预览草稿 [KiyoriAppearancePreviewController.previewDraft]，仅在 UI 层临时渲染，
 *    绝不写回偏好，取消或返回立即恢复原貌；
 * 3. 用户主题包经由缓存同步快路径 + `Dispatchers.IO` 异步校验加载，避免主线程磁盘 I/O；
 * 4. 经 [resolveKiyoriAppearance] 解析出完整 ColorScheme、MistBackdropColors 与 Shapes，并统一按
 *    `hapticsEnabled` 管控整棵树的 [LocalHapticFeedback]；
 * 5. 同步通过跨进程协议向 `:reader` / `:webtoapp` / `:nightmare` 下发带资源指纹的最新修订快照与实时广播。
 */
@Composable
fun KiyoriTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferencesManager = remember(context) { UserPreferencesManager.getInstance(context) }
    val packLibrary = remember(context) { KiyoriThemePackLibrary.getInstance(context) }
    val appliedConfigOrNull by preferencesManager.globalAppearanceConfigFlow.collectAsState(
        initial = null,
    )
    val isAppearanceHydrated = appliedConfigOrNull != null
    val appliedConfig = appliedConfigOrNull ?: KiyoriGlobalAppearanceConfig()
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
    val previewPack = previewDraft?.previewPack
    val targetPackId = if (previewPack != null) null else effectiveConfig.activeThemePackId
    val fastPathPack = remember(targetPackId, appliedConfig.revision, packLibrary) {
        targetPackId?.let(packLibrary::resolveCachedById)
    }
    val asyncLoadedPack by produceState<KiyoriThemePack?>(
        initialValue = fastPathPack,
        key1 = targetPackId,
        key2 = appliedConfig.revision,
        key3 = packLibrary,
    ) {
        value = fastPathPack
        if (targetPackId != null && KiyoriThemePack.isUserThemeId(targetPackId)) {
            val resolved = withContext(Dispatchers.IO) {
                packLibrary.resolveById(targetPackId)
            }
            if (resolved != value) {
                value = resolved
            }
        }
    }
    val effectivePack = when {
        previewPack != null -> previewPack
        targetPackId == null -> null
        !KiyoriThemePack.isUserThemeId(targetPackId) -> fastPathPack
        asyncLoadedPack?.id == targetPackId -> asyncLoadedPack
        else -> fastPathPack
    }

    val appliedPackId = appliedConfig.activeThemePackId
    val cachedAppliedFingerprint = remember(
        appliedPackId,
        appliedConfig.revision,
        effectivePack?.id,
        effectivePack?.assetRevision,
        packLibrary,
    ) {
        packLibrary.cachedFingerprintForId(appliedPackId)
    }
    val asyncAppliedPackFingerprint by produceState<String?>(
        initialValue = cachedAppliedFingerprint,
        key1 = appliedPackId,
        key2 = appliedConfig.revision,
        key3 = cachedAppliedFingerprint,
    ) {
        value = cachedAppliedFingerprint
        if (value == null && appliedPackId != null && KiyoriThemePack.isUserThemeId(appliedPackId)) {
            value = withContext(Dispatchers.IO) {
                packLibrary.fingerprintForId(appliedPackId)
            }
        }
    }
    val appliedPackFingerprint = when {
        appliedPackId == null -> null
        !KiyoriThemePack.isUserThemeId(appliedPackId) -> cachedAppliedFingerprint
        else -> cachedAppliedFingerprint ?: asyncAppliedPackFingerprint
    }

    val customFontFileActive =
        useCustomFont && fontType == UserPreferencesManager.FONT_TYPE_FILE && !customFontPath.isNullOrBlank()
    val asyncCustomFontFingerprint by produceState<String?>(
        initialValue = null,
        key1 = customFontFileActive,
        key2 = customFontPath,
    ) {
        value = if (!customFontFileActive) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val path = customFontPath!!
                    val file = if (path.startsWith("file://")) {
                        Uri.parse(path).toFile()
                    } else {
                        File(path)
                    }
                    if (file.isFile) "${file.length()}:${file.lastModified()}" else null
                }.getOrNull()
            }
        }
    }
    val customFontFingerprint = if (customFontFileActive) asyncCustomFontFingerprint else null

    val customTypography =
        remember(
            useCustomFont,
            fontType,
            systemFontName,
            customFontPath,
            fontScale,
            effectivePack?.id,
            effectivePack?.assetRevision,
            effectivePack?.folderPath,
            effectivePack?.typography,
        ) {
            val fontSpec = resolveEffectiveFontSpec(
                useCustomFont = useCustomFont,
                fontType = fontType,
                systemFontName = systemFontName,
                customFontPath = customFontPath,
                activePack = effectivePack,
            )
            createCustomTypography(
                context = context,
                useCustomFont = fontSpec.useCustomFont,
                fontType = fontSpec.fontType,
                systemFontName = fontSpec.systemFontName,
                customFontPath = fontSpec.customFontPath,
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
    val configuration = LocalConfiguration.current
    val languageCode = remember(context, configuration) { LocaleUtils.getPreferredLanguageCode(context) }
    val systemReducedMotion = remember(context, configuration) { KiyoriMotion.isSystemReducedMotion(context) }
    val defaultHapticFeedback = LocalHapticFeedback.current
    val effectiveHapticFeedback = if (effectiveConfig.hapticsEnabled) defaultHapticFeedback else NoOpHapticFeedback

    SideEffect {
        com.kiyori.integration.imagegeneration.KiyoriImageGenerationAppearance.installIntentApplier(
            KiyoriCrossProcessAppearance::applyTo,
        )
        if (isAppearanceHydrated) {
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
    }

    // 仅在持久化偏好完成首帧加载后，于后台 IO 线程发布已正式应用的外观快照到隔离进程：
    // 1. 防止冷启动首帧默认浅色初值覆写持久化修订并向隔离进程误发浅色广播；
    // 2. 避免在主线程 SideEffect 中同步读写磁盘状态文件或执行 SHA-256。
    val pendingSnapshot =
        if (isAppearanceHydrated) {
            KiyoriCrossProcessAppearanceSnapshot(
                revision = appliedConfig.revision,
                useSystemTheme = appliedConfig.useSystemTheme,
                darkTheme = appliedDarkTheme,
                amoledPureBlack = appliedConfig.amoledPureBlack,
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
                featureIconColorMode = appliedConfig.featureIconColorMode.wireName,
                topBarIconTintMode = appliedConfig.topBarIconTintMode.wireName,
                liquidGlassEnabled = appliedConfig.liquidGlass.enabled,
                liquidGlassPresetId = appliedConfig.liquidGlass.presetId,
                liquidGlassOpacityPercent = appliedConfig.liquidGlass.opacityPercent,
                liquidGlassBlurDp = appliedConfig.liquidGlass.blurDp,
                liquidGlassRefractionHeightDp = appliedConfig.liquidGlass.refractionHeightDp,
                liquidGlassRefractionAmountDp = appliedConfig.liquidGlass.refractionAmountDp,
                liquidGlassDepthEffect = appliedConfig.liquidGlass.depthEffect,
                liquidGlassChromaticAberration = appliedConfig.liquidGlass.chromaticAberration,
                liquidGlassReduceInPowerSave = appliedConfig.liquidGlass.reduceInPowerSave,
                tableTintMode = appliedConfig.tableTintMode.wireName,
                dynamicMediaAccent = appliedConfig.dynamicMediaAccent.wireName,
                compactDensity = appliedConfig.compactDensity,
                themePackFingerprint = appliedPackFingerprint,
                customFontFingerprint = customFontFingerprint,
            )
        } else {
            null
        }

    LaunchedEffect(context, pendingSnapshot) {
        val snapshot = pendingSnapshot ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            KiyoriCrossProcessAppearance.publish(
                context = context,
                snapshot = snapshot,
            )
        }
    }

    ProvideKiyoriReducedMotion(reducedMotion = effectiveConfig.reduceMotion || systemReducedMotion) {
        CompositionLocalProvider(
            LocalKiyoriResolvedAppearance provides resolvedAppearance,
            LocalHapticFeedback provides effectiveHapticFeedback,
        ) {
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
