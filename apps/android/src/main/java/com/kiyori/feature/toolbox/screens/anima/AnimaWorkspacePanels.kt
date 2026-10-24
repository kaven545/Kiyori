package com.kiyori.feature.toolbox.screens.anima

import android.app.ActivityManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.data.anima.AnimaResultStore
import com.kiyori.data.anima.AnimaSavedImage
import com.kiyori.data.anima.AnimaDiagnostics
import com.kiyori.platform.storage.KiyoriPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AnimaResourceCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var memory by remember { mutableStateOf<ActivityManager.MemoryInfo?>(null) }
    var storage by remember { mutableStateOf<Long?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    suspend fun refresh() {
        loading = true
        try {
            val info = withContext(Dispatchers.IO) {
                ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) } to
                    KiyoriPaths.animaModelsDir(context).usableSpace
            }
            memory = info.first; storage = info.second; failed = false
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { AnimaDiagnostics.recordFailure("读取设备资源", "ANIMA_RESOURCE_READ_FAILED", failure); failed = true }
        finally { loading = false }
    }
    LaunchedEffect(Unit) { refresh() }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("设备资源", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(enabled = !loading, onClick = { scope.launch { refresh() } }) { Text(if (loading) "读取中…" else "刷新") }
            }
            memory?.let {
                Text("可用内存 ${it.availMem / 1024 / 1024} / ${it.totalMem / 1024 / 1024} MB", style = MaterialTheme.typography.bodyMedium)
                if (it.totalMem > 0) LinearProgressIndicator(progress = { (it.availMem.toDouble() / it.totalMem).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                if (it.lowMemory) Text("系统报告内存紧张，请先释放内存。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            storage?.let { Text("应用所在存储可用 ${String.format(java.util.Locale.ROOT, "%.1f", it / 1_000_000_000.0)} GB", style = MaterialTheme.typography.bodySmall) }
            if (failed) Text("资源信息读取失败，可点击刷新。", color = MaterialTheme.colorScheme.error)
            Text("这是当前快照；内存充足不代表 NPU 执行已验收。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnimaHistorySheet(onDismiss: () -> Unit, onSelect: (AnimaSavedImage) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var images by remember { mutableStateOf<List<AnimaSavedImage>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    suspend fun refresh() {
        loading = true
        try {
            images = withContext(Dispatchers.IO) { AnimaResultStore(KiyoriPaths.animaResultsDir(context)).list() }
            failed = false
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { AnimaDiagnostics.recordFailure("读取历史", "ANIMA_HISTORY_READ_FAILED", failure); failed = true }
        finally { loading = false }
    }
    LaunchedEffect(Unit) { refresh() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("作品历史", style = MaterialTheme.typography.titleLarge)
            Text("最近 50 张本机作品 · 选择后可预览、导出或复用参数", style = MaterialTheme.typography.bodySmall)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failed) Text("历史读取失败，请检查作品文件是否完整。", color = MaterialTheme.colorScheme.error)
            if (!loading && !failed && images.isEmpty()) Text("还没有生成作品。成功生成后会自动保存在这里。")
            TextButton(enabled = !loading, onClick = { scope.launch { refresh() } }) { Text("刷新历史") }
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(images, key = { it.id }) { image ->
                    OutlinedCard(onClick = { onSelect(image) }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(image.image, "历史作品缩略图", Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)))
                            Column(Modifier.weight(1f)) {
                                Text(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(image.metadata.lastModified())), style = MaterialTheme.typography.titleSmall)
                                Text("512 × 512 · 查看作品", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
