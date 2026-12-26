package com.kiyori.design.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * 强调色来源（对齐 dsh-Go `AccentSource`）。
 */
enum class KiyoriAccentSource(val wireName: String) {
    PRESET("preset"),
    CUSTOM("custom"),
    WALLPAPER("wallpaper"),
    ;

    companion object {
        fun parse(raw: String?): KiyoriAccentSource =
            entries.firstOrNull { it.wireName == raw } ?: PRESET
    }
}

/**
 * 全局功能图标视觉风格（对齐 dsh-Go 功能图标选择器）。
 */
enum class KiyoriFeatureIconStyle(val wireName: String) {
    SOFT_TINTED("soft_tinted"),
    MONOCHROME("monochrome"),
    OUTLINED("outlined"),
    VIBRANT_SOLID("vibrant_solid"),
    ;

    companion object {
        fun parse(raw: String?): KiyoriFeatureIconStyle =
            entries.firstOrNull { it.wireName == raw } ?: SOFT_TINTED
    }
}

/**
 * 全局功能图标色彩策略（适用于设置页、左抽屉、浏览器菜单、工具箱、文件首页与负一屏等功能徽章；顶栏/底栏独立由各自规范控制）：
 * - [SEMANTIC_MULTI]（默认）：统一校准的 OKLCH 语义多色，跨页同图标保持一致身份色，底托柔和融入当前主题画布；
 * - [THEME_HARMONY]：以当前全局主题主色相为中心，经 OKLCH 展开邻近色相与明度层次，全站极度克制和谐；
 * - [THEME_MONO]：全站功能徽章统一收敛为当前主题调和单色。
 */
enum class KiyoriFeatureIconColorMode(val wireName: String) {
    SEMANTIC_MULTI("semantic_multi"),
    THEME_HARMONY("theme_harmony"),
    THEME_MONO("theme_mono"),
    ;

    companion object {
        fun parse(raw: String?): KiyoriFeatureIconColorMode =
            entries.firstOrNull { it.wireName == raw } ?: SEMANTIC_MULTI
    }
}

/**
 * 全局顶栏图标色彩倾向（全站顶栏图标唯一色彩政策）：
 * - [THEME_TINTED]（默认）：由当前全局主题色相经 OKLCH 自动推导低饱和深/浅调和墨色（如蓝雾主题下的通透蓝灰线框）；
 * - [MONOCHROME]：纯净高对比度中性黑白前景色；
 * - [SEMANTIC_COLOR]：带语义角色的操作按钮按角色语义色着色，其余沿用主题调和墨色。
 */
enum class KiyoriTopBarIconTintMode(val wireName: String) {
    THEME_TINTED("theme_tinted"),
    MONOCHROME("monochrome"),
    SEMANTIC_COLOR("semantic_color"),
    ;

    companion object {
        fun parse(raw: String?): KiyoriTopBarIconTintMode =
            entries.firstOrNull { it.wireName == raw } ?: THEME_TINTED
    }
}

/**
 * 全局表格底色风格（对齐 dsh-Go `TableTint`）。
 */
enum class KiyoriTableTintMode(val wireName: String) {
    FOLLOW("follow"),
    FILL("fill"),
    NONE("none"),
    ;

    companion object {
        fun parse(raw: String?): KiyoriTableTintMode =
            entries.firstOrNull { it.wireName == raw } ?: FOLLOW
    }
}

/**
 * 音乐/媒体动态封面取色策略（统一收口至全局界面定制）。
 */
enum class KiyoriDynamicMediaAccentPolicy(val wireName: String) {
    FOLLOW_GLOBAL("follow_global"),
    SUBTLE_AMBIENT("subtle_ambient"),
    OFF("off"),
    ;

    companion object {
        fun parse(raw: String?): KiyoriDynamicMediaAccentPolicy =
            entries.firstOrNull { it.wireName == raw } ?: SUBTLE_AMBIENT
    }
}

/**
 * 全局液态玻璃（Liquid Glass）实时光学参数（驱动全站悬浮胶囊底栏、顶栏悬浮胶囊/圆钮、悬浮按钮与 AI 玻璃材质）。
 */
