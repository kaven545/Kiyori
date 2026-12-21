package com.kiyori.feature.settings.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import java.util.Locale

internal data class UsageDailyPoint(
    val dateKey: String,
    val shortLabel: String,
    val uncachedInputTokens: Long,
    val cachedInputTokens: Long,
    val outputTokens: Long,
    val costDisplayAmount: Double,
    val requests: Int,
) {
    val totalTokens: Long get() = uncachedInputTokens + cachedInputTokens + outputTokens
}

internal data class UsageShareBarItem(
    val id: String,
    val label: String,
    val subtitle: String? = null,
    val valueText: String,
    val tokens: Long,
    val fraction: Float,
    val tone: KiyoriSemanticTone,
    val monoLabel: Boolean = false,
)

internal enum class UsageTrendMetric(val label: String) {
    TOKENS("Token 趋势"),
    COST("费用趋势"),
}

internal enum class UsageShareDimension(val label: String) {
    MODEL("按模型"),
    PROVIDER("按服务商"),
    CHAT("最耗对话"),
}

internal fun formatCompactTokenCount(tokens: Long): String = when {
    tokens >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", tokens / 1_000_000_000.0)
    tokens >= 1_000_000L -> String.format(Locale.US, "%.2fM", tokens / 1_000_000.0)
    tokens >= 10_000L -> String.format(Locale.US, "%.1fK", tokens / 1_000.0)
    tokens >= 1_000L -> String.format(Locale.US, "%,d", tokens)
    else -> tokens.toString()
}

