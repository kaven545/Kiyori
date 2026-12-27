package com.kiyori.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriFloatingLiquidGlass
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import kotlin.math.roundToInt

/** Only the overview row is an action. Detail content may contain independently clickable children. */
@Composable
internal fun KiyoriOverviewCard(
    title: String,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    summary: @Composable ColumnScope.() -> Unit,
) {
    KiyoriDshOverviewCard(
        leading = leading,
        title = title,
        modifier = modifier,
        onClick = onClick,
        summary = summary,
    )
}

/** 卡片包裹式详情页摘要主视觉卡（区别于无卡外壳的通用 [KiyoriPageHero]）。 */
@Composable
internal fun KiyoriHeroSummaryCard(
    title: String,
    subtitle: String,
    leading: @Composable () -> Unit,
    status: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: @Composable ColumnScope.() -> Unit,
) {
    KiyoriSettingsGroupCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                leading()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold)
                    status()
                    if (subtitle.isNotBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            supportingContent()
        }
    }
}

internal data class KiyoriSegmentedOption<T>(
    val value: T,
    val label: String,
)

@Composable
internal fun <T> KiyoriSegmentedPill(
    options: List<KiyoriSegmentedOption<T>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    KiyoriSegmentedPill(
        segments = options.map { it.value to it.label },
        selected = selectedValue,
        enabled = enabled,
        onSelect = onSelect,
        modifier = modifier,
    )
}

/**
 * 胶囊分段控件（对标 dsh-Go `SegmentedPill`）：
 * - 统一 3dp 同心内边距 + 平滑滑动胶囊滑块（支持点按与水平拖拽吸附，RTL 安全）
 * - 48dp 最小触控高度，随系统大字号自然增高，避免裁切
 * - 选中值始终由调用方拥有，组件本身不复制业务状态
 */
@Composable
internal fun <T> KiyoriSegmentedPill(
    segments: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    badge: ((T) -> Boolean)? = null,
    dragEnabled: Boolean = true,
    glass: Boolean = false,
    compactLabels: Boolean = false,
) {
    if (segments.isEmpty()) return
    val density = LocalDensity.current
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val reducedMotion = rememberKiyoriReducedMotion()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val available = (maxWidth - 6.dp) / segments.size
        fun labelWidth(style: androidx.compose.ui.text.TextStyle) = with(density) {
            val bold = style.copy(fontWeight = FontWeight.SemiBold)
            segments.maxOf { measurer.measure(it.second, bold, softWrap = false).size.width }.toDp()
        }
        val compact = compactLabels || labelWidth(MaterialTheme.typography.labelLarge) + 12.dp > available
        val required = if (compact) labelWidth(MaterialTheme.typography.labelMedium) + 8.dp else 48.dp
        val slot = maxOf(48.dp, required, if (constraints.hasBoundedWidth) available else 0.dp)
        val overflow = slot > available
        val scroll = rememberScrollState()
        val selectedIndex = segments.indexOfFirst { it.first == selected }
        val viewport = maxWidth
        androidx.compose.runtime.LaunchedEffect(selectedIndex, slot, viewport, density, overflow) {
            if (overflow && selectedIndex >= 0) {
                val target = with(density) { (slot * (selectedIndex + 0.5f) + 3.dp - viewport / 2).roundToPx() }
                if (reducedMotion) scroll.scrollTo(target.coerceAtLeast(0))
                else scroll.animateScrollTo(target.coerceAtLeast(0))
            }
        }
        // 同一横向手势只交给滚动容器或滑块其中之一。
        Box(if (overflow) Modifier.horizontalScroll(scroll) else Modifier) {
            SegmentedTrack(segments, selected, enabled, onSelect,
                Modifier.width(slot * segments.size + 6.dp), badge, dragEnabled && !overflow, glass, compact)
        }
    }
}

