package com.kiyori.feature.toolbox.screens

import android.app.ActivityManager
import android.content.ClipData
import android.content.Context
import android.net.TrafficStats
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.performance.RuntimeCounters
import com.kiyori.runtime.performance.RuntimeRates
import com.kiyori.runtime.performance.runtimeRates
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.ToolboxForm
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.ToolboxTrendChart
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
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
    val feedback = rememberKiyoriSnackbarFeedback()
    val unavailable = stringResource(R.string.chat_stats_unavailable)
    fun decimal(value: Double?): String = value?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: unavailable
    fun memory(bytes: Long?): String = bytes?.let { "${decimal(it / 1048576.0)} MiB" } ?: unavailable
    Box(Modifier.fillMaxSize()) {
        ToolboxForm {
            ToolboxSection("运行概览", Icons.Outlined.Speed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (failed) "采样已停止" else if (paused) "已暂停 · 保留当前快照" else "实时采样 · 每秒一次",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                    )
                    KiyoriStatusBadge(
                        label = when {
                            failed -> "异常"
                            paused -> "已暂停"
                            else -> "采样中 · ${csv.size}"
                        },
                        containerColor = when {
                            failed -> MaterialTheme.colorScheme.errorContainer
                            paused -> MaterialTheme.colorScheme.surfaceVariant
                            else -> MaterialTheme.colorScheme.primaryContainer
                        },
                        contentColor = when {
                            failed -> MaterialTheme.colorScheme.onErrorContainer
                            paused -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    )
                }
                Text(
                    stringResource(R.string.runtime_performance_scope),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { paused = !paused },
                        shape = KiyoriUiShapes.pill,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(
                            if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (paused) R.string.stream_markdown_resume else R.string.pause))
                    }
                    OutlinedButton(
                        onClick = {
                            val count = csv.size
                            val payload = "elapsed_ms,cpu_percent,pss_kib,java_bytes,native_bytes,rx_bytes_s,tx_bytes_s\n" +
                                csv.joinToString("\n")
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", payload)))
                                feedback.show("已复制 $count 条采样数据（CSV）")
                            }
                        },
                        enabled = csv.isNotEmpty(),
                        shape = KiyoriUiShapes.pill,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("复制 CSV")
                    }
                    TextButton(
                        onClick = {
                            history = emptyList()
                            memoryHistory = emptyList()
                            networkHistory = emptyList()
                            uploadHistory = emptyList()
                            csv = emptyList()
                            feedback.show("已清空采样趋势")
                        },
                        enabled = csv.isNotEmpty() || history.isNotEmpty(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("清空趋势")
                    }
                }
            }
            if (failed) {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.runtime_performance_failed), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { paused = false; retryGeneration++ }) { Text(stringResource(R.string.toolbox_retry)) }
                    }
                }
            }
            ToolboxSection("最近 120 个样本", Icons.Outlined.ShowChart) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("CPU", "内存", "接收流量", "发送流量").forEachIndexed { index, title ->
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = title,
                            selected = metric == index,
                            onClick = { metric = index },
                            compact = true,
                        )
                    }
                }
                ToolboxTrendChart(
                    when (metric) {
                        1 -> memoryHistory
                        2 -> networkHistory
                        3 -> uploadHistory
                        else -> history
                    },
                    when (metric) {
                        1 -> "MiB"
                        2, 3 -> "KiB/s"
                        else -> "%"
                    },
                    if (metric == 0) 100.0 else 1.0,
                )
            }
            ToolboxSection("资源与网络指标", Icons.Outlined.Memory) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        label = stringResource(R.string.runtime_performance_cpu),
                        value = "${decimal(rates.cpuPercent)} %",
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "应用 PSS",
                        value = memory(latest?.pssKb?.toLong()?.times(1024)),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        label = "Java Heap",
                        value = memory(latest?.javaBytes),
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "Native Heap",
                        value = memory(latest?.nativeBytes),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        label = stringResource(R.string.runtime_performance_uid_rx),
                        value = "${decimal(rates.receivedPerSecond?.div(1024))} KiB/s",
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = stringResource(R.string.runtime_performance_uid_tx),
                        value = "${decimal(rates.sentPerSecond?.div(1024))} KiB/s",
                        modifier = Modifier.weight(1f),
                    )
                }
                latest?.let { sample ->
                    val freeRatio = (sample.deviceAvailable.toDouble() / sample.deviceTotal.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "可用内存（剩余 ${(freeRatio * 100).toInt()}%）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    "${memory(sample.deviceAvailable)} / ${memory(sample.deviceTotal)}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            LinearProgressIndicator(progress = { freeRatio }, modifier = Modifier.fillMaxWidth())
                            Text(
                                "100% CPU 表示占满一个逻辑核；PSS 含按比例分摊的共享内存，Java 与 Native Heap 不应直接相加。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
