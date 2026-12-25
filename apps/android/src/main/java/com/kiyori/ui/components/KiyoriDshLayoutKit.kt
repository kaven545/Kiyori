package com.kiyori.ui.components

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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        for (prefix in listOf("kiyori-plugin-", "kiyori-", "dsh-plugin-", "dsh-", "mcp-server-", "mcp-")) {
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
 * - 52dp 左侧图形位 + 主副标题 + 右侧开关或箭头
 * - 可选 0.5dp 细分隔线 + 44dp 底部状态条（状态圆点对齐 52dp 图形位中线，文字与标题严格左对齐）
 */
@Composable
fun KiyoriDshOverviewCard(
    leading: @Composable () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    footerTone: KiyoriSemanticTone? = null,
    footerText: String? = null,
    onFooterClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val headInteraction = remember { MutableInteractionSource() }
    val footerInteraction = remember { MutableInteractionSource() }

    KiyoriGlassCard(
        modifier = modifier.fillMaxWidth(),
        tier = KiyoriSurfaceTier.CARD,
        cornerRadius = 20.dp,
    ) {
        val headModifier = if (onClick != null) {
            Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = headInteraction,
                    indication = ripple(),
                    role = Role.Button,
                    onClick = onClick,
                )
        } else {
            Modifier.fillMaxWidth()
        }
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
                verticalArrangement = Arrangement.spacedBy(2.dp),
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
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            } else if (onClick != null) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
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
                    .heightIn(min = 44.dp)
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
                        modifier = Modifier.size(18.dp),
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                }
            }
        }
    }
}

/**
 * 详情页与域枢纽页顶部主视觉区（移植自 dsh-Go `PageHero` + `HeroStat`）：
 * 56dp 图形位 + 最多两行主标题 + 状态副标题 + 右侧徽章/主操作 + 底部 2–4 项等宽数字指标。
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

/**
 * 单个主视觉等宽指标位（移植自 dsh-Go `HeroStat`）：自动拆分数字主体与柔和次级单位。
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
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "$label $value"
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
 * - 左侧 32dp/40dp 图形位 + 标题/内嵌徽标/副标题 + 右侧等宽数值或自定义控件 + 可选右箭头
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

    Row(
        modifier = rowModifier
            .heightIn(min = if (hasSubtitle) 64.dp else 52.dp)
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
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    fontWeight = FontWeight.Medium,
                    color = if (danger) scheme.error else scheme.onSurface,
                    maxLines = 1,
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
        }

        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodyMedium),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 140.dp),
            )
        } else if (!meta.isNullOrBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = meta,
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
                tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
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
 * 999dp 全胶囊、44dp 左右固定图标槽、带动画缩放淡入的清除键。
 */
