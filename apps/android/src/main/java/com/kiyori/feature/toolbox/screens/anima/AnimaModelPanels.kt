package com.kiyori.feature.toolbox.screens.anima

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kiyori.data.anima.AnimaCanvases
import com.kiyori.data.anima.AnimaHaremManifest
import com.kiyori.data.anima.AnimaModelRow

/** 仅投影同一模型库的状态；不在页面内复制安装/下载状态机。 */
@Composable
internal fun AnimaPrimaryModelCard(row: AnimaModelRow, busy: Boolean, supported: Boolean,
    onInstall: () -> Unit, onCreate: () -> Unit, onManage: () -> Unit, onClear: () -> Unit) {
    val ready = row.installed && !row.damaged
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text("A", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.headlineSmall)
                }
                Column(Modifier.weight(1f)) {
                    Text("Anima Harem", style = MaterialTheme.typography.titleLarge)
                    Text("W8A16 · 约 1MP · 本地 NPU", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(when {
                row.damaged -> "模型文件损坏，需要重新安装"
                ready -> "已就绪 · ${row.supportedSteps.joinToString(" / ")} 步"
                row.pendingDamaged -> "下载缓存异常，请先清理后重试"
                row.pendingBytes > 0 -> "下载已暂停 · 保留 ${formatAnimaGb(row.pendingBytes)} GB"
                else -> "首次使用，下载一次即可离线创作"
            }, style = MaterialTheme.typography.labelLarge,
                color = if (row.damaged || row.pendingDamaged) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            Text("人像、风景、壁纸与近方形，安装后可直接切换五种画布，无需分别下载模型。",
                style = MaterialTheme.typography.bodyMedium)
            when {
                row.damaged -> OutlinedButton(onClick = onManage, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("管理损坏的模型") }
                ready -> Button(onClick = onCreate, enabled = !busy && supported, modifier = Modifier.fillMaxWidth()) { Text("立即创作") }
                else -> Button(onClick = onInstall, enabled = !busy && !row.pendingDamaged, modifier = Modifier.fillMaxWidth()) {
                    Text(if (row.pendingBytes > 0) "继续下载并安装" else "一键下载并安装")
                }
            }
            if (ready && !row.supportedSteps.containsAll(listOf(6, 8, 10, 12))) {
                OutlinedButton(onClick = onInstall, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("补全 6 / 10 步 · 16.65 MB") }
                Text("已有 8 / 12 步可直接使用；补全只下载新增配方。", style = MaterialTheme.typography.bodySmall)
            }
            if (!ready) Text("完整下载约 ${formatAnimaGb(AnimaHaremManifest.DOWNLOAD_BYTES + AnimaHaremManifest.EXTRA_BYTES)} GB，"
                + "安装约 ${formatAnimaGb(AnimaHaremManifest.TOTAL_BYTES + AnimaHaremManifest.EXTRA_BYTES)} GB，另预留 512 MiB。自动校验、配置；中断后可继续。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!supported) Text("生成需要 Android 15+、天玑 9400 / 9400+（MT6991）。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (row.pendingBytes > 0 || row.pendingDamaged) TextButton(enabled = !busy, onClick = onClear) { Text("清理下载缓存") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnimaCanvasSelector(width: Int, height: Int, enabled: Boolean, onSelect: (Int, Int) -> Unit) {
    val outline = MaterialTheme.colorScheme.outline
    val active = MaterialTheme.colorScheme.primary
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimaCanvases.harem.forEach { canvas ->
            val chosen = width == canvas.width && height == canvas.height
            val name = when {
                canvas.width == 896 -> "人像"
                canvas.width == 1152 -> "风景"
                canvas.width == 768 -> "手机壁纸"
                canvas.width == 1344 -> "桌面壁纸"
                else -> "近方形"
            }
            OutlinedCard(onClick = { onSelect(canvas.width, canvas.height) }, enabled = enabled,
                modifier = Modifier.width(120.dp).semantics { selected = chosen; role = Role.RadioButton },
                colors = CardDefaults.outlinedCardColors(containerColor =
                    if (chosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Canvas(Modifier.size(48.dp)) {
                        val scale = (size.minDimension - 8.dp.toPx()) / maxOf(canvas.width, canvas.height)
                        val extent = Size(canvas.width * scale, canvas.height * scale)
                        drawRect(if (chosen) active else outline,
                            topLeft = Offset((size.width - extent.width) / 2, (size.height - extent.height) / 2),
                            size = extent, style = Stroke(2.dp.toPx()))
                    }
                    Text(name, style = MaterialTheme.typography.labelLarge)
                    Text("${canvas.width} × ${canvas.height}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun formatAnimaGb(bytes: Long): String = String.format(java.util.Locale.ROOT, "%.2f", bytes / 1_000_000_000.0)
