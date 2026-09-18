package com.ai.assistance.operit.ui.main.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors

/** 内置工具入口只发布打开动作，文档及办公会话继续由原 Workspace 持有。 */
@Composable
internal fun KiyoriMiniAppsPage(
    onOpenDocumentWorkbench: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriCollapsingSettingsPage(
        title = "小程序",
        onBack = {},
        navigationIconVisible = false,
        collapseOnScroll = false,
        modifier = modifier,
        headerAction = {
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Outlined.Settings, "小程序设置", tint = LocalKiyoriSettingsColors.current.primaryText)
            }
        },
    ) {
        item(key = "document_workbench") {
            val colors = LocalKiyoriSettingsColors.current
            Card(
                onClick = onOpenDocumentWorkbench,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                shape = KiyoriUiShapes.card,
                colors = CardDefaults.cardColors(containerColor = colors.cardBackground),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, KiyoriUiShapes.control),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.Description, null, Modifier.size(25.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        // 标记单独成行，避免大字号时挤压应用名称或截断用途说明。
                        Text("文档工作台", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, color = colors.primaryText)
                        Text("办公预览、文本编辑与阅读", style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText)
                        Text("内置", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                    }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null,
                        Modifier.size(20.dp), tint = colors.mutedIcon)
                }
            }
        }
        item { Spacer(Modifier.navigationBarsPadding().height(88.dp)) }
    }
}

@Composable
internal fun KiyoriMiniAppSettingsPage(
    onBack: () -> Unit,
    onOpenDocumentSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    KiyoriCollapsingSettingsPage(title = "小程序设置", onBack = onBack, modifier = modifier) {
        item {
            KiyoriSettingsGroupSection("内置小程序", "调整各小程序的使用偏好") {
                KiyoriSettingsRow(
                    title = "文档工作台",
                    description = "阅读显示、文本编辑与记录管理",
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.Description,
                    iconTone = KiyoriSemanticTone.BLUE,
                    onClick = onOpenDocumentSettings,
                )
            }
        }
        item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
    }
}
