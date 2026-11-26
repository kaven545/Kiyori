package com.kiyori.feature.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.player.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.PlayerDebugLogBuffer
import com.kiyori.runtime.player.PlayerDebugLogFilter
import com.kiyori.runtime.player.PlayerDebugLogLevel
import com.kiyori.runtime.player.PlayerSessionState
import com.kiyori.runtime.player.buildPlayerDebugLogReport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun PlayerLogDialog(state: PlayerSessionState, onDismiss: () -> Unit, onBack: () -> Unit) {
    PlayerPanelFrame("播放诊断", onBack = onBack, onDismiss = onDismiss) { PlayerDiagnosticsContent(state) }
}

@Composable
internal fun ColumnScope.PlayerDiagnosticsContent(state: PlayerSessionState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf(PlayerDebugLogFilter.ALL) }
    var revision by remember { mutableLongStateOf(PlayerDebugLogBuffer.revision.value) }
    var confirmClear by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val snapshot = remember(revision, filter) { PlayerDebugLogBuffer.snapshotState(filter) }
    LaunchedEffect(Unit) { while (true) { delay(300); revision = PlayerDebugLogBuffer.revision.value } }
    LaunchedEffect(confirmClear) { if (confirmClear) { delay(3_000); confirmClear = false } }

    // 筛选与操作固定；概况放入正文列表，短横屏和大字体也有可滚动的日志空间。
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PlayerDebugLogFilter.entries.forEach { candidate ->
            TextButton({ filter = candidate; confirmClear = false },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (filter == candidate) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent,
                    contentColor = if (filter == candidate) PlayerPopupText else PlayerPopupMutedText)) {
                Text(candidate.displayName, maxLines = 1)
            }
        }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "summary") {
            Surface(shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${snapshot.lineCount} 条 · 最新在前", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = PlayerPopupMutedText)
                        TextButton({ details = !details }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text(if (details) "收起概况" else "播放概况") }
                    }
                    if (details) {
                        DiagnosticValue("内核", "${state.runtimeState} · PID ${state.runtimeProcessId ?: "未连接"}")
                        DiagnosticValue("解码", listOfNotNull(state.videoCodec, state.activeHardwareDecoder ?: "软件解码").joinToString(" · "))
                        DiagnosticValue("超分", formatAnime4KMode(state.anime4KMode).first)
                        DiagnosticValue("二倍插帧", formatInterpolationDiagnosticSummary(state))
                        DiagnosticValue("容器 / 音频", "${state.mediaContainer ?: "未知"} / ${state.audioCodec ?: "未知"}")
                        DiagnosticValue("缓冲末端", state.bufferedPositionSeconds?.let(::formatPlayerTime) ?: "暂无数据")
                        DiagnosticValue("完整缓存", state.fullVideoCachePhase)
                    }
                    if (snapshot.droppedLineCount > 0) Text("已淘汰 ${snapshot.droppedLineCount} 条旧日志", style = MaterialTheme.typography.bodySmall, color = PlayerPopupMutedText)
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        if (snapshot.entries.isEmpty()) item(key = "empty") {
            Text("当前分类暂无日志", Modifier.padding(vertical = 20.dp), color = PlayerPopupMutedText, style = MaterialTheme.typography.bodyMedium)
        }
        items(snapshot.entries.asReversed(), key = { it.id }) { entry ->
            val levelColor = when (entry.level) {
                PlayerDebugLogLevel.ERROR -> Color(0xFFFFA9A9)
                PlayerDebugLogLevel.WARN -> Color(0xFFE5C188)
                else -> PlayerPopupMutedText
            }
            SelectionContainer {
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, KiyoriUiShapes.small).padding(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(entry.level.displayName, color = levelColor, fontSize = 10.sp)
                        Text(entry.timestamp.takeLast(12), color = PlayerPopupMutedText, fontSize = 10.sp)
                        Text(entry.tag, Modifier.weight(1f), color = PlayerPopupMutedText, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(entry.message, color = PlayerPopupText, fontSize = 11.sp, lineHeight = 15.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton({
            if (confirmClear) { PlayerDebugLogBuffer.clear(); revision = PlayerDebugLogBuffer.revision.value; confirmClear = false }
            else confirmClear = true
        }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(if (confirmClear) "确认清空" else "清空") }
        OutlinedButton({
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Kiyori 播放诊断", buildPlayerDebugLogReport(context, state, filter)))
            Toast.makeText(context, "当前分类诊断已复制", Toast.LENGTH_SHORT).show()
        }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) { Text("复制") }
        Button({
            val report = buildPlayerDebugLogReport(context, state, filter)
            exporting = true
            scope.launch {
                try {
                    PlayerLogExportHelper.export(context, report).onSuccess {
                        Toast.makeText(context, "诊断已导出：$it", Toast.LENGTH_LONG).show()
                    }.onFailure { error ->
                        PlayerDebugLogBuffer.append(PlayerDebugLogLevel.ERROR, "PlayerLogExport", "导出失败：${error.message ?: error.javaClass.simpleName}")
                        Toast.makeText(context, "诊断导出失败，请查看错误日志", Toast.LENGTH_LONG).show()
                    }
                } finally { exporting = false }
            }
        }, Modifier.weight(1f), enabled = !exporting, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(if (exporting) "导出中" else "导出") }
    }
}

@Composable
private fun DiagnosticValue(label: String, value: String) {
    Text("$label：$value", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodySmall, color = PlayerPopupMutedText)
}
