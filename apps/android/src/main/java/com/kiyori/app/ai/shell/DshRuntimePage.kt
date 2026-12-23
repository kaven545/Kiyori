package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.engines.RuntimeLifecycleState
import com.kiyori.capability.engines.RuntimeStatusProjection
import com.kiyori.capability.engines.RuntimeStatusTone
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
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
    val colors = LocalKiyoriSettingsColors.current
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

    KiyoriCollapsingSettingsPage(
        title = "DeepSeek Harness",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "dsh_status") {
            val currentProbe = probe
            val iconTone = when (status.tone) {
                RuntimeStatusTone.SUCCESS -> KiyoriSemanticTone.GREEN
                RuntimeStatusTone.WARNING, RuntimeStatusTone.ERROR -> KiyoriSemanticTone.ORANGE
                else -> KiyoriSemanticTone.CYAN
            }

            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = Icons.Outlined.Hub,
                            tone = iconTone,
                            contentDescription = null,
                            containerSize = 40.dp,
                            iconSize = 22.dp,
                            toneIsAuthoritative = true,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("DeepSeek Harness（实验）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(status.statusSummary, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                    }

                    if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())

                    status.detailReason?.let { reason ->
                        Text(reason, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }

                    DshFactRow("运行环境", "外部本机服务（独立 APK 规划中）")
                    DshFactRow("本机连接", if (currentProbe?.hostPaired == true) "已连接（127.0.0.1 受控会话）" else "未连接")
                    DshFactRow("DeepSeek 账号", deepSeekOverview.activeRegistration?.maskedIdentity ?: "未登录")
                    DshFactRow(
                        "会话协议",
                        when {
                            currentProbe == null || !currentProbe.hostPaired -> "未检测"
                            currentProbe.sessionProtocolSupported && currentProbe.sessionTransportVerified -> "已验证（原生 Gateway）"
                            currentProbe.sessionProtocolSupported -> "已响应 · 待验证流式传输（实验）"
                            else -> "未验证或不支持"
                        },
                    )
                    DshFactRow(
                        "模型目录",
                        if (currentProbe?.availableModels.isNullOrEmpty()) "暂无"
                        else currentProbe?.availableModels?.joinToString("、").orEmpty(),
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            enabled = !checking,
                            onClick = { checkTick++ },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text("复检状态")
                        }
                        Button(
                            onClick = onOpenDeepSeekAccount,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(
                                if (status.lifecycleState == RuntimeLifecycleState.NOT_INSTALLED) "连接本机主机"
                                else "管理连接与账号",
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DshFactRow(label: String, value: String) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
