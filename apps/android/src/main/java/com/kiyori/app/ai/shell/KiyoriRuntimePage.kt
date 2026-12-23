package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage

/**
 * Detail page for the built-in Kiyori agent runtime.
 * Owns Kiyori's native API & Local models, functional assignments, tool permissions,
 * and shows a conditional legacy authorization link only when historical grants exist.
 */
@Composable
internal fun KiyoriRuntimePage(
    onOpenModelConfig: () -> Unit,
    onOpenFunctionalConfig: () -> Unit,
    onOpenToolPermissions: () -> Unit,
    onOpenChatGptAccount: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()
    val hasPlan = chatGptOverview.registrations.any { it.hasInferenceGrant }

    KiyoriCollapsingSettingsPage(
        title = "Kiyori",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "kiyori_overview") {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = Icons.Outlined.AutoAwesome,
                            tone = KiyoriSemanticTone.BLUE,
                            contentDescription = null,
                            containerSize = 40.dp,
                            iconSize = 22.dp,
                            toneIsAuthoritative = true,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Kiyori 内置运行时", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("新对话默认 · 始终可用", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                    }
                    Text(
                        text = "由 Kiyori 直接驱动自有 API 与本地模型，完整支持角色卡、长期记忆、Android 宿主工具、Ubuntu 终端、MCP、Skills 与工作区。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryText,
                    )
                }
            }
        }

        item(key = "kiyori_links") {
            KiyoriSettingsGroupSection(
                title = "模型与能力配置",
                description = "",
            ) {
                KiyoriSettingsRow(
                    title = "模型与服务商",
                    description = "管理自有 API 密钥、自定义端点与本地 MNN / llama.cpp 模型",
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.Settings,
                    iconTone = KiyoriSemanticTone.BLUE,
                    onClick = onOpenModelConfig,
                )
                KiyoriSettingsDivider()
                KiyoriSettingsRow(
                    title = "功能模型分配",
                    description = "设置对话、总结、记忆、多模态等场景模型",
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.Tune,
                    iconTone = KiyoriSemanticTone.CYAN,
                    onClick = onOpenFunctionalConfig,
                )
                KiyoriSettingsDivider()
                KiyoriSettingsRow(
                    title = "工具权限管理",
                    description = "控制默认询问策略与单项工具放行/禁止",
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.Security,
                    iconTone = KiyoriSemanticTone.ORANGE,
                    onClick = onOpenToolPermissions,
                )
            }
        }
        if (hasPlan) item(key = "kiyori_plan_direct") {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("历史对话授权", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("旧套餐仅用于继续原有对话。新的 Codex 对话需在「我的账号」中单独授权。",
                        style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    OutlinedButton(
                        onClick = onOpenChatGptAccount,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("管理历史授权")
                    }
                }
            }
        }
    }
}
