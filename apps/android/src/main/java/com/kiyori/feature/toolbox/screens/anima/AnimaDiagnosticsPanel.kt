package com.kiyori.feature.toolbox.screens.anima

import android.os.Build
import android.content.ClipData
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.kiyori.data.anima.AnimaDiagnostics
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 文件选择期间冻结内容；刷新日志或页面重建不能悄悄改变本次导出的报告。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnimaDiagnosticsPanel(autoRefresh: Boolean = false, separateContent: Boolean = false, content: (@Composable (String) -> Unit)? = null) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val snapshot = pending
        pending = null
        if (uri != null && snapshot != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "w").use { stream ->
                        requireNotNull(stream).write(snapshot.toByteArray(Charsets.UTF_8))
                    }
                }
                status = "诊断日志已导出"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { AnimaDiagnostics.recordFailure("导出日志", "ANIMA_LOG_EXPORT_FAILED", failure); status = "导出失败，请选择可写的位置。" }
        }
    }
    suspend fun refresh() {
        loading = true
        try {
            val snapshot = AnimaDiagnostics.snapshot()
            report = "设备：${Build.MANUFACTURER} ${Build.MODEL} / ${Build.HARDWARE}\nAndroid ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}\n" + snapshot
            status = if (KiyoriLogger.enableFileLogging) "已刷新 · 最多显示最近 256 条事件" else "当前进程文件日志已关闭，只能读取此前记录。"
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { AnimaDiagnostics.recordFailure("读取日志", "ANIMA_LOG_READ_FAILED", failure); status = "日志读取失败，请稍后刷新。" }
        finally { loading = false }
    }
    LaunchedEffect(autoRefresh) {
        refresh()
        while (autoRefresh) { kotlinx.coroutines.delay(2000); refresh() }
    }
    Card(Modifier.fillMaxWidth(), colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("诊断日志", style = MaterialTheme.typography.titleMedium)
            Text("生成失败后刷新，再复制或导出给开发者。包含阶段、进度、运行时版本与错误原因；不会上传。",
                style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !loading, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp), onClick = { scope.launch { refresh() } }) {
                    DiagnosticActionLabel(if (loading) "读取中…" else "刷新日志", Icons.Outlined.Refresh, separateContent)
                }
                OutlinedButton(enabled = report.isNotBlank(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp), onClick = {
                    val snapshot = report
                    scope.launch {
                        try { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Anima 诊断日志", snapshot))); status = "诊断日志已复制" }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { AnimaDiagnostics.recordFailure("复制日志", "ANIMA_LOG_COPY_FAILED", failure); status = "复制失败，请尝试导出日志。" }
                    }
                }) { DiagnosticActionLabel("复制日志", Icons.Outlined.ContentCopy, separateContent) }
                OutlinedButton(enabled = report.isNotBlank() && pending == null, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp), onClick = {
                    pending = report
                    try { export.launch("Anima-diagnostics-${System.currentTimeMillis()}.txt") }
                    catch (failure: Exception) { AnimaDiagnostics.recordFailure("导出日志", "ANIMA_LOG_EXPORT_FAILED", failure); pending = null; status = "无法打开文件选择器，请尝试复制日志。" }
                }) { DiagnosticActionLabel("导出日志", Icons.Outlined.IosShare, separateContent) }
                TextButton(enabled = !loading && pending == null, onClick = { confirmClear = true }) { DiagnosticActionLabel("清空日志", Icons.Outlined.DeleteOutline, separateContent) }
            }
            if (!separateContent) status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (!separateContent && report.isNotBlank() && content != null) content(report)
            else if (!separateContent && report.isNotBlank()) SelectionContainer {
                Text(report, modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
            if (!separateContent) Text("不含画面描述、分词、下载凭据或私有路径。重启应用可能清空本次会话日志，请先导出。旧版本丢失的详情无法恢复。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (separateContent) {
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (report.isNotBlank()) content?.invoke(report)
    }
    if (confirmClear) AlertDialog(onDismissRequest = { if (!loading) confirmClear = false },
        title = { Text("清空 Anima 日志？") },
        text = { Text("删除本机应用日志中的 Anima 诊断和阶段计时。其他功能的日志、模型和作品保留。正在执行的任务会继续记录新事件；已复制或导出的报告不受影响。") },
        confirmButton = { TextButton(enabled = !loading, onClick = { scope.launch {
            loading = true
            try { AnimaDiagnostics.clear(); report = ""; confirmClear = false; status = "Anima 日志已清空。后续事件仍会正常记录。" }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { AnimaDiagnostics.recordFailure("清空日志", "ANIMA_LOG_CLEAR_FAILED", failure); status = "日志清空失败，请重试。" }
            finally { loading = false }
        } }) { Text("确认清空") } },
        dismissButton = { TextButton(enabled = !loading, onClick = { confirmClear = false }) { Text("取消") } })
}

@Composable
private fun DiagnosticActionLabel(text: String, icon: ImageVector, decorated: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (decorated) Icon(icon, null, Modifier.size(16.dp))
        Text(text)
    }
}
