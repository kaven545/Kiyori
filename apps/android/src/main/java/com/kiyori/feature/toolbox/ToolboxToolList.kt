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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.data.preferences.ToolboxViewMode
import com.kiyori.design.theme.KiyoriFeatureIconStyle
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion

@Immutable
internal data class ToolboxDensitySpec(
    val gridItemVerticalPaddingDp: Float,
    val gridItemSpacingDp: Float,
    val listRowMinHeightDp: Float,
    val listRowVerticalPaddingDp: Float,
    val capsuleHorizontalPaddingDp: Float,
    val capsuleVerticalPaddingDp: Float,
    val capsuleSpacingDp: Float,
)

internal fun resolveToolboxDensitySpec(compactDensity: Boolean): ToolboxDensitySpec =
    if (compactDensity) {
        ToolboxDensitySpec(
            gridItemVerticalPaddingDp = 4f,
            gridItemSpacingDp = 4f,
            listRowMinHeightDp = 48f,
            listRowVerticalPaddingDp = 2f,
            capsuleHorizontalPaddingDp = 10f,
            capsuleVerticalPaddingDp = 6f,
            capsuleSpacingDp = 6f,
        )
    } else {
        ToolboxDensitySpec(
            gridItemVerticalPaddingDp = 8f,
            gridItemSpacingDp = 6f,
            listRowMinHeightDp = 56f,
            listRowVerticalPaddingDp = 4f,
            capsuleHorizontalPaddingDp = 12f,
            capsuleVerticalPaddingDp = 8f,
            capsuleSpacingDp = 8f,
        )
    }

/** 预览和工作台使用相同排版。预览不挂载点击、长按或启动工具的回调。 */
@Composable
internal fun ToolboxLayoutPreview(
    tools: List<ToolboxItem>,
    display: ToolboxDisplayPreferences,
    mode: ToolboxViewMode,
) {
    val sample = remember(tools, display) {
        val visible = tools.visibleOnWorkbench(display)
        val favorites = orderedToolboxFavorites(visible, display.favorites)
        (favorites + searchToolboxItems(visible, display, "")).distinctBy { it.id }.take(4)
    }
    if (sample.isEmpty()) Text(stringResource(R.string.ktm_empty_preview))
    else ToolboxToolCollection(sample, display.colors, mode, null, null)
}

@Composable
private fun Modifier.toolAction(
    tool: ToolboxItem,
    onOpen: ((ToolboxItem) -> Unit)?,
    onMenu: ((ToolboxItem) -> Unit)?,
): Modifier {
    if (onOpen == null || onMenu == null) return this
    val interaction = remember { MutableInteractionSource() }
    return kiyoriPressScale(interaction).combinedClickable(
        interactionSource = interaction,
        indication = androidx.compose.material3.ripple(bounded = true),
        role = Role.Button,
        onClickLabel = stringResource(R.string.toolbox_open_tool, tool.title),
        onClick = { onOpen(tool) },
        onLongClickLabel = stringResource(R.string.toolbox_more_for_tool, tool.title),
        onLongClick = { onMenu(tool) },
    )
}

