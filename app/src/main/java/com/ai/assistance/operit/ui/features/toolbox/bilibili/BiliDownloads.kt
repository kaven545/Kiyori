package com.ai.assistance.operit.ui.features.toolbox.bilibili

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*
import com.kiyori.platform.bilibili.biliSize
import androidx.compose.foundation.layout.FlowRow
import kotlinx.coroutines.delay

/** 只投影原下载 manager，不建立 Bilibili 下载数据库或轮询执行器。 */
@Composable
internal fun BiliDownloads(active: Boolean) {
    val context = LocalContext.current
    val manager = remember { BrowserDownloadManager.getInstance(context) }
    var tasks by remember { mutableStateOf(emptyList<BrowserDownloadTaskRecord>()) }
    var completed by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var actionError by remember { mutableStateOf<String?>(null) }
    fun perform(operation: () -> Unit) {
        actionError = null
        try { operation() } catch (_: Exception) { actionError = "操作未成功，请在全局下载管理中检查该任务或文件状态" }
    }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            tasks = manager.snapshotTasks().filter { it.sessionId?.startsWith("bilibili:") == true }.sortedByDescending { it.createdAt }
            delay(700)
        }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(!completed, { completed = false }, label = { Text("任务 ${tasks.count { it.status != BrowserDownloadStatus.COMPLETED }}") })
                FilterChip(completed, { completed = true }, label = { Text("已下载 ${tasks.count { it.status == BrowserDownloadStatus.COMPLETED }}") })
            }
            OutlinedTextField(query, { query = it }, label = { Text("搜索下载文件") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("与 Kiyori 下载管理共用任务、目录和网络设置。失败时查看原因后重试；链接过期请回到详情重新解析。", style = MaterialTheme.typography.bodySmall)
            actionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        val visible = tasks.filter { (it.status == BrowserDownloadStatus.COMPLETED) == completed && it.fileName.contains(query, true) }
        if (visible.isEmpty()) item { Text(if (query.isNotBlank()) "没有匹配的文件" else if (completed) "还没有已完成的下载" else "暂无下载任务", Modifier.padding(24.dp)) }
        items(visible, key = { it.id }) { task ->
            OutlinedCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(task.fileName, style = MaterialTheme.typography.titleSmall)
                    Text(if (task.musicProcessing && task.companionAudioUrl != null) "正在下载音轨或合并音视频…" else when (task.status) {
                        BrowserDownloadStatus.QUEUED -> "等待下载"
                        BrowserDownloadStatus.CONNECTING -> "正在连接"
                        BrowserDownloadStatus.DOWNLOADING -> "正在下载"
                        BrowserDownloadStatus.PAUSED -> "已暂停"
                        BrowserDownloadStatus.COMPLETED -> "已完成"
                        BrowserDownloadStatus.FAILED -> "下载失败"
                        else -> "已取消"
                    })
                    Text(buildString {
                        append(biliSize(task.downloadedBytes))
                        if (task.totalBytes > 0) append(" / ${biliSize(task.totalBytes)}")
                        if (task.speedBytesPerSecond > 0) append(" · ${biliSize(task.speedBytesPerSecond)}/s")
                        if (!task.musicProcessing && task.totalBytes > 0 && task.status != BrowserDownloadStatus.COMPLETED)
                            append(" · ${(task.downloadedBytes * 100 / task.totalBytes).coerceIn(0, 100)}%")
                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (task.musicProcessing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (task.totalBytes > 0 && task.status != BrowserDownloadStatus.COMPLETED) LinearProgressIndicator(
                        progress = { (task.downloadedBytes.toFloat() / task.totalBytes).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    task.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    FlowRow {
                        if (task.status == BrowserDownloadStatus.COMPLETED) {
                            TextButton(onClick = { perform { manager.openDownloadedFile(task.id) } }) { Text("打开") }
                            TextButton(onClick = { perform { manager.openDownloadLocation(task.id) } }) { Text("位置") }
                        } else {
                            if (task.status in setOf(BrowserDownloadStatus.QUEUED, BrowserDownloadStatus.CONNECTING, BrowserDownloadStatus.DOWNLOADING)) {
                                TextButton(onClick = { perform { manager.performAction(task.id, BrowserDownloadAction.PAUSE) } }) { Text("暂停") }
                                TextButton(onClick = { perform { manager.performAction(task.id, BrowserDownloadAction.CANCEL) } }) { Text("取消") }
                            }
                            if (task.supportsResumeAction()) TextButton(onClick = { perform { manager.performAction(task.id, BrowserDownloadAction.RESUME) } }) { Text("继续") }
                            if (task.status == BrowserDownloadStatus.FAILED) TextButton(onClick = { perform { manager.performAction(task.id, BrowserDownloadAction.RETRY) } }) { Text("重试") }
                        }
                    }
                }
            }
        }
    }
}
