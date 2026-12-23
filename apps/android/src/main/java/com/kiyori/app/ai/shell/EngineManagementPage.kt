package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage

/**
 * Clean Agent Runtimes directory:
 * - Group 1 ("新对话默认"): Kiyori (built-in default, opens KiyoriRuntimePage)
 * - Group 2 ("其他运行时"): Driven from TrustedEngineRegistry (Codex, DeepSeek Harness, etc.)
 *
 * Strictly a navigation directory: each row shows icon + name + single short status + chevron.
 * No inline probe buttons, error dumps, or self-check actions live here.
 */
@Composable
internal fun EngineManagementPage(
    onOpenAccounts: () -> Unit,
    onOpenToolPermissions: () -> Unit,
    onOpenKiyoriRuntime: () -> Unit = onOpenToolPermissions,
    onOpenCodexSettings: () -> Unit = {},
    onOpenDshRuntime: () -> Unit = onOpenAccounts,
    @Suppress("UNUSED_PARAMETER") onOpenDeepSeekAccount: () -> Unit = onOpenAccounts,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current

    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val inspection by assembly.componentDiagnostics.inspection.collectAsStateWithLifecycle()
    val managedCodex by assembly.managedCodexOwner.overview.collectAsStateWithLifecycle()
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()
    val deepSeekOverview by directory.deepSeek.collectAsStateWithLifecycle()

    val hasChatGptPlan = chatGptOverview.registrations.any { it.hasInferenceGrant }
    val hasCodexSource = hasChatGptPlan || managedCodex.isConnected

    val codexStatus = when {
        inspection.checking -> "检查中"
        inspection.result.state == RuntimeInstallState.NOT_INSTALLED -> "未安装配套组件"
        inspection.result.issue != null -> "组件异常"
        inspection.result.state != RuntimeInstallState.READY -> "待检查组件"
        !hasCodexSource -> "待连接账号"
        else -> "就绪"
    }
    val codexTone = if (inspection.result.state == RuntimeInstallState.READY && hasCodexSource) {
        KiyoriSemanticTone.GREEN
    } else {
        KiyoriSemanticTone.ORANGE
    }

    val dshStatus = when {
        !deepSeekOverview.hostAvailable -> "未连接本机服务"
        deepSeekOverview.activeRegistration?.hasInferenceGrant != true -> "已连接 · 待登录账号"
        else -> "已连接 · 待验证会话协议（实验）"
    }
    // Chapter 04.5 & B10-02: Pairing alone NEVER projects green "Ready" without verified session protocol.
    val dshTone = if (deepSeekOverview.hostAvailable && deepSeekOverview.activeRegistration?.hasInferenceGrant == true) {
        KiyoriSemanticTone.ORANGE
    } else {
        KiyoriSemanticTone.CYAN
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_engines_title),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "group_default") {
            DirectorySectionHeader("新对话默认")
            RuntimeDirectoryRow(
                title = "Kiyori",
                status = if (hasChatGptPlan) "默认 · 支持直连 ChatGPT 套餐" else "内置 · 默认",
                icon = Icons.Outlined.AutoAwesome,
                tone = KiyoriSemanticTone.BLUE,
                onClick = onOpenKiyoriRuntime,
            )
        }

        item(key = "group_other_runtimes") {
            DirectorySectionHeader("其他运行时")
            val otherRuntimes = remember(assembly) {
                assembly.registry.visibleDescriptors().map { it.id }.filter { it != EngineId.KIYORI }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                otherRuntimes.forEach { engineId ->
                    when (engineId) {
                        EngineId.CODEX -> RuntimeDirectoryRow(
                            title = "Codex",
                            status = codexStatus,
                            icon = Icons.Outlined.Terminal,
                            tone = codexTone,
                            onClick = onOpenCodexSettings,
                        )
                        EngineId.DEEPSEEK_HARNESS -> RuntimeDirectoryRow(
                            title = "DeepSeek Harness",
                            status = dshStatus,
                            icon = Icons.Outlined.Hub,
                            tone = dshTone,
                            onClick = onOpenDshRuntime,
                        )
                        else -> Unit
                    }
                }
            }
        }

        item(key = "directory_note") {
            Text(
                text = "新建对话默认使用 Kiyori；可在对话输入框的模型与运行时面板中按需切换其他运行时。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun DirectorySectionHeader(title: String) {
    val colors = LocalKiyoriSettingsColors.current
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = colors.secondaryText,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun RuntimeDirectoryRow(
    title: String,
    status: String,
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    onClick: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .heightIn(min = 68.dp),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 40.dp,
                iconSize = 22.dp,
                toneIsAuthoritative = true,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = colors.secondaryText,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
