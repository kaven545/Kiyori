package com.kiyori.app.shell

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.shell.KiyoriMinusOneColorPickerDrawer
import com.kiyori.app.ai.shell.KiyoriMinusOneQuickTool
import com.kiyori.app.ai.shell.KiyoriMinusOneQuickToolAction
import com.kiyori.app.ai.shell.KiyoriMinusOneQuickToolIconBadge
import com.kiyori.app.ai.shell.KiyoriMinusOneQuickToolSource
import com.kiyori.app.ai.shell.MinusOneQuickToolsPreferenceNotice
import com.kiyori.app.ai.shell.buildMinusOneQuickToolCatalog
import com.kiyori.app.ai.shell.rememberMinusOneQuickToolsPreferences
import com.kiyori.data.preferences.MinusOneQuickToolMove
import com.kiyori.data.preferences.moveMinusOneQuickToolTo
import com.kiyori.data.preferences.projectMinusOnePinnedTools
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun KiyoriMinusOneQuickToolsPage(
    toolboxQuickTools: List<KiyoriMinusOneQuickTool>,
    onBack: () -> Unit,
    onOpen: (KiyoriMinusOneQuickTool) -> Unit,
    modifier: Modifier = Modifier,
) {
    val preferences = rememberMinusOneQuickToolsPreferences()
    val catalog = remember(toolboxQuickTools) { buildMinusOneQuickToolCatalog(toolboxQuickTools) }
    val byId = remember(catalog) { catalog.associateBy { it.id } }
    val pinnedTools = preferences.value?.let { projectMinusOnePinnedTools(byId, it.pinnedIds) }.orEmpty()
    val pinnedIds = pinnedTools.map { it.id }
    var query by rememberSaveable { mutableStateOf("") }
    var coloringId by rememberSaveable { mutableStateOf<String?>(null) }
    var reset by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<List<String>?>(null) }
    var dragKnownIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val scope = rememberCoroutineScope()
    val latestPinnedIds by rememberUpdatedState(pinnedIds)
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromId = from.key as? String ?: return@rememberReorderableLazyListState
        val toId = to.key as? String ?: return@rememberReorderableLazyListState
        if (!dragging || fromId !in dragKnownIds || toId !in dragKnownIds) return@rememberReorderableLazyListState
        draft = moveMinusOneQuickToolTo(draft ?: latestPinnedIds, fromId, toId)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    val ordered = projectMinusOnePinnedTools(byId, draft ?: pinnedIds)
    val words = query.trim().split(Regex("\\s+")).filter(String::isNotBlank)
    fun matches(tool: KiyoriMinusOneQuickTool): Boolean = words.all { word ->
        listOf(tool.title, tool.description, tool.source.label, tool.keywords).any { it.contains(word, ignoreCase = true) }
    }
    val shownPinned = ordered.filter(::matches)
    val available = catalog.filter { it.id !in preferences.value?.pinnedIds.orEmpty() }.filter(::matches)
    val enabled = preferences.value != null && !preferences.saving && !preferences.loadFailed && !dragging
    BackHandler(enabled = dragging || preferences.saving) { /* 拖拽/事务完成后才允许离开。 */ }

    KiyoriSettingsTheme {
        val mistColors = kiyoriMistBackdropColors()
        Box(modifier.fillMaxSize().kiyoriMistBackdrop(mistColors)) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .heightIn(min = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onBack, enabled = !dragging && !preferences.saving, modifier = Modifier.size(48.dp)) {
                        Box(
                            Modifier.size(40.dp)
                                .shadow(6.dp, CircleShape, ambientColor = mistColors.chromeShadow, spotColor = mistColors.chromeShadow)
                                .clip(CircleShape)
                                .background(mistColors.chromeFill)
                                .border(KiyoriSurfaceTokens.outlineWidth, mistColors.chromeHairline, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回负一屏", Modifier.size(20.dp))
                        }
                    }
                    Text("快捷工具", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Surface(
                        shape = CircleShape,
                        color = mistColors.chromeFill,
                        border = androidx.compose.foundation.BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.chromeHairline),
                        shadowElevation = 0.dp,
                    ) {
                        TextButton({ preferences.clearTransientError(); reset = true }, enabled = enabled) { Text("重置") }
                    }
                }
                KiyoriSearchField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    enabled = !dragging && !preferences.saving, singleLine = true, label = "搜索快捷入口")
                MinusOneQuickToolsPreferenceNotice(preferences)
                if (preferences.value != null) LazyColumn(state = listState,
                    modifier = Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item("pinned-heading") { QuickToolsHeading("已在负一屏显示（${pinnedTools.size}）") }
                    if (words.isEmpty() && pinnedTools.size > 1) item("drag-hint") {
                        Text("长按条目拖动排序，松手自动保存；点击条目可直接打开。", Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(shownPinned, key = { it.id }) { tool ->
                        val index = ordered.indexOf(tool)
                        ReorderableItem(reorderState, key = tool.id) { isDragging ->
                            Surface(
                                shape = KiyoriUiShapes.groupCard,
                                color = if (isDragging) MaterialTheme.colorScheme.secondaryContainer else mistColors.cardFill,
                                border = androidx.compose.foundation.BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
                                shadowElevation = if (isDragging) 4.dp else 0.dp,
                            ) {
                                QuickToolManagerRow(tool, preferences.value?.colors?.get(tool.id), true, enabled,
                                    Modifier.longPressDraggableHandle(enabled = words.isEmpty() && pinnedTools.size > 1 && !preferences.saving && !preferences.loadFailed,
                                        onDragStarted = {
                                            draft = latestPinnedIds; dragKnownIds = latestPinnedIds.toSet(); dragging = true
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }, onDragStopped = {
                                            val order = draft
                                            val known = dragKnownIds
                                            dragging = false
                                            // 移动回调只改草稿，手势结束只发出一次持久化事务。
                                            scope.launch {
                                                try { if (order != null && order != latestPinnedIds) preferences.save { commitVisibleOrder(order, known) }
                                                } finally { draft = null; dragKnownIds = emptySet() }
                                            }
                                        }).semantics { stateDescription = "第 ${index + 1} 项，共 ${ordered.size} 项，长按拖动排序" },
                                    onOpen = { onOpen(tool) }, onToggle = { scope.launch { preferences.save { removeShortcut(tool.id) } } },
                                    onColor = { preferences.clearTransientError(); coloringId = tool.id }, index = index, count = ordered.size,
                                    onMove = { move -> scope.launch { preferences.save { moveVisible(tool.id, latestPinnedIds, move) } } })
                            }
                        }
                    }
                    item("available-heading") { QuickToolsHeading("可添加的快捷入口") }
                    KiyoriMinusOneQuickToolSource.entries.forEach { source ->
                        val tools = available.filter { it.source == source }
                        if (tools.isNotEmpty()) {
                            item("source-${source.name}") {
                                Text(source.label, Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            items(tools, key = { it.id }) { tool ->
                                KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                                    QuickToolManagerRow(tool, preferences.value?.colors?.get(tool.id), false, enabled,
                                        onOpen = { onOpen(tool) }, onToggle = { scope.launch { preferences.save { addShortcut(tool.id) } } },
                                        onColor = { preferences.clearTransientError(); coloringId = tool.id })
                                }
                            }
                        }
                    }
                    if (shownPinned.isEmpty() && available.isEmpty() && words.isNotEmpty()) item("empty-search") {
                        Text("未找到匹配的快捷入口", Modifier.fillMaxWidth().padding(20.dp))
                    }
                }
            }
            }
        }
        if (reset) KiyoriAlertDialog(onDismissRequest = { if (!preferences.saving) reset = false },
            title = { Text("重置快捷工具？") }, text = { Column {
                Text("恢复默认 8 个快捷工具及默认图标颜色。")
                preferences.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            } },
            confirmButton = { TextButton(onClick = { scope.launch { if (preferences.save { resetToDefaults() }) reset = false } },
                enabled = enabled, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("重置") } },
            dismissButton = { TextButton({ reset = false }, enabled = !preferences.saving) { Text("取消") } })
        coloringId?.let(byId::get)?.let { tool ->
            KiyoriMinusOneColorPickerDrawer(tool, preferences.value?.colors?.get(tool.id), preferences.saving, preferences.errorMessage,
                onSelectColor = { preferences.save { setColor(tool.id, it) } }, onDismiss = { coloringId = null })
        }
    }
}

