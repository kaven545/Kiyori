package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** 只投影画布事实和命令，不持有另一个页码或视口。失效/离开画布时撤销投影。 */
internal class DocumentCanvasNavigation {
    var snapshot by mutableStateOf(DocumentCanvasNavigationSnapshot())
}
internal data class DocumentCanvasNavigationSnapshot(
    val facts: DocumentNavigationFacts = DocumentNavigationFacts(),
    val partNames: List<String> = emptyList(),
    val invoke: (DocumentNavigationAction) -> Unit = {},
    val seek: (Float) -> Unit = {},
    val selectPart: (Int) -> Unit = {},
)

@Composable
internal fun DocumentViewerNavigationRow(kind: DocumentKind, navigation: DocumentCanvasNavigation, onBlocked: (String) -> Unit) {
    val snapshot = navigation.snapshot
    val items = documentViewerNavigationItems(snapshot.facts).associateBy { it.action }
    Column(Modifier.fillMaxWidth()) {
        if (documentViewerHasContextParts(kind)) DocumentViewerPartTabs(snapshot, onBlocked)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            listOf(DocumentNavigationAction.ZOOM_OUT, DocumentNavigationAction.FIT, DocumentNavigationAction.ZOOM_IN).forEach { action ->
                val item = items.getValue(action)
                TextButton(onClick = { item.blockedReason?.let(onBlocked) ?: snapshot.invoke(action) }, modifier = Modifier.weight(1f)) {
                    Text(item.label, color = if (item.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val previous = items.getValue(DocumentNavigationAction.PREVIOUS)
            TextButton(onClick = { previous.blockedReason?.let(onBlocked) ?: snapshot.invoke(previous.action) }) {
                Text("上一页", color = if (previous.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("第 ${if (snapshot.facts.count == 0) 0 else snapshot.facts.index + 1} / ${snapshot.facts.count} 页", style = MaterialTheme.typography.labelMedium)
                if (documentViewerHasPageSlider(kind)) {
                    val seek = items.getValue(DocumentNavigationAction.SEEK)
                    Slider(value = documentOfficeScrollFraction(snapshot.facts.index.toDouble(), (snapshot.facts.count - 1).coerceAtLeast(0).toDouble()),
                        onValueChange = snapshot.seek, enabled = seek.enabled,
                        modifier = Modifier.height(28.dp).semantics { stateDescription = seek.blockedReason ?: seek.label })
                }
            }
            val next = items.getValue(DocumentNavigationAction.NEXT)
            TextButton(onClick = { next.blockedReason?.let(onBlocked) ?: snapshot.invoke(next.action) }) {
                Text("下一页", color = if (next.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
            }
        }
    }
}

@Composable
internal fun DocumentViewerPartTabs(snapshot: DocumentCanvasNavigationSnapshot, onBlocked: (String) -> Unit) {
    val item = documentViewerNavigationItems(snapshot.facts).single { it.action == DocumentNavigationAction.PART }
    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(snapshot.partNames) { index, name ->
            FilterChip(selected = index == snapshot.facts.index, onClick = { item.blockedReason?.let(onBlocked) ?: snapshot.selectPart(index) },
                label = { Text(name, maxLines = 1, color = if (item.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)) })
        }
    }
}

@Composable
internal fun DocumentViewerZipper(fraction: Float, enabled: Boolean, onSeek: (Float) -> Unit, modifier: Modifier = Modifier) {
    val seek by rememberUpdatedState(onSeek)
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier.width(32.dp).fillMaxHeight().semantics {
        contentDescription = "文档右侧快速定位"
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
        if (enabled) setProgress { seek(it); true } else disabled()
    }.pointerInput(enabled) {
        if (enabled) detectDragGestures(onDragStart = { seek(documentOfficeScrollFraction(it.y.toDouble(), size.height.toDouble())) }) { change, _ ->
            change.consume(); seek(documentOfficeScrollFraction(change.position.y.toDouble(), size.height.toDouble()))
        }
    }) {
        drawLine(color.copy(alpha = .15f), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 3.dp.toPx())
        drawCircle(color.copy(alpha = if (enabled) .8f else .3f), 6.dp.toPx(), Offset(size.width / 2, fraction * size.height))
    }
}