@Immutable
data class KiyoriLiquidGlassConfig(
    val enabled: Boolean = true,
    val presetId: String = PRESET_MIST_FROST,
    val opacityPercent: Int = 42,
    val blurDp: Float = 18f,
    val refractionHeightDp: Float = 16f,
    val refractionAmountDp: Float = 20f,
    val depthEffect: Boolean = true,
    val chromaticAberration: Boolean = true,
    val reduceInPowerSave: Boolean = true,
) {
    fun normalized(): KiyoriLiquidGlassConfig = copy(
        opacityPercent = opacityPercent.coerceIn(0, 70),
        blurDp = blurDp.coerceIn(0f, 24f),
        refractionHeightDp = refractionHeightDp.coerceIn(0f, 32f),
        refractionAmountDp = refractionAmountDp.coerceIn(0f, 48f),
    )

    /** 若用户沿用旧版默认透亮参数且未手动自定义，平滑升级至新版液态磨砂玻璃默认配方。 */
    fun migrateLegacyDefault(): KiyoriLiquidGlassConfig =
        if (
            presetId == PRESET_MIST_FROST &&
            opacityPercent == 22 &&
            blurDp == 14f &&
            refractionHeightDp == 20f &&
            refractionAmountDp == 26f
        ) {
            copy(
                opacityPercent = 42,
                blurDp = 18f,
                refractionHeightDp = 16f,
                refractionAmountDp = 20f,
            )
        } else {
            this
        }

    companion object {
        const val PRESET_MIST_FROST = "mist_frost"
        const val PRESET_OBSIDIAN_GOLD = "obsidian_gold"
        const val PRESET_AURORA_ICE = "aurora_ice"
        const val PRESET_AMBER_CRYSTAL = "amber_crystal"
        const val PRESET_CUSTOM = "custom"

        val presets: List<KiyoriLiquidGlassPreset> = listOf(
            KiyoriLiquidGlassPreset(
                id = PRESET_MIST_FROST,
                labelZh = "晨雾磨砂",
                swatchColor = Color(0xFF4A90E2),
                opacityPercent = 42,
                blurDp = 18f,
                refractionHeightDp = 16f,
                refractionAmountDp = 20f,
                depthEffect = true,
                chromaticAberration = true,
            ),
            KiyoriLiquidGlassPreset(
                id = PRESET_OBSIDIAN_GOLD,
                labelZh = "曜石黑金",
                swatchColor = Color(0xFFC8A054),
                opacityPercent = 48,
                blurDp = 20f,
                refractionHeightDp = 14f,
                refractionAmountDp = 18f,
                depthEffect = true,
                chromaticAberration = false,
            ),
            KiyoriLiquidGlassPreset(
                id = PRESET_AURORA_ICE,
                labelZh = "极光冰晶",
                swatchColor = Color(0xFF3E8BF7),
                opacityPercent = 24,
                blurDp = 12f,
                refractionHeightDp = 22f,
                refractionAmountDp = 28f,
                depthEffect = true,
                chromaticAberration = true,
            ),
            KiyoriLiquidGlassPreset(
                id = PRESET_AMBER_CRYSTAL,
                labelZh = "琥珀琉璃",
                swatchColor = Color(0xFFE88A24),
                opacityPercent = 38,
                blurDp = 18f,
                refractionHeightDp = 16f,
                refractionAmountDp = 22f,
                depthEffect = true,
                chromaticAberration = true,
            ),
        )

        fun presetById(id: String?): KiyoriLiquidGlassPreset? =
            presets.firstOrNull { it.id == id }

        fun labelForPreset(id: String?): String =
            presetById(id)?.labelZh ?: "自定义"
    }
}

@Immutable
data class KiyoriLiquidGlassPreset(
    val id: String,
    val labelZh: String,
    val swatchColor: Color,
    val opacityPercent: Int,
    val blurDp: Float,
    val refractionHeightDp: Float,
    val refractionAmountDp: Float,
    val depthEffect: Boolean,
    val chromaticAberration: Boolean,
) {
    fun applyTo(base: KiyoriLiquidGlassConfig): KiyoriLiquidGlassConfig =
        base.copy(
            presetId = id,
            opacityPercent = opacityPercent,
            blurDp = blurDp,
            refractionHeightDp = refractionHeightDp,
            refractionAmountDp = refractionAmountDp,
            depthEffect = depthEffect,
            chromaticAberration = chromaticAberration,
        )
}

/**
 * 唯一全局外观持久配置投影（由 `UserPreferencesManager` 持久化并经由 [resolveKiyoriAppearance] 投影到全应用与隔离进程）。
 */
@Immutable
data class KiyoriGlobalAppearanceConfig(
    val useSystemTheme: Boolean = false,
    val darkTheme: Boolean = false,
    val amoledPureBlack: Boolean = false,
    val accentSource: KiyoriAccentSource = KiyoriAccentSource.PRESET,
    val accentPresetId: String = KiyoriAppAccent.ID_MIST,
    val customAccentArgb: Int = 0xFF256DB0.toInt(),
    val wallpaperAccentArgb: Int? = null,
    val activeThemePackId: String? = null,
    val surfacePreset: KiyoriThemeSurfacePreset = KiyoriThemeSurfacePreset.GLASS,
    val cornerScale: Float = 1.0f,
    val reduceTransparency: Boolean = false,
    val reduceMotion: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val featureIconStyle: KiyoriFeatureIconStyle = KiyoriFeatureIconStyle.SOFT_TINTED,
    val featureIconColorMode: KiyoriFeatureIconColorMode = KiyoriFeatureIconColorMode.SEMANTIC_MULTI,
    val topBarIconTintMode: KiyoriTopBarIconTintMode = KiyoriTopBarIconTintMode.THEME_TINTED,
    val liquidGlass: KiyoriLiquidGlassConfig = KiyoriLiquidGlassConfig(),
    val tableTintMode: KiyoriTableTintMode = KiyoriTableTintMode.FOLLOW,
    val dynamicMediaAccent: KiyoriDynamicMediaAccentPolicy = KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT,
    val compactDensity: Boolean = false,
    val revision: Long = 0L,
) {
    fun resolveDarkTheme(systemDark: Boolean): Boolean =
        if (useSystemTheme) systemDark else darkTheme
}

/**
 * 预览草稿：与已应用状态严格分离；取消、返回或进程退出绝不污染已应用配置。
 */
