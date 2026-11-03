package com.kiyori.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** 有界趋势，null 明确保留采样间断；图线与读屏说明消费同一数据。 */
@Composable
internal fun ToolboxTrendChart(values: List<Double?>, unit: String, minimumPeak: Double = 1.0) {
    val finite = values.filterNotNull().filter(Double::isFinite)
    val peak = maxOf(minimumPeak, finite.maxOrNull() ?: minimumPeak)
    val locale = LocalLocale.current.platformLocale
    val description = if (finite.isEmpty()) "暂无趋势样本" else String.format(locale, "最低 %.1f，平均 %.1f，最高 %.1f %s", finite.min(), finite.average(), finite.max(), unit)
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(112.dp).semantics { contentDescription = description }) {
            for (i in 0..4) {
                val y = size.height * i / 4
                drawLine(grid, Offset(0f, y), Offset(size.width, y), 0.5.dp.toPx())
            }
            val step = size.width / (values.size - 1).coerceAtLeast(1)
            fun point(index: Int, value: Double) = Offset(index * step, size.height * (1 - value.coerceIn(0.0, peak) / peak).toFloat())
            values.forEachIndexed { index, value -> if (value != null && value.isFinite()) {
                val previous = values.getOrNull(index - 1)
                if (previous != null && previous.isFinite()) drawLine(line, point(index - 1, previous), point(index, value), 2.dp.toPx(), StrokeCap.Round)
                else drawCircle(line, 2.dp.toPx(), point(index, value))
            } }
        }
        Text(description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
