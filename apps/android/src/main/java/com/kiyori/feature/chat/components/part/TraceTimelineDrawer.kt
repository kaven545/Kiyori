package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.FirstPage
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSemanticAccentColor
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.launch

/** Lives only while the sheet is open. No XML, result strings or Context in saved state. */
internal class TraceReader(
    val groupKey: String,
    initialIndex: Int,
    var pendingInitialJump: Boolean = false,
) {
    var failedOnly by mutableStateOf(false)
    val all = LazyListState(firstVisibleItemIndex = initialIndex.coerceAtLeast(0))
    val failed = LazyListState()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TraceTimelineDrawer(
    reader: TraceReader,
    timeline: ExecutionTimeline?,
    reducedMotion: Boolean = false,
    onDismiss: () -> Unit,
    renderStep: @Composable (ExecutionTraceEntry, Int?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val successColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
    val scope = rememberCoroutineScope()

    // Only land on the latest step once if the drawer opened while timeline was still cold-loading.
    // Never hijack scroll on subsequent streaming appends.
    val timelineLoaded = timeline != null
    LaunchedEffect(reader, timelineLoaded) {
        if (reader.pendingInitialJump && timeline != null) {
            reader.pendingInitialJump = false
            val lastIndex = timeline.entries.lastIndex
            if (lastIndex > 0) {
                reader.all.scrollToItem(lastIndex)
            }
        }
    }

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
            val totalCount = timeline?.entries?.size ?: 0
            val failureCount = timeline?.failures?.size ?: 0
            val summary = timeline?.summary
            val canJumpFirst by remember(state) { derivedStateOf { state.canScrollBackward } }
            val canJumpLatest by remember(state) { derivedStateOf { state.canScrollForward } }
            val hasRunningBelow = canJumpLatest && (summary?.runningCount ?: 0) > 0

            // Compact telemetry strip: one glance answers total, status breakdown, and cumulative duration.
            if (timeline != null && totalCount > 0) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                    shape = KiyoriUiShapes.small,
                    color = colors.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (timeline.successCount > 0) {
                            TraceMetricBadge(
                                icon = Icons.Outlined.CheckCircle,
                                text = stringResource(R.string.execution_timeline_success, timeline.successCount),
                                tint = successColor,
                            )
                        }
                        if (failureCount > 0) {
                            TraceMetricBadge(
                                icon = Icons.Outlined.ErrorOutline,
                                text = stringResource(R.string.trace_page_failed_only, failureCount),
                                tint = colors.error,
                            )
                        }
                        if (summary != null && summary.runningCount > 0) {
                            TraceMetricBadge(
                                icon = Icons.Outlined.Schedule,
                                text = stringResource(R.string.execution_timeline_running_count, summary.runningCount),
                                tint = colors.primary,
                            )
                        }
                        if (timeline.pendingCount > 0) {
                            TraceMetricBadge(
                                icon = Icons.AutoMirrored.Outlined.HelpOutline,
                                text = stringResource(R.string.execution_timeline_pending_count, timeline.pendingCount),
                                tint = colors.onSurfaceVariant,
                            )
                        }
                        if (summary != null && summary.totalDurationMs > 0L) {
                            Text(
                                text = stringResource(
                                    R.string.execution_timeline_duration,
                                    formatToolDuration(summary.totalDurationMs),
                                ),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Filter chips + First / Latest jump actions.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = !failedOnly,
                    onClick = { reader.failedOnly = false },
                    label = {
                        Text(
                            text = stringResource(R.string.execution_timeline_all, totalCount),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                        )
                    },
                )
                FilterChip(
                    selected = failedOnly,
                    onClick = { reader.failedOnly = !failedOnly },
                    enabled = failureCount > 0 || failedOnly,
                    colors = if (failureCount > 0) {
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.errorContainer,
                            selectedLabelColor = colors.onErrorContainer,
                            selectedLeadingIconColor = colors.onErrorContainer,
                        )
                    } else {
                        FilterChipDefaults.filterChipColors()
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.trace_page_failed_only, failureCount),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                        )
                    },
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    enabled = rows.isNotEmpty() && canJumpFirst,
                    onClick = {
                        scope.launch {
                            if (reducedMotion || state.firstVisibleItemIndex > 24) {
                                state.scrollToItem(0)
                            } else {
                                state.animateScrollToItem(0)
                            }
                        }
                    },
                ) {
                    Icon(
                        Icons.Rounded.FirstPage,
                        contentDescription = stringResource(R.string.trace_page_first),
                    )
                }
                IconButton(
                    enabled = rows.isNotEmpty() && canJumpLatest,
                    onClick = {
                        val target = rows.lastIndex
                        if (target >= 0) {
                            scope.launch {
                                val distance = target - state.firstVisibleItemIndex
                                if (reducedMotion || distance > 24 || distance < -24) {
                                    state.scrollToItem(target)
                                } else {
                                    state.animateScrollToItem(target)
                                }
                            }
                        }
                    },
                ) {
                    Icon(
                        Icons.Rounded.VerticalAlignBottom,
                        contentDescription = stringResource(R.string.execution_timeline_latest),
                        tint = if (hasRunningBelow) colors.primary else androidx.compose.material3.LocalContentColor.current,
                    )
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = colors.outlineVariant.copy(alpha = 0.45f),
            )

            // No LaunchedEffect on the count. Reading an earlier result must survive new appends.
            if (rows.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        timeline == null -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (reducedMotion) {
                                    Icon(
                                        Icons.Outlined.Schedule,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = colors.primary,
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        failedOnly -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp),
                                    tint = successColor,
                                )
                                Text(
                                    text = stringResource(R.string.execution_timeline_no_failures),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                                if (totalCount > 0) {
                                    FilledTonalButton(onClick = { reader.failedOnly = false }) {
                                        Text(stringResource(R.string.execution_timeline_show_all))
                                    }
                                }
                            }
                        }
                        else -> {
                            Text(
                                text = stringResource(R.string.execution_timeline_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = state,
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 24.dp),
                    ) {
                        items(
                            items = rows,
                            key = { it.stableKey },
                            contentType = { if (it is ExecutionTraceEntry.ThinkingStep) "thought" else "tool" },
                        ) { entry ->
                            renderStep(entry, timeline?.ordinalOf(entry))
                        }
                    }
                    KiyoriLazyListScrollHandle(
                        listState = state,
                        modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TraceMetricBadge(
    icon: ImageVector,
    text: String,
    tint: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = tint,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = tint,
        )
    }
}
