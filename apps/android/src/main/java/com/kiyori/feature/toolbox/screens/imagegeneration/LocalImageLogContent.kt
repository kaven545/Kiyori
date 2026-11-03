package com.kiyori.feature.toolbox.screens.imagegeneration

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import com.kiyori.data.imagegeneration.LocalImageLogSummary
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalImageLogContent(report: String) {
    val summary = remember(report) { LocalImageLogSummary(report) }
    var selected by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf("概览") }
    val id = selected.takeIf { it in summary.requests } ?: summary.requests.firstOrNull()
    val task = remember(summary, id) { id?.let(summary::request) }
    var choosing by remember { mutableStateOf(false) }
    if (id != null) Box {
        OutlinedButton(onClick = { choosing = true }) { Text("任务 ${id.take(8)} · ${summary.requests.size} 次记录") }
        DropdownMenu(choosing, { choosing = false }) { summary.requests.forEachIndexed { index, request ->
            DropdownMenuItem(text = { Text("${if (index == 0) "最近 · " else ""}${request.take(8)}") }, onClick = { selected = request; choosing = false })
        } }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("概览", "逐步", "错误", "原始").forEach { value -> FilterChip(tab == value, { tab = value }, label = { Text(value) }) }
    }
    when (tab) {
        "概览" -> if (task == null) OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 30.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Description, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("暂无生成任务记录", style = MaterialTheme.typography.titleSmall)
                Text("开始生成后将在此显示详细运行日志", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Text(if (task.completed) "生成完成" else if (task.errors.isNotEmpty()) "存在错误记录" else "未记录完成事件", style = MaterialTheme.typography.titleSmall)
            task.configuration?.let { config ->
                Text("${config.optString("format")} · ${config.optInt("width")} × ${config.optInt("height")} · ${config.optInt("steps")} 步\n" +
                    "缓存 ${config.optString("anima_graph_cache", "默认")} · CFG ${config.optInt("cfg_x100") / 100f}", style = MaterialTheme.typography.bodySmall)
            } ?: Text("这份报告缺少生成配置；新任务会完整记录。", style = MaterialTheme.typography.bodySmall)
            task.wallMs?.let { Text("整次任务 ${String.format(Locale.ROOT, "%.2f", it / 1000.0)} 秒", style = MaterialTheme.typography.titleSmall) }
            listOf("图加载" to 19L, "图执行" to 20L, "注意力" to 22L, "输入输出校验" to 24L).forEach { (title, operation) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(title, style = MaterialTheme.typography.bodySmall)
                    Text(seconds(task.micros(operation)), style = MaterialTheme.typography.labelMedium)
                }
            }
            Text("计时为已保留记录的汇总，各阶段可能包含其他子计时，不能相加当作总耗时。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("图缓存 ${task.resident / 1_048_576} MiB / 预算 ${task.budget / 1_048_576} MiB\n原生进程峰值 RSS ${task.peakRss / 1_048_576} MiB（不含完整 DSP 占用）", style = MaterialTheme.typography.bodySmall)
            Text("采样计时覆盖 ${task.samplingSteps.size} 步" + if (task.samplingSteps.isEmpty()) "；此引擎未提供逐步分项。" else "：${task.samplingSteps.joinToString()}。旧报告或较长任务可能只保留部分步骤。", style = MaterialTheme.typography.bodySmall)
        }
        "逐步" -> if (task == null || task.samplingSteps.isEmpty()) Text("暂无逐步计时", style = MaterialTheme.typography.bodySmall) else task.samplingSteps.forEach { step ->
            OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("第 $step 步", style = MaterialTheme.typography.titleSmall)
                Text("加载 ${seconds(task.micros(19, 2, step))} · 执行 ${seconds(task.micros(20, 2, step))}\n注意力 ${seconds(task.micros(22, 2, step))} · 校验 ${seconds(task.micros(24, 2, step))}", style = MaterialTheme.typography.bodySmall)
            } }
        }
        "错误" -> {
            val errors = task?.errors.orEmpty()
            if (errors.isEmpty()) Text("当前任务未记录错误", style = MaterialTheme.typography.bodySmall)
            else SelectionContainer { Text(errors.joinToString("\n") { it.toString() }, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
        }
        else -> SelectionContainer { Text(report, Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
            style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
    }
}

private fun seconds(micros: Long): String = String.format(Locale.ROOT, "%.2f 秒", micros / 1_000_000.0)
