package com.kiyori.feature.toolbox

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 工具入口是导航列表；名称、用途和管理操作始终可发现，长按仍兼容原操作习惯。 */
@Composable
internal fun ToolboxToolList(
    tools: List<ToolboxItem>,
    palette: Map<String, String>,
    onOpen: (ToolboxItem) -> Unit,
    onMenu: (ToolboxItem) -> Unit,
) {
    if (tools.isEmpty()) return
    val fontScale = LocalDensity.current.fontScale
    // 同时考虑系统与应用字号。增加列数不能靠压缩字体或让管理按钮侵入文字区域。
    val textScale = (MaterialTheme.typography.bodyMedium.fontSize.value / 14f).coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / (280f * fontScale.coerceAtLeast(1f) * textScale).dp)
            .toInt().coerceIn(1, 3)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            tools.chunked(columns).forEach { row ->
                key(row.first().id) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        row.forEach { tool ->
                            key(tool.id) {
                                ToolboxToolRow(tool, palette, { onOpen(tool) }, { onMenu(tool) }, Modifier.weight(1f))
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolboxToolRow(
    tool: ToolboxItem,
    palette: Map<String, String>,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier,
) {
    val openLabel = stringResource(R.string.toolbox_open_tool, tool.title)
    val moreLabel = stringResource(R.string.toolbox_more_for_tool, tool.title)
    Row(modifier.heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically) {
        // 管理按钮与打开区域不嵌套，触控和读屏均不会把“更多”误解释为打开工具。
        Row(
            Modifier.weight(1f).heightIn(min = 72.dp)
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = openLabel, onClick = onOpen,
                    onLongClickLabel = moreLabel, onLongClick = onMenu,
                ).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ToolboxToolIcon(tool, palette, compact = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tool.title, style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (tool.description.isNotBlank()) {
                    Text(tool.description, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        IconButton(onClick = onMenu, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.MoreVert, moreLabel,
                Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
