package com.kiyori.ui.components

import android.content.ClipData
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 拆分 [KiyoriPageHero] 中的指标值与单位（移植自 dsh-Go `HeroStat._numberThenUnit`）：
 * - `"12 分钟"` -> `("12", " 分钟")`
 * - `"85%"` -> `("85", "%")`
 * - `"1.2 GB"` -> `("1.2", " GB")`
 * - 纯数字 `"34"` 或版本号 `"0.2.1-rc.2"` 保持整体返回 `null` 单位。
 */
internal fun kiyoriSplitHeroValueUnit(raw: String): Pair<String, String?> {
    val trimmed = raw.trim()
    val match = HERO_NUMBER_THEN_UNIT.matchEntire(trimmed) ?: return trimmed to null
    return match.groupValues[1] to (match.groupValues[2] + match.groupValues[3])
}

private val HERO_NUMBER_THEN_UNIT = Regex("""^([0-9][0-9.,:]*)(\s*)([^0-9\s.,:+\-].*)$""")

private val IDENTITY_PALETTE_DARK: List<Pair<Color, Color>> = listOf(
    Color(0xFF1F3554) to Color(0xFF93C5FD),
    Color(0xFF1A3A32) to Color(0xFF6EE7B7),
    Color(0xFF3E2C1A) to Color(0xFFFCD34D),
    Color(0xFF36254D) to Color(0xFFD8B4FE),
    Color(0xFF422335) to Color(0xFFF9A8D4),
    Color(0xFF193944) to Color(0xFF67E8F9),
    Color(0xFF3E2326) to Color(0xFFFCA5A5),
    Color(0xFF283447) to Color(0xFFCBD5E1),
)

private val IDENTITY_PALETTE_LIGHT: List<Pair<Color, Color>> = listOf(
    Color(0xFFE4EEFF) to Color(0xFF1D4ED8),
    Color(0xFFDDF6EC) to Color(0xFF047857),
    Color(0xFFFEF0D4) to Color(0xFFB45309),
    Color(0xFFF0E6FF) to Color(0xFF6D28D9),
    Color(0xFFFDE6F1) to Color(0xFFBE185D),
    Color(0xFFDDF5FA) to Color(0xFF0E7490),
    Color(0xFFFEE7E7) to Color(0xFFB91C1C),
    Color(0xFFE9EDF5) to Color(0xFF334155),
)

private val IDENTITY_STRIP_PREFIXES = listOf(
    "kiyori-plugin-",
    "kiyori-",
    "dsh-plugin-",
    "dsh-",
    "mcp-server-",
    "mcp-",
)

/**
 * 确定性身份色调索引（移植自 dsh-Go `DshColors.identityIndex`）：
 * 相同包名/标识始终映射到同一柔和色板，无图片时提供稳定、高辨识度的首字方徽章。
 */
internal fun kiyoriIdentityPaletteIndex(identity: String, paletteSize: Int = 8): Int {
    if (paletteSize <= 0) return 0
    var hash = 0x811C9DC5.toInt()
    for (ch in identity) {
        hash = hash xor ch.code
        hash *= 0x01000193
    }
    return ((hash and 0x7FFFFFFF) % paletteSize)
}

/**
 * 提取扩展/包名的展示首字（去除命名空间与常见前缀，对齐 dsh-Go `PluginAvatar._bareName`）。
 */
internal fun kiyoriIdentityInitial(identity: String, title: String? = null): String {
    val candidate = title?.trim()?.takeIf { it.isNotEmpty() } ?: run {
        var bare = identity.substringAfterLast('/')
        for (prefix in IDENTITY_STRIP_PREFIXES) {
            if (bare.startsWith(prefix, ignoreCase = true) && bare.length > prefix.length) {
                bare = bare.substring(prefix.length)
                break
            }
        }
        bare.trim()
    }
    if (candidate.isEmpty()) return "K"
    val cp = candidate.codePointAt(0)
    return String(Character.toChars(cp)).uppercase()
}

