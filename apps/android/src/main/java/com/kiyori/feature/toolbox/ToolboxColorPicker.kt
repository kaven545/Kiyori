package com.kiyori.feature.toolbox

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.launch

private val toolboxColorLabels = mapOf(
    KiyoriSettingsHomeIconPalette.ACCOUNT_CONNECTION to R.string.ktm_green,
    KiyoriSettingsHomeIconPalette.AI_ASSISTANT to R.string.ktm_purple,
    KiyoriSettingsHomeIconPalette.MINI_APP to R.string.ktm_teal,
    KiyoriSettingsHomeIconPalette.BROWSER to R.string.ktm_blue,
    KiyoriSettingsHomeIconPalette.DOWNLOADS to R.string.ktm_orange,
    KiyoriSettingsHomeIconPalette.FILE_MANAGER to R.string.ktm_olive,
    KiyoriSettingsHomeIconPalette.VIDEO_PLAYER to R.string.ktm_red,
    KiyoriSettingsHomeIconPalette.MUSIC_PLAYER to R.string.ktm_gold,
    KiyoriSettingsHomeIconPalette.AD_BLOCKER to R.string.ktm_brown,
    KiyoriSettingsHomeIconPalette.APPEARANCE to R.string.ktm_pink,
    KiyoriSettingsHomeIconPalette.DATA_BACKUP to R.string.ktm_indigo,
    KiyoriSettingsHomeIconPalette.MORE_FEATURES to R.string.ktm_cyan,
)

@Composable
internal fun ToolboxColorPicker(tool: ToolboxItem, preferences: ToolboxPreferenceState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !preferences.saving }) { dismiss ->
        KiyoriDrawerScaffold(title = stringResource(R.string.ktm_color), onClose = dismiss, scrollableContent = false) {
            val enabled = preferences.value != null && !preferences.saving
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f) *
                (MaterialTheme.typography.bodyMedium.fontSize.value / 14f).coerceAtLeast(1f)
            ToolboxPreferenceNotice(preferences)
            LazyVerticalGrid(
                columns = GridCells.Adaptive((144f * scale).dp),
                modifier = Modifier.weight(1f).selectableGroup(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(bottom = 8.dp)) {
                        Text(tool.title, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.ktm_sync_colors), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(listOf<KiyoriSettingsHomeIconPalette?>(null) + KiyoriSettingsHomeIconPalette.entries,
                    key = { it?.name ?: "default" }) { color ->
                    val settingsColors = LocalKiyoriSettingsColors.current
                    val selected = preferences.value?.colors?.get(tool.id) == color?.name
                    val palette = color?.let { mapOf(tool.id to it.name) }.orEmpty()
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = if (selected) settingsColors.accent.copy(alpha = 0.12f) else settingsColors.cardBackground,
                        border = BorderStroke(
                            width = if (selected) 1.4.dp else 0.7.dp,
                            color = if (selected) settingsColors.accent else settingsColors.divider,
                        ),
                        modifier = Modifier.clip(KiyoriUiShapes.control),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(
                                selected = selected, enabled = enabled, role = Role.RadioButton,
                                onClick = {
                                    if (selected) dismiss()
                                    else scope.launch {
                                        if (preferences.save { setToolColor(tool.id, color?.name) }) dismiss()
                                    }
                                },
                            ).padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ToolboxToolIcon(tool, palette, compact = true)
                            Text(
                                text = stringResource(color?.let(toolboxColorLabels::getValue) ?: R.string.ktm_auto),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) settingsColors.accent else settingsColors.primaryText,
                            )
                            RadioButton(selected = selected, onClick = null, enabled = enabled)
                        }
                    }
                }
            }
        }
    }
}