@Immutable
data class KiyoriThemePreviewDraft(
    val config: KiyoriGlobalAppearanceConfig,
    val previewPack: KiyoriThemePack? = null,
    val label: String = "",
)

/**
 * 进程内唯一预览与撤销控制器：
 * - [previewDraft] 非空时，根 `KiyoriTheme` 实时渲染预览效果而不写回 DataStore；
 * - [undoSnapshot] 记录最近一次正式应用前的配置，支持用户一键撤销恢复。
 */
object KiyoriAppearancePreviewController {
    private val _previewDraft = MutableStateFlow<KiyoriThemePreviewDraft?>(null)
    val previewDraft: StateFlow<KiyoriThemePreviewDraft?> = _previewDraft.asStateFlow()

    private val _undoSnapshot = MutableStateFlow<KiyoriGlobalAppearanceConfig?>(null)
    val undoSnapshot: StateFlow<KiyoriGlobalAppearanceConfig?> = _undoSnapshot.asStateFlow()

    fun startPreview(draft: KiyoriThemePreviewDraft) {
        _previewDraft.value = draft
    }

    fun clearPreview() {
        _previewDraft.value = null
    }

    fun recordUndoSnapshot(previousApplied: KiyoriGlobalAppearanceConfig) {
        _undoSnapshot.value = previousApplied
    }

    fun consumeUndoSnapshot(): KiyoriGlobalAppearanceConfig? {
        val snapshot = _undoSnapshot.value
        _undoSnapshot.value = null
        return snapshot
    }

    internal fun resetForTest() {
        _previewDraft.value = null
        _undoSnapshot.value = null
    }
}

/**
 * 经唯一解析器生成的全应用生效外观快照：
 * 覆盖主应用、工具箱、文档、音乐、浏览器、文件管理、设置与隔离进程（`:reader` / `:webtoapp` / `:nightmare`）。
 */
@Immutable
data class KiyoriResolvedAppearance(
    val isDark: Boolean,
    val config: KiyoriGlobalAppearanceConfig,
    val accent: KiyoriAppAccent,
    val activePack: KiyoriThemePack?,
    val colorScheme: ColorScheme,
    val mistBackdropColors: KiyoriMistBackdropColors,
    val shapes: Shapes,
    val surfacePreset: KiyoriThemeSurfacePreset,
    val backdropPattern: KiyoriBackdropPattern,
    val backdropPatternOpacity: Float,
    val backdropPatternScale: Float,
    val backdropPatternInk: Color,
    val glowLayout: KiyoriGlowLayout,
    val backdropGradient: KiyoriBackdropGradient,
    val topBarIconPrimary: Color = colorScheme.onSurface,
    val topBarIconSecondary: Color = colorScheme.onSurfaceVariant,
    val isPreview: Boolean = false,
)

/**
 * 基于当前全局主题与 OKLCH 色相自动推导顶栏主/次图标墨色：
 * - [KiyoriTopBarIconTintMode.THEME_TINTED]（默认）：与当前主题色相自然融合的低饱和深/浅墨色（蓝雾下呈石板蓝灰）；
 * - [KiyoriTopBarIconTintMode.MONOCHROME]：中性黑白；
 * - [KiyoriTopBarIconTintMode.SEMANTIC_COLOR]：无特定语义角色时回退至主题调和墨色。
 */
fun resolveKiyoriTopBarIconInks(
    isDark: Boolean,
    accent: KiyoriAppAccent,
    colorScheme: ColorScheme,
    mode: KiyoriTopBarIconTintMode,
): Pair<Color, Color> {
    if (mode == KiyoriTopBarIconTintMode.MONOCHROME) {
        return colorScheme.onSurface to colorScheme.onSurfaceVariant
    }
    val hue = accent.tintHue ?: KiyoriOklch.fromColor(accent.seed).h
    return if (isDark) {
        KiyoriOklch(l = 0.89, c = 0.028, h = hue).toColor() to
            KiyoriOklch(l = 0.74, c = 0.036, h = hue).toColor()
    } else {
        KiyoriOklch(l = 0.33, c = 0.042, h = hue).toColor() to
            KiyoriOklch(l = 0.47, c = 0.048, h = hue).toColor()
    }
}

/** 读取当前生效的主题自适应主顶栏图标色（无外观作用域时仍按当前主题色相自动推导）。 */
@androidx.compose.runtime.Composable
fun kiyoriTopBarIconPrimary(): Color {
    val resolved = LocalKiyoriResolvedAppearance.current
    if (resolved != null) return resolved.topBarIconPrimary
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val hue = KiyoriOklch.fromColor(scheme.primary).h
    return if (isDark) {
        KiyoriOklch(l = 0.89, c = 0.028, h = hue).toColor()
    } else {
        KiyoriOklch(l = 0.33, c = 0.042, h = hue).toColor()
    }
}