@Composable
private fun <T> SegmentedTrack(
    segments: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelect: (T) -> Unit,
    modifier: Modifier,
    badge: ((T) -> Boolean)?,
    dragEnabled: Boolean,
    glass: Boolean,
    compactLabels: Boolean,
) {
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val inset = 3.dp
    val rawSelectedIndex = segments.indexOfFirst { it.first == selected }
    val selectedIndex = rawSelectedIndex.coerceAtLeast(0)
    val thumbFill = if (isDark) Color.White.copy(alpha = 0.20f) else Color.White
    val layoutDirection = LocalLayoutDirection.current
    val density = LocalDensity.current

    var dragOffsetPx by remember(segments.size) { mutableStateOf<Float?>(null) }
    val appearance = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current?.config
    val useGlass = glass && appearance?.liquidGlass?.enabled != false && appearance?.reduceTransparency != true
    val track = if (useGlass) {
        Modifier.kiyoriFloatingLiquidGlass(CircleShape, mist.chromeFallbackFill, shadowElevation = 3.dp)
    } else Modifier

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(track)
            .alpha(if (enabled) 1f else 0.5f),
        shape = KiyoriUiShapes.pill,
        color = if (useGlass) Color.Transparent else mist.sunkenFill,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(inset)
                .heightIn(min = 48.dp)
                .pointerInput(enabled, dragEnabled, segments, selectedIndex, layoutDirection) {
                    if (!enabled || !dragEnabled || segments.size < 2) return@pointerInput
                    val segWidthPx = size.width.toFloat() / segments.size
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragOffsetPx = selectedIndex * segWidthPx
                        },
                        onDragCancel = {
                            dragOffsetPx = null
                        },
                        onDragEnd = {
                            val currentPx = dragOffsetPx
                            dragOffsetPx = null
                            if (currentPx != null && segWidthPx > 0f) {
                                val targetIndex = (currentPx / segWidthPx)
                                    .roundToInt()
                                    .coerceIn(0, segments.lastIndex)
                                val targetValue = segments[targetIndex].first
                                if (targetValue != selected) {
                                    onSelect(targetValue)
                                }
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val signedDelta = if (layoutDirection == LayoutDirection.Rtl) -dragAmount else dragAmount
                            val maxOffset = (segments.size - 1) * segWidthPx
                            val base = dragOffsetPx ?: (selectedIndex * segWidthPx)
                            dragOffsetPx = (base + signedDelta).coerceIn(0f, maxOffset)
                        },
                    )
                },
        ) {
            val count = segments.size
            val segmentWidth = maxWidth / count
            val segWidthPx = with(density) { segmentWidth.toPx() }
            val activeIndex = dragOffsetPx?.let { px ->
                if (segWidthPx > 0f) (px / segWidthPx).roundToInt().coerceIn(0, count - 1) else selectedIndex
            } ?: selectedIndex

            val targetOffsetDp = dragOffsetPx?.let { px ->
                with(density) { px.toDp() }
            } ?: (segmentWidth * selectedIndex)

            val animatedOffset by animateDpAsState(
                targetValue = targetOffsetDp,
                animationSpec = if (dragOffsetPx != null) {
                    snap()
                } else {
                    KiyoriMotion.standardEffectsSpec(reducedMotion)
                },
                label = "segmentedPillThumbOffset",
            )

            // 滑动胶囊滑块
            if (rawSelectedIndex >= 0 || dragOffsetPx != null) {
                Box(
                    modifier = Modifier
                        .matchParentSize(),
                ) {
                    Surface(
                        modifier = Modifier
                            .offset(x = animatedOffset)
                            .width(segmentWidth)
                            .fillMaxHeight()
                            .then(
                                if (!isDark) {
                                    Modifier.shadow(
                                        elevation = 2.dp,
                                        shape = KiyoriUiShapes.pill,
                                        ambientColor = mist.chromeShadow,
                                        spotColor = mist.chromeShadow,
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                        shape = KiyoriUiShapes.pill,
                        color = thumbFill,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                    ) {}
                }
            }

            // 文本与可访问性交互槽（每个槽位保持 48dp 最小触控高度）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                segments.forEachIndexed { index, (value, label) ->
                    val isCurrent = (rawSelectedIndex >= 0 || dragOffsetPx != null) && index == activeIndex
                    val textColor by animateColorAsState(
                        targetValue = if (isCurrent) scheme.onSurface else scheme.onSurfaceVariant,
                        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                        label = "segmentedPillLabelColor",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(KiyoriUiShapes.pill)
                            .selectable(
                                selected = value == selected,
                                enabled = enabled,
                                role = Role.RadioButton,
                            ) {
                                if (value != selected) onSelect(value)
                            }
                            .padding(horizontal = if (compactLabels) 4.dp else 6.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = if (compactLabels) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = textColor,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    if (badge?.invoke(value) == true) {
                        Box(Modifier.align(Alignment.TopEnd).size(6.dp).background(scheme.primary, CircleShape))
                    }
                    }
                }
            }
        }
    }
}

