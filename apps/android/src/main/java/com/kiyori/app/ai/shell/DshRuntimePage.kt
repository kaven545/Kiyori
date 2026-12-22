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
 * Detail page for DeepSeek Harness (local DSH Host) runtime.
 * Shows honest host pairing, account, session protocol, model catalog, and manual check action.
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

    KiyoriCollapsingSettingsPage(
        title = "DeepSeek Harness",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "dsh_status") {
            val currentProbe = probe
            val statusSummary = when {
                checking -> "正在检查本机 DSH Host…"
                currentProbe == null || !currentProbe.hostPaired -> "未配对本机 DSH Host"
                !currentProbe.accountSignedIn -> "主机已配对 · DeepSeek 账号未登录"
                !currentProbe.sessionProtocolSupported -> "已登录 · 当前主机不支持会话协议"
                currentProbe.availableModels.isEmpty() -> "已连接 · 未获取到可用模型"
                else -> "就绪 · ${currentProbe.availableModels.size} 个模型可用"
            }
            val ready = currentProbe?.hostPaired == true &&
                currentProbe.accountSignedIn &&
                currentProbe.sessionProtocolSupported &&
                currentProbe.availableModels.isNotEmpty()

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
                            tone = if (ready) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.CYAN,
                            contentDescription = null,
                            containerSize = 40.dp,
                            iconSize = 22.dp,
                            toneIsAuthoritative = true,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("本机 DSH Host", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(statusSummary, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                    }

                    if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())

                    DshFactRow("主机连接", if (currentProbe?.hostPaired == true) "已配对（127.0.0.1 受控会话）" else "未配对")
                    DshFactRow("登录账号", deepSeekOverview.activeRegistration?.maskedIdentity ?: "未登录")
                    DshFactRow(
                        "会话协议",
                        when {
                            currentProbe == null || !currentProbe.hostPaired -> "未检测"
                            currentProbe.sessionProtocolSupported -> "已支持"
                            else -> "不支持或当前连接无法验证"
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
                            Text("检查主机")
                        }
                        Button(
                            onClick = onOpenDeepSeekAccount,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(if (currentProbe?.hostPaired == true) "管理账号与配对" else "前往配对")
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
