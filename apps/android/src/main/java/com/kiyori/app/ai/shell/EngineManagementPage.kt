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
import androidx.compose.material.icons.outlined.Terminal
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
import com.kiyori.integration.ai.engines.EngineAssembly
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

    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val connector = assembly.runtimeConnector
    val diagnostics = assembly.componentDiagnostics
    val inspection by diagnostics.inspection.collectAsStateWithLifecycle()
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val repository = assembly.bindingRepository
    val pref by repository.codexPreset.collectAsStateWithLifecycle()
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()
    val deepSeekOverview by directory.deepSeek.collectAsStateWithLifecycle()

    val codexProbe = inspection.result
    val probingCodex = inspection.checking
    var selfCheckFailed by remember { mutableStateOf(false) }

    var dshProbe by remember { mutableStateOf<DshSessionCapabilityProbe?>(null) }
    var probingDsh by remember { mutableStateOf(false) }

    androidx.lifecycle.compose.LifecycleResumeEffect(diagnostics) {
        val job = scope.launch { diagnostics.onResume() }
        onPauseOrDispose { job.cancel() }
    }

    var dshRefresh by remember { mutableStateOf(0) }
    LaunchedEffect(deepSeekOverview.activeRegistration?.connectionId, deepSeekOverview.activeRegistration?.grantEpoch, dshRefresh) {
        probingDsh = true
        dshProbe = null
        try {
            dshProbe = withContext(Dispatchers.IO) { directory.deepSeekBridge.probeSessionCapability() }
        } finally {
            probingDsh = false
        }
    }

    fun probeCodex() {
        if (probingCodex) return
        selfCheckFailed = false
        scope.launch { diagnostics.checkComponent() }
    }

    fun probeDsh() {
        if (!probingDsh) dshRefresh++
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
                status = "始终开启",
                badgeStyle = AccountBadgeStyle.BRAND,
                description = "内置引擎 · 管理 Kiyori 工具权限",
                onClick = onOpenToolPermissions,
            ) {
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
            val activeAccount = if (pref.registrationId == null) chatGptOverview.activeRegistration
                else chatGptOverview.registrations.firstOrNull { it.connectionId.value == pref.registrationId }
            val cachedCatalog = activeAccount?.let { acc ->
                directory.cachedCatalog(acc.connectionId)?.takeIf {
                    it.grantEpoch == acc.grantEpoch && !it.isExpired(System.currentTimeMillis())
                }
            }
            val state = when {
                probingCodex -> RuntimeInstallState.VERIFYING
                codexProbe.state == RuntimeInstallState.READY && activeAccount?.hasInferenceGrant != true -> RuntimeInstallState.AUTH_REQUIRED
                else -> codexProbe.state
            }
            val incompatible = state == RuntimeInstallState.READY && pref.managedLoginId != null &&
                "codex_managed" !in codexProbe.supportedCapabilities
            val needsModel = cachedCatalog?.models.isNullOrEmpty() ||
                (pref.modelId != null && cachedCatalog.models.none { it.slug == pref.modelId })
            val (label, badgeStyle) = when {
                incompatible -> "待更新" to AccountBadgeStyle.WARNING
                state == RuntimeInstallState.READY && needsModel -> "待校验模型" to AccountBadgeStyle.WARNING
                !probingCodex && state == RuntimeInstallState.VERIFYING ->
                    stringResource(R.string.engine_installed) to AccountBadgeStyle.NEUTRAL
                else -> resolveCodexStatePill(state)
            }
            val issue = codexProbe.issue.takeUnless { probingCodex }
            val accountLine = activeAccount?.let { acc ->
                val alias = pref.managedIdentity ?: acc.workspaceLabel ?: acc.maskedIdentity ?: acc.displayLabel
                val countPart = cachedCatalog?.models?.size?.takeIf { it > 0 }?.let { " · $it 个可选模型" }.orEmpty()
                "$alias$countPart"
            }
            val description = when {
                incompatible -> "此组件不支持官方登录，请更新配套组件。"
                state == RuntimeInstallState.READY && needsModel -> "请在引擎设置中刷新目录并核对默认模型。"
                issue != null -> stringResource(issue.explanation)
                state == RuntimeInstallState.VERIFYING && !probingCodex -> "检查组件后，在引擎设置中选择模型与工具。"
                state == RuntimeInstallState.READY && accountLine != null -> "默认模型 · ${pref.modelId ?: "首次切换时选择"}"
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
                val accountNeeded = activeAccount?.hasInferenceGrant != true
                EngineConnectionRow(
                    title = "运行组件",
                    summary = when {
                        probingCodex -> "正在校验签名、协议和启动状态…"
                        issue != null -> "第 ${issue.stage} 步未通过"
                        codexProbe.state == RuntimeInstallState.READY -> "CLI ${codexProbe.cliVersion.orEmpty()}"
                        else -> "尚未运行启动检查"
                    },
                    action = if (probingCodex) "检测中" else if (issue == null && codexProbe.cliVersion == null) "检测" else "重检",
                    enabled = !probingCodex,
                    onClick = ::probeCodex,
                )
                EngineConnectionRow(
                    title = if (pref.managedLoginId != null) "Codex 官方账号" else "ChatGPT 套餐",
                    summary = if (accountNeeded) "请连接并授权套餐" else accountLine.orEmpty(),
                    action = if (accountNeeded) "去连接" else "管理",
                    enabled = !chatGptOverview.busy,
                    onClick = if (pref.managedLoginId != null && !accountNeeded) onOpenCodexSettings else onOpenAccounts,
                )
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
                    "管理配对",
                )
                probe.availableModels.isEmpty() -> Quad(
                    "待获取模型", AccountBadgeStyle.WARNING,
                    "会话协议可用，Host 尚未返回可选模型。", "管理 DeepSeek 账号",
                )
                else -> Quad(
                    "已就绪",
                    AccountBadgeStyle.SUCCESS,
                    "本机 DSH Host · ${probe.availableModels.size} 个模型",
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
                onClick = onOpenDeepSeekAccount,
            ) {
                if (probingDsh) LinearProgressIndicator(Modifier.fillMaxWidth())
                EngineConnectionRow(
                    title = "本机 Host",
                    summary = if (probingDsh) "正在检测" else dshActionLabel,
                    action = "重检",
                    enabled = !probingDsh,
                    onClick = ::probeDsh,
                )
            }
        }
    }
}

@Composable
private fun EngineConnectionRow(
    title: String,
    summary: String,
    action: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = LocalKiyoriSettingsColors.current.secondaryText)
        }
        androidx.compose.material3.FilledTonalButton(
            onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(action) }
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