/**
 * 根据全局功能图标色彩策略 [KiyoriFeatureIconColorMode] 与当前主题解析最终语义徽章色板：
 * - [isSafetyStatus] 为 true（如删除/报错/危险操作）时保留原始安全红/告警语义，不因主题模式弱化风险提示；
 * - [KiyoriFeatureIconColorMode.SEMANTIC_MULTI]：保持校准后的功能身份色，仅将容器色柔和融入当前主题氛围；
 * - [KiyoriFeatureIconColorMode.THEME_HARMONY]：以当前主题色相为核心，按原色相确定性映射至邻近 ±28° 阶梯，
 *   确保同一图标在不同页面仍保持完全一致的调和色；
 * - [KiyoriFeatureIconColorMode.THEME_MONO]：统一收敛至当前主题单色系，并保证 WCAG 对比度。
 */
fun resolveKiyoriFeatureIconColors(
    base: KiyoriSemanticColors,
    colorMode: KiyoriFeatureIconColorMode,
    isDark: Boolean,
    accent: KiyoriAppAccent?,
    surfaceTint: Color? = null,
    isSafetyStatus: Boolean = false,
): KiyoriSemanticColors {
    if (isSafetyStatus) return base
    if (colorMode == KiyoriFeatureIconColorMode.SEMANTIC_MULTI) {
        if (surfaceTint == null) return base
        val blendedContainer = androidx.compose.ui.graphics.lerp(
            base.container,
            surfaceTint.copy(alpha = 1f),
            if (isDark) 0.12f else 0.08f,
        )
        val safeContainer = if (kiyoriWcagContrastRatio(base.icon, blendedContainer) >= 3.0f) {
            blendedContainer
        } else {
            base.container
        }
        return base.copy(container = safeContainer)
    }

    val themeHue = accent?.tintHue
        ?: accent?.seed?.let { KiyoriOklch.fromColor(it).h }
        ?: KiyoriAppAccent.preset(KiyoriAppAccent.ID_MIST).tintHue
        ?: 250.0

    if (colorMode == KiyoriFeatureIconColorMode.THEME_MONO) {
        val icon = if (isDark) {
            KiyoriOklch(l = 0.82, c = 0.068, h = themeHue).toColor()
        } else {
            KiyoriOklch(l = 0.43, c = 0.088, h = themeHue).toColor()
        }
        val container = if (isDark) {
            KiyoriOklch(l = 0.27, c = 0.032, h = themeHue).toColor()
        } else {
            KiyoriOklch(l = 0.945, c = 0.022, h = themeHue).toColor()
        }
        val content = if (isDark) icon else androidx.compose.ui.graphics.lerp(icon, Color.Black, 0.22f)
        return KiyoriSemanticColors(icon = icon, container = container, content = content)
    }

    // THEME_HARMONY：基于原图标 OKLCH 色相做确定性平滑投影，使同一图标全站一致且整页处于同一主题和谐色域。
    val baseOklch = KiyoriOklch.fromColor(base.icon)
    val rad = baseOklch.h * kotlin.math.PI / 180.0
    val hueOffset = kotlin.math.sin(rad) * 28.0
    val lightnessOffset = kotlin.math.cos(rad) * 0.035
    val harmonizedHue = ((themeHue + hueOffset) % 360.0 + 360.0) % 360.0
    val icon = if (isDark) {
        KiyoriOklch(
            l = (0.81 + lightnessOffset).coerceIn(0.76, 0.87),
            c = (0.085 + kotlin.math.abs(kotlin.math.sin(rad)) * 0.025).coerceAtMost(0.115),
            h = harmonizedHue,
        ).toColor()
    } else {
        KiyoriOklch(
            l = (0.46 + lightnessOffset).coerceIn(0.41, 0.51),
            c = (0.105 + kotlin.math.abs(kotlin.math.sin(rad)) * 0.025).coerceAtMost(0.135),
            h = harmonizedHue,
        ).toColor()
    }
    val container = if (isDark) {
        KiyoriOklch(l = 0.275, c = 0.036, h = harmonizedHue).toColor()
    } else {
        KiyoriOklch(l = 0.945, c = 0.026, h = harmonizedHue).toColor()
    }
    val content = if (isDark) icon else androidx.compose.ui.graphics.lerp(icon, Color.Black, 0.22f)
    return KiyoriSemanticColors(icon = icon, container = container, content = content)
}

/** 读取当前生效的主题自适应次级/辅助顶栏图标色（如 AI 对话第二行）。 */
@androidx.compose.runtime.Composable
fun kiyoriTopBarIconSecondary(): Color {
    val resolved = LocalKiyoriResolvedAppearance.current
    if (resolved != null) return resolved.topBarIconSecondary
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val hue = KiyoriOklch.fromColor(scheme.primary).h
    return if (isDark) {
        KiyoriOklch(l = 0.74, c = 0.036, h = hue).toColor()
    } else {
        KiyoriOklch(l = 0.47, c = 0.048, h = hue).toColor()
    }
}

/** 当前生效的全局外观快照 CompositionLocal；默认回退为标准晨雾浅色。 */
val LocalKiyoriResolvedAppearance = staticCompositionLocalOf<KiyoriResolvedAppearance?> { null }

