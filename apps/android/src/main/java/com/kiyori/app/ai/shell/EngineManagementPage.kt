package com.kiyori.app.ai.shell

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
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.platform.engines.RuntimeConnector
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EngineManagementPage(
    onOpenAccounts: () -> Unit,
    onOpenToolPermissions: () -> Unit,
    onOpenCodexSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalKiyoriSettingsColors.current

    val connector = remember(context) { RuntimeConnector(context) }
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()

    var codexProbe by remember { mutableStateOf(connector.inspectInstalledStatic()) }
    var probing by remember { mutableStateOf(false) }
    var showDefaults by remember { mutableStateOf(false) }
    if (showDefaults) com.kiyori.ui.engines.CodexDefaultsDrawer { showDefaults = false }
    var selfCheckFailed by remember { mutableStateOf(false) }

    androidx.lifecycle.compose.LifecycleResumeEffect(connector) {
        val current = connector.inspectInstalledStatic()
        // Keep the observed failure while returning from a local self-test. A replacement APK
        // or changed permission must invalidate any previous live result.
        if (current.state != RuntimeInstallState.VERIFYING || current.installedAt != codexProbe.installedAt ||
            codexProbe.issue?.let { it.stage <= 2 } == true) codexProbe = current
        onPauseOrDispose { }
    }
    fun probe() {
        if (probing) return
        probing = true
        selfCheckFailed = false
        scope.launch {
            try {
                codexProbe = connector.probeLive()
            } finally {
                probing = false
            }
        }
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_engines_title),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "engine_codex_card") {
            val state = when {
                probing -> RuntimeInstallState.VERIFYING
                codexProbe.state == RuntimeInstallState.READY &&
                    chatGptOverview.activeRegistration?.hasInferenceGrant != true -> RuntimeInstallState.AUTH_REQUIRED
                else -> codexProbe.state
            }
            val (label, tone) = if (!probing && state == RuntimeInstallState.VERIFYING) {
                stringResource(R.string.engine_installed) to AccountBadgeStyle.NEUTRAL
            } else resolveCodexStatePill(state)
            val issue = codexProbe.issue.takeUnless { probing }
            val hint = issue?.explanation ?: when (state) {
                RuntimeInstallState.NOT_INSTALLED -> R.string.engine_setup
                RuntimeInstallState.AUTH_REQUIRED -> R.string.engine_account
                RuntimeInstallState.READY -> R.string.engine_ready_hint
                RuntimeInstallState.VERIFYING -> R.string.kiyori_engines_codex_desc
                else -> R.string.engine_unavailable
            }
            EngineSection(
                codex = true, status = label, tone = tone, description = stringResource(hint),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onOpenCodexSettings,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                    ) { Text("Codex 完整配置") }
                    TextButton(
                        onClick = { showDefaults = true },
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) { Text("快速默认") }
                }
                if (probing) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                if (issue != null && state != RuntimeInstallState.NOT_INSTALLED) {
                    val stage = issue.stage
                    val stageTitle = when (stage) {
                        1 -> R.string.codex_stage_package
                        2 -> R.string.codex_stage_signature
                        3 -> R.string.codex_stage_bind
                        4 -> R.string.codex_stage_hello
                        else -> R.string.codex_stage_binary
                    }
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("${stringResource(stageTitle)} · $stage / 5",
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                        Text(issue.code, style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText)
                        TextButton(onClick = {
                            context.copyPlainTextToClipboard("Kiyori Codex", codexProbe.safeReport(
                                android.os.Build.VERSION.SDK_INT, android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
                            ))
                        }) { Text(stringResource(R.string.codex_copy)) }
                    }
                }
                codexProbe.cliVersion?.takeUnless { probing }?.let { version ->
                    Text("Codex CLI $version", style = MaterialTheme.typography.labelLarge, color = colors.secondaryText)
                    if (codexProbe.state == RuntimeInstallState.READY) {
                        Text(stringResource(if ("code_mode_host" in codexProbe.supportedCapabilities)
                            R.string.ex_host_ok else R.string.ex_host_update),
                            style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }
                }
                if (state == RuntimeInstallState.AUTH_REQUIRED) {
                    Button(onClick = onOpenAccounts, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.kiyori_engines_action_open_accounts))
                    }
                } else {
                    Button(onClick = ::probe, enabled = !probing, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                        Text(stringResource(if (issue == null) R.string.kiyori_engines_action_diagnose
                            else R.string.codex_retry_connection), Modifier.padding(start = 8.dp))
                    }
                    if (issue != null && codexProbe.supportsSelfCheck) {
                        OutlinedButton(
                            onClick = { selfCheckFailed = !connector.openSelfCheck() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.codex_open_self_check)) }
                        if (selfCheckFailed) Text(stringResource(R.string.codex_open_failed),
                            color = MaterialTheme.colorScheme.error)
                    }
                    if (chatGptOverview.activeRegistration?.hasInferenceGrant != true && issue == null) {
                        OutlinedButton(onClick = onOpenAccounts, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.kiyori_engines_action_open_accounts))
                        }
                    }
                }
            }
        }
        item(key = "engine_kiyori_card") {
            EngineSection(
                codex = false, status = stringResource(R.string.kiyori_engines_builtin_badge),
                tone = AccountBadgeStyle.BRAND, description = stringResource(R.string.kiyori_engines_kiyori_desc),
            ) {
                OutlinedButton(onClick = onOpenToolPermissions, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Security, null, Modifier.size(18.dp))
                    Text(stringResource(R.string.kiyori_engines_action_open_permissions), Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EngineSection(
    codex: Boolean,
    status: String,
    tone: AccountBadgeStyle,
    description: String,
    actions: @Composable () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KiyoriSemanticIconBadge(
                    imageVector = if (codex) Icons.Outlined.Terminal else Icons.Outlined.AutoAwesome,
                    tone = if (codex) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.BLUE,
                    contentDescription = null, containerSize = 44.dp, iconSize = 24.dp, toneIsAuthoritative = true,
                )
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(if (codex) R.string.kiyori_engines_codex_name else R.string.kiyori_engines_kiyori_name),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    )
                    AccountStatusPill(text = status, style = tone)
                }
            }
            Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.secondaryText)
            actions()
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
