package com.kiyori.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriThemeEmptyStateSpec
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriSurfaceTier
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 计算两色的 WCAG 相对亮度对比度，供开关圆钮等高对比度自适应守卫使用（对齐 dsh-Go contrastRatio）。
 */
internal fun kiyoriContrastRatio(foreground: Color, background: Color): Float {
    val l1 = foreground.luminance()
    val l2 = background.luminance()
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05f) / (darker + 0.05f)
}

/**
 * 通用晨雾玻璃卡片容器（对齐 dsh-Go `GlassSurface(tier)`）：
 * - 按四级表面层级自动解析半透填充、发丝描边与顶部高光
 * - 强制 `0dp` 阴影，不依赖 M3 `surfaceTint`
 * - 显式提供 `LocalContentColor = onSurface`，防止深色模式下子文本回退黑色
 */
@Composable
fun KiyoriGlassCard(
    modifier: Modifier = Modifier,
    tier: KiyoriSurfaceTier = KiyoriSurfaceTier.CARD,
    cornerRadius: Dp = 20.dp,
    shape: Shape = when (cornerRadius) {
        20.dp -> KiyoriUiShapes.groupCard
        14.dp -> KiyoriUiShapes.card
        10.dp -> KiyoriUiShapes.small
        else -> androidx.compose.foundation.shape.RoundedCornerShape(cornerRadius)
    },
    containerColor: Color? = null,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val spec = kiyoriSurfaceTier(tier)
    val fill = containerColor ?: spec.fill
    val interaction = remember { MutableInteractionSource() }
    val interactiveModifier =
        if (onClick != null) {
            Modifier
                .kiyoriPressScale(interaction)
                .clip(shape)
                .clickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
        } else {
            Modifier.clip(shape)
        }
    val edgeModifier =
        if (borderColor != null) {
            Modifier
        } else {
            Modifier.kiyoriGlassCardEdge(cornerRadius = cornerRadius, colors = mist)
        }

    Surface(
        modifier = modifier
            .then(interactiveModifier)
            .then(edgeModifier),
        shape = shape,
        color = fill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = borderColor?.let { BorderStroke(KiyoriSurfaceTokens.outlineWidth, it) },
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content,
            )
        }
    }
}

/**
 * dsh-Go 风格开关（对齐 `dsh-Go/app/lib/ui/theme/app_theme.dart` `switchTheme`）：
 * - 开/关态始终保持等大圆钮（通过 `thumbContent` 避免 M3 关态圆钮骤缩）
 * - 开态自动检测圆钮与主色对比度：深色高亮度主色下自动切换 `onPrimary` 圆钮与主色对勾
 * - 关态使用清晰的半透中性轨道（无粗外框），禁用态整颗柔和淡化
 */
@Composable
fun KiyoriSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentColor: Color = MaterialTheme.colorScheme.primary,
) {
    KiyoriSwitchImpl(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        accentColor = accentColor,
        thumbContent = null,
        interactionSource = null,
    )
}

/** 共享开关核心实现：自定义 thumbContent 优先，否则保持 1.6 对比度检测与勾选图标。 */
@Composable
internal fun KiyoriSwitchImpl(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    thumbContent: (@Composable () -> Unit)? = null,
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val lightKnob = if (isDark) scheme.onSurface else Color.White
    val knobBlends = kiyoriContrastRatio(lightKnob, accentColor) < 1.6f
    val onKnob = if (knobBlends) scheme.onPrimary else lightKnob
    val checkTint = if (knobBlends) accentColor else (if (isDark) scheme.inversePrimary else accentColor)

    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        interactionSource = interactionSource,
        thumbContent = thumbContent ?: {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = if (checked) {
                    checkTint.copy(alpha = if (enabled) 1f else 0.5f)
                } else {
                    Color.Transparent
                },
            )
        },
        colors = SwitchDefaults.colors(
            checkedThumbColor = onKnob,
            checkedTrackColor = accentColor,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = lightKnob,
            uncheckedTrackColor = scheme.onSurface.copy(alpha = 0.22f),
            uncheckedBorderColor = Color.Transparent,
            disabledCheckedThumbColor = onKnob.copy(alpha = if (isDark) 0.5f else 0.8f),
            disabledCheckedTrackColor = accentColor.copy(alpha = 0.38f),
            disabledCheckedBorderColor = Color.Transparent,
            disabledUncheckedThumbColor = lightKnob.copy(alpha = if (isDark) 0.5f else 0.8f),
            disabledUncheckedTrackColor = scheme.onSurface.copy(alpha = 0.09f),
            disabledUncheckedBorderColor = Color.Transparent,
        ),
    )
}

