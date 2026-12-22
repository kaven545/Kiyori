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
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.engines.RuntimeConnector
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Engine Directory:
 * 1. Kiyori pinned first ("内置 · 默认 · 始终开启"). Normal new chats always start with Kiyori.
 * 2. Optional Engines: Codex (independent detail page + component self-check) and DeepSeek Harness (DSH).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EngineManagementPage(
    onOpenAccounts: () -> Unit,
    onOpenToolPermissions: () -> Unit,
    onOpenCodexSettings: () -> Unit = {},
    onOpenDeepSeekAccount: () -> Unit = onOpenAccounts,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalKiyoriSettingsColors.current

    val connector = remember(context) { RuntimeConnector(context) }
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()
    val deepSeekOverview by directory.deepSeek.collectAsStateWithLifecycle()

    var codexProbe by remember { mutableStateOf(connector.inspectInstalledStatic()) }
    var probingCodex by remember { mutableStateOf(false) }
    var selfCheckFailed by remember { mutableStateOf(false) }

    var dshProbe by remember { mutableStateOf<DshSessionCapabilityProbe?>(null) }
    var probingDsh by remember { mutableStateOf(false) }

    androidx.lifecycle.compose.LifecycleResumeEffect(connector) {
        val current = connector.inspectInstalledStatic()
        if (current.state != RuntimeInstallState.VERIFYING || current.installedAt != codexProbe.installedAt ||
            codexProbe.issue?.let { it.stage <= 2 } == true
        ) {
            codexProbe = current
        }
        onPauseOrDispose { }
    }

    LaunchedEffect(deepSeekOverview.activeRegistration?.grantEpoch) {
        dshProbe = withContext(Dispatchers.IO) {
            directory.deepSeekBridge.probeSessionCapability()
        }
    }

    fun probeCodex() {
        if (probingCodex) return
        probingCodex = true
        selfCheckFailed = false
        scope.launch {
            try {
                codexProbe = connector.probeLive()
            } finally {
                probingCodex = false
            }
        }
    }

    fun probeDsh() {
        if (probingDsh) return
        probingDsh = true
        scope.launch {
            try {
                dshProbe = withContext(Dispatchers.IO) {
                    directory.deepSeekBridge.probeSessionCapability()
                }
            } finally {
                probingDsh = false
            }
        }
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_engines_title),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        // Section 1: Default engine — Kiyori pinned first
        item(key = "section_default_engine") {
            Text(
                text = "新对话默认",
                style = MaterialTheme.typography.labelLarge,
                color = colors.secondaryText,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        item(key = "engine_kiyori_card") {
            EngineDirectoryCard(
                name = stringResource(R.string.kiyori_engines_kiyori_name),
                icon = Icons.Outlined.AutoAwesome,
                tone = KiyoriSemanticTone.BLUE,
                status = "内置 · 默认 · 始终开启",
                badgeStyle = AccountBadgeStyle.BRAND,
                description = "普通新对话默认由 Kiyori 执行；引擎决定由谁执行，模型决定用哪个模型回答。常开不产生额外推理或隐式转发。",
            ) {
                OutlinedButton(
                    onClick = onOpenToolPermissions,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Security, null, Modifier.size(18.dp))
                    Text(stringResource(R.string.kiyori_engines_action_open_permissions), Modifier.padding(start = 8.dp))
                }
            }
        }

        // Section 2: Optional engines
        item(key = "section_optional_engines") {
            Text(
                text = "可选引擎",
                style = MaterialTheme.typography.labelLarge,
                color = colors.secondaryText,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp),
            )
        }

        // Codex Card
        item(key = "engine_codex_card") {
            val activeAccount = chatGptOverview.activeRegistration
            val cachedCatalog = activeAccount?.let { directory.cachedCatalog(it.connectionId) }
            val state = when {
                probingCodex -> RuntimeInstallState.VERIFYING
                codexProbe.state == RuntimeInstallState.READY && activeAccount?.hasInferenceGrant != true -> RuntimeInstallState.AUTH_REQUIRED
                else -> codexProbe.state
            }
            val (label, badgeStyle) = if (!probingCodex && state == RuntimeInstallState.VERIFYING) {
                stringResource(R.string.engine_installed) to AccountBadgeStyle.NEUTRAL
            } else resolveCodexStatePill(state)
            val issue = codexProbe.issue.takeUnless { probingCodex }
            val accountLine = activeAccount?.let { acc ->
                val alias = acc.workspaceLabel ?: acc.maskedIdentity ?: acc.displayLabel
                val countPart = cachedCatalog?.models?.size?.takeIf { it > 0 }?.let { " · $it 个可选模型" }.orEmpty()
                "$alias$countPart"
            }
            val description = when {
                issue != null -> stringResource(issue.explanation)
                state == RuntimeInstallState.READY && accountLine != null -> accountLine
                state == RuntimeInstallState.NOT_INSTALLED -> stringResource(R.string.engine_setup)
                state == RuntimeInstallState.AUTH_REQUIRED -> stringResource(R.string.engine_account)
                else -> stringResource(R.string.kiyori_engines_codex_desc)
            }

            EngineDirectoryCard(
                name = stringResource(R.string.kiyori_engines_codex_name),
                icon = Icons.Outlined.Terminal,
                tone = KiyoriSemanticTone.GREEN,
                status = label,
                badgeStyle = badgeStyle,
                description = description,
                onClick = onOpenCodexSettings,
            ) {
                if (probingCodex) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (issue != null && state != RuntimeInstallState.NOT_INSTALLED) {
                    val stage = issue.stage
                    val stageTitle = when (stage) {
                        1 -> R.string.codex_stage_package
                        2 -> R.string.codex_stage_signature
                        3 -> R.string.codex_stage_bind
                        4 -> R.string.codex_stage_hello
                        else -> R.string.codex_stage_binary
                    }
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "${stringResource(stageTitle)} · $stage / 5",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(issue.code, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        TextButton(onClick = {
                            context.copyPlainTextToClipboard(
                                "Kiyori Codex",
                                codexProbe.safeReport(
                                    android.os.Build.VERSION.SDK_INT,
                                    android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
                                ),
                            )
                        }) { Text(stringResource(R.string.codex_copy)) }
                    }
                }
                codexProbe.cliVersion?.takeUnless { probingCodex }?.let { version ->
                    Text("Codex CLI $version", style = MaterialTheme.typography.labelLarge, color = colors.secondaryText)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state == RuntimeInstallState.AUTH_REQUIRED) {
                        Button(onClick = onOpenAccounts, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text("连接账号")
                        }
                    } else {
                        OutlinedButton(
                            onClick = ::probeCodex,
                            enabled = !probingCodex,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                            Text(if (issue == null) "检测组件" else "重新检测", Modifier.padding(start = 6.dp))
                        }
                    }
                    Button(
                        onClick = onOpenCodexSettings,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text("引擎设置")
                    }
                }
                if (issue != null && codexProbe.supportsSelfCheck) {
                    OutlinedButton(
                        onClick = { selfCheckFailed = !connector.openSelfCheck() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.codex_open_self_check)) }
                    if (selfCheckFailed) {
                        Text(stringResource(R.string.codex_open_failed), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // DeepSeek Harness (DSH) Card
        item(key = "engine_dsh_card") {
            val probe = dshProbe
            val (dshStatus, dshStyle, dshDesc, dshActionLabel) = when {
                probingDsh -> Quad("检测中", AccountBadgeStyle.BRAND, "正在探测本机 DSH Host 配对、登录与会话协议状态…", "检测中")
                probe == null || !probe.hostPaired -> Quad(
                    "待配对",
                    AccountBadgeStyle.NEUTRAL,
                    "连接本机 DSH Host（dsh web）以启用 DeepSeek Harness 对话与主机审批。",
                    "配对本机 DSH Host",
                )
                !probe.accountSignedIn -> Quad(
                    "待登录",
                    AccountBadgeStyle.WARNING,
                    "已配对本机 DSH Host，但尚未完成 DeepSeek 官方账号登录。",
                    "登录 DeepSeek",
                )
                !probe.sessionProtocolSupported -> Quad(
                    "协议不支持",
                    AccountBadgeStyle.WARNING,
                    "已登录，但当前本机 DSH Host 仅提供账号接口，不支持会话协议（不可发送）。",
                    "重新探测主机",
                )
                else -> Quad(
                    "已就绪",
                    AccountBadgeStyle.SUCCESS,
                    "本机 DSH Host 已配对并支持原生会话（${probe.protocolVersion ?: "v1"}），支持文本流式、恢复、停止与主机审批。",
                    "管理 DeepSeek 账号",
                )
            }
            EngineDirectoryCard(
                name = "DeepSeek Harness",
                icon = Icons.Outlined.Hub,
                tone = KiyoriSemanticTone.CYAN,
                status = dshStatus,
                badgeStyle = dshStyle,
                description = dshDesc,
            ) {
                if (probingDsh) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        enabled = !probingDsh,
                        onClick = ::probeDsh,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                        Text("重新检测", Modifier.padding(start = 6.dp))
                    }
                    Button(
                        onClick = if (probe != null && probe.hostPaired && probe.accountSignedIn && !probe.sessionProtocolSupported) {
                            ::probeDsh
                        } else {
                            onOpenDeepSeekAccount
                        },
                        enabled = !probingDsh,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(dshActionLabel)
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EngineDirectoryCard(
    name: String,
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    status: String,
    badgeStyle: AccountBadgeStyle,
    description: String,
    onClick: (() -> Unit)? = null,
    actions: @Composable () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val cardContent: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KiyoriSemanticIconBadge(
                    imageVector = icon,
                    tone = tone,
                    contentDescription = null,
                    containerSize = 44.dp,
                    iconSize = 24.dp,
                    toneIsAuthoritative = true,
                )
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    AccountStatusPill(text = status, style = badgeStyle)
                }
                if (onClick != null) {
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = colors.secondaryText,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.secondaryText)
            actions()
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            shape = KiyoriUiShapes.card,
            color = colors.cardBackground,
        ) { cardContent() }
    } else {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            shape = KiyoriUiShapes.card,
            color = colors.cardBackground,
        ) { cardContent() }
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
