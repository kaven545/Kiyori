package com.kiyori.feature.toolbox.screens.imagegeneration

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriCompactTextField
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalImageSamplingPanel(steps: String, onSteps: (String) -> Unit, turbo: Boolean, busy: Boolean, defaultSteps: Int = if (turbo) 10 else 20) {
    val count = steps.toIntOrNull()
    Text("采样与细节", style = MaterialTheme.typography.titleMedium)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalIconButton(enabled = !busy && count != null && count > 1, onClick = { onSteps("${requireNotNull(count) - 1}") }) {
            Icon(Icons.Outlined.Remove, "减少一步")
        }
        KiyoriCompactTextField(steps, { if (it.length <= 2 && it.all(Char::isDigit)) onSteps(it) },
            label = { Text("步数 · 1–50") }, modifier = Modifier.weight(1f), enabled = !busy, singleLine = true,
            isError = count == null || count !in 1..50, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        FilledTonalIconButton(enabled = !busy && count != null && count < 50, onClick = { onSteps("${requireNotNull(count) + 1}") }) {
            Icon(Icons.Outlined.Add, "增加一步")
        }
    }
    if (count == null || count !in 1..50) Text("请输入 1–50 的整数步数。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    // 离散 Slider 仍以浮点数回调，12 可能是 11.999999；截断会让滑条倒退到 11。
    Slider((count ?: 1).coerceIn(1, 50).toFloat(), { onSteps(it.roundToInt().coerceIn(1, 50).toString()) },
        valueRange = 1f..50f, steps = 48, enabled = !busy)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (if (turbo) listOf(defaultSteps, 4, 6, 8, 10, 12, 14, 16).distinct().sorted() else listOf(8, 12, 14, 20, 30)).forEach { value ->
            FilterChip(count == value, { onSteps(value.toString()) }, enabled = !busy, label = { Text("$value 步") })
        }
    }
    Text(if (turbo) "此模型默认 $defaultSteps 步 / CFG 1 / Euler。可自由调整步数；更多步不保证画质更好。"
        else "增加步数会延长生成时间，最佳值取决于模型与采样器。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