/** 各布局只改变呈现，共用原目录、分组顺序、颜色与动作。 */
@Composable
internal fun ToolboxToolCollection(
    tools: List<ToolboxItem>, palette: Map<String, String>, mode: ToolboxViewMode,
    onOpen: ((ToolboxItem) -> Unit)?, onMenu: ((ToolboxItem) -> Unit)?,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    AnimatedContent(
        targetState = mode,
        transitionSpec = { KiyoriMotion.badgeContentTransform(reducedMotion) },
        label = "toolboxCollectionMode",
    ) { activeMode ->
        when (activeMode) {
            ToolboxViewMode.GRID -> ToolboxGrid(tools, palette, onOpen, onMenu)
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
    onOpen: ((ToolboxItem) -> Unit)?, onMenu: ((ToolboxItem) -> Unit)?,
) {
    val config = LocalKiyoriResolvedAppearance.current?.config
    val iconStyle = config?.featureIconStyle ?: KiyoriFeatureIconStyle.SOFT_TINTED
    val densitySpec = resolveToolboxDensitySpec(config?.compactDensity == true)
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(densitySpec.capsuleSpacingDp.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        tools.forEach { tool -> key(tool.id) {
            val colors = toolboxColors(tool, palette)
            val appearance = resolveToolboxIconAppearance(
                style = iconStyle,
                semanticContainer = colors.container,
                semanticIcon = colors.icon,
                monochromeContainer = scheme.surfaceContainerHighest.copy(alpha = 0.85f),
                monochromeIcon = scheme.onSurface,
            )
            val capsuleBorder = when (iconStyle) {
                KiyoriFeatureIconStyle.SOFT_TINTED -> BorderStroke(0.5.dp, colors.icon.copy(alpha = 0.16f))
                KiyoriFeatureIconStyle.MONOCHROME -> BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f))
                KiyoriFeatureIconStyle.OUTLINED -> BorderStroke(1.dp, colors.icon.copy(alpha = 0.6f))
                KiyoriFeatureIconStyle.VIBRANT_SOLID -> null
            }
            val labelColor = when (iconStyle) {
                KiyoriFeatureIconStyle.VIBRANT_SOLID -> appearance.iconColor
                else -> scheme.onSurface
            }
            Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(CircleShape)
                .toolAction(tool, onOpen, onMenu),
                contentAlignment = Alignment.Center) {
                Surface(
                    shape = CircleShape,
                    color = appearance.containerColor,
                    border = capsuleBorder,
                ) {
                    Row(
                        Modifier.padding(
                            horizontal = densitySpec.capsuleHorizontalPaddingDp.dp,
                            vertical = densitySpec.capsuleVerticalPaddingDp.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(tool.icon, null, Modifier.size(18.dp), tint = appearance.iconColor)
                        Text(
                            tool.title,
                            Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.labelLarge,
                            color = labelColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } }
    }
}

internal fun resolveToolboxGridColumns(maxWidthDp: Float, fontScale: Float): Int =
    when {
        maxWidthDp < 260f -> 2
        fontScale >= 1.8f -> 2
        fontScale >= 1.45f -> 3
        else -> 4
    }

@Composable
private fun ToolboxGrid(
    tools: List<ToolboxItem>,
    palette: Map<String, String>,
    onOpen: ((ToolboxItem) -> Unit)?,
    onMenu: ((ToolboxItem) -> Unit)?,
) {
    val densitySpec = resolveToolboxDensitySpec(LocalKiyoriResolvedAppearance.current?.config?.compactDensity == true)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    // 对齐文件管理首页的 4 列图标网格（超窄分屏或大字号自动降列，避免挤压裁字）。
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = resolveToolboxGridColumns(maxWidth.value, fontScale)
        Column(verticalArrangement = Arrangement.spacedBy(densitySpec.gridItemSpacingDp.dp)) {
            tools.chunked(columns).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    row.forEach { tool ->
                        key(tool.id) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(KiyoriUiShapes.control)
                                    .toolAction(tool, onOpen, onMenu)
                                    .padding(
                                        horizontal = 2.dp,
                                        vertical = densitySpec.gridItemVerticalPaddingDp.dp,
                                    ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                ToolboxToolIcon(tool, palette, tile = true)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = tool.title,
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** 工具入口是导航列表；名称、用途和管理操作始终可发现，长按仍兼容原操作习惯。 */
@Composable
internal fun ToolboxToolList(
    tools: List<ToolboxItem>,
    palette: Map<String, String>,
    onOpen: ((ToolboxItem) -> Unit)?,
    onMenu: ((ToolboxItem) -> Unit)?,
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
                                ToolboxToolRow(tool, palette, onOpen, onMenu, Modifier.weight(1f))
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    if (index < rows.lastIndex) HorizontalDivider(
                        Modifier.padding(start = if (columns == 1) 42.dp else 0.dp),
                        thickness = com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                        color = com.kiyori.design.theme.kiyoriMistBackdropColors().rowDivider,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ToolboxToolRow(
    tool: ToolboxItem,
    palette: Map<String, String>,
    onOpen: ((ToolboxItem) -> Unit)?,
    onMenu: ((ToolboxItem) -> Unit)?,
    modifier: Modifier,
) {
    val densitySpec = resolveToolboxDensitySpec(LocalKiyoriResolvedAppearance.current?.config?.compactDensity == true)
    val rowMinHeight = densitySpec.listRowMinHeightDp.dp
    Row(modifier.heightIn(min = rowMinHeight), verticalAlignment = Alignment.CenterVertically) {
        // 管理按钮与打开区域不嵌套，触控和读屏均不会把“更多”误解释为打开工具。
        Row(
            Modifier.weight(1f).heightIn(min = rowMinHeight)
                .clip(KiyoriUiShapes.control)
                .toolAction(tool, onOpen, onMenu)
                .padding(horizontal = 4.dp, vertical = densitySpec.listRowVerticalPaddingDp.dp),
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
        if (onMenu != null) IconButton(onClick = { onMenu(tool) }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.MoreVert, stringResource(R.string.toolbox_more_for_tool, tool.title),
                Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