@Immutable
data class KiyoriHeroStatData(
    val value: String,
    val label: String,
)

@Immutable
data class KiyoriActionStripItem(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val tone: KiyoriSemanticTone? = null,
    val selected: Boolean = false,
)

/**
 * 语义圆点状态标记（移植自 dsh-Go `StatusDot`）。
 */
@Composable
fun KiyoriStatusDot(
    tone: KiyoriSemanticTone,
    modifier: Modifier = Modifier,
    size: Dp = 7.dp,
) {
    KiyoriStatusDot(
        color = tone.resolveColors().icon,
        modifier = modifier,
        size = size,
    )
}

/**
 * 显式颜色圆点状态标记（用于无语义色板映射的中性/停用态）。
 */
@Composable
fun KiyoriStatusDot(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 7.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .background(color, CircleShape),
    )
}

/**
 * 枢纽页顶部的概览卡外壳（移植自 dsh-Go `OverviewCard` + `OverviewFooter`）：
 * - 52dp 左侧图形位 + 主副标题/自定义摘要区 + 右侧开关或光学右移 3dp 的箭头
 * - 可点击卡体带 90ms 按压缩放反馈与可选语义标签
 * - 可选 0.5dp 细分隔线 + 底部状态条（可点击时保底 48dp 触控高度，状态圆点对齐 52dp 图形位中线）
 */
@Composable
fun KiyoriDshOverviewCard(
    leading: @Composable () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    summary: (@Composable ColumnScope.() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    semanticLabel: String? = null,
    footerTone: KiyoriSemanticTone? = null,
    footerText: String? = null,
    onFooterClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val headInteraction = remember { MutableInteractionSource() }
    val footerInteraction = remember { MutableInteractionSource() }

    KiyoriGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.kiyoriPressScale(headInteraction) else Modifier),
        tier = KiyoriSurfaceTier.CARD,
        cornerRadius = 20.dp,
    ) {
        val headModifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = headInteraction,
                        indication = ripple(),
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (!semanticLabel.isNullOrBlank()) {
                    Modifier.semantics(mergeDescendants = true) {
                        contentDescription = semanticLabel
                    }
                } else {
                    Modifier
                },
            )
        Row(
            modifier = headModifier.padding(start = 16.dp, top = 16.dp, end = 12.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(52.dp),
                contentAlignment = Alignment.Center,
            ) {
                leading()
            }
            Spacer(Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (summary != null) 5.dp else 2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodyMedium),
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                summary?.invoke(this)
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            } else if (onClick != null) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier
                        .offset(x = 3.dp)
                        .size(20.dp),
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                )
            }
        }

        if (!footerText.isNullOrBlank()) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.cardHairline,
            )
            val footMod = if (onFooterClick != null) {
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = footerInteraction,
                        indication = ripple(),
                        role = Role.Button,
                        onClick = onFooterClick,
                    )
            } else {
                Modifier.fillMaxWidth()
            }
            Row(
                modifier = footMod
                    .heightIn(min = if (onFooterClick != null) 48.dp else 44.dp)
                    .padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.width(52.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    KiyoriStatusDot(tone = footerTone ?: KiyoriSemanticTone.BLUE)
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    text = footerText,
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodySmall),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (onFooterClick != null) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier
                            .offset(x = 3.dp)
                            .size(18.dp),
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                }
            }
        }
    }
}

/**
 * 详情页与域枢纽页顶部主视觉区（移植自 dsh-Go `PageHero` + `HeroStat`）：
 * 56dp 图形位 + 最多两行主标题 + 状态副标题 + 右侧徽章/主操作 + 底部 2–4 项等宽数字指标
 * （窄屏或大字号自动折为双列，防止指标被挤压截断）。
 */
