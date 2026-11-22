package com.kiyori.feature.documents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriScrollHandle

/** 只投影画布事实和命令，不持有另一个页码或视口。失效/离开画布时撤销投影。 */
internal data class DocumentCellJumpResult(val success: Boolean, val message: String? = null)
internal class DocumentCanvasNavigation {
    var snapshot by mutableStateOf(DocumentCanvasNavigationSnapshot())
}
internal data class DocumentCanvasNavigationSnapshot(
    val facts: DocumentNavigationFacts = DocumentNavigationFacts(),
    val partNames: List<String> = emptyList(),
    val invoke: (DocumentNavigationAction) -> Unit = {},
    val seek: (Float) -> Unit = {},
    val selectPart: (Int) -> Unit = {},
    val usedRange: String? = null,
    val locate: (String) -> DocumentCellJumpResult = { DocumentCellJumpResult(false, "页面尚未就绪，请等待加载完成") },
    val canSelectText: Boolean = false,
    val selectionEdge: DocumentOfficeSelectionEdge? = null,
    val selectTextMode: (DocumentOfficeSelectionEdge?) -> Unit = {},
)

@Composable
internal fun DocumentViewerNavigationRow(kind: DocumentKind, navigation: DocumentCanvasNavigation, onBlocked: (String) -> Unit) {
    var jumping by remember { mutableStateOf(false) }
    val snapshot = navigation.snapshot
    val items = documentViewerNavigationItems(snapshot.facts).associateBy { it.action }
    Column(Modifier.fillMaxWidth()) {
        if (documentViewerHasCellNavigation(kind)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val jump = items.getValue(DocumentNavigationAction.GO_TO_CELL)
                TextButton(onClick = { jump.blockedReason?.let(onBlocked) ?: run { jumping = true } }) {
                    Text(jump.label, color = if (jump.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
                }
                Text(snapshot.usedRange ?: "正在读取已用范围…", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                val headers = items.getValue(DocumentNavigationAction.HEADERS)
                TextButton(onClick = { headers.blockedReason?.let(onBlocked) }) {
                    Text(headers.label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
                }
            }
        }

    }
    if (jumping) DocumentViewerCellDialog(snapshot, onDismiss = { jumping = false }, onNotice = onBlocked)
}

@Composable
private fun DocumentViewerCellDialog(snapshot: DocumentCanvasNavigationSnapshot, onDismiss: () -> Unit, onNotice: (String) -> Unit) {
    var address by remember(snapshot.facts.index) { mutableStateOf("") }
    var error by remember(snapshot.facts.index) { mutableStateOf<String?>(null) }
    val item = documentViewerNavigationItems(snapshot.facts).single { it.action == DocumentNavigationAction.GO_TO_CELL }
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("跳转到单元格") }, text = {
        Column {
            Text(snapshot.usedRange.orEmpty())
            KiyoriOutlinedTextField(address, { address = it; error = null }, singleLine = true, label = { Text("例如 A1 或 B12") },
                isError = error != null, supportingText = { Text(error ?: item.blockedReason ?: "超出已用范围的地址仅能定位到一个视口内的空白区域") })
        }
    }, confirmButton = { TextButton(enabled = item.enabled, onClick = {
        val result = snapshot.locate(address)
        if (result.success) { result.message?.let(onNotice); onDismiss() } else error = result.message
    }) { Text("定位") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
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
internal fun DocumentViewerZipper(fraction: Float, item: DocumentNavigationItem, onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier) {
    if (!item.enabled) return
    KiyoriScrollHandle({ fraction }, onSeek, "文档右侧快速定位", modifier.width(32.dp).fillMaxHeight())
}
