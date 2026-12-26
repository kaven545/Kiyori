package com.kiyori.feature.toolbox

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ToolboxGroup
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.data.preferences.ToolboxVisibilityChange
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.settings.workspace.AssistantNoMatches
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.ui.components.KiyoriFilterStrip
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriHeroStatData
import com.kiyori.ui.components.KiyoriInlineBadge
import com.kiyori.ui.components.KiyoriPageHero
import com.kiyori.ui.components.KiyoriSwitch
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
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
    val colors = LocalKiyoriSettingsColors.current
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
    val summaryCounts = remember(tools, display) {
        if (display == null) null else {
            val allIds = tools.mapTo(hashSetOf()) { it.id }
            val hiddenCount = display.hiddenToolIds.count { it in allIds }
            val visibleCount = (allIds.size - hiddenCount).coerceAtLeast(0)
            val favCount = display.favorites.count { it in allIds }
            val shortcutCount = display.aiDrawerShortcuts.count { it in allIds }
            intArrayOf(visibleCount, hiddenCount, favCount, shortcutCount)
        }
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
    val filterItems = ToolboxFilter.entries.map { it to stringResource(it.label) }
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.ktm_library),
        onBack = back, modifier = modifier, listState = listState, collapseOnScroll = true,
    ) {
        if (summaryCounts != null) {
            item("library_hero", contentType = "hero") {
                KiyoriPageHero(
                    title = stringResource(R.string.ktm_library),
                    subtitle = stringResource(R.string.ktm_library_subtitle),
                    stats = listOf(
                        KiyoriHeroStatData(summaryCounts[0].toString(), stringResource(R.string.ktm_library_stat_visible)),
                        KiyoriHeroStatData(summaryCounts[1].toString(), stringResource(R.string.ktm_library_stat_hidden)),
                        KiyoriHeroStatData(summaryCounts[2].toString(), stringResource(R.string.ktm_library_stat_favorites)),
                        KiyoriHeroStatData(summaryCounts[3].toString(), stringResource(R.string.ktm_library_stat_shortcuts)),
                    ),
                    contentPadding = PaddingValues(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 10.dp),
                )
            }
        }
        item("controls", contentType = "controls") {
            KiyoriSettingsGroupCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ToolboxEditorSearch(query, enabled = true) { query = it }
                    KiyoriFilterStrip(
                        items = filterItems,
                        selected = filter,
                        onSelect = { filter = it },
                        contentPadding = PaddingValues(0.dp),
                        compact = true,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.ktm_library_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        if (display != null) {
                            AssistantStatusPill(
                                text = stringResource(R.string.ks_toolbox_matches_count, matches.size),
                                tone = KiyoriSemanticTone.BLUE,
                            )
                        }
                    }
                    ToolboxPreferenceNotice(preferences)
                    AnimatedVisibility(visible = lastChange != null) {
                        lastChange?.let { change ->
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = colors.accent.copy(alpha = 0.10f),
                                border = BorderStroke(0.8.dp, colors.accent.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                        .semantics { liveRegion = LiveRegionMode.Polite },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        stringResource(
                                            if (change.shown) R.string.ktm_shown else R.string.ktm_hidden_now,
                                            change.affected.size,
                                        ),
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.primaryText,
                                    )
                                    TextButton(enabled = enabled, onClick = {
                                        scope.launch {
                                            if (preferences.save { undoVisibility(change) }) lastChange = null
                                        }
                                    }) {
                                        Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.ktm_undo))
                                    }
                                }
                            }
                        }
                    }
                    if (hidden.isNotEmpty() || visible.isNotEmpty()) {
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (hidden.isNotEmpty()) FilledTonalButton(
                                enabled = enabled,
                                shape = KiyoriUiShapes.control,
                                onClick = { changeVisibility(hidden, true) },
                            ) { Text(stringResource(R.string.ktm_show_batch, hidden.size)) }
                            if (visible.isNotEmpty()) OutlinedButton(
                                enabled = enabled,
                                shape = KiyoriUiShapes.control,
                                onClick = { changeVisibility(visible, false) },
                            ) { Text(stringResource(R.string.ktm_hide_batch, visible.size)) }
                        }
                    }
                }
            }
        }
        if (display != null && matches.isEmpty()) item("empty") {
            AssistantNoMatches(
                title = stringResource(R.string.ktm_empty),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                filter = ToolboxFilter.ALL
                query = ""
            }
        }
        if (display != null) items(matches, key = { "tool:" + it.id }, contentType = { "tool_row" }) { tool ->
            val checked = tool.id in visible
            val group = groups[toolboxGroupId(tool, display)]
            val favorite = tool.id in display.favorites
            val shortcut = tool.id in display.aiDrawerShortcuts
            var menu by remember { mutableStateOf(false) }
            KiyoriGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = KiyoriUiShapes.card,
                contentPadding = PaddingValues(0.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .toggleable(checked, enabled, Role.Switch) { changeVisibility(setOf(tool.id), it) }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ToolboxToolIcon(tool, display.colors, compact = true)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = tool.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = colors.primaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (group != null) {
                                    Text(
                                        text = group.displayTitle(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText,
                                    )
                                }
                                if (favorite) {
                                    KiyoriInlineBadge(
                                        text = stringResource(R.string.ks_toolbox_badge_favorite),
                                        tone = KiyoriSemanticTone.ORANGE,
                                    )
                                }
                                if (shortcut) {
                                    KiyoriInlineBadge(
                                        text = stringResource(R.string.ks_toolbox_badge_drawer),
                                        tone = KiyoriSemanticTone.CYAN,
                                    )
                                }
                            }
                        }
                        KiyoriSwitch(checked, onCheckedChange = null, enabled = enabled)
                    }
                    Box {
                        IconButton(enabled = enabled, onClick = { menu = true }) {
                            Icon(Icons.Outlined.MoreVert, stringResource(R.string.ktm_choose, tool.title))
                        }
                        KiyoriPopupMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            KiyoriMenuItem(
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
                            KiyoriMenuItem(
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
                            KiyoriMenuItem(text = { Text(stringResource(R.string.ktm_color)) },
                                onClick = { menu = false; colorId = tool.id })
                            KiyoriMenuItem(text = { Text(stringResource(R.string.ktm_move)) },
                                onClick = { menu = false; moveId = tool.id })
                        }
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