/**
 * 悬浮玻璃圆形顶栏按钮（对标 dsh-Go `GlassIconButton`）：
 * 40dp 视觉圆钮包裹在 48dp 最小触控目标内，带晨雾发丝描边、微投影、90ms 按压缩放、
 * 主题自动调和图标墨色与长按悬浮名称提示（Tooltip）。
 */
@Composable
internal fun KiyoriGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = com.kiyori.design.theme.kiyoriTopBarIconPrimary(),
    iconSize: Dp = com.kiyori.design.theme.KiyoriTopBarGeometry.icon.dp,
    visualSize: Dp = 40.dp,
    badge: (@Composable () -> Unit)? = null,
) {
    val mist = kiyoriMistBackdropColors()
    val source = remember { MutableInteractionSource() }
    KiyoriActionTooltip(contentDescription) {
        Box(
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .size(48.dp)
                .kiyoriPressScale(source)
                .clip(CircleShape)
                .clickable(
                    interactionSource = source,
                    indication = ripple(bounded = true),
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics { this.contentDescription = contentDescription },
            contentAlignment = Alignment.Center,
        ) {
            val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
            val glassConfig = resolved?.config?.liquidGlass ?: com.kiyori.design.theme.KiyoriLiquidGlassConfig()
            val useLiquidGlass = glassConfig.enabled && resolved?.config?.reduceTransparency != true
            val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
            if (useLiquidGlass) {
                Box(
                    modifier = Modifier
                        .size(visualSize)
                        .kiyoriFloatingLiquidGlass(
                            shape = CircleShape,
                            containerColor = if (isDark) mist.cardFallbackFill else Color.White,
                            glassConfig = glassConfig,
                            shadowElevation = 3.dp,
                            borderWidth = KiyoriSurfaceTokens.outlineWidth,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(iconSize),
                        tint = if (enabled) tint else tint.copy(alpha = 0.38f),
                    )
                }
            } else {
                Surface(
                    modifier = Modifier
                        .size(visualSize)
                        .shadow(
                            elevation = 2.dp,
                            shape = CircleShape,
                            ambientColor = mist.chromeShadow,
                            spotColor = mist.chromeShadow,
                        ),
                    shape = CircleShape,
                    color = mist.chromeFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(iconSize),
                            tint = if (enabled) tint else tint.copy(alpha = 0.38f),
                        )
                    }
                }
            }
            if (badge != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = 4.dp),
                ) {
                    badge()
                }
            }
        }
    }
}

/**
 * 全站统一液态磨砂玻璃悬浮操作按钮（圆形 FAB，规范 A）：
 * 液态玻璃开启时自动与顶栏/底栏共用同一光学引擎与 0.45dp 极细切边；关闭时退回柔和主题容器。
 */
