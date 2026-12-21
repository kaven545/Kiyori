package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FirstPage
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.launch

/** Lives only while the sheet is open. No XML, result strings or Context in saved state. */
internal class TraceReader(val groupKey: String, initialIndex: Int) {
    var failedOnly by mutableStateOf(false)
    val all = LazyListState(firstVisibleItemIndex = initialIndex.coerceAtLeast(0))
    val failed = LazyListState()
}

@Composable
internal fun TraceTimelineDrawer(
    reader: TraceReader,
    timeline: ExecutionTimeline?,
    onDismiss: () -> Unit,
    renderStep: @Composable (ExecutionTraceEntry) -> Unit,
) {
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.85f,
    ) { dismiss ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.execution_timeline_details),
            onClose = dismiss,
            compact = true,
            scrollableContent = false,
        ) {
            val failedOnly = reader.failedOnly
            val rows = timeline?.rows(failedOnly).orEmpty()
            val state = if (failedOnly) reader.failed else reader.all
            val count = timeline?.failures?.size ?: 0
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = failedOnly,
                    onClick = { reader.failedOnly = !failedOnly },
                    enabled = count > 0 || failedOnly,
                    label = {
                        Text(stringResource(R.string.trace_page_failed_only, count), maxLines = 1)
                    },
                )
                Text(
                    stringResource(R.string.execution_timeline_total, rows.size),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                key(state) {
                    val scope = rememberCoroutineScope()
                    IconButton(
                        enabled = rows.isNotEmpty(),
                        onClick = { scope.launch { state.scrollToItem(0) } },
                    ) {
                        Icon(Icons.Rounded.FirstPage, stringResource(R.string.trace_page_first))
                    }
                    IconButton(
                        enabled = rows.isNotEmpty(),
                        onClick = { scope.launch { state.scrollToItem(rows.lastIndex) } },
                    ) {
                        Icon(Icons.Rounded.VerticalAlignBottom, stringResource(R.string.execution_timeline_latest))
                    }
                }
            }
            // No LaunchedEffect on the count. Reading an earlier result must survive new appends.
            if (rows.isEmpty()) {
                Text(
                    stringResource(if (timeline == null) R.string.loading else R.string.execution_timeline_no_failures),
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    state = state,
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 24.dp),
                ) {
                    items(
                        items = rows,
                        key = { it.stableKey },
                        contentType = { if (it is ExecutionTraceEntry.ThinkingStep) "thought" else "tool" },
                    ) { entry -> renderStep(entry) }
                }
            }
        }
    }
}