/**
 * dsh-Go 晨雾玻璃精密滑块：
 * - 4dp 圆角细轨道（激活段主色、未激活段下沉玻璃填充），取消生硬的 M3 末端圆点
 * - 18dp 悬浮白色/亮色圆钮 + 0.5dp 发丝描边 + 轻投影，支持 `compact` 紧凑模式（用于播放器/工具条）
 * - 业务状态仍由调用方唯一持有，组件自动钳制输入范围避免越界异常
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KiyoriSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color? = null,
    compact: Boolean = false,
) {
    val mist = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val interaction = remember { MutableInteractionSource() }
    val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val trackInactive = inactiveTrackColor ?: if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color(0xFF1E232E).copy(alpha = 0.11f)
    }
    val thumbSize = if (compact) 14.dp else 18.dp
    val trackHeight = if (compact) 3.dp else 4.dp
    val thumbFill = if (isDark) Color.White else Color.White
    val thumbBorder = if (enabled) accentColor.copy(alpha = if (isDark) 0.35f else 0.28f) else mist.chromeHairline

    val sliderColors = SliderDefaults.colors(
        thumbColor = accentColor,
        activeTrackColor = accentColor,
        inactiveTrackColor = trackInactive,
        activeTickColor = scheme.onPrimary.copy(alpha = 0.55f),
        inactiveTickColor = scheme.onSurfaceVariant.copy(alpha = 0.35f),
        disabledThumbColor = scheme.onSurface.copy(alpha = 0.38f),
        disabledActiveTrackColor = scheme.onSurface.copy(alpha = 0.24f),
        disabledInactiveTrackColor = trackInactive.copy(alpha = 0.5f),
    )

    val sliderState = remember(valueRange, steps) {
        SliderState(value = clamped, steps = steps, trackRange = valueRange)
    }
    sliderState.value = clamped

    Slider(
        state = sliderState,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interaction,
        colors = sliderColors,
        thumb = { _ ->
            Box(
                modifier = Modifier
                    .size(thumbSize)
                    .kiyoriPressScale(interaction)
                    .shadow(
                        elevation = if (enabled) 2.dp else 0.dp,
                        shape = CircleShape,
                        ambientColor = mist.chromeShadow,
                        spotColor = mist.chromeShadow,
                    )
                    .background(
                        color = if (enabled) thumbFill else scheme.surfaceContainerHighest,
                        shape = CircleShape,
                    )
                    .then(
                        Modifier.clip(CircleShape),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.size(thumbSize),
                    shape = CircleShape,
                    color = if (enabled) thumbFill else scheme.surfaceContainerHighest,
                    border = BorderStroke(if (compact) 1.dp else 1.5.dp, thumbBorder),
                ) {
                    if (!compact) {
                        Box(contentAlignment = Alignment.Center) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(
                                        color = if (enabled) accentColor else scheme.onSurface.copy(alpha = 0.32f),
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }
                }
            }
        },
        track = { sliderState ->
            SliderDefaults.Track(
                sliderState = sliderState,
                modifier = Modifier.height(trackHeight),
                enabled = enabled,
                colors = sliderColors,
                drawStopIndicator = null,
                thumbTrackGapSize = if (compact) 0.dp else 4.dp,
            )
        },
    )
}

/**
 * 通用滑块配置行（可用于工具箱抽屉、阅读器、播放器与工作台）：
 * 左侧标题与说明，右侧等宽数字胶囊与可选重置键，底部挂载统一 [KiyoriSlider]。
 */