@Composable
private fun QuickToolsHeading(title: String) {
    Text(
        title,
        Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun QuickToolManagerRow(
    tool: KiyoriMinusOneQuickTool, color: String?, pinned: Boolean, enabled: Boolean, modifier: Modifier = Modifier,
    onOpen: () -> Unit, onToggle: () -> Unit, onColor: () -> Unit,
    index: Int = 0, count: Int = 0, onMove: (MinusOneQuickToolMove) -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) menu = false }
    Row(modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(enabled = enabled, role = Role.Button, onClickLabel = "打开${tool.title}", onClick = onOpen)
            .heightIn(min = 56.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            KiyoriMinusOneQuickToolIconBadge(tool, color)
            Column(Modifier.weight(1f).padding(start = 8.dp, end = 4.dp)) {
                Text(tool.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(tool.source.label, tool.description).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Switch(pinned, { onToggle() }, enabled = enabled, modifier = Modifier.semantics { contentDescription = "在负一屏显示${tool.title}" })
        Box {
            IconButton({ menu = true }, enabled = enabled) { Icon(Icons.Outlined.MoreVert, "${tool.title}的更多选项") }
            KiyoriPopupMenu(menu, { menu = false }) {
                fun select(action: () -> Unit) { menu = false; action() }
                if (pinned) {
                    KiyoriMenuItem(text = { Text("置顶") }, enabled = index > 0, onClick = { select { onMove(MinusOneQuickToolMove.FIRST) } })
                    KiyoriMenuItem(text = { Text("置底") }, enabled = index < count - 1, onClick = { select { onMove(MinusOneQuickToolMove.LAST) } })
                    KiyoriMenuItem(text = { Text("前移") }, enabled = index > 0, onClick = { select { onMove(MinusOneQuickToolMove.PREVIOUS) } })
                    KiyoriMenuItem(text = { Text("后移") }, enabled = index < count - 1, onClick = { select { onMove(MinusOneQuickToolMove.NEXT) } })
                } else KiyoriMenuItem(text = { Text("添加到负一屏") }, onClick = { select(onToggle) })
                KiyoriMenuItem(text = { Text("设置图标颜色") }, onClick = { select(onColor) })
                if (pinned) {
                    HorizontalDivider()
                    KiyoriMenuItem(text = { Text("从负一屏移除", color = MaterialTheme.colorScheme.error) }, onClick = { select(onToggle) })
                } else if (tool.action != KiyoriMinusOneQuickToolAction.NONE) KiyoriMenuItem(text = { Text("打开${tool.title}") }, onClick = { select(onOpen) })
            }
        }
    }
}
