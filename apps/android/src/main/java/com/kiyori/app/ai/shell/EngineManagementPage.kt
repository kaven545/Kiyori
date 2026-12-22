package com.kiyori.app.ai.shell

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import com.kiyori.platform.engines.CompanionRuntimeProbeResult
import com.kiyori.platform.engines.LocalEngineLinkStore
import com.kiyori.platform.engines.RuntimeConnector
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EngineManagementPage(
    onOpenAccounts: () -> Unit,
    onOpenToolPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalKiyoriSettingsColors.current

    val linkStore = remember(context) { LocalEngineLinkStore(context) }
    val connector = remember(context) { RuntimeConnector(context) }
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()

    var defaultPref by remember { mutableStateOf(linkStore.readDefaultPreference()) }
    var codexProbe by remember { mutableStateOf(connector.inspectInstalledStatic()) }
    var probing by remember { mutableStateOf(false) }

    val defaultEngineLabel = if (defaultPref.engineId == EngineId.CODEX.value) {
        stringResource(R.string.kiyori_engines_codex_name)
    } else {
        stringResource(R.string.kiyori_engines_kiyori_name)
    }
    val defaultFundingLabel = if (defaultPref.fundingKind == "chatgpt_plan") {
        stringResource(R.string.kiyori_engines_funding_chatgpt_plan)
    } else {
        stringResource(R.string.kiyori_engines_funding_existing_api)
    }
    val defaultFilesLabel = if (defaultPref.engineId == EngineId.CODEX.value) {
        stringResource(R.string.kiyori_engines_files_scoped)
    } else {
        stringResource(R.string.kiyori_engines_files_none)
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_engines_title),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "engine_default_summary") {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.kiyori_engines_default_card_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                    )
                    Text(
                        text = stringResource(R.string.kiyori_engines_default_card_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    Text(
                        text = stringResource(R.string.kiyori_engines_question_who, defaultEngineLabel),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primaryText,
                    )
                    Text(
                        text = stringResource(R.string.kiyori_engines_question_funding, defaultFundingLabel),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primaryText,
                    )
                    Text(
                        text = stringResource(R.string.kiyori_engines_question_files, defaultFilesLabel),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primaryText,
                    )
                }
            }
        }

        item(key = "engine_kiyori_card") {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = Icons.Outlined.AutoAwesome,
                            tone = KiyoriSemanticTone.BLUE,
                            contentDescription = null,
                            containerSize = 44.dp,
                            iconSize = 24.dp,
                            toneIsAuthoritative = true,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.kiyori_engines_kiyori_name),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            AccountStatusPill(
                                text = stringResource(R.string.kiyori_engines_builtin_badge),
                                style = AccountBadgeStyle.SUCCESS,
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.kiyori_engines_kiyori_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (defaultPref.engineId != EngineId.KIYORI.value) {
                            FilledTonalButton(
                                onClick = {
                                    val updated = defaultPref.copy(
                                        engineId = EngineId.KIYORI.value,
                                        fundingKind = "existing_config",
                                    )
                                    linkStore.saveDefaultPreference(updated)
                                    defaultPref = updated
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.kiyori_engines_action_set_default))
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenToolPermissions,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.kiyori_engines_action_open_permissions),
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        item(key = "engine_codex_card") {
            val effectiveState = when {
                probing -> RuntimeInstallState.VERIFYING
                codexProbe.state == RuntimeInstallState.READY &&
                    chatGptOverview.activeRegistration?.hasInferenceGrant != true -> RuntimeInstallState.AUTH_REQUIRED
                else -> codexProbe.state
            }
            val (stateText, stateStyle) = resolveCodexStatePill(effectiveState)

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = Icons.Outlined.Terminal,
                            tone = KiyoriSemanticTone.GREEN,
                            contentDescription = null,
                            containerSize = 44.dp,
                            iconSize = 24.dp,
                            toneIsAuthoritative = true,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.kiyori_engines_codex_name),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            AccountStatusPill(text = stateText, style = stateStyle)
                        }
                    }
                    Text(
                        text = stringResource(R.string.kiyori_engines_codex_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    CodexDiagnosticMetadata(probe = codexProbe)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    probing = true
                                    codexProbe = connector.probeLive()
                                    probing = false
                                }
                            },
                            enabled = !probing,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.kiyori_engines_action_diagnose),
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                        if (effectiveState == RuntimeInstallState.READY) {
                            FilledTonalButton(
                                onClick = {
                                    val updated = defaultPref.copy(
                                        engineId = EngineId.CODEX.value,
                                        fundingKind = "chatgpt_plan",
                                        registrationId = chatGptOverview.activeRegistration?.connectionId?.value,
                                    )
                                    linkStore.saveDefaultPreference(updated)
                                    defaultPref = updated
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.kiyori_engines_action_set_default))
                            }
                        }
                        if (effectiveState == RuntimeInstallState.AUTH_REQUIRED) {
                            FilledTonalButton(
                                onClick = onOpenAccounts,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.kiyori_engines_action_open_accounts))
                            }
                        }
                    }
                    // Three independent lifecycle controls: Stop / Clear workspace snapshots / Uninstall companion.
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { connector.unbindActive() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.StopCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.kiyori_engines_action_stop), modifier = Modifier.padding(start = 6.dp))
                        }
                        OutlinedButton(
                            onClick = { linkStore.rotateRestoreGeneration() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.kiyori_engines_action_clear_snapshots), modifier = Modifier.padding(start = 6.dp))
                        }
                        if (codexProbe.state != RuntimeInstallState.NOT_INSTALLED) {
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(
                                        Intent.ACTION_DELETE,
                                        Uri.parse("package:${codexProbe.packageName}"),
                                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                    runCatching { context.startActivity(intent) }
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.kiyori_engines_action_uninstall), modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodexDiagnosticMetadata(probe: CompanionRuntimeProbeResult) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        shape = KiyoriUiShapes.small,
        color = colors.pageBackground,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.Memory, contentDescription = null, tint = colors.secondaryText, modifier = Modifier.size(15.dp))
                Text(
                    text = probe.packageName,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = colors.primaryText,
                )
            }
            probe.companionVersion?.let { ver ->
                Text(
                    text = "Companion: v$ver" + (probe.cliVersion?.let { " · CLI $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            probe.protocolDigest?.takeIf { it.isNotBlank() }?.let { digest ->
                Text(
                    text = "Schema SHA-256: ${digest.take(16)}…",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.secondaryText,
                )
            }
            probe.diagnosticCode?.let { code ->
                Text(
                    text = "Status: $code",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.secondaryText,
                )
            }
        }
    }
}

