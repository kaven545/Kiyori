package com.kiyori.feature.chat.components.style.input.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.runtime.config.SystemToolPrompts
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun ToolPromptManagerDialog(
    visible: Boolean,
    toolPromptVisibility: Map<String, Boolean>,
    toolOrder: List<String> = emptyList(),
    onSaveToolPromptVisibilityMap: (Map<String, Boolean>) -> Unit,
    onSaveToolOrder: (List<String>) -> Unit = {},
    onDismissRequest: () -> Unit,
    onManagePackagesClick: () -> Unit,
) {
    if (!visible) return

    val context = LocalContext.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val useEnglish = remember(context) {
        LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
    }
    val manageableTools = remember(useEnglish, toolOrder) {
        SystemToolPrompts.getManageableToolPrompts(useEnglish, toolOrder)
    }
    var localToolPromptVisibility by remember(toolPromptVisibility) {
        mutableStateOf(toolPromptVisibility)
    }
    var searchQuery by remember { mutableStateOf("") }
    var orderedTools by remember(manageableTools) {
        mutableStateOf(manageableTools)
    }
    val trimmedQuery = searchQuery.trim()
    val displayedTools = remember(orderedTools, trimmedQuery) {
        if (trimmedQuery.isEmpty()) orderedTools
        else orderedTools.filter { tool ->
            tool.name.contains(trimmedQuery, ignoreCase = true) ||
                tool.categoryName.contains(trimmedQuery, ignoreCase = true)
        }
    }
    val enabledCount = remember(orderedTools, localToolPromptVisibility) {
        orderedTools.count { localToolPromptVisibility[it.name] ?: true }
    }

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        if (trimmedQuery.isNotEmpty()) return@rememberReorderableLazyListState
        orderedTools = orderedTools.toMutableList().apply {
            add(to.index, removeAt(from.index))
        }
        onSaveToolOrder(orderedTools.map { it.name })
    }

    // 初始高度与浏览器底部抽屉统一（0.64f），并将“管理扩展”上移至顶栏释放底部可视高度
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismissRequest,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.tool_prompt_manager_title),
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            headerAction = {
                TextButton(
                    onClick = {
                        dismissDrawer()
                        onManagePackagesClick()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Icon(Icons.Outlined.Extension, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.input_drawer_manage_extensions),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.input_drawer_tools_drag_hint, enabledCount, orderedTools.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (toolOrder.isNotEmpty()) {
                        Surface(
                            onClick = {
                                val defaultTools = SystemToolPrompts.getManageableToolPrompts(useEnglish, emptyList())
                                orderedTools = defaultTools
                                onSaveToolOrder(emptyList())
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.RestartAlt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = stringResource(R.string.reset),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                KiyoriSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.input_drawer_tools_search_hint)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Outlined.Clear, stringResource(R.string.clear_search), modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(6.dp))
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(
                        items = displayedTools,
                        key = { _, tool -> tool.name }
                    ) { _, tool ->
                        ReorderableItem(
                            reorderableState,
                            key = tool.name,
                            enabled = trimmedQuery.isEmpty(),
                            animateItemModifier = Modifier.animateItem(
                                fadeInSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                placementSpec = KiyoriMotion.spatialSpringSpec(reducedMotion),
                                fadeOutSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                            )
                        ) { isDragging ->
                            val isVisible = localToolPromptVisibility[tool.name] ?: true
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isDragging) Modifier.shadow(6.dp, KiyoriUiShapes.control)
                                        else Modifier
                                    ),
                                shape = KiyoriUiShapes.control,
                                color = if (isDragging) {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = if (isVisible) {
                                    BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                } else {
                                    null
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .then(if (trimmedQuery.isEmpty()) Modifier.longPressDraggableHandle() else Modifier)
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (trimmedQuery.isEmpty()) {
                                        Icon(
                                            imageVector = Icons.Rounded.DragIndicator,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                            modifier = Modifier.size(18.dp).draggableHandle(),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = tool.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isVisible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Surface(
                                            shape = KiyoriUiShapes.extraSmall,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ) {
                                            Text(
                                                text = tool.categoryName,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = isVisible,
                                        onCheckedChange = { checked ->
                                            val updated = localToolPromptVisibility + (tool.name to checked)
                                            localToolPromptVisibility = updated
                                            onSaveToolPromptVisibilityMap(updated)
                                        },
                                        modifier = Modifier.scale(0.86f),
                                    )
                                }
                            }
                        }
                    }
                }
                KiyoriLazyListScrollHandle(
                    listState = lazyListState,
                    modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                )
            }
        }
    }
}
