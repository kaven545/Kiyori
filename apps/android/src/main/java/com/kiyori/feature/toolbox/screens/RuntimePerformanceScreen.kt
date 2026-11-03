package com.kiyori.feature.toolbox.screens

import android.app.ActivityManager
import android.content.Context
import android.net.TrafficStats
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import android.content.ClipData
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.R
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.performance.RuntimeCounters
import com.kiyori.runtime.performance.RuntimeRates
import com.kiyori.runtime.performance.runtimeRates
import com.kiyori.ui.components.CustomScaffold
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.ToolboxTrendChart
import java.util.Locale
import kotlinx.coroutines.*

private data class RuntimeSample(
    val counters: RuntimeCounters,
    val pssKb: Int,
    val javaBytes: Long,
    val nativeBytes: Long,
    val deviceAvailable: Long,
    val deviceTotal: Long,
)

private fun sampleRuntime(context: Context): RuntimeSample {
    val memory = Debug.MemoryInfo().also(Debug::getMemoryInfo)
    val device = ActivityManager.MemoryInfo()
    (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(device)
    val runtime = Runtime.getRuntime()
    return RuntimeSample(
        RuntimeCounters(SystemClock.elapsedRealtime(), Process.getElapsedCpuTime(),
            TrafficStats.getUidRxBytes(Process.myUid()), TrafficStats.getUidTxBytes(Process.myUid())),
        memory.totalPss, runtime.totalMemory() - runtime.freeMemory(), Debug.getNativeHeapAllocatedSize(),
        device.availMem, device.totalMem,
    )
}

/** 页面是采样生命周期唯一所有者；暂停、后台和导航离开都会取消采样并重置差分基数。 */
@Composable
fun RuntimePerformanceScreen() {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val active = LocalIsCurrentScreen.current
    var paused by rememberSaveable { mutableStateOf(false) }
    var retryGeneration by remember { mutableIntStateOf(0) }
    var latest by remember { mutableStateOf<RuntimeSample?>(null) }
    var rates by remember { mutableStateOf(RuntimeRates(null, null, null)) }
    var history by remember { mutableStateOf<List<Double?>>(emptyList()) }
    var memoryHistory by remember { mutableStateOf<List<Double?>>(emptyList()) }
    var networkHistory by remember { mutableStateOf<List<Double?>>(emptyList()) }
    var uploadHistory by remember { mutableStateOf<List<Double?>>(emptyList()) }
    var csv by remember { mutableStateOf<List<String>>(emptyList()) }
    var metric by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(active, paused, lifecycle, retryGeneration) {
        if (!active || paused) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var previous: RuntimeCounters? = null
            history = (history + null).takeLast(120)
            memoryHistory = (memoryHistory + null).takeLast(120)
            networkHistory = (networkHistory + null).takeLast(120)
            uploadHistory = (uploadHistory + null).takeLast(120)
            while (currentCoroutineContext().isActive) {
                try {
                    val sampled = withContext(Dispatchers.IO) { sampleRuntime(context) }
                    ensureActive()
                    rates = runtimeRates(previous, sampled.counters)
                    previous = sampled.counters
                    latest = sampled
                    history = (history + rates.cpuPercent).takeLast(120)
                    memoryHistory = (memoryHistory + sampled.pssKb / 1024.0).takeLast(120)
                    networkHistory = (networkHistory + rates.receivedPerSecond?.div(1024)).takeLast(120)
                    uploadHistory = (uploadHistory + rates.sentPerSecond?.div(1024)).takeLast(120)
                    csv = (csv + listOf(sampled.counters.elapsedMs, rates.cpuPercent, sampled.pssKb,
                        sampled.javaBytes, sampled.nativeBytes, rates.receivedPerSecond, rates.sentPerSecond).joinToString(",") { it?.toString().orEmpty() }).takeLast(120)
                    failed = false
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    previous = null
                    rates = RuntimeRates(null, null, null)
                    latest = null
                    failed = true
                    AppLogger.e("RuntimePerformance", "Runtime sampling failed", error)
                    // 当前页面保留明确失败；用户暂停再继续可显式重试，避免持续日志循环。
                    break
                }
                delay(1_000)
            }
        }
    }
    val unavailable = stringResource(R.string.chat_stats_unavailable)
    fun decimal(value: Double?): String = value?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: unavailable
    fun memory(bytes: Long?): String = bytes?.let { "${decimal(it / 1048576.0)} MiB" } ?: unavailable
    CustomScaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ToolboxSection("运行概览") {
                Text(if (failed) "采样已停止" else if (paused) "已暂停 · 保留当前快照" else "实时采样 · 每秒一次",
                    style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.runtime_performance_scope), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { paused = !paused }) {
                        Text(stringResource(if (paused) R.string.stream_markdown_resume else R.string.pause))
                    }
                    OutlinedButton(onClick = {
                        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", "elapsed_ms,cpu_percent,pss_kib,java_bytes,native_bytes,rx_bytes_s,tx_bytes_s\n" + csv.joinToString("\n")))) }
                    }, enabled = csv.isNotEmpty()) { Text("复制采样 CSV") }
                    TextButton(onClick = { history = emptyList(); memoryHistory = emptyList(); networkHistory = emptyList(); uploadHistory = emptyList(); csv = emptyList() }) { Text("清空趋势") }
                }
            }
            if (failed) {
                Text(stringResource(R.string.runtime_performance_failed), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { paused = false; retryGeneration++ }) { Text(stringResource(R.string.toolbox_retry)) }
            }
            ToolboxSection("最近 120 个样本") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("CPU", "内存", "接收流量", "发送流量").forEachIndexed { index, title ->
                        FilterChip(selected = metric == index, onClick = { metric = index }, label = { Text(title) })
                    }
                }
                ToolboxTrendChart(when (metric) { 1 -> memoryHistory; 2 -> networkHistory; 3 -> uploadHistory; else -> history },
                    when (metric) { 1 -> "MiB"; 2, 3 -> "KiB/s"; else -> "%" }, if (metric == 0) 100.0 else 1.0)
            }
            MetricRow(stringResource(R.string.runtime_performance_cpu), "${decimal(rates.cpuPercent)} %", "100% 表示占满一个逻辑核心，多核心可超过 100%。")
            MetricRow("PSS", memory(latest?.pssKb?.toLong()?.times(1024)))
            MetricRow("Java heap", memory(latest?.javaBytes))
            MetricRow("Native heap", memory(latest?.nativeBytes))
            MetricRow(stringResource(R.string.runtime_performance_device_memory),
                "${memory(latest?.deviceAvailable)} / ${memory(latest?.deviceTotal)}")
            latest?.let { sample -> ToolboxSection("设备内存余量") {
                LinearProgressIndicator(progress = { (sample.deviceAvailable.toDouble() / sample.deviceTotal.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text("应用 PSS 包含按比例分摊的共享内存；Java 与 Native heap 不应直接相加当作总占用。", style = MaterialTheme.typography.bodySmall)
            } }
            MetricRow(stringResource(R.string.runtime_performance_uid_rx), "${decimal(rates.receivedPerSecond?.div(1024))} KiB/s")
            MetricRow(stringResource(R.string.runtime_performance_uid_tx), "${decimal(rates.sentPerSecond?.div(1024))} KiB/s")
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String, description: String? = null) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall)
            description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
