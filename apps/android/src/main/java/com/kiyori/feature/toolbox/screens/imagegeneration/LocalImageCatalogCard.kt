package com.kiyori.feature.toolbox.screens.imagegeneration

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kiyori.data.imagegeneration.*
import com.kiyori.runtime.imagegeneration.LocalImageImportService
import com.kiyori.ui.components.KiyoriCompactTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.ui.Alignment

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalImageCatalogFilters(query: String, onQuery: (String) -> Unit, filter: String, onFilter: (String) -> Unit,
    source: LocalImageDownloadSource, onSource: (LocalImageDownloadSource) -> Unit, enabled: Boolean) {
    KiyoriCompactTextField(query, onQuery, Modifier.fillMaxWidth(), placeholder = { Text("搜索名称或模型类型") },
        leadingIcon = { Icon(Icons.Outlined.Search, "搜索模型", Modifier.size(20.dp)) }, shape = MaterialTheme.shapes.medium, singleLine = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("全部", "已安装", "MNN", "QNN", "DiT").forEach { name ->
            FilterChip(filter == name, { onFilter(name) }, label = { Text(name, style = MaterialTheme.typography.bodySmall) })
        }
    }
    if (filter != "已安装") FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LocalImageDownloadSource.entries.forEach { value ->
            FilterChip(source == value, { onSource(value) }, enabled = enabled, label = { Text(value.title) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalImageCatalogCard(spec: LocalImageDownloadSpec, state: LocalImageLibraryState, source: LocalImageDownloadSource,
    running: Boolean, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val library = remember(context) { LocalImageLibrary.get(context) }
    var error by rememberSaveable(spec.modelId) { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val installed = state.models.any { it.id == spec.modelId }
    val pending = state.pendingDownloads[spec.modelId] ?: 0L
    val active = state.busy && state.downloadModelId == spec.modelId
    val unsupported = spec.unsupportedReason()
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.ViewInAr, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                Text(spec.name, style = MaterialTheme.typography.titleSmall)
            }
            Text("${spec.format.title} · ${String.format(java.util.Locale.ROOT, "%.2f", spec.archiveBytes / 1e9)} GB",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(spec.description.ifBlank { "作者原版 Turbo · 固定 1024 画布，比例区域输出" }, style = MaterialTheme.typography.bodySmall)
            Text("安装需约 ${String.format(java.util.Locale.ROOT, "%.1f", (spec.archiveBytes + spec.unpackedBytes + 512L * 1024 * 1024) / 1e9)} GB 可用存储 · 遵守原模型许可",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            unsupported?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (active) {
                Text(state.message.orEmpty(), style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { if (state.totalBytes > 0) (state.bytes.toFloat() / state.totalBytes).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth())
                Text("${state.bytes / 1_000_000} / ${state.totalBytes / 1_000_000} MB", style = MaterialTheme.typography.labelSmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled = !state.busy && !running && unsupported == null, onClick = {
                    if (installed) onSelect(spec.modelId) else try {
                        ContextCompat.startForegroundService(context, Intent(context, LocalImageImportService::class.java)
                            .setAction(LocalImageImportService.DOWNLOAD_MODEL).putExtra("model_id", spec.modelId).putExtra("source", source.name))
                        error = null
                    } catch (failure: Exception) { error = localImageFailure(failure) }
                }) { Text(if (installed) "使用此模型" else if (pending > 0) "继续下载并安装" else "下载并安装") }
                if (active) TextButton(onClick = library::cancel) { Text("取消") }
                else if (pending > 0 && !state.busy) TextButton(onClick = { confirmClear = true }) { Text("清理下载") }
                TextButton(onClick = { uri.openUri("https://huggingface.co/${spec.repo}/tree/${spec.revision}") }) { Text("来源与许可") }
            }
        }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("清理 ${spec.name} 的下载？") },
        text = { Text("删除此模型已下载的 ${pending / 1_000_000} MB 缓存，下次需要重新下载。已安装模型和作品保留。") },
        confirmButton = { TextButton(enabled = !state.busy && !running, onClick = { confirmClear = false; library.clearDownload(spec.modelId) }) { Text("清理") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } })
}