/**
 * 从全局配置 + 明暗 + 可选主题包解析唯一生效的 [KiyoriResolvedAppearance]。
 *
 * 优先级规则：
 * 1. 无主题包且为默认 `Mist` + `GLASS` + `cornerScale == 1f` + `!reduceTransparency`：
 *    精确保持 Kiyori 原始晨雾玻璃色阶，保证既有视觉契约零漂移；
 * 2. 选择预设配色 / 自定义色相 / 壁纸取色：使用 OKLCH 旋转整套中性色阶与强调色、光晕和卡片描边；
 * 3. 启用主题包：先由主题包种子与色相推导完整色板，再逐项叠加 `palette.light/dark` 令牌覆盖、材质预设、
 *    纹理与圆角比例。
 */
fun resolveKiyoriAppearance(
    config: KiyoriGlobalAppearanceConfig,
    isDark: Boolean,
    activePack: KiyoriThemePack? = null,
    isPreview: Boolean = false,
): KiyoriResolvedAppearance {
    val effectiveSurfacePreset = activePack?.surfaces?.preset ?: config.surfacePreset
    val effectiveCornerScale = (activePack?.shapes?.cornerScale?.toFloat() ?: config.cornerScale).coerceIn(0f, 1.6f)
    val effectiveCornerStyle = activePack?.shapes?.cornerStyle ?: KiyoriCornerStyle.SQUIRCLE
    val isDefaultMist = activePack == null &&
        config.accentSource == KiyoriAccentSource.PRESET &&
        config.accentPresetId == KiyoriAppAccent.ID_MIST

    val accent = resolveEffectiveAccent(config, activePack)
    val neutrals = KiyoriNeutralTones.forAccent(accent)
    val overrides = if (isDark) activePack?.palette?.dark else activePack?.palette?.light

    val baseScheme = when {
        isDefaultMist -> if (isDark) KiyoriDarkColorScheme else KiyoriLightColorScheme
        isDark -> buildDarkColorScheme(accent, neutrals)
        else -> buildLightColorScheme(accent, neutrals)
    }

    val rawColorScheme = applyColorOverrides(baseScheme, overrides)
    val amoledActive = isDark && config.amoledPureBlack
    val colorScheme = if (amoledActive) {
        rawColorScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0D0E12),
            surfaceContainer = Color(0xFF14161C),
            surfaceContainerHigh = Color(0xFF1C1F27),
            surfaceContainerHighest = Color(0xFF252933),
        )
    } else {
        rawColorScheme
    }
    val mistColors = buildMistBackdropColors(
        isDark = isDark,
        accent = accent,
        neutrals = neutrals,
        colorScheme = colorScheme,
        overrides = overrides,
        surfacePreset = effectiveSurfacePreset,
        pack = activePack,
        reduceTransparency = config.reduceTransparency,
        isDefaultMist = isDefaultMist,
        amoledPureBlack = amoledActive,
    )
    val shapes = buildShapes(
        cornerScale = effectiveCornerScale,
        cornerStyle = effectiveCornerStyle,
        cardRadiusOverride = activePack?.shapes?.cardRadius?.toFloat(),
    )
    val patternInk = overrides?.colorOrNull("patternInk") ?: colorScheme.onSurface
    val (topBarIconPrimary, topBarIconSecondary) = resolveKiyoriTopBarIconInks(
        isDark = isDark,
        accent = accent,
        colorScheme = colorScheme,
        mode = config.topBarIconTintMode,
    )

    return KiyoriResolvedAppearance(
        isDark = isDark,
        config = config,
        accent = accent,
        activePack = activePack,
        colorScheme = colorScheme,
        mistBackdropColors = mistColors,
        shapes = shapes,
        surfacePreset = effectiveSurfacePreset,
        backdropPattern = activePack?.surfaces?.pattern ?: KiyoriBackdropPattern.NONE,
        backdropPatternOpacity = (activePack?.surfaces?.patternOpacity ?: 0.06).toFloat().coerceIn(0f, 1f),
        backdropPatternScale = (activePack?.surfaces?.patternScale ?: 1.0).toFloat().coerceIn(0.5f, 3f),
        backdropPatternInk = patternInk,
        glowLayout = activePack?.surfaces?.glowLayout ?: KiyoriGlowLayout.CORNERS,
        backdropGradient = activePack?.surfaces?.backdropGradient ?: KiyoriBackdropGradient.VERTICAL,
        topBarIconPrimary = topBarIconPrimary,
        topBarIconSecondary = topBarIconSecondary,
        isPreview = isPreview,
    )
}