/** 顶部分段胶囊切换器（时间窗口 / 维度切换通用） */
@Composable
internal fun <T> UsageSegmentedBar(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { (value, label) ->
                val isSel = value == selected
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(KiyoriUiShapes.small)
                        .selectable(selected = isSel, role = Role.Tab, onClick = { onSelect(value) }),
                    shape = KiyoriUiShapes.small,
                    color = if (isSel) MaterialTheme.colorScheme.primary else Color.Transparent,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 40.dp)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Codex / Antigravity 风格 Hero 费用与核心 KPI 仪表盘 */
@Composable
internal fun UsageHeroDashboardCard(
    scopeLabel: String,
    scopeHint: String,
    totalCostText: String,
    cacheSavingsText: String?,
    totalTokens: Long,
    totalInputTokens: Long,
    totalOutputTokens: Long,
    totalCachedInputTokens: Long,
    totalRequests: Int,
    activeChats: Int,
    totalMessages: Int,
    exchangeRateText: String?,
    onClickExchangeRate: () -> Unit,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    val blue = KiyoriSemanticTone.BLUE.resolveColors().icon
    val green = KiyoriSemanticTone.GREEN.resolveColors()
    val purple = KiyoriSemanticTone.PURPLE.resolveColors().icon
    val orange = KiyoriSemanticTone.ORANGE.resolveColors().icon

    val cacheHitRate = if (totalInputTokens > 0L) {
        (totalCachedInputTokens.toDouble() / totalInputTokens.toDouble()).coerceIn(0.0, 1.0)
    } else null
    val uncachedInput = (totalInputTokens - totalCachedInputTokens).coerceAtLeast(0L)
    val totalSafe = totalTokens.coerceAtLeast(1L).toFloat()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = settingsColors.cardBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部：估算总费用 + 缓存节省徽标 + 汇率入口
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "$scopeLabel · 预估总费用",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = totalCostText,
                        style = MaterialTheme.typography.headlineLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (exchangeRateText != null) {
                    Surface(
                        onClick = onClickExchangeRate,
                        shape = KiyoriUiShapes.pill,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = exchangeRateText,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (cacheSavingsText != null) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = green.container.copy(alpha = 0.7f),
                    border = BorderStroke(0.6.dp, green.icon.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Savings,
                            contentDescription = null,
                            tint = green.icon,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Prompt 缓存预计已节省 $cacheSavingsText",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = green.icon,
                        )
                    }
                }
            }

            // Token 构成堆叠细进度条（常规输入 / 缓存读取 / 输出）
            if (totalTokens > 0L) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        val wUncached = (uncachedInput / totalSafe).coerceAtLeast(0f)
                        val wCached = (totalCachedInputTokens / totalSafe).coerceAtLeast(0f)
                        val wOutput = (totalOutputTokens / totalSafe).coerceAtLeast(0f)
                        if (wUncached > 0.005f) {
                            Box(Modifier.fillMaxHeight().weight(wUncached).background(blue))
                        }
                        if (wCached > 0.005f) {
                            Box(Modifier.fillMaxHeight().weight(wCached).background(green.icon))
                        }
                        if (wOutput > 0.005f) {
                            Box(Modifier.fillMaxHeight().weight(wOutput).background(purple))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        UsageDotLegend("常规输入 ${formatCompactTokenCount(uncachedInput)}", blue)
                        UsageDotLegend("缓存读取 ${formatCompactTokenCount(totalCachedInputTokens)}", green.icon)
                        UsageDotLegend("输出 ${formatCompactTokenCount(totalOutputTokens)}", purple)
                    }
                }
            }

            // 2x2 KPI 卡片网格
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DashboardKpiCell(
                        icon = Icons.Outlined.DataUsage,
                        label = stringResource(R.string.settings_total_tokens),
                        value = formatCompactTokenCount(totalTokens),
                        sub = String.format(Locale.US, "%,d", totalTokens),
                        tint = blue,
                        modifier = Modifier.weight(1f),
                    )
                    DashboardKpiCell(
                        icon = Icons.Outlined.Cached,
                        label = "缓存命中率",
                        value = cacheHitRate?.let { String.format(Locale.US, "%.1f%%", it * 100.0) } ?: "—",
                        sub = "命中 ${formatCompactTokenCount(totalCachedInputTokens)}",
                        tint = green.icon,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DashboardKpiCell(
                        icon = Icons.Outlined.Bolt,
                        label = stringResource(R.string.settings_request_count),
                        value = String.format(Locale.US, "%,d", totalRequests),
                        sub = if (totalRequests > 0) "均 ${formatCompactTokenCount(totalTokens / totalRequests)}/次" else "暂无请求",
                        tint = orange,
                        modifier = Modifier.weight(1f),
                    )
                    DashboardKpiCell(
                        icon = Icons.Outlined.Forum,
                        label = "会话 / 消息",
                        value = "$activeChats / $totalMessages",
                        sub = scopeHint,
                        tint = purple,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageDotLegend(text: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun DashboardKpiCell(
    icon: ImageVector,
    label: String,
    value: String,
    sub: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(14.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 交互式 Compose Canvas 每日 Token / 费用趋势柱状图 */
@Composable
internal fun UsageDailyTrendChartCard(
    points: List<UsageDailyPoint>,
    metric: UsageTrendMetric,
    onMetricChange: (UsageTrendMetric) -> Unit,
    formatCost: (Double) -> String,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    val blue = KiyoriSemanticTone.BLUE.resolveColors().icon
    val green = KiyoriSemanticTone.GREEN.resolveColors().icon
    val purple = KiyoriSemanticTone.PURPLE.resolveColors().icon
    val primary = MaterialTheme.colorScheme.primary
    val trackGrid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val selectedHighlight = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)

    var selectedIndex by remember(points) {
        mutableStateOf(points.indexOfLast { it.totalTokens > 0L }.takeIf { it >= 0 })
    }
    val activePoint = selectedIndex?.let { points.getOrNull(it) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = settingsColors.cardBackground,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "每日用量趋势",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (activePoint != null) {
                            "${activePoint.dateKey} · ${formatCompactTokenCount(activePoint.totalTokens)} tok · ${formatCost(activePoint.costDisplayAmount)} · ${activePoint.requests} 次"
                        } else {
                            "点击柱条查看当日精确明细"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activePoint != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UsageTrendMetric.entries.forEach { m ->
                        val sel = metric == m
                        Surface(
                            onClick = { onMetricChange(m) },
                            shape = CircleShape,
                            color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = m.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            if (points.isEmpty() || points.all { it.totalTokens == 0L }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "所选时间窗口内暂无每日记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val maxVal = when (metric) {
                    UsageTrendMetric.TOKENS -> points.maxOf { it.totalTokens }.coerceAtLeast(1L).toDouble()
                    UsageTrendMetric.COST -> points.maxOf { it.costDisplayAmount }.coerceAtLeast(0.0001)
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .pointerInput(points) {
                            detectTapGestures { offset ->
                                if (points.isNotEmpty() && size.width > 0) {
                                    val slot = size.width.toFloat() / points.size
                                    val idx = (offset.x / slot).toInt().coerceIn(0, points.lastIndex)
                                    selectedIndex = idx
                                }
                            }
                        }
                ) {
                    val h = size.height
                    val w = size.width
                    val count = points.size.coerceAtLeast(1)
                    val slotW = w / count
                    val barW = (slotW * 0.62f).coerceIn(4.dp.toPx(), 26.dp.toPx())
                    val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())

                    // 3 条柔和水平参考线
                    listOf(0.25f, 0.55f, 0.85f).forEach { frac ->
                        val y = h * frac
                        drawLine(
                            color = trackGrid,
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = 1f,
                        )
                    }

                    points.forEachIndexed { idx, pt ->
                        val cx = slotW * idx + slotW / 2f
                        val left = cx - barW / 2f
                        if (selectedIndex == idx) {
                            drawRoundRect(
                                color = selectedHighlight,
                                topLeft = Offset(slotW * idx + 1f, 0f),
                                size = Size((slotW - 2f).coerceAtLeast(2f), h),
                                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                            )
                        }
                        if (metric == UsageTrendMetric.TOKENS) {
                            val totalH = ((pt.totalTokens / maxVal).toFloat() * (h - 8.dp.toPx())).coerceAtLeast(if (pt.totalTokens > 0) 3.dp.toPx() else 0f)
                            if (totalH > 0f) {
                                val ptSum = pt.totalTokens.coerceAtLeast(1L).toFloat()
                                val outH = totalH * (pt.outputTokens / ptSum)
                                val cacheH = totalH * (pt.cachedInputTokens / ptSum)
                                val uncachedH = (totalH - outH - cacheH).coerceAtLeast(0f)
                                var cursorY = h
                                if (uncachedH > 0.5f) {
                                    cursorY -= uncachedH
                                    drawRoundRect(
                                        color = blue,
                                        topLeft = Offset(left, cursorY),
                                        size = Size(barW, uncachedH),
                                        cornerRadius = radius,
                                    )
                                }
                                if (cacheH > 0.5f) {
                                    cursorY -= cacheH
                                    drawRoundRect(
                                        color = green,
                                        topLeft = Offset(left, cursorY),
                                        size = Size(barW, cacheH),
                                        cornerRadius = radius,
                                    )
                                }
                                if (outH > 0.5f) {
                                    cursorY -= outH
                                    drawRoundRect(
                                        color = purple,
                                        topLeft = Offset(left, cursorY),
                                        size = Size(barW, outH),
                                        cornerRadius = radius,
                                    )
                                }
                            }
                        } else {
                            val barH = ((pt.costDisplayAmount / maxVal).toFloat() * (h - 8.dp.toPx())).coerceAtLeast(if (pt.costDisplayAmount > 0.0) 3.dp.toPx() else 0f)
                            if (barH > 0f) {
                                drawRoundRect(
                                    color = primary,
                                    topLeft = Offset(left, h - barH),
                                    size = Size(barW, barH),
                                    cornerRadius = radius,
                                )
                            }
                        }
                    }
                }

                // 底部首尾 + 中间日期刻度
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = points.first().shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (points.size >= 5) {
                        Text(
                            text = points[points.size / 2].shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = points.last().shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 多维消耗占比横向百分比条排行卡（按模型 / 按服务商 / 最耗对话） */
@Composable
internal fun UsageShareBreakdownCard(
    dimension: UsageShareDimension,
    onDimensionChange: (UsageShareDimension) -> Unit,
    items: List<UsageShareBarItem>,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    val reducedMotion = rememberKiyoriReducedMotion()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = settingsColors.cardBackground,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "消耗占比排行",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UsageShareDimension.entries.forEach { dim ->
                        val sel = dimension == dim
                        Surface(
                            onClick = { onDimensionChange(dim) },
                            shape = CircleShape,
                            color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = dim.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            if (items.isEmpty()) {
                Text(
                    text = "暂无分布数据",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items.forEach { item ->
                        val toneColors = item.tone.resolveColors()
                        val animatedFrac by animateFloatAsState(
                            targetValue = item.fraction.coerceIn(0.015f, 1f),
                            animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
                            label = "ShareBar_${item.id}",
                        )
                        val pctText = String.format(Locale.US, "%.1f%%", item.fraction * 100f)

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(toneColors.icon)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = if (item.monoLabel) FontFamily.Monospace else FontFamily.Default,
                                        ),
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!item.subtitle.isNullOrBlank()) {
                                        Text(
                                            text = item.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Text(
                                    text = item.valueText,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = pctText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = toneColors.icon,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.widthIn(min = 42.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(animatedFrac)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(toneColors.icon)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
