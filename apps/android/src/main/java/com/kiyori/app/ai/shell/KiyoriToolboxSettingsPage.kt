package com.kiyori.app.ai.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.data.preferences.ToolboxViewMode
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.feature.toolbox.ToolboxFavoritesEditor
import com.kiyori.feature.toolbox.ToolboxGroupManager
import com.kiyori.feature.toolbox.ToolboxPreferenceNotice
import com.kiyori.feature.toolbox.rememberToolboxCatalog
import com.kiyori.feature.toolbox.rememberToolboxPreferences
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.launch

@Composable
internal fun KiyoriToolboxSettingsPage(
    onBack: () -> Unit,
    onOpenDetail: (KiyoriSettingsDetail) -> Unit,
    onOpenAnimaModels: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val preferences = rememberToolboxPreferences()
    val tools = rememberToolboxCatalog()
    var editing by rememberSaveable { mutableStateOf(false) }
    var clearColors by rememberSaveable { mutableStateOf(false) }
    var groups by rememberSaveable { mutableStateOf(false) }
    var choosingLayout by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)
    KiyoriCollapsingSettingsPage(title = "工具箱", onBack = onBack, modifier = modifier) {
        item { ToolboxPreferenceNotice(preferences) }
        item {
            KiyoriSettingsGroupSection("本地生图", "") {
                KiyoriSettingsRow(title = "Anima 模型管理", description = "下载源、模型安装与删除、档位适配状态",
                    kind = KiyoriSettingsRowKind.NAVIGATION, onClick = onOpenAnimaModels)
            }
        }
        item {
            KiyoriSettingsGroupSection("页面布局", "") {
                KiyoriSettingsRow(title = stringResource(R.string.toolbox_layout_title), description = "胶囊和列表共用分组、常用工具与自定义颜色",
                    value = stringResource(if (preferences.value?.viewMode == ToolboxViewMode.CAPSULES) R.string.toolbox_layout_capsules else R.string.toolbox_layout_list),
                    kind = KiyoriSettingsRowKind.NAVIGATION, enabled = preferences.value != null && !preferences.saving,
                    onClick = { choosingLayout = true })
                KiyoriSettingsDivider()
                KiyoriSettingsRow(title = "常用工具", description = "添加、移除与调整顺序",
                    kind = KiyoriSettingsRowKind.NAVIGATION, icon = Icons.Outlined.StarOutline,
                    iconTone = KiyoriSemanticTone.ORANGE, onClick = { editing = true })
                KiyoriSettingsDivider()
                KiyoriSettingsRow(title = "管理分组", description = "新建、重命名、排序与批量移动工具",
                    kind = KiyoriSettingsRowKind.NAVIGATION, enabled = preferences.value != null && !preferences.saving,
                    onClick = { groups = true })
            }
        }
        item {
            KiyoriSettingsGroupSection("语音转换", "") {
                kiyoriToolboxSpeechSettings.forEachIndexed { index, entry ->
                    KiyoriSettingsRow(
                        title = stringResource(entry.titleRes),
                        description = stringResource(entry.descriptionRes),
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        onClick = { onOpenDetail(entry.detail) },
                    )
                    if (index != kiyoriToolboxSpeechSettings.lastIndex) KiyoriSettingsDivider()
                }
            }
        }
        item {
            KiyoriSettingsGroupSection("外观", "") {
                KiyoriSettingsRow(title = "恢复工具颜色", description = "恢复默认功能配色；可长按单个工具设置颜色",
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    enabled = preferences.value?.colors?.isNotEmpty() == true && !preferences.saving,
                    onClick = { clearColors = true })
            }
        }
    }
    if (editing) ToolboxFavoritesEditor(tools, preferences, onDismiss = { editing = false })
    if (groups) ToolboxGroupManager(tools, preferences, onDismiss = { groups = false })
    if (choosingLayout) KiyoriSettingsSelectionSheet(
        selection = KiyoriSettingsSelection(
            title = stringResource(R.string.toolbox_layout_title),
            currentValue = stringResource(if (preferences.value?.viewMode == ToolboxViewMode.CAPSULES) R.string.toolbox_layout_capsules else R.string.toolbox_layout_list),
            options = ToolboxViewMode.entries.map { mode ->
                KiyoriSettingsSelectionOption(
                    label = stringResource(if (mode == ToolboxViewMode.CAPSULES) R.string.toolbox_layout_capsules else R.string.toolbox_layout_list),
                    selected = preferences.value?.viewMode == mode,
                    onSelect = { scope.launch { preferences.save { setViewMode(mode) } } },
                )
            },
        ), onDismiss = { choosingLayout = false }, onSelect = { it.onSelect() },
    )
    if (clearColors) KiyoriAlertDialog(
        onDismissRequest = { if (!preferences.saving) clearColors = false },
        title = { Text("清除所有自定义颜色？") },
        text = { androidx.compose.foundation.layout.Column {
            Text("所有工具恢复默认功能配色，常用、分组和顺序保持不变。")
            preferences.error?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(enabled = !preferences.saving, onClick = { scope.launch {
            if (preferences.save { clearToolColors() }) clearColors = false
        } }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("清除颜色") } },
        dismissButton = { TextButton(enabled = !preferences.saving, onClick = { clearColors = false }) { Text("取消") } },
    )
}

/** 页面和设置搜索共用目录，导航仍复用原 SpeechServicesSettingsScreen 与设置会话。 */
internal data class KiyoriToolboxSpeechSetting(
    val titleRes: Int,
    val descriptionRes: Int,
    val detail: KiyoriSettingsDetail,
    val keywords: String,
)

internal val kiyoriToolboxSpeechSettings = listOf(
    KiyoriToolboxSpeechSetting(R.string.kiyori_ai_settings_tts, R.string.kiyori_ai_settings_tts_desc,
        KiyoriSettingsDetail.TEXT_TO_SPEECH_SETTINGS, "TTS 朗读 语音合成"),
    KiyoriToolboxSpeechSetting(R.string.kiyori_ai_settings_stt, R.string.kiyori_ai_settings_stt_desc,
        KiyoriSettingsDetail.SPEECH_TO_TEXT_SETTINGS, "STT ASR 语音识别"),
)