private fun resolveEffectiveAccent(
    config: KiyoriGlobalAppearanceConfig,
    pack: KiyoriThemePack?,
): KiyoriAppAccent {
    if (pack != null) {
        val derived = KiyoriAppAccent.derive(
            pick = Color(pack.palette.seed),
            id = pack.id,
            labelZh = pack.titleZh ?: pack.name,
            labelEn = pack.titleEn ?: pack.name,
        )
        val p = pack.palette
        return derived.copy(
            seed = p.light.colorOrNull("primary") ?: Color(p.seed),
            container = p.light.colorOrNull("primaryContainer") ?: derived.container,
            onContainer = p.light.colorOrNull("onPrimaryContainer") ?: derived.onContainer,
            bubble = p.light.colorOrNull("userBubble") ?: derived.bubble,
            glow = p.light.colorOrNull("glowPrimary") ?: derived.glow,
            seedDark = p.dark.colorOrNull("primary") ?: p.seedDark?.let(::Color) ?: derived.seedDark,
            onSeedDark = p.dark.colorOrNull("onPrimary") ?: derived.onSeedDark,
            containerDark = p.dark.colorOrNull("primaryContainer") ?: derived.containerDark,
            onContainerDark = p.dark.colorOrNull("onPrimaryContainer") ?: derived.onContainerDark,
            bubbleDark = p.dark.colorOrNull("userBubble") ?: derived.bubbleDark,
            glowDark = p.dark.colorOrNull("glowPrimary") ?: derived.glowDark,
            tintHue = p.tintHue ?: derived.tintHue,
            tintChroma = p.tintChroma,
            haze = p.light.colorOrNull("glowSecondary") ?: derived.haze,
            hazeDark = p.dark.colorOrNull("glowSecondary") ?: derived.hazeDark,
        )
    }
    return when (config.accentSource) {
        KiyoriAccentSource.PRESET -> KiyoriAppAccent.preset(config.accentPresetId)
        KiyoriAccentSource.CUSTOM -> KiyoriAppAccent.derive(
            pick = Color(config.customAccentArgb),
            id = KiyoriAppAccent.ID_CUSTOM,
            labelZh = "自定义",
            labelEn = "Custom",
        )
        KiyoriAccentSource.WALLPAPER -> {
            val wpColor = config.wallpaperAccentArgb?.let(::Color)
            if (wpColor != null) {
                KiyoriAppAccent.derive(
                    pick = wpColor,
                    id = KiyoriAppAccent.ID_WALLPAPER,
                    labelZh = "壁纸取色",
                    labelEn = "Wallpaper",
                )
            } else {
                KiyoriAppAccent.preset(config.accentPresetId)
            }
        }
    }
}

private fun buildLightColorScheme(
    accent: KiyoriAppAccent,
    n: KiyoriNeutralTones,
): ColorScheme = lightColorScheme(
    primary = accent.seed,
    onPrimary = accent.onSeed,
    primaryContainer = accent.container,
    onPrimaryContainer = accent.onContainer,
    inversePrimary = accent.seedDark,
    secondary = n.slate,
    onSecondary = Color.White,
    secondaryContainer = n.slateContainer,
    onSecondaryContainer = n.ink,
    tertiary = Color(0xFF6B578F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFECE5FB),
    onTertiaryContainer = Color(0xFF3B2C54),
    background = n.mistLowest,
    onBackground = n.ink,
    surface = n.mistLowest,
    onSurface = n.ink,
    surfaceVariant = n.mistHigh,
    onSurfaceVariant = n.inkMuted,
    surfaceTint = Color.Transparent,
    inverseSurface = n.inverseSurface,
    inverseOnSurface = n.onInverseSurface,
    error = Color(0xFFA54743),
    onError = Color(0xFFFDF9F8),
    errorContainer = Color(0xFFFFE2E0),
    onErrorContainer = Color(0xFF642724),
    outline = n.outlineLight,
    outlineVariant = n.ruleLight,
    scrim = n.scrim,
    surfaceBright = n.mistLowest,
    surfaceDim = n.mistHighest,
    surfaceContainerLowest = n.mistLowest,
    surfaceContainerLow = n.mistLow,
    surfaceContainer = n.mistContainer,
    surfaceContainerHigh = n.mistHigh,
    surfaceContainerHighest = n.mistHighest,
    primaryFixed = accent.container,
    primaryFixedDim = accent.seedDark,
    onPrimaryFixed = accent.onContainer,
    onPrimaryFixedVariant = accent.pressed,
    secondaryFixed = n.slateContainer,
    secondaryFixedDim = n.slateLift,
    onSecondaryFixed = n.ink,
    onSecondaryFixedVariant = n.slate,
    tertiaryFixed = Color(0xFFECE5FB),
    tertiaryFixedDim = Color(0xFFBEAEDE),
    onTertiaryFixed = Color(0xFF3B2C54),
    onTertiaryFixedVariant = Color(0xFF534074),
)

private fun buildDarkColorScheme(
    accent: KiyoriAppAccent,
    n: KiyoriNeutralTones,
): ColorScheme = darkColorScheme(
    primary = accent.seedDark,
    onPrimary = accent.onSeedDark,
    primaryContainer = accent.containerDark,
    onPrimaryContainer = accent.onContainerDark,
    inversePrimary = accent.seed,
    secondary = n.slateLift,
    onSecondary = n.onSlateLift,
    secondaryContainer = Color(0xFF303847),
    onSecondaryContainer = n.paper,
    tertiary = Color(0xFFBEAEDE),
    onTertiary = Color(0xFF251C36),
    tertiaryContainer = Color(0xFF3E3451),
    onTertiaryContainer = Color(0xFFE4DDF3),
    background = n.night,
    onBackground = n.paper,
    surface = n.night,
    onSurface = n.paper,
    surfaceVariant = n.nightHigh,
    onSurfaceVariant = n.paperMuted,
    surfaceTint = Color.Transparent,
    inverseSurface = n.paper,
    inverseOnSurface = n.ink,
    error = Color(0xFFE69089),
    onError = Color(0xFF331513),
    errorContainer = Color(0xFF542C29),
    onErrorContainer = Color(0xFFF8D9D7),
    outline = n.outlineDark,
    outlineVariant = n.ruleDark,
    scrim = Color.Black,
    surfaceBright = n.nightHighest,
    surfaceDim = n.nightLowest,
    surfaceContainerLowest = n.nightLowest,
    surfaceContainerLow = n.nightLow,
    surfaceContainer = n.nightContainer,
    surfaceContainerHigh = n.nightHigh,
    surfaceContainerHighest = n.nightHighest,
    primaryFixed = accent.container,
    primaryFixedDim = accent.seedDark,
    onPrimaryFixed = accent.onContainer,
    onPrimaryFixedVariant = accent.pressed,
    secondaryFixed = n.slateContainer,
    secondaryFixedDim = n.slateLift,
    onSecondaryFixed = n.ink,
    onSecondaryFixedVariant = n.slate,
    tertiaryFixed = Color(0xFFECE5FB),
    tertiaryFixedDim = Color(0xFFBEAEDE),
    onTertiaryFixed = Color(0xFF3B2C54),
    onTertiaryFixedVariant = Color(0xFF534074),
)

