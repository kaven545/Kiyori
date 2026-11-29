package io.legado.app.ui.widget.components.log

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.CompactSearchField
import io.legado.app.ui.widget.components.EmptyMessage
import io.legado.app.ui.widget.components.button.series.MediumTonalButton
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.utils.LogUtils
import io.legado.app.utils.sendToClip
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppLogSheet(
    show: Boolean,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    var logs by remember { mutableStateOf(emptyList<LogEntry>()) }
    var query by remember { mutableStateOf("") }
    var showDetail by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(show) {
        if (show) {
            logs = loadAllLogs()
            query = ""
        }
    }

    val filtered = remember(logs, query) {
        val q = query.trim()
        if (q.isEmpty()) logs else logs.filter { it.message.contains(q, ignoreCase = true) }
    }

    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.log),
        endAction = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (filtered.isNotEmpty()) {
                    MediumTonalButton(
                        onClick = {
                            val text = filtered.joinToString("\n\n") { entry ->
                                val time = if (entry.time > 0) LogUtils.logTimeFormat.format(Date(entry.time)) else ""
                                "[$time] ${entry.message}"
                            }
                            context.sendToClip(text)
                        },
                        icon = Icons.Default.ContentCopy,
                        contentDescription = "复制全部日志",
                    )
                }
                MediumTonalButton(
                    onClick = {
                        clearAllLogs()
                        logs = emptyList()
                    },
                    icon = Icons.Default.DeleteSweep,
                    contentDescription = stringResource(R.string.legado_md3_clear),
                )
            }
        }
    ) {
        if (logs.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CompactSearchField(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "筛选阅读运行日志",
                    modifier = Modifier.fillMaxWidth(),
                )
                AppText(
                    text = "共 ${filtered.size} / ${logs.size} 条记录 · 点击条目查看完整堆栈",
                    style = LegadoTheme.typography.labelSmall,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (filtered.isEmpty()) {
            EmptyMessage(
                modifier = Modifier.fillMaxWidth(),
                message = if (logs.isEmpty()) stringResource(R.string.no_logs) else "没有匹配的日志记录",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered) { item ->
                    LogItem(item) {
                        showDetail = item.content
                    }
                }
            }
        }
    }

    LogDetailSheet(
        show = showDetail != null,
        title = stringResource(R.string.log),
        content = showDetail.orEmpty(),
        onDismissRequest = { showDetail = null }
    )
}

private data class LogEntry(
    val time: Long,
    val message: String,
) {
    val content: String get() = message
}

private fun loadAllLogs(): List<LogEntry> {
    return AppLog.logs.map { (time, message, throwable) ->
        LogEntry(
            time = time,
            message = if (throwable == null) {
                message
            } else {
                "$message\n${throwable.stackTraceToString()}"
            }
        )
    }
}

private fun clearAllLogs() {
    AppLog.clear()
}

@Composable
private fun LogItem(
    item: LogEntry,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = LegadoTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.5.dp, LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppText(
                    text = buildString {
                        if (item.time > 0) append(LogUtils.logTimeFormat.format(Date(item.time)))
                    },
                    style = LegadoTheme.typography.labelSmallEmphasized,
                    color = LegadoTheme.colorScheme.primary,
                )
            }
            AppText(
                text = item.message,
                style = LegadoTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = LegadoTheme.colorScheme.onSurface,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
