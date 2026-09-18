package com.ai.assistance.operit.ui.main.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.features.toolbox.ToolboxFavoritesEditor
import com.ai.assistance.operit.ui.features.toolbox.ToolboxPreferenceNotice
import com.ai.assistance.operit.ui.features.toolbox.rememberToolboxCatalog
import com.ai.assistance.operit.ui.features.toolbox.rememberToolboxPreferences
import com.kiyori.design.theme.KiyoriSemanticTone

@Composable
internal fun KiyoriToolboxSettingsPage(onBack: () -> Unit, onOpenDocumentSettings: () -> Unit, modifier: Modifier = Modifier) {
    val preferences = rememberToolboxPreferences()
    val tools = rememberToolboxCatalog()
    var editing by rememberSaveable { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    KiyoriCollapsingSettingsPage(title = "工具箱设置", onBack = onBack, modifier = modifier) {
        item { ToolboxPreferenceNotice(preferences) }
        item {
            KiyoriSettingsGroupSection("页面布局", "") {
                KiyoriSettingsRow(title = "常用工具", description = "添加、移除与调整顺序",
                    kind = KiyoriSettingsRowKind.NAVIGATION, icon = Icons.Outlined.StarOutline,
                    iconTone = KiyoriSemanticTone.ORANGE, onClick = { editing = true })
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
}