@Composable
internal fun KiyoriLiquidGlassFab(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 56.dp,
    iconSize: Dp = 24.dp,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    val mist = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
    val glassConfig = resolved?.config?.liquidGlass ?: com.kiyori.design.theme.KiyoriLiquidGlassConfig()
    val useLiquidGlass = glassConfig.enabled && resolved?.config?.reduceTransparency != true
    val source = remember { MutableInteractionSource() }

    // align / offset 必须交给父布局的直接子项，Tooltip 有自己的布局节点。
    Box(modifier = modifier.size(size.coerceAtLeast(48.dp)), contentAlignment = Alignment.Center) {
        KiyoriActionTooltip(contentDescription) {
            if (useLiquidGlass) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .kiyoriPressScale(source)
                        .kiyoriFloatingLiquidGlass(
                            shape = CircleShape,
                            containerColor = if (isDark) mist.cardFallbackFill else Color.White,
                            glassConfig = glassConfig,
                            shadowElevation = 10.dp,
                            borderWidth = 0.5.dp,
                        )
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = source,
                            indication = ripple(bounded = true, color = tint),
                            enabled = enabled,
                            role = Role.Button,
                            onClick = onClick,
                        )
                        .semantics { this.contentDescription = contentDescription },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(iconSize),
                        tint = if (enabled) tint else tint.copy(alpha = 0.38f),
                    )
                }
            } else {
                Surface(
                    onClick = onClick,
                    enabled = enabled,
                    interactionSource = source,
                    modifier = Modifier
                        .fillMaxSize()
                        .kiyoriPressScale(source)
                        .semantics { this.contentDescription = contentDescription },
                    shape = CircleShape,
                    color = scheme.primaryContainer,
                    contentColor = scheme.onPrimaryContainer,
                    tonalElevation = 2.dp,
                    shadowElevation = 4.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 全站统一液态磨砂玻璃扩展悬浮按钮（胶囊 Extended FAB，规范 A）。
 */
@Composable
internal fun KiyoriLiquidGlassExtendedFab(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    val mist = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
    val glassConfig = resolved?.config?.liquidGlass ?: com.kiyori.design.theme.KiyoriLiquidGlassConfig()
    val useLiquidGlass = glassConfig.enabled && resolved?.config?.reduceTransparency != true
    val source = remember { MutableInteractionSource() }

    if (useLiquidGlass) {
        Box(
            modifier = modifier
                .heightIn(min = 52.dp)
                .kiyoriPressScale(source)
                .kiyoriFloatingLiquidGlass(
                    shape = CircleShape,
                    containerColor = if (isDark) mist.cardFallbackFill else Color.White,
                    glassConfig = glassConfig,
                    shadowElevation = 10.dp,
                    borderWidth = 0.5.dp,
                )
                .clip(CircleShape)
                .clickable(
                    interactionSource = source,
                    indication = ripple(bounded = true, color = tint),
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = 18.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (enabled) tint else tint.copy(alpha = 0.38f),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    } else {
        Surface(
            onClick = onClick,
            enabled = enabled,
            interactionSource = source,
            modifier = modifier
                .heightIn(min = 52.dp)
                .kiyoriPressScale(source),
            shape = CircleShape,
            color = scheme.primaryContainer,
            contentColor = scheme.onPrimaryContainer,
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 顶缘羽化晨雾遮罩（对标 dsh-Go `BackdropVeil.top`）：
 * 滚动内容经过透明悬浮顶栏时柔和遮蔽正文，避免悬浮标题与正文文字叠在一起。
 */
@Composable
internal fun KiyoriEdgeFadeVeil(
    alpha: Float,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val clamped = alpha.coerceIn(0f, 1f)
    if (clamped <= 0.005f) return
    val mist = kiyoriMistBackdropColors()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(
                Brush.verticalGradient(
                    0.0f to mist.backdropTop.copy(alpha = 0.94f * clamped),
                    0.72f to mist.backdropTop.copy(alpha = 0.78f * clamped),
                    1.0f to Color.Transparent,
                ),
            ),
    )
}
