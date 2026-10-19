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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalIsCurrentScreen
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.performance.RuntimeCounters
import com.kiyori.runtime.performance.RuntimeRates
import com.kiyori.runtime.performance.runtimeRates
import com.kiyori.ui.components.CustomScaffold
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
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(active, paused, lifecycle, retryGeneration) {
        if (!active || paused) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var previous: RuntimeCounters? = null
            while (currentCoroutineContext().isActive) {
                try {
                    val sampled = withContext(Dispatchers.IO) { sampleRuntime(context) }
                    ensureActive()
                    rates = runtimeRates(previous, sampled.counters)
                    previous = sampled.counters
                    latest = sampled
                    history = (history + rates.cpuPercent).takeLast(120)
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
            Text(stringResource(R.string.runtime_performance_scope), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { paused = !paused }) {
                Text(stringResource(if (paused) R.string.stream_markdown_resume else R.string.pause))
            }
            if (failed) {
                Text(stringResource(R.string.runtime_performance_failed), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { paused = false; retryGeneration++ }) { Text(stringResource(R.string.toolbox_retry)) }
            }
            MetricRow(stringResource(R.string.runtime_performance_cpu), "${decimal(rates.cpuPercent)} %")
            val color = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxWidth().height(96.dp)) {
                val peak = maxOf(100.0, history.filterNotNull().maxOrNull() ?: 100.0)
                history.zipWithNext().forEachIndexed { index, (from, to) ->
                    if (from != null && to != null) {
                        val step = size.width / (history.size - 1).coerceAtLeast(1)
                        drawLine(color, Offset(index * step, size.height * (1 - from / peak).toFloat()),
                            Offset((index + 1) * step, size.height * (1 - to / peak).toFloat()), 2.dp.toPx())
                    }
                }
            }
            MetricRow("PSS", memory(latest?.pssKb?.toLong()?.times(1024)))
            MetricRow("Java heap", memory(latest?.javaBytes))
            MetricRow("Native heap", memory(latest?.nativeBytes))
            MetricRow(stringResource(R.string.runtime_performance_device_memory),
                "${memory(latest?.deviceAvailable)} / ${memory(latest?.deviceTotal)}")
            MetricRow(stringResource(R.string.runtime_performance_uid_rx), "${decimal(rates.receivedPerSecond?.div(1024))} KiB/s")
            MetricRow(stringResource(R.string.runtime_performance_uid_tx), "${decimal(rates.sentPerSecond?.div(1024))} KiB/s")
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall)
        }
    }
}
