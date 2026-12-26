package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.ui.components.settings.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.engines.RuntimeLifecycleState
import com.kiyori.capability.engines.RuntimeStatusProjection
import com.kiyori.capability.engines.RuntimeStatusTone
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsInfoRow
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import com.kiyori.ui.components.settings.KiyoriSettingsRowDivider
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import com.kiyori.ui.components.settings.KiyoriSettingsStatusBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Detail page for DeepSeek Harness runtime backed by [RuntimeStatusProjection.projectDsh]
 * (single source of truth shared with EngineManagementPage and EngineModelPanel).
 * Never displays green "Ready" unless both `sessionProtocolSupported` and `sessionTransportVerified` hold.
 */
@Composable
internal fun DshRuntimePage(
    onOpenDeepSeekAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val deepSeekOverview by directory.deepSeek.collectAsStateWithLifecycle()

    var checkTick by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<DshSessionCapabilityProbe?>(null) }

    LaunchedEffect(deepSeekOverview.hostAvailable, deepSeekOverview.activeRegistration?.grantEpoch, checkTick) {
        checking = true
        probe = withContext(Dispatchers.IO) {
            runCatching { directory.deepSeekBridge.probeSessionCapability() }.getOrNull()
        }
        checking = false
    }

    val status = RuntimeStatusProjection.projectDsh(
        checking = checking,
        hostAvailable = deepSeekOverview.hostAvailable,
        accountSignedIn = deepSeekOverview.activeRegistration?.hasInferenceGrant == true,
        probe = probe,
    )

    val iconTone = when (status.tone) {
        RuntimeStatusTone.SUCCESS -> KiyoriSemanticTone.GREEN
        RuntimeStatusTone.WARNING -> KiyoriSemanticTone.ORANGE
        RuntimeStatusTone.ERROR -> KiyoriSemanticTone.RED
        else -> KiyoriSemanticTone.CYAN
    }
    val currentProbe = probe
    val protocolText = when {
        currentProbe == null || !currentProbe.hostPaired -> "未检测"
        currentProbe.sessionProtocolSupported && currentProbe.sessionTransportVerified -> "已验证（原生 Gateway）"
        currentProbe.sessionProtocolSupported -> "已响应 · 待验证流式传输（实验）"
        else -> "未验证或不支持"
    }
    val modelsText =
        if (currentProbe?.availableModels.isNullOrEmpty()) "暂无"
        else currentProbe.availableModels.joinToString("、")

    KiyoriCollapsingSettingsPage(
        title = "DeepSeek Harness",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "dsh_status") {
            KiyoriSettingsStatusBanner(
                title = "DeepSeek Harness（实验）",
                subtitle = status.detailReason,
                statusText = status.statusSummary,
                tone = iconTone,
                icon = Icons.Outlined.Hub,
                loading = checking,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        item(key = "dsh_connection") {
            KiyoriSettingsSection(
                title = "账号与连接",
                footer = "DeepSeek 账号凭据由本机 DSH Host 隔离保管，不写入 Kiyori API Key 配置。",
            ) {
                KiyoriSettingsInfoRow(
                    label = "智能体形态",
                    value = "外部本机服务（实验）",
                )
                KiyoriSettingsRowDivider()
                KiyoriSettingsInfoRow(
                    label = "本机连接",
                    value = if (currentProbe?.hostPaired == true) "已连接（127.0.0.1 受控会话）" else "未连接",
                    mono = currentProbe?.hostPaired == true,
                )
                KiyoriSettingsRowDivider()
                KiyoriSettingsInfoRow(
                    label = "DeepSeek 账号",
                    value = deepSeekOverview.activeRegistration?.maskedIdentity ?: "未登录",
                )
                KiyoriSettingsRowDivider()
                KiyoriSettingsNavRow(
                    title =
                        if (status.lifecycleState == RuntimeLifecycleState.NOT_INSTALLED) "连接本机主机"
                        else "管理连接与账号",
                    icon = Icons.Outlined.ManageAccounts,
                    tinted = false,
                    onClick = onOpenDeepSeekAccount,
                )
            }
        }

        item(key = "dsh_capabilities") {
            KiyoriSettingsSection(
                title = "会话与诊断",
            ) {
                KiyoriSettingsInfoRow(
                    label = "会话协议",
                    value = protocolText,
                )
                KiyoriSettingsRowDivider()
                KiyoriSettingsInfoRow(
                    label = "模型目录",
                    value = modelsText,
                )
                KiyoriSettingsRowDivider()
                KiyoriSettingsNavRow(
                    title = if (checking) "正在复检状态…" else "复检状态",
                    icon = Icons.Outlined.Refresh,
                    tinted = false,
                    enabled = !checking,
                    chevron = false,
                    onClick = { checkTick++ },
                )
            }
        }

        item(key = "dsh_spacer") {
            Spacer(Modifier.height(12.dp))
        }
    }
}