@Composable
fun KiyoriSearchCapsule(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onClear: () -> Unit = { onValueChange("") },
    onSearch: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val reducedMotion = rememberKiyoriReducedMotion()
    val fillColor = if (isDark) Color.White.copy(alpha = 0.08f) else scheme.onSurface.copy(alpha = 0.055f)
    val hintColor = scheme.onSurfaceVariant.copy(alpha = 0.78f)
    val textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp),
        shape = KiyoriUiShapes.pill,
        color = fillColor,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                    tint = hintColor,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = textStyle.copy(color = hintColor),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = true,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(
                modifier = Modifier.size(44.dp),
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
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "清空搜索",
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
 * 确定性柔和色板 + `size * 0.25` 连续圆角，用于扩展、市场条目、MCP 服务与脚本包头像。
 */
@Composable
fun KiyoriIdentityAvatar(
    identity: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    size: Dp = 42.dp,
) {
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val palette = if (isDark) {
        listOf(
            Color(0xFF1F3554) to Color(0xFF93C5FD),
            Color(0xFF1A3A32) to Color(0xFF6EE7B7),
            Color(0xFF3E2C1A) to Color(0xFFFCD34D),
            Color(0xFF36254D) to Color(0xFFD8B4FE),
            Color(0xFF422335) to Color(0xFFF9A8D4),
            Color(0xFF193944) to Color(0xFF67E8F9),
            Color(0xFF3E2326) to Color(0xFFFCA5A5),
            Color(0xFF283447) to Color(0xFFCBD5E1),
        )
    } else {
        listOf(
            Color(0xFFE4EEFF) to Color(0xFF1D4ED8),
            Color(0xFFDDF6EC) to Color(0xFF047857),
            Color(0xFFFEF0D4) to Color(0xFFB45309),
            Color(0xFFF0E6FF) to Color(0xFF6D28D9),
            Color(0xFFFDE6F1) to Color(0xFFBE185D),
            Color(0xFFDDF5FA) to Color(0xFF0E7490),
            Color(0xFFFEE7E7) to Color(0xFFB91C1C),
            Color(0xFFE9EDF5) to Color(0xFF334155),
        )
    }
    val (bg, fg) = palette[kiyoriIdentityPaletteIndex(identity, palette.size)]
    val initial = remember(identity, title) { kiyoriIdentityInitial(identity, title) }
    val corner = (size.value * 0.25f).dp

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = TextStyle(
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.SemiBold,
                color = fg,
            ),
            maxLines = 1,
        )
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
 * 获取 / 更新 / 已安装 / 安装中（带进度环与平滑切换）。
 */
@Composable
fun KiyoriInstallCapsuleButton(
    state: KiyoriInstallState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    getLabel: String = "获取",
    updateLabel: String = "更新",
    installedLabel: String = "已安装",
    runningLabel: String = "安装中",
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val reducedMotion = rememberKiyoriReducedMotion()
    val installed = state == KiyoriInstallState.INSTALLED
    val running = state == KiyoriInstallState.RUNNING
    val track = if (isDark) Color.White.copy(alpha = 0.10f) else scheme.onSurface.copy(alpha = 0.065f)
    val fg = if (installed) scheme.onSurfaceVariant else scheme.primary
    val label = when (state) {
        KiyoriInstallState.GET -> getLabel
        KiyoriInstallState.UPDATE -> updateLabel
        KiyoriInstallState.INSTALLED -> installedLabel
        KiyoriInstallState.RUNNING -> runningLabel
    }

    FilledTonalButton(
        onClick = onClick,
        enabled = enabled && !running,
        shape = KiyoriUiShapes.pill,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = if (installed) Color.Transparent else track,
            contentColor = fg,
            disabledContainerColor = if (installed) Color.Transparent else track.copy(alpha = 0.6f),
            disabledContentColor = fg.copy(alpha = 0.7f),
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        modifier = modifier.defaultMinSize(minWidth = 68.dp, minHeight = 36.dp),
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
                        color = fg,
                    )
                }
                Text(
                    text = curLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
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
 * 可折叠等宽日志框（移植自 dsh-Go `PluginLogBox`）：带旋转箭头、可选择文本与一键复制反馈。
 */
@Composable
fun KiyoriCollapsibleLogBox(
    text: String,
    modifier: Modifier = Modifier,
    title: String = "查看详情日志",
    collapseTitle: String = "收起",
    initiallyExpanded: Boolean = false,
    onCopy: ((String) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    var copied by remember { mutableStateOf(false) }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "logBoxArrow",
    )

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600L)
            copied = false
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        TextButton(
            onClick = { expanded = !expanded },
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
                            .verticalScroll(rememberScrollState())
                            .padding(start = 12.dp, top = 10.dp, end = 44.dp, bottom = 10.dp),
                    ) {
                        Text(
                            text = text.trimEnd(),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = scheme.onSurface,
                        )
                    }
                    if (onCopy != null) {
                        IconButton(
                            onClick = {
                                onCopy(text)
                                copied = true
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(40.dp),
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                contentDescription = if (copied) "已复制" else "复制日志",
                                modifier = Modifier.size(16.dp),
                                tint = if (copied) scheme.primary else scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 统一横向胶囊筛选条（替代散落的 `FilterChip` 横向滚动条）。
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
 * Bento 风格数据指标玻璃卡片（适用于统计页、存储概览、Token 统计与媒体详情面板）。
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
    KiyoriGlassCard(
        modifier = modifier,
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (icon != null) {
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
            Text(
                text = value,
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.titleLarge),
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
