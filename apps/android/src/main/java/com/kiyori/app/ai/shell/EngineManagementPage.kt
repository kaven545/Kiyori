package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.ui.components.settings.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.RuntimeStatusProjection
import com.kiyori.capability.engines.RuntimeStatusTone
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriFeedbackContour
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveKiyoriGroupedRowContour
import com.kiyori.integration.ai.accounts.AntigravityAccountOwner
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.engines.KiyoriEngineBrandIcon

/**
 * 智能体管理目录页（对齐定稿 §4.1）：
 * - 使用单一列表 + 内置 / 外部两分组 + 底部说明；
 * - 真实读取 ModelConfigManager 配置数投影 Kiyori 状态，绝不传固定 configCount = 0；
 * - 打开目录不自动触发 DSH 本机 probe，仅在进入 DeepSeek Harness 详情时主动检查。
 */
@Composable
internal fun EngineManagementPage(
    onOpenAccounts: () -> Unit,
    onOpenToolPermissions: () -> Unit,
    onOpenKiyoriRuntime: () -> Unit = onOpenToolPermissions,
    onOpenCodexSettings: () -> Unit = {},
    onOpenAntigravity: () -> Unit = {},
    onOpenDshRuntime: () -> Unit = onOpenAccounts,
    @Suppress("UNUSED_PARAMETER") onOpenDeepSeekAccount: () -> Unit = onOpenAccounts,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current

    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }

    val modelConfigIds by modelConfigManager.configListFlow
        .collectAsStateWithLifecycle<List<String>?>(initialValue = null)
    val inspection by assembly.componentDiagnostics.inspection.collectAsStateWithLifecycle()
    val managedCodex by assembly.managedCodexOwner.overview.collectAsStateWithLifecycle()
    val deepSeekOverview by directory.deepSeek.collectAsStateWithLifecycle()
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()

    val kiyoriStatusText = modelConfigIds?.let { ids ->
        val count = ids.distinct().size
        if (count > 0) "已配置" else "未配置"
    }
    val kiyoriTone = modelConfigIds?.let { ids ->
        if (ids.distinct().isEmpty()) KiyoriSemanticTone.ORANGE else null
    }

    val codexInstance = RuntimeStatusProjection.projectCodex(
        checking = inspection.checking,
        probe = inspection.result,
        hasOfficialLogin = managedCodex.isConnected && managedCodex.active != null,
        hasLegacyPlanOnly = !managedCodex.isConnected && chatGptOverview.registrations.any { it.hasInferenceGrant },
        activeWorkspaceLabel = managedCodex.active?.workspaceName ?: managedCodex.active?.displayLabel,
    )
    val dshInstance = RuntimeStatusProjection.projectDsh(
        checking = false,
        hostAvailable = deepSeekOverview.hostAvailable,
        accountSignedIn = deepSeekOverview.activeRegistration?.hasInferenceGrant == true,
        probe = null,
    )
    val antigravityOwner = remember(context) { AntigravityAccountOwner.get(context) }
    val antigravity by antigravityOwner.overview.collectAsStateWithLifecycle()
    val antigravityInstall by produceState<com.kiyori.integration.ai.accounts.AntigravityInstallation?>(
        initialValue = null,
        key1 = antigravityOwner,
        key2 = antigravity.checkedAtMillis,
        key3 = antigravity.sessionServiceSupported,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            antigravityOwner.connector.inspectInstallation()
        }
    }
    val antigravityInstance = RuntimeStatusProjection.projectAntigravity(
        checking = antigravity.report.busy || antigravityInstall == null,
        componentIssue = antigravityInstall?.issue ?: antigravity.failure,
        sessionServiceSupported = (antigravityInstall?.supportsSession == true) || antigravity.sessionServiceSupported,
        signedIn = antigravity.connected,
        catalogLoading = antigravity.catalogLoading,
        modelCount = antigravity.catalog?.models?.size ?: 0,
        catalogError = antigravity.catalogError,
        cliVersion = antigravity.cliVersion,
    )

    val externalOrder = remember(assembly) {
        val visible = assembly.registry.visibleDescriptors()
            .map { it.id }
            .filter { it != EngineId.KIYORI }
            .distinct()
        if (EngineId.ANTIGRAVITY in visible) visible else visible + EngineId.ANTIGRAVITY
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.agent_row_agents),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "agents_builtin") {
            KiyoriHubSettingsSection(
                title = stringResource(R.string.agents_group_builtin),
            ) {
                KiyoriHubSettingsRow(
                    title = "Kiyori",
                    subtitle = stringResource(R.string.agents_kiyori_subtitle),
                    leadingContent = {
                        KiyoriEngineBrandIcon(engineId = EngineId.KIYORI, size = 32.dp)
                    },
                    contour = KiyoriFeedbackContour.GROUP_SINGLE,
                    value = kiyoriStatusText,
                    valueTone = kiyoriTone,
                    onClick = onOpenKiyoriRuntime,
                )
            }
        }

        item(key = "agents_external") {
            KiyoriHubSettingsSection(
                title = stringResource(R.string.agents_group_external),
                footer = stringResource(R.string.agents_footer_note),
            ) {
                externalOrder.forEachIndexed { index, engineId ->
                    val rowContour = resolveKiyoriGroupedRowContour(index, externalOrder.size)
                    when (engineId) {
                        EngineId.CODEX -> {
                            KiyoriHubSettingsRow(
                                title = codexInstance.displayName,
                                leadingContent = {
                                    KiyoriEngineBrandIcon(engineId = EngineId.CODEX, size = 32.dp)
                                },
                                contour = rowContour,
                                value = codexInstance.statusSummary,
                                valueTone = codexInstance.tone.toHubValueTone(),
                                onClick = onOpenCodexSettings,
                            )
                        }
                        EngineId.ANTIGRAVITY -> {
                            KiyoriHubSettingsRow(
                                title = antigravityInstance.displayName,
                                leadingContent = {
                                    KiyoriEngineBrandIcon(engineId = EngineId.ANTIGRAVITY, size = 32.dp)
                                },
                                contour = rowContour,
                                value = antigravityInstance.statusSummary,
                                valueTone = antigravityInstance.tone.toHubValueTone(),
                                onClick = onOpenAntigravity,
                            )
                        }
                        EngineId.DEEPSEEK_HARNESS -> {
                            val dshSummary = if (deepSeekOverview.hostAvailable) {
                                dshInstance.statusSummary
                            } else {
                                "实验"
                            }
                            KiyoriHubSettingsRow(
                                title = dshInstance.displayName,
                                leadingContent = {
                                    KiyoriEngineBrandIcon(engineId = EngineId.DEEPSEEK_HARNESS, size = 32.dp)
                                },
                                contour = rowContour,
                                value = dshSummary,
                                valueTone = dshInstance.tone.toHubValueTone(),
                                onClick = onOpenDshRuntime,
                            )
                        }
                        else -> Unit
                    }
                    if (index != externalOrder.lastIndex) {
                        KiyoriHubRowDivider(hasLeadingIcon = true)
                    }
                }
            }
        }

        item(key = "agents_spacer") {
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun RuntimeStatusTone.toHubValueTone(): KiyoriSemanticTone? = when (this) {
    RuntimeStatusTone.WARNING -> KiyoriSemanticTone.ORANGE
    RuntimeStatusTone.ERROR -> KiyoriSemanticTone.RED
    else -> null
}
