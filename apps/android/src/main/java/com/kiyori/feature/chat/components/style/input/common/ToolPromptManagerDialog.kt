package com.kiyori.feature.chat.components.style.input.common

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismissRequest,
        partialVisibleFraction = 0.74f,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.tool_prompt_manager_title),
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            footer = {
                FilledTonalButton(
                    onClick = {
                        dismissDrawer()
                        onManagePackagesClick()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Extension, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.input_drawer_manage_extensions),
                        style = MaterialTheme.typography.labelLarge,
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
                Text(
                    text = stringResource(R.string.input_drawer_tools_drag_hint, enabledCount, orderedTools.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    itemsIndexed(
                        items = displayedTools,
                        key = { _, tool -> tool.name }
                    ) { index, tool ->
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
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .then(if (trimmedQuery.isEmpty()) Modifier.longPressDraggableHandle() else Modifier)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = tool.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = tool.categoryName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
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
                            if (index < displayedTools.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0f),
                                )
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