private fun applyColorOverrides(
    base: ColorScheme,
    overrides: KiyoriThemeColorOverrides?,
): ColorScheme {
    if (overrides == null || overrides.isEmpty) return base
    val surfaceOverride = overrides.colorOrNull("surface")
    return base.copy(
        primary = overrides.colorOrNull("primary") ?: base.primary,
        onPrimary = overrides.colorOrNull("onPrimary") ?: base.onPrimary,
        primaryContainer = overrides.colorOrNull("primaryContainer") ?: base.primaryContainer,
        onPrimaryContainer = overrides.colorOrNull("onPrimaryContainer") ?: base.onPrimaryContainer,
        background = surfaceOverride ?: overrides.colorOrNull("backdropTop") ?: base.background,
        surface = surfaceOverride ?: base.surface,
        onSurface = overrides.colorOrNull("onSurface") ?: base.onSurface,
        onBackground = overrides.colorOrNull("onSurface") ?: base.onBackground,
        onSurfaceVariant = overrides.colorOrNull("onSurfaceVariant") ?: base.onSurfaceVariant,
        outline = overrides.colorOrNull("outline") ?: base.outline,
        outlineVariant = overrides.colorOrNull("outlineVariant") ?: base.outlineVariant,
        error = overrides.colorOrNull("danger") ?: base.error,
    )
}

