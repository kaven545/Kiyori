package com.kiyori.feature.chat.components.visual

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualDataTable
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.gestures.ownAiContentHorizontalGestureOnTouch
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner
import kotlinx.coroutines.delay

@Composable
internal fun VisualToolbar(
    title: String,
    data: Boolean,
    full: Boolean,
    enabled: Boolean,
    onSwitch: () -> Unit,
    onExpand: () -> Unit,
    source: Boolean = false,
    copy: () -> String,
) {
    val context = LocalContext.current
    val palette = rememberVisualEditorialPalette()
    var feedback by remember { mutableIntStateOf(0) }
    LaunchedEffect(feedback) {
        if (feedback != 0) {
            delay(if (feedback > 0) 1500 else 4000)
            feedback = 0
        }
    }
    @Composable fun Heading(modifier: Modifier) {
        Text(title, modifier, color = palette.foreground, style = MaterialTheme.typography.titleMedium,
            maxLines = if (full) 2 else 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            fontWeight = FontWeight.SemiBold)
    }
    @Composable fun Action(icon: ImageVector, label: Int, click: () -> Unit) {
        IconButton(onClick = click, modifier = Modifier.size(48.dp)) {
            Icon(icon, stringResource(label), Modifier.size(20.dp), tint = palette.mutedForeground)
        }
    }
    @Composable fun Actions() {
        Row {
            Action(
                when {
                    data -> Icons.Outlined.AutoGraph
                    source -> Icons.Outlined.Code
                    else -> Icons.Outlined.TableChart
                },
                when {
                    data -> R.string.visual_show_chart
                    source -> R.string.visual_view_source
                    else -> R.string.visual_show_data
                }, onSwitch,
            )
            Action(if (feedback > 0) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                if (feedback > 0) R.string.message_copied_to_clipboard else R.string.copy) {
                feedback = try {
                    context.copyPlainTextToClipboard(title, copy())
                    1
                } catch (failure: RuntimeException) {
                    -1
                }
            }
            Action(if (full) Icons.Outlined.Close else Icons.Outlined.Fullscreen,
                if (full) R.string.close else R.string.visual_fullscreen, onExpand)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp)) {
        val titleStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
        val titleWidth = androidx.compose.ui.text.rememberTextMeasurer()
            .measure(title, style = titleStyle, softWrap = false, maxLines = 1).size.width
        val stack = enabled && with(androidx.compose.ui.platform.LocalDensity.current) {
            titleWidth > (maxWidth - 48.dp * 3 - 8.dp).roundToPx()
        }
        Column {
            if (stack) {
                Heading(Modifier.fillMaxWidth().padding(top = 8.dp, end = 12.dp))
                Box(Modifier.align(Alignment.End)) { Actions() }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Heading(Modifier.weight(1f))
                    if (enabled) Actions()
                }
            }
            if (feedback < 0) Text(stringResource(R.string.visual_copy_failed),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = palette.red)
        }
    }
}

@Composable
internal fun VisualTable(table: VisualDataTable, state: VisualAnswerSession) {
    val palette = rememberVisualEditorialPalette()
    val horizontal = rememberScrollState()
    val owner = rememberAiContentHorizontalGestureOwner()
    val last = (table.rows.size - 1).coerceAtLeast(0) / 12
    val page = state.page.coerceIn(0, last)
    val first = page * 12
    val rows = table.rows.drop(first).take(12)
    val widths = table.columns.indices.map { col ->
        val chars = (rows + listOf(table.columns)).maxOf { row ->
            row[col].take(32).sumOf { if (it.code > 127) 14L else 8L }
        }
        (chars.toInt() + 24).coerceIn(86, 220).dp
    }
    Column {
        Column(Modifier.fillMaxWidth().ownAiContentHorizontalGestureOnTouch(owner, true).horizontalScroll(horizontal)) {
            (listOf(table.columns) + rows).forEachIndexed { row, cells ->
                Row {
                    cells.forEachIndexed { col, value ->
                        Text(value, Modifier.width(widths[col]).padding(horizontal = 6.dp, vertical = 9.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = if (row == 0) palette.mutedForeground else palette.foreground,
                            fontWeight = if (row == 0) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = if (col != 0 && value.toDoubleOrNull() != null) TextAlign.End else TextAlign.Start)
                    }
                }
                HorizontalDivider(Modifier.width(widths.fold(0.dp) { sum, width -> sum + width }), color = palette.hairlineBorder)
            }
        }
        VisualPagination(first, rows.size, table.rows.size, page, last) { state.page = it }
    }
}

@Composable
internal fun VisualPagination(first: Int, count: Int, total: Int, page: Int, last: Int, select: (Int) -> Unit) {
    if (last > 0) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconButton({ select(page - 1) }, enabled = page > 0) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.visual_previous))
        }
        Text("${first + 1}–${first + count} / ${total}", style = MaterialTheme.typography.labelMedium)
        IconButton({ select(page + 1) }, enabled = page < last) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.visual_next))
        }
    }
}
