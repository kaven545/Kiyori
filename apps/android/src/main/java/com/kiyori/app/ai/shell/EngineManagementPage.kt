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
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.kiyori.capability.engines.RuntimeStatusProjection
import com.kiyori.capability.engines.RuntimeStatusTone
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified Agent Runtimes directory backed by the SINGLE [RuntimeStatusProjection] state source:
 * - Group 1 ("新对话默认"): Kiyori (built-in default)
 * - Group 2 ("其他运行时"): Codex, DeepSeek Harness, and Antigravity (preview-only slot)
 *
 * Guarantees 100% consistent readiness & tone across directory list, detail pages, and chat drawer.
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
    val deepSeekOverview by directory.deepSeek.collectAsStateWithLifecycle()
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()

    var dshProbe by remember { mutableStateOf<DshSessionCapabilityProbe?>(null) }
    var dshChecking by remember { mutableStateOf(false) }
    var showAntigravityInfo by remember { mutableStateOf(false) }

    LaunchedEffect(deepSeekOverview.hostAvailable, deepSeekOverview.activeRegistration?.grantEpoch) {
        if (!deepSeekOverview.hostAvailable) {
            dshProbe = null
            dshChecking = false
        } else {
            dshChecking = true
            dshProbe = withContext(Dispatchers.IO) {
                runCatching { directory.deepSeekBridge.probeSessionCapability() }.getOrNull()
            }
            dshChecking = false
        }
    }

    val kiyoriInstance = remember { RuntimeStatusProjection.projectKiyori(configCount = 0) }
    val codexInstance = RuntimeStatusProjection.projectCodex(
        checking = inspection.checking,
        probe = inspection.result,
        hasOfficialLogin = managedCodex.isConnected && managedCodex.active != null,
        hasLegacyPlanOnly = !managedCodex.isConnected && chatGptOverview.registrations.any { it.hasInferenceGrant },
        activeWorkspaceLabel = managedCodex.active?.workspaceName ?: managedCodex.active?.displayLabel,
    )
    val dshInstance = RuntimeStatusProjection.projectDsh(
        checking = dshChecking,
        hostAvailable = deepSeekOverview.hostAvailable,
        accountSignedIn = deepSeekOverview.activeRegistration?.hasInferenceGrant == true,
        probe = dshProbe,
    )
    val antigravityInstance = remember { RuntimeStatusProjection.projectAntigravityPreview() }

    if (showAntigravityInfo) {
        com.kiyori.ui.components.KiyoriAlertDialog(
            onDismissRequest = { showAntigravityInfo = false },
            title = { Text("Antigravity 运行时（预览预留）") },
            text = {
                Text(
                    "Antigravity 将以独立运行时 APK + 官方 agy CLI + 标准 ACP 协议接入，复用 Kiyori 统一工作区、产物传输与宿主能力授权。\n\n当前版本已预留协议边界、会话仲裁与工作区契约，待独立运行时组件真机验收完成后正式开放。",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showAntigravityInfo = false }) {
                    Text("知道了")
                }
            },
        )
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
                title = kiyoriInstance.displayName,
                status = kiyoriInstance.statusSummary,
                icon = Icons.Outlined.AutoAwesome,
                tone = kiyoriInstance.tone.toSemanticTone(),
                onClick = onOpenKiyoriRuntime,
            )
        }

        item(key = "group_other_runtimes") {
            DirectorySectionHeader("独立运行时")
            val otherRuntimes = remember(assembly) {
                assembly.registry.visibleDescriptors().map { it.id }.filter { it != EngineId.KIYORI }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                otherRuntimes.forEach { engineId ->
                    when (engineId) {
                        EngineId.CODEX -> RuntimeDirectoryRow(
                            title = codexInstance.displayName,
                            status = codexInstance.statusSummary,
                            icon = Icons.Outlined.Terminal,
                            tone = codexInstance.tone.toSemanticTone(),
                            onClick = onOpenCodexSettings,
                        )
                        EngineId.DEEPSEEK_HARNESS -> RuntimeDirectoryRow(
                            title = dshInstance.displayName,
                            status = dshInstance.statusSummary,
                            icon = Icons.Outlined.Hub,
                            tone = dshInstance.tone.toSemanticTone(),
                            onClick = onOpenDshRuntime,
                        )
                        else -> Unit
                    }
                }
                RuntimeDirectoryRow(
                    title = antigravityInstance.displayName,
                    status = antigravityInstance.statusSummary,
                    icon = Icons.Outlined.RocketLaunch,
                    tone = KiyoriSemanticTone.PURPLE,
                    onClick = { showAntigravityInfo = true },
                )
            }
        }

        item(key = "directory_note") {
            Text(
                text = "新建对话默认使用 Kiyori 自有 API 与本地模型；可在对话输入框左下角的模型胶囊中按需切换 Codex 或其他已就绪运行时。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}

private fun RuntimeStatusTone.toSemanticTone(): KiyoriSemanticTone = when (this) {
    RuntimeStatusTone.SUCCESS -> KiyoriSemanticTone.GREEN
    RuntimeStatusTone.WARNING -> KiyoriSemanticTone.ORANGE
    RuntimeStatusTone.ERROR -> KiyoriSemanticTone.ORANGE
    RuntimeStatusTone.INFO -> KiyoriSemanticTone.BLUE
    RuntimeStatusTone.NEUTRAL -> KiyoriSemanticTone.CYAN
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
