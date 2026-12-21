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
import com.kiyori.ui.components.KiyoriDrawerNavigationRow
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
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
    val visible = aiDrawerShortcutTools(tools, display?.aiDrawerShortcuts.orEmpty())
    val open: (ToolboxItem) -> Unit = { tool ->
        when (tool.id) {
            DOCUMENT_TOOL_ID -> onOpenDocument()
            MUSIC_TOOL_ID -> onOpenMusic()
            WEATHER_TOOL_ID -> onOpenWeather()
            READING_TOOL_ID -> com.kiyori.integration.reading.ReaderLauncher.openShelf(context)
            "toolbox.anima_local_generation" -> com.kiyori.integration.imagegeneration.NightmareLauncher.open(context)
            "toolbox.html_packager" -> com.kiyori.integration.webtoapp.WebToAppLauncher.open(context)
            "toolbox.runtime_performance" -> com.kiyori.integration.performance.PerformanceMonitorLauncher.open(context)
            else -> onOpenTool(tool)
        }
    }
    // 外层关闭/扩展停用后释放菜单；自身移除成功仍等待底部抽屉退出动画。
    LaunchedEffect(enabled, visible.map { it.id }) {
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
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                    ToolboxMenuAction(stringResource(R.string.ktm_open), Icons.AutoMirrored.Outlined.OpenInNew, !preferences.saving) {
                        afterDismiss = { open(tool) }; dismiss()
                    }
                    ToolboxMenuAction(stringResource(R.string.ktm_remove_drawer), Icons.Outlined.RemoveCircleOutline, !preferences.saving) {
                        scope.launch {
                            if (preferences.save { updateAiDrawerShortcuts { it - tool.id } }) dismiss()
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    listOf(
                        Triple(ToolboxMove.FIRST, stringResource(R.string.ktm_first), Icons.Outlined.VerticalAlignTop),
                        Triple(ToolboxMove.LAST, stringResource(R.string.ktm_last), Icons.Outlined.VerticalAlignBottom),
                        Triple(ToolboxMove.PREVIOUS, stringResource(R.string.ktm_up), Icons.Outlined.ArrowUpward),
                        Triple(ToolboxMove.NEXT, stringResource(R.string.ktm_down), Icons.Outlined.ArrowDownward),
                    ).forEach { (move, title, icon) ->
                        val ids = visible.map { it.id }
                        ToolboxMenuAction(title, icon, !preferences.saving && moveToolboxItem(ids, tool.id, move) != ids) {
                            scope.launch {
                                if (preferences.save { updateAiDrawerShortcuts { stored ->
                                    // 事务内重算当前可见顺序，保留并发新增与暂不可见扩展的槽位。
                                    val current = aiDrawerShortcutTools(tools, stored).map { it.id }
                                    mergeToolboxVisibleOrder(stored, moveToolboxItem(current, tool.id, move))
                                } }) dismiss()
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    ToolboxMenuAction(stringResource(R.string.ktm_color), Icons.Outlined.Palette, !preferences.saving) {
                        afterDismiss = { colorId = tool.id }; dismiss()
                    }
                    Text(stringResource(R.string.ktm_drawer_scope),
                        Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall,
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
