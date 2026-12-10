package com.kiyori.feature.toolbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.ToolboxViewMode
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion

/** 两种布局只改变呈现，共用原目录、分组顺序、颜色与动作。 */
@Composable
internal fun ToolboxToolCollection(
    tools: List<ToolboxItem>, palette: Map<String, String>, mode: ToolboxViewMode,
    onOpen: (ToolboxItem) -> Unit, onMenu: (ToolboxItem) -> Unit,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    AnimatedContent(
        targetState = mode,
        transitionSpec = { KiyoriMotion.badgeContentTransform(reducedMotion) },
        label = "toolboxCollectionMode",
    ) { activeMode ->
        when (activeMode) {
            ToolboxViewMode.LIST -> ToolboxToolList(tools, palette, onOpen, onMenu)
            ToolboxViewMode.CAPSULES -> ToolboxCapsules(tools, palette, onOpen, onMenu)
        }
    }
}

/** 用户可选的原胶囊入口，使用按钮与长按动作语义，不伪装成筛选器。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolboxCapsules(
    tools: List<ToolboxItem>, palette: Map<String, String>,
    onOpen: (ToolboxItem) -> Unit, onMenu: (ToolboxItem) -> Unit,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        tools.forEach { tool -> key(tool.id) {
            val colors = toolboxColors(tool, palette)
            val openLabel = stringResource(R.string.toolbox_open_tool, tool.title)
            val moreLabel = stringResource(R.string.toolbox_more_for_tool, tool.title)
            val interactionSource = remember { MutableInteractionSource() }
            Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(CircleShape)
                .kiyoriPressScale(interactionSource)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(bounded = true),
                    role = Role.Button,
                    onClickLabel = openLabel,
                    onClick = { onOpen(tool) },
                    onLongClickLabel = moreLabel,
                    onLongClick = { onMenu(tool) },
                ),
                contentAlignment = Alignment.Center) {
                Surface(shape = CircleShape, color = colors.container,
                    border = BorderStroke(0.5.dp, colors.icon.copy(alpha = 0.16f))) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(tool.icon, null, Modifier.size(18.dp), tint = colors.icon)
                        Text(tool.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } }
    }
}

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
        Column {
            val rows = tools.chunked(columns)
            rows.forEachIndexed { index, row ->
                key(row.first().id) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        row.forEach { tool ->
                            key(tool.id) {
                                ToolboxToolRow(tool, palette, { onOpen(tool) }, { onMenu(tool) }, Modifier.weight(1f))
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    if (index < rows.lastIndex) HorizontalDivider(
                        Modifier.padding(start = if (columns == 1) 42.dp else 0.dp),
                        thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    )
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
    val interactionSource = remember { MutableInteractionSource() }
    Row(modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        // 管理按钮与打开区域不嵌套，触控和读屏均不会把“更多”误解释为打开工具。
        Row(
            Modifier.weight(1f).heightIn(min = 56.dp)
                .clip(KiyoriUiShapes.control)
                .kiyoriPressScale(interactionSource)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(bounded = true),
                    role = Role.Button,
                    onClickLabel = openLabel, onClick = onOpen,
                    onLongClickLabel = moreLabel, onLongClick = onMenu,
                ).padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ToolboxToolIcon(tool, palette, compact = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tool.title, style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (tool.description.isNotBlank()) {
                    Text(tool.description, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        IconButton(onClick = onMenu, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.MoreVert, moreLabel,
                Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
