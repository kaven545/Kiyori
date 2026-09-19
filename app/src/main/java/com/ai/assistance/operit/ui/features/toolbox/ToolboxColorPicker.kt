package com.ai.assistance.operit.ui.features.toolbox

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.components.KiyoriDrawerScaffold
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import kotlinx.coroutines.launch

private val toolboxColorLabels = mapOf(
    KiyoriSettingsHomeIconPalette.ACCOUNT_CONNECTION to "绿色",
    KiyoriSettingsHomeIconPalette.AI_ASSISTANT to "紫色",
    KiyoriSettingsHomeIconPalette.MINI_APP to "青绿",
    KiyoriSettingsHomeIconPalette.BROWSER to "蓝色",
    KiyoriSettingsHomeIconPalette.DOWNLOADS to "橙色",
    KiyoriSettingsHomeIconPalette.FILE_MANAGER to "橄榄绿",
    KiyoriSettingsHomeIconPalette.VIDEO_PLAYER to "红色",
    KiyoriSettingsHomeIconPalette.MUSIC_PLAYER to "金色",
    KiyoriSettingsHomeIconPalette.AD_BLOCKER to "棕色",
    KiyoriSettingsHomeIconPalette.APPEARANCE to "粉色",
    KiyoriSettingsHomeIconPalette.DATA_BACKUP to "靛蓝",
    KiyoriSettingsHomeIconPalette.MORE_FEATURES to "青色",
)

@Composable
internal fun ToolboxColorPicker(tool: ToolboxItem, preferences: ToolboxPreferenceState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !preferences.saving }) { dismiss ->
        KiyoriDrawerScaffold(title = "设置颜色", onClose = dismiss, scrollableContent = false) {
            Text(tool.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            ToolboxPreferenceNotice(preferences)
            LazyColumn(Modifier.weight(1f).selectableGroup(), contentPadding = PaddingValues(horizontal = 16.dp)) {
                items(listOf<KiyoriSettingsHomeIconPalette?>(null) + KiyoriSettingsHomeIconPalette.entries,
                    key = { it?.name ?: "default" }) { color ->
                    val selected = preferences.value?.colors?.get(tool.id) == color?.name
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(
                        selected = selected, enabled = preferences.value != null && !preferences.saving,
                        role = Role.RadioButton,
                        onClick = { scope.launch { if (preferences.save { setToolColor(tool.id, color?.name) }) dismiss() } },
                    ).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ToolboxToolIcon(tool, color?.let { mapOf(tool.id to it.name) }.orEmpty(), compact = true)
                        Text(color?.let(toolboxColorLabels::getValue) ?: "默认 · 功能配色", Modifier.weight(1f))
                        RadioButton(selected = selected, onClick = null, enabled = !preferences.saving)
                    }
                }
            }
        }
    }
}
