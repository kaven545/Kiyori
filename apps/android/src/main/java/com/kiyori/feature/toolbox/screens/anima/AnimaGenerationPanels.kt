package com.kiyori.feature.toolbox.screens.anima

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.data.anima.AnimaDiagnostics
import com.kiyori.data.anima.AnimaOutputCopies
import com.kiyori.data.anima.AnimaOutputSettingsStore
import com.kiyori.data.anima.AnimaSavedImage
import com.kiyori.integration.ai.anima.AnimaGenerationState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AnimaGenerationProgress(state: AnimaGenerationState, onCancel: () -> Unit, showCancel: Boolean = true) {
    val elapsed by produceState(0L, state.requestId, state.startedElapsedMs) {
        while (isActive) {
            value = if (state.startedElapsedMs > 0) (SystemClock.elapsedRealtime() - state.startedElapsedMs).coerceAtLeast(0) / 1000 else 0
            delay(1000)
        }
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(state.phase, style = MaterialTheme.typography.titleMedium)
            Text("已用时 ${elapsed / 60} 分 ${elapsed % 60} 秒", style = MaterialTheme.typography.bodySmall)
            if (state.total > 0) {
                Text(if (state.phase == "NPU 去噪" && state.total == state.requestedSteps.toLong() * 4)
                    "已完成 ${state.completed / 4} / ${state.requestedSteps} 步 · 图 ${state.completed} / ${state.total}"
                    else "当前阶段 ${state.completed} / ${state.total}", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { (state.completed.toDouble() / state.total).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.phase == "保存副本") Text("原作品已保存。此时取消只停止外部副本保存。", style = MaterialTheme.typography.bodySmall)
            Text("发热状态仅用于诊断，应用不会因此主动停止生成；实际频率由系统管理。", style = MaterialTheme.typography.bodySmall)
            if (showCancel) TextButton(enabled = !state.cancelling, onClick = onCancel) { Text(if (state.cancelling) "正在取消" else "取消本次任务") }
        }
    }
}

/** 与作品身份一同keyed；离开作品时取消未完成副本，不触碰原作品。 */
@Composable
internal fun AnimaOutputCopyActions(image: AnimaSavedImage, generation: AnimaGenerationState, busy: Boolean, onSettings: () -> Unit) {
    key(image.id) {
        val context = LocalContext.current
        val store = remember(context) { AnimaOutputSettingsStore.get(context) }
        val settings by store.state.collectAsState()
        val scope = rememberCoroutineScope()
        var saving by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<String?>(null) }
        var failed by remember { mutableStateOf(false) }
        val current = generation.resultId == image.id
        if (current && generation.outputSaved) Text("原图副本已保存到任务的默认目录。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary)
        if (current && generation.outputError != null) {
            Text("作品已生成，外部副本未完成。请检查目录授权后补存；原作品和参数保留。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
            Text(generation.outputError, style = MaterialTheme.typography.labelSmall)
        }
        if (settings.directoryUri != null) OutlinedButton(enabled = !busy && !saving, onClick = {
            val target = settings.directoryUri ?: return@OutlinedButton
            scope.launch {
                saving = true
                try {
                    withContext(Dispatchers.IO) {
                        val job = coroutineContext
                        AnimaOutputCopies.write(context, target, image) { !job.isActive }
                    }
                    message = "原图副本已保存到当前默认目录。"; failed = false
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    AnimaDiagnostics.recordFailure("保存副本", AnimaOutputCopies.failureCode(failure), failure)
                    message = "副本保存失败，请在设置中重新授权目录后重试。原作品保留。"; failed = true
                } finally { saving = false }
            }
        }) { Text(if (saving) "正在保存副本…" else if (current && generation.outputError != null) "补存到默认目录" else "保存原图到默认目录") }
        else TextButton(onClick = onSettings) { Text("设置自动保存位置") }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        if (current && generation.outputError != null) TextButton(onClick = onSettings) { Text("检查保存位置") }
    }
}