@Composable
fun KiyoriSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    description: String = "",
    onValueChangeFinished: ((Float) -> Unit)? = null,
    steps: Int = 0,
    enabled: Boolean = true,
    defaultValue: Float? = null,
    onReset: (() -> Unit)? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val latestValue by rememberUpdatedState(value)
    val latestRange by rememberUpdatedState(valueRange)
    val latestFinished by rememberUpdatedState(onValueChangeFinished)
    val canReset = defaultValue != null && onReset != null && enabled && abs(value - defaultValue) > 0.005f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 6.dp else 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = title,
                    style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (description.isNotBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = accentColor.copy(alpha = 0.12f),
                ) {
                    Text(
                        text = valueLabel,
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                if (canReset) {
                    IconButton(
                        onClick = { onReset?.invoke() },
                        modifier = Modifier.size(if (compact) 36.dp else 44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RestartAlt,
                            contentDescription = stringResource(R.string.reset_to_default),
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(if (compact) 2.dp else 4.dp))
        KiyoriSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = {
                latestFinished?.invoke(latestValue.coerceIn(latestRange.start, latestRange.endInclusive))
            },
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            accentColor = accentColor,
            compact = compact,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 统一悬浮晨雾顶栏（对齐 dsh-Go 透明悬浮顶栏 + 滚动羽化遮罩）：
 * 适用于文档、音乐、语音、题库、剪辑、知识库等全应用工具与二级页面。
 */
@Composable
fun KiyoriFloatingTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backContentDescription: String = stringResource(R.string.back),
    backEnabled: Boolean = true,
    navigationIcon: ImageVector = Icons.AutoMirrored.Filled.ArrowBack,
    scrollVeilAlpha: Float = 0f,
    windowInsets: WindowInsets = WindowInsets.statusBars,
    centerTitle: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier = modifier.fillMaxWidth()) {
        if (scrollVeilAlpha > 0.005f) {
            KiyoriEdgeFadeVeil(
                alpha = scrollVeilAlpha,
                height = 72.dp,
                modifier = Modifier.matchParentSize(),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(windowInsets)
                .heightIn(min = 56.dp)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (onBack != null) {
                KiyoriGlassIconButton(
                    icon = navigationIcon,
                    contentDescription = backContentDescription,
                    onClick = onBack,
                    enabled = backEnabled,
                )
            } else {
                Spacer(Modifier.width(6.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = if (centerTitle) Alignment.CenterHorizontally else Alignment.Start,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                content = actions,
            )
        }
    }
}

/**
 * 统一分组外置标题（对齐 dsh-Go `groupTitleStyle`）。
 */
@Composable
fun KiyoriSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        trailing?.invoke()
    }
}

internal data class KiyoriResolvedEmptyStatePresentation(
    val title: String,
    val message: String?,
    val heroStyle: String,
    val heroGlyph: String?,
    val heroScale: Float,
    val useReadingFontForTitle: Boolean,
    val compact: Boolean,
)

internal fun resolveKiyoriEmptyStatePresentation(
    callerTitle: String,
    callerMessage: String?,
    callerCompact: Boolean,
    packEmptyState: KiyoriThemeEmptyStateSpec?,
    languageCode: String?,
    usePackHero: Boolean = true,
    usePackCopyFallback: Boolean = true,
    globalCompactDensity: Boolean = false,
): KiyoriResolvedEmptyStatePresentation {
    val packGreeting = if (usePackCopyFallback) packEmptyState?.greeting?.resolve(languageCode) else null
    val packSubtitle = if (usePackCopyFallback) packEmptyState?.subtitle?.resolve(languageCode) else null
    val usedPackGreeting = callerTitle.isBlank() && !packGreeting.isNullOrBlank()
    val effectiveTitle = when {
        callerTitle.isNotBlank() -> callerTitle
        !packGreeting.isNullOrBlank() -> packGreeting
        else -> ""
    }
    val effectiveMessage = when {
        !callerMessage.isNullOrBlank() -> callerMessage
        callerTitle.isBlank() && !packSubtitle.isNullOrBlank() -> packSubtitle
        else -> null
    }
    val effectiveHeroStyle = if (usePackHero && packEmptyState != null) packEmptyState.heroStyle else "badge"
    val effectiveHeroGlyph = if (usePackHero) packEmptyState?.heroGlyph?.takeIf { it.isNotBlank() } else null
    val effectiveHeroScale = if (usePackHero && packEmptyState != null) {
        packEmptyState.heroScale.toFloat().coerceIn(0.6f, 2.0f)
    } else {
        1f
    }
    return KiyoriResolvedEmptyStatePresentation(
        title = effectiveTitle,
        message = effectiveMessage,
        heroStyle = effectiveHeroStyle,
        heroGlyph = effectiveHeroGlyph,
        heroScale = effectiveHeroScale,
        useReadingFontForTitle = usedPackGreeting && packEmptyState?.useReadingFontForGreeting == true,
        compact = callerCompact || globalCompactDensity || packEmptyState?.layout == "compact",
    )
}

/**
 * 统一空状态与加载失败视图（对齐 dsh-Go `EmptyView`）：
 * 柔和圆形玻璃图标徽章 + 单行标题 + 可选简短说明 + 至多一个主操作按钮；
 * 接入当前生效主题包的 `emptyState`（`greeting`、`subtitle`、`heroGlyph`、`heroStyle`）而不覆盖调用方显式文案。
 */
@Composable
fun KiyoriEmptyState(
    title: String = "",
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    message: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    compact: Boolean = false,
    usePackHero: Boolean = true,
    usePackCopyFallback: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val toneColors = tone.resolveColors()
    val mist = kiyoriMistBackdropColors()
    val resolvedAppearance = LocalKiyoriResolvedAppearance.current
    val configuration = LocalConfiguration.current
    val languageCode = configuration.locales.takeIf { !it.isEmpty }?.get(0)?.language
    val presentation = resolveKiyoriEmptyStatePresentation(
        callerTitle = title,
        callerMessage = message,
        callerCompact = compact,
        packEmptyState = resolvedAppearance?.activePack?.emptyState,
        languageCode = languageCode,
        usePackHero = usePackHero,
        usePackCopyFallback = usePackCopyFallback,
        globalCompactDensity = resolvedAppearance?.config?.compactDensity == true,
    )
    val effectiveCompact = presentation.compact
    val baseBadgeSize = if (effectiveCompact) 46.dp else 58.dp
    val heroBadgeSize = (baseBadgeSize * presentation.heroScale).coerceIn(36.dp, 88.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (effectiveCompact) 20.dp else 32.dp,
                vertical = if (effectiveCompact) 20.dp else 36.dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (effectiveCompact) 8.dp else 12.dp),
    ) {
        when {
            presentation.heroStyle == "hidden" -> Unit
            presentation.heroStyle == "seal" && !presentation.heroGlyph.isNullOrBlank() -> {
                Surface(
                    modifier = Modifier.size(heroBadgeSize),
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.primaryContainer.copy(alpha = 0.78f),
                    border = BorderStroke(1.5.dp, scheme.primary.copy(alpha = 0.75f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = presentation.heroGlyph,
                            style = if (effectiveCompact) {
                                MaterialTheme.typography.titleMedium
                            } else {
                                MaterialTheme.typography.headlineSmall
                            }.copy(
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = scheme.primary,
                            maxLines = 1,
                        )
                    }
                }
            }
            presentation.heroStyle == "glyph" && !presentation.heroGlyph.isNullOrBlank() -> {
                val glyph = presentation.heroGlyph
                val isAsciiGlyph = glyph.all { it.code in 0x20..0x7E }
                Surface(
                    modifier = Modifier.size(heroBadgeSize),
                    shape = CircleShape,
                    color = toneColors.container,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = glyph,
                            style = if (effectiveCompact) {
                                MaterialTheme.typography.titleMedium
                            } else {
                                MaterialTheme.typography.titleLarge
                            }.copy(
                                fontFamily = if (isAsciiGlyph) FontFamily.Monospace else FontFamily.Serif,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = toneColors.icon,
                            maxLines = 1,
                        )
                    }
                }
            }
            icon != null -> {
                val badgeStyle = resolveIconBadgeStyle(colors = toneColors, enabled = true)
                Surface(
                    modifier = Modifier.size(heroBadgeSize),
                    shape = CircleShape,
                    color = badgeStyle.containerColor,
                    border = badgeStyle.border ?: BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(if (effectiveCompact) 22.dp else 28.dp),
                            tint = badgeStyle.iconTint,
                        )
                    }
                }
            }
            !presentation.heroGlyph.isNullOrBlank() -> {
                Surface(
                    modifier = Modifier.size(heroBadgeSize),
                    shape = CircleShape,
                    color = toneColors.container,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = presentation.heroGlyph,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = toneColors.icon,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        if (presentation.title.isNotBlank()) {
            val baseTitleStyle = if (effectiveCompact) {
                MaterialTheme.typography.titleSmall
            } else {
                MaterialTheme.typography.titleMedium
            }
            Text(
                text = presentation.title,
                style = if (presentation.useReadingFontForTitle) {
                    baseTitleStyle.copy(fontFamily = FontFamily.Serif)
                } else {
                    baseTitleStyle
                },
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }
        if (!presentation.message.isNullOrBlank()) {
            Text(
                text = presentation.message,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(Modifier.height(2.dp))
            FilledTonalButton(
                onClick = onAction,
                shape = KiyoriUiShapes.pill,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * 统一语义状态胶囊（对齐 dsh-Go `StatusChip`）：
 * 轻容器底色 + 0.5dp 发丝线 + 可选圆点 + 等宽数字排版。
 */
@Composable
fun KiyoriStatusChip(
    text: String,
    modifier: Modifier = Modifier,
    tone: KiyoriSemanticTone? = null,
    showDot: Boolean = false,
    icon: ImageVector? = null,
) {
    val mist = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    val toneColors = tone?.resolveColors()
    val container = toneColors?.container ?: mist.pillFill
    val content = toneColors?.icon ?: scheme.onSurfaceVariant
    val border = toneColors?.icon?.copy(alpha = 0.22f) ?: mist.pillHairline

    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.pill,
        color = container,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(content, CircleShape),
                )
            }
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = content,
                )
            }
            Text(
                text = text,
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                fontWeight = FontWeight.SemiBold,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 统一可选筛选胶囊（对齐 dsh-Go `CapsuleChip`）：
 * 未选中采用晨雾玻璃胶囊 + 0.5dp 发丝描边，选中态柔和过渡到 `primaryContainer` + `onPrimaryContainer`。
 */
@Composable
fun KiyoriCapsuleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    compact: Boolean = false,
) {
    val mist = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else mist.pillFill,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "capsuleChipBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "capsuleChipFg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) scheme.primary.copy(alpha = 0.28f) else mist.pillHairline,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "capsuleChipBorder",
    )

    // 外层保底 48dp 垂直触控区与选中语义，内层呈现 34dp/38dp 精致晨雾胶囊
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(KiyoriUiShapes.pill)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .alpha(if (enabled) 1f else 0.45f),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .kiyoriPressScale(interaction)
                .defaultMinSize(minHeight = if (compact) 34.dp else 38.dp)
                .clip(KiyoriUiShapes.pill)
                .indication(interaction, ripple()),
            shape = KiyoriUiShapes.pill,
            color = bg,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, border),
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = if (compact) 11.dp else 14.dp,
                    vertical = if (compact) 6.dp else 8.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = fg,
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 统一页内提示/风险横幅（对齐 dsh-Go `BriefNotice` / `RiskNotice`）。
 */
@Composable
fun KiyoriInlineNotice(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    icon: ImageVector? = null,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val toneColors = tone.resolveColors()

    KiyoriGlassCard(
        modifier = modifier.fillMaxWidth(),
        tier = KiyoriSurfaceTier.CARD,
        cornerRadius = 16.dp,
        containerColor = toneColors.container.copy(alpha = 0.65f),
        borderColor = toneColors.icon.copy(alpha = 0.22f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .background(toneColors.icon.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = toneColors.icon,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
                if (!message.isNullOrBlank()) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (!actionLabel.isNullOrBlank() && onAction != null) {
                    TextButton(
                        onClick = onAction,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = toneColors.icon),
                    ) {
                        Text(actionLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (onDismiss != null) {
                KiyoriSheetIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close),
                    onClick = onDismiss,
                )
            }
        }
    }
}

/**
 * 弹层标题行圆形小钮（对齐 dsh-Go `SheetIconButton`）：
 * 32dp 柔和淡圆底 + 18dp 图标，包裹在 44dp 触控区内。
 */
@Composable
fun KiyoriSheetIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(44.dp)
            .kiyoriPressScale(interaction)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(
                    color = scheme.onSurface.copy(alpha = if (isDark) 0.10f else 0.06f),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (enabled) tint else tint.copy(alpha = 0.38f),
            )
        }
    }
}

/**
 * 统一弹层标题行（对齐 dsh-Go `SheetTitleBar`）：
 * 20dp 左右对齐，支持左侧主标题 + 可选副标题 + 右侧操作键与 32dp 圆形关闭键。
 */
@Composable
fun KiyoriSheetHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClose: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = if (onClose != null) 14.dp else 20.dp, top = 2.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
        if (onClose != null) {
            KiyoriSheetIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.close),
                onClick = onClose,
            )
        }
    }
}

