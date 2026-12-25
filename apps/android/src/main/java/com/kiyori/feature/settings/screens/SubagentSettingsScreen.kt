package com.kiyori.feature.settings.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.chat.components.SubagentSettingsContent
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage

/**
 * 子智能体独立设置页（与对话内 SubagentSettingsDrawer 共用唯一 SubagentSettingsContent 与单一滚动容器）。
 */
@Composable
fun SubagentSettingsScreen(
    onBackPressed: () -> Unit,
    initialAnchor: KiyoriSettingsAnchor? = null,
) {
    val colors = LocalKiyoriSettingsColors.current
    KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
        KiyoriSettingsWorkspacePage(
            title = stringResource(R.string.agent_row_subagent),
            onBack = onBackPressed,
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            ) {
                Text(
                    text = "这里设置默认规则。正在执行的成员仍受上级和全局权限限制。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                )
                SubagentSettingsContent(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
                    initialAnchor = initialAnchor,
                )
            }
        }
    }
}
