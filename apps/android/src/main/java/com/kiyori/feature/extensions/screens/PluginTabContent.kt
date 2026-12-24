package com.kiyori.feature.extensions.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.extensions.components.EmptyState
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.ui.common.icons.rememberLogoPainter
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PluginTabContent(
    plugins: Map<String, PackageManager.ToolPkgContainerDetails>,
    enabledPackageNames: List<String>,
    isLoading: Boolean,
    isSearchActive: Boolean,
    onPluginClick: (String) -> Unit,
    onTogglePlugin: (PackageManager.ToolPkgContainerDetails, Boolean) -> Unit,
    loadPluginLogo: suspend (String) -> PackageManager.ToolPkgLogoBytes?,
    pluginOrder: List<String> = emptyList(),
    onSavePluginOrder: (List<String>) -> Unit = {},
) {
    val pluginColors = KiyoriSemanticTone.PURPLE.resolveColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val orderedPluginList = remember(plugins, pluginOrder) {
        val entries = plugins.entries.toList()
        if (pluginOrder.isNotEmpty()) {
            val orderIndex = pluginOrder.withIndex().associate { (i, name) -> name to i }
            entries.sortedBy { (name, _) -> orderIndex[name] ?: Int.MAX_VALUE }
        } else {
            entries
        }
    }

    var orderedItems by remember(orderedPluginList) {
        mutableStateOf(orderedPluginList)
    }

    val lazyListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        if (from.index !in orderedItems.indices || to.index !in orderedItems.indices) return@rememberReorderableLazyListState
        orderedItems = orderedItems.toMutableList().apply {
            add(to.index, removeAt(from.index))
        }
        val newOrder = orderedItems.map { (name, _) -> name }
        onSavePluginOrder(newOrder)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
    ) {
        if (plugins.isEmpty() && isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
            ) {
                if (plugins.isEmpty()) {
                    item(key = "empty_plugins_state") {
                        EmptyState(
                            message =
                                stringResource(
                                    if (isSearchActive) {
                                        R.string.no_matching_plugins_found
                                    } else {
                                        R.string.no_plugins_available
                                    }
                                )
                        )
                    }
                }

                itemsIndexed(
                    items = orderedItems,
                    key = { _, (packageName, _) -> packageName }
                ) { _, (packageName, details) ->
                    val isEnabled = enabledPackageNames.contains(packageName)
                    val logo by
                        androidx.compose.runtime.produceState<PackageManager.ToolPkgLogoBytes?>(
                            initialValue = null,
                            packageName,
                            details.version,
                            details.logoResourceKey
                        ) {
                            value =
                                if (details.logoResourceKey == null) {
                                    null
                                } else {
                                    withContext(Dispatchers.IO) { loadPluginLogo(packageName) }
                                }
                        }
                    val logoPainter =
                        rememberLogoPainter(
                            logoKey = "${packageName}:${details.version}:${details.logoResourceKey}",
                            bytes = logo?.bytes,
                            mimeType = logo?.mimeType,
                            fileName = logo?.fileName,
                            size = 38.dp
                        )
                    ReorderableItem(
                        reorderableState,
                        key = packageName,
                        animateItemModifier = Modifier.animateItem(
                            fadeInSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                            placementSpec = KiyoriMotion.spatialSpringSpec(reducedMotion),
                            fadeOutSpec = KiyoriMotion.fastEffectsSpec(reducedMotion)
                        )
                    ) { isDragging ->
                        val elevation = if (isDragging) 8.dp else 0.dp
                        Surface(
                            onClick = { onPluginClick(packageName) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .longPressDraggableHandle()
                                .then(
                                    if (isDragging) {
                                        Modifier.shadow(elevation, KiyoriUiShapes.card)
                                    } else {
                                        Modifier
                                    }
                                ),
                            shape = KiyoriUiShapes.groupCard,
                            color = if (isDragging) {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            } else {
                                com.kiyori.design.theme.kiyoriMistBackdropColors().cardFill
                            },
                            border = BorderStroke(
                                width = com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                                color = if (isEnabled) {
                                    pluginColors.icon.copy(alpha = 0.28f)
                                } else {
                                    com.kiyori.design.theme.kiyoriMistBackdropColors().cardHairline
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DragIndicator,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                if (logoPainter != null) {
                                    Surface(
                                        shape = KiyoriUiShapes.control,
                                        color = pluginColors.container.copy(alpha = 0.5f)
                                    ) {
                                        Box(
                                            modifier = Modifier.size(42.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Image(
                                                painter = logoPainter,
                                                contentDescription = details.displayName,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.size(32.dp)
                                            )
                                        }
                                    }
                                } else {
                                    KiyoriSemanticIconBadge(
                                        imageVector = Icons.Default.Apps,
                                        tone = KiyoriSemanticTone.PURPLE,
                                        contentDescription = null,
                                        containerSize = 42.dp,
                                        iconSize = 22.dp,
                                        shape = KiyoriUiShapes.control,
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                ) {
                                    Text(
                                        text = details.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (details.description.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = details.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        val categoryVisual = resolvePackageCategoryVisual(details.category)
                                        val categoryColors = categoryVisual.resolveColors()
                                        PluginMetaChip(
                                            text = localizedPackageCategoryLabel(details.category),
                                            containerColor = categoryColors.container,
                                            contentColor = categoryColors.icon
                                        )
                                        if (packageName == com.kiyori.integration.ai.engines.CodexConnectionPlugin.id ||
                                            packageName == com.kiyori.integration.ai.engines.AntigravityConnectionPlugin.id
                                        ) {
                                            PluginMetaChip(
                                                text = "内置",
                                                containerColor = pluginColors.container,
                                                contentColor = pluginColors.icon,
                                            )
                                            val isCodexBridge = packageName == com.kiyori.integration.ai.engines.CodexConnectionPlugin.id
                                            val bridgeTone = (if (isCodexBridge) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.PURPLE).resolveColors()
                                            PluginMetaChip(
                                                text = if (isCodexBridge) "桥接 · Codex" else "桥接 · Antigravity",
                                                containerColor = bridgeTone.container,
                                                contentColor = bridgeTone.icon,
                                            )
                                        }
                                        if (details.subpackages.isNotEmpty()) {
                                            PluginMetaChip(
                                                text = stringResource(R.string.plugin_subpackage_count, details.subpackages.size),
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (details.uiModuleCount > 0) {
                                            val toolboxColors = KiyoriSemanticTone.CYAN.resolveColors()
                                            PluginMetaChip(
                                                text = stringResource(R.string.pkg_plugin_capability_toolbox),
                                                containerColor = toolboxColors.container,
                                                contentColor = toolboxColors.icon
                                            )
                                        }
                                        val isV2Api = details.apiVersion.trim().startsWith("2.")
                                        if (isV2Api) {
                                            val apiTone = KiyoriSemanticTone.GREEN.resolveColors()
                                            PluginMetaChip(
                                                text = "API ${details.apiVersion}",
                                                containerColor = apiTone.container,
                                                contentColor = apiTone.icon
                                            )
                                        }
                                    }
                                }
                                Switch(
                                    checked = isEnabled,
                                    onCheckedChange = { checked -> onTogglePlugin(details, checked) },
                                    colors =
                                        SwitchDefaults.colors(
                                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                            checkedTrackColor = pluginColors.icon,
                                            uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                                            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                        )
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

        if (isLoading && plugins.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun PluginMetaChip(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = KiyoriUiShapes.small,
        color = containerColor
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
