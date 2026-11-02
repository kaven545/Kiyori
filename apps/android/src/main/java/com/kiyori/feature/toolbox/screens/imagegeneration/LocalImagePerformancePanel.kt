package com.kiyori.feature.toolbox.screens.imagegeneration

import android.app.ActivityManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kiyori.data.imagegeneration.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalImagePerformancePanel(busy: Boolean) {
    val context = LocalContext.current
    val store = remember(context) { LocalImageWorkspaceStore(context) }
    var settings by remember { mutableStateOf(store.performance()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val memory = remember { ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) } }
    fun save(value: LocalImagePerformance) {
        saving = true
        scope.launch {
            try { withContext(Dispatchers.IO) { store.savePerformance(value) }; settings = value; error = null }
            catch (failure: Exception) { error = localImageFailure(failure) }
            finally { saving = false }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("物理内存 %.1f GiB · 进入设置时可用 %.1f GiB\n设置应用于下一次生成；不限制12GB设备选择，开始前重新核对可用内存。".format(java.util.Locale.ROOT,
            memory.totalMem.toDouble() / LocalImagePerformance.GIB, memory.availMem.toDouble() / LocalImagePerformance.GIB), style = MaterialTheme.typography.bodyMedium)
        Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            MemorySwitch("SDXL 低内存模式", "分阶段加载文本、扩散与解码模型，用完释放；关闭中间预览。支持 MNN 与 QNN。",
                settings.sdxlLowRam, !busy && !saving && !settings.largeMemory) { save(settings.copy(sdxlLowRam = it)) }
            HorizontalDivider()
            MemorySwitch("Anima 低内存模式", "默认逐图释放。关闭后复用辅助图；开启大内存或 DiT 加速时，统一画布改为按预算保留扩散图。",
                settings.animaLowRam, !busy && !saving && !settings.largeMemory) { save(settings.copy(animaLowRam = it)) }
            HorizontalDivider()
            MemorySwitch("大内存加速模式", "允许12GB设备开启。通用 Anima 至少需要2 GiB可用内存；每步根据当前余量继续增加常驻图，源文件预算上限4 GiB，并为运行和解码保留余量。固定 SDXL / Anima 整组常驻需6 GiB可用内存。",
                settings.largeMemory, !busy && !saving) { save(settings.copy(largeMemory = it)) }
            HorizontalDivider()
            MemorySwitch("DiT 加速", "通用 Anima：按可用内存复用扩散图，覆盖其低内存设置。Z-Image / Klein / Qwen Image / Krea：扩散权重常驻，需6 GiB可用内存。计算仍使用HTP，任务结束释放。",
                settings.ditResident, !busy && !saving) { save(settings.copy(ditResident = it)) }
        } }
        Text("通用 Anima：大内存模式优先采用动态扩容，单开 DiT 加速采用启动时的均衡预算。两者共用同一缓存；解码前和任务结束释放。预算按模型源文件计算，不等于实际 DSP 占用；实际命中与常驻量记录在日志。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("色彩校正", style = MaterialTheme.typography.titleMedium)
            Text("仅 SDXL QNN。使用 Lab 调整黑位、色度与色相，作为派生作品保存，同时保留原始 PNG。此选项是观感调整，需要与你的 PC 参考图对照。",
                style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("关闭", "轻度", "标准", "较强").forEachIndexed { index, label ->
                    FilterChip(settings.colorCorrection == index, { save(settings.copy(colorCorrection = index)) },
                        enabled = !busy && !saving, label = { Text(label) })
                }
            }
        } }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun MemorySwitch(title: String, detail: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.padding(top = 2.dp).semantics { contentDescription = title })
    }
}
