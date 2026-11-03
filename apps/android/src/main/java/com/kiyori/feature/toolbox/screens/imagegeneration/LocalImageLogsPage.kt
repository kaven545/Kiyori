package com.kiyori.feature.toolbox.screens.imagegeneration

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.ui.Alignment
import com.kiyori.feature.toolbox.screens.anima.AnimaDiagnosticsPanel
import com.kiyori.integration.ai.anima.AnimaGenerationState
import kotlinx.coroutines.delay

@Composable
internal fun LocalImageLogsPage(state: AnimaGenerationState) {
    var elapsed by remember { mutableLongStateOf(0) }
    LaunchedEffect(state.requestId, state.running) {
        if (state.running) while (true) {
            elapsed = (android.os.SystemClock.elapsedRealtime() - state.startedElapsedMs).coerceAtLeast(0)
            delay(1000)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("运行阶段、耗时与资源", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), elevation = CardDefaults.cardElevation(2.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LocalImageBadge(Icons.Outlined.CheckCircle)
                    Text(state.phase, style = MaterialTheme.typography.titleSmall)
                }
                if (state.running) {
                    Text("已运行 ${elapsed / 60000} 分 ${(elapsed / 1000) % 60} 秒 · ${state.requestedSteps} 个采样步")
                    if (state.total > 0) {
                        LinearProgressIndicator(progress = { (state.completed.toFloat() / state.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Text("阶段进度 ${state.completed} / ${state.total}（含编码与解码）", style = MaterialTheme.typography.labelSmall)
                    } else LinearProgressIndicator(Modifier.fillMaxWidth())
                } else Text("导出诊断后可对比相同模型、尺寸、种子与步数的耗时。", style = MaterialTheme.typography.bodySmall)
                Text("应用进程与推理进程的内存分别记录；RSS / PSS 不等于 DSP 或整机总占用。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        AnimaDiagnosticsPanel(autoRefresh = state.running, separateContent = true) { report -> LocalImageLogContent(report) }
    }
}
