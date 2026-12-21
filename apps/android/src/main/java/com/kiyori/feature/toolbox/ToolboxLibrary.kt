package com.kiyori.feature.toolbox

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ToolboxGroup
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.data.preferences.ToolboxVisibilityChange
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.launch

internal enum class ToolboxFilter(val label: Int) {
    ALL(R.string.ktm_all),
    HIDDEN(R.string.ktm_hidden),
    VISIBLE(R.string.ktm_visible),
    FAVORITES(R.string.ktm_favorite),
    SHORTCUTS(R.string.ktm_drawer),
}

internal fun filterToolboxLibrary(
    tools: List<ToolboxItem>,
    display: ToolboxDisplayPreferences,
    filter: ToolboxFilter,
    query: String,
): List<ToolboxItem> {
    val matches = searchToolboxItems(tools, display, query)
    return when (filter) {
        ToolboxFilter.ALL -> matches
        ToolboxFilter.HIDDEN -> matches.filter { it.id in display.hiddenToolIds }
        ToolboxFilter.VISIBLE -> matches.visibleOnWorkbench(display)
        ToolboxFilter.FAVORITES -> orderedToolboxFavorites(matches, display.favorites)
        ToolboxFilter.SHORTCUTS -> aiDrawerShortcutTools(matches, display.aiDrawerShortcuts)
    }
}

@Composable
internal fun ToolboxGroup.displayTitle(): String = when (id) {
    "CONTENT" -> stringResource(R.string.ktm_group_content)
    "TEXT" -> stringResource(R.string.ktm_group_text)
    "IMAGE" -> stringResource(R.string.ktm_group_image)
    "AI" -> stringResource(R.string.ktm_group_ai)
    "DEVELOPMENT" -> stringResource(R.string.ktm_group_development)
    "DEVICE" -> stringResource(R.string.ktm_group_device)
    "EXTENSION" -> stringResource(R.string.ktm_group_extension)
    else -> title
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolboxLibrary(
    tools: List<ToolboxItem>,
    preferences: ToolboxPreferenceState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val display = preferences.value
    val enabled = display != null && !preferences.saving
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ToolboxFilter.ALL) }
    var colorId by rememberSaveable { mutableStateOf<String?>(null) }
    var moveId by rememberSaveable { mutableStateOf<String?>(null) }
    val groups = remember(display?.layout) { display?.layout?.orderedGroups()?.associateBy { it.id }.orEmpty() }
    val matches = remember(display, tools, filter, query) {
        if (display == null) emptyList() else filterToolboxLibrary(tools, display, filter, query)
    }
    val (hidden, visible) = remember(matches, display?.hiddenToolIds) {
        val ids = matches.mapTo(linkedSetOf()) { it.id }
        val hidden = ids.intersect(display?.hiddenToolIds.orEmpty())
        hidden to (ids - hidden)
    }
    var lastChange by remember { mutableStateOf<ToolboxVisibilityChange?>(null) }

    fun changeVisibility(ids: Set<String>, show: Boolean) {
        if (enabled && ids.isNotEmpty()) scope.launch {
            var delta: ToolboxVisibilityChange? = null
            if (preferences.save { delta = setToolsVisible(ids, show) }) {
                lastChange = delta?.takeIf { it.affected.isNotEmpty() }
            }
        }
    }

    LaunchedEffect(tools) {
        if (tools.none { it.id == colorId }) colorId = null
        if (tools.none { it.id == moveId }) moveId = null
    }
    val listState = rememberLazyListState()
    LaunchedEffect(preferences.error) {
        if (preferences.error != null) listState.scrollToItem(0)
    }
    val back = { if (!preferences.saving) onBack() }
    BackHandler(onBack = back)
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.ktm_library),
        onBack = back, modifier = modifier, listState = listState, collapseOnScroll = false,
    ) {
        item("controls") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolboxEditorSearch(query, enabled = true) { query = it }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ToolboxFilter.entries, key = { it.name }) { option ->
                        FilterChip(
                            selected = filter == option, onClick = { filter = option },
                            label = { Text(stringResource(option.label)) },
                        )
                    }
                }
                Text(
                    stringResource(R.string.ktm_library_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToolboxPreferenceNotice(preferences)
                lastChange?.let { change ->
                    Row(
                        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(
                                if (change.shown) R.string.ktm_shown else R.string.ktm_hidden_now,
                                change.affected.size,
                            ),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(enabled = enabled, onClick = {
                            scope.launch {
                                if (preferences.save { undoVisibility(change) }) lastChange = null
                            }
                        }) { Text(stringResource(R.string.ktm_undo)) }
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hidden.isNotEmpty()) FilledTonalButton(
                        enabled = enabled, onClick = { changeVisibility(hidden, true) },
                    ) { Text(stringResource(R.string.ktm_show_batch, hidden.size)) }
                    if (visible.isNotEmpty()) TextButton(
                        enabled = enabled, onClick = { changeVisibility(visible, false) },
                    ) { Text(stringResource(R.string.ktm_hide_batch, visible.size)) }
                }
            }
        }
        if (display != null && matches.isEmpty()) item("empty") {
            Text(stringResource(R.string.ktm_empty), style = MaterialTheme.typography.bodyMedium)
            if (filter != ToolboxFilter.ALL || query.isNotEmpty()) {
                TextButton(onClick = { filter = ToolboxFilter.ALL; query = "" }) {
                    Text(stringResource(R.string.ktm_clear_filter))
                }
            }
        }
        if (display != null) items(matches, key = { "tool:" + it.id }) { tool ->
            val checked = tool.id in visible
            val group = groups[toolboxGroupId(tool, display)]
            var menu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).heightIn(min = 56.dp)
                        .toggleable(checked, enabled, Role.Switch) { changeVisibility(setOf(tool.id), it) }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToolboxToolIcon(tool, display.colors, compact = true)
                    Column(Modifier.weight(1f)) {
                        Text(tool.title, style = MaterialTheme.typography.titleSmall)
                        if (group != null) Text(
                            group.displayTitle(), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked, onCheckedChange = null, enabled = enabled)
                }
                Box {
                    IconButton(enabled = enabled, onClick = { menu = true }) {
                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.ktm_choose, tool.title))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        val favorite = tool.id in display.favorites
                        val shortcut = tool.id in display.aiDrawerShortcuts
                        DropdownMenuItem(
                            text = { Text(stringResource(if (favorite) R.string.ktm_unpin else R.string.ktm_pin)) },
                            onClick = {
                                menu = false
                                scope.launch {
                                    preferences.save {
                                        updateFavorites { if (favorite) it - tool.id else (it + tool.id).distinct() }
                                    }
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(if (shortcut) R.string.ktm_unlink else R.string.ktm_link)) },
                            onClick = {
                                menu = false
                                scope.launch {
                                    preferences.save {
                                        updateAiDrawerShortcuts { if (shortcut) it - tool.id else (it + tool.id).distinct() }
                                    }
                                }
                            },
                        )
                        DropdownMenuItem(text = { Text(stringResource(R.string.ktm_color)) },
                            onClick = { menu = false; colorId = tool.id })
                        DropdownMenuItem(text = { Text(stringResource(R.string.ktm_move)) },
                            onClick = { menu = false; moveId = tool.id })
                    }
                }
            }
        }
    }
    tools.firstOrNull { it.id == colorId }?.let { tool ->
        ToolboxColorPicker(tool, preferences) { colorId = null }
    }
    tools.firstOrNull { it.id == moveId }?.let { tool ->
        ToolboxMoveToolsDrawer(tools, preferences, setOf(tool.id)) { moveId = null }
    }
}
