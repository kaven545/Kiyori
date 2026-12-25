package com.kiyori.feature.toolbox

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriActionIconStrip
import com.kiyori.ui.components.KiyoriActionStripItem
import com.kiyori.ui.components.KiyoriDrawerNavigationRow
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriListDivider
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSheetActionRow
import kotlinx.coroutines.launch

/** 快捷项只投影注册目录；停用扩展的 ID 保留在偏好中，不创建失效路由或第二个工具实例。 */
internal fun aiDrawerShortcutTools(tools: List<ToolboxItem>, ids: List<String>): List<ToolboxItem> =
    orderedToolboxFavorites(tools, ids)

@Composable
internal fun AiDrawerToolShortcuts(
    enabled: Boolean,
    selectedEntryId: String?,
    onOpenTool: (ToolboxItem) -> Unit,
    onOpenDocument: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenWeather: () -> Unit = {},
) {
    val context = LocalContext.current
    val tools = rememberToolboxCatalog()
    val preferences = rememberToolboxPreferences()
    val scope = rememberCoroutineScope()
    var menuId by rememberSaveable { mutableStateOf<String?>(null) }
    var colorId by rememberSaveable { mutableStateOf<String?>(null) }
    val display = preferences.value
    val visible = remember(tools, display?.aiDrawerShortcuts) {
        aiDrawerShortcutTools(tools, display?.aiDrawerShortcuts.orEmpty())
    }
    val visibleIds = remember(visible) { visible.map { it.id } }
    val open: (ToolboxItem) -> Unit = { tool ->
        scope.launch { preferences.recordRecentBestEffort(tool.id) }
        openToolboxEntry(
            context = context,
            tool = tool,
            onOpenDocument = onOpenDocument,
            onOpenMusic = onOpenMusic,
            onOpenWeather = onOpenWeather,
            onOpenRegisteredTool = onOpenTool,
        )
    }
    // 外层关闭/扩展停用后释放菜单；自身移除成功仍等待底部抽屉退出动画。
    LaunchedEffect(enabled, visibleIds) {
        if (!enabled || visible.none { it.id == menuId }) menuId = null
        if (!enabled || visible.none { it.id == colorId }) colorId = null
    }
    AiDrawerShortcutRows(visible, display?.colors.orEmpty(), selectedEntryId, enabled, open, { menuId = it.id })
    ToolboxPreferenceNotice(preferences)
    tools.firstOrNull { it.id == colorId }?.takeIf { enabled }?.let { tool ->
        ToolboxColorPicker(tool, preferences, onDismiss = { colorId = null })
    }
    tools.firstOrNull { it.id == menuId }?.takeIf { enabled }?.let { tool ->
        var afterDismiss by remember(tool.id) { mutableStateOf<(() -> Unit)?>(null) }
        KiyoriModalBottomDrawer(onDismissRequest = { menuId = null; afterDismiss?.invoke() },
            confirmDismiss = { !preferences.saving }) { dismiss ->
            KiyoriDrawerScaffold(title = tool.title, onClose = dismiss, scrollableContent = false) {
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val moveActions = listOf(
                        Triple(ToolboxMove.FIRST, stringResource(R.string.ktm_first), Icons.Outlined.VerticalAlignTop),
                        Triple(ToolboxMove.PREVIOUS, stringResource(R.string.ktm_up), Icons.Outlined.ArrowUpward),
                        Triple(ToolboxMove.NEXT, stringResource(R.string.ktm_down), Icons.Outlined.ArrowDownward),
                        Triple(ToolboxMove.LAST, stringResource(R.string.ktm_last), Icons.Outlined.VerticalAlignBottom),
                    ).map { (move, title, icon) ->
                        KiyoriActionStripItem(
                            icon = icon,
                            label = title,
                            enabled = !preferences.saving && moveToolboxItem(visibleIds, tool.id, move) != visibleIds,
                            tone = KiyoriSemanticTone.BLUE,
                            onClick = {
                                scope.launch {
                                    if (preferences.save { updateAiDrawerShortcuts { stored ->
                                        // 事务内重算当前可见顺序，保留并发新增与暂不可见扩展的槽位。
                                        val current = aiDrawerShortcutTools(tools, stored).map { it.id }
                                        mergeToolboxVisibleOrder(stored, moveToolboxItem(current, tool.id, move))
                                    } }) dismiss()
                                }
                            },
                        )
                    }
                    KiyoriActionIconStrip(items = moveActions)

                    KiyoriGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.groupCard,
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        KiyoriSheetActionRow(
                            title = stringResource(R.string.ktm_open),
                            icon = Icons.AutoMirrored.Outlined.OpenInNew,
                            iconTone = KiyoriSemanticTone.BLUE,
                            enabled = !preferences.saving,
                            onClick = { afterDismiss = { open(tool) }; dismiss() },
                        )
                        KiyoriListDivider(insetStart = 62.dp)
                        KiyoriSheetActionRow(
                            title = stringResource(R.string.ktm_color),
                            icon = Icons.Outlined.Palette,
                            iconTone = KiyoriSemanticTone.PURPLE,
                            enabled = !preferences.saving,
                            showChevron = true,
                            onClick = { afterDismiss = { colorId = tool.id }; dismiss() },
                        )
                        KiyoriListDivider(insetStart = 62.dp)
                        KiyoriSheetActionRow(
                            title = stringResource(R.string.ktm_remove_drawer),
                            icon = Icons.Outlined.RemoveCircleOutline,
                            destructive = true,
                            enabled = !preferences.saving,
                            onClick = {
                                scope.launch {
                                    if (preferences.save { updateAiDrawerShortcuts { it - tool.id } }) dismiss()
                                }
                            },
                        )
                    }
                    Text(stringResource(R.string.ktm_drawer_scope),
                        Modifier.padding(horizontal = 4.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ToolboxPreferenceNotice(preferences)
                }
            }
        }
    }
}

@Composable
internal fun AiDrawerShortcutRows(
    tools: List<ToolboxItem>, palette: Map<String, String>, selectedEntryId: String?, enabled: Boolean,
    onOpen: (ToolboxItem) -> Unit, onMenu: (ToolboxItem) -> Unit,
) {
    tools.forEach { tool -> key(tool.id) {
        KiyoriDrawerNavigationRow(icon = tool.icon,
            label = tool.title, selected = selectedEntryId != null && tool.entry?.entryId == selectedEntryId, enabled = enabled,
            colorsOverride = toolboxColors(tool, palette),
            onClick = { onOpen(tool) }, onLongClick = { onMenu(tool) })
    } }
}