/**
 * 统一弹层/列表操作行（对齐 dsh-Go `ListPageRow`）：
 * 支持前导图标、主副文案、尾部徽章/箭头/勾选、危险色与禁用态。
 */
@Composable
fun KiyoriSheetActionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone? = null,
    selected: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
    showChevron: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val titleColor = when {
        destructive -> scheme.error
        selected -> scheme.primary
        else -> scheme.onSurface
    }
    val iconColor = when {
        destructive -> scheme.error
        selected -> scheme.primary
        iconTone != null -> iconTone.resolveColors().icon
        else -> scheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            if (iconTone != null && !destructive) {
                KiyoriSemanticIconBadge(
                    imageVector = icon,
                    tone = iconTone,
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                    shape = CircleShape,
                    toneIsAuthoritative = true,
                )
            } else {
                Box(
                    modifier = Modifier.size(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = iconColor,
                    )
                }
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = scheme.primary,
            )
        } else if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = scheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 统一主操作圆角按钮（对齐 dsh-Go `filledButtonTheme`：14dp 连续圆角、0dp 阴影、最小高度 48dp）。
 */
@Composable
fun KiyoriPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    destructive: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = KiyoriUiShapes.control,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors = if (destructive) {
            ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)
        } else {
            ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary)
        },
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}
