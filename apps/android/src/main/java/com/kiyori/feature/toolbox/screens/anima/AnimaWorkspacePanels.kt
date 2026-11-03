package com.kiyori.feature.toolbox.screens.anima

import android.app.ActivityManager
import android.os.Build
import android.os.PowerManager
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
import com.kiyori.data.anima.AnimaResultDeletionException
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.ui.components.KiyoriModalBottomDrawer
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
    var thermal by remember { mutableStateOf<Int?>(null) }
    var powerSave by remember { mutableStateOf<Boolean?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    suspend fun refresh() {
        loading = true
        try {
            val info = withContext(Dispatchers.IO) {
                val power = context.getSystemService(PowerManager::class.java)
                Triple(ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) },
                    KiyoriPaths.animaModelsDir(context).usableSpace,
                    (if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else null) to power.isPowerSaveMode)
            }
            memory = info.first; storage = info.second; thermal = info.third.first; powerSave = info.third.second; failed = false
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
            thermal?.let { status ->
                val name = listOf("正常", "轻度", "中度", "严重", "危急", "紧急", "关闭").getOrNull(status) ?: "未知"
                Text("系统热状态：$name · 省电模式${if (powerSave == true) "开" else "关"}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (status >= PowerManager.THERMAL_STATUS_SEVERE) Text("生成会继续，系统可能调整运行频率。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (failed) Text("资源信息读取失败，可点击刷新。", color = MaterialTheme.colorScheme.error)
            Text("资源信息为读取时的快照，可点击刷新查看最新状态。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnimaHistorySheet(onDismiss: () -> Unit, onSelect: (AnimaSavedImage) -> Unit,
    onDeleted: (Set<String>) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var images by remember { mutableStateOf<List<AnimaSavedImage>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var deleteIds by remember { mutableStateOf<List<String>?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var selectedImage by remember { mutableStateOf<AnimaSavedImage?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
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
    KiyoriModalBottomDrawer(
        onDismissRequest = { selectedImage?.let(onSelect) ?: onDismiss() },
        confirmDismiss = { !deleting },
    ) { dismissDrawer ->
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("作品历史", style = MaterialTheme.typography.titleLarge)
            Text("最近 50 张本机作品 · 选择后可预览、导出或复用参数", style = MaterialTheme.typography.bodySmall)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failed) Text("历史读取失败，请检查作品文件是否完整。", color = MaterialTheme.colorScheme.error)
            if (!loading && !failed && images.isEmpty()) Text("还没有生成作品。成功生成后会自动保存在这里。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !loading && !deleting, onClick = { scope.launch { refresh() } }) { Text("刷新历史") }
                TextButton(enabled = !loading && !deleting, onClick = { scope.launch {
                    deleting = true
                    try { deleteIds = withContext(Dispatchers.IO) { AnimaResultStore(KiyoriPaths.animaResultsDir(context)).snapshotIds() }
                        if (deleteIds!!.isEmpty()) { deleteIds = null; status = "没有需要清空的作品。" } }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { AnimaDiagnostics.recordFailure("清空作品", "ANIMA_RESULT_DELETE_FAILED", failure); status = "无法读取待清空的作品。" }
                    finally { deleting = false }
                } }) { Text("清空作品") }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(images, key = { it.id }) { image ->
                    OutlinedCard(onClick = {
                        // 先完成共享抽屉的退出动画，再让页面发布选择并卸载历史面板。
                        selectedImage = image
                        dismissDrawer()
                    }, enabled = !deleting, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(image.image, "历史作品缩略图", Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)))
                            Column(Modifier.weight(1f)) {
                                Text(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(image.metadata.lastModified())), style = MaterialTheme.typography.titleSmall)
                                Text("查看作品与生成参数", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(enabled = !deleting, onClick = { deleteIds = listOf(image.id) }) { Text("删除") }
                        }
                    }
                }
            }
        }
    }
    deleteIds?.let { ids -> AlertDialog(onDismissRequest = { if (!deleting) deleteIds = null },
        title = { Text(if (ids.size == 1) "删除作品？" else "清空 ${ids.size} 张作品？") },
        text = { Text("删除这些作品的本机图片和复现参数，无法撤销。已导出到相册或其他位置的副本保留；确认后新生成的作品不在删除范围内。") },
        confirmButton = { TextButton(enabled = !deleting, onClick = { scope.launch {
            deleting = true
            val removed = mutableSetOf<String>()
            try {
                withContext(Dispatchers.IO) { val store = AnimaResultStore(KiyoriPaths.animaResultsDir(context))
                    ids.forEach { store.delete(it); removed += it } }
                status = "已删除 ${removed.size} 张作品。"; deleteIds = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (failure is AnimaResultDeletionException) removed += failure.removedId
                AnimaDiagnostics.recordFailure("删除作品", "ANIMA_RESULT_DELETE_FAILED", failure)
                status = "${removed.size} 张已移出作品集；磁盘清理或其余作品未全部完成，请再次清空重试。"; deleteIds = null }
            finally { onDeleted(removed); deleting = false; refresh() }
        } }) { Text(if (deleting) "删除中…" else "确认删除") } },
        dismissButton = { TextButton(enabled = !deleting, onClick = { deleteIds = null }) { Text("取消") } }) }
}