private fun buildMistBackdropColors(
    isDark: Boolean,
    accent: KiyoriAppAccent,
    neutrals: KiyoriNeutralTones,
    colorScheme: ColorScheme,
    overrides: KiyoriThemeColorOverrides?,
    surfacePreset: KiyoriThemeSurfacePreset,
    pack: KiyoriThemePack?,
    reduceTransparency: Boolean,
    isDefaultMist: Boolean,
    amoledPureBlack: Boolean = false,
): KiyoriMistBackdropColors {
    val glowScale = (pack?.palette?.glowOpacity ?: 1.0).toFloat().coerceIn(0f, 1f)
    val rimScale = (pack?.surfaces?.rimOpacity ?: 1.0).toFloat().coerceIn(0f, 1f)

    val defaultMist = resolveKiyoriMistBackdropColors(isDark)
    if (isDefaultMist && surfacePreset == KiyoriThemeSurfacePreset.GLASS && !reduceTransparency && !amoledPureBlack && pack == null) {
        return defaultMist
    }

    val backdropTop = if (amoledPureBlack) {
        Color.Black
    } else {
        overrides?.colorOrNull("backdropTop")
            ?: if (isDark) neutrals.nightTop else neutrals.mistTop
    }
    val backdropBottom = if (amoledPureBlack) {
        Color.Black
    } else {
        overrides?.colorOrNull("backdropBottom")
            ?: if (isDark) neutrals.nightBottom else neutrals.mistBottom
    }
    val glowPrimaryBase = overrides?.colorOrNull("glowPrimary")
        ?: if (isDark) accent.glowDark else accent.glow
    val glowSecondaryBase = overrides?.colorOrNull("glowSecondary")
        ?: if (isDark) accent.hazeDark else accent.haze

    val glowPrimaryAlpha = (if (amoledPureBlack) 0.08f else if (isDark) 0.28f else 0.42f) * glowScale
    val glowSecondaryAlpha = (if (amoledPureBlack) 0.05f else if (isDark) 0.24f else 0.38f) * glowScale

    val baseCardOpacity = pack?.surfaces?.cardOpacity?.toFloat() ?: when (surfacePreset) {
        KiyoriThemeSurfacePreset.GLASS -> if (isDark) 0.05f else 0.62f
        KiyoriThemeSurfacePreset.PAPER -> if (isDark) 0.94f else 0.96f
        KiyoriThemeSurfacePreset.FLAT -> if (isDark) 0.88f else 0.92f
        KiyoriThemeSurfacePreset.OUTLINED -> if (isDark) 0.04f else 0.35f
        KiyoriThemeSurfacePreset.ELEVATED -> if (isDark) 0.92f else 0.96f
    }
    val effectiveCardOpacity = if (reduceTransparency) maxOf(baseCardOpacity, 0.94f) else baseCardOpacity

    val cardBaseColor = when {
        surfacePreset == KiyoriThemeSurfacePreset.GLASS || surfacePreset == KiyoriThemeSurfacePreset.OUTLINED ->
            if (isDark) Color.White else Color.White
        else -> colorScheme.surfaceContainerLow
    }

    val cardFill = overrides?.colorOrNull("cardFill") ?: cardBaseColor.copy(alpha = effectiveCardOpacity)
    val cardFallbackFill = if (isDark) colorScheme.surfaceContainerLow else colorScheme.surfaceContainerLowest
    val chromeFill = overrides?.colorOrNull("chromeFill") ?: if (reduceTransparency || surfacePreset != KiyoriThemeSurfacePreset.GLASS) {
        (if (isDark) neutrals.smoke else colorScheme.surfaceContainerLowest).copy(alpha = 0.96f)
    } else {
        (if (isDark) neutrals.smoke else Color.White).copy(alpha = if (isDark) 0.72f else 0.70f)
    }
    val chromeFallbackFill = (if (isDark) neutrals.smoke else neutrals.mistLowest).copy(alpha = 0.97f)
    val sheetFill = overrides?.colorOrNull("sheetFill") ?: if (reduceTransparency || surfacePreset != KiyoriThemeSurfacePreset.GLASS) {
        if (isDark) neutrals.sheetDark else neutrals.mistLow
    } else {
        (if (isDark) neutrals.sheetDark else neutrals.mistLow).copy(alpha = if (isDark) 0.86f else 0.82f)
    }
    val sheetFallbackFill = if (isDark) neutrals.sheetDark else neutrals.mistLow

    val hairlineAlpha = when (surfacePreset) {
        KiyoriThemeSurfacePreset.OUTLINED -> if (isDark) 0.24f else 0.20f
        KiyoriThemeSurfacePreset.PAPER -> if (isDark) 0.14f else 0.12f
        else -> if (isDark) 0.08f else 0.07f
    }
    val hairline = overrides?.colorOrNull("hairline")
        ?: (if (isDark) Color.White else neutrals.shadowInk).copy(alpha = hairlineAlpha)
    val rimAlpha = when (surfacePreset) {
        KiyoriThemeSurfacePreset.GLASS -> (if (isDark) 0.06f else 0.70f) * rimScale
        else -> 0f
    }
    val cardRim = Color.White.copy(alpha = rimAlpha)
    val chromeRim = Color.White.copy(alpha = if (surfacePreset == KiyoriThemeSurfacePreset.GLASS) (if (isDark) 0.12f else 0.85f) * rimScale else 0f)
    val pillOpacity = pack?.surfaces?.pillOpacity?.toFloat()
        ?: if (reduceTransparency) 0.90f else if (isDark) 0.06f else 0.55f

    return KiyoriMistBackdropColors(
        backdropTop = backdropTop,
        backdropBottom = backdropBottom,
        glowPrimary = glowPrimaryBase.copy(alpha = glowPrimaryAlpha),
        glowSecondary = glowSecondaryBase.copy(alpha = glowSecondaryAlpha),
        cardFill = cardFill,
        cardHairline = hairline,
        cardRim = cardRim,
        chromeFill = chromeFill,
        chromeHairline = hairline,
        chromeShadow = (if (isDark) neutrals.shadowNight else neutrals.shadowInk).copy(alpha = if (isDark) 0.35f else 0.08f),
        rowDivider = hairline,
        sunkenFill = (if (isDark) Color.White else neutrals.ink).copy(alpha = if (isDark) 0.07f else 0.05f),
        cardFallbackFill = cardFallbackFill,
        chromeFallbackFill = chromeFallbackFill,
        chromeRim = chromeRim,
        sheetFill = sheetFill,
        sheetFallbackFill = sheetFallbackFill,
        sheetHairline = hairline,
        sheetRim = chromeRim,
        pillFill = cardBaseColor.copy(alpha = pillOpacity),
        pillFallbackFill = cardFallbackFill,
        pillHairline = hairline,
        pillRim = cardRim,
    )
}

private fun buildShapes(
    cornerScale: Float,
    cornerStyle: KiyoriCornerStyle,
    cardRadiusOverride: Float?,
): Shapes {
    if (cornerScale == 1.0f && cornerStyle == KiyoriCornerStyle.SQUIRCLE && cardRadiusOverride == null) {
        return KiyoriMaterialShapes
    }
    fun shape(baseDp: Float): androidx.compose.foundation.shape.CornerBasedShape {
        val scaled = (baseDp * cornerScale).coerceIn(0f, 36f).dp
        return when (cornerStyle) {
            KiyoriCornerStyle.BEVEL -> CutCornerShape(scaled)
            KiyoriCornerStyle.SQUIRCLE, KiyoriCornerStyle.ROUND -> RoundedCornerShape(scaled)
        }
    }
    val mediumDp = cardRadiusOverride ?: 14f
    return Shapes(
        extraSmall = shape(6f),
        small = shape(10f),
        medium = shape(mediumDp),
        large = shape(20f),
        extraLarge = shape(28f),
    )
}

/** 任意功能页统一跳转至「设置 › 界面定制」唯一全局外观中心，替代冲突的局部明暗切换。 */
val LocalKiyoriOpenAppearanceSettings = staticCompositionLocalOf<(() -> Unit)?> { null }