@Composable
fun KiyoriPageHero(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    stats: List<KiyoriHeroStatData> = emptyList(),
    contentPadding: PaddingValues = PaddingValues(start = 20.dp, top = 6.dp, end = 20.dp, bottom = 16.dp),
) {
    val scheme = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Box(
                    modifier = Modifier.size(56.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    leading()
                }
                Spacer(Modifier.width(16.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            }
        }

        if (stats.isNotEmpty()) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val wrapTwoColumns = stats.size > 2 && (maxWidth < 360.dp || fontScale >= 1.3f)
                if (wrapTwoColumns) {
                    val columnWidth = ((maxWidth - 12.dp) / 2f).coerceAtLeast(0.dp)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        maxItemsInEachRow = 2,
                    ) {
                        stats.forEach { stat ->
                            KiyoriHeroStat(
                                value = stat.value,
                                label = stat.label,
                                modifier = Modifier.width(columnWidth),
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        stats.forEach { stat ->
                            KiyoriHeroStat(
                                value = stat.value,
                                label = stat.label,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 单个主视觉等宽指标位（移植自 dsh-Go `HeroStat`）：
 * 自动拆分数字主体与柔和次级单位，并以 `clearAndSetSemantics` 合并为单次 TalkBack 朗读。
 */
@Composable
fun KiyoriHeroStat(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val (numberPart, unitPart) = remember(value) { kiyoriSplitHeroValueUnit(value) }
    val numberStyle = KiyoriTextStyles.tabular(MaterialTheme.typography.titleLarge).copy(
        fontWeight = FontWeight.SemiBold,
        color = scheme.onSurface,
    )
    val unitStyle = MaterialTheme.typography.labelMedium.copy(
        fontWeight = FontWeight.Normal,
        color = scheme.onSurfaceVariant,
    )

    Column(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = "$label: $value"
        },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (unitPart == null) {
            Text(
                text = numberPart,
                style = numberStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = buildAnnotatedString {
                    withStyle(numberStyle.toSpanStyle()) { append(numberPart) }
                    withStyle(unitStyle.toSpanStyle()) { append(unitPart) }
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 列表页通用行骨架（移植自 dsh-Go `ListPageRow`）：
 * - 单行最低 52dp，两行最低 64dp，左右视觉留白 16dp
 * - 尊重应用内字号缩放（不写死 `15.sp`），支持禁用态淡化与 `value` + `meta` 同屏显示
 * - 右侧数值区按行宽比例弹性限宽（最多 45% 且上限 180dp，允许 2 行折行）
 */
@Composable
fun KiyoriListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    leadingWidth: Dp = 32.dp,
    badge: (@Composable () -> Unit)? = null,
    value: String? = null,
    meta: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    showChevron: Boolean? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val hasSubtitle = !subtitle.isNullOrBlank()
    val hasValue = !value.isNullOrBlank()
    val hasMeta = !meta.isNullOrBlank()
    val effectiveChevron = showChevron ?: (onClick != null && trailing == null)
    val interaction = remember { MutableInteractionSource() }
    val rowModifier = if (onClick != null) {
        modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
    } else {
        modifier.fillMaxWidth()
    }

    BoxWithConstraints(
        modifier = rowModifier.alpha(if (enabled) 1f else 0.45f),
    ) {
        val valueMaxWidth = (maxWidth * 0.45f).coerceAtMost(180.dp)
        val valueStyle = KiyoriTextStyles.tabular(MaterialTheme.typography.bodyMedium)
        val metaStyle = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall)
        val stackValues = if (hasValue || hasMeta) {
            val measure = androidx.compose.ui.text.rememberTextMeasurer()
            val limit = with(androidx.compose.ui.platform.LocalDensity.current) { valueMaxWidth.roundToPx() }
            maxWidth < 320.dp ||
                (hasValue && measure.measure(value!!, valueStyle, softWrap = false, maxLines = 1).size.width > limit) ||
                (hasMeta && measure.measure(meta!!, metaStyle, softWrap = false, maxLines = 1).size.width > limit)
        } else false
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (hasSubtitle || stackValues) 64.dp else 52.dp)
                .padding(
                    start = 16.dp,
                    top = 10.dp,
                    end = if (effectiveChevron) 12.dp else 16.dp,
                    bottom = 10.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Box(
                    modifier = Modifier.width(leadingWidth),
                    contentAlignment = Alignment.Center,
                ) {
                    leading()
                }
                Spacer(Modifier.width(12.dp))
            } else if (icon != null) {
                Box(
                    modifier = Modifier.width(leadingWidth),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (danger) scheme.error else scheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = if (danger) scheme.error else scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    badge?.invoke()
                }
                if (hasSubtitle) {
                    Text(
                        text = subtitle!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (stackValues) {
                    if (hasValue) Text(value!!, style = valueStyle, color = scheme.onSurfaceVariant)
                    if (hasMeta) Text(meta!!, style = metaStyle, color = scheme.onSurfaceVariant)
                }
            }

            if (!stackValues && (hasValue || hasMeta)) {
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier.widthIn(max = valueMaxWidth),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (hasValue) {
                        Text(
                            text = value!!,
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodyMedium),
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hasMeta) {
                        Text(
                            text = meta!!,
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                            color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                            textAlign = TextAlign.End,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (trailing != null) {
                Spacer(Modifier.width(10.dp))
                trailing()
            }
            if (effectiveChevron) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                )
            }
        }
    }
}

/**
 * 组内发丝分隔线（与 [KiyoriListRow] 左缘对齐）。
 */
@Composable
fun KiyoriListDivider(
    insetStart: Dp = 60.dp,
    insetEnd: Dp = 16.dp,
) {
    val mist = kiyoriMistBackdropColors()
    HorizontalDivider(
        modifier = Modifier.padding(start = insetStart, end = insetEnd),
        thickness = KiyoriSurfaceTokens.outlineWidth,
        color = mist.cardHairline,
    )
}

/**
 * dsh-Go 风格无边框填充搜索胶囊（移植自 dsh-Go `SearchCapsule`）：
 * - 999dp 全胶囊、48dp 最小触控高度与 48dp 清除键、使用 `mist.sunkenFill` 主题令牌
 * - 44dp 左图标槽 + 4dp 间距与 [KiyoriSearchCapsuleButton] 完全同轴不跳位
 * - 点击胶囊任意空白区域（含左侧图标和右侧尾槽）自动聚焦输入框；支持 IME 搜索收起键盘/失焦与 TalkBack 语义合并
 */
@Composable
fun KiyoriSearchCapsule(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = stringResource(R.string.kiyori_dsh_search_placeholder),
    modifier: Modifier = Modifier,
    onClear: () -> Unit = { onValueChange("") },
    onSearch: (() -> Unit)? = null,
    enabled: Boolean = true,
    focusRequester: FocusRequester = remember { FocusRequester() },
    autofocus: Boolean = false,
    hideKeyboardOnSearch: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val clearLabel = stringResource(R.string.kiyori_dsh_search_clear)
    val hintColor = scheme.onSurfaceVariant.copy(alpha = 0.78f)
    val textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface)

    LaunchedEffect(autofocus, enabled) {
        if (autofocus && enabled) {
            focusRequester.requestFocus()
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.5f),
        shape = KiyoriUiShapes.pill,
        color = mist.sunkenFill,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .pointerInput(enabled, focusRequester) {
                    detectTapGestures {
                        if (enabled) {
                            focusRequester.requestFocus()
                            keyboardController?.show()
                        }
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = hintColor,
                )
            }
            Spacer(Modifier.width(4.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = textStyle,
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        if (onSearch != null) {
                            onSearch()
                            if (hideKeyboardOnSearch) {
                                keyboardController?.hide()
                            }
                        } else {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        }
                    },
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .focusRequester(focusRequester)
                    .semantics {
                        if (placeholder.isNotBlank()) {
                            contentDescription = placeholder
                        }
                    },
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            Text(
                                text = placeholder,
                                style = textStyle.copy(color = hintColor),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clearAndSetSemantics {},
                            )
                        }
                        innerTextField()
                    }
                },
            )
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = value.isNotEmpty() && enabled,
                    enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                        scaleIn(KiyoriMotion.fastEffectsSpec(reducedMotion), initialScale = 0.8f),
                    exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                        scaleOut(KiyoriMotion.fastEffectsSpec(reducedMotion), targetScale = 0.8f),
                ) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = clearLabel,
                            modifier = Modifier.size(18.dp),
                            tint = hintColor,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 应用商店式身份首字方徽章（移植自 dsh-Go `PluginAvatar`）：
 * - 确定性柔和色板 + `size * 0.25` 连续圆角；可选 Coil [imageModel]，加载中或失败无缝回退首字徽章
 * - 在固定 dp 盒内自动钳制大字号上限，避免系统大字体裁切；默认对 TalkBack 隐藏装饰性单字母
 */
@Composable
fun KiyoriIdentityAvatar(
    identity: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    size: Dp = 42.dp,
    imageModel: Any? = null,
    contentDescription: String? = null,
) {
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val palette = if (isDark) IDENTITY_PALETTE_DARK else IDENTITY_PALETTE_LIGHT
    val (bg, fg) = palette[kiyoriIdentityPaletteIndex(identity, palette.size)]
    val initial = remember(identity, title) { kiyoriIdentityInitial(identity, title) }
    val corner = (size.value * 0.25f).dp
    val density = LocalDensity.current
    val fontSize = remember(size, density.density, density.fontScale) {
        with(density) {
            val maxFontPx = size.toPx() * 0.54f
            val desiredPx = (size.value * 0.42f).sp.toPx()
            minOf(desiredPx, maxFontPx).toSp()
        }
    }
    var imageLoaded by remember(imageModel) { mutableStateOf(false) }

    val semanticsModifier = if (contentDescription != null) {
        Modifier.clearAndSetSemantics { this.contentDescription = contentDescription }
    } else {
        Modifier.clearAndSetSemantics {}
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .then(semanticsModifier),
        contentAlignment = Alignment.Center,
    ) {
        if (!imageLoaded) {
            Text(
                text = initial,
                style = TextStyle(
                    fontSize = fontSize,
                    lineHeight = fontSize,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                ),
                maxLines = 1,
                softWrap = false,
            )
        }
        if (imageModel != null) {
            AsyncImage(
                model = imageModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onLoading = { imageLoaded = false },
                onError = { imageLoaded = false },
                onSuccess = { imageLoaded = true },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

enum class KiyoriInstallState {
    GET,
    UPDATE,
    INSTALLED,
    RUNNING,
}

/**
 * 应用商店式状态操作胶囊（移植自 dsh-Go `PluginInstallButton` / `WorkshopGetButton`）：
 * 获取 / 更新 / 已安装 / 安装中（外层 48dp 最小触控高度包裹 36dp 视觉胶囊，带主题令牌与状态无障碍描述）。
 */
@Composable
fun KiyoriInstallCapsuleButton(
    state: KiyoriInstallState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    getLabel: String = stringResource(R.string.kiyori_dsh_install_get),
    updateLabel: String = stringResource(R.string.kiyori_dsh_install_update),
    installedLabel: String = stringResource(R.string.kiyori_dsh_install_installed),
    runningLabel: String = stringResource(R.string.kiyori_dsh_install_running),
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val installed = state == KiyoriInstallState.INSTALLED
    val running = state == KiyoriInstallState.RUNNING
    val effectiveEnabled = enabled && !running
    val track = mist.sunkenFill
    val fg = if (installed) scheme.onSurfaceVariant else scheme.primary
    val label = when (state) {
        KiyoriInstallState.GET -> getLabel
        KiyoriInstallState.UPDATE -> updateLabel
        KiyoriInstallState.INSTALLED -> installedLabel
        KiyoriInstallState.RUNNING -> runningLabel
    }
    val stateDesc = when (state) {
        KiyoriInstallState.RUNNING -> stringResource(R.string.kiyori_dsh_install_state_running)
        KiyoriInstallState.INSTALLED -> stringResource(R.string.kiyori_dsh_install_state_installed)
        KiyoriInstallState.UPDATE -> stringResource(R.string.kiyori_dsh_install_state_update_available)
        KiyoriInstallState.GET -> null
    }
    val containerColor = when {
        installed -> Color.Transparent
        effectiveEnabled -> track
        else -> track.copy(alpha = track.alpha * 0.6f)
    }
    val contentColor = if (effectiveEnabled) fg else fg.copy(alpha = 0.7f)

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 68.dp, minHeight = 48.dp)
            .clip(KiyoriUiShapes.pill)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = effectiveEnabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                if (stateDesc != null) {
                    stateDescription = stateDesc
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .kiyoriPressScale(interaction)
                .defaultMinSize(minWidth = 68.dp, minHeight = 36.dp)
                .clip(KiyoriUiShapes.pill)
                .indication(interaction, ripple()),
            shape = KiyoriUiShapes.pill,
            color = containerColor,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = state to label,
                    transitionSpec = {
                        fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) togetherWith
                            fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion))
                    },
                    label = "installCapsule",
                ) { (curState, curLabel) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (curState == KiyoriInstallState.RUNNING) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.8.dp,
                                strokeCap = StrokeCap.Round,
                                color = contentColor,
                            )
                        }
                        Text(
                            text = curLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 紧凑内嵌语义标签（移植自 dsh-Go `PluginBadge`）。
 */
@Composable
fun KiyoriInlineBadge(
    text: String,
    modifier: Modifier = Modifier,
    tone: KiyoriSemanticTone? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = tone?.resolveColors()
    val bg = colors?.container ?: scheme.surfaceContainerHighest
    val fg = colors?.icon ?: scheme.onSurfaceVariant

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = bg,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

/**
 * 可折叠等宽日志框（移植自 dsh-Go `PluginLogBox`）：
 * - 使用 `rememberSaveable` 在配置变更与列表复用间保留展开状态
 * - 默认尾部优先自动滚至末尾（便于直接看到构建/安装报错），用户上滑查看历史时暂停跟随并提供回到底部按钮
 * - 内置 `LocalClipboard` 复制支持，支持重复点击重置 1600ms 反馈计时、`text` 变更立即复位及 TalkBack 礼貌播报
 */
@Composable
fun KiyoriCollapsibleLogBox(
    text: String,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.kiyori_dsh_log_expand),
    collapseTitle: String = stringResource(R.string.kiyori_dsh_log_collapse),
    initiallyExpanded: Boolean = false,
    copyEnabled: Boolean = true,
    onCopy: ((String) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copyLabel = stringResource(R.string.kiyori_dsh_log_copy)
    val copiedLabel = stringResource(R.string.kiyori_dsh_log_copied)
    val jumpToTailLabel = stringResource(R.string.kiyori_dsh_log_jump_to_tail)

    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    var copied by remember { mutableStateOf(false) }
    var copyNonce by remember { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    var stickToTail by remember { mutableStateOf(true) }
    val showCopy = copyEnabled && text.isNotBlank()

    val expandedStateLabel = stringResource(
        if (expanded) R.string.kiyori_dsh_log_state_expanded else R.string.kiyori_dsh_log_state_collapsed,
    )
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "logBoxArrow",
    )

    LaunchedEffect(text) {
        copied = false
    }

    LaunchedEffect(copyNonce, text) {
        if (copyNonce > 0 && copied) {
            delay(1600L)
            copied = false
        }
    }

    LaunchedEffect(expanded) {
        if (!expanded) {
            stickToTail = true
        }
    }

    LaunchedEffect(scrollState.value, scrollState.isScrollInProgress) {
        if (scrollState.isScrollInProgress) {
            stickToTail = (scrollState.maxValue - scrollState.value) <= 48
        }
    }

    LaunchedEffect(expanded, text, scrollState.maxValue) {
        if (expanded && scrollState.maxValue > 0 && stickToTail) {
            scrollState.scrollTo(scrollState.maxValue)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics {
                    stateDescription = expandedStateLabel
                },
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ExpandMore,
                contentDescription = null,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(arrowRotation),
                tint = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (expanded) collapseTitle else title,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = KiyoriMotion.panelEnter(reducedMotion),
            exit = KiyoriMotion.panelExit(reducedMotion),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
                color = mist.sunkenFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    SelectionContainer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(scrollState)
                            .padding(
                                start = 12.dp,
                                top = 10.dp,
                                end = if (showCopy) 52.dp else 12.dp,
                                bottom = 10.dp,
                            ),
                    ) {
                        Text(
                            text = text.trimEnd(),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = scheme.onSurface,
                        )
                    }
                    if (showCopy) {
                        IconButton(
                            onClick = {
                                if (onCopy != null) {
                                    onCopy(text)
                                } else {
                                    scope.launch {
                                        clipboard.setClipEntry(
                                            ClipEntry(ClipData.newPlainText(copyLabel, text)),
                                        )
                                    }
                                }
                                copied = true
                                copyNonce += 1
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(48.dp)
                                .semantics {
                                    liveRegion = LiveRegionMode.Polite
                                },
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                contentDescription = if (copied) copiedLabel else copyLabel,
                                modifier = Modifier.size(16.dp),
                                tint = if (copied) scheme.primary else scheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!stickToTail && scrollState.maxValue > 0) {
                        IconButton(
                            onClick = {
                                stickToTail = true
                                scope.launch {
                                    scrollState.scrollTo(scrollState.maxValue)
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(48.dp),
                        ) {
                            Surface(
                                modifier = Modifier.size(28.dp),
                                shape = CircleShape,
                                color = mist.chromeFill,
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.ArrowDownward,
                                        contentDescription = jumpToTailLabel,
                                        modifier = Modifier.size(14.dp),
                                        tint = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 统一横向胶囊筛选条（替代散落的 `FilterChip` 横向滚动条，含 `selectableGroup` 无障碍语义）。
 */
@Composable
fun <T> KiyoriFilterStrip(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    compact: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup()
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (value, label) ->
            KiyoriCapsuleChip(
                label = label,
                selected = value == selected,
                onClick = { onSelect(value) },
                compact = compact,
            )
        }
    }
}

/**
 * Bento 风格数据指标玻璃卡片（适用于统计页、存储概览、Token 统计与媒体详情面板）：
 * 自动拆分等宽数值与次级单位，合并无障碍语义并允许大字号下双行折行。
 */
@Composable
fun KiyoriBentoMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    onClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val toneColors = tone.resolveColors()
    val (numberPart, unitPart) = remember(value) { kiyoriSplitHeroValueUnit(value) }
    val numberStyle = KiyoriTextStyles.tabular(MaterialTheme.typography.titleLarge).copy(
        fontWeight = FontWeight.SemiBold,
        color = scheme.onSurface,
    )
    val unitStyle = MaterialTheme.typography.labelMedium.copy(
        fontWeight = FontWeight.Normal,
        color = scheme.onSurfaceVariant,
    )

    KiyoriGlassCard(
        modifier = modifier.semantics(mergeDescendants = true) {},
        tier = KiyoriSurfaceTier.CARD,
        cornerRadius = 18.dp,
        onClick = onClick,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (icon != null) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .background(toneColors.container, RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = toneColors.icon,
                        )
                    }
                }
            }
            if (unitPart == null) {
                Text(
                    text = numberPart,
                    style = numberStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = buildAnnotatedString {
                        withStyle(numberStyle.toSpanStyle()) { append(numberPart) }
                        withStyle(unitStyle.toSpanStyle()) { append(unitPart) }
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 弹层/工具栏紧凑横向操作胶囊条（适用于置顶/上移/下移/置底、复制/分享/删除等快捷动作）：
 * 每项保底 48dp 最小触控尺寸与清晰标签，采用 14dp 连续圆角、晨雾填充与 90ms 按压缩放。
 */
@Composable
fun KiyoriActionIconStrip(
    items: List<KiyoriActionStripItem>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    if (items.isEmpty()) return
    val scrollable = items.size > 4
    val rowModifier = if (scrollable) {
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(contentPadding)
    } else {
        modifier
            .fillMaxWidth()
            .padding(contentPadding)
    }

    Row(
        modifier = rowModifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            KiyoriActionStripTile(
                item = item,
                modifier = if (scrollable) Modifier.widthIn(min = 68.dp) else Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun KiyoriActionStripTile(
    item: KiyoriActionStripItem,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    val toneColors = item.tone?.resolveColors()
    val containerColor = when {
        item.destructive -> scheme.errorContainer.copy(alpha = 0.55f)
        item.selected -> scheme.primaryContainer
        toneColors != null -> toneColors.container
        else -> mist.sunkenFill
    }
    val contentColor = when {
        item.destructive -> scheme.error
        item.selected -> scheme.onPrimaryContainer
        toneColors != null -> toneColors.icon
        else -> scheme.onSurface
    }
    val borderColor = when {
        item.destructive -> scheme.error.copy(alpha = 0.22f)
        item.selected -> scheme.primary.copy(alpha = 0.28f)
        toneColors != null -> toneColors.icon.copy(alpha = 0.20f)
        else -> mist.cardHairline
    }

    Surface(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
            .kiyoriPressScale(interaction)
            .clip(KiyoriUiShapes.control)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = item.enabled,
                role = Role.Button,
                onClick = item.onClick,
            )
            .alpha(if (item.enabled) 1f else 0.42f),
        shape = KiyoriUiShapes.control,
        color = containerColor,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = contentColor,
            )
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 轻量级页头指标条（适用于媒体库、下载、作者、播放队列等枢纽页头）：
 * 晨雾下沉胶囊底 + 竖向发丝分隔，窄屏或大字号自动双列折行，支持数字与单位层级拆分及单次 TalkBack 朗读。
 */
@Composable
fun KiyoriCompactMetricBar(
    items: List<KiyoriHeroStatData>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
) {
    if (items.isEmpty()) return
    val mist = kiyoriMistBackdropColors()
    val fontScale = LocalDensity.current.fontScale

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = mist.sunkenFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
        ) {
            val wrapTwoColumns = items.size > 2 && (maxWidth < 320.dp || fontScale >= 1.3f)
            if (wrapTwoColumns) {
                val colWidth = ((maxWidth - 12.dp) / 2f).coerceAtLeast(0.dp)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    maxItemsInEachRow = 2,
                ) {
                    items.forEach { stat ->
                        KiyoriCompactMetricSlot(
                            stat = stat,
                            modifier = Modifier.width(colWidth),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items.forEachIndexed { index, stat ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 10.dp)
                                    .width(KiyoriSurfaceTokens.outlineWidth)
                                    .height(24.dp)
                                    .background(mist.rowDivider),
                            )
                        }
                        KiyoriCompactMetricSlot(
                            stat = stat,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KiyoriCompactMetricSlot(
    stat: KiyoriHeroStatData,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val (numberPart, unitPart) = remember(stat.value) { kiyoriSplitHeroValueUnit(stat.value) }
    val numberStyle = KiyoriTextStyles.tabular(MaterialTheme.typography.titleSmall).copy(
        fontWeight = FontWeight.SemiBold,
        color = scheme.onSurface,
    )
    val unitStyle = MaterialTheme.typography.labelSmall.copy(
        fontWeight = FontWeight.Normal,
        color = scheme.onSurfaceVariant,
    )

    Column(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = "${stat.label}: ${stat.value}"
        },
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        if (unitPart == null) {
            Text(
                text = numberPart,
                style = numberStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = buildAnnotatedString {
                    withStyle(numberStyle.toSpanStyle()) { append(numberPart) }
                    withStyle(unitStyle.toSpanStyle()) { append(unitPart) }
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = stat.label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
