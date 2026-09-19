package com.ai.assistance.operit.ui.main.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.features.toolbox.ToolboxFavoritesEditor
import com.ai.assistance.operit.ui.features.toolbox.ToolboxGroupManager
import com.ai.assistance.operit.ui.features.toolbox.ToolboxPreferenceNotice
import com.ai.assistance.operit.ui.features.toolbox.rememberToolboxCatalog
import com.ai.assistance.operit.ui.features.toolbox.rememberToolboxPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import kotlinx.coroutines.launch

@Composable
internal fun KiyoriToolboxSettingsPage(onBack: () -> Unit, onOpenDocumentSettings: () -> Unit, modifier: Modifier = Modifier) {
    val preferences = rememberToolboxPreferences()
    val tools = rememberToolboxCatalog()
    var editing by rememberSaveable { mutableStateOf(false) }
    var clearColors by rememberSaveable { mutableStateOf(false) }
    var groups by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)
    KiyoriCollapsingSettingsPage(title = "工具箱设置", onBack = onBack, modifier = modifier) {
        item { ToolboxPreferenceNotice(preferences) }
        item {
            KiyoriSettingsGroupSection("页面布局", "") {
                KiyoriSettingsRow(title = "常用工具", description = "添加、移除与调整顺序",
                    kind = KiyoriSettingsRowKind.NAVIGATION, icon = Icons.Outlined.StarOutline,
                    iconTone = KiyoriSemanticTone.ORANGE, onClick = { editing = true })
                KiyoriSettingsRow(title = "清除自定义颜色", description = "恢复中性灰；也可长按单个工具设置颜色",
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    enabled = preferences.value?.colors?.isNotEmpty() == true && !preferences.saving,
                    onClick = { clearColors = true })
                KiyoriSettingsRow(title = "管理分组", description = "新建、重命名、排序与批量移动工具",
                    kind = KiyoriSettingsRowKind.NAVIGATION, enabled = preferences.value != null && !preferences.saving,
                    onClick = { groups = true })
            }
        }
        item {
            KiyoriSettingsGroupSection("工具偏好", "") {
                KiyoriSettingsRow(title = "文档工作台", description = "阅读显示、文本编辑与记录管理",
                    kind = KiyoriSettingsRowKind.NAVIGATION, icon = Icons.Outlined.Description,
                    iconTone = KiyoriSemanticTone.BLUE, onClick = onOpenDocumentSettings)
            }
        }
        item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
    }
    if (editing) ToolboxFavoritesEditor(tools, preferences, onDismiss = { editing = false })
    if (groups) ToolboxGroupManager(tools, preferences, onDismiss = { groups = false })
    if (clearColors) AlertDialog(
        onDismissRequest = { if (!preferences.saving) clearColors = false },
        title = { Text("清除所有自定义颜色？") },
        text = { androidx.compose.foundation.layout.Column {
            Text("所有工具恢复默认功能配色，常用、分组和顺序保持不变。")
            preferences.error?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(enabled = !preferences.saving, onClick = { scope.launch {
            if (preferences.save { clearToolColors() }) clearColors = false
        } }) { Text("清除颜色") } },
        dismissButton = { TextButton(enabled = !preferences.saving, onClick = { clearColors = false }) { Text("取消") } },
    )
}