@Composable
private fun resolveCodexStatePill(state: RuntimeInstallState): Pair<String, AccountBadgeStyle> =
    when (state) {
        RuntimeInstallState.BUILTIN, RuntimeInstallState.READY ->
            stringResource(R.string.kiyori_engines_state_ready) to AccountBadgeStyle.SUCCESS
        RuntimeInstallState.NOT_INSTALLED ->
            stringResource(R.string.kiyori_engines_state_not_installed) to AccountBadgeStyle.NEUTRAL
        RuntimeInstallState.BINARY_NOT_BUNDLED ->
            stringResource(R.string.kiyori_engines_state_binary_pending) to AccountBadgeStyle.WARNING
        RuntimeInstallState.VERIFYING ->
            stringResource(R.string.kiyori_engines_state_verifying) to AccountBadgeStyle.BRAND
        RuntimeInstallState.INCOMPATIBLE_VERSION ->
            stringResource(R.string.kiyori_engines_state_incompatible) to AccountBadgeStyle.ERROR
        RuntimeInstallState.AUTH_REQUIRED ->
            stringResource(R.string.kiyori_engines_state_auth_required) to AccountBadgeStyle.WARNING
        RuntimeInstallState.PAUSED ->
            stringResource(R.string.kiyori_engines_state_paused) to AccountBadgeStyle.NEUTRAL
        RuntimeInstallState.FAULTED ->
            stringResource(R.string.kiyori_engines_state_faulted) to AccountBadgeStyle.ERROR
    }
