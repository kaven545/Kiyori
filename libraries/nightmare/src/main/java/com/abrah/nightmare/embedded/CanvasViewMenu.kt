package com.abrah.nightmare.embedded

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.abrah.nightmare.R
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.NodeType
import com.abrah.nightmare.canvas.CanvasState
import com.abrah.nightmare.canvas.localizedNodeName
import kotlin.math.roundToInt

/** 操作保留在运行栏之外，折叠运行栏和多选时也能调整视野。 */
@Composable
internal fun CanvasViewMenu(
    state: CanvasState,
    types: Map<String, NodeType>,
    modifier: Modifier,
    onFrame: (String?) -> Unit,
    onZoomLock: () -> Unit,
    onPanLock: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val locked = state.zoomLocked || state.panLocked
    val scale = (state.viewport.scale * 100).roundToInt()
    val nodes = state.workflow.graph.nodes
    val description = stringResource(if (locked) R.string.kiyori_canvas_locked else R.string.kiyori_canvas_view)
    Box(modifier) {
        FilledTonalButton(onClick = { expanded = true },
            modifier = Modifier.heightIn(min = 48.dp).semantics {
                contentDescription = description
            }, contentPadding = PaddingValues(horizontal = 12.dp)) {
            if (locked) Icon(Icons.Outlined.Lock, null, Modifier.size(16.dp))
            Text("$scale%")
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 360.dp),
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 8.dp,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        ) {
            DropdownMenuItem(text = { Text(stringResource(R.string.kiyori_canvas_zoom)) }, onClick = onZoomLock,
                trailingIcon = { Switch(checked = state.zoomLocked, onCheckedChange = null) })
            DropdownMenuItem(text = { Text(stringResource(R.string.kiyori_canvas_pan)) }, onClick = onPanLock,
                trailingIcon = { Switch(checked = state.panLocked, onCheckedChange = null) })
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(if (locked) R.string.kiyori_canvas_unlock else R.string.kiyori_canvas_fit)) },
                enabled = !locked && nodes.isNotEmpty(), onClick = { expanded = false; onFrame(null) })
            val selected = state.selection.singleOrNull()
            if (selected != null) DropdownMenuItem(text = { Text(stringResource(R.string.kiyori_canvas_selection)) },
                enabled = !locked, onClick = { expanded = false; onFrame(selected) })
            nodes.forEachIndexed { index, node ->
                val title = localizedNodeName(node, types, LocalContext.current).primary
                DropdownMenuItem(text = { Text(stringResource(R.string.kiyori_canvas_focus, index + 1, title)) },
                    enabled = !locked, onClick = { expanded = false; onFrame(node.id) })
            }
        }
    }
}
